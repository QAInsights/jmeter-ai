package org.qainsights.jmeter.ai.smoke;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Percentiles;

/** Results per phase. Phases the run never entered are absent. */
public record RunPhasesSnapshot(Map<RunPhase, PhaseResult> phases, boolean ended) {
    public RunPhasesSnapshot {
        var ordered = new EnumMap<RunPhase, PhaseResult>(RunPhase.class);
        ordered.putAll(phases);
        phases = Collections.unmodifiableMap(ordered);
    }

    public Optional<PhaseResult> phase(RunPhase phase) {
        return Optional.ofNullable(phases.get(phase));
    }

    /** {@code untracked} counts samples whose label was past the label limit; requests still count in the total. */
    public record PhaseResult(Instant startedAt, Duration duration, Stats requests, Map<String, Stats> samplers,
                              Map<String, Stats> transactions, long untracked) {
        public PhaseResult {
            samplers = Map.copyOf(samplers);
            transactions = Map.copyOf(transactions);
        }
    }

    /** Percentiles are absent until there are enough samples for them to mean something. */
    public record Stats(long samples, long jmeterErrors, long softFailures, long minMillis, long maxMillis,
                        Optional<Percentiles> percentiles) {
        /** Fraction of samples JMeter marked unsuccessful, excluding Feather Wand soft failures. */
        public double errorRate() {
            return samples == 0 ? 0 : (double) jmeterErrors / samples;
        }
    }
}
