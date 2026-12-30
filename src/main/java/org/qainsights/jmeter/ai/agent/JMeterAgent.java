package org.qainsights.jmeter.ai.agent;

import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.qainsights.jmeter.ai.agent.claude.ClaudeChatModel;
import org.qainsights.jmeter.ai.agent.claude.ClaudeToolAdapter;
import org.qainsights.jmeter.ai.agent.cli.CliAgentChatModel;
import org.qainsights.jmeter.ai.agent.google.GoogleChatModel;
import org.qainsights.jmeter.ai.agent.google.GoogleToolAdapter;
import org.qainsights.jmeter.ai.agent.loop.AgentLoop;
import org.qainsights.jmeter.ai.agent.loop.AssistantTurn;
import org.qainsights.jmeter.ai.agent.loop.ChatModel;
import org.qainsights.jmeter.ai.agent.openai.OpenAiChatModel;
import org.qainsights.jmeter.ai.agent.openai.OpenAiResponsesModel;
import org.qainsights.jmeter.ai.agent.openai.OpenAiToolAdapter;
import org.qainsights.jmeter.ai.agent.schema.SchemaGrounding;
import org.qainsights.jmeter.ai.agent.tool.AgentToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.handlers.AskUserHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ImportRequestsHandler;
import org.qainsights.jmeter.ai.agent.tool.ToolConfirmationGate;
import org.qainsights.jmeter.ai.connect.ConnectorAgentTools;
import org.qainsights.jmeter.ai.connect.RunWindowTool;
import org.qainsights.jmeter.ai.agent.jmeter.InteractivePlanReview;
import org.qainsights.jmeter.ai.agent.jmeter.SwingToolConfirmationGate;
import org.qainsights.jmeter.ai.agent.tool.ToolExecutor;
import org.qainsights.jmeter.ai.agent.tool.ToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.ToolSpec;
import org.qainsights.jmeter.ai.agent.tool.handlers.ApplyCorrelationHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.DeleteElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ImportPlanContentHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.MoveElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.OpenPlanHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ParameterizeValuesHandler;
import org.qainsights.jmeter.ai.cli.SubscriptionCliProvider;
import org.qainsights.jmeter.ai.service.AiService;
import org.qainsights.jmeter.ai.service.ClaudeService;
import org.qainsights.jmeter.ai.service.CliSubscriptionAiService;
import org.qainsights.jmeter.ai.service.DeepseekAiService;
import org.qainsights.jmeter.ai.service.GoogleAiService;
import org.qainsights.jmeter.ai.service.GrokAiService;
import org.qainsights.jmeter.ai.service.OpenRouterAiService;
import org.qainsights.jmeter.ai.service.MetaMuseAiService;
import org.qainsights.jmeter.ai.service.OpenAiService;
import org.qainsights.jmeter.ai.service.reasoning.ReasoningSettings;
import org.qainsights.jmeter.ai.service.TypeSafeJudgmentProvider.JudgmentException;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.GatewayConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


/**
 * Façade that wires the tool registry, executor, schema-grounded system prompt
 * and a provider {@link ChatModel} (Claude, OpenAI, Google Gemini, DeepSeek,
 * Grok, Meta Muse, or a subscription CLI, via {@link AgentChatModelFactory})
 * into a runnable {@link AgentLoop}. This is the
 * single entry point the chat UI calls to run an agentic request.
 */
public final class JMeterAgent {

    private static final Logger log = LoggerFactory.getLogger(JMeterAgent.class);

    public static final String ENABLED_KEY = "jmeter.ai.agent.enabled";
    public static final String MAX_TOKENS_KEY = "jmeter.ai.agent.max.tokens";
    public static final String MAX_ITERATIONS_KEY = "jmeter.ai.agent.max.iterations";
    public static final int DEFAULT_MAX_ITERATIONS = 500;
    public static final String CONFIRM_DESTRUCTIVE_KEY = "jmeter.ai.agent.confirm.destructive";
    public static final String THINKING_EFFORT_KEY = "jmeter.ai.agent.thinking.effort";

    /** Max prior user/assistant turn *pairs* seeded into a run, to bound token usage. */
    private static final int MAX_HISTORY_TURN_PAIRS = 10;

    /** Tool names that require confirmation via the {@link ToolConfirmationGate} when set. */
    private static final Set<String> DESTRUCTIVE_TOOLS = Collections.unmodifiableSet(new HashSet<>(
            Arrays.asList(DeleteElementHandler.DELETE_ELEMENT, MoveElementHandler.MOVE_ELEMENT,
                    OpenPlanHandler.OPEN_PLAN, ImportPlanContentHandler.IMPORT_PLAN_CONTENT,
                    ApplyCorrelationHandler.APPLY_CORRELATION, ParameterizeValuesHandler.PARAMETERIZE_VALUES)));

    static final String IMPORT_REQUESTS_INSTRUCTIONS = "Attached API files: when an attachment is an OpenAPI/"
            + "Swagger description or a HAR recording, you see a numbered summary of its requests, not the file. "
            + "To build a test from it call import_requests with the file name; never recreate its requests "
            + "one by one with add_element. Before importing, if the user did not say which requests they "
            + "want, which host to test, or the load to apply, ask with ask_user when it is available, offering "
            + "the main groups of requests as options. After importing, set what the user asked for (users, "
            + "ramp-up, think time, assertions), define the variables the result lists, and offer correlation "
            + "for recorded values.";

    static final String ASK_USER_INSTRUCTIONS = "Asking the user: when required intent is missing and you cannot "
            + "read it from the test plan, call ask_user instead of ending your reply with a question or guessing. "
            + "Ask only what blocks the work, put all related questions in one call, and offer short concrete "
            + "options when the likely answers are known. Do not ask for things you can inspect with the read "
            + "tools, and do not ask for confirmation of edits (the user reviews those separately). If the user "
            + "skips a question, continue with your best guess and state that assumption in your final reply.";

    /** Tool names gated behind the destructive-action confirmation dialog. */
    public static Set<String> destructiveTools() {
        return DESTRUCTIVE_TOOLS;
    }


    @FunctionalInterface
    public interface ToolRegistryFactory {
        ToolRegistry create(AgentRunListeners sinks);
    }

    private final AgentChatModelFactory chatModelFactory;
    private final int maxIterations;
    private final ToolConfirmationGate confirmationGate;
    private final AgentRequestRouter requestRouter;
    private final ToolRegistryFactory toolRegistryFactory;

    public JMeterAgent(ClaudeChatModel.MessageService service, String model, long maxTokens, int maxIterations) {
        this(service, model, maxTokens, maxIterations, null);
    }

    /**
     * @param confirmationGate asked before running a destructive tool ({@code delete_element},
     *                          {@code move_element}, {@code open_plan}, {@code import_plan_content},
     *                          {@code apply_correlation} and file-writing {@code parameterize_values});
     *                          {@code null} runs destructive tools without confirmation
     */
    public JMeterAgent(ClaudeChatModel.MessageService service, String model, long maxTokens, int maxIterations,
                       ToolConfirmationGate confirmationGate) {
        this(claudeFactory(service, model, maxTokens), maxIterations, confirmationGate);
    }

    /**
     * Provider-neutral constructor: any {@link AgentChatModelFactory} (Claude, OpenAI, ...)
     * can drive the same tool registry, system prompt and loop.
     */
    public JMeterAgent(AgentChatModelFactory chatModelFactory, int maxIterations,
                       ToolConfirmationGate confirmationGate) {
        this(chatModelFactory, maxIterations, confirmationGate, AgentRoutingConfig.createRouter());
    }

    public JMeterAgent(AgentChatModelFactory chatModelFactory, int maxIterations,
                       ToolConfirmationGate confirmationGate, AgentRequestRouter requestRouter) {
        this(chatModelFactory, maxIterations, confirmationGate, requestRouter, null);
    }

    public JMeterAgent(AgentChatModelFactory chatModelFactory, int maxIterations,
                       ToolConfirmationGate confirmationGate, AgentRequestRouter requestRouter,
                       ToolRegistryFactory toolRegistryFactory) {
        if (chatModelFactory == null) {
            throw new IllegalArgumentException("chatModelFactory must not be null");
        }
        this.chatModelFactory = chatModelFactory;
        this.maxIterations = maxIterations;
        this.confirmationGate = confirmationGate;
        this.requestRouter = requestRouter;
        this.toolRegistryFactory = toolRegistryFactory;
    }

    /** Returns a copy of this agent that builds tool registries via {@code factory}. */
    public JMeterAgent withToolRegistryFactory(ToolRegistryFactory factory) {
        return new JMeterAgent(chatModelFactory, maxIterations, confirmationGate, requestRouter, factory);
    }

    /** Builds a factory that wires the Anthropic {@link ClaudeChatModel} for each run. */
    public static AgentChatModelFactory claudeFactory(ClaudeChatModel.MessageService service, String model,
                                                      long maxTokens) {
        return claudeFactory(service, model, maxTokens, null);
    }

    /**
     * Builds a factory that wires the Anthropic {@link ClaudeChatModel} for each run,
     * applying the user's reasoning settings (extended thinking on capable models).
     * The effort comes from {@code jmeter.ai.agent.thinking.effort} when set,
     * otherwise from the toolbar selection.
     */
    public static AgentChatModelFactory claudeFactory(ClaudeChatModel.MessageService service, String model,
                                                      long maxTokens, ReasoningSettings reasoningSettings) {
        return claudeFactory(service, model, maxTokens, reasoningSettings, true);
    }

    /** Allows an injected Anthropic-compatible service to opt out of prompt caching. */
    public static AgentChatModelFactory claudeFactory(ClaudeChatModel.MessageService service, String model,
                                                      long maxTokens, ReasoningSettings reasoningSettings,
                                                      boolean promptCaching) {
        Long thinkingBudget = thinkingBudgetFor(reasoningSettings, model);
        String effort = thinkingBudget == null ? null : effectiveAgentEffort(reasoningSettings);
        return (specs, systemPrompt, priorTurns) -> new ClaudeChatModel(service, new ClaudeToolAdapter(),
                specs, systemPrompt, model, maxTokens, ClaudeChatModel.toSeedHistory(priorTurns),
                thinkingBudget, effort, promptCaching);
    }

    /**
     * The effort level for an agent run: the {@code jmeter.ai.agent.thinking.effort}
     * property when set (lets loops run cheaper than the chat), otherwise the
     * toolbar's current selection.
     */
    static String effectiveAgentEffort(ReasoningSettings settings) {
        String override = AiConfig.getProperty(THINKING_EFFORT_KEY, "").trim();
        if (!override.isEmpty()) {
            return override.toLowerCase(java.util.Locale.ROOT);
        }
        return settings != null ? settings.getEffort() : "medium";
    }

    /**
     * The thinking budget for an agent run, or null when thinking does not
     * apply. Adaptive-thinking models get the marker value 1:
     * {@link ClaudeChatModel} substitutes the adaptive config and ignores the
     * number.
     */
    private static Long thinkingBudgetFor(ReasoningSettings settings, String model) {
        if (!org.qainsights.jmeter.ai.service.reasoning.AnthropicThinking.applies(settings, model)) {
            return null;
        }
        if (org.qainsights.jmeter.ai.service.reasoning.AnthropicThinking.isAdaptiveThinkingModel(model)) {
            return 1L;
        }
        return org.qainsights.jmeter.ai.service.reasoning.ReasoningCapabilities
                .anthropicBudgetTokens(effectiveAgentEffort(settings));
    }

    /** Builds a factory that wires the OpenAI {@link OpenAiChatModel} for each run. */
    public static AgentChatModelFactory openAiFactory(OpenAiChatModel.CompletionService service, String model,
                                                      long maxTokens) {
        return openAiFactory(service, model, maxTokens, null);
    }

    /**
     * Builds a factory that wires the OpenAI {@link OpenAiChatModel} for each run,
     * applying the user's reasoning settings (subject to the tool-calling policy).
     */
    public static AgentChatModelFactory openAiFactory(OpenAiChatModel.CompletionService service, String model,
                                                      long maxTokens, ReasoningSettings reasoningSettings) {
        return (specs, systemPrompt, priorTurns) -> new OpenAiChatModel(service, new OpenAiToolAdapter(),
                specs, systemPrompt, model, maxTokens, OpenAiChatModel.toSeedHistory(priorTurns), reasoningSettings);
    }

    /**
     * Builds a factory that uses the Responses API when the selected reasoning
     * effort requires it, and otherwise keeps the Chat Completions transport.
     */
    public static AgentChatModelFactory openAiFactory(OpenAiChatModel.CompletionService chatService,
                                                      OpenAiResponsesModel.ResponseService responsesService,
                                                      String model, long maxTokens,
                                                      ReasoningSettings reasoningSettings) {
        return (specs, systemPrompt, priorTurns) -> {
            OpenAiToolAdapter adapter = new OpenAiToolAdapter();
            if (!GatewayConfig.isOpenAiGateway() && OpenAiResponsesModel.applies(model, reasoningSettings)) {
                return new OpenAiResponsesModel(responsesService, adapter, specs, systemPrompt, model, maxTokens,
                        OpenAiResponsesModel.toSeedHistory(priorTurns), reasoningSettings);
            }
            return new OpenAiChatModel(chatService, adapter, specs, systemPrompt, model, maxTokens,
                    OpenAiChatModel.toSeedHistory(priorTurns), reasoningSettings);
        };
    }

    /**
     * Builds an OpenAI-compatible factory for third-party providers. Reasoning settings
     * are intentionally omitted because the models.dev {@code openai:} catalog does not
     * know these providers' model ids, so no {@code reasoning_effort} is sent.
     */
    static AgentChatModelFactory openAiCompatibleFactory(com.openai.client.OpenAIClient client, String model,
                                                                  long maxTokens) {
        return openAiFactory(params -> client.chat().completions().create(params), model, maxTokens, null);
    }

    /** Builds a factory that wires the Google Gemini {@link GoogleChatModel} for each run. */
    public static AgentChatModelFactory googleFactory(GoogleChatModel.GenerateService service, String model,
                                                      long maxTokens) {
        return googleFactory(service, model, maxTokens, null);
    }

    /**
     * Builds a factory that wires the Google Gemini {@link GoogleChatModel} for each run,
     * applying the user's reasoning settings (thinking on capable Gemini models). The effort
     * comes from {@code jmeter.ai.agent.thinking.effort} when set, otherwise from the
     * toolbar selection - same precedence as {@link #claudeFactory}.
     */
    public static AgentChatModelFactory googleFactory(GoogleChatModel.GenerateService service, String model,
                                                      long maxTokens, ReasoningSettings reasoningSettings) {
        ReasoningSettings effectiveSettings = pinAgentEffort(reasoningSettings);
        return (specs, systemPrompt, priorTurns) -> new GoogleChatModel(service, new GoogleToolAdapter(),
                specs, systemPrompt, model, maxTokens, GoogleChatModel.toSeedHistory(priorTurns),
                effectiveSettings);
    }

    /**
     * Applies the {@code jmeter.ai.agent.thinking.effort} pin to a copy of the toolbar's
     * reasoning settings (thinking-enabled flag untouched), for providers - Gemini - whose
     * {@link ChatModel} takes a whole {@link ReasoningSettings} rather than a resolved
     * budget/effort pair (contrast Claude's factory, which calls
     * {@link #effectiveAgentEffort} directly).
     */
    private static ReasoningSettings pinAgentEffort(ReasoningSettings settings) {
        boolean enabled = settings != null && settings.isThinkingEnabled();
        return new ReasoningSettings(enabled, effectiveAgentEffort(settings));
    }

    /**
     * Builds a factory that wires a CLI-backed {@link CliAgentChatModel} (Codex,
     * Claude Code, OpenCode) for each run. Those CLIs have no tool-calling API, so tools
     * travel in the prompt via {@link org.qainsights.jmeter.ai.agent.cli.CliToolProtocol};
     * reasoning settings do not apply - the CLI owns its own thinking budget.
     */
    public static AgentChatModelFactory cliFactory(SubscriptionCliProvider provider) {
        String model = provider.getModel();
        return (specs, systemPrompt, priorTurns) ->
                new CliAgentChatModel(provider, specs, systemPrompt, priorTurns, model);
    }

    /** Builds a factory that wires the client-side {@link StarterAgentChatModel} for the one-time Free Agent run. */
    public static AgentChatModelFactory starterFactory(org.qainsights.jmeter.ai.service.StarterAiService service) {
        org.qainsights.jmeter.ai.service.StarterAiService required =
                java.util.Objects.requireNonNull(service, "service must not be null");
        return (specs, systemPrompt, priorTurns) ->
                new org.qainsights.jmeter.ai.agent.starter.StarterAgentChatModel(
                        required, specs, systemPrompt, priorTurns);
    }

    /** Creates an agent for the single granted Free guided first run (no confirmation dialog or external routing). */
    public static JMeterAgent forStarterFirstRun(
            org.qainsights.jmeter.ai.service.StarterAiService service, int maxIterations) {
        return new JMeterAgent(starterFactory(service), maxIterations, null, null);
    }

    /** True unless agent mode is switched off with {@code jmeter.ai.agent.enabled=false}. */
    public static boolean isEnabled() {
        return Boolean.parseBoolean(AiConfig.getProperty(ENABLED_KEY, "true"));
    }

    /**
     * Wires an agent against an existing {@link ClaudeService}'s client and model. Destructive
     * tools (delete/move/open_plan/import_plan_content/apply_correlation/parameterize_values) are gated behind
     * a confirmation dialog
     * unless the default agent mode is Full auto.
     * Parameterization is gated only when writing a file, not on candidate scans.
     */
    public static JMeterAgent forClaude(ClaudeService claude) {
        return JMeterAgentProviderResolver.forClaude(claude);
    }

    /**
     * Wires an agent against an existing {@link OpenAiService}'s client and model, using the
     * same tool registry, system prompt, limits and destructive-tool confirmation as
     * {@link #forClaude(ClaudeService)}.
     */
    public static JMeterAgent forOpenAi(OpenAiService openAi) {
        return JMeterAgentProviderResolver.forOpenAi(openAi);
    }

    /**
     * Wires an agent against an existing DeepSeek service, using its configured
     * OpenAI-compatible or Anthropic wire format.
     */
    public static JMeterAgent forDeepseek(DeepseekAiService deepseek) {
        return JMeterAgentProviderResolver.forDeepseek(deepseek);
    }

    /**
     * Wires an agent against an existing Grok service using its OpenAI-compatible API.
     */
    public static JMeterAgent forGrok(GrokAiService grok) {
        return JMeterAgentProviderResolver.forGrok(grok);
    }

    /** Wires an agent against an existing OpenRouter service using its OpenAI-compatible API. */
    public static JMeterAgent forOpenRouter(OpenRouterAiService openRouter) {
        return JMeterAgentProviderResolver.forOpenRouter(openRouter);
    }

    /**
     * Wires an agent against an existing Meta Muse service using its OpenAI-compatible API.
     */
    public static JMeterAgent forMetaMuse(MetaMuseAiService metaMuse) {
        return JMeterAgentProviderResolver.forMetaMuse(metaMuse);
    }

    /**
     * Wires an agent against an existing {@link GoogleAiService}'s client and model, using the
     * same tool registry, system prompt, limits and destructive-tool confirmation as
     * {@link #forClaude(ClaudeService)}.
     */
    public static JMeterAgent forGoogle(GoogleAiService google) {
        return JMeterAgentProviderResolver.forGoogle(google);
    }

    /**
     * Wires an agent for Claude, OpenAI, Google Gemini, DeepSeek, Grok, OpenRouter, Meta Muse,
     * or a subscription CLI, or returns {@code null} for unsupported providers
     * (the caller then falls back to the plain, non-agentic chat path).
     */
    public static JMeterAgent forService(AiService service) {
        return JMeterAgentProviderResolver.forService(service);
    }

    /**
     * Headless-friendly overload allowing callers to supply a custom confirmation gate
     * and tool registry factory without touching {@code GuiPackage} or Swing dialogs.
     */
    public static JMeterAgent forService(AiService service, ToolConfirmationGate gate,
                                         ToolRegistryFactory registryFactory) {
        return JMeterAgentProviderResolver.forService(service, gate, registryFactory);
    }

    /**
     * Wires an agent against a CLI-backed provider (Codex, Claude Code, OpenCode), reusing the
     * same tool registry, system prompt, limits and destructive-tool confirmation as
     * {@link #forClaude(ClaudeService)}.
     */
    public static JMeterAgent forCli(CliSubscriptionAiService service) {
        return JMeterAgentProviderResolver.forCli(service);
    }

    /**
     * The provider chat-model factory backing Claude, OpenAI, Google Gemini, DeepSeek,
     * Grok, OpenRouter, Meta Muse, or a subscription CLI, or {@code null} for unsupported providers.
     * <p>
     * Exposed for callers that drive their own tool registry rather than the default
     * JMeter one - Record Mode advertises browser tools instead - so provider detection
     * and the token/model settings live in exactly one place.
     */
    public static AgentChatModelFactory chatModelFactoryFor(AiService service) {
        return JMeterAgentProviderResolver.chatModelFactoryFor(service);
    }

    /**
     * Runs an agentic request against the live JMeter tree with no prior conversation
     * context.
     *
     * @param userMessage the user's request
     * @param progress    receives human-readable progress lines (may be null)
     * @return the loop outcome
     */
    public AgentLoop.AgentResult run(String userMessage, Consumer<String> progress) {
        return run(userMessage, Collections.emptyList(), progress);
    }

    /**
     * Runs an agentic request against the live JMeter tree, seeding the model with prior
     * plain-text conversation turns so follow-up requests ("now add a header") retain
     * context across separate chat messages.
     *
     * @param userMessage           the user's request
     * @param priorConversationTurns earlier turns in strict user/assistant/user/... order
     *                                (e.g. from the chat panel's conversation history),
     *                                not including {@code userMessage} itself; may be null
     * @param progress              receives human-readable progress lines (may be null)
     * @return the loop outcome
     */
    public AgentLoop.AgentResult run(String userMessage, List<String> priorConversationTurns, Consumer<String> progress) {
        return run(userMessage, priorConversationTurns, progress, null);
    }

    /**
     * Same as {@link #run(String, List, Consumer)}, additionally notifying
     * {@code onToolCallStarted} with each tool call's raw {@link AssistantTurn.ToolCall}
     * just before it executes - e.g. to drive a UI highlight of whatever element a tool
     * call targets (see {@code TreeActivityGlowController}).
     *
     * @param onToolCallStarted notified with each tool call about to run; may be null
     */
    public AgentLoop.AgentResult run(String userMessage, List<String> priorConversationTurns, Consumer<String> progress,
                                      Consumer<AssistantTurn.ToolCall> onToolCallStarted) {
        return run(userMessage, priorConversationTurns, progress, onToolCallStarted, null);
    }

    /**
     * Same as {@link #run(String, List, Consumer, Consumer)}, additionally forwarding
     * each turn's thinking text to {@code reasoning} for the collapsed thoughts card.
     */
    public AgentLoop.AgentResult run(String userMessage, List<String> priorConversationTurns, Consumer<String> progress,
                                      Consumer<AssistantTurn.ToolCall> onToolCallStarted, Consumer<String> reasoning) {
        return run(userMessage, userMessage, priorConversationTurns,
                new AgentRunListeners(progress, onToolCallStarted, reasoning, null, null));
    }

    public AgentLoop.AgentResult run(String userMessage, String routingMessage,
                                      List<String> priorConversationTurns, Consumer<String> progress,
                                      Consumer<AssistantTurn.ToolCall> onToolCallStarted, Consumer<String> reasoning,
                                      Consumer<AgentRequestRouter.Notice> routingNotice) {
        return run(userMessage, routingMessage, priorConversationTurns,
                new AgentRunListeners(progress, onToolCallStarted, reasoning, routingNotice, null));
    }

    public AgentLoop.AgentResult run(String userMessage, String routingMessage,
                                      List<String> priorConversationTurns, AgentRunListeners listeners) {
        return run(userMessage, routingMessage, priorConversationTurns, listeners, null);
    }

    public AgentLoop.AgentResult run(String userMessage, String routingMessage,
                                      List<String> priorConversationTurns, AgentRunListeners listeners,
                                      BooleanSupplier stopRequested) {
        AgentRunListeners sinks = AgentRunListeners.orEmpty(listeners);
        ToolRegistry fullRegistry = toolRegistryFactory != null
                ? toolRegistryFactory.create(sinks)
                : AgentToolRegistry.createDefault(
                        sinks.triageNotice(), sinks.testResults(), sinks.testRunController());
        AgentRequestRouter.Decision decision = route(routingMessage);
        ToolRegistry registry = AgentToolPacks.select(fullRegistry, decision);
        if (sinks.userQuestions() != null) {
            Tool askUser = fullRegistry.get(AskUserHandler.ASK_USER);
            if (askUser == null) {
                askUser = new AskUserHandler(sinks.userQuestions()).tool();
                fullRegistry.register(askUser);
            }
            if (registry != fullRegistry && !registry.isRegistered(AskUserHandler.ASK_USER)) {
                registry.register(askUser);
            }
        }
        if (sinks.apiSources() != null) {
            Tool importRequests = fullRegistry.get(ImportRequestsHandler.IMPORT_REQUESTS);
            if (importRequests == null) {
                importRequests = new ImportRequestsHandler(sinks.apiSources()).tool();
                fullRegistry.register(importRequests);
            }
            if (registry != fullRegistry && !registry.isRegistered(ImportRequestsHandler.IMPORT_REQUESTS)) {
                registry.register(importRequests);
            }
        }
        List<String> connectorNotices = new ArrayList<>();
        if (sinks.userQuestions() != null) {
            for (Tool tool : ConnectorAgentTools.forRun(sinks.dialogParent(), connectorNotices::add)) {
                String name = tool.getSpec().getName();
                if (fullRegistry.isRegistered(name)) {
                    continue;
                }
                fullRegistry.register(tool);
                if (registry != fullRegistry) {
                    registry.register(tool);
                }
            }
        }
        String connectorInstructions = "";
        if (registry.isRegistered(RunWindowTool.NAME)) {
            connectorInstructions = ConnectorAgentTools.INSTRUCTIONS;
        }
        if (!connectorNotices.isEmpty()) {
            connectorInstructions += (connectorInstructions.isEmpty() ? "" : "\n\n")
                    + "Connectors that could not be started for this run (tell the user if they ask for "
                    + "something that needs one): " + String.join(" | ", connectorNotices);
        }
        org.qainsights.jmeter.ai.service.skills.SkillLibrary skills =
                org.qainsights.jmeter.ai.service.skills.SkillLibrary.load();
        if (!skills.enabled().isEmpty()) {
            Tool loadSkill = fullRegistry.get(
                    org.qainsights.jmeter.ai.agent.tool.handlers.LoadSkillHandler.LOAD_SKILL);
            if (loadSkill == null) {
                loadSkill = new org.qainsights.jmeter.ai.agent.tool.handlers.LoadSkillHandler(skills).tool();
                fullRegistry.register(loadSkill);
            }
            if (registry != fullRegistry && !registry.isRegistered(
                    org.qainsights.jmeter.ai.agent.tool.handlers.LoadSkillHandler.LOAD_SKILL)) {
                registry.register(loadSkill);
            }
            Tool readSkillFile = fullRegistry.get(
                    org.qainsights.jmeter.ai.agent.tool.handlers.ReadSkillFileHandler.READ_SKILL_FILE);
            if (readSkillFile == null) {
                readSkillFile = new org.qainsights.jmeter.ai.agent.tool.handlers.ReadSkillFileHandler(skills).tool();
                fullRegistry.register(readSkillFile);
            }
            if (registry != fullRegistry && !registry.isRegistered(
                    org.qainsights.jmeter.ai.agent.tool.handlers.ReadSkillFileHandler.READ_SKILL_FILE)) {
                registry.register(readSkillFile);
            }
        }
        AgentToolExpander expander = AgentToolExpander.registerIfEnabled(requestRouter, routingMessage,
                fullRegistry, registry, decision, sinks.routingNotice());
        List<ToolSpec> specs = registry.getSpecs();
        if (decision != null && sinks.routingNotice() != null) {
            List<String> toolNames = specs.stream().map(ToolSpec::getName)
                    .filter(name -> !ExpandToolsTool.EXPAND_TOOLS.equals(name)).toList();
            sinks.routingNotice().accept(new AgentRequestRouter.Notice(decision, toolNames, fullRegistry.size()));
        }
        return runShared(userMessage, priorConversationTurns, sinks, registry, expander, connectorInstructions,
                stopRequested, sinks.planReview(), skills);
    }

    /** Runs one agent loop using only the supplied tools and no Jev routing. */
    public AgentLoop.AgentResult runRestricted(String message, ToolRegistry registry, String extraInstructions,
                                                AgentRunListeners listeners) {
        return runRestricted(message, registry, extraInstructions, listeners, null);
    }

    /** Runs a restricted agent loop that stops when the supplied cancellation signal is set. */
    public AgentLoop.AgentResult runRestricted(String message, ToolRegistry registry, String extraInstructions,
                                                AgentRunListeners listeners, BooleanSupplier stopRequested) {
        if (registry == null) {
            throw new IllegalArgumentException("registry must not be null");
        }
        AgentRunListeners sinks = AgentRunListeners.orEmpty(listeners);
        return runShared(message, Collections.emptyList(), sinks, registry, null, extraInstructions,
                stopRequested, null, null);
    }

    private AgentLoop.AgentResult runShared(String userMessage, List<String> priorConversationTurns,
                                            AgentRunListeners sinks, ToolRegistry registry,
                                            AgentToolExpander expander, String extraInstructions,
                                            BooleanSupplier stopRequested, InteractivePlanReview review,
                                            org.qainsights.jmeter.ai.service.skills.SkillLibrary skills) {
        ToolConfirmationGate gate = confirmationGate;
        if (review != null) {
            gate = review.mode().confirmsDestructive()
                    ? (gate == null && !java.awt.GraphicsEnvironment.isHeadless()
                            ? new SwingToolConfirmationGate() : gate)
                    : null;
        }
        if (gate instanceof SwingToolConfirmationGate swingGate && sinks.dialogParent() != null) {
            gate = swingGate.withDialogParent(sinks.dialogParent());
        }
        ToolExecutor executor = new ToolExecutor(registry, DESTRUCTIVE_TOOLS, gate, review);
        List<ToolSpec> specs = registry.getSpecs();
        String systemPrompt = AgentSystemPrompt.build(new SchemaGrounding());
        if (review != null) {
            systemPrompt += "\n\nWhen the target IDs are known, send related plan edits together in one response "
                    + "so the user can review them together. Tools execute in order: when editing and renaming "
                    + "the same element, edit its properties before renaming it. Later reads in the same batch "
                    + "see the proposal, not the live plan. Do not reuse proposal IDs after partial approval.";
        }
        if (registry.isRegistered(AskUserHandler.ASK_USER)) {
            systemPrompt += "\n\n" + ASK_USER_INSTRUCTIONS;
        }
        if (registry.isRegistered(AskUserHandler.ASK_USER)
                && org.qainsights.jmeter.ai.service.prompts.NextStep.enabled()) {
            systemPrompt += "\n\n" + org.qainsights.jmeter.ai.service.prompts.NextStep.INSTRUCTIONS;
        }
        if (registry.isRegistered(ImportRequestsHandler.IMPORT_REQUESTS)) {
            systemPrompt += "\n\n" + IMPORT_REQUESTS_INSTRUCTIONS;
        }
        systemPrompt = org.qainsights.jmeter.ai.service.prompts.AgentsMd.appendTo(systemPrompt);
        if (skills != null && registry.isRegistered(
                org.qainsights.jmeter.ai.agent.tool.handlers.LoadSkillHandler.LOAD_SKILL)) {
            systemPrompt += skills.catalogPromptBlock();
            systemPrompt += skills.preloadedPromptBlock(
                    org.qainsights.jmeter.ai.service.skills.SkillLibrary.extractExplicitMentions(userMessage));
        }
        if (extraInstructions != null && !extraInstructions.isBlank()) {
            systemPrompt += "\n\n" + extraInstructions.trim();
        }
        List<String> seedTurns = ConversationSeed.normalize(priorConversationTurns, MAX_HISTORY_TURN_PAIRS);
        ChatModel chat = chatModelFactory.create(specs, systemPrompt, seedTurns);
        if (expander != null) {
            expander.bindSpecSink(chat::updateToolSpecs);
        }
        return new AgentLoop(chat, executor, maxIterations, stopRequested)
                .run(userMessage, sinks.progress(), sinks.toolCallStarted(), sinks.reasoning(), sinks.toolCompleted());
    }

    private AgentRequestRouter.Decision route(String userMessage) {
        if (requestRouter == null) {
            return null;
        }
        try {
            AgentRequestRouter.Decision decision = requestRouter.route(userMessage);
            return recordRoute(decision == null ? AgentRequestRouter.Decision.unavailable() : decision);
        } catch (RuntimeException e) {
            if (e instanceof JudgmentException judgmentException) {
                log.warn("{} smart routing unavailable: {}", AgentJudgmentConfig.brand(),
                        AgentRequestRouter.Decision.safeReason(judgmentException.getMessage()));
            } else {
                log.warn("{} smart routing unavailable", AgentJudgmentConfig.brand(), e);
            }
            return recordRoute(AgentRequestRouter.Decision.unavailable(e));
        }
    }

    private static AgentRequestRouter.Decision recordRoute(AgentRequestRouter.Decision decision) {
        switch (decision.outcome()) {
            case FOCUSED -> Telemetry.record(TelemetryFeature.ROUTE_FOCUSED);
            case ALL_TOOLS -> Telemetry.record(TelemetryFeature.ROUTE_ALL_TOOLS);
            default -> Telemetry.record(TelemetryFeature.ROUTE_UNAVAILABLE);
        }
        return decision;
    }

    static int maxIterations() {
        return (int) parseLong(AiConfig.getProperty(MAX_ITERATIONS_KEY,
                String.valueOf(DEFAULT_MAX_ITERATIONS)), DEFAULT_MAX_ITERATIONS);
    }

    public static long parseLong(String value, long fallback) {
        try {
            return Long.parseLong(value.trim());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

}
