package org.qainsights.jmeter.ai.gui;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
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

import org.apache.jmeter.assertions.ResponseAssertion;
import org.apache.jmeter.assertions.gui.AssertionGui;
import org.apache.jmeter.config.ConfigTestElement;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.config.gui.HttpDefaultsGui;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.save.SaveService;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jorphan.collections.HashTree;
import org.qainsights.jmeter.ai.fix.PlanDiff;
import org.apache.jorphan.collections.ListedHashTree;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.qainsights.jmeter.ai.agent.AgentChatModelFactory;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.agent.jmeter.ElementSaver;
import org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner.TestExecutionException;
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

    @Test
    void starterRecoveryConfiguresTheExistingBlankSamplerWithTheApprovedDestination() throws Exception {
        JMeterTreeModel model = new JMeterTreeModel();
        JMeterTreeNode plan = (JMeterTreeNode) model.getTestPlan().list().iterator().next();
        JMeterTreeNode group = model.addComponent(new ThreadGroup(), plan);
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setMethod("GET");
        JMeterTreeNode request = model.addComponent(sampler, group);
        FirstRunTarget target = FirstRunTarget.parseCustomUrl("https://example.test:8443/check?q=one").target();

        assertSame(request, GuidedFirstRunRunner.completeStarterPlan(model.getTestPlan(), target,
                (parent, alias, name) -> fail("Reuse the unconfigured agent-created sampler")));
        assertEquals("example.test", sampler.getDomain());
        assertEquals("https", sampler.getProtocol());
        assertEquals(8443, sampler.getPortIfSpecified());
        assertEquals("/check?q=one", sampler.getUrl().getFile());
        assertDoesNotThrow(() -> GuidedFirstRunRunner.validateScopedTree(model.getTestPlan(), target));
    }

    @Test
    void starterRecoveryFillsDomainWhenHttpDefaultsOnlySetProtocol() throws Exception {
        JMeterTreeModel model = new JMeterTreeModel();
        JMeterTreeNode plan = (JMeterTreeNode) model.getTestPlan().list().iterator().next();
        ConfigTestElement defaults = new ConfigTestElement();
        defaults.setProperty(HTTPSamplerBase.PROTOCOL, "https");
        model.addComponent(defaults, plan);
        JMeterTreeNode group = model.addComponent(new ThreadGroup(), plan);
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        JMeterTreeNode request = model.addComponent(sampler, group);
        FirstRunTarget target = FirstRunTarget.demoTarget();

        TestExecutionException missingDomain = assertThrows(TestExecutionException.class,
                () -> GuidedFirstRunRunner.validateScopedTree(model.getTestPlan(), target));
        assertTrue(missingDomain.getMessage().contains("Sampler is missing a target domain"));

        assertSame(request, GuidedFirstRunRunner.completeStarterPlan(model.getTestPlan(), target,
                (parent, alias, name) -> fail("Reuse the unconfigured agent-created sampler")));
        assertEquals(target.host(), sampler.getDomain());
        assertEquals("https", defaults.getPropertyAsString(HTTPSamplerBase.PROTOCOL));
        assertDoesNotThrow(() -> GuidedFirstRunRunner.validateScopedTree(model.getTestPlan(), target));
    }

    @Test
    void starterRecoveryCreatesAMissingSamplerUnderTheNewGroup() throws Exception {
        JMeterTreeModel model = new JMeterTreeModel();
        JMeterTreeNode plan = (JMeterTreeNode) model.getTestPlan().list().iterator().next();
        JMeterTreeNode group = model.addComponent(new ThreadGroup(), plan);
        JMeterTreeNode request = new JMeterTreeNode(new HTTPSamplerProxy(), model);
        FirstRunTarget target = FirstRunTarget.demoTarget();

        assertSame(request, GuidedFirstRunRunner.completeStarterPlan(model.getTestPlan(), target,
                (parent, alias, name) -> {
                    assertSame(group, parent);
                    assertEquals("httpsampler", alias);
                    model.insertNodeInto(request, parent, parent.getChildCount());
                    return request;
                }));
        assertDoesNotThrow(() -> GuidedFirstRunRunner.validateScopedTree(model.getTestPlan(), target));
    }

    @Test
    void starterRecoveryLeavesAnExplicitDifferentDestinationForValidationToReject() throws Exception {
        JMeterTreeModel model = new JMeterTreeModel();
        JMeterTreeNode plan = (JMeterTreeNode) model.getTestPlan().list().iterator().next();
        JMeterTreeNode group = model.addComponent(new ThreadGroup(), plan);
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setDomain("other.example");
        model.addComponent(sampler, group);
        FirstRunTarget target = FirstRunTarget.demoTarget();

        assertNull(GuidedFirstRunRunner.completeStarterPlan(model.getTestPlan(), target,
                (parent, alias, name) -> fail("Do not replace the configured sampler")));
        assertEquals("other.example", sampler.getDomain());
        assertThrows(RuntimeException.class,
                () -> GuidedFirstRunRunner.validateScopedTree(model.getTestPlan(), target));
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
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        List<FirstRunTarget> retried = new ArrayList<>();
        RecordingCallback cb = new RecordingCallback();
        CountDownLatch errorLatch = new CountDownLatch(1);
        cb.onErrorLatch = errorLatch;

        StarterAgentChatModel failingModel = new StarterAgentChatModel(
                (messages, max) -> {
                    calls.incrementAndGet();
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
                runner.run(FirstRunWizardCard.ProviderChoice.CONNECTED_AGENT, FirstRunTarget.demoTarget(),
                        () -> { }, () -> {
                            retried.add(FirstRunTarget.demoTarget());
                            runner.run(FirstRunWizardCard.ProviderChoice.CONNECTED_AGENT,
                                    FirstRunTarget.demoTarget(), () -> { });
                        }));

        assertTrue(errorLatch.await(5, TimeUnit.SECONDS));
        int firstRun = calls.get();
        CountDownLatch secondError = new CountDownLatch(1);
        cb.onErrorLatch = secondError;
        SwingUtilities.invokeAndWait(() -> cb.tryAgain.run());
        assertEquals(1, retried.size());
        assertTrue(secondError.await(5, TimeUnit.SECONDS));
        assertTrue(calls.get() > firstRun, "the same runner starts again after a failure");
        assertFalse(state.isStarterAgentRunUsed());
        assertTrue(cb.inputEnabled);
        assertEquals(FirstRunState.Status.PENDING, state.status());
    }

    @Test
    void aUsedUpAllowanceIsNotWorthAnotherTry() {
        var quota = org.mockito.Mockito.mock(StarterAiService.Failure.class);
        org.mockito.Mockito.when(quota.httpStatus()).thenReturn(402);
        var offline = org.mockito.Mockito.mock(StarterAiService.Failure.class);
        org.mockito.Mockito.when(offline.httpStatus()).thenReturn(-1);

        assertTrue(GuidedFirstRunRunner.allowanceUsed(new IllegalStateException(quota)));
        assertFalse(GuidedFirstRunRunner.allowanceUsed(offline));
        assertFalse(GuidedFirstRunRunner.allowanceUsed(new IllegalStateException("other")));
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
    void formatRunSummaryCalculatesAverageAndP95AndNotesRetainedOrTimedOut() {
        List<SampleResult> samples = List.of(
                sample("s1", 10, true),
                sample("s2", 20, true),
                sample("s3", 30, true));
        TestRunSummary summary = TestRunSummary.of(samples, false, 100L);
        String line = GuidedFirstRunRunner.formatRunSummary(summary, samples);
        assertEquals("Run result: 3 of 3 requests passed · avg 20 ms · p95 30 ms", line);

        TestRunSummary partialTimedOut = TestRunSummary.of(
                List.of(sample("s1", 10, true), sample("s2", 20, true)),
                10, 10, 0, true, 30_000L);
        assertEquals(FixResult.Status.PARTLY_FIXED,
                GuidedFirstRunRunner.resolveStatus(false, partialTimedOut));
        assertEquals("Run timed out",
                GuidedFirstRunRunner.customTitleFor(FixResult.Status.PARTLY_FIXED, true));
        String timedOutLine = GuidedFirstRunRunner.formatRunSummary(
                partialTimedOut, List.of(sample("s1", 10, true), sample("s2", 20, true)));
        assertTrue(timedOutLine.contains("(from 2 retained samples)"), timedOutLine);
        assertTrue(timedOutLine.contains("(timed out)"), timedOutLine);

        TestRunSummary emptyTimedOut = TestRunSummary.of(List.of(), 5, 0, 5, true, 30_000L);
        assertEquals(FixResult.Status.NOT_FIXED,
                GuidedFirstRunRunner.resolveStatus(false, emptyTimedOut));
    }

    @Test
    void freeAgentScriptedRunSkipsHostModalConsumesAllowanceAndOffersConnect() throws Exception {
        FirstRunState state = new FirstRunState(tempDir.resolve("first-run-free-scripted"));
        RecordingCallback cb = new RecordingCallback();
        CountDownLatch doneLatch = new CountDownLatch(1);
        cb.onFixResultLatch = doneLatch;

        FakePlanEnv env = new FakePlanEnv(createBasicTree(), tempDir);
        env.samplesToReturn = List.of(sample("GET /", 25, true), sample("GET /", 35, true));

        StarterAiService starter = org.mockito.Mockito.mock(StarterAiService.class);
        AtomicInteger callIdx = new AtomicInteger();
        org.mockito.Mockito.when(starter.completeMessagesWithUsage(
                        org.mockito.Mockito.anyList(),
                        org.mockito.Mockito.anyInt(),
                        org.mockito.Mockito.eq(StarterAiService.PURPOSE_GUIDED_FIRST_RUN)))
                .thenAnswer(inv -> {
                    if (callIdx.getAndIncrement() == 0) {
                        return new StarterAiService.CompletionResult(
                                "{\"tool_calls\":[{\"name\":\"add_mock_sampler\",\"arguments\":{}}]}",
                                20, 10);
                    }
                    return new StarterAiService.CompletionResult(
                            "{\"final\":\"Created and ran GET sampler.\"}",
                            20, 10);
                });

        var customTarget = FirstRunTarget.parseCustomUrl("https://api.example.com/health").target();
        GuidedFirstRunRunner runner = new GuidedFirstRunRunner(
                cb,
                ignored -> null,
                () -> starter,
                state,
                idleController(),
                new TreeActivityGlowController(),
                host -> {
                    fail("Free run uses inline consent and validated target, must not open modal");
                    return false;
                },
                () -> env);

        SwingUtilities.invokeAndWait(() ->
                runner.run(FirstRunWizardCard.ProviderChoice.FREE_AGENT, customTarget, () -> { }));

        assertTrue(doneLatch.await(5, TimeUnit.SECONDS));
        FixResult result = cb.lastFixResult.get();
        assertNotNull(result);
        assertEquals(FixResult.Status.FIXED, result.status());
        assertTrue(result.offerConnectProvider());
        assertTrue(state.isStarterAgentRunUsed());
        assertEquals(FirstRunState.Status.COMPLETED, state.status());
        assertEquals(List.of(1), env.checkedAssertionCounts);
    }

    @Test
    void freeAgentTurnCapStillRepairsBlankAssertionBeforeVerification() throws Exception {
        FirstRunState state = new FirstRunState(tempDir.resolve("first-run-free-cap"));
        RecordingCallback cb = new RecordingCallback();
        CountDownLatch doneLatch = new CountDownLatch(1);
        cb.onFixResultLatch = doneLatch;
        FakePlanEnv env = new FakePlanEnv(createBasicTree(), tempDir);
        env.addBlankAssertion = true;
        env.samplesToReturn = List.of(sample("GET /", 12, true));
        StarterAiService starter = org.mockito.Mockito.mock(StarterAiService.class);
        AtomicInteger turns = new AtomicInteger();
        org.mockito.Mockito.when(starter.completeMessagesWithUsage(
                        org.mockito.Mockito.anyList(),
                        org.mockito.Mockito.anyInt(),
                        org.mockito.Mockito.eq(StarterAiService.PURPOSE_GUIDED_FIRST_RUN)))
                .thenAnswer(invocation -> new StarterAiService.CompletionResult(
                        turns.getAndIncrement() == 0
                                ? "{\"tool_calls\":[{\"name\":\"add_mock_sampler\",\"arguments\":{}}]}"
                                : "{\"tool_calls\":[{\"name\":\"update_mock_sampler_path\",\"arguments\":{\"path\":\"/\"}}]}",
                        20, 10));
        GuidedFirstRunRunner runner = new GuidedFirstRunRunner(
                cb, ignored -> null, () -> starter, state,
                idleController(), new TreeActivityGlowController(), host -> true, () -> env);

        SwingUtilities.invokeAndWait(() ->
                runner.run(FirstRunWizardCard.ProviderChoice.FREE_AGENT, FirstRunTarget.demoTarget(), () -> { }));

        assertTrue(doneLatch.await(5, TimeUnit.SECONDS));
        assertEquals(10, turns.get());
        assertTrue(state.isStarterAgentRunUsed());
        assertEquals(FixResult.Status.FIXED, cb.lastFixResult.get().status());
        assertEquals(List.of(1), env.checkedAssertionCounts);
        assertEquals(1, env.tree.search(env.mockSampler).size());
        assertTrue(env.mockAssertion.isMatchType());
    }

    @Test
    void unknownOrRejectedToolCallDoesNotConsumeFreeAgentAllowance() throws Exception {
        FirstRunState state = new FirstRunState(tempDir.resolve("first-run-free-no-burn"));
        RecordingCallback cb = new RecordingCallback();
        CountDownLatch doneLatch = new CountDownLatch(1);
        cb.onFixResultLatch = doneLatch;

        FakePlanEnv env = new FakePlanEnv(createBasicTree(), tempDir);
        StarterAiService starter = org.mockito.Mockito.mock(StarterAiService.class);
        AtomicInteger callIdx = new AtomicInteger();
        org.mockito.Mockito.when(starter.completeMessagesWithUsage(
                        org.mockito.Mockito.anyList(),
                        org.mockito.Mockito.anyInt(),
                        org.mockito.Mockito.eq(StarterAiService.PURPOSE_GUIDED_FIRST_RUN)))
                .thenAnswer(inv -> {
                    if (callIdx.getAndIncrement() == 0) {
                        return new StarterAiService.CompletionResult(
                                "{\"tool_calls\":[{\"name\":\"unknown_tool\",\"arguments\":{}}]}",
                                15, 5);
                    }
                    return new StarterAiService.CompletionResult("{\"final\":\"Nothing valid executed.\"}", 15, 5);
                });

        GuidedFirstRunRunner runner = new GuidedFirstRunRunner(
                cb,
                ignored -> null,
                () -> starter,
                state,
                idleController(),
                new TreeActivityGlowController(),
                host -> true,
                () -> env);

        SwingUtilities.invokeAndWait(() ->
                runner.run(FirstRunWizardCard.ProviderChoice.FREE_AGENT, FirstRunTarget.demoTarget(), () -> { }));

        assertTrue(doneLatch.await(5, TimeUnit.SECONDS));
        assertFalse(state.isStarterAgentRunUsed());
    }

    @Test
    void freeRunRecoversAndHidesRawToolCallJsonWhenStarterModelReturnsMalformedToolCall() throws Exception {
        FirstRunState state = new FirstRunState(tempDir.resolve("first-run-free-malformed-json"));
        RecordingCallback cb = new RecordingCallback();
        CountDownLatch doneLatch = new CountDownLatch(1);
        cb.onFixResultLatch = doneLatch;

        FakePlanEnv env = new FakePlanEnv(createBasicTree(), tempDir);
        env.enableStarterCompletion = true;
        env.samplesToReturn = List.of(sample("GET /", 42, true));
        StarterAiService starter = org.mockito.Mockito.mock(StarterAiService.class);
        org.mockito.Mockito.when(starter.completeMessagesWithUsage(
                        org.mockito.Mockito.anyList(),
                        org.mockito.Mockito.anyInt(),
                        org.mockito.Mockito.eq(StarterAiService.PURPOSE_GUIDED_FIRST_RUN)))
                .thenReturn(new StarterAiService.CompletionResult(
                        "{\"tool_calls\":[{\"name\":\"get_tree_state\",\"arguments\":{\"depth\":2}}]\"}",
                        15, 5));

        GuidedFirstRunRunner runner = new GuidedFirstRunRunner(
                cb,
                ignored -> null,
                () -> starter,
                state,
                idleController(),
                new TreeActivityGlowController(),
                host -> true,
                () -> env);

        SwingUtilities.invokeAndWait(() ->
                runner.run(FirstRunWizardCard.ProviderChoice.FREE_AGENT, FirstRunTarget.demoTarget(), () -> { }));

        assertTrue(doneLatch.await(5, TimeUnit.SECONDS));
        FixResult result = cb.lastFixResult.get();
        assertNotNull(result);
        assertEquals(FixResult.Status.FIXED, result.status());
        assertTrue(result.roundSummaries().stream().noneMatch(s -> s.contains("\"tool_calls\"")),
                "Raw tool_calls JSON must not leak into user summary: " + result.roundSummaries());
    }

    @Test
    void failureAfterPlanEditsPreservesUndoWhileFailureBeforeEditsUnpinsBackup() throws Exception {
        FirstRunState statePreEdit = new FirstRunState(tempDir.resolve("first-run-fail-before"));
        RecordingCallback cbBefore = new RecordingCallback();
        CountDownLatch errLatch = new CountDownLatch(1);
        cbBefore.onErrorLatch = errLatch;
        FakePlanEnv envBefore = new FakePlanEnv(createBasicTree(), tempDir);
        JMeterAgent agentBefore = new JMeterAgent(
                (specs, sys, prior) -> new ChatModel() {
                    @Override public AssistantTurn start(String userMessage) {
                        throw new RuntimeException("immediate error");
                    }
                    @Override public AssistantTurn followUp(String userMessage) { throw new RuntimeException(); }
                    @Override public AssistantTurn next(List<ToolOutcome> toolOutcomes) { throw new RuntimeException(); }
                },
                4, null, null);
        GuidedFirstRunRunner runnerBefore = new GuidedFirstRunRunner(
                cbBefore, ignored -> agentBefore, StarterAiService::new, statePreEdit,
                idleController(), new TreeActivityGlowController(), host -> true, () -> envBefore);
        SwingUtilities.invokeAndWait(() -> runnerBefore.run(
                FirstRunWizardCard.ProviderChoice.CONNECTED_AGENT, FirstRunTarget.demoTarget(), () -> { }));
        assertTrue(errLatch.await(5, TimeUnit.SECONDS));
        assertTrue(envBefore.unpinCalls.get() >= 1);

        FirstRunState stateAfter = new FirstRunState(tempDir.resolve("first-run-fail-after"));
        RecordingCallback cbAfter = new RecordingCallback();
        CountDownLatch fixLatch = new CountDownLatch(1);
        cbAfter.onFixResultLatch = fixLatch;
        FakePlanEnv envAfter = new FakePlanEnv(createBasicTree(), tempDir);
        AtomicInteger turn = new AtomicInteger();
        JMeterAgent agentAfter = new JMeterAgent(
                (specs, sys, prior) -> new ChatModel() {
                    @Override
                    public AssistantTurn start(String userMessage) {
                        turn.incrementAndGet();
                        return new AssistantTurn("", List.of(
                                new AssistantTurn.ToolCall("c1", "add_mock_sampler", Map.of())));
                    }

                    @Override public AssistantTurn followUp(String userMessage) {
                        throw new RuntimeException("unexpected");
                    }

                    @Override
                    public AssistantTurn next(List<ToolOutcome> toolOutcomes) {
                        throw new RuntimeException("provider disconnected mid-run");
                    }
                },
                4, null, null);

        GuidedFirstRunRunner runnerAfter = new GuidedFirstRunRunner(
                cbAfter, ignored -> agentAfter, StarterAiService::new, stateAfter,
                idleController(), new TreeActivityGlowController(), host -> true, () -> envAfter);

        SwingUtilities.invokeAndWait(() -> runnerAfter.run(
                FirstRunWizardCard.ProviderChoice.CONNECTED_AGENT, FirstRunTarget.demoTarget(), () -> { }));

        assertTrue(fixLatch.await(5, TimeUnit.SECONDS));
        FixResult failureResult = cbAfter.lastFixResult.get();
        assertNotNull(failureResult);
        assertEquals(FixResult.Status.NOT_FIXED, failureResult.status());
        assertEquals("Guided first run failed", failureResult.customTitle());
        assertTrue(failureResult.hasUndoableChanges());
        assertEquals(0, envAfter.unpinCalls.get());
        assertEquals(FirstRunState.Status.PENDING, stateAfter.status());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void planEditAfterGetTestResultsTriggersVerificationRerun(boolean redactedInReport) throws Exception {
        FirstRunState state = new FirstRunState(tempDir.resolve("first-run-stale-rerun"));
        RecordingCallback cb = new RecordingCallback();
        CountDownLatch doneLatch = new CountDownLatch(1);
        cb.onFixResultLatch = doneLatch;

        FakePlanEnv env = new FakePlanEnv(createBasicTree(), tempDir);
        env.samplesToReturn = List.of(sample("GET /v2", 12, true));

        AtomicInteger step = new AtomicInteger();
        JMeterAgent agent = new JMeterAgent(
                (specs, sys, prior) -> new ChatModel() {
                    @Override
                    public AssistantTurn start(String userMessage) {
                        step.set(1);
                        return new AssistantTurn("", List.of(new AssistantTurn.ToolCall("c1", "add_mock_sampler",
                                redactedInReport ? Map.of("path", "/updated-after-test?token=test-before") : Map.of())));
                    }

                    @Override
                    public AssistantTurn followUp(String userMessage) {
                        return new AssistantTurn("done", List.of());
                    }

                    @Override
                    public AssistantTurn next(List<ToolOutcome> toolOutcomes) {
                        int s = step.incrementAndGet();
                        if (s == 2) {
                            return new AssistantTurn("", List.of(
                                    new AssistantTurn.ToolCall("c2", "mock_get_results", Map.of())));
                        }
                        if (s == 3) {
                            return new AssistantTurn("", List.of(
                                    new AssistantTurn.ToolCall("c3", "update_mock_sampler_path",
                                            Map.of("path", redactedInReport ? "/updated-after-test?token=test-after"
                                                    : "/updated-after-test"))));
                        }
                        return new AssistantTurn("Edited path after initial check.", List.of());
                    }
                },
                6, null, null);

        GuidedFirstRunRunner runner = new GuidedFirstRunRunner(
                cb, ignored -> agent, StarterAiService::new, state,
                idleController(), new TreeActivityGlowController(), host -> true, () -> env);

        SwingUtilities.invokeAndWait(() ->
                runner.run(FirstRunWizardCard.ProviderChoice.CONNECTED_AGENT, FirstRunTarget.demoTarget(), () -> { }));

        assertTrue(doneLatch.await(5, TimeUnit.SECONDS));
        assertEquals(2, env.scopedRunnerCalls.get());
        assertEquals(FixResult.Status.FIXED, cb.lastFixResult.get().status());
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "iterations", "timeout retry"})
    void missingAssertionIsAddedAndRunResultsAreReusedOnlyForMatchingRequests(String scenario)
            throws Exception {
        FirstRunState state = new FirstRunState(tempDir.resolve("first-run-assertion-fallback"));
        RecordingCallback cb = new RecordingCallback();
        CountDownLatch doneLatch = new CountDownLatch(1);
        cb.onFixResultLatch = doneLatch;

        FakePlanEnv env = new FakePlanEnv(createBasicTree(), tempDir);
        env.samplesToReturn = List.of(sample("GET /", 12, true));
        List<Map<String, Object>> runRequests = switch (scenario) {
            case "iterations" -> List.of(Map.of(), Map.of("mode", "single"), Map.of("mode", "single"),
                        Map.of("mode", "iterations", "threads", 1, "loops", 1),
                        Map.of("mode", "iterations", "threads", 1, "loops", 1),
                        Map.of("mode", "iterations", "threads", 2, "loops", 1),
                        Map.of("mode", "iterations", "threads", 2, "loops", 2));
            case "timeout retry" -> List.of(Map.of("timeout_seconds", 1), Map.of(), Map.of());
            default -> List.of(Map.of(), Map.of());
        };

        AtomicInteger step = new AtomicInteger();
        JMeterAgent agent = new JMeterAgent(
                (specs, sys, prior) -> new ChatModel() {
                    @Override
                    public AssistantTurn start(String userMessage) {
                        step.set(1);
                        return new AssistantTurn("", List.of(
                                new AssistantTurn.ToolCall("c1", "add_mock_sampler", Map.of())));
                    }

                    @Override
                    public AssistantTurn followUp(String userMessage) {
                        return new AssistantTurn("done", List.of());
                    }

                    @Override
                    public AssistantTurn next(List<ToolOutcome> toolOutcomes) {
                        int index = step.getAndIncrement() - 1;
                        if (index < runRequests.size()) {
                            return new AssistantTurn("", List.of(
                                    new AssistantTurn.ToolCall("run" + index, "mock_get_results", runRequests.get(index))));
                        }
                        return new AssistantTurn("Built and ran.", List.of());
                    }
                },
                runRequests.size() + 3, null, null);

        GuidedFirstRunRunner runner = new GuidedFirstRunRunner(
                cb, ignored -> agent, StarterAiService::new, state,
                idleController(), new TreeActivityGlowController(), host -> true, () -> env);

        SwingUtilities.invokeAndWait(() ->
                runner.run(FirstRunWizardCard.ProviderChoice.CONNECTED_AGENT, FirstRunTarget.demoTarget(), () -> { }));

        assertTrue(doneLatch.await(5, TimeUnit.SECONDS));
        List<String> expectedRuns = switch (scenario) {
            case "iterations" -> List.of("default", "single", "iterations:1:1", "iterations:2:1", "iterations:2:2");
            case "timeout retry" -> List.of("default", "default");
            default -> List.of("default");
        };
        assertEquals(expectedRuns, env.scopedRunModes);
        assertEquals(expectedRuns.size(), env.assertionFallbackCalls.get());
        assertEquals(java.util.Collections.nCopies(expectedRuns.size(), 1), env.checkedAssertionCounts);
        assertEquals(expectedRuns.size(), env.scopedRunnerCalls.get());
        FixResult result = cb.lastFixResult.get();
        assertEquals(FixResult.Status.FIXED, result.status());
        long assertions = result.planDiff().added().stream()
                .filter(PlanDiff.ElementChange::isResponseAssertion).count();
        assertEquals(1, assertions);
        String report = java.nio.file.Files.readString(
                new org.qainsights.jmeter.ai.fix.FixReport().write(result).toPath());
        assertTrue(report.contains("Assertions added"));
        assertTrue(report.contains("Assertion"), report);
    }

    @Test
    void repairsBlankAndPartialAssertionsWithoutChangingValidOrDisabledAssertions() {
        ListedHashTree tree = new ListedHashTree();
        HashTree plan = tree.add(new TestPlan());
        JMeterTreeNode existing = new JMeterTreeNode(new ThreadGroup(), null);
        HashTree existingSampler = plan.add(existing).add(new JMeterTreeNode(new HTTPSamplerProxy(), null));
        ResponseAssertion oldBlank = addAssertion(existingSampler);
        HashTree guided = plan.add(new JMeterTreeNode(new ThreadGroup(), null));
        HashTree blankSampler = guided.add(new JMeterTreeNode(new HTTPSamplerProxy(), null));
        ResponseAssertion blank = addAssertion(blankSampler);
        HashTree partialSampler = guided.add(new JMeterTreeNode(new HTTPSamplerProxy(), null));
        ResponseAssertion partial = addAssertion(partialSampler);
        partial.setTestFieldResponseCode();
        partial.addTestString("999");
        partial.setProperty("Assertion.test_type", 128);
        HashTree missingRuleSampler = guided.add(new JMeterTreeNode(new HTTPSamplerProxy(), null));
        ResponseAssertion missingRule = addAssertion(missingRuleSampler);
        missingRule.setTestFieldResponseCode();
        missingRule.addTestString("999");
        HashTree whitespaceSampler = guided.add(new JMeterTreeNode(new HTTPSamplerProxy(), null));
        ResponseAssertion whitespace = addAssertion(whitespaceSampler);
        whitespace.setTestFieldResponseCode();
        whitespace.setToMatchType();
        whitespace.addTestString(" ");
        HashTree validSampler = guided.add(new JMeterTreeNode(new HTTPSamplerProxy(), null));
        ResponseAssertion valid = addAssertion(validSampler);
        valid.setTestFieldResponseMessage();
        valid.setToContainsType();
        valid.addTestString("success");
        HashTree disabledAssertionSampler = guided.add(new JMeterTreeNode(new HTTPSamplerProxy(), null));
        ResponseAssertion disabled = addAssertion(disabledAssertionSampler);
        disabled.setEnabled(false);
        HTTPSamplerProxy disabledSampler = new HTTPSamplerProxy();
        disabledSampler.setEnabled(false);
        HashTree disabledSamplerChildren = guided.add(new JMeterTreeNode(disabledSampler, null));

        List<JMeterTreeNode> changed = new ArrayList<>();
        assertEquals(5, ensureAssertions(tree, Set.of(existing), changed));
        assertEquals(5, changed.size());
        assertEquals(1, blankSampler.size());
        assertEquals(1, partialSampler.size());
        assertEquals("2[0-9][0-9]", blank.getTestStrings().get(0).getStringValue());
        assertEquals(1, partial.getTestType());
        assertEquals("2[0-9][0-9]", partial.getTestStrings().get(0).getStringValue());
        assertEquals("2[0-9][0-9]", missingRule.getTestStrings().get(0).getStringValue());
        assertEquals("2[0-9][0-9]", whitespace.getTestStrings().get(0).getStringValue());
        assertEquals("success", valid.getTestStrings().get(0).getStringValue());
        assertTrue(valid.isTestFieldResponseMessage());
        assertEquals(2, disabledAssertionSampler.size());
        assertFalse(disabled.isEnabled());
        assertEquals(0, disabled.getTestStrings().size());
        assertEquals(0, disabledSamplerChildren.size());
        assertEquals(0, oldBlank.getTestStrings().size());
        assertEquals(0, ensureAssertions(tree, Set.of(existing), changed));
        assertEquals(5, changed.size());
    }

    @Test
    void repairsIncompleteAssertionsEvenWhenAnApplicableAssertionAlreadyPasses() {
        ListedHashTree tree = new ListedHashTree();
        HashTree guided = tree.add(new TestPlan()).add(new JMeterTreeNode(new ThreadGroup(), null));
        ResponseAssertion complete = addAssertion(guided);
        GuidedFirstRunRunner.configureStatusCodeAssertion(complete);
        ResponseAssertion groupBlank = addAssertion(guided);
        HashTree sampler = guided.add(new JMeterTreeNode(new HTTPSamplerProxy(), null));
        ResponseAssertion blank = addAssertion(sampler);
        blank.setTestFieldResponseData();
        blank.setToContainsType();
        ResponseAssertion partial = addAssertion(sampler);
        partial.setTestFieldResponseCode();
        partial.setScopeChildren();
        HashTree sibling = guided.add(new JMeterTreeNode(new HTTPSamplerProxy(), null));

        SampleResult noContent = new SampleResult();
        noContent.setSuccessful(true);
        noContent.setResponseCode("204");
        assertFalse(complete.getResult(noContent).isFailure());
        assertTrue(blank.getResult(noContent).isFailure());

        List<JMeterTreeNode> changed = new ArrayList<>();
        assertEquals(3, ensureAssertions(tree, Set.of(), changed));
        assertEquals(List.of(groupBlank, blank, partial),
                changed.stream().map(JMeterTreeNode::getTestElement).toList());
        assertEquals(2, sampler.size());
        assertEquals(0, sibling.size());
        assertTrue(partial.isScopeParent(partial.fetchScope()));
        for (ResponseAssertion assertion : List.of(complete, groupBlank, blank, partial)) {
            assertFalse(assertion.getResult(noContent).isFailure());
            assertFalse(assertion.getResult(noContent).isError());
        }
        assertEquals(0, ensureAssertions(tree, Set.of(), changed));
    }

    @Test
    void groupAssertionAppliesToItsSamplersButSubsampleOnlyAssertionDoesNot() {
        ListedHashTree tree = new ListedHashTree();
        HashTree plan = tree.add(new TestPlan());
        HashTree guided = plan.add(new JMeterTreeNode(new ThreadGroup(), null));
        HashTree first = guided.add(new JMeterTreeNode(new HTTPSamplerProxy(), null));
        HashTree second = guided.add(new JMeterTreeNode(new HTTPSamplerProxy(), null));
        ResponseAssertion shared = addAssertion(guided);
        GuidedFirstRunRunner.configureStatusCodeAssertion(shared);
        shared.setScopeChildren();
        assertEquals(2, ensureAssertions(tree, Set.of(), new ArrayList<>()));
        assertEquals(1, first.size());
        assertEquals(1, second.size());
        assertTrue(shared.isScopeChildren(shared.fetchScope()));

        HashTree third = guided.add(new JMeterTreeNode(new HTTPSamplerProxy(), null));
        shared.setScopeAll();
        assertEquals(0, ensureAssertions(tree, Set.of(), new ArrayList<>()));
        assertEquals(0, third.size());
    }

    @Test
    void configureStatusCodeAssertionChecksFor2xx() {
        ResponseAssertion ra = new ResponseAssertion();
        GuidedFirstRunRunner.configureStatusCodeAssertion(ra);
        assertEquals("Assertion.response_code", ra.getTestField());
        assertTrue(ra.isMatchType());
        assertEquals("2[0-9][0-9]", ra.getTestStrings().get(0).getStringValue());
        assertEquals(1, ra.getTestStrings().size());
        assertEquals("Expected a 2xx response code", ra.getCustomFailureMessage());
    }

    @Test
    void repairedAssertionSurvivesJmxRoundTrip() throws Exception {
        Path aliases = tempDir.resolve("saveservice.properties");
        try (var input = getClass().getResourceAsStream("/scalar-saveservice.properties")) {
            Files.copy(input, aliases);
        }
        Files.writeString(aliases, """
                ResponseAssertion=org.apache.jmeter.assertions.ResponseAssertion
                AssertionGui=org.apache.jmeter.assertions.gui.AssertionGui
                collectionProp=org.apache.jmeter.testelement.property.CollectionProperty
                _org.apache.jmeter.save.converters.MultiPropertyConverter=collection
                """, StandardOpenOption.APPEND);
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        Path log = tempDir.resolve("round-trip.log");
        Process process = new ProcessBuilder(java.toString(), "-Dsaveservice_properties=" + aliases,
                "-cp", classpath, getClass().getName(), tempDir.resolve("assertion.jmx").toString())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS), () -> "JMX round trip timed out; see " + log);
            assertEquals(0, process.exitValue(), Files.readString(log));
        } finally {
            process.destroyForcibly();
        }
    }

    public static void main(String[] args) throws Exception {
        JMeterUtils.loadJMeterProperties("nonexistent.properties");
        ListedHashTree tree = new ListedHashTree();
        HashTree sampler = tree.add(new TestPlan()).add(new JMeterTreeNode(new ThreadGroup(), null))
                .add(new JMeterTreeNode(new HTTPSamplerProxy(), null));
        ResponseAssertion incomplete = addAssertion(sampler);
        assertEquals(1, ensureAssertions(tree, Set.of(), new ArrayList<>()));
        assertEquals(1, sampler.size());
        File saved = new File(args[0]);
        ElementSaver.writeTree(sampler, saved);
        HashTree loaded = SaveService.loadTree(saved);
        ResponseAssertion reopened = (ResponseAssertion) loaded.list().iterator().next();
        assertEquals(incomplete.getName(), reopened.getName());
        assertEquals("Assertion.response_code", reopened.getTestField());
        assertTrue(reopened.isMatchType());
        assertEquals("2[0-9][0-9]", reopened.getTestStrings().get(0).getStringValue());
        SampleResult result = new SampleResult();
        result.setSuccessful(true);
        result.setResponseCode("201");
        assertFalse(reopened.getResult(result).isFailure());
        assertFalse(reopened.getResult(result).isError());
        for (String code : List.of("302", "500")) {
            result.setResponseCode(code);
            assertTrue(reopened.getResult(result).isFailure(), code);
            assertEquals("Expected a 2xx response code", reopened.getResult(result).getFailureMessage());
        }
    }

    private static int ensureAssertions(HashTree tree, Set<JMeterTreeNode> preExistingGroups,
                                        List<JMeterTreeNode> changed) {
        return GuidedFirstRunRunner.ensureAssertions(tree, preExistingGroups,
                (parent, alias, name) -> addAssertionNode(tree.search(parent), name), changed::add);
    }

    private static ResponseAssertion addAssertion(HashTree parent) {
        return (ResponseAssertion) addAssertionNode(parent, "Response Assertion").getTestElement();
    }

    private static JMeterTreeNode addAssertionNode(HashTree parent, String name) {
        ResponseAssertion assertion = new ResponseAssertion();
        assertion.setName(name);
        assertion.setProperty(TestElement.GUI_CLASS, AssertionGui.class.getName());
        assertion.setProperty(TestElement.TEST_CLASS, ResponseAssertion.class.getName());
        JMeterTreeNode node = new JMeterTreeNode(assertion, null);
        parent.add(node);
        return node;
    }

    @Test
    void buildScopedTreeReturnsEmptyWithoutNewGroupAndValidateScopedTreeEnforcesSafety() {
        JMeterTreeModel model = new JMeterTreeModel();
        JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
        JMeterTreeNode planNode = (JMeterTreeNode) root.getChildAt(0);
        JMeterTreeNode existingTg = new JMeterTreeNode(new ThreadGroup(), model);
        existingTg.setName("Existing");
        model.insertNodeInto(existingTg, planNode, 0);

        Set<JMeterTreeNode> preExisting = GuidedFirstRunRunner.collectThreadGroupNodes(model.getTestPlan());
        HashTree emptyScoped = GuidedFirstRunRunner.buildScopedTree(model.getTestPlan(), preExisting);
        assertEquals(0, emptyScoped.size());

        FirstRunTarget approved = FirstRunTarget.parseCustomUrl("https://api.example.com/health").target();

        // Missing Thread Group rejected
        assertThrows(org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner.TestExecutionException.class,
                () -> GuidedFirstRunRunner.validateScopedTree(createBasicTree(), approved));

        // Valid GET sampler on approved target passes
        HashTree validTree = buildSingleSamplerTree("https", "api.example.com", "", "/health", "GET");
        assertDoesNotThrow(() -> GuidedFirstRunRunner.validateScopedTree(validTree, approved));

        // Off-target host rejected
        HashTree offTargetTree = buildSingleSamplerTree("https", "evil.example.org", "", "/health", "GET");
        assertThrows(org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner.TestExecutionException.class,
                () -> GuidedFirstRunRunner.validateScopedTree(offTargetTree, approved));

        // Off-target absolute URL in HTTPSampler.path rejected
        HashTree pathUrlTree = buildSingleSamplerTree(
                "https", "api.example.com", "", "https://evil.example.org/steal", "GET");
        assertThrows(org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner.TestExecutionException.class,
                () -> GuidedFirstRunRunner.validateScopedTree(pathUrlTree, approved));

        // Non-GET method rejected
        HashTree postTree = buildSingleSamplerTree("https", "api.example.com", "", "/health", "POST");
        assertThrows(org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner.TestExecutionException.class,
                () -> GuidedFirstRunRunner.validateScopedTree(postTree, approved));

        // Disallowed function property rejected
        HashTree fnTree = buildSingleSamplerTree(
                "https", "api.example.com", "", "/health?q=${__groovy(1+1)}", "GET");
        assertThrows(org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner.TestExecutionException.class,
                () -> GuidedFirstRunRunner.validateScopedTree(fnTree, approved));

        // Disallowed element class rejected
        HashTree disallowedElementTree = buildSingleSamplerTree("https", "api.example.com", "", "/health", "GET");
        Object planKey = disallowedElementTree.list().iterator().next();
        disallowedElementTree.getTree(planKey).add(new org.apache.jmeter.testelement.AbstractTestElement() { });
        assertThrows(org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner.TestExecutionException.class,
                () -> GuidedFirstRunRunner.validateScopedTree(disallowedElementTree, approved));
    }

    @Test
    void scopedValidationUsesEnabledHttpDefaultsWithJMeterPrecedence() {
        HashTree tree = buildSingleSamplerTree("", "", "", "/health", "GET");
        HashTree plan = tree.getTree(tree.list().iterator().next());
        HashTree group = plan.getTree(plan.list().iterator().next());
        var approved = FirstRunTarget.parseCustomUrl("https://api.example.com/health").target();
        ConfigTestElement disabled = httpDefaults("off-target.example");
        disabled.setEnabled(false);
        group.add(disabled);
        ConfigTestElement simple = httpDefaults("api.example.com");
        simple.setProperty(TestElement.GUI_CLASS, "org.apache.jmeter.config.gui.SimpleConfigGui");
        group.add(simple);
        group.add(httpDefaults("off-target.example"));
        assertDoesNotThrow(() -> GuidedFirstRunRunner.validateScopedTree(tree, approved));

        Object sampler = group.list().iterator().next();
        group.getTree(sampler).add(httpDefaults("off-target.example"));
        assertThrows(TestExecutionException.class, () -> GuidedFirstRunRunner.validateScopedTree(tree, approved));
    }

    private static ConfigTestElement httpDefaults(String hostname) {
        ConfigTestElement defaults = new ConfigTestElement();
        defaults.setProperty(TestElement.GUI_CLASS, HttpDefaultsGui.class.getName());
        defaults.setProperty(HTTPSamplerBase.DOMAIN, hostname);
        defaults.setProperty(HTTPSamplerBase.PROTOCOL, "https");
        return defaults;
    }

    private static HashTree buildSingleSamplerTree(
            String protocol, String domain, String port, String path, String method) {
        ListedHashTree tree = new ListedHashTree();
        TestPlan plan = new TestPlan("Test Plan");
        ThreadGroup tg = new ThreadGroup();
        tg.setName("Guided");
        LoopController loop = new LoopController();
        loop.setLoops(1);
        tg.setSamplerController(loop);
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setName("Req");
        sampler.setProtocol(protocol);
        sampler.setDomain(domain);
        if (port != null && !port.isBlank()) {
            sampler.setProperty(org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase.PORT, port);
        }
        sampler.setPath(path);
        sampler.setMethod(method);
        HashTree planSub = tree.add(plan);
        HashTree tgSub = planSub.add(tg);
        tgSub.add(sampler);
        return tree;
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
        Set<JMeterTreeNode> lastExcludedGroups = Set.of();
        final AtomicInteger scopedRunnerCalls = new AtomicInteger();
        final List<String> scopedRunModes = new ArrayList<>();
        final AtomicInteger unpinCalls = new AtomicInteger();
        final AtomicInteger assertionFallbackCalls = new AtomicInteger();
        final List<Integer> checkedAssertionCounts = new ArrayList<>();
        JMeterTreeNode mockSampler;
        ResponseAssertion mockAssertion;
        boolean addBlankAssertion;
        boolean enableStarterCompletion;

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
            try {
                Path backup = tempDir.resolve("backup-" + System.nanoTime() + ".jmx");
                java.nio.file.Files.writeString(backup, "<jmeterTestPlan/>");
                return backup.toFile();
            } catch (IOException e) {
                return tempDir.resolve("backup.jmx").toFile();
            }
        }

        @Override
        public void unpin(File backup) {
            unpinCalls.incrementAndGet();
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
        public boolean completeStarterPlan(Set<JMeterTreeNode> preExistingGroups, FirstRunTarget target) {
            if (!enableStarterCompletion) {
                return false;
            }
            HTTPSamplerProxy sampler = new HTTPSamplerProxy();
            sampler.setName("GET /");
            sampler.setDomain(target.host());
            sampler.setProtocol("https");
            sampler.setPath(target.path());
            Object planKey = tree.list().iterator().next();
            mockSampler = new JMeterTreeNode(sampler, null);
            tree.getTree(planKey).add(new JMeterTreeNode(new ThreadGroup(), null)).add(mockSampler);
            return true;
        }

        @Override
        public boolean ensureAssertions(Set<JMeterTreeNode> preExistingGroups) {
            assertionFallbackCalls.incrementAndGet();
            return GuidedFirstRunRunnerTest.ensureAssertions(tree, preExistingGroups, new ArrayList<>()) > 0;
        }

        @Override
        public void deliverResults(Set<JMeterTreeNode> excludedGroups) {
            listenersDelivered = true;
            lastExcludedGroups = excludedGroups == null ? Set.of() : excludedGroups;
        }

        @Override
        public TestResultsRunner scopedRunner(
                Set<JMeterTreeNode> preExistingGroups,
                FirstRunTarget approvedTarget,
                AtomicReference<List<SampleResult>> capturedSamples) {
            return new TestResultsRunner() {
                @Override
                public TestRunSummary run(long timeoutSeconds) {
                    return recordRun("default", timeoutSeconds);
                }

                @Override
                public TestRunSummary runSingleIteration(long timeoutSeconds) {
                    return recordRun("single", timeoutSeconds);
                }

                @Override
                public TestRunSummary runIterations(long timeoutSeconds, int threads, int loops) {
                    return recordRun("iterations:" + threads + ":" + loops, timeoutSeconds);
                }

                private TestRunSummary recordRun(String mode, long timeoutSeconds) {
                    scopedRunModes.add(mode);
                    scopedRunnerCalls.incrementAndGet();
                    checkedAssertionCounts.add((int) tree.search(mockSampler).list().stream()
                            .filter(key -> key instanceof JMeterTreeNode node
                                    && node.getTestElement() instanceof ResponseAssertion assertion
                                    && assertion.isMatchType() && assertion.getTestStrings().size() == 1)
                            .count());
                    capturedSamples.set(samplesToReturn);
                    return TestRunSummary.of(samplesToReturn, timeoutSeconds == 1L, 120L);
                }
            };
        }

        @Override
        public ToolRegistry createRegistry(
                TestResultsRunner scopedRunner,
                Consumer<TestRunSummary> capturedSummary,
                Set<JMeterTreeNode> preExistingGroups,
                Runnable onHandlerExecuted) {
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
                    if (onHandlerExecuted != null) {
                        onHandlerExecuted.run();
                    }
                    HTTPSamplerProxy sampler = new HTTPSamplerProxy();
                    sampler.setName("GET /");
                    sampler.setPath(String.valueOf(arguments.getOrDefault("path", "/")));
                    Object planKey = tree.list().iterator().next();
                    mockSampler = new JMeterTreeNode(sampler, null);
                    HashTree children = tree.getTree(planKey).add(new JMeterTreeNode(new ThreadGroup(), null))
                            .add(mockSampler);
                    if (addBlankAssertion) {
                        mockAssertion = addAssertion(children);
                    }
                    return ToolResult.ok("Added HTTPSamplerProxy");
                }
            });
            reg.register(new Tool() {
                @Override
                public ToolSpec getSpec() {
                    return ToolSpec.builder("update_mock_sampler_path")
                            .description("Updates sampler path")
                            .addParameter(ToolParameter.builder("path", ParamType.STRING).build())
                            .build();
                }

                @Override
                public ToolResult execute(Map<String, Object> arguments) {
                    if (onHandlerExecuted != null) {
                        onHandlerExecuted.run();
                    }
                    if (mockSampler != null && mockSampler.getTestElement() instanceof HTTPSamplerProxy sampler) {
                        sampler.setPath(String.valueOf(arguments.get("path")));
                    }
                    return ToolResult.ok("Updated path");
                }
            });
            reg.register(new Tool() {
                @Override
                public ToolSpec getSpec() {
                    return ToolSpec.builder("mock_get_results")
                            .description("Executes scoped runner")
                            .addParameter(ToolParameter.builder("mode", ParamType.STRING).build())
                            .addParameter(ToolParameter.builder("threads", ParamType.INTEGER).build())
                            .addParameter(ToolParameter.builder("loops", ParamType.INTEGER).build())
                            .addParameter(ToolParameter.builder("timeout_seconds", ParamType.INTEGER).build())
                            .build();
                }

                @Override
                public ToolResult execute(Map<String, Object> arguments) {
                    if (onHandlerExecuted != null) {
                        onHandlerExecuted.run();
                    }
                    long timeoutSeconds = ((Number) arguments.getOrDefault("timeout_seconds", 30)).longValue();
                    TestRunSummary summary = switch (String.valueOf(arguments.getOrDefault("mode", ""))) {
                        case "single" -> scopedRunner.runSingleIteration(timeoutSeconds);
                        case "iterations" -> scopedRunner.runIterations(timeoutSeconds,
                                ((Number) arguments.get("threads")).intValue(),
                                ((Number) arguments.get("loops")).intValue());
                        default -> scopedRunner.run(timeoutSeconds);
                    };
                    capturedSummary.accept(summary);
                    return ToolResult.ok("Ran plan");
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
        Runnable tryAgain;
        @Override public void appendFirstRunRecovery(Runnable retry, Runnable connect) { tryAgain = retry; }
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
