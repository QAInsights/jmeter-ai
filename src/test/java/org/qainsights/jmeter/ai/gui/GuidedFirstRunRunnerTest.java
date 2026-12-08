package org.qainsights.jmeter.ai.gui;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import javax.swing.SwingUtilities;

import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.ListedHashTree;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.agent.AgentChatModelFactory;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.agent.jmeter.TestResultsRunner;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunController;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunSummary;
import org.qainsights.jmeter.ai.agent.loop.AssistantTurn;
import org.qainsights.jmeter.ai.agent.loop.ChatModel;
import org.qainsights.jmeter.ai.agent.loop.ToolOutcome;
import org.qainsights.jmeter.ai.agent.starter.StarterAgentChatModel;
import org.qainsights.jmeter.ai.agent.tool.ParamType;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolParameter;
import org.qainsights.jmeter.ai.agent.tool.ToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.ToolSpec;
import org.qainsights.jmeter.ai.fix.FixResult;
import org.qainsights.jmeter.ai.service.AiService;
import org.qainsights.jmeter.ai.service.StarterAiService;
import org.qainsights.jmeter.ai.service.firstrun.FirstRunState;
import org.qainsights.jmeter.ai.service.firstrun.FirstRunTarget;

import static org.junit.jupiter.api.Assertions.*;

class GuidedFirstRunRunnerTest {

    @TempDir
    Path tempDir;

    @BeforeAll
    static void initJMeter() {
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties("nonexistent.properties");
        }
        JMeterUtils.setProperty("jmeter.ai.starter.enabled", "true");
    }

    private static TestRunController idleController() {
        return new TestRunController() {
            @Override
            public boolean dispatch(String actionName) {
                return false;
            }

            @Override
            public boolean isRunning() {
                return false;
            }
        };
    }

    @Test
    void enforcesSingleFreeAgentRunLimitBeforeCallingModel() throws Exception {
        FirstRunState state = new FirstRunState(tempDir.resolve("first-run-used"));
        state.markStarterAgentRunUsed();
        RecordingCallback cb = new RecordingCallback();
        AtomicInteger starterFactoryCalls = new AtomicInteger();

        GuidedFirstRunRunner runner = new GuidedFirstRunRunner(
                cb,
                ignored -> null,
                () -> {
                    starterFactoryCalls.incrementAndGet();
                    return new StarterAiService();
                },
                state,
                idleController(),
                new TreeActivityGlowController(),
                host -> true,
                () -> new FakePlanEnv(createBasicTree(), tempDir));

        SwingUtilities.invokeAndWait(() ->
                runner.run(FirstRunWizardCard.ProviderChoice.FREE_AGENT, FirstRunTarget.demoTarget(), () -> { }));

        assertEquals(0, starterFactoryCalls.get());
        assertEquals(1, cb.redMessages.size());
        assertTrue(cb.redMessages.get(0).contains("already been used"));
        assertTrue(cb.inputEnabled);
    }

    @Test
    void connectedAgentCustomUrlHonorsHostConfirmationWhileFreeSkipsModal() throws Exception {
        FirstRunState state = new FirstRunState(tempDir.resolve("first-run-host"));
        RecordingCallback cb = new RecordingCallback();
        AtomicInteger agentCalls = new AtomicInteger();
        AtomicInteger modelCalls = new AtomicInteger();
        var customTarget = FirstRunTarget.parseCustomUrl("https://api.example.com/v1").target();
        JMeterAgent agent = new JMeterAgent((specs, sys, prior) -> {
            modelCalls.incrementAndGet();
            return null;
        }, 4, null, null);

        GuidedFirstRunRunner declinedRunner = new GuidedFirstRunRunner(
                cb,
                ignored -> {
                    agentCalls.incrementAndGet();
                    return agent;
                },
                StarterAiService::new,
                state,
                idleController(),
                new TreeActivityGlowController(),
                host -> {
                    assertEquals("api.example.com", host);
                    return false;
                },
                () -> new FakePlanEnv(createBasicTree(), tempDir));

        SwingUtilities.invokeAndWait(() ->
                declinedRunner.run(FirstRunWizardCard.ProviderChoice.CONNECTED_AGENT, customTarget, () -> { }));

        assertEquals(1, agentCalls.get());
        assertEquals(0, modelCalls.get());
        assertTrue(cb.redMessages.get(0).contains("cancelled"));
    }

    @Test
    void failedRunBeforeToolExecutionDoesNotBurnFreeRunAndOffersConnectAction() throws Exception {
        FirstRunState state = new FirstRunState(tempDir.resolve("first-run-fail"));
        RecordingCallback cb = new RecordingCallback();
        CountDownLatch errorLatch = new CountDownLatch(1);
        cb.onErrorLatch = errorLatch;

        StarterAgentChatModel failingModel = new StarterAgentChatModel(
                (messages, max) -> {
                    throw new IllegalStateException("Starter upstream error");
                },
                List.of(),
                "System");
        JMeterAgent failingAgent = new JMeterAgent(
                (specs, sys, prior) -> failingModel, 4, null, null);

        GuidedFirstRunRunner runner = new GuidedFirstRunRunner(
                cb,
                ignored -> failingAgent,
                () -> org.mockito.Mockito.mock(StarterAiService.class),
                state,
                idleController(),
                new TreeActivityGlowController(),
                host -> true,
                () -> new FakePlanEnv(createBasicTree(), tempDir));

        // Drive execute via CONNECTED_AGENT backed by StarterAgentChatModel (or direct Free test via StarterAiService)
        SwingUtilities.invokeAndWait(() ->
                runner.run(FirstRunWizardCard.ProviderChoice.CONNECTED_AGENT, FirstRunTarget.demoTarget(), () -> { }));

        assertTrue(errorLatch.await(5, TimeUnit.SECONDS));
        assertFalse(state.isStarterAgentRunUsed());
        assertTrue(cb.inputEnabled);
        assertEquals(FirstRunState.Status.PENDING, state.status());
    }

    @Test
    void realAgentLoopAutoRunsAddedSamplerMarksStarterUsedAndBuildsM3FixResult() throws Exception {
        FirstRunState state = new FirstRunState(tempDir.resolve("first-run-success"));
        RecordingCallback cb = new RecordingCallback();
        CountDownLatch doneLatch = new CountDownLatch(1);
        cb.onFixResultLatch = doneLatch;

        HashTree tree = createBasicTree();
        FakePlanEnv env = new FakePlanEnv(tree, tempDir);
        env.samplesToReturn = List.of(
                sample("GET /", 18, true),
                sample("GET /", 32, true),
                sample("GET /", 45, true));

        AtomicInteger turn = new AtomicInteger();
        AgentChatModelFactory factory = (specs, sys, prior) -> new ChatModel() {
            @Override
            public AssistantTurn start(String userMessage) {
                return nextTurn();
            }

            @Override
            public AssistantTurn followUp(String userMessage) {
                return nextTurn();
            }

            @Override
            public AssistantTurn next(List<ToolOutcome> toolOutcomes) {
                return new AssistantTurn("Built and verified your first plan.", List.of());
            }

            private AssistantTurn nextTurn() {
                if (turn.getAndIncrement() == 0) {
                    return new AssistantTurn("", List.of(
                            new AssistantTurn.ToolCall("c1", "add_mock_sampler", Map.of())));
                }
                return new AssistantTurn("Built plan.", List.of());
            }
        };
        JMeterAgent agent = new JMeterAgent(factory, 5, null, null);

        GuidedFirstRunRunner runner = new GuidedFirstRunRunner(
                cb,
                ignored -> agent,
                StarterAiService::new,
                state,
                idleController(),
                new TreeActivityGlowController(),
                host -> {
                    fail("Should skip HostConfirmation on DEMO");
                    return false;
                },
                () -> env);

        SwingUtilities.invokeAndWait(() ->
                runner.run(FirstRunWizardCard.ProviderChoice.CONNECTED_AGENT, FirstRunTarget.demoTarget(), () -> { }));

        assertTrue(doneLatch.await(5, TimeUnit.SECONDS));
        FixResult result = cb.lastFixResult.get();
        assertNotNull(result);
        assertEquals(FixResult.Status.FIXED, result.status());
        assertEquals("Plan passes", result.customTitle());
        assertEquals(3, result.afterTotal());
        assertEquals(0, result.afterFailed());
        assertTrue(result.runSummaryLine().contains("3 of 3 requests passed"));
        assertTrue(result.runSummaryLine().contains("avg 32 ms"));
        assertTrue(result.runSummaryLine().contains("p95 45 ms"));
        assertNotNull(result.reportFile());
        assertTrue(result.reportFile().isFile());
        assertEquals(FirstRunState.Status.COMPLETED, state.status());
        assertTrue(env.listenersDelivered);
    }

    @Test
    void buildScopedTreeExcludesPreExistingThreadGroups() throws Exception {
        JMeterTreeModel model = new JMeterTreeModel();
        JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
        JMeterTreeNode planNode = (JMeterTreeNode) root.getChildAt(0);
        JMeterTreeNode existingTg = new JMeterTreeNode(new ThreadGroup(), model);
        existingTg.setName("Existing Group");
        model.insertNodeInto(existingTg, planNode, 0);

        Set<JMeterTreeNode> preExisting = GuidedFirstRunRunner.collectThreadGroupNodes(model.getTestPlan());
        assertEquals(1, preExisting.size());
        assertTrue(preExisting.contains(existingTg));

        JMeterTreeNode guidedTg = new JMeterTreeNode(new ThreadGroup(), model);
        guidedTg.setName("Guided First Run");
        model.insertNodeInto(guidedTg, planNode, 1);

        HashTree scoped = GuidedFirstRunRunner.buildScopedTree(model.getTestPlan(), preExisting);
        Set<JMeterTreeNode> scopedGroups = GuidedFirstRunRunner.collectThreadGroupNodes(scoped);
        assertEquals(1, scopedGroups.size());
        assertTrue(scopedGroups.contains(guidedTg));
        assertFalse(scopedGroups.contains(existingTg));
    }

    @Test
    void formatRunSummaryCalculatesAverageAndP95() {
        List<SampleResult> samples = List.of(
                sample("s1", 10, true),
                sample("s2", 20, true),
                sample("s3", 30, true));
        TestRunSummary summary = TestRunSummary.of(samples, false, 100L);
        String line = GuidedFirstRunRunner.formatRunSummary(summary, samples);
        assertEquals("Run result: 3 of 3 requests passed · avg 20 ms · p95 30 ms", line);
    }

    private static HashTree createBasicTree() {
        HashTree tree = new ListedHashTree();
        tree.add(new TestPlan("Test Plan"));
        return tree;
    }

    private static SampleResult sample(String label, long elapsedMs, boolean ok) {
        SampleResult res = new SampleResult();
        res.setSampleLabel(label);
        res.setSuccessful(ok);
        res.setResponseCodeOK();
        res.setStampAndTime(System.currentTimeMillis(), elapsedMs);
        return res;
    }

    private static final class FakePlanEnv implements GuidedFirstRunRunner.PlanEnvironment {
        private final HashTree tree;
        private final Path tempDir;
        List<SampleResult> samplesToReturn = List.of();
        boolean listenersDelivered;

        FakePlanEnv(HashTree tree, Path tempDir) {
            this.tree = tree;
            this.tempDir = tempDir;
        }

        @Override
        public boolean hasPlan() {
            return true;
        }

        @Override
        public HashTree liveTree() {
            return tree;
        }

        @Override
        public File backup() {
            return tempDir.resolve("backup.jmx").toFile();
        }

        @Override
        public void unpin(File backup) {
        }

        @Override
        public boolean currentPlanMatches(File backup) {
            return true;
        }

        @Override
        public boolean restoreAndCheckSavedFileChanged(File backup) {
            return false;
        }

        @Override
        public String currentTreeHash() {
            return "hash";
        }

        @Override
        public void saveAs() {
        }

        @Override
        public List<String> ensureListeners() {
            return List.of();
        }

        @Override
        public void deliverResults() {
            listenersDelivered = true;
        }

        @Override
        public TestResultsRunner scopedRunner(
                Set<JMeterTreeNode> preExistingGroups,
                AtomicReference<List<SampleResult>> capturedSamples) {
            return timeout -> {
                capturedSamples.set(samplesToReturn);
                return TestRunSummary.of(samplesToReturn, false, 120L);
            };
        }

        @Override
        public ToolRegistry createRegistry(
                TestResultsRunner scopedRunner,
                Consumer<TestRunSummary> capturedSummary) {
            ToolRegistry reg = new ToolRegistry();
            reg.register(new Tool() {
                @Override
                public ToolSpec getSpec() {
                    return ToolSpec.builder("add_mock_sampler")
                            .description("Adds an HTTPSamplerProxy to the tree")
                            .addParameter(ToolParameter.builder("path", ParamType.STRING).build())
                            .build();
                }

                @Override
                public ToolResult execute(Map<String, Object> arguments) {
                    HTTPSamplerProxy sampler = new HTTPSamplerProxy();
                    sampler.setName("GET /");
                    Object planKey = tree.list().iterator().next();
                    tree.getTree(planKey).add(sampler);
                    return ToolResult.ok("Added HTTPSamplerProxy");
                }
            });
            return reg;
        }

        @Override
        public File writeReport(FixResult result) throws IOException {
            File file = tempDir.resolve("report.md").toFile();
            java.nio.file.Files.writeString(file.toPath(), "# Report");
            return file;
        }
    }

    private static final class RecordingCallback implements CommandCallback {
        final List<String> redMessages = new ArrayList<>();
        final AtomicReference<FixResult> lastFixResult = new AtomicReference<>();
        boolean inputEnabled = true;
        CountDownLatch onFixResultLatch;
        CountDownLatch onErrorLatch;

        @Override public void setInputEnabled(boolean enabled) { inputEnabled = enabled; }
        @Override public void clearMessageField() { }
        @Override public void appendUserMessage(String message) { }
        @Override public void appendLoadingIndicator() { }
        @Override public void removeLoadingIndicator() { }
        @Override public void processAiResponse(String response) { }
        @Override public void appendRedMessage(String message) { redMessages.add(message); }
        @Override public void showStopButton() { }
        @Override public void hideStopButton() { }
        @Override public void appendStreamToken(String token) { }
        @Override public void onStreamComplete(String fullResponse) { }
        @Override public void onStreamError(String logMessage, Exception e, String userMessage) { }
        @Override public Runnable getAiStreamResponse(String m, Consumer<String> tc, Runnable oc, Consumer<Exception> oe) { return () -> { }; }
        @Override public String getSelectedModel() { return "claude-sonnet-4-6"; }
        @Override public List<String> getConversationHistory() { return List.of(); }
        @Override public void addUserToConversationHistory(String entry) { }
        @Override public void addToConversationHistory(String entry) { }
        @Override public String getAiResponse(String message, String model) { return ""; }
        @Override public AiService resolveAiService(String selectedModel) { return null; }
        @Override public String getCurrentElementInfo() { return ""; }
        @Override public void setLastCommandType(String type) { }
        @Override public void appendMessageToChat(String message) { }
        @Override public void appendToolActivity(String message) { }
        @Override public void onWorkerSuccess(String response) { }
        @Override public void onWorkerError(String logMessage, Exception e, String userMessage) { }

        @Override
        public void appendErrorMessageToChat(String context, Exception e) {
            if (onErrorLatch != null) {
                onErrorLatch.countDown();
            }
        }

        @Override
        public void appendFixResult(FixResult result, BooleanSupplier undo, Runnable saveAs, Runnable keep,
                                    Runnable connectProvider) {
            lastFixResult.set(result);
            if (onFixResultLatch != null) {
                onFixResultLatch.countDown();
            }
        }
    }
}
