package org.qainsights.jmeter.ai.smoke;

import java.util.Map;
import java.util.TreeMap;

/** Counts every latency in bounded memory: exact below 1024 ms, rounded up by less than 1% above that. */
public final class LatencyHistogram {
    private static final int EXACT_BITS = 10;
    private static final int PRECISION_BITS = 8;

    private final long limit;
    private final TreeMap<Long, Long> counts = new TreeMap<>();
    private long count;
    private long max;

    public LatencyHistogram() {
        this(0);
    }

    /** @param limit rounding never moves a latency from within this limit to above it; 0 for none */
    LatencyHistogram(long limit) {
        this.limit = limit;
    }

    public void record(long millis) {
        long value = Math.max(0, millis);
        long ceiling = bucketCeiling(value);
        counts.merge(value <= limit ? Math.min(ceiling, limit) : ceiling, 1L, Long::sum);
        max = Math.max(max, value);
        count++;
    }

    /** Merges all bucket counts and maximum from {@code distribution} into this histogram. */
    public void merge(LatencyDistribution distribution) {
        if (distribution == null || distribution.isEmpty()) {
            return;
        }
        int size = distribution.bucketCount();
        for (int i = 0; i < size; i++) {
            long bucket = distribution.bucketAt(i);
            long bucketCount = distribution.countAt(i);
            if (bucketCount > 0) {
                counts.merge(bucket, bucketCount, Long::sum);
            }
        }
        max = Math.max(max, distribution.maxMillis());
        count += distribution.count();
    }

    public long count() {
        return count;
    }

    public boolean isEmpty() {
        return count == 0;
    }

    public long max() {
        return max;
    }

    /** Nearest-rank percentile for {@code percent} in [1, 100], or 0 when nothing was recorded. */
    public long percentile(int percent) {
        if (count == 0) {
            return 0;
        }
        int clamped = Math.max(1, Math.min(100, percent));
        long rank = nearestRank(count, clamped);
        long seen = 0;
        for (Map.Entry<Long, Long> bucket : counts.entrySet()) {
            seen += bucket.getValue();
            if (seen >= rank) {
                return Math.min(bucket.getKey(), max);
            }
        }
        return max;
    }

    public LatencyDistribution snapshot() {
        if (count == 0) {
            return LatencyDistribution.EMPTY;
        }
        long[] bucketKeys = new long[counts.size()];
        long[] bucketCounts = new long[counts.size()];
        int i = 0;
        for (Map.Entry<Long, Long> entry : counts.entrySet()) {
            bucketKeys[i] = entry.getKey();
            bucketCounts[i] = entry.getValue();
            i++;
        }
        return new LatencyDistribution(bucketKeys, bucketCounts, count, max);
    }

    static long nearestRank(long totalCount, int percent) {
        return (totalCount / 100) * percent + ((totalCount % 100) * percent + 99) / 100;
    }

    private static long bucketCeiling(long value) {
        int bits = Long.SIZE - Long.numberOfLeadingZeros(value);
        if (bits <= EXACT_BITS) {
            return value;
        }
        return value | ((1L << (bits - PRECISION_BITS)) - 1);
    }
}
