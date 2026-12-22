package org.qainsights.jmeter.ai.gui;

import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import javax.swing.SwingWorker;

import org.qainsights.jmeter.ai.service.usage.SpendLedger;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.qainsights.jmeter.ai.agent.AgentReviewMode;
import org.qainsights.jmeter.ai.agent.AgentRunListeners;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.agent.jmeter.EdtExecutor;
import org.qainsights.jmeter.ai.agent.jmeter.InteractivePlanReview;
import org.qainsights.jmeter.ai.agent.jmeter.OwnedGuiTestRun;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunController;
import org.qainsights.jmeter.ai.agent.loop.AgentLoop;
import org.qainsights.jmeter.ai.agent.loop.AssistantTurn;
import org.qainsights.jmeter.ai.agent.tool.handlers.ParameterizeValuesHandler;
import org.qainsights.jmeter.ai.cli.CliProviderException;
import org.qainsights.jmeter.ai.fix.PlanBackup;
import org.qainsights.jmeter.ai.gui.ds.DsConfirm;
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
    private final TestRunController testRunController;

    static void closePricing(AutoCloseable pricing) {
        if (pricing != null) {
            try {
                pricing.close();
            } catch (Exception e) {
                // the handle only clears a thread-local
            }
        }
    }

    private static boolean isOpenRouterModel(String selectedModel) {
        return selectedModel != null && selectedModel.startsWith("openrouter:");
    }

    AgentCommandRunner(CommandCallback cb, TreeActivityGlowController glowController) {
        this(cb, glowController, JMeterAgent::forService);
    }

    AgentCommandRunner(CommandCallback cb, TreeActivityGlowController glowController,
                       Function<AiService, JMeterAgent> agentFactory) {
        this(cb, glowController, agentFactory, OwnedGuiTestRun.live());
    }

    AgentCommandRunner(CommandCallback cb, TreeActivityGlowController glowController,
                       Function<AiService, JMeterAgent> agentFactory, TestRunController testRunController) {
        this.cb = cb;
        this.glowController = glowController;
        this.agentFactory = agentFactory;
        this.testRunController = testRunController;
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
        GuiPackage gui = GuiPackage.getInstance();
        if (gui == null || gui.getTreeModel() == null) {
            return null;
        }
        try {
            return org.qainsights.jmeter.ai.fix.PlanDiff.snapshotWithNodeIdentity(gui.getTreeModel().getTestPlan());
        } catch (Exception e) {
            log.debug("Could not snapshot test plan before agent run", e);
            return null;
        }
    }

    private static java.io.File capturePlanBackup(org.qainsights.jmeter.ai.fix.PlanBackup backups) {
        if (GuiPackage.getInstance() == null) {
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

    private static boolean changesPlan(AssistantTurn.ToolCall call) {
        return AgentLoop.isPlanEditingTool(call.getName())
                || (ParameterizeValuesHandler.PARAMETERIZE_VALUES.equals(call.getName())
                        && call.getArguments() != null
                        && ParameterizeValuesHandler.writesFile(call.getArguments()));
    }

    void run(String message) {
        log.info("Processing message via agent loop");
        BooleanSupplier stillCurrent = cb.beginAgentUndoScope();
        cb.setLastCommandType("NONE");
        cb.setInputEnabled(false);

        // The current message was just appended as the last entry; everything before
        // it is prior conversation context to seed the agent with multi-turn memory.
        List<String> history = cb.getPriorProviderHistory();
        List<String> priorTurns = history.isEmpty() ? List.of() : cb.resolveAttachmentMarkers(history);
        String undoReminder = cb.getAgentUndoReminder();

        boolean streamFinalText = AiConfig.isStreamingEnabled();
        String selectedModel = cb.getSelectedModel();
        String provider = isOpenRouterModel(selectedModel) ? "openrouter" : null;
        AtomicBoolean offeredFix = new AtomicBoolean();
        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicBoolean attemptedPlanEdit = new AtomicBoolean();
        AtomicBoolean attemptedUnstagedEdit = new AtomicBoolean();
        AtomicBoolean editedPlan = new AtomicBoolean();
        AtomicBoolean failed = new AtomicBoolean();
        AgentReviewMode mode = cb.getAgentReviewMode();
        TranscriptPlanReviewer reviewer = new TranscriptPlanReviewer(cb, glowController::clear);
        InteractivePlanReview review = new InteractivePlanReview(
                mode == null ? AgentReviewMode.configured() : mode, reviewer, glowController::onPlanApplied);
        org.qainsights.jmeter.ai.fix.PlanBackup backups = new org.qainsights.jmeter.ai.fix.PlanBackup();
        AtomicReference<Thread> runningThread = new AtomicReference<>();

        SwingWorker<String, AgentChunk> worker = new SwingWorker<>() {
            private java.io.File backupFile;
            private String beforeHash;
            private java.util.Map<String, org.qainsights.jmeter.ai.fix.PlanDiff.ElementSnapshot> beforeSnapshot;
            private TelemetryFeature outcome;
            private int agentSteps;

            @Override
            protected String doInBackground() {
                synchronized (runningThread) {
                    if (cancelled.get()) {
                        return "";
                    }
                    runningThread.set(Thread.currentThread());
                }
                try {
                    return runAgent();
                } finally {
                    synchronized (runningThread) {
                        runningThread.set(null);
                    }
                }
            }

            private String runAgent() {
                try {
                    AiService service = cb.resolveAiService(selectedModel);
                    JMeterAgent agent = agentFactory.apply(service);
                    if (agent == null) {
                        failed.set(true);
                        return finish("Agent mode currently supports Claude, OpenAI, Google Gemini, DeepSeek, Grok, OpenRouter, "
                                + "Meta Muse, Codex, Claude Code and OpenCode models only. "
                                + "Select one of those and retry.");
                    }
                    backupFile = capturePlanBackup(backups);
                    if (backupFile != null && !cancelled.get()) {
                        beforeHash = PlanBackup.backupTreeHash(backupFile);
                        EdtExecutor.swing().run(() -> beforeSnapshot = captureTreeSnapshot());
                    }
                    if (cancelled.get()) {
                        return "";
                    }
                    AgentLoop.AgentResult result;
                    AutoCloseable pricing = null;
                    try {
                        String resolvedMessage = cb.resolveAttachmentMarkers(List.of(message)).get(0);
                        if (undoReminder != null && !undoReminder.isBlank()) {
                            resolvedMessage = undoReminder + "\n\n" + resolvedMessage;
                        }
                        Telemetry.record(switch (review.mode()) {
                            case REVIEW -> TelemetryFeature.AGENTRUN_MODE_REVIEW;
                            case AUTO_EDITS -> TelemetryFeature.AGENTRUN_MODE_AUTO_EDITS;
                            case FULL_AUTO -> TelemetryFeature.AGENTRUN_MODE_FULL_AUTO;
                        });
                        pricing = SpendLedger.pricingRunAs(selectedModel);
                        result = agent.run(resolvedMessage, message, priorTurns,
                                new AgentRunListeners(
                                        line -> publish(AgentChunk.progress(line)),
                                        call -> {
                                            if (changesPlan(call)) {
                                                attemptedPlanEdit.set(true);
                                            }
                                            if (!InteractivePlanReview.stages(call.getName())) {
                                                if (changesPlan(call)) {
                                                    attemptedUnstagedEdit.set(true);
                                                }
                                                if (!InteractivePlanReview.readsProposal(call.getName())) {
                                                    glowController.onToolCallStarted(elementIdOf(call));
                                                }
                                            }
                                        },
                                        reasoning -> {
                                            if (!cancelled.get()) {
                                                cb.appendReasoningToken(reasoning);
                                            }
                                        },
                                        notice -> {
                                            if (!cancelled.get()) {
                                                cb.appendJevRoute(notice, selectedModel);
                                            }
                                        },
                                        triage -> {
                                            if (!cancelled.get()) {
                                                cb.appendJevTriage(triage, selectedModel);
                                            }
                                        },
                                        summary -> offeredFix.set(summary.getFailureCount() > 0),
                                        (call, outcome) -> {
                                            if (outcome.isError()) {
                                                return;
                                            }
                                            if (changesPlan(call)) {
                                                editedPlan.set(true);
                                            }
                                        }, testRunController, review, cb::dialogParent,
                                        new TranscriptQuestionAsker(cb, cancelled::get),
                                        cb::findAttachedApiSource),
                                cancelled::get);
                    } finally {
                        closePricing(pricing);
                        glowController.onRunFinished();
                    }
                    outcome = result.isCompleted()
                            ? TelemetryFeature.OUTCOME_COMPLETED : TelemetryFeature.OUTCOME_STEP_LIMIT;
                    agentSteps = result.getIterations();
                    String summary = result.getFinalText();
                    if (!result.isCompleted()) {
                        failed.set(true);
                        summary = (summary.isEmpty() ? "" : summary + "\n\n")
                                + (result.isSpendLimited()
                                        ? "[Agent stopped: " + AgentLoop.SPEND_LIMIT_NOTICE + "]"
                                        : "[Agent stopped after reaching the step limit.]");
                    }
                    return finish(summary.isEmpty() ? "Done." : summary);
                } catch (RuntimeException agentError) {
                    if (cancelled.get()) {
                        return "";
                    }
                    failed.set(true);
                    if (agentError instanceof CliProviderException || RateLimitErrors.isRateLimited(agentError)
                            || ProviderErrors.isConfigurationError(agentError, provider)) {
                        throw agentError;
                    }
                    if (attemptedPlanEdit.get()) {
                        outcome = TelemetryFeature.OUTCOME_ERROR;
                        Telemetry.recordError(agentError);
                        log.error("Agent loop failed after attempting a plan edit; skipping plain-chat fallback", agentError);
                        return finish("Error: The agent stopped while editing the test plan ("
                                + agentError.getMessage() + ").");
                    }
                    Telemetry.recordError(agentError);
                    log.error("Agent loop failed, degrading to plain AI response", agentError);
                    publish(AgentChunk.progress("[Agent error: " + agentError.getMessage()
                            + " - falling back to a plain answer.]"));
                    String answer = cb.getAiResponse(message, selectedModel);
                    outcome = answer == null || answer.isBlank()
                            || answer.startsWith("Error:") || answer.startsWith("Error generating response:")
                            ? TelemetryFeature.OUTCOME_ERROR : TelemetryFeature.OUTCOME_FALLBACK;
                    return finish(answer);
                }
            }

            /** Replays the final text token-by-token (if enabled) before returning it as-is. */
            private String finish(String finalText) {
                if (streamFinalText) {
                    for (String chunk : TextChunker.chunk(finalText)) {
                        if (cancelled.get()) {
                            break;
                        }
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
                if (cancelled.get()) {
                    return;
                }
                cb.removeLoadingIndicator();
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
                try {
                    String response = get();
                    if (cancelled.get()) {
                        cb.requestFinished(false);
                        return;
                    }
                    if (outcome != null) {
                        Telemetry.record(outcome);
                    }
                    if (agentSteps > 0) {
                        Telemetry.recordAgentSteps(agentSteps);
                    }
                    if (failed.get()) {
                        cb.requestFinished(false);
                    }
                    cb.removeLoadingIndicator();
                    cb.hideStopButton();
                    if (streamFinalText) {
                        boolean completed = !failed.get() || outcome == TelemetryFeature.OUTCOME_FALLBACK;
                        if (completed) {
                            cb.onStreamComplete(response);
                        } else {
                            cb.onStreamIncomplete(response);
                        }
                        cb.addToConversationHistory(response, completed);
                    } else {
                        cb.onWorkerSuccess(response);
                        cb.addToConversationHistory(response);
                    }
                    if (offeredFix.get()) {
                        cb.offerMakeItPass();
                    }
                } catch (InterruptedException | ExecutionException e) {
                    if (cancelled.get()) {
                        cb.requestFinished(false);
                        return;
                    }
                    cb.removeLoadingIndicator();
                    cb.hideStopButton();
                    Telemetry.record(TelemetryFeature.OUTCOME_ERROR);
                    String errorMessage = e.getCause() instanceof CliProviderException cliError
                            ? "Error: " + cliError.getMessage()
                            : ProviderErrors.describe(e, "running the agent", true, provider);
                    cb.onWorkerError("Error running the agent", e,
                            errorMessage, selectedModel);
                } finally {
                    boolean current = stillCurrent == null || stillCurrent.getAsBoolean();
                    boolean needsRunUndo = attemptedUnstagedEdit.get() || review.appliedWithoutReview();
                    if (backupFile != null) {
                        if (needsRunUndo && current) {
                            attachUndoFooterIfChanged(backups, backupFile, beforeSnapshot, beforeHash, review, reviewer);
                        } else {
                            releaseBackup(backups, backupFile);
                        }
                    } else if (editedPlan.get() && current && (needsRunUndo || review.appliedGroups() == 0)) {
                        cb.appendMessageToChat("The agent changed the test plan, but a backup could not be created. "
                                + "Undo is unavailable for this run.");
                    }
                }
            }
        };
        cb.setCancelHandle(() -> {
            synchronized (runningThread) {
                cancelled.set(true);
                Thread thread = runningThread.get();
                if (thread != null) {
                    thread.interrupt();
                }
            }
            org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner.stopActive(true);
            testRunController.stopOwnedRun();
        });
        cb.showStopButton();
        worker.execute();
    }

    private void attachUndoFooterIfChanged(
            org.qainsights.jmeter.ai.fix.PlanBackup backups,
            java.io.File backupFile,
            java.util.Map<String, org.qainsights.jmeter.ai.fix.PlanDiff.ElementSnapshot> beforeSnapshot,
            String beforeHash,
            InteractivePlanReview review, TranscriptPlanReviewer reviewer) {
        String completedHash = FixCommandRunner.currentPlanTreeHash();
        String summary = null;
        int changedNodes = 0;
        java.util.Map<String, org.qainsights.jmeter.ai.fix.PlanDiff.ElementSnapshot> afterSnapshot = captureTreeSnapshot();
        if (beforeSnapshot != null && afterSnapshot != null) {
            org.qainsights.jmeter.ai.fix.PlanDiff diff =
                    org.qainsights.jmeter.ai.fix.PlanDiff.between(beforeSnapshot, afterSnapshot);
            changedNodes = diff.added().size() + diff.removed().size() + diff.modified().size();
            if (!diff.added().isEmpty() || !diff.removed().isEmpty() || !diff.modified().isEmpty()) {
                summary = formatDiffSummary(diff);
            }
        }
        if (summary == null && (beforeHash == null || completedHash == null || !beforeHash.equals(completedHash))) {
            summary = "Test plan modified by agent";
        }
        if (summary != null) {
            JMeterTreeNode completedRoot = currentPlanRoot();
            BooleanSupplier undo = () -> {
                boolean restored = restoreBackup(backups, backupFile, completedHash, completedRoot);
                if (restored) {
                    Telemetry.record(TelemetryFeature.REVIEW_RUN_UNDO);
                }
                return restored;
            };
            Runnable release = () -> releaseBackup(backups, backupFile);
            reviewer.useRunUndo();
            if (review.mode() == AgentReviewMode.FULL_AUTO) {
                cb.appendAgentRunSummary(Math.max(1, Math.max(changedNodes, review.appliedGroups())),
                        summary, undo, release);
            } else {
                cb.appendAgentUndoFooter(summary, undo, release);
            }
        } else {
            releaseBackup(backups, backupFile);
        }
    }

    private void releaseBackup(PlanBackup backups, java.io.File backupFile) {
        try {
            backups.unpin(backupFile);
        } catch (RuntimeException e) {
            log.warn("Could not prune released agent backup", e);
        }
    }

    private static JMeterTreeNode currentPlanRoot() {
        GuiPackage gui = GuiPackage.getInstance();
        if (gui == null || gui.getTreeModel() == null) {
            return null;
        }
        var roots = gui.getTreeModel().getTestPlan().list().iterator();
        return roots.hasNext() && roots.next() instanceof JMeterTreeNode root ? root : null;
    }

    private boolean restoreBackup(PlanBackup backups, java.io.File backupFile, String completedHash,
                                  JMeterTreeNode completedRoot) {
        if (!backupFile.isFile()) {
            cb.appendMessageToChat("The pre-agent plan backup is no longer available.");
            return false;
        }
        try {
            boolean currentPlanMatches = completedRoot != null && completedRoot == currentPlanRoot()
                    && backups.currentPlanMatches(backupFile);
            if (FixCommandRunner.needsUndoConfirmation(
                    currentPlanMatches, completedHash, FixCommandRunner.currentPlanTreeHash())) {
                String warning = currentPlanMatches
                        ? "The plan has changed since the agent finished. Undo also discards those changes."
                        : "The open test plan is different from the agent's original plan. Undo will replace it.";
                if (!DsConfirm.ask(cb.dialogParent(), "Undo agent changes", warning,
                        "Undo changes", "Keep changes", true)) {
                    return false;
                }
            }
            boolean savedFileChanged = backups.restoreAndCheckSavedFileChanged(backupFile);
            glowController.clear();
            cb.appendMessageToChat("Restored the test plan to its state before the agent run.");
            if (savedFileChanged) {
                cb.appendMessageToChat("Your saved file still has later changes. Save the plan to keep the undo.");
            }
            return true;
        } catch (Exception e) {
            cb.appendErrorMessageToChat("Could not undo agent changes", e);
            return false;
        }
    }
}
