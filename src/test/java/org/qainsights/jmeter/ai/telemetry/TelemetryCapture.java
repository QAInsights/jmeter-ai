package org.qainsights.jmeter.ai.telemetry;

public final class TelemetryCapture implements AutoCloseable {
    private final TelemetryCounters counters = new TelemetryCounters();
    private final TelemetryCounters previous = Telemetry.swapCountersForTesting(counters);

    public int count(TelemetryFeature feature) {
        return counters.snapshot().getOrDefault(feature.wireName(), 0);
    }

    @Override
    public void close() {
        Telemetry.swapCountersForTesting(previous);
    }
}
