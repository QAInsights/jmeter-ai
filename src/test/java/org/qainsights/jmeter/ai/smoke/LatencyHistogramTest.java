package org.qainsights.jmeter.ai.smoke;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LatencyHistogramTest {

    @Test
    void emptyHistogramAndDistributionReturnZeroSafely() {
        var hist = new LatencyHistogram();
        assertTrue(hist.isEmpty());
        assertEquals(0, hist.count());
        assertEquals(0, hist.max());
        assertEquals(0, hist.percentile(50));
        assertEquals(0, hist.percentile(95));
        assertEquals(LatencyDistribution.EMPTY, hist.snapshot());
        assertEquals(0, LatencyDistribution.EMPTY.percentile(99));
    }

    @Test
    void nearestRankNeverOverflowsOnLargeCounts() {
        assertEquals(1, LatencyHistogram.nearestRank(1, 50));
        assertEquals(1, LatencyHistogram.nearestRank(1, 95));
        assertEquals(50, LatencyHistogram.nearestRank(100, 50));
        assertEquals(95, LatencyHistogram.nearestRank(100, 95));
        assertEquals(99, LatencyHistogram.nearestRank(100, 99));
        assertEquals(100, LatencyHistogram.nearestRank(100, 100));
        assertEquals(96, LatencyHistogram.nearestRank(101, 95));

        long huge = Long.MAX_VALUE / 2;
        long rank = LatencyHistogram.nearestRank(huge, 95);
        assertTrue(rank > 0 && rank <= huge, "nearestRank must not overflow for huge counts, got " + rank);
    }

    @Test
    void snapshotIsImmutableAndMergesIdempotently() {
        var h1 = new LatencyHistogram();
        for (int i = 1; i <= 50; i++) {
            h1.record(i);
        }
        LatencyDistribution snap1 = h1.snapshot();

        // Recording more into h1 must not mutate snap1
        h1.record(999);
        assertEquals(50, snap1.count());
        assertEquals(50, snap1.maxMillis());
        assertEquals(51, h1.count());
        assertEquals(999, h1.max());

        var merged = new LatencyHistogram();
        merged.merge(null);
        merged.merge(LatencyDistribution.EMPTY);
        merged.merge(snap1);
        assertEquals(50, merged.count());
        assertEquals(50, merged.max());
        assertEquals(snap1.percentile(50), merged.percentile(50));
        assertEquals(snap1.percentile(95), merged.percentile(95));
        assertEquals(snap1, merged.snapshot());
    }

    @Test
    void negativeLatenciesClampToZero() {
        var hist = new LatencyHistogram();
        hist.record(-15);
        hist.record(10);
        assertEquals(2, hist.count());
        assertEquals(0, hist.percentile(50));
        assertEquals(10, hist.percentile(95));
        assertEquals(10, hist.max());
    }
}
