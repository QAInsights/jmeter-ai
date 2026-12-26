package org.qainsights.jmeter.ai.chaos;

import java.time.Duration;

/**
 * One chaos test: the load timeline, the fault injected into it and the limits it is judged by.
 *
 * @param fault            how long the fault is held, or how long a one-shot fault is observed
 * @param stopErrorPercent the fault is removed early once more than this share of requests fail
 */
public record ChaosPlan(String context, ChaosTarget target, ChaosFault kind, ChaosSla sla, Duration warmUp,
                        Duration baseline, Duration fault, Duration recovery, double stopErrorPercent) {

    /** Lets Chaos Mesh end the fault by itself if Feather Wand is no longer there to remove it. */
    static final Duration SAFETY_MARGIN = Duration.ofMinutes(1);
    static final Duration MAX_WINDOW = ChaosExperiment.MAX_DURATION.minus(SAFETY_MARGIN);
    static final Duration MIN_WINDOW = Duration.ofSeconds(10);

    public ChaosPlan {
        requireWindow("Warm-up", warmUp, Duration.ZERO);
        requireWindow("Baseline", baseline, MIN_WINDOW);
        requireWindow("Fault", fault, MIN_WINDOW);
        requireWindow("Recovery", recovery, MIN_WINDOW);
        if (!(stopErrorPercent > 0 && stopErrorPercent <= 100)) {
            throw new IllegalArgumentException("The auto-stop limit must be above 0% and at most 100%");
        }
        if (stopErrorPercent < sla.maxErrorPercent()) {
            throw new IllegalArgumentException("The auto-stop limit must not be below the SLA's error limit");
        }
    }

    private static void requireWindow(String name, Duration window, Duration min) {
        if (window.compareTo(min) < 0 || window.compareTo(MAX_WINDOW) > 0) {
            throw new IllegalArgumentException(name + " must be from " + min.toSeconds() + " seconds to "
                    + MAX_WINDOW.toMinutes() + " minutes");
        }
    }

    public static long maxWindowSeconds() {
        return MAX_WINDOW.toSeconds();
    }

    ChaosPlan withKind(ChaosFault other) {
        return new ChaosPlan(context, target, other, sla, warmUp, baseline, fault, recovery, stopErrorPercent);
    }

    public Duration total() {
        return warmUp.plus(baseline).plus(fault).plus(recovery);
    }

    /** The time limit given to Chaos Mesh, or null for a one-shot fault. */
    public Duration timeLimit() {
        return kind.reversible() ? fault.plus(SAFETY_MARGIN) : null;
    }

    public ChaosExperiment experiment() {
        return ChaosExperiment.create(context, target, kind, timeLimit());
    }
}
