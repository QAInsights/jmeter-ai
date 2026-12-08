package org.qainsights.jmeter.ai.gui;

import java.awt.event.ActionEvent;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import javax.swing.SwingWorker;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.action.ActionNames;
import org.apache.jmeter.gui.action.ActionRouter;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.ListedHashTree;
import org.qainsights.jmeter.ai.agent.AgentRunListeners;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.agent.jmeter.EdtExecutor;
import org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner;
import org.qainsights.jmeter.ai.agent.jmeter.TestResultsRunner;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunController;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunSummary;
import org.qainsights.jmeter.ai.agent.loop.AgentLoop;
import org.qainsights.jmeter.ai.agent.tool.ToolRegistry;
import org.qainsights.jmeter.ai.fix.FixListeners;
import org.qainsights.jmeter.ai.fix.FixReport;
import org.qainsights.jmeter.ai.fix.FixResult;
import org.qainsights.jmeter.ai.fix.HostConfirmation;
import org.qainsights.jmeter.ai.fix.PlanBackup;
import org.qainsights.jmeter.ai.fix.PlanDiff;
import org.qainsights.jmeter.ai.gui.FirstRunWizardCard.ProviderChoice;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.service.AiService;
import org.qainsights.jmeter.ai.service.HistoryWindow;
import org.qainsights.jmeter.ai.service.StarterAiService;
import org.qainsights.jmeter.ai.service.firstrun.FirstRunState;
import org.qainsights.jmeter.ai.service.firstrun.FirstRunTarget;
import org.qainsights.jmeter.ai.service.firstrun.FirstRunTools;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * SwingWorker-backed runner for Step 3 of H1 Guided First Run: runs either the
 * single granted Free Agent run ({@link JMeterAgent#forStarterFirstRun}) or a
 * connected Agent provider, executes only newly created Thread Groups via
 * {@link TestPlanRunner#runSubtree}, and finishes on an M3 {@link FixResultCard}.
 */
final class GuidedFirstRunRunner {

    private static final Logger log = LoggerFactory.getLogger(GuidedFirstRunRunner.class);
    private static final int FREE_AGENT_MAX_ITERATIONS = 10;
    private static final long TEST_TIMEOUT_SECONDS = 30L;
    private static final AtomicReference<Object> ACTIVE_RUN_TOKEN = new AtomicReference<>();

    interface PlanEnvironment {
        boolean hasPlan();

        HashTree liveTree();

        File backup();

        void unpin(File backup);

        boolean currentPlanMatches(File backup);

        boolean restoreAndCheckSavedFileChanged(File backup);

        String currentTreeHash();

        void saveAs();

        List<String> ensureListeners();

        void deliverResults();

        TestResultsRunner scopedRunner(
                Set<JMeterTreeNode> preExistingGroups,
                AtomicReference<List<SampleResult>> capturedSamples);

        ToolRegistry createRegistry(
                TestResultsRunner scopedRunner,
                Consumer<TestRunSummary> capturedSummary);

        File writeReport(FixResult result) throws IOException;
    }

    private final CommandCallback cb;
    private final Function<AiService, JMeterAgent> agentFactory;
    private final Supplier<StarterAiService> starterSupplier;
    private final FirstRunState firstRunState;
    private final TestRunController testRunController;
    private final TreeActivityGlowController glowController;
    private final Function<String, Boolean> customHostConfirmer;
    private final Supplier<PlanEnvironment> envFactory;

    GuidedFirstRunRunner(
            CommandCallback cb,
            Function<AiService, JMeterAgent> agentFactory,
            FirstRunState firstRunState,
            TreeActivityGlowController glowController) {
        this(cb, agentFactory,
                () -> StarterAiService.isEnabled() ? new StarterAiService() : null,
                firstRunState, TestRunController.live(), glowController,
                host -> {
                    GuiPackage gui = GuiPackage.getInstance();
                    java.awt.Component parent = gui == null ? null : gui.getMainFrame();
                    return HostConfirmation.confirm(parent, Set.of(host));
                },
                LivePlanEnvironment::new);
    }

    GuidedFirstRunRunner(
            CommandCallback cb,
            Function<AiService, JMeterAgent> agentFactory,
            Supplier<StarterAiService> starterSupplier,
            FirstRunState firstRunState,
            TestRunController testRunController,
            TreeActivityGlowController glowController,
            Function<String, Boolean> customHostConfirmer,
            Supplier<PlanEnvironment> envFactory) {
        this.cb = cb;
        this.agentFactory = agentFactory;
        this.starterSupplier = starterSupplier;
        this.firstRunState = firstRunState;
        this.testRunController = testRunController;
        this.glowController = glowController;
        this.customHostConfirmer = customHostConfirmer;
        this.envFactory = envFactory;
    }

    void run(ProviderChoice choice, FirstRunTarget target, Runnable connectProvider) {
        FirstRunTarget effectiveTarget = target != null ? target : FirstRunTarget.demoTarget();
        PlanEnvironment env = envFactory.get();
        cb.setLastCommandType("NONE");
        cb.setInputEnabled(false);
        cb.removeLoadingIndicator();

        if (testRunController.isRunning()) {
            finishWithMessage("A test is already running. Stop it before starting Guided First Run.");
            return;
        }
        if (!env.hasPlan()) {
            finishWithMessage("Open a JMeter test plan before starting Guided First Run.");
            return;
        }
        if (!JMeterAgent.isEnabled()) {
            finishWithMessage("Guided First Run requires Agent Mode. Enable it in JMeter settings, then retry.");
            return;
        }

        boolean isFree = choice == ProviderChoice.FREE_AGENT;
        StarterAiService starter = null;
        JMeterAgent agent;
        if (isFree) {
            if (!StarterAiService.isEnabled()) {
                finishWithMessage("Feather Wand Free is disabled in settings. Connect a provider to continue.");
                return;
            }
            if (firstRunState.isStarterAgentRunUsed()) {
                finishWithMessage("Your 1 free Agent run has already been used. Connect a provider for unlimited Agent Mode.");
                return;
            }
            starter = starterSupplier.get();
            if (starter == null) {
                finishWithMessage("Feather Wand Free is currently unavailable. Connect a provider to continue.");
                return;
            }
            agent = JMeterAgent.forStarterFirstRun(starter, FREE_AGENT_MAX_ITERATIONS);
        } else {
            AiService service = cb.resolveAiService(cb.getSelectedModel());
            agent = agentFactory == null ? null : agentFactory.apply(service);
            if (agent == null) {
                finishWithMessage("Guided First Run requires an Agent Mode provider. Connect Claude, OpenAI, Gemini, "
                        + "DeepSeek, Grok, OpenRouter, Meta Muse, or a CLI provider.");
                return;
            }
        }

        if (!isFree && effectiveTarget.kind() == FirstRunTarget.Kind.CUSTOM_URL
                && !Boolean.TRUE.equals(customHostConfirmer.apply(effectiveTarget.host()))) {
            finishWithMessage("Guided First Run was cancelled. No requests were sent.");
            return;
        }

        if (isFree && starter.showPrivacyNotice()) {
            cb.appendMessageToChat(StarterAiService.PRIVACY_NOTICE);
        }

        Telemetry.record(effectiveTarget.kind() == FirstRunTarget.Kind.DEMO
                ? TelemetryFeature.FIRST_RUN_STARTED_DEMO
                : TelemetryFeature.FIRST_RUN_STARTED_URL);

        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicReference<Thread> workerThread = new AtomicReference<>();
        Object runToken = new Object();
        ACTIVE_RUN_TOKEN.set(runToken);

        SwingWorker<FixResult, String> worker = new SwingWorker<>() {
            @Override
            protected FixResult doInBackground() {
                workerThread.set(Thread.currentThread());
                try {
                    return executeGuidedRun(env, agent, effectiveTarget, isFree, cancelled, this::publish);
                } finally {
                    workerThread.set(null);
                    if (glowController != null) {
                        glowController.onRunFinished();
                    }
                }
            }

            @Override
            protected void process(List<String> lines) {
                lines.forEach(cb::appendToolActivity);
            }

            @Override
            protected void done() {
                boolean activeRun = ACTIVE_RUN_TOKEN.compareAndSet(runToken, null);
                if (activeRun) {
                    cb.hideStopButton();
                    cb.setCancelHandle(null);
                    cb.setInputEnabled(true);
                }
                try {
                    FixResult result = get();
                    env.deliverResults();
                    try {
                        result.setReportFile(env.writeReport(result));
                    } catch (IOException e) {
                        cb.appendErrorMessageToChat("Could not write the Guided First Run report", e);
                    }
                    if (!result.hasUndoableChanges()) {
                        env.unpin(result.backupFile());
                    }
                    if (result.status() != FixResult.Status.CANCELLED && result.afterTotal() > 0) {
                        firstRunState.markCompleted();
                        Telemetry.record(TelemetryFeature.FIRST_RUN_COMPLETED);
                    }
                    String completedTreeHash = result.hasUndoableChanges() ? env.currentTreeHash() : null;
                    cb.addToConversationHistory(buildHistorySummary(result));
                    cb.appendFixResult(result,
                            () -> runUndoAction("Could not undo Guided First Run", () -> {
                                File backup = result.backupFile();
                                if (backup == null || !backup.isFile()) {
                                    cb.appendMessageToChat(
                                            "The Guided First Run backup is missing. Undo all is unavailable.");
                                    return false;
                                }
                                String currentTreeHash = env.currentTreeHash();
                                boolean treeChanged = FixCommandRunner.treeChanged(completedTreeHash, currentTreeHash);
                                boolean currentPlanMatches = env.currentPlanMatches(backup);
                                if (FixCommandRunner.needsUndoConfirmation(currentPlanMatches,
                                        completedTreeHash, currentTreeHash)
                                        && !confirmUndoPlanChange(currentPlanMatches, treeChanged)) {
                                    return false;
                                }
                                boolean savedFileChanged = env.restoreAndCheckSavedFileChanged(backup);
                                env.unpin(backup);
                                if (savedFileChanged) {
                                    cb.appendMessageToChat("Your saved file still has the Guided First Run changes. "
                                            + "Save the plan to keep the undo.");
                                }
                                return true;
                            }),
                            () -> runCardAction("Could not save the test plan", env::saveAs),
                            () -> runCardAction("Could not release Guided First Run backup",
                                    () -> env.unpin(result.backupFile())),
                            connectProvider);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    log.warn("Guided First Run was interrupted", e);
                } catch (ExecutionException e) {
                    if (FixCommandRunner.isCancellationFailure(cancelled.get(), e.getCause())) {
                        if (activeRun) {
                            log.debug("Guided First Run was cancelled", e);
                            finishWithMessage("Guided First Run was cancelled.");
                        }
                    } else {
                        cb.appendErrorMessageToChat("Guided First Run failed", asException(e.getCause()));
                        cb.addToConversationHistory(HistoryWindow.FAILED_REPLY);
                        if (isFree && connectProvider != null) {
                            cb.appendConnectProviderAction(connectProvider);
                        }
                    }
                } catch (CancellationException e) {
                    cb.appendErrorMessageToChat("Guided First Run was cancelled", e);
                    cb.addToConversationHistory(HistoryWindow.FAILED_REPLY);
                }
            }
        };

        cb.setCancelHandle(() -> {
            if (ACTIVE_RUN_TOKEN.get() != runToken) {
                return;
            }
            cancelled.set(true);
            TestPlanRunner.stopActive(true);
            Thread thread = workerThread.get();
            if (thread != null) {
                thread.interrupt();
            }
        });
        cb.showStopButton();
        worker.execute();
    }

    private FixResult executeGuidedRun(
            PlanEnvironment env,
            JMeterAgent agent,
            FirstRunTarget target,
            boolean isFree,
            AtomicBoolean cancelled,
            Consumer<String> progress) {
        HashTree initialTree = env.liveTree();
        Set<JMeterTreeNode> preExistingGroups = collectThreadGroupNodes(initialTree);
        Map<String, PlanDiff.ElementSnapshot> beforeSnapshot = PlanDiff.snapshotWithNodeIdentity(initialTree);
        File backup = env.backup();

        AtomicReference<TestRunSummary> capturedSummary = new AtomicReference<>();
        AtomicReference<List<SampleResult>> capturedSamples = new AtomicReference<>(List.of());
        AtomicBoolean anyToolExecuted = new AtomicBoolean();

        TestResultsRunner scopedRunner = env.scopedRunner(preExistingGroups, capturedSamples);
        ToolRegistry registry = env.createRegistry(scopedRunner, capturedSummary::set);
        AgentRunListeners listeners = new AgentRunListeners(
                progress,
                call -> {
                    anyToolExecuted.set(true);
                    if (glowController != null) {
                        glowController.onToolCallStarted(AgentCommandRunner.elementIdOf(call));
                    }
                },
                null, null, null);

        AgentLoop.AgentResult agentResult;
        try {
            agentResult = agent.runRestricted(
                    FirstRunTools.buildUserPrompt(target),
                    registry,
                    FirstRunTools.buildExtraInstructions(target, isFree),
                    listeners,
                    cancelled::get);
        } finally {
            if (isFree && anyToolExecuted.get()) {
                firstRunState.markStarterAgentRunUsed();
            }
        }

        if (!cancelled.get()) {
            env.ensureListeners();
        }

        PlanDiff afterDiff = PlanDiff.between(beforeSnapshot, PlanDiff.snapshotWithNodeIdentity(env.liveTree()));
        if (!cancelled.get() && capturedSummary.get() == null && hasAddedSampler(afterDiff)) {
            progress.accept("Running newly built plan to verify results…");
            capturedSummary.set(scopedRunner.run(TEST_TIMEOUT_SECONDS));
            afterDiff = PlanDiff.between(beforeSnapshot, PlanDiff.snapshotWithNodeIdentity(env.liveTree()));
        }

        TestRunSummary summary = capturedSummary.get();
        List<SampleResult> samples = capturedSamples.get() == null ? List.of() : capturedSamples.get();
        FixResult.Status status = resolveStatus(cancelled.get(), summary);
        int afterTotal = summary == null ? 0 : summary.getTotalSamples();
        int afterFailed = summary == null ? 0 : summary.getFailureCount();
        List<TestRunSummary.Failure> failures = summary == null ? List.of() : summary.getFailures();
        List<String> summaries = agentResult != null && !agentResult.getFinalText().isBlank()
                ? List.of(agentResult.getFinalText()) : List.of();
        int roundsUsed = agentResult == null ? 0 : Math.max(1, agentResult.getIterations());

        FixResult result = new FixResult(
                status,
                0,
                0,
                afterFailed,
                afterTotal,
                roundsUsed,
                0,
                backup,
                summaries,
                failures,
                status == FixResult.Status.NOTHING_RAN ? "No HTTP requests were executed." : "",
                afterDiff,
                List.of());
        result.setCustomTitle(customTitleFor(status));
        result.setRunSummaryLine(formatRunSummary(summary, samples));
        result.setOfferConnectProvider(isFree);
        return result;
    }

    static FixResult.Status resolveStatus(boolean cancelled, TestRunSummary summary) {
        if (cancelled) {
            return FixResult.Status.CANCELLED;
        }
        if (summary == null || summary.getTotalSamples() == 0) {
            return FixResult.Status.NOTHING_RAN;
        }
        if (summary.getFailureCount() == 0) {
            return FixResult.Status.FIXED;
        }
        return summary.getSuccessCount() > 0 ? FixResult.Status.PARTLY_FIXED : FixResult.Status.NOT_FIXED;
    }

    static String customTitleFor(FixResult.Status status) {
        return switch (status) {
            case FIXED, ALREADY_PASSING -> "Plan passes";
            case PARTLY_FIXED -> "Partly passing";
            case NOT_FIXED -> "Requests failed";
            case CANCELLED -> "Guided first run cancelled";
            case NOTHING_RAN -> "No requests ran";
        };
    }

    static String formatRunSummary(TestRunSummary summary, List<SampleResult> samples) {
        if (summary == null || summary.getTotalSamples() == 0) {
            return "";
        }
        String base = "Run result: " + summary.getSuccessCount() + " of "
                + summary.getTotalSamples() + " requests passed";
        if (samples == null || samples.isEmpty()) {
            return base;
        }
        long[] times = new long[samples.size()];
        long sum = 0L;
        for (int i = 0; i < samples.size(); i++) {
            long time = Math.max(0L, samples.get(i).getTime());
            times[i] = time;
            sum += time;
        }
        Arrays.sort(times);
        long avg = Math.round((double) sum / times.length);
        int p95Index = Math.max(0, Math.min(times.length - 1, (int) Math.ceil(0.95 * times.length) - 1));
        long p95 = times[p95Index];
        return base + " · avg " + avg + " ms · p95 " + p95 + " ms";
    }

    static boolean hasAddedSampler(PlanDiff diff) {
        if (diff == null) {
            return false;
        }
        for (PlanDiff.ElementChange change : diff.added()) {
            String className = change.className();
            if ("org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy".equals(className)
                    || (className != null && className.contains("Sampler"))) {
                return true;
            }
        }
        return false;
    }

    static Set<JMeterTreeNode> collectThreadGroupNodes(HashTree tree) {
        Set<JMeterTreeNode> result = Collections.newSetFromMap(new IdentityHashMap<>());
        collectThreadGroups(tree, result);
        return result;
    }

    private static void collectThreadGroups(HashTree tree, Set<JMeterTreeNode> target) {
        if (tree == null) {
            return;
        }
        for (Object key : tree.list()) {
            if (key instanceof JMeterTreeNode node && node.getTestElement() instanceof AbstractThreadGroup) {
                target.add(node);
            }
            collectThreadGroups(tree.getTree(key), target);
        }
    }

    static HashTree buildScopedTree(HashTree liveTree, Set<JMeterTreeNode> preExistingGroups) {
        if (liveTree == null || preExistingGroups == null || preExistingGroups.isEmpty()) {
            return liveTree;
        }
        if (!hasNewThreadGroup(liveTree, preExistingGroups)) {
            return liveTree;
        }
        ListedHashTree filtered = new ListedHashTree();
        copyFiltered(liveTree, filtered, preExistingGroups);
        return filtered;
    }

    private static boolean hasNewThreadGroup(HashTree tree, Set<JMeterTreeNode> preExistingGroups) {
        if (tree == null) {
            return false;
        }
        for (Object key : tree.list()) {
            if (key instanceof JMeterTreeNode node
                    && node.getTestElement() instanceof AbstractThreadGroup
                    && !preExistingGroups.contains(node)) {
                return true;
            }
            if (hasNewThreadGroup(tree.getTree(key), preExistingGroups)) {
                return true;
            }
        }
        return false;
    }

    private static void copyFiltered(HashTree source, HashTree destination, Set<JMeterTreeNode> excluded) {
        if (source == null) {
            return;
        }
        for (Object key : source.list()) {
            if (key instanceof JMeterTreeNode node && excluded.contains(node)) {
                continue;
            }
            HashTree destSub = destination.add(key);
            copyFiltered(source.getTree(key), destSub, excluded);
        }
    }

    private void finishWithMessage(String message) {
        cb.appendRedMessage(message);
        cb.addToConversationHistory(HistoryWindow.FAILED_REPLY);
        cb.setInputEnabled(true);
    }

    private static String buildHistorySummary(FixResult result) {
        if (result == null) {
            return "Guided first run completed.";
        }
        String title = result.customTitle();
        String runSummary = result.runSummaryLine();
        boolean hasTitle = title != null && !title.isBlank();
        boolean hasSummary = runSummary != null && !runSummary.isBlank();
        if (hasTitle && hasSummary) {
            return title + " — " + runSummary;
        }
        if (hasTitle) {
            return title;
        }
        if (hasSummary) {
            return runSummary;
        }
        return "Guided first run completed.";
    }

    private void runCardAction(String failureMessage, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            cb.appendErrorMessageToChat(failureMessage, e);
        }
    }

    private boolean runUndoAction(String failureMessage, BooleanSupplier action) {
        try {
            return action.getAsBoolean();
        } catch (RuntimeException e) {
            cb.appendErrorMessageToChat(failureMessage, e);
            return false;
        }
    }

    private boolean confirmUndoPlanChange(boolean currentPlanMatches, boolean treeChanged) {
        GuiPackage gui = GuiPackage.getInstance();
        int choice = javax.swing.JOptionPane.showConfirmDialog(
                gui == null ? null : gui.getMainFrame(),
                FixCommandRunner.undoConfirmationMessage(currentPlanMatches, treeChanged),
                "Undo all", javax.swing.JOptionPane.YES_NO_OPTION, javax.swing.JOptionPane.WARNING_MESSAGE);
        return choice == javax.swing.JOptionPane.YES_OPTION;
    }

    private static Exception asException(Throwable error) {
        return error instanceof Exception ? (Exception) error : new RuntimeException(error);
    }

    private static final class LivePlanEnvironment implements PlanEnvironment {
        private final PlanBackup planBackup = new PlanBackup();

        @Override
        public boolean hasPlan() {
            GuiPackage gui = GuiPackage.getInstance();
            return gui != null && gui.getTreeModel() != null && gui.getTreeModel().getTestPlan() != null
                    && gui.getTreeModel().getTestPlan().size() > 0;
        }

        @Override
        public HashTree liveTree() {
            GuiPackage gui = GuiPackage.getInstance();
            if (gui == null || gui.getTreeModel() == null) {
                return null;
            }
            AtomicReference<HashTree> treeRef = new AtomicReference<>();
            EdtExecutor.swing().run(() -> {
                gui.updateCurrentNode();
                treeRef.set(gui.getTreeModel().getTestPlan());
            });
            return treeRef.get();
        }

        @Override
        public File backup() {
            return planBackup.backup();
        }

        @Override
        public void unpin(File backup) {
            planBackup.unpin(backup);
        }

        @Override
        public boolean currentPlanMatches(File backup) {
            return planBackup.currentPlanMatches(backup);
        }

        @Override
        public boolean restoreAndCheckSavedFileChanged(File backup) {
            return planBackup.restoreAndCheckSavedFileChanged(backup);
        }

        @Override
        public String currentTreeHash() {
            return FixCommandRunner.currentPlanTreeHash();
        }

        @Override
        public void saveAs() {
            ActionRouter.getInstance().doActionNow(
                    new ActionEvent(this, ActionEvent.ACTION_PERFORMED, ActionNames.SAVE_ALL_AS));
        }

        @Override
        public List<String> ensureListeners() {
            return FixListeners.ensurePresent();
        }

        @Override
        public void deliverResults() {
            FixListeners.deliverLastResults();
        }

        @Override
        public TestResultsRunner scopedRunner(
                Set<JMeterTreeNode> preExistingGroups,
                AtomicReference<List<SampleResult>> capturedSamples) {
            TestPlanRunner runner = new TestPlanRunner();
            return new TestResultsRunner() {
                @Override
                public TestRunSummary run(long timeoutSeconds) {
                    HashTree tree = buildScopedTree(liveTree(), preExistingGroups);
                    TestRunSummary summary = runner.runSubtree(tree, timeoutSeconds, 0, 0);
                    capturedSamples.set(TestPlanRunner.lastSampleResults());
                    return summary;
                }

                @Override
                public TestRunSummary runSingleIteration(long timeoutSeconds) {
                    return run(timeoutSeconds);
                }

                @Override
                public TestRunSummary runIterations(long timeoutSeconds, int threads, int loops) {
                    HashTree tree = buildScopedTree(liveTree(), preExistingGroups);
                    TestRunSummary summary = runner.runSubtree(tree, timeoutSeconds, threads, loops);
                    capturedSamples.set(TestPlanRunner.lastSampleResults());
                    return summary;
                }
            };
        }

        @Override
        public ToolRegistry createRegistry(
                TestResultsRunner scopedRunner,
                Consumer<TestRunSummary> capturedSummary) {
            return FirstRunTools.createRegistry(scopedRunner, capturedSummary);
        }

        @Override
        public File writeReport(FixResult result) throws IOException {
            return new FixReport().write(result);
        }
    }
}
