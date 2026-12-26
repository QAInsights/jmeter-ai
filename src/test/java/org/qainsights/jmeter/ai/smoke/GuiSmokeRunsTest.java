package org.qainsights.jmeter.ai.smoke;

import java.awt.event.ActionEvent;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.jmeter.assertions.AssertionResult;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.control.TransactionController;
import org.apache.jmeter.engine.StandardJMeterEngine;
import org.apache.jmeter.engine.TreeCloner;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.action.ActionNames;
import org.apache.jmeter.reporters.ResultCollector;
import org.apache.jmeter.sampler.DebugSampler;
import org.apache.jmeter.samplers.Entry;
import org.apache.jmeter.samplers.Interruptible;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.save.SaveService;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.ListedHashTree;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunController;
import org.qainsights.jmeter.ai.service.session.TestPlanContext;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Source;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GuiSmokeRunsTest {
    @BeforeAll
    static void initProperties() {
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties("nonexistent.properties");
        }
    }

    @Test
    @Timeout(25)
    void transactionModesCountRequestsOnceAndPreserveNestedFailureDetails() throws Exception {
        var executionTree = new AtomicReference<HashTree>();
        var monitor = new GuiSmokeRuns(executionTree::get);
        var snapshots = new LinkedBlockingQueue<SmokeRunSnapshot>();
        try (var ignored = SmokeRunEvents.subscribe(snapshots::add)) {
            for (boolean outerParent : new boolean[]{false, true}) {
                for (boolean innerParent : new boolean[]{false, true}) {
                    HashTree source = plan(2, new DebugSampler(), false);
                    var body = source.getTree(source.getArray()[0]);
                    var threadGroup = body.getTree(body.getArray()[0]);
                    var outer = transaction("Checkout", outerParent);
                    var nested = transaction("Payment", innerParent);
                    var checkout = threadGroup.add(outer);
                    var payment = checkout.add(nested);
                    var failure = new FailingSampler();
                    failure.setName("Pay");
                    payment.add(failure);
                    var success = new DebugSampler();
                    success.setName("Receipt");
                    checkout.add(success);
                    byte[] original = jmx(source);
                    monitor.arm(TestPlanContext.NONE, Source.MANUAL, this);
                    runClonedPlan(source, executionTree);
                    String mode = "outer parent=" + outerParent + ", inner parent=" + innerParent;
                    var snapshot = snapshots.poll(5, TimeUnit.SECONDS);
                    assertNotNull(snapshot, mode);
                    assertEquals(6, snapshot.samples(), mode);
                    assertEquals(2, snapshot.jmeterErrors(), mode);
                    assertEquals(2.0 / 6, snapshot.errorRate(), mode);
                    assertEquals(java.util.List.of("Debug sampler", "Pay", "Receipt"),
                            snapshot.samplers().stream().map(SmokeRunSnapshot.Sampler::label).toList(), mode);
                    assertEquals("Pay", snapshot.topFailures().get(0).label(), mode);
                    assertEquals(java.util.List.of("Checkout", "Payment"),
                            snapshot.transactions().stream().map(SmokeRunSnapshot.Transaction::label).toList(), mode);
                    for (var transaction : snapshot.transactions()) {
                        assertEquals(2, transaction.samples(), mode);
                        assertEquals(2, transaction.failed(), mode + " " + transaction);
                        assertTrue(transaction.latency().medianMillis().isPresent(), mode);
                        assertTrue(transaction.latency().maxMillis().isPresent(), mode);
                        assertEquals(new SmokeRunSnapshot.FailingRequest("Pay", "503", "Payment rejected"),
                                transaction.failingRequest().orElse(null), mode + ", " + transaction.label());
                    }
                    assertArrayEquals(original, jmx(source), mode);
                }
            }
        }
    }

    private static TransactionController transaction(String name, boolean parent) {
        var controller = new TransactionController();
        controller.setName(name);
        controller.setGenerateParentSample(parent);
        return controller;
    }

    @Test
    @Timeout(10)
    void stopThreadRetainsFailedRequestInsideUnfinishedParentTransactions() throws Exception {
        var executionTree = new AtomicReference<HashTree>();
        var monitor = new GuiSmokeRuns(executionTree::get);
        var snapshots = new LinkedBlockingQueue<SmokeRunSnapshot>();
        HashTree source = plan(2, new DebugSampler(), false);
        var body = source.getTree(source.getArray()[0]);
        var group = (ThreadGroup) body.getArray()[0];
        group.setProperty(ThreadGroup.ON_SAMPLE_ERROR, ThreadGroup.ON_SAMPLE_ERROR_STOPTHREAD);
        var checkout = body.getTree(group).add(transaction("Checkout", true));
        var payment = checkout.add(transaction("Payment", true));
        var failure = new FailingSampler();
        failure.setName("Pay");
        payment.add(failure);
        var skipped = new DebugSampler();
        skipped.setName("Receipt");
        checkout.add(skipped);
        try (var ignored = SmokeRunEvents.subscribe(snapshots::add)) {
            monitor.arm(TestPlanContext.NONE, Source.MANUAL, this);
            runClonedPlan(source, executionTree);
            var snapshot = snapshots.poll(5, TimeUnit.SECONDS);
            assertNotNull(snapshot);
            assertEquals(2, snapshot.samples());
            assertEquals(1, snapshot.jmeterErrors());
            assertEquals("Pay", snapshot.topFailures().get(0).label());
            assertEquals(java.util.List.of("Checkout", "Payment"),
                    snapshot.transactions().stream().map(SmokeRunSnapshot.Transaction::label).toList());
            for (var transaction : snapshot.transactions()) {
                assertEquals(1, transaction.failed());
                assertEquals("Pay", transaction.failingRequest().orElseThrow().label());
            }
        }
    }

    public static final class FailingSampler extends DebugSampler {
        @Override
        public SampleResult sample(Entry entry) {
            SampleResult result = super.sample(entry);
            result.setSuccessful(false);
            result.setResponseCode("503");
            var assertion = new AssertionResult("Payment status");
            assertion.setFailure(true);
            assertion.setFailureMessage("Payment rejected");
            result.addAssertionResult(assertion);
            return result;
        }
    }

    @Test
    @Timeout(25)
    void capturesListenerlessAndListenerRichRunsWithoutChangingSavedPlan() throws Exception {
        var executionTree = new AtomicReference<HashTree>();
        var monitor = new GuiSmokeRuns(executionTree::get);
        var snapshots = new LinkedBlockingQueue<SmokeRunSnapshot>();
        try (var ignored = SmokeRunEvents.subscribe(snapshots::add)) {
            for (boolean existingListeners : new boolean[]{false, true}) {
                HashTree source = plan(3, new DebugSampler(), existingListeners);
                byte[] originalJmx = jmx(source);
                var context = TestPlanContext.fromFilePath("run.jmx");
                monitor.arm(context, Source.MANUAL, this);
                runClonedPlan(source, executionTree);

                var snapshot = snapshots.poll(5, TimeUnit.SECONDS);
                assertNotNull(snapshot);
                assertEquals(context, snapshot.plan());
                assertEquals(Source.MANUAL, snapshot.source());
                assertEquals(3, snapshot.samples());
                assertEquals(1, snapshot.usersStarted());
                assertEquals(1, snapshot.peakActiveThreads());
                assertArrayEquals(originalJmx, jmx(source));
                assertEquals(0, snapshots.size());
            }
        }
    }

    @Test
    @Timeout(25)
    void startPromptSaveUpdatesThePendingRunPlanBeforeTheEngineStarts() throws Exception {
        var executionTree = new AtomicReference<HashTree>();
        var monitor = new GuiSmokeRuns(executionTree::get);
        var snapshots = new LinkedBlockingQueue<SmokeRunSnapshot>();
        var gui = mock(GuiPackage.class);
        var unsaved = new TestPlanContext("unsaved:previous", "My plan");
        var saved = TestPlanContext.fromFilePath("saved-in-start-prompt.jmx");
        try (var ignored = SmokeRunEvents.subscribe(snapshots::add); var guiLookup = mockStatic(GuiPackage.class)) {
            guiLookup.when(GuiPackage::getInstance).thenReturn(gui);
            monitor.arm(unsaved, Source.MANUAL, this);
            when(gui.getTestPlanFile()).thenReturn(saved.key());
            monitor.afterSave(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, ActionNames.SAVE));

            runClonedPlan(plan(1, new DebugSampler(), false), executionTree);
            var snapshot = snapshots.poll(5, TimeUnit.SECONDS);
            assertNotNull(snapshot);
            assertEquals(saved, snapshot.plan());
        }
    }

    @Test
    @Timeout(25)
    void capturesStopAndASeparateRestartAndDistinguishesAgentStart() throws Exception {
        var executionTree = new AtomicReference<HashTree>();
        var monitor = new GuiSmokeRuns(executionTree::get);
        var snapshots = new LinkedBlockingQueue<SmokeRunSnapshot>();
        try (var ignored = SmokeRunEvents.subscribe(snapshots::add)) {
            BlockingSampler.entered = new CountDownLatch(1);
            BlockingSampler.release = new CountDownLatch(1);
            var phases = new RunPhases();
            monitor.requestPhases(phases);
            monitor.beforeAction(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, ActionNames.ACTION_START));
            var firstEngine = runClonedPlan(plan(1000, new BlockingSampler(), false), executionTree);
            SmokeRunSnapshot first;
            try {
                assertTrue(BlockingSampler.entered.await(5, TimeUnit.SECONDS));
                monitor.beforeAction(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, ActionNames.ACTION_STOP));
                assertTrue(phases.snapshot().ended());
                firstEngine.stopTest(true);
                first = snapshots.poll(5, TimeUnit.SECONDS);
            } finally {
                BlockingSampler.release.countDown();
            }
            assertNotNull(first);
            assertEquals(Source.MANUAL, first.source());
            assertTrue(first.stopped());
            assertTrue(first.samples() < 1000);

            monitor.beforeAction(new ActionEvent(TestRunController.class, ActionEvent.ACTION_PERFORMED,
                    ActionNames.ACTION_START));
            runClonedPlan(plan(2, new DebugSampler(), false), executionTree);
            var second = snapshots.poll(5, TimeUnit.SECONDS);
            assertNotNull(second);
            assertEquals(Source.AGENT, second.source());
            assertNotEquals(first.runId(), second.runId());
            assertEquals(2, second.samples());
            assertFalse(second.stopped());
        }
    }

    @Test
    @Timeout(25)
    void splitsOnlyTheRequestedRunIntoPhases() throws Exception {
        var executionTree = new AtomicReference<HashTree>();
        var monitor = new GuiSmokeRuns(executionTree::get);
        var snapshots = new LinkedBlockingQueue<SmokeRunSnapshot>();
        var withdrawn = new RunPhases();
        monitor.requestPhases(withdrawn).close();
        var phases = new RunPhases();
        try (var ignored = SmokeRunEvents.subscribe(snapshots::add); var request = monitor.requestPhases(phases)) {
            assertThrows(IllegalStateException.class, () -> monitor.requestPhases(new RunPhases()));
            HashTree source = plan(2, new DebugSampler(), false);
            var body = source.getTree(source.getArray()[0]);
            var checkout = body.getTree(body.getArray()[0]).add(transaction("Checkout", false));
            checkout.add(transaction("Payment", true)).add(new FailingSampler());
            for (int run = 0; run < 2; run++) {
                monitor.arm(TestPlanContext.NONE, Source.MANUAL, this);
                runClonedPlan(source, executionTree);
                assertEquals(4, snapshots.poll(5, TimeUnit.SECONDS).samples());
            }
        }

        var result = phases.snapshot();
        assertTrue(result.ended());
        assertEquals(java.util.Set.of(RunPhase.WARM_UP), result.phases().keySet());
        var warmUp = result.phase(RunPhase.WARM_UP).orElseThrow();
        assertEquals(4, warmUp.requests().samples());
        assertEquals(2, warmUp.requests().jmeterErrors());
        for (String name : java.util.List.of("Checkout", "Payment")) {
            assertEquals(2, warmUp.transactions().get(name).samples(), name);
            assertEquals(2, warmUp.transactions().get(name).jmeterErrors(), name);
        }
        assertTrue(withdrawn.snapshot().phases().isEmpty());
    }

    private static StandardJMeterEngine runClonedPlan(HashTree source, AtomicReference<HashTree> executionTree)
            throws Exception {
        var cloner = new TreeCloner(false);
        source.traverse(cloner);
        var cloned = cloner.getClonedTree();
        executionTree.set(cloned);
        var engine = new StandardJMeterEngine();
        engine.configure(cloned);
        engine.runTest();
        return engine;
    }

    private static HashTree plan(int loops, DebugSampler sampler, boolean listeners) {
        var controller = new LoopController();
        controller.setLoops(loops);
        controller.setFirst(true);
        controller.initialize();
        var group = new ThreadGroup();
        group.setName("Users");
        group.setNumThreads(1);
        group.setSamplerController(controller);
        sampler.setName("Debug sampler");
        var source = new ListedHashTree();
        var body = source.add(new TestPlan("Smoke test"));
        var groupTree = body.add(group);
        groupTree.add(sampler);
        if (listeners) {
            body.add(new ResultCollector());
            groupTree.add(new ResultCollector());
        }
        return source;
    }

    private static byte[] jmx(HashTree tree) throws Exception {
        var output = new ByteArrayOutputStream();
        SaveService.saveTree(tree, output);
        return output.toByteArray();
    }

    public static final class BlockingSampler extends DebugSampler implements Interruptible {
        private static CountDownLatch entered;
        private static CountDownLatch release;

        @Override
        public SampleResult sample(Entry entry) {
            entered.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return super.sample(entry);
        }

        @Override
        public boolean interrupt() {
            release.countDown();
            return true;
        }
    }
}
