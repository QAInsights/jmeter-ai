package org.qainsights.jmeter.ai.smoke;

import java.lang.ref.WeakReference;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import org.apache.jmeter.assertions.AssertionResult;
import org.apache.jmeter.samplers.SampleResult;
import org.qainsights.jmeter.ai.service.session.TestPlanContext;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.FailingRequest;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Latency;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Percentiles;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Sampler;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Source;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Transaction;
import org.qainsights.jmeter.ai.utils.SafeText;

final class SmokeRunCapture {
    static final int MAX_LABELS = 128;
    static final int MAX_RUN_TIMINGS = 2048;
    static final int MAX_SAMPLER_TIMINGS = 256;
    private static final int MAX_TEXT = 512;
    static final int MIN_PERCENTILE_SAMPLES = 100;
    private static final String RESPONSE_EQUALS_DIFF = "/\n\n****** received  :";

    private final TestPlanContext plan;
    private final Source source;
    private final RunPhases phases;
    private final UUID id = UUID.randomUUID();
    private final Instant startedAt = Instant.now();
    private final Timings overall = new Timings(MAX_RUN_TIMINGS);
    private final Map<String, SamplerStats> labels = new LinkedHashMap<>();
    private final Map<String, TransactionStats> transactions = new LinkedHashMap<>();
    private final Map<String, Set<String>> transactionAncestors = new LinkedHashMap<>();
    private final Map<String, Integer> transactionOccurrences = new LinkedHashMap<>();
    private final ThreadLocal<WeakReference<SampleResult>> correctedDefaultTransaction = new ThreadLocal<>();
    private long usersStarted;
    private int activeThreads;
    private int peakActiveThreads;
    private long jmeterErrors;
    private long softFailures;
    private long untrackedSamples;
    private long untrackedTransactions;
    private boolean hasTransactionFailures;

    SmokeRunCapture(TestPlanContext plan, Source source) {
        this(plan, source, null);
    }

    /** @param phases also receives every sample when the run is split into phases; otherwise null */
    SmokeRunCapture(TestPlanContext plan, Source source, RunPhases phases) {
        this.plan = plan;
        this.source = source;
        this.phases = phases;
    }

    void requestStarted(String name) {
        if (phases != null) {
            phases.requestStarted(clean(name));
        }
    }

    void requestEnded() {
        if (phases != null) {
            phases.requestEnded();
        }
    }

    synchronized void threadStarted() {
        usersStarted++;
        peakActiveThreads = Math.max(peakActiveThreads, ++activeThreads);
    }

    synchronized void threadFinished() {
        activeThreads--;
    }

    synchronized void record(SampleResult result, boolean softFailure) {
        boolean error = !result.isSuccessful();
        boolean soft = !error && softFailure;
        if (error) {
            jmeterErrors++;
        } else if (soft) {
            softFailures++;
        }
        overall.record(result.getTime());
        String label = clean(result.getSampleLabel());
        if (phases != null) {
            phases.record(label, result, error, soft);
        }
        SamplerStats sampler = labels.get(label);
        if (sampler == null) {
            if (labels.size() == MAX_LABELS) {
                untrackedSamples++;
                return;
            }
            sampler = new SamplerStats();
            labels.put(label, sampler);
        }
        sampler.record(result, error, soft);
    }

    synchronized SmokeRunSnapshot snapshot(boolean timedOut) {
        return snapshot(timedOut, false);
    }

    synchronized void registerTransactionHierarchy(String name) {
        registerTransactionHierarchy(name, List.of());
    }

    synchronized void registerTransactionHierarchy(String name, List<String> ancestors) {
        String label = clean(name);
        transactionOccurrences.merge(label, 1, Integer::sum);
        Set<String> lineage = transactionAncestors.computeIfAbsent(label, ignored -> new LinkedHashSet<>());
        for (String ancestor : ancestors) {
            String cleanAncestor = clean(ancestor);
            if (!cleanAncestor.equals(label)) {
                lineage.add(cleanAncestor);
            }
        }
    }

    synchronized void recordTransaction(SampleResult result, FailingRequest failure) {
        boolean failed = !result.isSuccessful() || failure != null;
        hasTransactionFailures |= failed;
        if (phases != null) {
            phases.recordTransaction(clean(result.getSampleLabel()), result, failed);
        }
        TransactionStats transaction = transactionStats(result);
        if (transaction == null) {
            untrackedTransactions++;
            return;
        }
        transaction.recordStartTime(result.getStartTime());
        transaction.timings.record(result.getTime());
        if (failed) {
            transaction.errors++;
        }
        transaction.recordFailure(failure);
    }

    synchronized void recordTransactionFailure(SampleResult result, FailingRequest failure) {
        hasTransactionFailures = true;
        TransactionStats transaction = transactionStats(result);
        // In mixed nesting JMeter can emit a successful default wrapper around a failed request.
        // More than one scoped listener may see the same wrapper for controllers with the same label.
        if (result.isSuccessful()) {
            var previous = correctedDefaultTransaction.get();
            if (previous == null || previous.get() != result) {
                if (transaction != null) {
                    transaction.errors++;
                }
                if (phases != null) {
                    phases.failTransaction(clean(result.getSampleLabel()), result);
                }
                correctedDefaultTransaction.set(new WeakReference<>(result));
            }
        }
        if (transaction != null) {
            transaction.recordFailure(failure);
        }
    }

    private TransactionStats transactionStats(SampleResult result) {
        String label = clean(result.getSampleLabel());
        TransactionStats transaction = transactions.get(label);
        if (transaction == null && transactions.size() < MAX_LABELS) {
            transaction = new TransactionStats();
            transactions.put(label, transaction);
        }
        return transaction;
    }

    static FailingRequest failingRequest(SampleResult result) {
        String assertion = "";
        for (AssertionResult check : result.getAssertionResults()) {
            if (check.isFailure() || check.isError()) {
                assertion = assertionMessage(check);
                if (!assertion.isBlank()) {
                    break;
                }
            }
        }
        return new FailingRequest(clean(result.getSampleLabel()), clean(result.getResponseCode()), assertion);
    }

    synchronized SmokeRunSnapshot snapshot(boolean timedOut, boolean stopped) {
        List<Sampler> samplers = labels.entrySet().stream()
                .map(entry -> entry.getValue().snapshot(entry.getKey()))
                .toList();
        List<Sampler> failures = samplers.stream().filter(sampler -> sampler.failures() > 0)
                .sorted(Comparator.comparingLong(Sampler::failures).reversed().thenComparing(Sampler::label))
                .limit(5).toList();
        List<Transaction> orderedTransactions = transactionSnapshots();
        return new SmokeRunSnapshot(id, plan, source, startedAt, overall.count, usersStarted,
                peakActiveThreads, jmeterErrors, softFailures, timedOut, stopped, overall.snapshot(true), samplers,
                failures, untrackedSamples, orderedTransactions, untrackedTransactions,
                hasTransactionFailures);
    }

    private List<Transaction> transactionSnapshots() {
        List<Map.Entry<String, TransactionStats>> byStart = transactions.entrySet().stream()
                .filter(entry -> entry.getValue().timings.count > 0)
                .sorted(Comparator.comparingLong(entry -> entry.getValue().firstStartTime))
                .collect(Collectors.toCollection(ArrayList::new));
        List<Transaction> ordered = new ArrayList<>(byStart.size());
        int index = 0;
        while (index < byStart.size()) {
            int end = index + 1;
            long start = byStart.get(index).getValue().firstStartTime;
            while (end < byStart.size() && byStart.get(end).getValue().firstStartTime == start) {
                end++;
            }
            for (Map.Entry<String, TransactionStats> entry : stableTieOrder(byStart.subList(index, end))) {
                ordered.add(entry.getValue().snapshot(entry.getKey()));
            }
            index = end;
        }
        return ordered;
    }

    /** Stable topological order: ancestors lead descendants, while unrelated ties keep first-recorded order. */
    private List<Map.Entry<String, TransactionStats>> stableTieOrder(List<Map.Entry<String, TransactionStats>> tied) {
        int count = tied.size();
        if (count < 2) {
            return tied;
        }
        boolean[][] before = new boolean[count][count];
        int[] incoming = new int[count];
        for (int ancestor = 0; ancestor < count; ancestor++) {
            for (int descendant = 0; descendant < count; descendant++) {
                if (ancestor != descendant && isAncestor(tied.get(ancestor).getKey(), tied.get(descendant).getKey())
                        && !before[descendant][ancestor]) {
                    before[ancestor][descendant] = true;
                    incoming[descendant]++;
                }
            }
        }

        PriorityQueue<Integer> ready = new PriorityQueue<>();
        for (int index = 0; index < count; index++) {
            if (incoming[index] == 0) {
                ready.add(index);
            }
        }
        List<Map.Entry<String, TransactionStats>> ordered = new ArrayList<>(count);
        boolean[] emitted = new boolean[count];
        while (!ready.isEmpty()) {
            int next = ready.poll();
            emitted[next] = true;
            ordered.add(tied.get(next));
            for (int descendant = 0; descendant < count; descendant++) {
                if (before[next][descendant]) {
                    before[next][descendant] = false;
                    if (--incoming[descendant] == 0) {
                        ready.add(descendant);
                    }
                }
            }
        }
        // If ancestry registration is contradictory, keep the remaining rows in observed order.
        for (int index = 0; index < count; index++) {
            if (!emitted[index]) {
                ordered.add(tied.get(index));
            }
        }
        return ordered;
    }

    private boolean isAncestor(String ancestor, String descendant) {
        if (transactionOccurrences.getOrDefault(ancestor, 0) != 1
                || transactionOccurrences.getOrDefault(descendant, 0) != 1) {
            return false;
        }
        return transactionAncestors.getOrDefault(descendant, Set.of()).contains(ancestor);
    }

    static String clean(String value) {
        if (value == null) {
            return "";
        }
        String clean = SafeText.redactSensitiveValues(SafeText.redactUrls(value));
        return clean.substring(0, Math.min(MAX_TEXT, clean.length()));
    }

    private static String assertionMessage(AssertionResult check) {
        String message = check.getFailureMessage();
        int diff = message == null ? -1 : message.indexOf(RESPONSE_EQUALS_DIFF);
        return clean(diff < 0 ? message : message.substring(0, diff));
    }

    private static final class SamplerStats {
        private final Timings timings = new Timings(MAX_SAMPLER_TIMINGS);
        private long jmeterErrors;
        private long softFailures;
        private String responseCode = "";
        private String assertion = "";

        void record(SampleResult result, boolean error, boolean soft) {
            timings.record(result.getTime());
            if (error) {
                jmeterErrors++;
            } else if (soft) {
                softFailures++;
            } else {
                return;
            }
            if (responseCode.isEmpty()) {
                responseCode = clean(result.getResponseCode());
            }
            if (assertion.isEmpty()) {
                for (AssertionResult check : result.getAssertionResults()) {
                    if (check.isFailure() || check.isError()) {
                        assertion = assertionMessage(check);
                        if (!assertion.isBlank()) {
                            responseCode = clean(result.getResponseCode());
                            break;
                        }
                    }
                }
            }
        }

        Sampler snapshot(String label) {
            return new Sampler(label, timings.count, jmeterErrors, softFailures,
                    timings.snapshot(true), responseCode, assertion);
        }
    }

    private static final class TransactionStats {
        private final Timings timings = new Timings(MAX_SAMPLER_TIMINGS);
        private long firstStartTime = Long.MAX_VALUE;
        private long errors;
        private FailingRequest failure;

        void recordStartTime(long startTime) {
            if (startTime < firstStartTime) {
                firstStartTime = startTime;
            }
        }

        void recordFailure(FailingRequest request) {
            if (request != null && (failure == null || (failure.firstAssertionMessage().isBlank()
                    && !request.firstAssertionMessage().isBlank()))) {
                failure = request;
            }
        }

        Transaction snapshot(String label) {
            return new Transaction(label, timings.count, errors, timings.snapshot(false), Optional.ofNullable(failure));
        }
    }

    private static final class Timings {
        private final long[] reservoir;
        private final LatencyHistogram histogram = new LatencyHistogram();
        private long count;
        private long max;

        Timings(int capacity) {
            reservoir = new long[capacity];
        }

        void record(long millis) {
            long value = Math.max(0, millis);
            histogram.record(value);
            max = Math.max(max, value);
            count++;
            long slot = count <= reservoir.length ? count - 1 : ThreadLocalRandom.current().nextLong(count);
            if (slot < reservoir.length) {
                reservoir[(int) slot] = value;
            }
        }

        Latency snapshot(boolean includePercentiles) {
            if (count == 0) {
                return new Latency(OptionalLong.empty(), OptionalLong.empty(), Optional.empty(), false);
            }
            int size = (int) Math.min(count, reservoir.length);
            long[] sorted = Arrays.copyOf(reservoir, size);
            Arrays.sort(sorted);
            long median = percentile(sorted, 50);
            Optional<Percentiles> percentiles = includePercentiles && count >= MIN_PERCENTILE_SAMPLES
                    ? Optional.of(new Percentiles(median, percentile(sorted, 95), percentile(sorted, 99)))
                    : Optional.empty();
            return new Latency(OptionalLong.of(median), OptionalLong.of(max), percentiles, count > size,
                    histogram.snapshot());
        }

        private static long percentile(long[] sorted, int pct) {
            return sorted[(pct * sorted.length - 1) / 100];
        }
    }
}
