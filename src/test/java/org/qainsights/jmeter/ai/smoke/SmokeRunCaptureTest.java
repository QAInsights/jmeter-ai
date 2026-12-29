package org.qainsights.jmeter.ai.smoke;

import java.util.ArrayList;
import java.util.List;
import org.apache.jmeter.assertions.AssertionResult;
import org.apache.jmeter.samplers.SampleEvent;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jorphan.collections.ListedHashTree;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.service.session.TestPlanContext;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Percentiles;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Sampler;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Source;

import static org.junit.jupiter.api.Assertions.*;

class SmokeRunCaptureTest {
    @Test
    void transactionBucketsAreBoundedSeparatelyFromRequests() {
        var capture = new SmokeRunCapture(TestPlanContext.NONE, Source.MANUAL);
        for (int index = 0; index <= SmokeRunCapture.MAX_LABELS; index++) {
            capture.recordTransaction(sample("Journey " + index, 25, index < SmokeRunCapture.MAX_LABELS, "200"),
                    null);
        }
        capture.record(sample("Request", 10, true, "200"), false);
        var snapshot = capture.snapshot(false);
        assertEquals(SmokeRunCapture.MAX_LABELS, snapshot.transactions().size());
        assertEquals(1, snapshot.untrackedTransactionSamples());
        assertTrue(snapshot.hasTransactionFailures());
        assertEquals(0, snapshot.jmeterErrors());
        assertEquals(1, snapshot.samples());
        assertEquals(10, snapshot.latency().maxMillis().orElseThrow());
        assertEquals(25, snapshot.transactions().get(0).latency().maxMillis().orElseThrow());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.transactions().clear());
    }

    @Test
    void reportsNearestRankPercentilesOnlyAtOneHundredSamples() {
        SmokeRunCapture capture = new SmokeRunCapture(TestPlanContext.NONE, Source.MANUAL);
        assertTrue(capture.snapshot(false).latency().medianMillis().isEmpty());
        for (int i = 1; i < 100; i++) {
            capture.record(sample("Login", i, true, "200"), false);
        }
        assertEquals(50, capture.snapshot(false).latency().medianMillis().orElseThrow());
        assertTrue(capture.snapshot(false).latency().percentiles().isEmpty());
        assertTrue(capture.snapshot(false).samplers().get(0).latency().percentiles().isEmpty());
        capture.record(sample("Login", 100, true, "200"), false);
        SmokeRunSnapshot summary = capture.snapshot(false);
        assertEquals(new Percentiles(50, 95, 99), summary.latency().percentiles().orElseThrow());
        assertEquals(new Percentiles(50, 95, 99), summary.samplers().get(0).latency().percentiles().orElseThrow());
        assertEquals(100, summary.latency().maxMillis().orElseThrow());
        assertFalse(summary.latency().estimated());
        assertEquals(100, summary.samplers().get(0).samples());
        assertThrows(UnsupportedOperationException.class, () -> summary.samplers().clear());
    }

    @Test
    void tracksUsersAndSeparatesJmeterErrorsFromSoftFailures() {
        var tree = new ListedHashTree(new TestPlan());
        var plan = TestPlanContext.fromFilePath("test.jmx");
        var probe = SmokeRunProbe.attach(tree, plan, Source.AGENT);
        var clone = (SmokeRunProbe) probe.clone();
        probe.threadStarted();
        clone.threadStarted();
        clone.threadFinished();
        probe.threadFinished();
        probe.threadStarted();
        SampleResult soft = sample("Login", 10, true, "200");
        soft.setContentType("text/html");
        soft.setResponseData("<title>Not Found</title>", "UTF-8");
        clone.sampleOccurred(new SampleEvent(soft, ""));
        SampleResult failed = sample("Login", 20, false, "500");
        AssertionResult assertion = new AssertionResult("Check result");
        assertion.setFailure(true);
        assertion.setFailureMessage("Unexpected status: token=sensitive");
        failed.addAssertionResult(assertion);
        clone.sampleOccurred(new SampleEvent(failed, ""));
        SampleResult subresult = sample("Nested", 7, false, "403");
        failed.addRawSubResult(subresult);
        clone.sampleOccurred(new SampleEvent(subresult, ""));
        probe.threadFinished();
        assertNull(SmokeRunProbe.attach(tree, plan, Source.AGENT));

        SmokeRunSnapshot summary = probe.snapshot(false);
        assertEquals(plan, summary.plan());
        assertEquals(Source.AGENT, summary.source());
        assertEquals(2, summary.samples());
        assertEquals(3, summary.usersStarted());
        assertEquals(2, summary.peakActiveThreads());
        assertEquals(1, summary.jmeterErrors());
        assertEquals(1, summary.softFailures());
        assertEquals(.5, summary.errorRate());
        Sampler login = summary.topFailures().get(0);
        assertEquals(2, login.failures());
        assertEquals(10, login.latency().medianMillis().orElseThrow());
        assertEquals(20, login.latency().maxMillis().orElseThrow());
        assertEquals("500", login.responseCode());
        assertEquals("Unexpected status: token=***", login.firstAssertionMessage());
    }

    @Test
    void boundsMemoryButKeepsExactTotalsAndMaximumAndRanksTopFive() {
        var capture = new SmokeRunCapture(TestPlanContext.NONE, Source.MANUAL);
        for (int i = 1; i <= 6; i++) {
            for (int errors = 0; errors < i; errors++) {
                capture.record(sample("failure-" + i, 1, false, "500"), false);
            }
        }
        for (int i = 6; i < SmokeRunCapture.MAX_LABELS; i++) {
            capture.record(sample("distinct-" + i, 2, true, "200"), false);
        }
        for (int i = 0; i < SmokeRunCapture.MAX_RUN_TIMINGS; i++) {
            capture.record(sample("failure-6", 3, true, "200"), false);
        }
        capture.record(sample("untracked", 999, false, "500"), false);

        SmokeRunSnapshot summary = capture.snapshot(true);
        assertTrue(summary.timedOut());
        assertEquals(22, summary.jmeterErrors());
        assertEquals(21 + SmokeRunCapture.MAX_LABELS - 6 + SmokeRunCapture.MAX_RUN_TIMINGS + 1, summary.samples());
        assertEquals(999, summary.latency().maxMillis().orElseThrow());
        assertTrue(summary.latency().estimated());
        assertEquals(SmokeRunCapture.MAX_LABELS, summary.samplers().size());
        assertEquals(1, summary.untrackedSamplerSamples());
        assertEquals(List.of("failure-6", "failure-5", "failure-4", "failure-3", "failure-2"),
                summary.topFailures().stream().map(Sampler::label).toList());
        assertTrue(summary.topFailures().get(0).latency().estimated());
    }

    @Test
    void laterPhasesKeepTransactionFailuresTheWholeRunHasNoRoomFor() {
        var phases = new RunPhases();
        phases.begin();
        var capture = new SmokeRunCapture(TestPlanContext.NONE, Source.MANUAL, phases);
        var early = new SampleResult(System.currentTimeMillis() - 60_000, 1);
        for (int i = 0; i < SmokeRunCapture.MAX_LABELS; i++) {
            early.setSampleLabel("early-" + i);
            early.setSuccessful(true);
            capture.recordTransaction(early, null);
        }
        phases.advance(RunPhase.FAULT);
        var wrapper = SampleResult.createTestSample(System.currentTimeMillis(), System.currentTimeMillis() + 5);
        wrapper.setSampleLabel("late");
        wrapper.setSuccessful(true);
        var failure = SmokeRunCapture.failingRequest(sample("Pay", 5, false, "503"));
        capture.recordTransactionFailure(wrapper, failure);
        capture.recordTransactionFailure(wrapper, failure);
        capture.recordTransaction(wrapper, null);

        var late = phases.snapshot().phase(RunPhase.FAULT).orElseThrow().transactions().get("late");
        assertEquals(1, late.samples());
        assertEquals(1, late.jmeterErrors());
        assertEquals(1, capture.snapshot(false).untrackedTransactionSamples());
    }

    @Test
    void subscriptionsCanBeClosedIndependently() {
        var snapshot = new SmokeRunCapture(TestPlanContext.NONE, Source.MANUAL).snapshot(false);
        var received = new ArrayList<SmokeRunSnapshot>();
        java.util.function.Consumer<SmokeRunSnapshot> listener = received::add;
        try (var one = SmokeRunEvents.subscribe(listener); var two = SmokeRunEvents.subscribe(listener)) {
            one.close();
            SmokeRunEvents.publish(snapshot);
            two.close();
            SmokeRunEvents.publish(snapshot);
        }
        assertEquals(List.of(snapshot), received);
    }

    @Test
    void preservesExecutionOrderForSamplersInsteadOfSortingAlphabetically() {
        var capture = new SmokeRunCapture(TestPlanContext.NONE, Source.MANUAL);
        capture.record(sample("POST /api/login", 73, true, "200"), false);
        capture.record(sample("JSR223 Sampler - Print extractedToken", 18, true, "200"), false);
        capture.record(sample("GET /api/profile", 42, true, "200"), false);
        capture.record(sample("POST /api/login", 65, true, "200"), false);

        var snapshot = capture.snapshot(false);
        assertEquals(List.of("POST /api/login", "JSR223 Sampler - Print extractedToken", "GET /api/profile"),
                snapshot.samplers().stream().map(Sampler::label).toList());
    }

    @Test
    void preservesTransactionStartOrderAndOuterBeforeInnerForNestedTransactions() {
        var capture = new SmokeRunCapture(TestPlanContext.NONE, Source.MANUAL);
        capture.registerTransactionHierarchy("Z-Checkout");
        capture.registerTransactionHierarchy("A-Payment", List.of("Z-Checkout"));
        capture.registerTransactionHierarchy("B-Confirmation");

        long base = 1_700_000_000_000L;
        // Inner transaction completes before outer transaction, even sharing the same start millisecond
        capture.recordTransaction(sampleAt("A-Payment", base, 15, true, "200"), null);
        capture.recordTransaction(sampleAt("Z-Checkout", base, 30, true, "200"), null);
        capture.recordTransaction(sampleAt("B-Confirmation", base, 10, true, "200"), null);

        var snapshot = capture.snapshot(false);
        assertEquals(List.of("Z-Checkout", "A-Payment", "B-Confirmation"),
                snapshot.transactions().stream().map(SmokeRunSnapshot.Transaction::label).toList());
    }

    @Test
    void preservesObservedOrderForTiedShuffledSiblingTransactions() {
        var capture = new SmokeRunCapture(TestPlanContext.NONE, Source.MANUAL);
        capture.registerTransactionHierarchy("A-FirstInPlan");
        capture.registerTransactionHierarchy("B-SecondInPlan");

        long base = 1_700_000_000_000L;
        // A Random Order Controller can execute B before A even when A appears first in the plan.
        capture.recordTransaction(sampleAt("B-SecondInPlan", base, 10, true, "200"), null);
        capture.recordTransaction(sampleAt("A-FirstInPlan", base, 10, true, "200"), null);

        var snapshot = capture.snapshot(false);
        assertEquals(List.of("B-SecondInPlan", "A-FirstInPlan"),
                snapshot.transactions().stream().map(SmokeRunSnapshot.Transaction::label).toList());
    }

    @Test
    void ignoresAncestryWhenDuplicateLabelsMakeTheRelationshipAmbiguous() {
        var capture = new SmokeRunCapture(TestPlanContext.NONE, Source.MANUAL);
        capture.registerTransactionHierarchy("A-Sibling");
        capture.registerTransactionHierarchy("B-Sibling");
        // An unexecuted branch elsewhere in the plan reuses both labels as parent and child.
        capture.registerTransactionHierarchy("B-Sibling");
        capture.registerTransactionHierarchy("A-Sibling", List.of("B-Sibling"));

        long base = 1_700_000_000_000L;
        capture.recordTransaction(sampleAt("A-Sibling", base, 10, true, "200"), null);
        capture.recordTransaction(sampleAt("B-Sibling", base, 10, true, "200"), null);

        var snapshot = capture.snapshot(false);
        assertEquals(List.of("A-Sibling", "B-Sibling"),
                snapshot.transactions().stream().map(SmokeRunSnapshot.Transaction::label).toList());
    }

    private static SampleResult sample(String label, long time, boolean success, String code) {
        return sampleAt(label, System.currentTimeMillis(), time, success, code);
    }

    private static SampleResult sampleAt(String label, long startTime, long time, boolean success, String code) {
        var sample = new SampleResult(startTime, time);
        sample.setSampleLabel(label);
        sample.setResponseCode(code);
        sample.setSuccessful(success);
        return sample;
    }
}
