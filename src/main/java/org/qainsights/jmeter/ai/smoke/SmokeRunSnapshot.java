package org.qainsights.jmeter.ai.smoke;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import org.qainsights.jmeter.ai.service.session.TestPlanContext;

public record SmokeRunSnapshot(UUID runId, TestPlanContext plan, Source source, Instant startedAt,
                               long samples, long usersStarted, int peakActiveThreads,
                               long jmeterErrors, long softFailures, boolean timedOut, boolean stopped,
                               Latency latency, List<Sampler> samplers, List<Sampler> topFailures,
                               long untrackedSamplerSamples, List<Transaction> transactions,
                               long untrackedTransactionSamples, boolean hasTransactionFailures) {
    public SmokeRunSnapshot {
        samplers = List.copyOf(samplers);
        topFailures = List.copyOf(topFailures);
        transactions = List.copyOf(transactions);
    }

    public enum Source {
        MANUAL, AGENT, FIX_INTERMEDIATE, FIX_FINAL, GUIDED
    }

    public record Percentiles(long p50Millis, long p95Millis, long p99Millis) { }

    public record Latency(OptionalLong medianMillis, OptionalLong maxMillis,
                          Optional<Percentiles> percentiles, boolean estimated,
                          LatencyDistribution distribution) {
        public Latency {
            distribution = distribution == null ? LatencyDistribution.EMPTY : distribution;
        }

        public Latency(OptionalLong medianMillis, OptionalLong maxMillis,
                       Optional<Percentiles> percentiles, boolean estimated) {
            this(medianMillis, maxMillis, percentiles, estimated, LatencyDistribution.EMPTY);
        }
    }

    public static boolean matchesLabel(String capturedLabel, String elementName) {
        return capturedLabel != null && capturedLabel.equals(SmokeRunCapture.clean(elementName));
    }

    public record Sampler(String label, long samples, long jmeterErrors, long softFailures,
                          Latency latency, String responseCode, String firstAssertionMessage) {
        public boolean matchesName(String name) {
            return matchesLabel(label, name);
        }

        public long failures() {
            return jmeterErrors + softFailures;
        }
    }

    public record FailingRequest(String label, String responseCode, String firstAssertionMessage) { }

    public record Transaction(String label, long samples, long failed, Latency latency,
                              Optional<FailingRequest> failingRequest) {
        public boolean matchesName(String name) {
            return matchesLabel(label, name);
        }
    }

    /** Fraction of samples JMeter marked unsuccessful, excluding Feather Wand soft failures. */
    public double errorRate() {
        return samples == 0 ? 0 : (double) jmeterErrors / samples;
    }

    public SmokeRunSnapshot asFinalFixCheck() {
        return copy(plan, Source.FIX_FINAL);
    }

    public SmokeRunSnapshot afterFirstSave() {
        return plan.matchesFirstSave() ? copy(TestPlanContext.currentForRun(), source) : this;
    }

    private SmokeRunSnapshot copy(TestPlanContext context, Source runSource) {
        return new SmokeRunSnapshot(runId, context, runSource, startedAt, samples, usersStarted,
                peakActiveThreads, jmeterErrors, softFailures, timedOut, stopped, latency, samplers, topFailures,
                untrackedSamplerSamples, transactions, untrackedTransactionSamples, hasTransactionFailures);
    }
}
