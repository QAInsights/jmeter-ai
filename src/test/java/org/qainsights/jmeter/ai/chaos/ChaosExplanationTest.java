package org.qainsights.jmeter.ai.chaos;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.chaos.ChaosTest.Step;
import org.qainsights.jmeter.ai.smoke.RunPhase;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot.PhaseResult;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot.Stats;
import static org.junit.jupiter.api.Assertions.*;

class ChaosExplanationTest {

    private static final Instant START = Instant.parse("2026-01-02T03:04:05Z");

    @Test
    void givesTheReportAndTheTimesOfEachPhase() {
        String prompt = ChaosExplanation.prompt("**Chaos test: Failed**\n", List.of(step(100, 60)));

        assertTrue(prompt.contains("**Chaos test: Failed**"));
        assertTrue(prompt.endsWith("""
                - Baseline: 2026-01-02T03:04:05Z to 2026-01-02T03:04:35Z (1767323045000 to 1767323075000)
                - Fault: 2026-01-02T03:05:05Z to 2026-01-02T03:05:35Z (1767323105000 to 1767323135000)"""), prompt);
    }

    @Test
    void namesTheLevelsOfASearchAndTheirSharedBaselineOnce() {
        String prompt = ChaosExplanation.prompt("report", List.of(step(100, 60), step(200, 120)));

        assertEquals(1, prompt.split("- Baseline: ", -1).length - 1);
        assertTrue(prompt.contains("- Fault at 100 ms: 2026-01-02T03:05:05Z"), prompt);
        assertTrue(prompt.contains("- Fault at 200 ms: 2026-01-02T03:06:05Z"), prompt);
    }

    @Test
    void doesNotClaimAFaultWasInjectedWhenTheBaselineStoppedTheTest() {
        String prompt = ChaosExplanation.prompt("No fault was injected.", List.of());

        assertFalse(prompt.contains("a fault was injected into"), prompt);
        assertTrue(prompt.contains("explain why it stopped"), prompt);
    }

    private static Step step(int delay, long faultAfter) {
        ChaosPlan plan = new ChaosPlan("test", new ChaosTarget("shop", Map.of("app", "payment"), 1),
                new ChaosFault.NetworkDelay(delay), new ChaosSla(800, 1, ChaosSla.Scope.REQUESTS), Duration.ZERO,
                Duration.ofSeconds(30), Duration.ofSeconds(30), Duration.ofSeconds(30), 50);
        return new Step(plan, new RunPhasesSnapshot(Map.of(RunPhase.BASELINE, phase(START),
                RunPhase.FAULT, phase(START.plusSeconds(faultAfter))), true), null);
    }

    private static PhaseResult phase(Instant start) {
        return new PhaseResult(start, Duration.ofSeconds(30), new Stats(1, 0, 0, 1, 1, Optional.empty()), Map.of(),
                Map.of(), 0);
    }
}
