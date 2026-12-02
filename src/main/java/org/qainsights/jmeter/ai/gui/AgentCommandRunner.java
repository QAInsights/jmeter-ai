package org.qainsights.jmeter.ai.gui;

import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.function.Function;

import javax.swing.SwingWorker;

import org.qainsights.jmeter.ai.agent.AgentRunListeners;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.agent.loop.AgentLoop;
import org.qainsights.jmeter.ai.agent.loop.AssistantTurn;
import org.qainsights.jmeter.ai.cli.CliProviderException;
import org.qainsights.jmeter.ai.service.AiService;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.ProviderErrors;
import org.qainsights.jmeter.ai.utils.RateLimitErrors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs the agentic tool-calling loop for a message on a SwingWorker, streaming
 * each tool call/result line into the chat, then replaying the final summary
 * token-by-token (if {@code jmeter.ai.streaming.enabled}) via the same
 * simulated-streaming UI as the plain chat path. On any failure it degrades to a
 * plain (non-agentic) AI answer so the user is never left with a dead end.
 * Extracted from {@link CommandDispatcher} to keep it under the file-size limit.
 */
final class AgentCommandRunner {

    private static final Logger log = LoggerFactory.getLogger(AgentCommandRunner.class);

    /** Delay between simulated stream tokens for the agent's final answer, in milliseconds. */
    private static final int FINAL_TEXT_TOKEN_DELAY_MS = 12;

    private final CommandCallback cb;
    private final TreeActivityGlowController glowController;
    private final Function<AiService, JMeterAgent> agentFactory;

    private static boolean isOpenRouterModel(String selectedModel) {
        return selectedModel != null && selectedModel.startsWith("openrouter:");
    }

    AgentCommandRunner(CommandCallback cb, TreeActivityGlowController glowController) {
        this(cb, glowController, JMeterAgent::forService);
    }

    AgentCommandRunner(CommandCallback cb, TreeActivityGlowController glowController,
                       Function<AiService, JMeterAgent> agentFactory) {
        this.cb = cb;
        this.glowController = glowController;
        this.agentFactory = agentFactory;
    }

    /** Tags a published chunk as either a tool progress line or a simulated final-text token. */
    private static final class AgentChunk {
        private final String text;
        private final boolean token;

        private AgentChunk(String text, boolean token) {
            this.text = text;
            this.token = token;
        }

        static AgentChunk progress(String text) {
            return new AgentChunk(text, false);
        }

        static AgentChunk token(String text) {
            return new AgentChunk(text, true);
        }

        String getText() {
            return text;
        }

        boolean isToken() {
            return token;
        }
    }

    /**
     * Extracts a tool call's {@code element_id} argument, if it has one, for
     * {@link TreeActivityGlowController#onToolCallStarted}. Tools with no such
     * argument (e.g. {@code run_test}, {@code save_plan}) pass {@code null}, which
     * the controller resolves to the Test Plan node as a generic activity cue.
     */
    static String elementIdOf(AssistantTurn.ToolCall call) {
        java.util.Map<String, Object> args = call.getArguments();
        if (args == null) {
            return null;
        }
        for (String key : List.of("element_id", "parent_id", "new_parent_id")) {
            Object id = args.get(key);
            if (id != null && !String.valueOf(id).isBlank()) {
                return String.valueOf(id);
            }
        }
        return null;
    }

    private static java.util.Map<String, org.qainsights.jmeter.ai.fix.PlanDiff.ElementSnapshot> captureTreeSnapshot() {
        org.apache.jmeter.gui.GuiPackage gui = org.apache.jmeter.gui.GuiPackage.getInstance();
        if (gui == null || gui.getTreeModel() == null) {
            return null;
        }
        try {
            return org.qainsights.jmeter.ai.fix.PlanDiff.snapshot(gui.getTreeModel().getTestPlan());
        } catch (Exception e) {
            log.debug("Could not snapshot test plan before agent run", e);
            return null;
        }
    }

    private static java.io.File capturePlanBackup(org.qainsights.jmeter.ai.fix.PlanBackup backups) {
        if (org.apache.jmeter.gui.GuiPackage.getInstance() == null) {
            return null;
        }
        try {
            return backups.backup();
        } catch (Exception e) {
            log.debug("Could not create pre-agent plan backup", e);
            return null;
        }
    }

    private static String formatDiffSummary(org.qainsights.jmeter.ai.fix.PlanDiff diff) {
        List<String> parts = new ArrayList<>();
        if (!diff.added().isEmpty()) {
            parts.add(diff.added().size() + " added");
        }
        if (!diff.modified().isEmpty()) {
            parts.add(diff.modified().size() + " modified");
        }
        if (!diff.removed().isEmpty()) {
            parts.add(diff.removed().size() + " removed");
        }
        return "Plan changes: " + String.join(" \u00B7 ", parts);
    }

    void run(String message) {
        log.info("Processing message via agent loop");
        cb.setLastCommandType("NONE");
        cb.setInputEnabled(false);
        cb.removeLoadingIndicator();

        // The current message was just appended as the last entry; everything before
        // it is prior conversation context to seed the agent with multi-turn memory.
        List<String> history = cb.getConversationHistory();
        List<String> priorTurns = history.size() > 1
                ? cb.resolveAttachmentMarkers(new ArrayList<>(history.subList(0, history.size() - 1)))
                : Collections.<String>emptyList();

        boolean streamFinalText = AiConfig.isStreamingEnabled();
        String selectedModel = cb.getSelectedModel();
        java.util.concurrent.atomic.AtomicBoolean offeredFix = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicBoolean mutatedPlan = new java.util.concurrent.atomic.AtomicBoolean();
        org.qainsights.jmeter.ai.fix.PlanBackup backups = new org.qainsights.jmeter.ai.fix.PlanBackup();
        java.io.File backupFile = capturePlanBackup(backups);
        java.util.Map<String, org.qainsights.jmeter.ai.fix.PlanDiff.ElementSnapshot> beforeSnapshot = captureTreeSnapshot();

        SwingWorker<String, AgentChunk> worker = new SwingWorker<>() {
            @Override
            protected String doInBackground() {
                try {
                    AiService service = cb.resolveAiService(selectedModel);
                    JMeterAgent agent = agentFactory.apply(service);
                    if (agent == null) {
                        return finish("Agent mode currently supports Claude, OpenAI, Google Gemini, DeepSeek, Grok, OpenRouter, "
                                + "Meta Muse, Codex, Claude Code and OpenCode models only. "
                                + "Select one of those and retry.");
                    }
                    AgentLoop.AgentResult result;
                    try {
                        String resolvedMessage = cb.resolveAttachmentMarkers(List.of(message)).get(0);
                        result = agent.run(resolvedMessage, message, priorTurns,
                                new AgentRunListeners(
                                        line -> publish(AgentChunk.progress(line)),
                                        call -> {
                                            if (AgentLoop.isPlanEditingTool(call.getName())) {
                                                mutatedPlan.set(true);
                                            }
                                            glowController.onToolCallStarted(elementIdOf(call));
                                        },
                                        reasoning -> cb.appendReasoningToken(reasoning),
                                        notice -> cb.appendJevRoute(notice, selectedModel),
                                        triage -> cb.appendJevTriage(triage, selectedModel),
                                        summary -> offeredFix.set(summary.getFailureCount() > 0)),
                                cancelled::get);
                    } finally {
                        glowController.onRunFinished();
                    }
                    Telemetry.record(result.isCompleted()
                            ? TelemetryFeature.OUTCOME_COMPLETED : TelemetryFeature.OUTCOME_STEP_LIMIT);
                    Telemetry.recordAgentSteps(result.getIterations());
                    String summary = result.getFinalText();
                    if (!result.isCompleted()) {
                        summary = (summary.isEmpty() ? "" : summary + "\n\n")
                                + "[Agent stopped after reaching the step limit.]";
                    }
                    return finish(summary.isEmpty() ? "Done." : summary);
                } catch (CliProviderException cliError) {
                    // The provider itself is unusable (CLI missing, not signed in,
                    // timed out): retrying as plain chat would just pay for the same
                    // failure twice, so surface the message the provider wrote.
                    Telemetry.record(TelemetryFeature.OUTCOME_ERROR);
                    log.warn("Agent run aborted: {}", cliError.getMessage());
                    return finish("Error: " + cliError.getMessage());
                } catch (RuntimeException agentError) {
                    if (isCancelled() || cancelled.get()) {
                        return "";
                    }
                    if (RateLimitErrors.isRateLimited(agentError)) {
                        Telemetry.record(TelemetryFeature.OUTCOME_ERROR);
                        Telemetry.recordError(agentError);
                        // Falling back to plain chat would spend more of the same exhausted quota.
                        log.warn("Agent run aborted by rate limit: {}", agentError.getMessage());
                        return finish("Error: " + RateLimitErrors.describe(agentError));
                    }
                    String provider = isOpenRouterModel(selectedModel) ? "openrouter" : null;
                    if (ProviderErrors.isConfigurationError(agentError, provider)) {
                        Telemetry.record(TelemetryFeature.OUTCOME_ERROR);
                        // A rejected key or unknown model fails plain chat the same way.
                        log.warn("Agent run aborted by provider configuration error: {}",
                                agentError.getMessage());
                        return finish(ProviderErrors.describe(agentError, "running the agent", true, provider));
                    }
                    if (mutatedPlan.get()) {
                        Telemetry.record(TelemetryFeature.OUTCOME_ERROR);
                        Telemetry.recordError(agentError);
                        log.error("Agent loop failed after modifying test plan; skipping plain-chat fallback", agentError);
                        return finish("Error: The agent stopped after modifying the test plan ("
                                + agentError.getMessage() + "). Use Undo changes below to restore the previous plan.");
                    }
                    Telemetry.record(TelemetryFeature.OUTCOME_FALLBACK);
                    Telemetry.recordError(agentError);
                    log.error("Agent loop failed, degrading to plain AI response", agentError);
                    publish(AgentChunk.progress("[Agent error: " + agentError.getMessage()
                            + " - falling back to a plain answer.]"));
                    return finish(cb.getAiResponse(message));
                }
            }

            /** Replays the final text token-by-token (if enabled) before returning it as-is. */
            private String finish(String finalText) {
                if (streamFinalText) {
                    for (String chunk : TextChunker.chunk(finalText)) {
                        publish(AgentChunk.token(chunk));
                        try {
                            Thread.sleep(FINAL_TEXT_TOKEN_DELAY_MS);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                }
                return finalText;
            }

            @Override
            protected void process(List<AgentChunk> chunks) {
                if (isCancelled()) {
                    return;
                }
                for (AgentChunk chunk : chunks) {
                    if (chunk.isToken()) {
                        cb.appendStreamToken(chunk.getText());
                    } else {
                        cb.appendToolActivity(chunk.getText());
                    }
                }
            }

            @Override
            protected void done() {
                if (isCancelled()) {
                    return;
                }
                cb.hideStopButton();
                try {
                    String response = get();
                    if (streamFinalText) {
                        cb.onStreamComplete(response);
                    } else {
                        cb.onWorkerSuccess(response);
                    }
                    cb.addToConversationHistory(response);
                    if (offeredFix.get()) {
                        cb.offerMakeItPass();
                    }
                    attachUndoFooterIfChanged(backups, backupFile, beforeSnapshot, mutatedPlan.get());
                } catch (InterruptedException | ExecutionException e) {
                    Telemetry.record(TelemetryFeature.OUTCOME_ERROR);
                    cb.onWorkerError("Error running the agent", e,
                            ProviderErrors.describe(e, "running the agent", true,
                                    isOpenRouterModel(selectedModel) ? "openrouter" : null));
                }
            }
        };
        cb.setCancelHandle(() -> {
            cancelled.set(true);
            org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner.stopActive(true);
            worker.cancel(true);
            attachUndoFooterIfChanged(backups, backupFile, beforeSnapshot, mutatedPlan.get());
        });
        cb.showStopButton();
        worker.execute();
    }

    private void attachUndoFooterIfChanged(
            org.qainsights.jmeter.ai.fix.PlanBackup backups,
            java.io.File backupFile,
            java.util.Map<String, org.qainsights.jmeter.ai.fix.PlanDiff.ElementSnapshot> beforeSnapshot,
            boolean mutatedPlan) {
        if (backupFile == null) {
            return;
        }
        java.util.Map<String, org.qainsights.jmeter.ai.fix.PlanDiff.ElementSnapshot> afterSnapshot = captureTreeSnapshot();
        if (beforeSnapshot != null && afterSnapshot != null) {
            org.qainsights.jmeter.ai.fix.PlanDiff diff =
                    org.qainsights.jmeter.ai.fix.PlanDiff.between(beforeSnapshot, afterSnapshot);
            if (!diff.added().isEmpty() || !diff.removed().isEmpty() || !diff.modified().isEmpty()) {
                cb.appendAgentUndoFooter(formatDiffSummary(diff), () -> restoreBackup(backups, backupFile));
                return;
            }
        } else if (mutatedPlan) {
            cb.appendAgentUndoFooter("Test plan modified by agent", () -> restoreBackup(backups, backupFile));
            return;
        }
        backups.unpin(backupFile);
    }

    private boolean restoreBackup(org.qainsights.jmeter.ai.fix.PlanBackup backups, java.io.File backupFile) {
        if (!backupFile.isFile()) {
            cb.appendMessageToChat("The pre-agent plan backup is no longer available.");
            return false;
        }
        try {
            backups.restoreAndCheckSavedFileChanged(backupFile);
            backups.unpin(backupFile);
            cb.appendMessageToChat("Restored the test plan to its state before the agent run.");
            return true;
        } catch (Exception e) {
            cb.appendErrorMessageToChat("Could not undo agent changes", e);
            return false;
        }
    }
}
