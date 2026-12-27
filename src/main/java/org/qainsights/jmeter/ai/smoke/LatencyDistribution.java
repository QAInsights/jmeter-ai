package org.qainsights.jmeter.ai.smoke;

import java.util.Arrays;

/**
 * Immutable snapshot of a {@link LatencyHistogram} for exact cross-run merging
 * and nearest-rank percentile calculations without retaining raw sample arrays.
 */
public final class LatencyDistribution {
    public static final LatencyDistribution EMPTY = new LatencyDistribution(new long[0], new long[0], 0, 0);

    private final long[] buckets;
    private final long[] counts;
    private final long count;
    private final long max;

    LatencyDistribution(long[] buckets, long[] counts, long count, long max) {
        this.buckets = buckets;
        this.counts = counts;
        this.count = count;
        this.max = max;
    }

    public boolean isEmpty() {
        return count == 0;
    }

    public long count() {
        return count;
    }

    public long maxMillis() {
        return max;
    }

    /** Nearest-rank percentile for {@code percent} in [1, 100], or 0 when empty. */
    public long percentile(int percent) {
        if (count == 0) {
            return 0;
        }
        int clamped = Math.max(1, Math.min(100, percent));
        long rank = LatencyHistogram.nearestRank(count, clamped);
        long seen = 0;
        for (int i = 0; i < buckets.length; i++) {
            seen += counts[i];
            if (seen >= rank) {
                return Math.min(buckets[i], max);
            }
        }
        return max;
    }

    int bucketCount() {
        return buckets.length;
    }

    long bucketAt(int index) {
        return buckets[index];
    }

    long countAt(int index) {
        return counts[index];
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof LatencyDistribution that)) {
            return false;
        }
        return count == that.count
                && max == that.max
                && Arrays.equals(buckets, that.buckets)
                && Arrays.equals(counts, that.counts);
    }

    @Override
    public int hashCode() {
        int result = Long.hashCode(count);
        result = 31 * result + Long.hashCode(max);
        result = 31 * result + Arrays.hashCode(buckets);
        result = 31 * result + Arrays.hashCode(counts);
        return result;
    }
}
