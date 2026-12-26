package org.qainsights.jmeter.ai.smoke;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.jmeter.samplers.SampleResult;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot.Stats;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Percentiles;

import static org.junit.jupiter.api.Assertions.*;

class RunPhasesTest {
    private final AtomicLong now = new AtomicLong(1_000);
    private final RunPhases phases = new RunPhases(now::get);

    @Test
    void assignsSamplesByHowTheyOverlapTheFault() {
        startAllPhases();

        record("warm-up into baseline", 1_900, 2_100);
        record("baseline", 2_100, 2_900);
        record("in flight when injection was requested", 2_900, 3_100);
        record("in flight when the fault landed", 2_900, 4_100);
        record("fault", 4_100, 4_200);
        record("hung until after recovery", 4_900, 9_000);
        record("spans the whole fault", 2_900, 9_000);
        record("recovering", 5_100, 6_100);
        record("recovery", 6_100, 6_200);

        var result = phases.snapshot();
        assertEquals(1, samples(result, RunPhase.WARM_UP));
        assertEquals(1, samples(result, RunPhase.BASELINE));
        assertEquals(1, samples(result, RunPhase.INJECTING));
        assertEquals(4, samples(result, RunPhase.FAULT));
        assertEquals(1, samples(result, RunPhase.RECOVERING));
        assertEquals(1, samples(result, RunPhase.RECOVERY));
        assertTrue(result.phase(RunPhase.FAULT).orElseThrow().samplers().containsKey("hung until after recovery"));
        assertTrue(result.phase(RunPhase.INJECTING).orElseThrow().samplers()
                .containsKey("in flight when injection was requested"));
    }

    @Test
    void countsAResultWithoutTimesWhereItArrives() {
        phases.begin();
        now.set(2_000);
        phases.advance(RunPhase.BASELINE);
        phases.record("no times", new SampleResult(), true, false);

        assertEquals(1, samples(phases.snapshot(), RunPhase.BASELINE));
    }

    @Test
    void unansweredKeepsRequestsSentBeforeRecovery() throws InterruptedException {
        phases.begin();
        phases.requestStarted("answered");
        phases.requestEnded();
        phases.requestStarted("hung");
        now.set(2_000);
        phases.advance(RunPhase.RECOVERY);
        Thread later = new Thread(() -> phases.requestStarted("sent after"));
        later.start();
        later.join();

        assertEquals(java.util.Map.of("hung", 1L), phases.unanswered());
    }

    @Test
    void percentilesNeverRoundAcrossTheLimit() {
        var histogram = new LatencyHistogram(2_000);
        histogram.record(2_000);
        histogram.record(9_000);
        assertEquals(2_000, histogram.percentile(50));
        histogram.record(2_001);
        assertTrue(histogram.percentile(60) > 2_000);
    }

    @Test
    void timelineGroupsRequestsByWhenTheyFinished() {
        var timed = new RunPhases(now::get, Duration.ofSeconds(1), 0);
        timed.begin();
        timed.record("a", sample(1_100, 1_300), false, false);
        timed.record("a", sample(1_500, 3_200), true, false);

        assertEquals(java.util.List.of(new RunPhases.Interval(Duration.ZERO, Duration.ofSeconds(1), 1, 0, 200),
                new RunPhases.Interval(Duration.ofSeconds(2), Duration.ofSeconds(1), 1, 1, 1_700)), timed.timeline());
        assertTrue(phases.timeline().isEmpty());
    }

    @Test
    void onlyMovesForwardWhileTheRunIsActive() {
        assertFalse(phases.advance(RunPhase.BASELINE));
        phases.begin();
        assertThrows(IllegalStateException.class, phases::begin);
        assertTrue(phases.advance(RunPhase.INJECTING));
        assertFalse(phases.advance(RunPhase.BASELINE));
        assertFalse(phases.advance(RunPhase.INJECTING));
        now.set(3_000);
        phases.end();
        assertFalse(phases.advance(RunPhase.FAULT));
        now.set(9_000);

        var result = phases.snapshot();
        assertTrue(result.ended());
        assertTrue(result.phase(RunPhase.BASELINE).isEmpty());
        assertTrue(result.phase(RunPhase.FAULT).isEmpty());
        assertEquals(Duration.ofMillis(2_000), result.phase(RunPhase.INJECTING).orElseThrow().duration());
    }

    @Test
    void repeatsTheFaultAgainstTheSameBaseline() {
        startAllPhases();
        now.set(8_000);
        Duration baseline = phases.snapshot().phase(RunPhase.BASELINE).orElseThrow().duration();
        assertTrue(phases.repeatFault());
        assertFalse(phases.repeatFault());
        record("late", 6_500, 7_900);
        record("overlaps", 7_500, 8_100);
        now.set(9_000);
        assertTrue(phases.advance(RunPhase.FAULT));
        now.set(10_000);

        var result = phases.snapshot();
        assertEquals(baseline, result.phase(RunPhase.BASELINE).orElseThrow().duration());
        assertEquals(0, result.phase(RunPhase.BASELINE).orElseThrow().requests().samples());
        assertEquals(1, result.phase(RunPhase.INJECTING).orElseThrow().requests().samples());
        assertEquals(9_000, result.phase(RunPhase.FAULT).orElseThrow().startedAt().toEpochMilli());
        assertTrue(result.phase(RunPhase.RECOVERY).isEmpty());
    }

    @Test
    void ignoresRequestsAbortedByStoppingTheTest() {
        phases.begin();
        record("done", 1_000, 1_100);
        phases.end();
        SampleResult aborted = sample(1_000, 1_200);
        phases.record("aborted", aborted, true, false);
        phases.recordTransaction("aborted", aborted, true);
        phases.failTransaction("aborted", aborted);
        var result = phases.snapshot().phase(RunPhase.WARM_UP).orElseThrow();
        assertEquals(1, result.requests().samples());
        assertEquals(0, result.requests().jmeterErrors());
        assertTrue(result.transactions().isEmpty());
    }

    @Test
    void reportsDurationsAndUpdatesWhileRunning() {
        startAllPhases();
        now.set(8_000);
        var result = phases.snapshot();
        assertFalse(result.ended());
        assertEquals(Duration.ofSeconds(1), result.phase(RunPhase.FAULT).orElseThrow().duration());
        assertEquals(Duration.ofSeconds(2), result.phase(RunPhase.RECOVERY).orElseThrow().duration());
        assertEquals(4_000, result.phase(RunPhase.FAULT).orElseThrow().startedAt().toEpochMilli());
    }

    @Test
    void separatesErrorsAndTransactionsAndNeedsEnoughSamplesForPercentiles() {
        phases.begin();
        for (int i = 1; i < 100; i++) {
            phases.record("Pay", sample(1_000, 1_000 + i), i <= 10, i > 10 && i <= 15);
        }
        assertTrue(requests(RunPhase.WARM_UP).percentiles().isEmpty());
        phases.record("Pay", sample(1_000, 1_100), false, false);
        Stats pay = requests(RunPhase.WARM_UP);
        assertEquals(new Percentiles(50, 95, 99), pay.percentiles().orElseThrow());
        assertEquals(10, pay.jmeterErrors());
        assertEquals(5, pay.softFailures());
        assertEquals(0.1, pay.errorRate());

        SampleResult checkout = sample(1_000, 1_500);
        phases.recordTransaction("Checkout", checkout, false);
        phases.failTransaction("Checkout", checkout);
        var result = phases.snapshot().phase(RunPhase.WARM_UP).orElseThrow();
        assertEquals(1, result.transactions().get("Checkout").jmeterErrors());
        assertEquals(100, result.requests().samples());
    }

    @Test
    void boundsLabelsButKeepsTheTotal() {
        phases.begin();
        for (int i = 0; i <= SmokeRunCapture.MAX_LABELS; i++) {
            phases.record("Request " + i, sample(1_000, 1_010), false, false);
        }
        var result = phases.snapshot().phase(RunPhase.WARM_UP).orElseThrow();
        assertEquals(SmokeRunCapture.MAX_LABELS, result.samplers().size());
        assertEquals(SmokeRunCapture.MAX_LABELS + 1, result.requests().samples());
        assertEquals(1, result.untracked());
    }

    @Test
    void histogramIsExactBelowOneSecondAndWithinOnePercentAbove() {
        for (long value : new long[]{0, 1, 799, 1_023, 1_024, 2_401, 30_000, 123_456, 3_600_000}) {
            var histogram = new LatencyHistogram();
            for (int i = 0; i < 99; i++) {
                histogram.record(value);
            }
            histogram.record(value * 10);
            long p95 = histogram.percentile(95);
            assertTrue(p95 >= value, value + " became " + p95);
            assertTrue(p95 <= (value < 1_024 ? value : value * 1.01), value + " became " + p95);
            assertEquals(value * 10, histogram.percentile(100));
        }
    }

    private void startAllPhases() {
        phases.begin();
        for (RunPhase phase : RunPhase.values()) {
            if (phase != RunPhase.WARM_UP) {
                now.addAndGet(1_000);
                assertTrue(phases.advance(phase));
            }
        }
    }

    private void record(String label, long start, long end) {
        phases.record(label, sample(start, end), false, false);
    }

    private Stats requests(RunPhase phase) {
        return phases.snapshot().phase(phase).orElseThrow().requests();
    }

    private static long samples(RunPhasesSnapshot snapshot, RunPhase phase) {
        return snapshot.phase(phase).orElseThrow().requests().samples();
    }

    private static SampleResult sample(long start, long end) {
        return SampleResult.createTestSample(start, end);
    }
}
