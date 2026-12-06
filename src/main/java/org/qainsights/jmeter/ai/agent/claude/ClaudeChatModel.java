package org.qainsights.jmeter.ai.agent.claude;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.qainsights.jmeter.ai.agent.loop.AssistantTurn;
import org.qainsights.jmeter.ai.agent.loop.ChatModel;
import org.qainsights.jmeter.ai.agent.loop.TokenUsageTracker;
import org.qainsights.jmeter.ai.agent.loop.ProviderTokenUsage;
import org.qainsights.jmeter.ai.agent.loop.ToolOutcome;
import org.qainsights.jmeter.ai.agent.tool.ToolSpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.anthropic.models.messages.CacheControlEphemeral;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.MessageParam;
import com.anthropic.models.messages.TextBlockParam;
import com.anthropic.models.messages.ThinkingConfigAdaptive;
import com.anthropic.models.messages.ThinkingConfigEnabled;

/**
 * Anthropic-backed {@link ChatModel}. Stateful for a single agent run: it owns
 * the growing message history and re-sends it (with the system prompt and tool
 * definitions) on each turn. The assistant's response is echoed back into the
 * history via {@link Message#toParam()}, and tool outcomes are appended as a
 * user turn of tool_result blocks. Create a new instance per run.
 */
public final class ClaudeChatModel implements ChatModel {

    private static final Logger log = LoggerFactory.getLogger(ClaudeChatModel.class);
    private static final CacheControlEphemeral EPHEMERAL = CacheControlEphemeral.builder().build();

    /** Seam over {@code client.messages().create(params)} for testability. */
    @FunctionalInterface
    public interface MessageService {
        Message create(MessageCreateParams params);
    }

    private final MessageService service;
    private final ClaudeToolAdapter adapter;
    private List<ToolSpec> specs;
    private final String systemPrompt;
    private final String model;
    private final long maxTokens;
    private final Long thinkingBudget;
    private final String thinkingEffort;
    private final boolean promptCaching;
    private final List<MessageParam> history;
    private final TokenUsageTracker usage = new TokenUsageTracker("anthropic");
    private String lastReasoning;

    public ClaudeChatModel(MessageService service, ClaudeToolAdapter adapter, List<ToolSpec> specs,
                           String systemPrompt, String model, long maxTokens) {
        this(service, adapter, specs, systemPrompt, model, maxTokens, Collections.emptyList());
    }

    /**
     * @param seedHistory prior conversation turns (e.g. from an earlier chat message) to
     *                     prepend before the new user message, giving the model multi-turn
     *                     memory across separate agent runs.
     */
    public ClaudeChatModel(MessageService service, ClaudeToolAdapter adapter, List<ToolSpec> specs,
                           String systemPrompt, String model, long maxTokens, List<MessageParam> seedHistory) {
        this(service, adapter, specs, systemPrompt, model, maxTokens, seedHistory, null);
    }

    /**
     * @param seedHistory    prior conversation turns to prepend before the new user message
     * @param thinkingBudget extended-thinking budget in tokens, or null to leave thinking
     *                       off. When set, max_tokens is bumped above the budget as the
     *                       API requires, and {@link Message#toParam()} keeps the thinking
     *                       blocks in the history (also required by the API).
     */
    public ClaudeChatModel(MessageService service, ClaudeToolAdapter adapter, List<ToolSpec> specs,
                           String systemPrompt, String model, long maxTokens, List<MessageParam> seedHistory,
                           Long thinkingBudget) {
        this(service, adapter, specs, systemPrompt, model, maxTokens, seedHistory, thinkingBudget, null);
    }

    /**
     * @param thinkingBudget extended-thinking budget in tokens (or the adaptive marker), or null
     * @param thinkingEffort effort level for adaptive-thinking models (fable family),
     *                       sent via {@code output_config}; may be null
     */
    public ClaudeChatModel(MessageService service, ClaudeToolAdapter adapter, List<ToolSpec> specs,
                           String systemPrompt, String model, long maxTokens, List<MessageParam> seedHistory,
                           Long thinkingBudget, String thinkingEffort) {
        this(service, adapter, specs, systemPrompt, model, maxTokens, seedHistory, thinkingBudget, thinkingEffort, true);
    }

    public ClaudeChatModel(MessageService service, ClaudeToolAdapter adapter, List<ToolSpec> specs,
                           String systemPrompt, String model, long maxTokens, List<MessageParam> seedHistory,
                           Long thinkingBudget, String thinkingEffort, boolean promptCaching) {
        this.service = service;
        this.adapter = adapter;
        this.specs = new ArrayList<>(specs);
        this.systemPrompt = systemPrompt;
        this.model = model;
        this.maxTokens = maxTokens;
        this.thinkingBudget = thinkingBudget;
        this.thinkingEffort = thinkingEffort;
        this.promptCaching = promptCaching;
        this.history = new ArrayList<>(seedHistory);
    }

    /** The thinking budget this run was created with, or null when thinking is off. */
    public Long getThinkingBudget() {
        return thinkingBudget;
    }

    @Override
    public String consumeLastReasoning() {
        String reasoning = lastReasoning;
        lastReasoning = null;
        return reasoning;
    }

    /**
     * Converts flat alternating user/assistant strings (already normalized by
     * {@code ConversationSeed}) into Anthropic seed messages.
     */
    public static List<MessageParam> toSeedHistory(List<String> alternatingTurns) {
        List<MessageParam> seed = new ArrayList<>();
        if (alternatingTurns == null) {
            return seed;
        }
        for (int i = 0; i < alternatingTurns.size(); i++) {
            if (i % 2 == 0) {
                seed.add(org.qainsights.jmeter.ai.service.MultimodalPayloadSupport
                        .toAnthropicUserParam(alternatingTurns.get(i)));
            } else {
                seed.add(MessageParam.builder()
                        .role(MessageParam.Role.ASSISTANT)
                        .content(alternatingTurns.get(i))
                        .build());
            }
        }
        return seed;
    }

    @Override
    public AssistantTurn start(String userMessage) {
        history.add(org.qainsights.jmeter.ai.service.MultimodalPayloadSupport
                .toAnthropicUserParam(userMessage));
        return send();
    }

    @Override
    public AssistantTurn followUp(String userMessage) {
        return start(userMessage);
    }

    @Override
    public void updateToolSpecs(List<ToolSpec> specs) {
        this.specs = new ArrayList<>(specs);
    }

    @Override
    public AssistantTurn next(List<ToolOutcome> toolOutcomes) {
        List<ContentBlockParam> blocks = new ArrayList<>();
        for (ToolOutcome outcome : toolOutcomes) {
            blocks.add(ContentBlockParam.ofToolResult(adapter.toResultBlock(outcome)));
        }
        history.add(MessageParam.builder()
                .role(MessageParam.Role.USER)
                .contentOfBlockParams(blocks)
                .build());
        return send();
    }

    private AssistantTurn send() {
        boolean thinkingOn = thinkingBudget != null && thinkingBudget > 0;
        // Adaptive-thinking models (fable family) take no budget and need no
        // max_tokens bump; a non-null thinkingBudget is just the "on" marker.
        boolean adaptive = thinkingOn
                && org.qainsights.jmeter.ai.service.reasoning.AnthropicThinking
                        .isAdaptiveThinkingModel(model);
        MessageCreateParams.Builder params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(thinkingOn && !adaptive ? Math.max(maxTokens, thinkingBudget + 1024) : maxTokens)
                .messages(history);
        if (promptCaching) {
            params.system(MessageCreateParams.System.ofTextBlockParams(List.of(
                    TextBlockParam.builder().text(systemPrompt).cacheControl(EPHEMERAL).build())));
            params.cacheControl(EPHEMERAL);
        } else {
            params.system(systemPrompt);
        }
        if (adaptive) {
            params.thinking(ThinkingConfigAdaptive.builder()
                    .display(ThinkingConfigAdaptive.Display.SUMMARIZED)
                    .build());
            com.anthropic.models.messages.OutputConfig.Effort effort =
                    org.qainsights.jmeter.ai.service.reasoning.AnthropicThinking.toOutputEffort(thinkingEffort);
            if (effort != null) {
                params.outputConfig(com.anthropic.models.messages.OutputConfig.builder()
                        .effort(effort).build());
            }
            log.info("Agent run: adaptive thinking ENABLED for model {} (effort: {})",
                    model, thinkingEffort == null ? "default" : thinkingEffort);
        } else if (thinkingOn) {
            params.thinking(ThinkingConfigEnabled.builder().budgetTokens(thinkingBudget).build());
            log.info("Agent run: thinking ENABLED for model {} with budget {} tokens", model, thinkingBudget);
        }
        for (int i = 0; i < specs.size(); i++) {
            var tool = adapter.toAnthropicTool(specs.get(i));
            params.addTool(promptCaching && i == specs.size() - 1 ? tool.toBuilder().cacheControl(EPHEMERAL).build() : tool);
        }

        MessageCreateParams request = params.build();
        var mapper = com.anthropic.core.ObjectMappers.jsonMapper();
        return usage.track(TokenUsageTracker.RequestSize.json(mapper, request._body(), specs.size()),
                () -> service.create(request), reply -> reply._usage().asKnown()
                        .map(value -> ProviderTokenUsage.anthropic(mapper.valueToTree(value)))
                        .orElse(TokenUsageTracker.Counts.UNREPORTED), this::acceptResponse);
    }

    private AssistantTurn acceptResponse(Message response) {
        history.add(response.toParam());
        lastReasoning = org.qainsights.jmeter.ai.service.reasoning.AnthropicThinking
                .extractThinking(response.content());
        return adapter.toAssistantTurn(response.content());
    }

    @Override
    public TokenUsageTracker usageTracker() {
        return usage;
    }
}
