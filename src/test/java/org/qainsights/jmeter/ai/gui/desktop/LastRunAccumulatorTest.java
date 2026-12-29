package org.qainsights.jmeter.ai.gui.desktop;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.desktop.LastRunAccumulator.RowKind;
import org.qainsights.jmeter.ai.gui.desktop.LastRunAccumulator.RowView;
import org.qainsights.jmeter.ai.gui.desktop.LastRunAccumulator.Summary;
import org.qainsights.jmeter.ai.service.session.TestPlanContext;
import org.qainsights.jmeter.ai.smoke.LatencyDistribution;
import org.qainsights.jmeter.ai.smoke.LatencyHistogram;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.FailingRequest;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Latency;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Sampler;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Source;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Transaction;

import static org.junit.jupiter.api.Assertions.*;

class LastRunAccumulatorTest {

    private static final TestPlanContext PLAN_A = new TestPlanContext("/tmp/plan-a.jmx", "Plan A");
    private static final TestPlanContext PLAN_B = new TestPlanContext("/tmp/plan-b.jmx", "Plan B");

    @Test
    void aggregateMergesHistogramsInsteadOfAveragingPercentiles() {
        // Run 1: 99 samples at 10ms + 1 sample at 100ms
        LatencyHistogram h1 = new LatencyHistogram();
        for (int i = 0; i < 99; i++) {
            h1.record(10);
        }
        h1.record(100);

        // Run 2: 1 sample at 500ms (naive average of medians would be (10+500)/2 = 255ms!)
        LatencyHistogram h2 = new LatencyHistogram();
        h2.record(500);

        var acc = new LastRunAccumulator(true);
        acc.record(snapshot(PLAN_A, List.of(sampler("GET /items", 100, 0, h1)), List.of()));
        acc.record(snapshot(PLAN_A, List.of(sampler("GET /items", 1, 0, h2)), List.of()));

        Summary s = acc.summary();
        assertEquals(2, s.displayedRunCount());
        assertEquals(101, s.totalSamples());
        assertEquals(0, s.totalErrors());
        assertEquals(0.0, s.errorRatePct(), 1e-9);

        RowView row = s.requests().get(0);
        assertEquals(101, row.samples());
        // Merged 101 samples: 99x10ms, 1x100ms, 1x500ms
        // rank(50) = 51 -> 10ms, rank(95) = 96 -> 10ms, rank(99) = 100 -> 100ms, max = 500ms
        assertEquals(OptionalLong.of(10), row.medianMillis());
        assertEquals(OptionalLong.of(10), row.p95Millis());
        assertEquals(OptionalLong.of(100), row.p99Millis());
        assertEquals(OptionalLong.of(500), row.maxMillis());
    }

    @Test
    void aggregateAcrossThreeRangesMatchesExactCombinedPercentiles() {
        LatencyHistogram h1 = rangeHistogram(1, 100);
        LatencyHistogram h2 = rangeHistogram(101, 200);
        LatencyHistogram h3 = rangeHistogram(201, 300);

        var acc = new LastRunAccumulator(true);
        acc.record(snapshot(PLAN_A, List.of(sampler("POST /order", 100, 1, h1)), List.of()));
        acc.record(snapshot(PLAN_A, List.of(sampler("POST /order", 100, 2, h2)), List.of()));
        acc.record(snapshot(PLAN_A, List.of(sampler("POST /order", 100, 0, h3)), List.of()));

        Summary s = acc.summary();
        assertEquals(3, s.displayedRunCount());
        assertEquals(300, s.totalSamples());
        assertEquals(3, s.totalErrors());
        assertEquals(1.0, s.errorRatePct(), 1e-9);

        RowView row = s.requests().get(0);
        // Combined [1..300]: p50=150, p95=285, p99=297, max=300
        assertEquals(OptionalLong.of(150), row.medianMillis());
        assertEquals(OptionalLong.of(285), row.p95Millis());
        assertEquals(OptionalLong.of(297), row.p99Millis());
        assertEquals(OptionalLong.of(300), row.maxMillis());
        assertTrue(row.medianMillis().getAsLong() <= row.p95Millis().getAsLong());
        assertTrue(row.p95Millis().getAsLong() <= row.p99Millis().getAsLong());
        assertTrue(row.p99Millis().getAsLong() <= row.maxMillis().getAsLong());
    }

    @Test
    void largeLatenciesAboveExactThresholdStayWithinOnePercentAndNeverExceedMax() {
        LatencyHistogram h1 = new LatencyHistogram();
        LatencyHistogram h2 = new LatencyHistogram();
        for (int i = 0; i < 95; i++) {
            h1.record(2000);
        }
        for (int i = 0; i < 5; i++) {
            h1.record(5000);
        }
        for (int i = 0; i < 100; i++) {
            h2.record(2000);
        }

        LatencyHistogram merged = new LatencyHistogram();
        merged.merge(h1.snapshot());
        merged.merge(h2.snapshot());

        assertEquals(200, merged.count());
        assertEquals(5000, merged.max());
        long p50 = merged.percentile(50);
        long p99 = merged.percentile(99);
        assertTrue(p50 >= 2000 && p50 <= 2020, "p50 should be within 1% of 2000, was " + p50);
        assertTrue(p99 >= 5000 && p99 <= 5000, "p99 must be capped at exact max 5000, was " + p99);
    }

    @Test
    void clearEachRunReplacesTotalsButPreservesSparklineAndDelta() {
        var acc = new LastRunAccumulator(false);
        acc.record(snapshot(PLAN_A, List.of(sampler("GET /home", 10, 0, constantHistogram(100, 10))), List.of()));
        acc.record(snapshot(PLAN_A, List.of(sampler("GET /home", 20, 1, constantHistogram(125, 20))), List.of()));

        Summary s = acc.summary();
        assertEquals(1, s.displayedRunCount());
        assertEquals(2, s.latestRunNumber());
        assertEquals(20, s.totalSamples());
        assertEquals(1, s.totalErrors());
        assertEquals(5.0, s.errorRatePct(), 1e-9);
        assertEquals(2, s.runHistory().size());

        RowView row = s.requests().get(0);
        assertEquals(2, row.trend().size());
        assertEquals(OptionalLong.of(25), row.deltaPct());

        // Clear resets everything cleanly
        acc.clear();
        assertTrue(acc.summary().isEmpty());
        assertEquals(0, acc.summary().totalSamples());
        assertTrue(acc.summary().runHistory().isEmpty());
    }

    @Test
    void switchingFromAggregateToClearEachRunShowsLatestRunOnly() {
        var acc = new LastRunAccumulator(true);
        acc.record(snapshot(PLAN_A, List.of(sampler("GET /a", 10, 0, constantHistogram(50, 10))), List.of()));
        acc.record(snapshot(PLAN_A, List.of(sampler("GET /a", 30, 3, constantHistogram(80, 30))), List.of()));

        assertEquals(40, acc.summary().totalSamples());
        assertEquals(2, acc.summary().displayedRunCount());

        acc.setAggregate(false);
        assertEquals(30, acc.summary().totalSamples());
        assertEquals(1, acc.summary().displayedRunCount());
        assertEquals(10.0, acc.summary().errorRatePct(), 1e-9);
    }

    @Test
    void transactionsStaySeparateFromRequestsWithoutDoubleCounting() {
        var tx = transaction("Checkout", 5, 1, constantHistogram(900, 5),
                new FailingRequest("POST /pay", "500", "Internal Server Error"));
        // Sampler with the exact same name as the Transaction Controller must not collide!
        var sameNameSampler = sampler("Checkout", 20, 0, constantHistogram(50, 20));
        var cartSampler = sampler("GET /cart", 20, 0, constantHistogram(40, 20));

        var acc = new LastRunAccumulator(false);
        acc.record(snapshot(PLAN_A, List.of(sameNameSampler, cartSampler), List.of(tx)));

        Summary s = acc.summary();
        assertEquals(40, s.totalSamples()); // 20 + 20, NOT 45
        assertEquals(0, s.totalErrors());   // sampler errors only
        assertEquals(1, s.transactionCount());
        assertEquals(900, s.transactionScaleMax());
        assertEquals(50, s.requestScaleMax());

        RowView txRow = s.transactions().get(0);
        assertEquals(RowKind.TRANSACTION, txRow.kind());
        assertEquals(5, txRow.samples());
        assertEquals(1, txRow.errors());
        assertTrue(txRow.failureHint().contains("POST /pay"));
        assertTrue(txRow.failureHint().contains("500"));
    }

    @Test
    void deltaHandlesZeroAndMissingPreviousSafely() {
        assertEquals(OptionalLong.empty(),
                LastRunAccumulator.computeDeltaPct(OptionalLong.of(100), OptionalLong.empty()));
        assertEquals(OptionalLong.empty(),
                LastRunAccumulator.computeDeltaPct(OptionalLong.of(100), OptionalLong.of(0)));
        assertEquals(OptionalLong.of(25),
                LastRunAccumulator.computeDeltaPct(OptionalLong.of(125), OptionalLong.of(100)));
        assertEquals(OptionalLong.of(-12),
                LastRunAccumulator.computeDeltaPct(OptionalLong.of(88), OptionalLong.of(100)));
        assertEquals(OptionalLong.of(0),
                LastRunAccumulator.computeDeltaPct(OptionalLong.of(100), OptionalLong.of(100)));
    }

    @Test
    void historyIsBoundedToMaxHistoryRuns() {
        var acc = new LastRunAccumulator(false);
        for (int i = 1; i <= 20; i++) {
            acc.record(snapshot(PLAN_A, List.of(sampler("GET /ping", 5, 0, constantHistogram(i * 10L, 5))), List.of()));
        }
        Summary s = acc.summary();
        assertEquals(LastRunAccumulator.MAX_HISTORY, s.runHistory().size());
        assertEquals(9, s.runHistory().get(0).runNumber());
        assertEquals(20, s.runHistory().get(s.runHistory().size() - 1).runNumber());
        assertEquals(LastRunAccumulator.MAX_HISTORY, s.requests().get(0).trend().size());
    }

    @Test
    void firstSaveOfUntitledPlanPreservesAggregateHistory() {
        var untitled = new TestPlanContext("unsaved:abc-123", "Test Plan");
        var saved = new TestPlanContext("/tmp/plan-a.jmx", "plan-a.jmx");
        var acc = new LastRunAccumulator(true, plan -> plan.equals(untitled));

        acc.record(snapshot(untitled, List.of(sampler("GET /a", 10, 0, constantHistogram(50, 10))), List.of()));
        acc.record(snapshot(saved, List.of(sampler("GET /a", 15, 0, constantHistogram(75, 15))), List.of()));

        Summary s = acc.summary();
        assertEquals(2, s.displayedRunCount());
        assertEquals(25, s.totalSamples());
        assertEquals(2, s.runHistory().size());
        assertEquals(saved, acc.activePlan());
    }

    @Test
    void switchingTestPlanResetsHistoryAutomatically() {
        var acc = new LastRunAccumulator(true);
        acc.record(snapshot(PLAN_A, List.of(sampler("GET /a", 10, 0, constantHistogram(50, 10))), List.of()));
        acc.record(snapshot(PLAN_B, List.of(sampler("GET /b", 5, 0, constantHistogram(25, 5))), List.of()));

        Summary s = acc.summary();
        assertEquals(1, s.displayedRunCount());
        assertEquals(5, s.totalSamples());
        assertEquals(1, s.requests().size());
        assertEquals("GET /b", s.requests().get(0).label());
    }

    @Test
    void samplerFailureHintDoesNotCiteSoftFailureResponseCodeForJmeterError() {
        LatencyHistogram h = constantHistogram(100, 2);
        LatencyDistribution d = h.snapshot();
        Latency lat = new Latency(OptionalLong.of(100), OptionalLong.of(100), Optional.empty(), false, d);
        Sampler mixed = new Sampler("POST /pay", 2, 1, 1, lat, "200", "");
        Sampler pureError = new Sampler("POST /checkout", 2, 1, 0, lat, "500", "");

        var acc = new LastRunAccumulator(false);
        acc.record(snapshot(PLAN_A, List.of(mixed, pureError), List.of()));

        Summary s = acc.summary();
        assertNull(s.requests().get(0).failureHint());
        assertEquals("HTTP 500", s.requests().get(1).failureHint());
    }

    @Test
    void formattingAndPromptHelpersProduceCleanOutput() {
        var row = new RowView(RowKind.TRANSACTION, "Checkout | v2", 10,
                OptionalLong.of(420), OptionalLong.of(880), OptionalLong.of(950), OptionalLong.of(1250),
                2, "POST /pay (500)", OptionalLong.of(18), List.of());

        String summaryLine = LastRunAccumulator.formatRowSummary(row);
        assertTrue(summaryLine.startsWith("[TX] Checkout | v2"));
        assertTrue(summaryLine.contains("880 ms (+18%)"));
        assertTrue(summaryLine.contains("1.25 s"));

        String md = LastRunAccumulator.formatMarkdownTable(List.of(row));
        assertTrue(md.contains("| TX | Checkout \\| v2 | 10 |"));

        Summary s = new Summary(3, 3, 100, 2, 2.0, OptionalLong.of(880), 1,
                List.of(row), List.of(), List.of(), 1250, 100);
        String prompt = LastRunAccumulator.buildAskPrompt(row, s, true);
        assertTrue(prompt.contains("Diagnose 2 failures"));
        assertTrue(prompt.contains("Transaction Controller"));
        assertTrue(prompt.contains("POST /pay (500)"));
    }

    @Test
    void preservesExecutionOrderAcrossModes() {
        var login = sampler("POST /api/login", 1, 0, constantHistogram(73, 1));
        var jsr = sampler("JSR223 Sampler - Print extractedToken", 1, 0, constantHistogram(18, 1));
        var logout = sampler("DELETE /api/session", 1, 0, constantHistogram(25, 1));

        var acc = new LastRunAccumulator(true);
        acc.record(snapshot(PLAN_A, List.of(login, jsr), List.of()));
        acc.record(snapshot(PLAN_A, List.of(login, jsr, logout), List.of()));

        assertEquals(List.of("POST /api/login", "JSR223 Sampler - Print extractedToken", "DELETE /api/session"),
                acc.summary().requests().stream().map(RowView::label).toList());

        acc.setAggregate(false);
        assertEquals(List.of("POST /api/login", "JSR223 Sampler - Print extractedToken", "DELETE /api/session"),
                acc.summary().requests().stream().map(RowView::label).toList());
    }

    private static LatencyHistogram rangeHistogram(int from, int to) {
        LatencyHistogram h = new LatencyHistogram();
        for (int i = from; i <= to; i++) {
            h.record(i);
        }
        return h;
    }

    private static LatencyHistogram constantHistogram(long ms, int count) {
        LatencyHistogram h = new LatencyHistogram();
        for (int i = 0; i < count; i++) {
            h.record(ms);
        }
        return h;
    }

    private static Sampler sampler(String label, long samples, long errors, LatencyHistogram h) {
        LatencyDistribution d = h.snapshot();
        Latency latency = new Latency(
                OptionalLong.of(d.percentile(50)),
                OptionalLong.of(d.maxMillis()),
                Optional.empty(),
                false,
                d);
        return new Sampler(label, samples, errors, 0, latency, errors > 0 ? "500" : "200", null);
    }

    private static Transaction transaction(String label, long samples, long failed,
                                           LatencyHistogram h, FailingRequest failingRequest) {
        LatencyDistribution d = h.snapshot();
        Latency latency = new Latency(
                OptionalLong.of(d.percentile(50)),
                OptionalLong.of(d.maxMillis()),
                Optional.empty(),
                false,
                d);
        return new Transaction(label, samples, failed, latency, Optional.ofNullable(failingRequest));
    }

    private static SmokeRunSnapshot snapshot(TestPlanContext plan, List<Sampler> samplers,
                                             List<Transaction> transactions) {
        long totalSamples = 0;
        long totalErrors = 0;
        LatencyHistogram overall = new LatencyHistogram();
        for (Sampler s : samplers) {
            totalSamples += s.samples();
            totalErrors += s.jmeterErrors();
            overall.merge(s.latency().distribution());
        }
        LatencyDistribution dist = overall.snapshot();
        Latency overallLatency = dist.isEmpty()
                ? new Latency(OptionalLong.empty(), OptionalLong.empty(), Optional.empty(), false)
                : new Latency(OptionalLong.of(dist.percentile(50)), OptionalLong.of(dist.maxMillis()),
                        Optional.empty(), false, dist);
        return new SmokeRunSnapshot(UUID.randomUUID(), plan, Source.MANUAL, Instant.now(),
                totalSamples, 1, 1, totalErrors, 0, false, false,
                overallLatency, samplers, List.of(), 0, transactions, 0,
                transactions.stream().anyMatch(t -> t.failed() > 0));
    }
}
