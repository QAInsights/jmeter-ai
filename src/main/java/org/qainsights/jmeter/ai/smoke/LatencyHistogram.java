package org.qainsights.jmeter.ai.smoke;

import java.util.Map;
import java.util.TreeMap;

/** Counts every latency in bounded memory: exact below 1024 ms, rounded up by less than 1% above that. */
final class LatencyHistogram {
    private static final int EXACT_BITS = 10;
    private static final int PRECISION_BITS = 8;

    private final long limit;
    private final TreeMap<Long, Long> counts = new TreeMap<>();
    private long count;
    private long max;

    LatencyHistogram() {
        this(0);
    }

    /** @param limit rounding never moves a latency from within this limit to above it; 0 for none */
    LatencyHistogram(long limit) {
        this.limit = limit;
    }

    void record(long millis) {
        long value = Math.max(0, millis);
        long ceiling = bucketCeiling(value);
        counts.merge(value <= limit ? Math.min(ceiling, limit) : ceiling, 1L, Long::sum);
        max = Math.max(max, value);
        count++;
    }

    long max() {
        return max;
    }

    /** Nearest-rank percentile, or 0 when nothing was recorded. */
    long percentile(int percent) {
        long rank = (count * percent + 99) / 100;
        long seen = 0;
        for (Map.Entry<Long, Long> bucket : counts.entrySet()) {
            seen += bucket.getValue();
            if (seen >= rank) {
                return Math.min(bucket.getKey(), max);
            }
        }
        return max;
    }

    private static long bucketCeiling(long value) {
        int bits = Long.SIZE - Long.numberOfLeadingZeros(value);
        if (bits <= EXACT_BITS) {
            return value;
        }
        return value | ((1L << (bits - PRECISION_BITS)) - 1);
    }
}
