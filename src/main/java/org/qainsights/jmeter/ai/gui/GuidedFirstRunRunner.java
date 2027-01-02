package org.qainsights.jmeter.ai.gui;

import java.awt.event.ActionEvent;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.SwingWorker;

import org.apache.jmeter.config.Argument;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.config.ConfigTestElement;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.engine.util.NoConfigMerge;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.action.ActionNames;
import org.apache.jmeter.gui.action.ActionRouter;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.control.CacheManager;
import org.apache.jmeter.protocol.http.control.CookieManager;
import org.apache.jmeter.protocol.http.control.HeaderManager;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.reporters.ResultCollector;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.assertions.ResponseAssertion;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.property.CollectionProperty;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.MultiProperty;
import org.apache.jmeter.testelement.property.NullProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;
import org.apache.jmeter.testelement.property.TestElementProperty;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.ListedHashTree;
import org.qainsights.jmeter.ai.agent.AgentRunListeners;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.agent.jmeter.EdtExecutor;
import org.qainsights.jmeter.ai.agent.jmeter.ElementAdder;
import org.qainsights.jmeter.ai.agent.jmeter.GuiElementAdder;
import org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner;
import org.qainsights.jmeter.ai.agent.jmeter.TestResultsRunner;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunController;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunSummary;
import org.qainsights.jmeter.ai.agent.loop.AgentLoop;
import org.qainsights.jmeter.ai.agent.tool.ToolRegistry;
import org.qainsights.jmeter.ai.fix.FixListeners;
import org.qainsights.jmeter.ai.fix.FixReport;
import org.qainsights.jmeter.ai.fix.FixResult;
import org.qainsights.jmeter.ai.gui.ds.DsConfirm;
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
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Source;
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
    private static final int GUIDED_MAX_THREADS = 1;
    private static final int GUIDED_MAX_LOOPS = 2;
    private static final String GUIDED_ASSERTION_NAME = "HTTP 2xx Assertion";
    private static final String ASSERTION_PATTERNS = "Asserion.test_strings";
    private static final String ASSERTION_MATCH_TYPE = "Assertion.test_type";
    private static final int ASSERTION_MATCH_MODIFIERS = 4 | 32;
    private static final Pattern VARIABLE = Pattern.compile("\\$\\{([^{}]+)}");
    private static final Set<Class<?>> ALLOWED_SCOPED_ELEMENT_CLASSES = Set.of(
            TestPlan.class,
            ThreadGroup.class,
            LoopController.class,
            HTTPSamplerProxy.class,
            ResponseAssertion.class,
            HeaderManager.class,
            ResultCollector.class,
            Arguments.class,
            CookieManager.class,
            CacheManager.class,
            ConfigTestElement.class);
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

        boolean ensureAssertions(Set<JMeterTreeNode> preExistingGroups);

        default boolean completeStarterPlan(Set<JMeterTreeNode> preExistingGroups, FirstRunTarget target) {
            return false;
        }

        void deliverResults(Set<JMeterTreeNode> excludedGroups);

        TestResultsRunner scopedRunner(
                Set<JMeterTreeNode> preExistingGroups,
                FirstRunTarget approvedTarget,
                AtomicReference<List<SampleResult>> capturedSamples);

        ToolRegistry createRegistry(
                TestResultsRunner scopedRunner,
                Consumer<TestRunSummary> capturedSummary,
                Set<JMeterTreeNode> preExistingGroups,
                Runnable onHandlerExecuted);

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
                host -> HostConfirmation.confirm(cb.dialogParent(), Set.of(host)),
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
        run(choice, target, connectProvider, null);
    }

    /** {@code tryAgain} starts the same run again, and is offered when this one fails. */
    void run(ProviderChoice choice, FirstRunTarget target, Runnable connectProvider, Runnable tryAgain) {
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
            String agentModel = cb.resolveAgentCapableModel();
            if (agentModel == null || agentModel.isBlank()) {
                agentModel = cb.getSelectedModel();
            }
            AiService service = cb.resolveAiService(agentModel);
            agent = agentFactory == null ? null : agentFactory.apply(service);
            if (agent == null) {
                finishWithMessage("Guided First Run requires an Agent Mode provider. Connect Claude, OpenAI, Gemini, "
                        + "DeepSeek, Grok, OpenRouter, Meta Muse, or a CLI provider.");
                if (connectProvider != null) {
                    cb.appendConnectProviderAction(connectProvider);
                }
                return;
            }
        }

        // Free runs rely on the inline single-click notice ("will send 2 lightweight HTTP GET requests to <host>")
        // plus strict validateScopedTree() target verification; connected custom-URL runs also confirm via modal.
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
        AtomicReference<Set<JMeterTreeNode>> preExistingGroupsRef = new AtomicReference<>(Set.of());
        AtomicReference<File> backupRef = new AtomicReference<>();
        Object runToken = new Object();
        ACTIVE_RUN_TOKEN.set(runToken);

        SwingWorker<FixResult, String> worker = new SwingWorker<>() {
            @Override
            protected FixResult doInBackground() {
                workerThread.set(Thread.currentThread());
                try {
                    return executeGuidedRun(env, agent, effectiveTarget, isFree, cancelled,
                            preExistingGroupsRef, backupRef, this::publish);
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
                if (!activeRun) {
                    unpinRemainingBackup(env, backupRef);
                    try {
                        if (!isCancelled() && isDone()) {
                            FixResult stale = get();
                            if (stale != null && stale.backupFile() != null) {
                                env.unpin(stale.backupFile());
                            }
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } catch (Exception ignored) {
                    }
                    cb.requestFinished(false);
                    return;
                }
                cb.hideStopButton();
                cb.setCancelHandle(null);
                cb.setInputEnabled(true);
                boolean successful = false;
                try {
                    FixResult result = get();
                    backupRef.set(null);
                    env.deliverResults(preExistingGroupsRef.get());
                    try {
                        result.setReportFile(env.writeReport(result));
                    } catch (IOException e) {
                        cb.appendErrorMessageToChat("Could not write the Guided First Run report", e);
                    }
                    if (!result.hasUndoableChanges()) {
                        env.unpin(result.backupFile());
                    }
                    if (result.status() != FixResult.Status.CANCELLED
                            && result.afterTotal() > 0
                            && !"Run timed out".equals(result.customTitle())
                            && !"Guided first run failed".equals(result.customTitle())) {
                        firstRunState.markCompleted();
                        Telemetry.record(TelemetryFeature.FIRST_RUN_COMPLETED);
                        successful = true;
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
                    unpinRemainingBackup(env, backupRef);
                    log.warn("Guided First Run was interrupted", e);
                } catch (ExecutionException e) {
                    unpinRemainingBackup(env, backupRef);
                    if (FixCommandRunner.isCancellationFailure(cancelled.get(), e.getCause())) {
                        log.debug("Guided First Run was cancelled", e);
                        finishWithMessage("Guided First Run was cancelled.");
                    } else {
                        cb.appendErrorMessageToChat("Guided First Run failed", asException(e.getCause()));
                        cb.addToConversationHistory(HistoryWindow.FAILED_REPLY);
                        // A run that got as far as the plan has used up the one free run.
                        boolean canRetry = (!isFree || !firstRunState.isStarterAgentRunUsed())
                                && !allowanceUsed(e.getCause());
                        if (canRetry && tryAgain != null) {
                            if (isFree) {
                                cb.appendMessageToChat(
                                        "Meanwhile, Workload Designer and Correlation Studio work without AI.");
                            }
                            cb.appendFirstRunRecovery(tryAgain, isFree ? connectProvider : null);
                        } else if (isFree && connectProvider != null) {
                            cb.appendConnectProviderAction(connectProvider);
                        }
                    }
                } catch (CancellationException e) {
                    unpinRemainingBackup(env, backupRef);
                    cb.appendErrorMessageToChat("Guided First Run was cancelled", e);
                    cb.addToConversationHistory(HistoryWindow.FAILED_REPLY);
                } finally {
                    cb.requestFinished(successful);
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

    /** The free service counts runs per network too, and refuses more until next month. */
    static boolean allowanceUsed(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof StarterAiService.Failure failure && failure.httpStatus() == 402) {
                return true;
            }
        }
        return false;
    }

    private FixResult executeGuidedRun(
            PlanEnvironment env,
            JMeterAgent agent,
            FirstRunTarget target,
            boolean isFree,
            AtomicBoolean cancelled,
            AtomicReference<Set<JMeterTreeNode>> preExistingGroupsRef,
            AtomicReference<File> backupRef,
            Consumer<String> progress) {
        HashTree initialTree = env.liveTree();
        Set<JMeterTreeNode> preExistingGroups = collectThreadGroupNodes(initialTree);
        preExistingGroupsRef.set(preExistingGroups);
        Map<String, PlanDiff.ElementSnapshot> beforeSnapshot = PlanDiff.snapshotWithNodeIdentity(initialTree);
        File backup = env.backup();
        backupRef.set(backup);

        AtomicReference<TestRunSummary> capturedSummary = new AtomicReference<>();
        AtomicReference<List<SampleResult>> capturedSamples = new AtomicReference<>(List.of());
        AtomicReference<CompletedRun> completedRun = new AtomicReference<>();
        AtomicBoolean anyToolExecuted = new AtomicBoolean();

        TestResultsRunner baseRunner = env.scopedRunner(preExistingGroups, target, capturedSamples);
        TestResultsRunner trackingRunner = new TestResultsRunner() {
            @Override
            public TestRunSummary run(long timeoutSeconds) {
                return runTracked(new RunOptions(RunMode.DEFAULT, timeoutSeconds, 0, 0),
                        () -> baseRunner.run(timeoutSeconds));
            }

            @Override
            public TestRunSummary runSingleIteration(long timeoutSeconds) {
                return runTracked(new RunOptions(RunMode.SINGLE_ITERATION, timeoutSeconds, 1, 1),
                        () -> baseRunner.runSingleIteration(timeoutSeconds));
            }

            @Override
            public TestRunSummary runIterations(long timeoutSeconds, int threads, int loops) {
                return runTracked(new RunOptions(RunMode.ITERATIONS, timeoutSeconds, threads, loops),
                        () -> baseRunner.runIterations(timeoutSeconds, threads, loops));
            }

            private TestRunSummary runTracked(RunOptions options, Supplier<TestRunSummary> execute) {
                if (cancelled.get()) {
                    throw new CancellationException();
                }
                List<ExecutableElement> snapshot = executableSnapshot(buildScopedTree(env.liveTree(), preExistingGroups));
                CompletedRun previous = completedRun.get();
                if (previous != null && previous.matches(options, snapshot)) {
                    return previous.summary();
                }
                if (env.ensureAssertions(preExistingGroups)) {
                    progress.accept("Configuring HTTP 2xx Response Assertions…");
                    snapshot = executableSnapshot(buildScopedTree(env.liveTree(), preExistingGroups));
                    if (previous != null && previous.matches(options, snapshot)) {
                        return previous.summary();
                    }
                }
                if (cancelled.get()) {
                    throw new CancellationException();
                }
                TestRunSummary result = execute.get();
                completedRun.set(result == null ? null : new CompletedRun(options, snapshot, result));
                return result;
            }
        };

        ToolRegistry registry = env.createRegistry(
                trackingRunner,
                capturedSummary::set,
                preExistingGroups,
                () -> anyToolExecuted.set(true));
        AgentRunListeners listeners = new AgentRunListeners(
                progress,
                call -> {
                    if (glowController != null) {
                        glowController.onToolCallStarted(AgentCommandRunner.elementIdOf(call));
                    }
                },
                null,
                null,
                null,
                null,
                (call, outcome) -> {
                    if (outcome != null && !outcome.isError()) {
                        anyToolExecuted.set(true);
                    }
                });

        AgentLoop.AgentResult agentResult;
        try {
            try {
                agentResult = agent.runRestricted(
                        FirstRunTools.buildUserPrompt(target),
                        registry,
                        FirstRunTools.buildExtraInstructions(target, isFree),
                        listeners,
                        cancelled::get);
            } finally {
                if (isFree && anyToolExecuted.get() && !firstRunState.markStarterAgentRunUsed()) {
                    log.warn("Failed to persist starter_agent_used state to disk; using in-memory guard.");
                }
            }

            PlanDiff postAgentDiff = PlanDiff.between(beforeSnapshot, PlanDiff.snapshotWithNodeIdentity(env.liveTree()));
            if (isFree && !cancelled.get() && capturedSummary.get() == null
                    && (!agentResult.isCompleted() || !hasAddedSampler(postAgentDiff))
                    && env.completeStarterPlan(preExistingGroups, target)) {
                progress.accept("Completing the guided HTTP request…");
            }

            PlanDiff preVerifyDiff = PlanDiff.between(beforeSnapshot, PlanDiff.snapshotWithNodeIdentity(env.liveTree()));
            List<ExecutableElement> currentExecutableSnapshot =
                    executableSnapshot(buildScopedTree(env.liveTree(), preExistingGroups));
            CompletedRun previous = completedRun.get();
            boolean needsRun = hasAddedSampler(preVerifyDiff)
                    && (capturedSummary.get() == null || previous == null
                    || !currentExecutableSnapshot.equals(previous.snapshot()));
            if (!cancelled.get() && needsRun) {
                progress.accept("Running newly built plan to verify final changes…");
                capturedSummary.set(trackingRunner.run(TEST_TIMEOUT_SECONDS));
            }
            if (!cancelled.get()) {
                env.ensureListeners();
            }
        } catch (RuntimeException ex) {
            PlanDiff failureDiff = PlanDiff.between(beforeSnapshot, PlanDiff.snapshotWithNodeIdentity(env.liveTree()));
            boolean hasPlanChanges = !isDiffEmpty(failureDiff);
            if (!hasPlanChanges) {
                env.unpin(backup);
                backupRef.compareAndSet(backup, null);
                throw ex;
            }
            boolean wasCancelled = cancelled.get() || FixCommandRunner.isCancellationFailure(cancelled.get(), ex);
            if (!wasCancelled) {
                log.error("Guided First Run failed after modifying the plan", ex);
            }
            String reason = wasCancelled
                    ? "Guided First Run was cancelled."
                    : (ex.getMessage() != null && !ex.getMessage().isBlank()
                            ? ex.getMessage()
                            : ex.getClass().getSimpleName());
            FixResult failureResult = new FixResult(
                    wasCancelled ? FixResult.Status.CANCELLED : FixResult.Status.NOT_FIXED,
                    0,
                    0,
                    0,
                    0,
                    1,
                    0,
                    backup,
                    List.of(),
                    List.of(),
                    reason,
                    failureDiff,
                    List.of());
            failureResult.setCustomTitle(wasCancelled ? "Guided first run cancelled" : "Guided first run failed");
            failureResult.setRunSummaryLine("");
            failureResult.setOfferConnectProvider(isFree);
            return failureResult;
        }

        PlanDiff afterDiff = PlanDiff.between(beforeSnapshot, PlanDiff.snapshotWithNodeIdentity(env.liveTree()));
        TestRunSummary summary = capturedSummary.get();
        List<SampleResult> samples = capturedSamples.get() == null ? List.of() : capturedSamples.get();
        boolean timedOut = summary != null && summary.isTimedOut();
        FixResult.Status status = resolveStatus(cancelled.get(), summary);
        int afterTotal = summary == null ? 0 : summary.getTotalSamples();
        int afterFailed = summary == null ? 0 : summary.getFailureCount();
        List<TestRunSummary.Failure> failures = summary == null ? List.of() : summary.getFailures();
        String finalText = agentResult != null ? agentResult.getFinalText() : "";
        List<String> summaries = !finalText.isBlank() && !isRawToolCallProtocolText(finalText)
                ? List.of(finalText) : List.of();
        int roundsUsed = agentResult == null ? 0 : Math.max(1, agentResult.getIterations());
        String stopReason = timedOut
                ? "Test run timed out before completing all requests."
                : (status == FixResult.Status.NOTHING_RAN ? "No HTTP requests were executed." : "");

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
                stopReason,
                afterDiff,
                List.of());
        result.setCustomTitle(customTitleFor(status, timedOut));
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
        if (summary.isTimedOut()) {
            return summary.getSuccessCount() > 0 ? FixResult.Status.PARTLY_FIXED : FixResult.Status.NOT_FIXED;
        }
        if (summary.getFailureCount() == 0) {
            return FixResult.Status.FIXED;
        }
        return summary.getSuccessCount() > 0 ? FixResult.Status.PARTLY_FIXED : FixResult.Status.NOT_FIXED;
    }

    static String customTitleFor(FixResult.Status status) {
        return customTitleFor(status, false);
    }

    static String customTitleFor(FixResult.Status status, boolean timedOut) {
        if (timedOut && status != FixResult.Status.CANCELLED) {
            return "Run timed out";
        }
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
        String timedOutSuffix = summary.isTimedOut() ? " (timed out)" : "";
        if (samples == null || samples.isEmpty()) {
            return base + timedOutSuffix;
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
        String retainedSuffix = samples.size() < summary.getTotalSamples()
                ? " (from " + samples.size() + " retained samples)"
                : "";
        return base + " · avg " + avg + " ms · p95 " + p95 + " ms" + retainedSuffix + timedOutSuffix;
    }

    static boolean isRawToolCallProtocolText(String text) {
        if (text == null) {
            return false;
        }
        String trimmed = text.trim();
        return trimmed.startsWith("{") && trimmed.contains("\"tool_calls\"");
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

    private enum RunMode { DEFAULT, SINGLE_ITERATION, ITERATIONS }

    private record RunOptions(RunMode mode, long timeoutSeconds, int threads, int loops) {
    }

    private record CompletedRun(RunOptions options, List<ExecutableElement> snapshot, TestRunSummary summary) {
        private boolean matches(RunOptions requestedOptions, List<ExecutableElement> currentSnapshot) {
            return options.equals(requestedOptions) && snapshot.equals(currentSnapshot);
        }
    }

    private record ExecutableElement(Class<?> type, TestElement configuration, List<ExecutableElement> children) {
    }

    private static List<ExecutableElement> executableSnapshot(HashTree scoped) {
        if (scoped == null) {
            return List.of();
        }
        List<ExecutableElement> elements = new ArrayList<>();
        for (Object key : scoped.list()) {
            TestElement element = elementOf(key);
            if (element != null && !(element instanceof ResultCollector)) {
                elements.add(new ExecutableElement(element.getClass(), (TestElement) element.clone(),
                        executableSnapshot(scoped.getTree(key))));
            }
        }
        return elements;
    }

    static void validateScopedTree(HashTree scopedTree, FirstRunTarget approvedTarget) {
        Objects.requireNonNull(approvedTarget, "approvedTarget must not be null");
        if (scopedTree == null || !hasAnyThreadGroup(scopedTree)) {
            throw new TestPlanRunner.TestExecutionException(
                    "No new Thread Group exists yet. Add a new Thread Group under the Test Plan before running get_test_results.");
        }
        Map<String, String> variables = new LinkedHashMap<>();
        collectVariables(scopedTree, variables);
        int[] samplerCount = new int[1];
        validateSubtree(scopedTree, approvedTarget, variables, List.of(), samplerCount);
        if (samplerCount[0] == 0) {
            throw new TestPlanRunner.TestExecutionException(
                    "Add an HTTPSamplerProxy under the new Thread Group before running get_test_results.");
        }
    }

    private static boolean hasAnyThreadGroup(HashTree tree) {
        if (tree == null) {
            return false;
        }
        for (Object key : tree.list()) {
            TestElement element = elementOf(key);
            if (element == null || !element.isEnabled()) {
                continue;
            }
            if (element instanceof AbstractThreadGroup) {
                return true;
            }
            if (hasAnyThreadGroup(tree.getTree(key))) {
                return true;
            }
        }
        return false;
    }

    private static void validateSubtree(
            HashTree tree,
            FirstRunTarget approvedTarget,
            Map<String, String> variables,
            List<ConfigTestElement> inheritedDefaults,
            int[] samplerCount) {
        if (tree == null) {
            return;
        }
        List<ConfigTestElement> scope = scopedHttpConfigs(tree, inheritedDefaults);
        for (Object key : tree.list()) {
            TestElement element = elementOf(key);
            if (element == null || !element.isEnabled()) {
                continue;
            }
            if (!ALLOWED_SCOPED_ELEMENT_CLASSES.contains(element.getClass())) {
                throw new TestPlanRunner.TestExecutionException(
                        "Element type not permitted in Guided First Run: " + element.getClass().getSimpleName());
            }
            validateNoDisallowedFunctions(element);
            HashTree children = tree.getTree(key);
            if (element instanceof HTTPSamplerBase sampler) {
                samplerCount[0]++;
                validateSampler(sampler, approvedTarget, variables, scopedHttpConfigs(children, scope));
            }
            validateSubtree(children, approvedTarget, variables, scope, samplerCount);
        }
    }

    private static List<ConfigTestElement> scopedHttpConfigs(HashTree tree, List<ConfigTestElement> inherited) {
        List<ConfigTestElement> configs = new ArrayList<>();
        if (tree != null) {
            for (Object key : tree.list()) {
                TestElement element = elementOf(key);
                if (element instanceof ConfigTestElement cfg && cfg.isEnabled() && !(cfg instanceof NoConfigMerge)) {
                    configs.add(cfg);
                }
            }
        }
        configs.addAll(inherited);
        return configs;
    }

    private static void validateSampler(
            HTTPSamplerBase sampler,
            FirstRunTarget approvedTarget,
            Map<String, String> variables,
            List<ConfigTestElement> configs) {
        List<ConfigTestElement> defaults = configs.stream().filter(sampler::applies).toList();
        String method = resolveSamplerProperty(sampler, HTTPSamplerBase.METHOD, defaults, variables);
        if (method != null && !method.isBlank() && !"GET".equalsIgnoreCase(method.trim())) {
            throw new TestPlanRunner.TestExecutionException(
                    "Guided First Run only permits GET requests (found " + method.trim() + ").");
        }
        String rawProtocol = resolveSamplerProperty(sampler, HTTPSamplerBase.PROTOCOL, defaults, variables);
        String rawDomain = resolveSamplerProperty(sampler, HTTPSamplerBase.DOMAIN, defaults, variables);
        String rawPort = resolveSamplerProperty(sampler, HTTPSamplerBase.PORT, defaults, variables);
        String rawPath = resolveSamplerProperty(sampler, HTTPSamplerBase.PATH, defaults, variables);

        if (containsUnresolvedOrControl(rawProtocol)
                || containsUnresolvedOrControl(rawDomain)
                || containsUnresolvedOrControl(rawPort)
                || hasControlChars(rawPath)) {
            throw new TestPlanRunner.TestExecutionException(
                    "Sampler destination contains unresolved variables or unsafe characters.");
        }

        int expectedPort = effectiveTargetPort(approvedTarget);
        if (hasUrlSchemeOrAuthority(rawPath)) {
            if (rawPath.contains("${") || !(rawPath.startsWith("http://") || rawPath.startsWith("https://"))) {
                throw new TestPlanRunner.TestExecutionException(
                        "Use a complete HTTP or HTTPS URL without unresolved variables for the sampler path.");
            }
            URI uri;
            try {
                uri = new URI(rawPath);
            } catch (URISyntaxException e) {
                throw new TestPlanRunner.TestExecutionException("Invalid sampler target URL: " + e.getMessage());
            }
            String uriScheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            String uriHost = stripBrackets(uri.getHost());
            int uriPort = uri.getPort() > 0 ? uri.getPort() : ("https".equals(uriScheme) ? 443 : 80);
            if (!approvedTarget.protocol().equalsIgnoreCase(uriScheme)
                    || !stripBrackets(approvedTarget.host()).equalsIgnoreCase(uriHost)
                    || uriPort != expectedPort) {
                throw new TestPlanRunner.TestExecutionException(
                        "Sampler destination (" + uriHost + ") does not match approved target ("
                                + approvedTarget.host() + ").");
            }
            return;
        }

        if (rawDomain == null || rawDomain.isBlank()) {
            throw new TestPlanRunner.TestExecutionException(
                    "Sampler is missing a target domain (expected " + approvedTarget.host() + ").");
        }
        if (!stripBrackets(approvedTarget.host()).equalsIgnoreCase(stripBrackets(rawDomain.trim()))) {
            throw new TestPlanRunner.TestExecutionException(
                    "Sampler domain '" + rawDomain.trim() + "' does not match approved target '"
                            + approvedTarget.host() + "'.");
        }
        String effectiveProtocol = (rawProtocol == null || rawProtocol.isBlank())
                ? "http" : rawProtocol.trim().toLowerCase(Locale.ROOT);
        if (!approvedTarget.protocol().equalsIgnoreCase(effectiveProtocol)) {
            throw new TestPlanRunner.TestExecutionException(
                    "Sampler protocol '" + effectiveProtocol + "' does not match approved target protocol '"
                            + approvedTarget.protocol() + "'.");
        }
        int effectivePort = parsePortOrDefault(rawPort, effectiveProtocol);
        if (effectivePort != expectedPort) {
            throw new TestPlanRunner.TestExecutionException(
                    "Sampler port '" + effectivePort + "' does not match approved target port '" + expectedPort + "'.");
        }
    }

    private static int parsePortOrDefault(String rawPort, String effectiveProtocol) {
        if (rawPort == null || rawPort.isBlank() || "0".equals(rawPort.trim())) {
            return "https".equalsIgnoreCase(effectiveProtocol) ? 443 : 80;
        }
        try {
            int parsed = Integer.parseInt(rawPort.trim());
            if (parsed < 1 || parsed > 65535) {
                throw new TestPlanRunner.TestExecutionException("Invalid sampler port: " + rawPort);
            }
            return parsed;
        } catch (NumberFormatException e) {
            throw new TestPlanRunner.TestExecutionException("Invalid sampler port: " + rawPort);
        }
    }

    private static int effectiveTargetPort(FirstRunTarget target) {
        if (target.port() > 0) {
            return target.port();
        }
        return "https".equalsIgnoreCase(target.protocol()) ? 443 : 80;
    }

    private static String stripBrackets(String host) {
        if (host == null) {
            return "";
        }
        String trimmed = host.trim();
        if (trimmed.startsWith("[") && trimmed.endsWith("]") && trimmed.length() > 2) {
            return trimmed.substring(1, trimmed.length() - 1);
        }
        return trimmed;
    }

    private static boolean hasUrlSchemeOrAuthority(String path) {
        if (path == null || path.isBlank()) {
            return false;
        }
        String trimmed = path.trim();
        if (trimmed.startsWith("//") || trimmed.contains("://")) {
            return true;
        }
        if (trimmed.startsWith("/")) {
            return false;
        }
        int colon = trimmed.indexOf(':');
        if (colon > 0) {
            for (int i = 0; i < colon; i++) {
                char c = trimmed.charAt(i);
                if (!Character.isLetterOrDigit(c) && c != '+' && c != '-' && c != '.') {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    private static boolean containsUnresolvedOrControl(String value) {
        return value != null && (value.contains("${") || hasControlChars(value));
    }

    private static boolean hasControlChars(String value) {
        if (value == null) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch < 0x20 || ch == 0x7F) {
                return true;
            }
        }
        return false;
    }

    private static String resolveSamplerProperty(HTTPSamplerBase sampler, String key,
                                                 List<ConfigTestElement> defaults, Map<String, String> variables) {
        String value = sampler.getPropertyAsString(key);
        return resolveVars(value.isEmpty() ? defaults.stream().map(cfg -> cfg.getPropertyAsString(key))
                .filter(v -> !v.isEmpty()).findFirst().orElse("") : value, variables);
    }

    private static void validateNoDisallowedFunctions(TestElement element) {
        PropertyIterator it = element.propertyIterator();
        while (it.hasNext()) {
            checkPropertyNoDisallowedFunctions(it.next());
        }
    }

    private static void checkPropertyNoDisallowedFunctions(JMeterProperty prop) {
        if (prop == null) {
            return;
        }
        if (prop instanceof TestElementProperty tep && tep.getElement() != null) {
            validateNoDisallowedFunctions(tep.getElement());
            return;
        }
        if (prop instanceof MultiProperty multi) {
            PropertyIterator sub = multi.iterator();
            while (sub.hasNext()) {
                checkPropertyNoDisallowedFunctions(sub.next());
            }
            return;
        }
        String value = prop.getStringValue();
        if (FirstRunTools.containsDisallowedFunction(value)) {
            throw new TestPlanRunner.TestExecutionException(
                    "JMeter function expressions (${__...}) are not permitted during Guided First Run.");
        }
    }

    private static void collectVariables(HashTree tree, Map<String, String> variables) {
        if (tree == null) {
            return;
        }
        for (Object key : tree.list()) {
            TestElement element = elementOf(key);
            if (element == null || !element.isEnabled()) {
                continue;
            }
            if (element instanceof TestPlan testPlan) {
                Map<String, String> udv = testPlan.getUserDefinedVariables();
                if (udv != null) {
                    udv.forEach(variables::putIfAbsent);
                }
            }
            if (element instanceof Arguments arguments) {
                for (int i = 0; i < arguments.getArgumentCount(); i++) {
                    Argument arg = arguments.getArgument(i);
                    if (arg != null && arg.getName() != null) {
                        variables.putIfAbsent(arg.getName(), arg.getValue());
                    }
                }
            }
            collectVariables(tree.getTree(key), variables);
        }
    }

    private static String resolveVars(String value, Map<String, String> variables) {
        if (value == null || value.isEmpty() || !value.contains("${")) {
            return value == null ? "" : value;
        }
        Matcher matcher = VARIABLE.matcher(value);
        StringBuffer resolved = new StringBuffer();
        while (matcher.find()) {
            String replacement = variables.get(matcher.group(1));
            matcher.appendReplacement(resolved,
                    Matcher.quoteReplacement(replacement == null ? matcher.group() : replacement));
        }
        matcher.appendTail(resolved);
        return resolved.toString();
    }

    private static TestElement elementOf(Object key) {
        if (key instanceof JMeterTreeNode node) {
            return node.getTestElement();
        }
        return key instanceof TestElement element ? element : null;
    }

    private static boolean isDiffEmpty(PlanDiff diff) {
        return diff == null
                || (diff.added().isEmpty() && diff.removed().isEmpty() && diff.modified().isEmpty());
    }

    private static void unpinRemainingBackup(PlanEnvironment env, AtomicReference<File> backupRef) {
        File backup = backupRef.getAndSet(null);
        if (backup != null) {
            env.unpin(backup);
        }
    }

    static int ensureAssertions(HashTree tree, Set<JMeterTreeNode> preExistingGroups,
                                ElementAdder adder, Consumer<JMeterTreeNode> changed) {
        return ensureAssertions(tree, preExistingGroups, adder, changed, false, false, null);
    }

    private static int ensureAssertions(HashTree tree, Set<JMeterTreeNode> preExistingGroups,
                                        ElementAdder adder, Consumer<JMeterTreeNode> changed,
                                        boolean inNewGroup, boolean covered, JMeterTreeNode sampler) {
        if (tree == null) {
            return 0;
        }
        int changes = 0;
        for (Object key : tree.list()) {
            if (key instanceof JMeterTreeNode node && node.isEnabled()
                    && node.getTestElement() instanceof ResponseAssertion assertion) {
                boolean complete = hasCompleteAssertion(node);
                if (inNewGroup && !complete) {
                    configureStatusCodeAssertion(assertion);
                    if (!appliesToMainSample(assertion)) {
                        assertion.setScopeParent();
                    }
                    changed.accept(node);
                    changes++;
                    complete = true;
                }
                covered |= complete && appliesToMainSample(assertion);
            }
        }
        if (sampler != null && !covered) {
            JMeterTreeNode node = adder.add(sampler, "responseassert", GUIDED_ASSERTION_NAME);
            if (node == null || !(node.getTestElement() instanceof ResponseAssertion assertion)) {
                throw new TestPlanRunner.TestExecutionException(
                        "Could not configure a Response Assertion for '" + sampler.getName() + "'.");
            }
            configureStatusCodeAssertion(assertion);
            changed.accept(node);
            changes++;
            covered = true;
        }
        for (Object key : tree.list()) {
            TestElement element = elementOf(key);
            if (element == null || !element.isEnabled() || preExistingGroups.contains(key)) {
                continue;
            }
            JMeterTreeNode childSampler = inNewGroup && element instanceof HTTPSamplerProxy
                    && key instanceof JMeterTreeNode node ? node : null;
            changes += ensureAssertions(tree.getTree(key), preExistingGroups, adder, changed,
                    inNewGroup || element instanceof AbstractThreadGroup, covered, childSampler);
        }
        return changes;
    }

    private static boolean appliesToMainSample(ResponseAssertion assertion) {
        String scope = assertion.fetchScope();
        return assertion.isScopeParent(scope) || assertion.isScopeAll(scope);
    }

    private static boolean hasCompleteAssertion(JMeterTreeNode node) {
        ResponseAssertion assertion = (ResponseAssertion) node.getTestElement();
        boolean validField = assertion.isTestFieldResponseCode() || assertion.isTestFieldResponseData()
                || assertion.isTestFieldResponseMessage() || assertion.isTestFieldResponseHeaders()
                || assertion.isTestFieldRequestHeaders() || assertion.isTestFieldRequestData()
                || assertion.isTestFieldResponseDataAsDocument() || assertion.isTestFieldURL();
        int matchType = assertion.getTestType() & ~ASSERTION_MATCH_MODIFIERS;
        if (!validField || assertion.getProperty(ASSERTION_MATCH_TYPE) instanceof NullProperty
                || (matchType != 1 && matchType != 2 && matchType != 8 && matchType != 16)
                || !(assertion.getProperty(ASSERTION_PATTERNS) instanceof CollectionProperty patterns)) {
            return false;
        }
        for (JMeterProperty pattern : patterns) {
            if (!pattern.getStringValue().isBlank()) {
                return true;
            }
        }
        return false;
    }

    private static JMeterTreeNode firstHttpSampler(HashTree tree) {
        if (tree == null) {
            return null;
        }
        for (Object key : tree.list()) {
            if (key instanceof JMeterTreeNode node && node.getTestElement() instanceof HTTPSamplerProxy) {
                return node;
            }
            JMeterTreeNode found = firstHttpSampler(tree.getTree(key));
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    static void configureStatusCodeAssertion(ResponseAssertion assertion) {
        assertion.setTestFieldResponseCode();
        assertion.removeProperty(ASSERTION_MATCH_TYPE);
        assertion.setToMatchType();
        assertion.setAssumeSuccess(false);
        assertion.setCustomFailureMessage(FirstRunTools.RESPONSE_CODE_FAILURE_MESSAGE);
        assertion.setProperty(new CollectionProperty(ASSERTION_PATTERNS, new ArrayList<>()));
        assertion.addTestString(FirstRunTools.RESPONSE_CODE_PATTERN);
    }

    static JMeterTreeNode completeStarterPlan(HashTree tree, FirstRunTarget target, ElementAdder adder) {
        if (tree == null || tree.isEmpty() || hasHttpDomainDefault(tree)) {
            return null;
        }
        JMeterTreeNode samplerNode = firstHttpSampler(tree);
        if (samplerNode == null) {
            JMeterTreeNode group = firstNodeOfType(tree, ThreadGroup.class);
            if (group == null) {
                JMeterTreeNode plan = firstNodeOfType(tree, TestPlan.class);
                if (plan == null) {
                    return null;
                }
                group = adder.add(plan, "threadgroup", "Guided First Run - " + target.host());
                if (group == null || !(group.getTestElement() instanceof ThreadGroup threadGroup)) {
                    return null;
                }
                threadGroup.setRampUp(0);
                if (threadGroup.getSamplerController() instanceof LoopController loop) {
                    loop.setLoops(GUIDED_MAX_LOOPS);
                }
            }
            samplerNode = adder.add(group, "httpsampler", "GET " + target.path());
        }
        if (samplerNode == null || !(samplerNode.getTestElement() instanceof HTTPSamplerProxy sampler)
                || !sampler.getDomain().isBlank() || hasUrlSchemeOrAuthority(sampler.getPath())) {
            return null;
        }
        sampler.setDomain(target.host());
        if (sampler.getPropertyAsString(HTTPSamplerBase.PROTOCOL).isBlank()) {
            sampler.setProtocol(target.protocol());
        }
        if (sampler.getPropertyAsString(HTTPSamplerBase.PORT).isBlank() && target.port() > 0) {
            sampler.setPort(target.port());
        }
        if (sampler.getPath().isBlank()) {
            sampler.setPath(target.path());
        }
        if (sampler.getPropertyAsString(HTTPSamplerBase.CONNECT_TIMEOUT).isBlank()) {
            sampler.setConnectTimeout("10000");
        }
        if (sampler.getPropertyAsString(HTTPSamplerBase.RESPONSE_TIMEOUT).isBlank()) {
            sampler.setResponseTimeout("15000");
        }
        return samplerNode;
    }

    private static JMeterTreeNode firstNodeOfType(HashTree tree, Class<? extends TestElement> type) {
        if (tree == null) {
            return null;
        }
        for (Object key : tree.list()) {
            if (key instanceof JMeterTreeNode node && type.isInstance(node.getTestElement())) {
                return node;
            }
            JMeterTreeNode found = firstNodeOfType(tree.getTree(key), type);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static boolean hasHttpDomainDefault(HashTree tree) {
        if (tree == null) {
            return false;
        }
        for (Object key : tree.list()) {
            if (elementOf(key) instanceof ConfigTestElement config
                    && !config.getPropertyAsString(HTTPSamplerBase.DOMAIN).isBlank()) {
                return true;
            }
            if (hasHttpDomainDefault(tree.getTree(key))) {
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
        if (liveTree == null) {
            return null;
        }
        if (preExistingGroups == null || preExistingGroups.isEmpty()) {
            return liveTree;
        }
        if (!hasNewThreadGroup(liveTree, preExistingGroups)) {
            return new ListedHashTree();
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
        cb.requestFinished(false);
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
            return title + " - " + runSummary;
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
        return DsConfirm.ask(cb.dialogParent(), "Undo all",
                FixCommandRunner.undoConfirmationMessage(currentPlanMatches, treeChanged),
                "Undo all", "Keep changes", true);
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
        public boolean ensureAssertions(Set<JMeterTreeNode> preExistingGroups) {
            AtomicBoolean changed = new AtomicBoolean();
            EdtExecutor.swing().run(() -> {
                GuiPackage gui = GuiPackage.getInstance();
                HashTree tree = liveTree();
                if (tree != null) {
                    changed.set(GuidedFirstRunRunner.ensureAssertions(tree, preExistingGroups,
                            new GuiElementAdder(), node -> {
                                gui.getTreeModel().nodeChanged(node);
                                if (gui.getTreeListener().getCurrentNode() == node) {
                                    gui.refreshCurrentGui();
                                }
                            }) > 0);
                }
            });
            return changed.get();
        }

        @Override
        public boolean completeStarterPlan(Set<JMeterTreeNode> preExistingGroups, FirstRunTarget target) {
            AtomicBoolean completed = new AtomicBoolean();
            EdtExecutor.swing().run(() -> {
                GuiPackage gui = GuiPackage.getInstance();
                HashTree tree = liveTree();
                if (tree == null) {
                    return;
                }
                ListedHashTree scoped = new ListedHashTree();
                copyFiltered(tree, scoped, preExistingGroups);
                JMeterTreeNode sampler = GuidedFirstRunRunner.completeStarterPlan(scoped, target,
                        new GuiElementAdder());
                if (sampler != null) {
                    gui.getTreeModel().nodeChanged(sampler);
                    if (gui.getTreeListener().getCurrentNode() == sampler) {
                        gui.refreshCurrentGui();
                    }
                    completed.set(true);
                }
            });
            return completed.get();
        }

        @Override
        public void deliverResults(Set<JMeterTreeNode> excludedGroups) {
            FixListeners.deliverLastResultsExcluding(excludedGroups);
        }

        @Override
        public TestResultsRunner scopedRunner(
                Set<JMeterTreeNode> preExistingGroups,
                FirstRunTarget approvedTarget,
                AtomicReference<List<SampleResult>> capturedSamples) {
            TestPlanRunner runner = new TestPlanRunner(Source.GUIDED);
            return new TestResultsRunner() {
                @Override
                public TestRunSummary run(long timeoutSeconds) {
                    return runIterations(timeoutSeconds, GUIDED_MAX_THREADS, GUIDED_MAX_LOOPS);
                }

                @Override
                public TestRunSummary runSingleIteration(long timeoutSeconds) {
                    return runIterations(timeoutSeconds, GUIDED_MAX_THREADS, 1);
                }

                @Override
                public TestRunSummary runIterations(long timeoutSeconds, int threads, int loops) {
                    HashTree tree = buildScopedTree(liveTree(), preExistingGroups);
                    if (tree == null || tree.isEmpty()) {
                        validateScopedTree(tree, approvedTarget);
                    }
                    int effectiveThreads = GUIDED_MAX_THREADS;
                    int effectiveLoops = (loops > 0 && loops <= GUIDED_MAX_LOOPS) ? loops : GUIDED_MAX_LOOPS;
                    TestRunSummary summary = runner.runSubtree(tree, timeoutSeconds, effectiveThreads, effectiveLoops,
                            () -> validateScopedTree(tree, approvedTarget));
                    capturedSamples.set(TestPlanRunner.lastSampleResults());
                    return summary;
                }
            };
        }

        @Override
        public ToolRegistry createRegistry(
                TestResultsRunner scopedRunner,
                Consumer<TestRunSummary> capturedSummary,
                Set<JMeterTreeNode> preExistingGroups,
                Runnable onHandlerExecuted) {
            return FirstRunTools.createRegistry(
                    scopedRunner, capturedSummary, preExistingGroups, onHandlerExecuted);
        }

        @Override
        public File writeReport(FixResult result) throws IOException {
            return new FixReport().write(result);
        }
    }
}
