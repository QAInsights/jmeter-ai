package org.qainsights.jmeter.ai.gui;

import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.chaos.ChaosRequest;
import org.qainsights.jmeter.ai.lint.LintCommandHandler;
import org.qainsights.jmeter.ai.load.CommandShell;
import org.qainsights.jmeter.ai.load.LoadCommandHandler;
import org.qainsights.jmeter.ai.load.WorkloadApplier;
import org.qainsights.jmeter.ai.load.WorkloadInputs;
import org.qainsights.jmeter.ai.load.WorkloadPlan;
import org.qainsights.jmeter.ai.optimizer.OptimizeRequestHandler;
import org.qainsights.jmeter.ai.service.AiService;
import org.qainsights.jmeter.ai.service.session.TestPlanContext;
import org.qainsights.jmeter.ai.sla.SlaCommandHandler;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.usage.UsageCommandHandler;
import org.qainsights.jmeter.ai.utils.JMeterElementRequestHandler;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.ProviderErrors;
import org.qainsights.jmeter.ai.wrap.WrapCommandHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.function.Function;

import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

/**
 * Handles dispatching of user messages and special @ commands to the
 * appropriate command handlers, running background work via SwingWorker.
 */
public class CommandDispatcher {
    private static final Logger log = LoggerFactory.getLogger(CommandDispatcher.class);

    private final CommandCallback cb;
    private final TreeActivityGlowController glowController = new TreeActivityGlowController();
    private final Function<AiService, JMeterAgent> agentFactory;
    private org.qainsights.jmeter.ai.record.RecordingPromptRouter recordingRouter;

    public CommandDispatcher(CommandCallback callback) {
        this(callback, JMeterAgent::forService);
    }

    /** Package-private so tests can substitute the agent wired for a resolved {@link AiService}. */
    CommandDispatcher(CommandCallback callback, Function<AiService, JMeterAgent> agentFactory) {
        this.cb = callback;
        this.agentFactory = agentFactory;
    }

    TreeActivityGlowController glowController() {
        return glowController;
    }

    private static String chatErrorMessage(Exception e) {
        return ProviderErrors.describe(e);
    }

    /**
     * Built on first use rather than in the constructor: Record Mode is off by default, and
     * its artifact store reads configuration that is not present outside a JMeter process.
     */
    private org.qainsights.jmeter.ai.record.RecordingPromptRouter recordingRouter() {
        if (recordingRouter == null) {
            org.qainsights.jmeter.ai.record.RecordingSessionController controller =
                    org.qainsights.jmeter.ai.record.RecordingSessionController.getInstance();
            recordingRouter = new org.qainsights.jmeter.ai.record.RecordingPromptRouter(controller,
                    new org.qainsights.jmeter.ai.record.DefaultRecordingWorkflow(controller,
                            new org.qainsights.jmeter.ai.record.RecordingArtifactStore()));
        }
        return recordingRouter;
    }

    /**
     * Entry point: processes a raw user message, dispatches special commands or
     * falls back to a general AI request.
     *
     * @param message the trimmed user message
     */
    public void dispatch(String message) {
        dispatch(message, message);
    }

    /**
     * Dispatches separate transcript and model representations of the same user
     * intent. Rich composer tokens can stay readable in the transcript while
     * the model receives their expanded deterministic context.
     */
    public void dispatch(String displayMessage, String modelMessage) {
        dispatch(displayMessage, modelMessage, "@sla".equals(getCommand(modelMessage))
                ? SlaCommandHandler.selectedNode() : null);
    }

    void dispatch(String displayMessage, String modelMessage, org.apache.jmeter.gui.tree.JMeterTreeNode slaTarget) {
        String message = modelMessage;
        if (message.isEmpty()) {
            return;
        }

        appendSubmission(displayMessage, message);

        // An armed Record Mode session consumes the next message as its recording brief.
        if (!cb.skipRecording()
                && org.qainsights.jmeter.ai.record.RecordingSessionController.getInstance().getSnapshot()
                .state() == org.qainsights.jmeter.ai.record.RecordingSessionState.ARMED
                && recordingRouter().route(message, cb)) {
            Telemetry.record(TelemetryFeature.RECORDING_RUN);
            return;
        }

        switch (getCommand(message)) {
            case "@param":
                cb.removeLoadingIndicator();
                cb.setLastCommandType("NONE");
                if (org.qainsights.jmeter.ai.param.ParameterizeThisMenu.enabled()) {
                    org.qainsights.jmeter.ai.param.ParameterizeThisMenu.open();
                } else {
                    cb.appendMessageToChat("Parameterize this is disabled by jmeter.ai.param.enabled=false.");
                }
                cb.setInputEnabled(true);
                cb.requestFinished(org.qainsights.jmeter.ai.param.ParameterizeThisMenu.enabled());
                return;
            case "@this":
                Telemetry.record(TelemetryFeature.CMD_THIS);
                handleThisCommand();
                return;
            case "@optimize":
                Telemetry.record(TelemetryFeature.CMD_OPTIMIZE);
                handleOptimizeCommand();
                return;
            case "@code":
                cb.removeLoadingIndicator();
                cb.appendRedMessage(
                        "The @code command is disabled. Please use the right-click context menu in the JSR223 editor instead.");
                cb.setInputEnabled(true);
                cb.requestFinished(false);
                return;
            case "@lint":
                Telemetry.record(TelemetryFeature.CMD_LINT);
                handleLintCommand(message);
                return;
            case "@wrap":
                Telemetry.record(TelemetryFeature.CMD_WRAP);
                handleWrapCommand();
                return;
            case "@usage":
                Telemetry.record(TelemetryFeature.CMD_USAGE);
                handleUsageCommand();
                return;
            case "@sla":
                Telemetry.record(TelemetryFeature.CMD_SLA);
                handleSlaCommand(normalizeUnicodeSpaces(message), slaTarget);
                return;
            case "@load":
                Telemetry.record(TelemetryFeature.CMD_LOAD);
                handleLoadCommand(normalizeUnicodeSpaces(message));
                return;
            case "@chaos":
                Telemetry.record(TelemetryFeature.CMD_CHAOS);
                handleChaosCommand(normalizeUnicodeSpaces(message));
                return;
            case "@testplan":
                Telemetry.record(TelemetryFeature.CMD_TESTPLAN);
                handleTestPlanCommand(message);
                return;
            case "@fix":
                runFix(null);
                return;
            default:
                break;
        }

        // Tier 2: agentic tool-calling loop (feature-flagged; Claude, OpenAI, Google Gemini, DeepSeek, Grok, OpenRouter and Meta Muse).
        if (shouldUseAgent(JMeterAgent.isEnabled(), cb.isAgentModeSelected(), cb.getSelectedModel())) {
            runAgent(message);
            return;
        }

        recordChatRequest();
        cb.setInputEnabled(false);

        if (JMeterElementRequestHandler.mayEditPlan(message)) {
            String selectedModel = cb.getSelectedModel();
            boolean agentEnabled = JMeterAgent.isEnabled();
            boolean canSwitchToAct = shouldUseAgent(agentEnabled, true, selectedModel);
            String reply;
            if (canSwitchToAct) {
                reply = "Chat mode can't change the test plan. Switch to Agent mode to make this change.";
            } else if (!agentEnabled) {
                reply = "Chat mode can't change the test plan. Agent mode is turned off in settings, "
                        + "so it can't make this change.";
            } else {
                String modelName = ModelDisplay.friendlyName(selectedModel);
                reply = "Chat mode can't change the test plan, and " + modelName
                        + " doesn't support Agent mode. Choose a model that supports Agent mode to make changes.";
            }
            cb.removeLoadingIndicator();
            Runnable switchToAct = canSwitchToAct
                    ? () -> cb.switchToActAndResend(displayMessage, message)
                    : null;
            cb.appendAskReadOnlyNotice(reply, switchToAct);
            cb.addToConversationHistory(reply);
            cb.setInputEnabled(true);
            cb.requestFinished(true);
            return;
        }

        if (!org.qainsights.jmeter.ai.service.skills.SkillLibrary.extractExplicitMentions(message).isEmpty()) {
            String selectedModel = cb.getSelectedModel();
            boolean agentEnabled = JMeterAgent.isEnabled();
            boolean canSwitchToAct = shouldUseAgent(agentEnabled, true, selectedModel);
            String reply;
            if (canSwitchToAct) {
                reply = "Skills only load in Agent mode. Switch to Agent mode to run this skill.";
            } else if (!agentEnabled) {
                reply = "Skills only load in Agent mode, which is turned off in settings.";
            } else {
                String modelName = ModelDisplay.friendlyName(selectedModel);
                reply = "Skills only load in Agent mode, and " + modelName
                        + " doesn't support Agent mode. Choose a model that supports Agent mode to run skills.";
            }
            cb.removeLoadingIndicator();
            Runnable switchToAct = canSwitchToAct
                    ? () -> cb.switchToActAndResend(displayMessage, message)
                    : null;
            cb.appendAskReadOnlyNotice(reply, switchToAct);
            cb.addToConversationHistory(reply);
            cb.setInputEnabled(true);
            cb.requestFinished(true);
            return;
        }

        requestChatResponse(displayMessage, message);
    }

    void submitFix(TestPlanContext plan) {
        appendSubmission("@fix", "@fix");
        runFix(plan);
    }

    private void runFix(TestPlanContext plan) {
        Telemetry.record(TelemetryFeature.CMD_FIX);
        new FixCommandRunner(cb, agentFactory, glowController).run(plan);
    }

    /** Runs the agent whatever else is armed or selected, so the message is never a recording brief. */
    void submitAgent(String displayMessage, String modelMessage) {
        appendSubmission(displayMessage, modelMessage);
        cb.setInputEnabled(false);
        runAgent(modelMessage);
    }

    private void runAgent(String message) {
        Telemetry.noteModel(cb.getSelectedModel());
        Telemetry.record(TelemetryFeature.AGENT_RUN);
        Telemetry.recordAgentProvider(cb.getSelectedModel());
        new AgentCommandRunner(cb, glowController, agentFactory).run(message);
    }

    void submitChat(String displayMessage, String modelMessage) {
        appendSubmission(displayMessage, modelMessage);
        recordChatRequest();
        cb.setInputEnabled(false);
        requestChatResponse(displayMessage, modelMessage);
    }

    private void recordChatRequest() {
        Telemetry.noteModel(cb.getSelectedModel());
        Telemetry.record(TelemetryFeature.CHAT_MESSAGE);
        Telemetry.recordChatProvider(cb.getSelectedModel());
    }

    private void appendSubmission(String displayMessage, String modelMessage) {
        log.info("Sending user message: {}", modelMessage);
        cb.onUserSubmission(displayMessage);
        cb.appendUserMessage("You: " + displayMessage);
        cb.addUserToConversationHistory(modelMessage);
        cb.appendLoadingIndicator();
    }

    private void requestChatResponse(String displayMessage, String message) {
        String model = cb.getSelectedModel();
        cb.onRetryableChat(displayMessage, message);
        if (AiConfig.isStreamingEnabled()) {
            log.info("Processing as streaming AI request");
            cb.showStopButton();

            StringBuilder fullResponse = new StringBuilder();

            cb.getAiStreamResponse(message,
                token -> {
                    fullResponse.append(token);
                    cb.appendStreamToken(token);
                },
                () -> {
                    String response = fullResponse.toString();
                    cb.onStreamComplete(response);
                    cb.addToConversationHistory(response, true);
                },
                e -> cb.onStreamError("Error getting AI stream response", e, chatErrorMessage(e), model)
            );
        } else {
            log.info("Processing as regular AI request");
            new SwingWorker<String, Void>() {
                @Override
                protected String doInBackground() throws Exception {
                    return cb.getAiResponse(message, model);
                }

                @Override
                protected void done() {
                    try {
                        String response = get();
                        cb.onWorkerSuccess(response);
                        cb.addToConversationHistory(response);
                    } catch (InterruptedException | ExecutionException e) {
                        cb.onWorkerError("Error getting AI response", e, chatErrorMessage(e), model);
                    }
                }
            }.execute();
        }
    }

    private void handleTestPlanCommand(String message) {
        log.info("Processing @testplan command");
        cb.setLastCommandType("NONE");
        cb.setInputEnabled(false);

        String prompt = commandArguments(message);
        if (prompt.isEmpty()) {
            prompt = "Please summarize this test plan and give me key recommendations.";
        }

        final String userPrompt = prompt;
        final String model = cb.getSelectedModel();
        final java.util.List<String> history = cb.getConversationHistory();
        final int lastIndex = history.size() - 1;
        final String originalUserMessage = history.get(lastIndex);

        if (org.qainsights.jmeter.ai.utils.AiConfig.isStreamingEnabled()) {
            cb.showStopButton();
            StringBuilder fullResponse = new StringBuilder();

            // Prepare the combined prompt and temporarily inject it into the conversation history
            String testPlanContext = org.qainsights.jmeter.ai.claudecode.TestPlanSerializer.serializeTestPlan();
            String combinedPrompt = "Here is the context of the current JMeter test plan:\n\n"
                    + testPlanContext + "\n\n"
                    + "Based on the above test plan, please answer: " + userPrompt;
            history.set(lastIndex, combinedPrompt);

            try {
                cb.getAiStreamResponse(
                    userPrompt,
                    token -> {
                        fullResponse.append(token);
                        cb.appendStreamToken(token);
                    },
                    () -> {
                        String response = fullResponse.toString();
                        cb.onStreamComplete(response);
                        cb.addToConversationHistory(response, true);
                    },
                    e -> cb.onStreamError("Error getting AI stream response", e, chatErrorMessage(e), model)
                );
            } finally {
                history.set(lastIndex, originalUserMessage);
            }
        } else {
            new SwingWorker<String, Void>() {
                @Override
                protected String doInBackground() throws Exception {
                    String testPlanContext = org.qainsights.jmeter.ai.claudecode.TestPlanSerializer.serializeTestPlan();
                    String combinedPrompt = "Here is the context of the current JMeter test plan:\n\n"
                            + testPlanContext + "\n\n"
                            + "Based on the above test plan, please answer: " + userPrompt;
                    
                    history.set(lastIndex, combinedPrompt);
                    try {
                        return cb.getAiResponse(userPrompt, model);
                    } finally {
                        javax.swing.SwingUtilities.invokeLater(() -> {
                            history.set(lastIndex, originalUserMessage);
                        });
                    }
                }

                @Override
                protected void done() {
                    try {
                        String response = get();
                        cb.onWorkerSuccess(response);
                        cb.addToConversationHistory(response);
                    } catch (InterruptedException | java.util.concurrent.ExecutionException e) {
                        cb.onWorkerError("Error getting AI response", e, chatErrorMessage(e), model);
                    }
                }
            }.execute();
        }
    }

    private void handleThisCommand() {
        log.info("Processing @this command");
        cb.setLastCommandType("NONE");
        cb.setInputEnabled(false);

        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                String elementInfo = cb.getCurrentElementInfo();
                return elementInfo != null ? elementInfo
                        : "No element is currently selected in the test plan. Please select an element and try again.";
            }

            @Override
            protected void done() {
                try {
                    cb.onWorkerSuccess(get());
                } catch (InterruptedException | ExecutionException e) {
                    cb.onWorkerError("Error getting element info", e,
                            "Sorry, I encountered an error while getting element information. Please try again.");
                }
            }
        }.execute();
    }

    private void handleOptimizeCommand() {
        log.info("Processing @optimize command");
        cb.setLastCommandType("NONE");
        cb.setInputEnabled(false);

        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                String selectedModel = cb.getSelectedModel();
                AiService serviceToUse = cb.resolveCommandAiService(selectedModel);
                return OptimizeRequestHandler.analyzeAndOptimizeSelectedElement(serviceToUse);
            }

            @Override
            protected void done() {
                try {
                    cb.onWorkerSuccess(get());
                } catch (InterruptedException | ExecutionException e) {
                    cb.onWorkerError("Error getting optimization suggestions", e,
                            ProviderErrors.describe(e, "getting optimization suggestions", false));
                }
            }
        }.execute();
    }

    private void handleLintCommand(String message) {
        log.info("Processing @lint command");
        cb.setLastCommandType("LINT");
        cb.setInputEnabled(false);

        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                String selectedModel = cb.getSelectedModel();
                if (selectedModel == null) {
                    return "Please select a model first.";
                }
                AiService serviceToUse = cb.resolveCommandAiService(selectedModel);
                LintCommandHandler lintCommandHandler = new LintCommandHandler(serviceToUse);
                return lintCommandHandler.processLintCommand(message);
            }

            @Override
            protected void done() {
                try {
                    cb.onWorkerSuccess(get());
                } catch (InterruptedException | ExecutionException e) {
                    cb.onWorkerError("Error processing lint command", e,
                            ProviderErrors.describe(e, "processing your lint command", false));
                }
            }
        }.execute();
    }

    private void handleWrapCommand() {
        log.info("Processing @wrap command");
        cb.setLastCommandType("WRAP");
        cb.setInputEnabled(false);

        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                return new WrapCommandHandler().processWrapCommand();
            }

            @Override
            protected void done() {
                try {
                    cb.onWorkerSuccess(get());
                } catch (InterruptedException | ExecutionException e) {
                    cb.onWorkerError("Error processing @wrap command", e,
                            ProviderErrors.describe(e, "processing the @wrap command", false));
                }
            }
        }.execute();
    }

    /** Pure parsing plus a tree insert, so it runs on the EDT without a worker. */
    private void handleSlaCommand(String message, org.apache.jmeter.gui.tree.JMeterTreeNode target) {
        log.info("Processing @sla command");
        cb.setLastCommandType("SLA");
        cb.setInputEnabled(false);
        javax.swing.SwingUtilities.invokeLater(() -> {
            try {
                cb.onWorkerSuccess(new SlaCommandHandler().process(message, target));
            } catch (RuntimeException e) {
                cb.onWorkerError("Error processing @sla command", e,
                        ProviderErrors.describe(e, "processing the @sla command", false));
            }
        });
    }

    private void handleLoadCommand(String message) {
        cb.setLastCommandType("LOAD");
        cb.setInputEnabled(false);
        org.apache.jmeter.gui.tree.JMeterTreeNode selected = LoadCommandHandler.selectedNode();
        org.apache.jmeter.gui.GuiPackage gui = org.apache.jmeter.gui.GuiPackage.getInstance();
        org.apache.jmeter.gui.tree.JMeterTreeModel model = gui == null ? null : gui.getTreeModel();
        javax.swing.SwingUtilities.invokeLater(() -> {
            try {
                LoadCommandHandler.Preparation preparation = LoadCommandHandler.prepare(message, selected, model);
                if (preparation.error() != null) {
                    cb.onCommandRejected(preparation.error());
                    return;
                }
                String selectedModel = cb.getSelectedModel();
                Function<String, String> aiCall = workloadAiCall(selectedModel, cb::resolveAiService);
                new WorkloadDesignerDialog(preparation, completion -> {
                    if (completion.readOnlyOutcome() != null) {
                        cb.onWorkerSuccess(completion.readOnlyOutcome());
                    } else if (completion.cancelled()) {
                        Telemetry.record(TelemetryFeature.LOAD_CANCELLED);
                        cb.onCommandRejected("Workload Designer closed. No changes made.");
                    } else {
                        WorkloadPlan plan = completion.plan();
                        WorkloadApplier.ApplyResult result = completion.result();
                        Telemetry.record(TelemetryFeature.LOAD_APPLIED);
                        switch (plan.shapeConfig().shape()) {
                            case ENDURANCE -> Telemetry.record(TelemetryFeature.LOAD_SHAPE_ENDURANCE);
                            case STEP -> Telemetry.record(TelemetryFeature.LOAD_SHAPE_STEP);
                            case SPIKE -> Telemetry.record(TelemetryFeature.LOAD_SHAPE_SPIKE);
                            case STRESS -> Telemetry.record(TelemetryFeature.LOAD_SHAPE_STRESS);
                            case CUSTOM -> Telemetry.record(TelemetryFeature.LOAD_SHAPE_CUSTOM);
                            case LOAD -> { }
                        }
                        if (plan.shapeConfig().shape().usesOpenModelThreadGroup()) {
                            Telemetry.record(TelemetryFeature.LOAD_OPEN_MODEL_APPLIED);
                        }
                        if (plan.targetType() == WorkloadInputs.TargetType.USERS) {
                            Telemetry.record(TelemetryFeature.LOAD_TARGET_USERS);
                        } else if (plan.targetType() == WorkloadInputs.TargetType.MESSAGE_RATE) {
                            Telemetry.record(TelemetryFeature.LOAD_TARGET_MESSAGES);
                        } else {
                            Telemetry.record(TelemetryFeature.LOAD_TARGET_RATE);
                        }
                        if (plan.agents() > 1) {
                            Telemetry.record(TelemetryFeature.LOAD_DISTRIBUTED);
                        }
                        if (!plan.generatorHosts().isEmpty()) {
                            Telemetry.record(TelemetryFeature.LOAD_HOSTS_SET);
                        }
                        if (plan.generatorVcpus() != null || plan.generatorRamGb() != null) {
                            Telemetry.record(TelemetryFeature.LOAD_SPEC_SET);
                        }
                        if (plan.measuredCapacitySet()) {
                            Telemetry.record(TelemetryFeature.LOAD_MEASURED_SET);
                        }
                        if (preparation.hostsFromProperties()
                                && plan.generatorHosts().equals(preparation.generatorHosts())) {
                            Telemetry.record(TelemetryFeature.LOAD_HOSTS_FROM_PROPS);
                        }
                        if (plan.warnings().stream().anyMatch(note -> note.startsWith("JDBC pool \""))) {
                            Telemetry.record(TelemetryFeature.LOAD_JDBC_WARNED);
                        }
                        if (plan.agents() < plan.generatorsNeeded()) {
                            Telemetry.record(TelemetryFeature.LOAD_GENERATORS_SHORT);
                        }
                        if (!plan.warnings().isEmpty() || !result.warnings().isEmpty()) {
                            Telemetry.record(TelemetryFeature.LOAD_WARNED);
                        }
                        cb.onWorkerSuccess(loadReply(plan, result, completion.commandShell()));
                    }
                    cb.setInputEnabled(true);
                }, aiCall).setVisible(true);
            } catch (RuntimeException e) {
                cb.onWorkerError("Error processing @load command", e,
                        ProviderErrors.describe(e, "processing the @load command", false));
                cb.setInputEnabled(true);
            }
        });
    }

    private void handleChaosCommand(String message) {
        cb.setLastCommandType("NONE");
        SwingUtilities.invokeLater(() -> {
            try {
                ChaosTestDialog.open(ChaosRequest.parse(message));
                cb.onWorkerSuccess("Opened Chaos Test. Nothing is broken until you review the fault and start it.");
            } catch (RuntimeException e) {
                cb.onWorkerError("Error processing @chaos command", e,
                        ProviderErrors.describe(e, "processing the @chaos command", false));
            }
            cb.setInputEnabled(true);
        });
    }

    static Function<String, String> workloadAiCall(String selectedModel,
                                                    Function<String, AiService> serviceResolver) {
        if (selectedModel == null) {
            return null;
        }
        AiService service = serviceResolver.apply(selectedModel);
        return service == null ? null : prompt -> {
            if (!org.qainsights.jmeter.ai.service.usage.SpendGuard.getInstance().permit()) {
                throw new IllegalStateException(
                        "Not sent: " + org.qainsights.jmeter.ai.agent.loop.AgentLoop.SPEND_LIMIT_NOTICE);
            }
            return service.generateResponse(List.of(prompt));
        };
    }

    static String loadReply(WorkloadPlan plan, WorkloadApplier.ApplyResult result, CommandShell shell) {
        StringBuilder reply = new StringBuilder("Applied the workload under **")
                .append(result.threadGroupName()).append("**:\n");
        reply.append("- Sampler mix: ").append(plan.samplerMix().display()).append("\n");
        result.changes().forEach(change -> reply.append("- ").append(change).append("\n"));
        reply.append("\n```").append(shell.languageTag()).append("\n")
                .append(plan.command(shell)).append("\n```\n");
        if (!plan.warnings().isEmpty() || !plan.assumptions().isEmpty()
                || !plan.notes().isEmpty() || !result.warnings().isEmpty()) {
            reply.append("\n**Notes**\n");
            plan.warnings().forEach(note -> reply.append("- ").append(note).append("\n"));
            result.warnings().forEach(note -> reply.append("- ").append(note).append("\n"));
            plan.assumptions().forEach(note -> reply.append("- ").append(note).append("\n"));
            plan.notes().forEach(note -> reply.append("- ").append(note).append("\n"));
        }
        return reply.append("\nPress Ctrl+Z in the chat to undo.").toString();
    }

    private void handleUsageCommand() {
        log.info("Processing @usage command");
        cb.setInputEnabled(false);

        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                String selectedModel = cb.getSelectedModel();
                AiService serviceToUse = selectedModel != null ? cb.resolveAiService(selectedModel) : null;
                String spend = org.qainsights.jmeter.ai.service.usage.SpendGuard.getInstance().report();
                if (serviceToUse == null) {
                    return spend;
                }
                return new UsageCommandHandler().processUsageCommand(serviceToUse) + "\n\n" + spend;
            }

            @Override
            protected void done() {
                try {
                    cb.onWorkerSuccess(get());
                } catch (InterruptedException | ExecutionException e) {
                    cb.onWorkerError("Error processing usage command", e,
                            ProviderErrors.describe(e, "processing the usage command", false));
                }
            }
        }.execute();
    }

    /**
     * True when the selected model routes to a provider the agent can drive: the
     * tool-calling adapters (Anthropic Claude, OpenAI, Google Gemini, DeepSeek,
     * Grok, OpenRouter, Meta Muse) plus the
     * subscription CLIs (Codex, Claude Code, OpenCode), which get their tools through the
     * prompt-level protocol. Every other provider falls back to plain chat.
     */
    static boolean isAgentCapableModel(String selectedModel) {
        return isClaudeModel(selectedModel)
                || (selectedModel != null && selectedModel.startsWith("openai:"))
                || (selectedModel != null && selectedModel.startsWith("google:"))
                || (selectedModel != null && selectedModel.startsWith("deepseek:"))
                || (selectedModel != null && selectedModel.startsWith("grok:"))
                || (selectedModel != null && selectedModel.startsWith("openrouter:"))
                || (selectedModel != null && selectedModel.startsWith("meta:"))
                || (selectedModel != null && selectedModel.startsWith("codex:"))
                || (selectedModel != null && selectedModel.startsWith("claude-code:"))
                || (selectedModel != null && selectedModel.startsWith("opencode:"));
    }

    static boolean shouldUseAgent(boolean featureEnabled, boolean agentSelected, String selectedModel) {
        return featureEnabled && agentSelected && isAgentCapableModel(selectedModel);
    }

    /** True when the selected model routes to Claude (non-prefixed model ids). */
    static boolean isClaudeModel(String selectedModel) {
        if (selectedModel == null || selectedModel.isEmpty()) {
            return true;
        }
        return !selectedModel.startsWith("openai:")
                && !selectedModel.startsWith("ollama:")
                && !selectedModel.startsWith("deepseek:")
                && !selectedModel.startsWith("google:")
                && !selectedModel.startsWith("grok:")
                && !selectedModel.startsWith("openrouter:")
                && !selectedModel.startsWith("meta:")
                && !selectedModel.startsWith("bedrock:")
                && !selectedModel.startsWith("apple:")
                && !selectedModel.startsWith("free:")
                && !selectedModel.startsWith("codex:")
                && !selectedModel.startsWith("claude-code:")
                && !selectedModel.startsWith("opencode:");
    }

    /** Arguments after the leading command separator, or an empty string. */
    static String commandArguments(String message) {
        String trimmedMessage = trimCommandWhitespace(message);
        int spaceIndex = firstCommandSeparatorIndex(trimmedMessage);
        return spaceIndex == -1 ? "" : trimCommandWhitespace(trimmedMessage.substring(spaceIndex + 1));
    }

    /**
     * Extracts the leading @command token, with /load as an alias for @load.
     *
     * @param message the raw input message
     * @return the @command token, or "" if none
     */
    static String getCommand(String message) {
        String trimmed = trimCommandWhitespace(message);
        int spaceIndex = firstCommandSeparatorIndex(trimmed);
        String token = spaceIndex == -1 ? trimmed : trimmed.substring(0, spaceIndex);
        if ("/load".equals(token)) {
            return "@load";
        }
        return token.startsWith("@") ? token : "";
    }

    private static int firstCommandSeparatorIndex(String message) {
        for (int i = 0; i < message.length(); i++) {
            if (isCommandWhitespace(message.charAt(i))) {
                return i;
            }
        }
        return -1;
    }

    private static String trimCommandWhitespace(String message) {
        int start = 0;
        int end = message.length();
        while (start < end && isCommandWhitespace(message.charAt(start))) {
            start++;
        }
        while (end > start && isCommandWhitespace(message.charAt(end - 1))) {
            end--;
        }
        return message.substring(start, end);
    }

    private static boolean isCommandWhitespace(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c);
    }

    static String normalizeUnicodeSpaces(String message) {
        StringBuilder normalized = new StringBuilder(message.length());
        for (int i = 0; i < message.length(); i++) {
            char c = message.charAt(i);
            normalized.append(Character.isSpaceChar(c) ? ' ' : c);
        }
        return normalized.toString();
    }
}
