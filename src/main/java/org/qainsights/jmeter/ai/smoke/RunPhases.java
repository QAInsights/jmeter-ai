package org.qainsights.jmeter.ai.smoke;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;
import org.apache.jmeter.samplers.SampleResult;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot.PhaseResult;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot.Stats;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Percentiles;

/**
 * Splits one run's samples by {@link RunPhase}. The caller moves the run forward with {@link #advance}.
 * <p>
 * A sample that was in flight at any point during the fault counts as {@link RunPhase#FAULT}, so a request that
 * hangs until after the fault is removed still shows up as fault impact. One still in flight when injection is
 * requested counts as {@link RunPhase#INJECTING}, which keeps it out of the baseline. Any other sample belongs
 * to the phase it started in. Samples reported after {@link #end} are ignored, because stopping a test aborts the
 * requests in flight and those failures say nothing about the application.
 */
public final class RunPhases {
    private final LongSupplier clock;
    private final Map<RunPhase, Long> startTimes = new EnumMap<>(RunPhase.class);
    private final Map<RunPhase, PhaseStats> stats = new EnumMap<>(RunPhase.class);
    private final long intervalMillis;
    private final long limitMillis;
    private final TreeMap<Long, Tally> timeline = new TreeMap<>();
    private final Map<Thread, Request> inFlight = new HashMap<>();
    private RunPhase current;
    private long endedAt = -1;
    private long baselineEndedAt = -1;
    private long repeatedAt = -1;

    public RunPhases() {
        this(System::currentTimeMillis);
    }

    /**
     * Also keeps a {@link #timeline} in steps of {@code interval}.
     *
     * @param limitMillis percentiles are rounded without crossing this limit, so they can be judged against it
     */
    public RunPhases(Duration interval, long limitMillis) {
        this(System::currentTimeMillis, interval, limitMillis);
    }

    RunPhases(LongSupplier clock) {
        this(clock, Duration.ZERO, 0);
    }

    RunPhases(LongSupplier clock, Duration interval, long limitMillis) {
        this.clock = clock;
        this.limitMillis = limitMillis;
        this.intervalMillis = interval.toMillis();
    }

    synchronized void begin() {
        if (current != null) {
            throw new IllegalStateException("These phases already belong to a run");
        }
        enter(RunPhase.WARM_UP);
    }

    /**
     * Moves to a later phase; phases in between are skipped.
     *
     * @return false when the run has not started, has ended, or is already at or past {@code phase}
     */
    public synchronized boolean advance(RunPhase phase) {
        if (current == null || endedAt >= 0 || phase.compareTo(current) <= 0) {
            return false;
        }
        enter(phase);
        return true;
    }

    /**
     * Starts another fault after a recovery: drops the results from {@link RunPhase#INJECTING} on and enters it again.
     * The baseline and the {@link #timeline} are kept. Take a {@link #snapshot} first.
     *
     * @return false when the run is not in {@link RunPhase#RECOVERY}
     */
    public synchronized boolean repeatFault() {
        if (current != RunPhase.RECOVERY || endedAt >= 0) {
            return false;
        }
        if (baselineEndedAt < 0) {
            baselineEndedAt = startTimes.get(RunPhase.INJECTING);
        }
        for (RunPhase phase : RunPhase.values()) {
            if (phase.compareTo(RunPhase.INJECTING) >= 0) {
                startTimes.remove(phase);
                stats.remove(phase);
            }
        }
        enter(RunPhase.INJECTING);
        repeatedAt = startTimes.get(RunPhase.INJECTING);
        return true;
    }

    /** True for a sample of the dropped recovery that is only reported now; it is not part of the baseline. */
    private boolean late(SampleResult result, long shift) {
        return repeatedAt >= 0 && endOf(result, shift) < repeatedAt;
    }

    synchronized void end() {
        if (current != null && endedAt < 0) {
            endedAt = clock.getAsLong();
        }
    }

    void record(String label, SampleResult result, boolean error, boolean soft) {
        record(label, result, error, soft, 0);
    }

    /** @param shift added to the result's times, which come from another machine's clock */
    synchronized void record(String label, SampleResult result, boolean error, boolean soft, long shift) {
        if (endedAt >= 0) {
            return;
        }
        if (intervalMillis > 0) {
            long offset = Math.max(0, endOf(result, shift) - startTimes.get(RunPhase.WARM_UP));
            timeline.computeIfAbsent(offset / intervalMillis, key -> new Tally(limitMillis))
                    .record(result.getTime(), error, soft);
        }
        if (late(result, shift)) {
            return;
        }
        PhaseStats phase = stats.get(phaseOf(result, shift));
        phase.requests.record(result.getTime(), error, soft);
        Tally tally = phase.tally(phase.samplers, label);
        if (tally != null) {
            tally.record(result.getTime(), error, soft);
        }
    }

    void recordTransaction(String label, SampleResult result, boolean failed) {
        recordTransaction(label, result, failed, 0);
    }

    synchronized void recordTransaction(String label, SampleResult result, boolean failed, long shift) {
        if (endedAt >= 0 || late(result, shift)) {
            return;
        }
        PhaseStats phase = stats.get(phaseOf(result, shift));
        Tally tally = phase.tally(phase.transactions, label);
        if (tally != null) {
            tally.record(result.getTime(), failed, false);
        }
    }

    /** Adds a failure to a transaction whose own sample was reported as successful. */
    synchronized void failTransaction(String label, SampleResult result) {
        if (endedAt >= 0 || late(result, 0)) {
            return;
        }
        PhaseStats phase = stats.get(phaseOf(result, 0));
        if (phase.transactions.containsKey(label) || phase.transactions.size() < SmokeRunCapture.MAX_LABELS) {
            phase.transactions.computeIfAbsent(label, key -> new Tally(limitMillis)).errors++;
        }
    }

    private record Request(String name, long startedAt) {
    }

    /** Called on the thread that sends the request, as is {@link #requestEnded}. */
    synchronized void requestStarted(String name) {
        inFlight.put(Thread.currentThread(), new Request(name, clock.getAsLong()));
    }

    synchronized void requestEnded() {
        inFlight.remove(Thread.currentThread());
    }

    /**
     * How many requests per name were sent before the fault was gone and still have no result. They are missing
     * from every other number here.
     */
    public synchronized Map<String, Long> unanswered() {
        Long recovery = startTimes.get(RunPhase.RECOVERY);
        return inFlight.values().stream()
                .filter(request -> recovery == null || request.startedAt() < recovery)
                .collect(Collectors.groupingBy(Request::name, TreeMap::new, Collectors.counting()));
    }

    public synchronized RunPhasesSnapshot snapshot() {
        long now = endedAt >= 0 ? endedAt : clock.getAsLong();
        Map<RunPhase, PhaseResult> results = new EnumMap<>(RunPhase.class);
        long end = now;
        RunPhase[] phases = RunPhase.values();
        for (int i = phases.length - 1; i >= 0; i--) {
            Long start = startTimes.get(phases[i]);
            if (start != null) {
                boolean repeated = phases[i] == RunPhase.BASELINE && baselineEndedAt >= 0;
                results.put(phases[i], stats.get(phases[i]).snapshot(start, repeated ? baselineEndedAt : end));
                end = start;
            }
        }
        return new RunPhasesSnapshot(results, endedAt >= 0);
    }

    /** Requests grouped by when they finished. Intervals in which nothing finished are absent. */
    public synchronized List<Interval> timeline() {
        return timeline.entrySet().stream()
                .map(entry -> new Interval(Duration.ofMillis(entry.getKey() * intervalMillis),
                        Duration.ofMillis(intervalMillis),
                        entry.getValue().samples, entry.getValue().errors, entry.getValue().latency.percentile(95)))
                .toList();
    }

    /** One step of the {@link #timeline}; {@code start} counts from the start of the run. */
    public record Interval(Duration start, Duration length, long samples, long errors, long p95Millis) {
        private static final Duration MIN_SILENCE = Duration.ofSeconds(3);

        /** @return false when nothing finished for too long between the two to call them one stretch */
        public boolean continues(Interval previous) {
            Duration silence = length.multipliedBy(2);
            return start.minus(previous.start).compareTo(silence.compareTo(MIN_SILENCE) > 0 ? silence : MIN_SILENCE) <= 0;
        }

        public double errorRate() {
            return samples == 0 ? 0 : (double) errors / samples;
        }
    }

    private void enter(RunPhase phase) {
        current = phase;
        startTimes.put(phase, clock.getAsLong());
        stats.put(phase, new PhaseStats(limitMillis));
    }

    private RunPhase phaseOf(SampleResult result, long shift) {
        RunPhase start = phaseAt(startOf(result, shift));
        RunPhase end = phaseAt(endOf(result, shift));
        for (RunPhase disturbed : new RunPhase[]{RunPhase.FAULT, RunPhase.INJECTING}) {
            if (startTimes.containsKey(disturbed) && start.compareTo(disturbed) <= 0 && end.compareTo(disturbed) >= 0) {
                return disturbed;
            }
        }
        return start;
    }

    private long startOf(SampleResult result, long shift) {
        return result.getStartTime() == 0 ? endOf(result, shift) : result.getStartTime() + shift;
    }

    /** Now for a result without times, such as JMeter's own for a Java Request whose class is missing. */
    private long endOf(SampleResult result, long shift) {
        return result.getEndTime() == 0 ? clock.getAsLong() : result.getEndTime() + shift;
    }

    private RunPhase phaseAt(long time) {
        RunPhase found = RunPhase.WARM_UP;
        for (Map.Entry<RunPhase, Long> entry : startTimes.entrySet()) {
            if (entry.getValue() <= time) {
                found = entry.getKey();
            }
        }
        return found;
    }

    private static final class PhaseStats {
        private final long limitMillis;
        private final Tally requests;
        private final Map<String, Tally> samplers = new HashMap<>();
        private final Map<String, Tally> transactions = new HashMap<>();
        private long untracked;

        PhaseStats(long limitMillis) {
            this.limitMillis = limitMillis;
            this.requests = new Tally(limitMillis);
        }

        Tally tally(Map<String, Tally> tallies, String label) {
            if (!tallies.containsKey(label) && tallies.size() == SmokeRunCapture.MAX_LABELS) {
                untracked++;
                return null;
            }
            return tallies.computeIfAbsent(label, key -> new Tally(limitMillis));
        }

        PhaseResult snapshot(long start, long end) {
            return new PhaseResult(Instant.ofEpochMilli(start), Duration.ofMillis(Math.max(0, end - start)),
                    requests.snapshot(), snapshot(samplers), snapshot(transactions), untracked);
        }

        private static Map<String, Stats> snapshot(Map<String, Tally> tallies) {
            return tallies.entrySet().stream()
                    .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().snapshot()));
        }
    }

    private static final class Tally {
        private final LatencyHistogram latency;
        private long samples;
        private long errors;
        private long softFailures;
        private long fastest = Long.MAX_VALUE;

        Tally(long limitMillis) {
            latency = new LatencyHistogram(limitMillis);
        }

        void record(long millis, boolean error, boolean soft) {
            samples++;
            latency.record(millis);
            fastest = Math.min(fastest, millis);
            if (error) {
                errors++;
            } else if (soft) {
                softFailures++;
            }
        }

        Stats snapshot() {
            Optional<Percentiles> percentiles = samples < SmokeRunCapture.MIN_PERCENTILE_SAMPLES ? Optional.empty()
                    : Optional.of(new Percentiles(latency.percentile(50), latency.percentile(95),
                            latency.percentile(99)));
            return new Stats(samples, errors, softFailures, samples == 0 ? 0 : fastest, latency.max(), percentiles);
        }
    }
}
