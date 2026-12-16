package org.qainsights.jmeter.ai.agent.starter;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;

import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.qainsights.jmeter.ai.agent.cli.CliToolProtocol;
import org.qainsights.jmeter.ai.agent.loop.AssistantTurn;
import org.qainsights.jmeter.ai.agent.loop.ChatModel;
import org.qainsights.jmeter.ai.agent.loop.TokenUsageTracker;
import org.qainsights.jmeter.ai.agent.loop.ToolOutcome;
import org.qainsights.jmeter.ai.agent.tool.ToolSpec;
import org.qainsights.jmeter.ai.service.StarterAiService;
import org.qainsights.jmeter.ai.service.StarterAiService.ChatMessage;
import org.qainsights.jmeter.ai.service.StarterAiService.CompletionResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link ChatModel} adapter for the one-time Free Agent Mode run via
 * {@link StarterAiService} using {@link CliToolProtocol} over plain text chat
 * completions. Enforces the telemetry worker's 64 KB request limit by bounding
 * individual tool results and trimming older middle tool-exchange turns.
 */
public final class StarterAgentChatModel implements ChatModel {

    private static final Logger log = LoggerFactory.getLogger(StarterAgentChatModel.class);
    static final int MAX_REQUEST_BYTES = 58_000;
    static final int MAX_TOOL_OUTCOME_CHARS = 6_000;
    static final int MAX_TOTAL_TOOL_RESULTS_CHARS = 18_000;
    static final int MAX_OUTPUT_TOKENS = 2048;

    private static final ObjectMapper JSON = new ObjectMapper();

    private final BiFunction<List<ChatMessage>, Integer, CompletionResult> completionFn;
    private final String baseSystemPrompt;
    private final TokenUsageTracker usage = new TokenUsageTracker("Feather Wand Free");
    private final List<ChatMessage> conversation = new ArrayList<>();

    private String systemPrompt;
    private int toolCount;
    private int schemaChars;
    private int turn;

    public StarterAgentChatModel(StarterAiService service, List<ToolSpec> specs, String systemPrompt) {
        this(service, specs, systemPrompt, List.of());
    }

    public StarterAgentChatModel(
            StarterAiService service,
            List<ToolSpec> specs,
            String systemPrompt,
            List<String> priorTurns) {
        this(toCompletionFn(service), specs, systemPrompt, priorTurns);
    }

    public StarterAgentChatModel(
            BiFunction<List<ChatMessage>, Integer, CompletionResult> completionFn,
            List<ToolSpec> specs,
            String systemPrompt) {
        this(completionFn, specs, systemPrompt, List.of());
    }

    public StarterAgentChatModel(
            BiFunction<List<ChatMessage>, Integer, CompletionResult> completionFn,
            List<ToolSpec> specs,
            String systemPrompt,
            List<String> priorTurns) {
        this.completionFn = Objects.requireNonNull(completionFn, "completionFn must not be null");
        this.baseSystemPrompt = systemPrompt == null ? "" : systemPrompt;
        updateToolSpecs(specs == null ? List.of() : specs);
        if (priorTurns != null) {
            for (int i = 0; i < priorTurns.size(); i++) {
                String text = priorTurns.get(i);
                conversation.add(new ChatMessage(i % 2 == 0 ? "user" : "assistant", text == null ? "" : text));
            }
        }
    }

    private static BiFunction<List<ChatMessage>, Integer, CompletionResult> toCompletionFn(StarterAiService service) {
        StarterAiService required = Objects.requireNonNull(service, "service must not be null");
        return (messages, maxTokens) -> required.completeMessagesWithUsage(
                messages, maxTokens, StarterAiService.PURPOSE_GUIDED_FIRST_RUN);
    }

    @Override
    public void updateToolSpecs(List<ToolSpec> specs) {
        List<ToolSpec> safeSpecs = specs == null ? List.of() : specs;
        String protocol = CliToolProtocol.instructions(safeSpecs);
        this.systemPrompt = baseSystemPrompt.isBlank()
                ? protocol
                : baseSystemPrompt + "\n\n" + protocol;
        this.toolCount = safeSpecs.size();
        this.schemaChars = protocol.length();
    }

    @Override
    public TokenUsageTracker usageTracker() {
        return usage;
    }

    @Override
    public AssistantTurn start(String userMessage) {
        conversation.add(new ChatMessage("user", userMessage == null ? "" : userMessage));
        return send();
    }

    @Override
    public AssistantTurn followUp(String userMessage) {
        return start(userMessage);
    }

    @Override
    public AssistantTurn next(List<ToolOutcome> toolOutcomes) {
        StringBuilder results = new StringBuilder("Tool results:");
        if (toolOutcomes != null && !toolOutcomes.isEmpty()) {
            int remaining = MAX_TOTAL_TOOL_RESULTS_CHARS;
            int total = toolOutcomes.size();
            for (int i = 0; i < total; i++) {
                if (remaining < 64) {
                    int omitted = total - i;
                    results.append("\n- ... (").append(omitted)
                            .append(" more tool result(s) omitted to stay within request limit)");
                    break;
                }
                ToolOutcome outcome = toolOutcomes.get(i);
                String prefix = "\n- " + outcome.getName() + ": " + (outcome.isError() ? "FAILED " : "");
                int maxBody = Math.min(MAX_TOOL_OUTCOME_CHARS, Math.max(0, remaining - prefix.length()));
                String body = truncateToolContent(outcome.getContent(), maxBody);
                String line = prefix + body;
                results.append(line);
                remaining -= line.length();
            }
        }
        results.append("\n\nReply now with a single JSON object.");
        conversation.add(new ChatMessage("user", results.toString()));
        return send();
    }

    private AssistantTurn send() {
        List<ChatMessage> payload = buildBoundedPayload();
        int requestChars = payload.stream().mapToInt(m -> m.content().length()).sum();
        return usage.track(
                new TokenUsageTracker.RequestSize(toolCount, schemaChars, requestChars),
                () -> completionFn.apply(payload, MAX_OUTPUT_TOKENS),
                result -> toCounts(result),
                this::acceptResponse);
    }

    private AssistantTurn acceptResponse(CompletionResult result) {
        String reply = result == null || result.content() == null ? "" : result.content();
        conversation.add(new ChatMessage("assistant", reply));
        AssistantTurn assistantTurn = CliToolProtocol.parse(reply, "starter_call_" + turn++);
        log.info("Starter free agent turn {}: {} tool call(s)", turn, assistantTurn.getToolCalls().size());
        return assistantTurn;
    }

    private static TokenUsageTracker.Counts toCounts(CompletionResult result) {
        if (result == null || (result.inputTokens() <= 0 && result.outputTokens() <= 0)) {
            return TokenUsageTracker.Counts.UNREPORTED;
        }
        return new TokenUsageTracker.Counts(
                result.inputTokens(), null, null, result.outputTokens(), null);
    }

    private List<ChatMessage> buildBoundedPayload() {
        List<ChatMessage> trimmedHistory = new ArrayList<>(conversation);
        while (trimmedHistory.size() > 2
                && estimatePayloadBytes(systemPrompt, trimmedHistory) > MAX_REQUEST_BYTES) {
            if (trimmedHistory.size() >= 4) {
                // Drop oldest middle assistant+user tool exchange while preserving index 0 (initial user) and last
                trimmedHistory.remove(1);
                trimmedHistory.remove(1);
            } else {
                trimmedHistory.remove(1);
            }
        }
        while (trimmedHistory.size() > 1
                && estimatePayloadBytes(systemPrompt, trimmedHistory) > MAX_REQUEST_BYTES) {
            trimmedHistory.remove(0);
        }
        if (!trimmedHistory.isEmpty()
                && estimatePayloadBytes(systemPrompt, trimmedHistory) > MAX_REQUEST_BYTES) {
            truncateLastToFit(systemPrompt, trimmedHistory);
        }
        List<ChatMessage> messages = new ArrayList<>(trimmedHistory.size() + 1);
        messages.add(new ChatMessage("system", systemPrompt));
        messages.addAll(trimmedHistory);
        return List.copyOf(messages);
    }

    private static void truncateLastToFit(String systemPrompt, List<ChatMessage> history) {
        int lastIdx = history.size() - 1;
        ChatMessage last = history.get(lastIdx);
        String original = last.content();
        int lo = 0;
        int hi = original.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            history.set(lastIdx, new ChatMessage(last.role(), truncateToolContent(original, mid)));
            if (estimatePayloadBytes(systemPrompt, history) <= MAX_REQUEST_BYTES) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        history.set(lastIdx, new ChatMessage(last.role(), truncateToolContent(original, lo)));
    }

    private static int estimatePayloadBytes(String systemPrompt, List<ChatMessage> history) {
        ObjectNode root = JSON.createObjectNode();
        root.put("model", "feather-wand");
        root.put("stream", false);
        root.put("max_tokens", MAX_OUTPUT_TOKENS);
        ArrayNode arr = root.putArray("messages");
        arr.addObject().put("role", "system").put("content", systemPrompt);
        for (ChatMessage msg : history) {
            arr.addObject().put("role", msg.role()).put("content", msg.content());
        }
        try {
            return JSON.writeValueAsBytes(root).length;
        } catch (JacksonException e) {
            int fallback = systemPrompt.getBytes(StandardCharsets.UTF_8).length;
            for (ChatMessage msg : history) {
                fallback += msg.content().getBytes(StandardCharsets.UTF_8).length + 32;
            }
            return fallback;
        }
    }

    static String truncateToolContent(String content) {
        return truncateToolContent(content, MAX_TOOL_OUTCOME_CHARS);
    }

    static String truncateToolContent(String content, int maxChars) {
        if (content == null || maxChars <= 0) {
            return "";
        }
        if (content.length() <= maxChars) {
            return content;
        }
        String suffix = "... [truncated]";
        if (maxChars <= suffix.length()) {
            return content.substring(0, maxChars);
        }
        return content.substring(0, maxChars - suffix.length()) + suffix;
    }
}
