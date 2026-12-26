package org.qainsights.jmeter.ai.chaos;

import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * The faults of one chaos test, weakest first. An ordinary test has one. A search for the breaking point has
 * several, which differ only in strength and are tried in turn until the SLA breaks.
 */
public record ChaosLevels(List<ChaosPlan> plans) {

    public static final int MAX = 10;
    private static final Duration CLUSTER_WAIT = Duration.ofSeconds(10);

    /** The amounts a search goes through, such as 100 to 500 ms in steps of 100 ms. */
    public record Range(int from, int step, int to) {
        private static final int USUAL_LEVELS = 5;

        public Range {
            if (from < 1 || step < 1) {
                throw new IllegalArgumentException("The first level and the step must be at least 1");
            }
            if (to - from < step) {
                throw new IllegalArgumentException("A search needs at least 2 levels: raise the highest level or "
                        + "lower the step");
            }
            if ((to - from - 1) / step + 2 > MAX) {
                throw new IllegalArgumentException("A search has at most " + MAX + " levels: use a larger step or a "
                        + "smaller range");
            }
        }

        /** The highest level is always tried, even when the last step to it is smaller. */
        public List<Integer> amounts() {
            return IntStream.concat(IntStream.iterate(from, amount -> amount < to, amount -> amount + step),
                    IntStream.of(to)).boxed().toList();
        }

        /** Fills in what was not asked for. Missing values are 0. */
        static Range spread(ChaosPreset preset, int from, int step, int to) {
            int highest = to > 0 ? to : from > 0 ? (int) Math.min(preset.maxAmount(), (long) from * USUAL_LEVELS)
                    : preset.searchTo();
            int raise = step > 0 ? step : from > 0
                    ? Math.max(1, (int) Math.ceil((highest - from) / (USUAL_LEVELS - 1.0)))
                    : Math.max(1, (int) Math.ceil(highest / (double) USUAL_LEVELS));
            return new Range(from > 0 ? from : raise, raise, highest);
        }
    }

    public ChaosLevels {
        plans = List.copyOf(plans);
        if (plans.isEmpty() || plans.size() > MAX) {
            throw new IllegalArgumentException("A chaos test has 1 to " + MAX + " levels");
        }
    }

    public static ChaosLevels search(ChaosPlan plan, ChaosPreset preset, List<String> containers, Range range) {
        return new ChaosLevels(range.amounts().stream()
                .map(amount -> plan.withKind(preset.fault(amount, containers))).toList());
    }

    /** The settings all levels share, with the weakest fault. */
    public ChaosPlan first() {
        return plans.get(0);
    }

    public boolean isSearch() {
        return plans.size() > 1;
    }

    /** How long the test takes when every level is tried. */
    public Duration total() {
        return first().total().plus(first().fault().plus(first().recovery()).multipliedBy(plans.size() - 1L));
    }

    /** {@link #total} plus time for the cluster to add and remove each fault, which takes a few seconds. */
    public Duration loadNeeded() {
        return total().plus(CLUSTER_WAIT.multipliedBy(plans.size()));
    }

    public String describe() {
        return isSearch() ? plans.stream().map(plan -> plan.kind().level()).collect(Collectors.joining(", "))
                : first().kind().describe();
    }
}
