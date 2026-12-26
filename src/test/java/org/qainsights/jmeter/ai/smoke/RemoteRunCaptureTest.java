package org.qainsights.jmeter.ai.smoke;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import org.apache.jmeter.samplers.SampleEvent;
import org.apache.jmeter.samplers.SampleResult;
import org.junit.jupiter.api.Test;

class RemoteRunCaptureTest {
    private long now = 100_000;
    private int users;
    private final RunPhases phases = new RunPhases(() -> now, Duration.ZERO, 0);
    private final RemoteRunCapture capture =
            new RemoteRunCapture(List.of("a:1099", "b:1099"), phases, () -> now, () -> users);

    private void begin() {
        capture.testStarted("a:1099");
        capture.testStarted("b:1099");
    }

    private void answer(String server, long clockAhead, long elapsed) {
        SampleResult result = SampleResult.createTestSample(now + clockAhead - elapsed, now + clockAhead);
        result.setSampleLabel("Pay");
        result.setSuccessful(true);
        result.setThreadName(server + "-Shoppers 1-1");
        capture.sampleOccurred(new SampleEvent(result, "Shoppers"));
    }

    private long samples(RunPhase phase) {
        return phases.snapshot().phase(phase).orElseThrow().requests().samples();
    }

    @Test
    void beginsOnceEveryServerStarted() {
        capture.testStarted("a:1099");
        answer("a:1099", 0, 10);
        assertTrue(phases.snapshot().phases().isEmpty());
        assertEquals("These JMeter servers did not start the test: b:1099.", capture.problem());
        capture.testStarted("b:1099");
        assertEquals("", capture.problem());
        assertEquals(0, samples(RunPhase.WARM_UP));
    }

    @Test
    void movesResultsToThisMachinesClock() {
        begin();
        answer("a:1099", 0, 10);
        answer("b:1099", 3000, 10);
        now += 1000;
        phases.advance(RunPhase.BASELINE);
        now += 1000;
        answer("a:1099", 0, 10);
        answer("b:1099", 3000, 10);
        phases.advance(RunPhase.INJECTING);
        assertEquals(2, samples(RunPhase.WARM_UP));
        assertEquals(2, samples(RunPhase.BASELINE));
        assertEquals(0, samples(RunPhase.INJECTING));
    }

    @Test
    void endsWhenAServerFinishesEarly() {
        begin();
        capture.testEnded("b:1099");
        assertTrue(phases.snapshot().ended());
        assertEquals("The JMeter server b:1099 finished before the chaos test did.", capture.problem());
    }

    @Test
    void neverBeginsWhenAServerFinishedWhileOthersWereStarting() {
        capture.testStarted("a:1099");
        capture.testEnded("a:1099");
        capture.testStarted("b:1099");
        answer("b:1099", 0, 10);
        assertTrue(phases.snapshot().phases().isEmpty());
        assertEquals("The JMeter server a:1099 finished before the chaos test did.", capture.problem());
    }

    @Test
    void finishingAfterAPlannedEndIsNoProblem() {
        begin();
        capture.end();
        capture.testEnded("a:1099");
        assertEquals("", capture.problem());
    }

    @Test
    void findsQuietServersAndUsers() {
        begin();
        users = 3;
        capture.expectAnswers();
        now += 6000;
        answer("a:1099", 0, 10);
        assertEquals(List.of("b:1099"), capture.silentServers(5000));
        assertEquals(2, capture.silentUsers());
    }

    @Test
    void staysTheSameWhenJMeterCopiesThePlan() {
        assertSame(capture, capture.clone());
    }
}
