package org.qainsights.jmeter.ai.gui.desktop;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalLong;
import java.util.function.Predicate;
import org.qainsights.jmeter.ai.service.session.TestPlanContext;
import org.qainsights.jmeter.ai.smoke.LatencyDistribution;
import org.qainsights.jmeter.ai.smoke.LatencyHistogram;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot;

/**
 * Pure state and statistics engine for {@link LastRunPanel}.
 *
 * <p>Maintains both the latest single run and an exact histogram-merged aggregate across runs,
 * separating Transaction Controllers from regular Samplers so neither totals nor range scales
 * interfere with each other.
 */
final class LastRunAccumulator {
    static final int MAX_HISTORY = 12;

    enum RowKind {
        TRANSACTION,
        REQUEST
    }

    record RunPoint(int runNumber, long overallP95Millis, long errors) { }

    record TrendPoint(long p95Millis, boolean hadErrors) { }

    record RowView(RowKind kind, String label, long samples,
                   OptionalLong medianMillis, OptionalLong p95Millis,
                   OptionalLong p99Millis, OptionalLong maxMillis,
                   long errors, String failureHint,
                   OptionalLong deltaPct, List<TrendPoint> trend) {
        boolean isTransaction() {
            return kind == RowKind.TRANSACTION;
        }
    }

    record Summary(int displayedRunCount, int latestRunNumber, long totalSamples,
                   long totalErrors, double errorRatePct, OptionalLong overallP95Millis,
                   int transactionCount, List<RowView> transactions, List<RowView> requests,
                   List<RunPoint> runHistory, long transactionScaleMax, long requestScaleMax) {
        static final Summary EMPTY = new Summary(0, 0, 0, 0, 0.0, OptionalLong.empty(), 0,
                List.of(), List.of(), List.of(), 1L, 1L);

        boolean isEmpty() {
            return displayedRunCount == 0 || (transactions.isEmpty() && requests.isEmpty());
        }
    }

    private static final class Bucket {
        final RowKind kind;
        final String label;
        final LatencyHistogram histogram = new LatencyHistogram();
        long samples;
        long errors;
        String failureHint;
        OptionalLong fallbackMedian = OptionalLong.empty();
        OptionalLong fallbackP95 = OptionalLong.empty();
        OptionalLong fallbackP99 = OptionalLong.empty();
        OptionalLong fallbackMax = OptionalLong.empty();

        Bucket(RowKind kind, String label) {
            this.kind = kind;
            this.label = label;
        }

        void add(long count, long err, SmokeRunSnapshot.Latency latency, String hint) {
            samples += Math.max(0, count);
            errors += Math.max(0, err);
            if (hint != null && !hint.isBlank()) {
                failureHint = hint;
            }
            LatencyDistribution dist = latency == null ? LatencyDistribution.EMPTY : latency.distribution();
            if (!dist.isEmpty()) {
                histogram.merge(dist);
            } else if (latency != null) {
                fallbackMedian = latency.medianMillis();
                fallbackP95 = latency.percentiles().map(p -> OptionalLong.of(p.p95Millis())).orElse(OptionalLong.empty());
                fallbackP99 = latency.percentiles().map(p -> OptionalLong.of(p.p99Millis())).orElse(OptionalLong.empty());
                if (latency.maxMillis().isPresent()) {
                    long nextMax = latency.maxMillis().getAsLong();
                    fallbackMax = fallbackMax.isPresent()
                            ? OptionalLong.of(Math.max(fallbackMax.getAsLong(), nextMax))
                            : OptionalLong.of(nextMax);
                }
            }
        }

        OptionalLong median() {
            return !histogram.isEmpty() ? OptionalLong.of(histogram.percentile(50)) : fallbackMedian;
        }

        OptionalLong p95() {
            return !histogram.isEmpty() ? OptionalLong.of(histogram.percentile(95)) : fallbackP95;
        }

        OptionalLong p99() {
            return !histogram.isEmpty() ? OptionalLong.of(histogram.percentile(99)) : fallbackP99;
        }

        OptionalLong max() {
            return !histogram.isEmpty() ? OptionalLong.of(histogram.max()) : fallbackMax;
        }
    }

    private final Predicate<TestPlanContext> firstSaveMatcher;
    private boolean aggregate;
    private TestPlanContext activePlan;
    private int runCounter;
    private int aggregatedRuns;
    private SmokeRunSnapshot latestSnapshot;
    private long aggregatedSamples;
    private long aggregatedErrors;
    private LatencyHistogram overallHistogram = new LatencyHistogram();
    private final Map<String, Bucket> aggregatedTransactions = new LinkedHashMap<>();
    private final Map<String, Bucket> aggregatedRequests = new LinkedHashMap<>();
    private final Deque<RunPoint> runHistory = new ArrayDeque<>();
    private final Map<String, Deque<TrendPoint>> transactionTrends = new LinkedHashMap<>();
    private final Map<String, Deque<TrendPoint>> requestTrends = new LinkedHashMap<>();

    LastRunAccumulator(boolean aggregate) {
        this(aggregate, TestPlanContext::matchesFirstSave);
    }

    LastRunAccumulator(boolean aggregate, Predicate<TestPlanContext> firstSaveMatcher) {
        this.aggregate = aggregate;
        this.firstSaveMatcher = firstSaveMatcher == null ? TestPlanContext::matchesFirstSave : firstSaveMatcher;
    }

    boolean isAggregate() {
        return aggregate;
    }

    void setAggregate(boolean aggregate) {
        this.aggregate = aggregate;
    }

    TestPlanContext activePlan() {
        return activePlan;
    }

    void updateActivePlan(TestPlanContext next) {
        if (activePlan != null && next != null && next.isPresent()) {
            activePlan = next;
        }
    }

    void clear() {
        runCounter = 0;
        aggregatedRuns = 0;
        latestSnapshot = null;
        resetAggregated();
        runHistory.clear();
        transactionTrends.clear();
        requestTrends.clear();
    }

    void record(SmokeRunSnapshot snapshot) {
        if (snapshot == null) {
            return;
        }
        if (activePlan != null && snapshot.plan() != null
                && !activePlan.equals(snapshot.plan())
                && !firstSaveMatcher.test(activePlan)) {
            clear();
        }
        activePlan = snapshot.plan();
        runCounter++;
        latestSnapshot = snapshot;

        if (!aggregate) {
            resetAggregated();
        }
        mergeIntoAggregated(snapshot);

        OptionalLong overallP95 = extractP95(snapshot.latency());
        if (overallP95.isPresent()) {
            appendBounded(runHistory, new RunPoint(runCounter, overallP95.getAsLong(), snapshot.jmeterErrors()));
        }
        for (SmokeRunSnapshot.Transaction tx : snapshot.transactions()) {
            OptionalLong p95 = extractP95(tx.latency());
            if (p95.isPresent()) {
                Deque<TrendPoint> deque = transactionTrends.computeIfAbsent(tx.label(), k -> new ArrayDeque<>());
                appendBounded(deque, new TrendPoint(p95.getAsLong(), tx.failed() > 0));
            }
        }
        for (SmokeRunSnapshot.Sampler sampler : snapshot.samplers()) {
            OptionalLong p95 = extractP95(sampler.latency());
            if (p95.isPresent()) {
                Deque<TrendPoint> deque = requestTrends.computeIfAbsent(sampler.label(), k -> new ArrayDeque<>());
                appendBounded(deque, new TrendPoint(p95.getAsLong(), sampler.jmeterErrors() > 0));
            }
        }
    }

    Summary summary() {
        if (latestSnapshot == null) {
            return Summary.EMPTY;
        }
        if (aggregate && aggregatedRuns > 0) {
            return buildAggregatedSummary();
        }
        return buildLatestSummary();
    }

    private void resetAggregated() {
        aggregatedRuns = 0;
        aggregatedSamples = 0;
        aggregatedErrors = 0;
        overallHistogram = new LatencyHistogram();
        aggregatedTransactions.clear();
        aggregatedRequests.clear();
    }

    private void mergeIntoAggregated(SmokeRunSnapshot snapshot) {
        aggregatedRuns++;
        aggregatedSamples += Math.max(0, snapshot.samples());
        aggregatedErrors += Math.max(0, snapshot.jmeterErrors());
        if (snapshot.latency() != null && !snapshot.latency().distribution().isEmpty()) {
            overallHistogram.merge(snapshot.latency().distribution());
        }
        for (SmokeRunSnapshot.Transaction tx : snapshot.transactions()) {
            Bucket bucket = aggregatedTransactions.computeIfAbsent(tx.label(),
                    label -> new Bucket(RowKind.TRANSACTION, label));
            bucket.add(tx.samples(), tx.failed(), tx.latency(), transactionFailureHint(tx));
        }
        for (SmokeRunSnapshot.Sampler sampler : snapshot.samplers()) {
            Bucket bucket = aggregatedRequests.computeIfAbsent(sampler.label(),
                    label -> new Bucket(RowKind.REQUEST, label));
            bucket.add(sampler.samples(), sampler.jmeterErrors(), sampler.latency(), samplerFailureHint(sampler));
        }
    }

    private Summary buildLatestSummary() {
        List<RowView> transactions = new ArrayList<>(latestSnapshot.transactions().size());
        long txScaleMax = 1L;
        for (SmokeRunSnapshot.Transaction tx : latestSnapshot.transactions()) {
            List<TrendPoint> trend = trendList(transactionTrends.get(tx.label()));
            OptionalLong max = extractMax(tx.latency());
            if (max.isPresent()) {
                txScaleMax = Math.max(txScaleMax, max.getAsLong());
            }
            transactions.add(new RowView(RowKind.TRANSACTION, tx.label(), tx.samples(),
                    extractMedian(tx.latency()), extractP95(tx.latency()), extractP99(tx.latency()), max,
                    tx.failed(), transactionFailureHint(tx), computeDeltaFromTrend(trend), trend));
        }

        List<RowView> requests = new ArrayList<>(latestSnapshot.samplers().size());
        long reqScaleMax = 1L;
        for (SmokeRunSnapshot.Sampler sampler : latestSnapshot.samplers()) {
            List<TrendPoint> trend = trendList(requestTrends.get(sampler.label()));
            OptionalLong max = extractMax(sampler.latency());
            if (max.isPresent()) {
                reqScaleMax = Math.max(reqScaleMax, max.getAsLong());
            }
            requests.add(new RowView(RowKind.REQUEST, sampler.label(), sampler.samples(),
                    extractMedian(sampler.latency()), extractP95(sampler.latency()), extractP99(sampler.latency()), max,
                    sampler.jmeterErrors(), samplerFailureHint(sampler), computeDeltaFromTrend(trend), trend));
        }

        long samples = Math.max(0, latestSnapshot.samples());
        long errors = Math.max(0, latestSnapshot.jmeterErrors());
        double errorRatePct = samples == 0 ? 0.0 : (errors * 100.0) / samples;
        return new Summary(1, runCounter, samples, errors, errorRatePct,
                extractP95(latestSnapshot.latency()), transactions.size(),
                List.copyOf(transactions), List.copyOf(requests),
                List.copyOf(runHistory), txScaleMax, reqScaleMax);
    }

    private Summary buildAggregatedSummary() {
        List<RowView> transactions = new ArrayList<>(aggregatedTransactions.size());
        long txScaleMax = 1L;
        for (Bucket bucket : aggregatedTransactions.values()) {
            List<TrendPoint> trend = trendList(transactionTrends.get(bucket.label));
            OptionalLong max = bucket.max();
            if (max.isPresent()) {
                txScaleMax = Math.max(txScaleMax, max.getAsLong());
            }
            transactions.add(new RowView(RowKind.TRANSACTION, bucket.label, bucket.samples,
                    bucket.median(), bucket.p95(), bucket.p99(), max,
                    bucket.errors, bucket.failureHint, computeDeltaFromTrend(trend), trend));
        }

        List<RowView> requests = new ArrayList<>(aggregatedRequests.size());
        long reqScaleMax = 1L;
        for (Bucket bucket : aggregatedRequests.values()) {
            List<TrendPoint> trend = trendList(requestTrends.get(bucket.label));
            OptionalLong max = bucket.max();
            if (max.isPresent()) {
                reqScaleMax = Math.max(reqScaleMax, max.getAsLong());
            }
            requests.add(new RowView(RowKind.REQUEST, bucket.label, bucket.samples,
                    bucket.median(), bucket.p95(), bucket.p99(), max,
                    bucket.errors, bucket.failureHint, computeDeltaFromTrend(trend), trend));
        }

        double errorRatePct = aggregatedSamples == 0 ? 0.0 : (aggregatedErrors * 100.0) / aggregatedSamples;
        OptionalLong overallP95 = !overallHistogram.isEmpty()
                ? OptionalLong.of(overallHistogram.percentile(95))
                : extractP95(latestSnapshot.latency());
        return new Summary(aggregatedRuns, runCounter, aggregatedSamples, aggregatedErrors, errorRatePct,
                overallP95, transactions.size(),
                List.copyOf(transactions), List.copyOf(requests),
                List.copyOf(runHistory), txScaleMax, reqScaleMax);
    }

    static OptionalLong computeDeltaPct(OptionalLong currentP95, OptionalLong previousP95) {
        if (currentP95.isEmpty() || previousP95.isEmpty()) {
            return OptionalLong.empty();
        }
        long prev = previousP95.getAsLong();
        if (prev <= 0) {
            return OptionalLong.empty();
        }
        long cur = currentP95.getAsLong();
        return OptionalLong.of(Math.round(((double) (cur - prev) * 100.0) / prev));
    }

    private static OptionalLong computeDeltaFromTrend(List<TrendPoint> trend) {
        if (trend.size() < 2) {
            return OptionalLong.empty();
        }
        long prev = trend.get(trend.size() - 2).p95Millis();
        long cur = trend.get(trend.size() - 1).p95Millis();
        return computeDeltaPct(OptionalLong.of(cur), OptionalLong.of(prev));
    }

    private static OptionalLong extractMedian(SmokeRunSnapshot.Latency latency) {
        if (latency == null) return OptionalLong.empty();
        if (!latency.distribution().isEmpty()) {
            return OptionalLong.of(latency.distribution().percentile(50));
        }
        return latency.medianMillis();
    }

    private static OptionalLong extractP95(SmokeRunSnapshot.Latency latency) {
        if (latency == null) return OptionalLong.empty();
        if (!latency.distribution().isEmpty()) {
            return OptionalLong.of(latency.distribution().percentile(95));
        }
        return latency.percentiles().map(p -> OptionalLong.of(p.p95Millis())).orElse(OptionalLong.empty());
    }

    private static OptionalLong extractP99(SmokeRunSnapshot.Latency latency) {
        if (latency == null) return OptionalLong.empty();
        if (!latency.distribution().isEmpty()) {
            return OptionalLong.of(latency.distribution().percentile(99));
        }
        return latency.percentiles().map(p -> OptionalLong.of(p.p99Millis())).orElse(OptionalLong.empty());
    }

    private static OptionalLong extractMax(SmokeRunSnapshot.Latency latency) {
        if (latency == null) return OptionalLong.empty();
        if (!latency.distribution().isEmpty()) {
            return OptionalLong.of(latency.distribution().maxMillis());
        }
        return latency.maxMillis();
    }

    private static String samplerFailureHint(SmokeRunSnapshot.Sampler sampler) {
        if (sampler.firstAssertionMessage() != null && !sampler.firstAssertionMessage().isBlank()) {
            return sampler.firstAssertionMessage();
        }
        if (sampler.jmeterErrors() > 0 && sampler.softFailures() == 0
                && sampler.responseCode() != null && !sampler.responseCode().isBlank()) {
            return "HTTP " + sampler.responseCode();
        }
        return null;
    }

    private static String transactionFailureHint(SmokeRunSnapshot.Transaction tx) {
        if (tx.failingRequest().isEmpty()) {
            return null;
        }
        var fail = tx.failingRequest().get();
        StringBuilder sb = new StringBuilder(fail.label());
        if (fail.responseCode() != null && !fail.responseCode().isBlank()) {
            sb.append(" (").append(fail.responseCode()).append(')');
        }
        if (fail.firstAssertionMessage() != null && !fail.firstAssertionMessage().isBlank()) {
            sb.append(": ").append(fail.firstAssertionMessage());
        }
        return sb.toString();
    }

    private static <T> void appendBounded(Deque<T> deque, T item) {
        deque.addLast(item);
        while (deque.size() > MAX_HISTORY) {
            deque.removeFirst();
        }
    }

    private static List<TrendPoint> trendList(Deque<TrendPoint> deque) {
        return deque == null || deque.isEmpty() ? List.of() : List.copyOf(deque);
    }

    static String formatMillis(OptionalLong millis) {
        if (millis.isEmpty()) {
            return "—";
        }
        long ms = millis.getAsLong();
        return ms >= 1000 ? String.format(Locale.US, "%.2f s", ms / 1000.0) : ms + " ms";
    }

    static String formatRowSummary(RowView row) {
        String prefix = row.isTransaction() ? "[TX] " : "";
        String delta = row.deltaPct().isPresent()
                ? " (" + (row.deltaPct().getAsLong() > 0 ? "+" : "") + row.deltaPct().getAsLong() + "%)"
                : "";
        return String.format(Locale.US,
                "%s%s — %,d samples · med %s · p95 %s%s · p99 %s · max %s · %,d errors",
                prefix, row.label(), row.samples(),
                formatMillis(row.medianMillis()),
                formatMillis(row.p95Millis()), delta,
                formatMillis(row.p99Millis()),
                formatMillis(row.maxMillis()),
                row.errors());
    }

    static String formatMarkdownTable(List<RowView> rows) {
        StringBuilder sb = new StringBuilder();
        sb.append("| Type | Name | Samples | Median | p95 | p99 | Max | Errors |\n");
        sb.append("| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |\n");
        for (RowView row : rows) {
            sb.append("| ")
                    .append(row.isTransaction() ? "TX" : "Request")
                    .append(" | ")
                    .append(row.label().replace("|", "\\|"))
                    .append(" | ")
                    .append(row.samples())
                    .append(" | ")
                    .append(formatMillis(row.medianMillis()))
                    .append(" | ")
                    .append(formatMillis(row.p95Millis()))
                    .append(" | ")
                    .append(formatMillis(row.p99Millis()))
                    .append(" | ")
                    .append(formatMillis(row.maxMillis()))
                    .append(" | ")
                    .append(row.errors())
                    .append(" |\n");
        }
        return sb.toString();
    }

    static String buildAskPrompt(RowView row, Summary summary, boolean aggregate) {
        String modeLabel = aggregate
                ? "Aggregated across " + summary.displayedRunCount() + " runs"
                : "Run #" + summary.latestRunNumber();
        String kindLabel = row.isTransaction() ? "Transaction Controller" : "Sampler";
        StringBuilder sb = new StringBuilder();
        if (row.errors() > 0) {
            sb.append("Diagnose ").append(row.errors()).append(row.errors() == 1 ? " failure" : " failures")
                    .append(" in ").append(kindLabel).append(" \"").append(row.label()).append("\" (")
                    .append(modeLabel).append(").\n");
        } else {
            sb.append("Analyze latency for ").append(kindLabel).append(" \"").append(row.label()).append("\" (")
                    .append(modeLabel).append(").\n");
        }
        sb.append("Metrics: ").append(formatRowSummary(row));
        if (row.failureHint() != null && !row.failureHint().isBlank()) {
            sb.append("\nFailure detail: ").append(row.failureHint());
        }
        return sb.toString();
    }
}
