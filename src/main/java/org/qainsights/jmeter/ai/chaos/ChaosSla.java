package org.qainsights.jmeter.ai.chaos;

import java.util.Map;
import java.util.Optional;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot.PhaseResult;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot.Stats;

/**
 * The limits every request name, or every transaction name, has to stay within.
 *
 * @param maxErrorPercent highest acceptable share of failed samples, 0 to 100
 */
public record ChaosSla(long p95Millis, double maxErrorPercent, Scope scope) {

    static final int MIN_ERROR_SAMPLES = 20;

    public enum Scope {
        REQUESTS("Each request"),
        TRANSACTIONS("Each transaction");

        private final String label;

        Scope(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public enum Result {
        MET,
        BROKEN,
        /** Too few samples to say. */
        UNKNOWN
    }

    public ChaosSla {
        if (p95Millis < 1) {
            throw new IllegalArgumentException("The p95 limit must be at least 1 ms");
        }
        if (!(maxErrorPercent >= 0 && maxErrorPercent < 100)) {
            throw new IllegalArgumentException("The error limit must be from 0% to below 100%");
        }
    }

    Map<String, Stats> named(Optional<PhaseResult> phase) {
        return phase.map(result -> scope == Scope.REQUESTS ? result.samplers() : result.transactions())
                .orElse(Map.of());
    }

    public Result check(Stats stats) {
        if (stats == null) {
            return Result.UNKNOWN;
        }
        if (stats.samples() >= MIN_ERROR_SAMPLES && stats.errorRate() * 100 > maxErrorPercent) {
            return Result.BROKEN;
        }
        return stats.percentiles()
                .map(percentiles -> percentiles.p95Millis() > p95Millis ? Result.BROKEN : Result.MET)
                .orElse(Result.UNKNOWN);
    }
}
