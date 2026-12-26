package org.qainsights.jmeter.ai.chaos;

import java.math.BigDecimal;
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
    /** If the SLA held, five answers in a row over the p95 limit would be a 1 in 3 million chance. */
    private static final int MIN_SLOW_SAMPLES = 5;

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

    /** Compared exactly: as doubles, 7 errors in 100 are more than 7%. */
    static boolean exceeds(long errors, long samples, double percent) {
        return BigDecimal.valueOf(errors).scaleByPowerOfTen(2)
                .compareTo(BigDecimal.valueOf(percent).multiply(BigDecimal.valueOf(samples))) > 0;
    }

    boolean tooManyErrors(Stats stats) {
        return stats != null && stats.samples() >= MIN_ERROR_SAMPLES
                && exceeds(stats.jmeterErrors(), stats.samples(), maxErrorPercent);
    }

    /** Shows a break even when a stalled app answers too rarely for a p95. */
    boolean allTooSlow(Stats stats) {
        return stats.samples() >= MIN_SLOW_SAMPLES && stats.minMillis() > p95Millis;
    }

    public Result check(Stats stats) {
        if (stats == null) {
            return Result.UNKNOWN;
        }
        if (tooManyErrors(stats)) {
            return Result.BROKEN;
        }
        if (allTooSlow(stats)) {
            return Result.BROKEN;
        }
        return stats.percentiles()
                .map(percentiles -> percentiles.p95Millis() > p95Millis ? Result.BROKEN : Result.MET)
                .orElse(Result.UNKNOWN);
    }
}
