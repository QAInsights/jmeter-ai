package org.qainsights.jmeter.ai.chaos;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.apache.jmeter.gui.action.ActionNames;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunController;
import org.qainsights.jmeter.ai.smoke.GuiSmokeRuns;
import org.qainsights.jmeter.ai.smoke.RunPhase;
import org.qainsights.jmeter.ai.smoke.RunPhases;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot;
import org.qainsights.jmeter.ai.smoke.SmokeRunEvents;

/** Runs the plan that is open in the JMeter window, as its Start button would. */
public final class GuiLoadRun implements LoadRun {

    private static final int INTERVALS = 180;

    private final TestRunController controller;
    private final RunPhases phases;
    private SmokeRunEvents.Subscription request;

    public GuiLoadRun(Duration expected, long p95Limit) {
        this(TestRunController.live(), expected, p95Limit);
    }

    GuiLoadRun(TestRunController controller, Duration expected, long p95Limit) {
        this.controller = controller;
        this.phases = phases(expected, p95Limit);
    }

    public static RunPhases phases(Duration expected, long p95Limit) {
        return new RunPhases(Duration.ofSeconds(Math.max(1, expected.toSeconds() / INTERVALS)), p95Limit);
    }

    @Override
    public void start() {
        if (controller.isRunning()) {
            throw new ChaosException("A test is already running. Stop it first.");
        }
        try {
            request = GuiSmokeRuns.splitNextRun(phases);
        } catch (IllegalStateException e) {
            throw new ChaosException(e.getMessage(), e);
        }
        controller.dispatch(ActionNames.ACTION_START);
    }

    @Override
    public boolean advance(RunPhase phase) {
        return phases.advance(phase);
    }

    @Override
    public boolean repeatFault() {
        return phases.repeatFault();
    }

    @Override
    public RunPhasesSnapshot snapshot() {
        return phases.snapshot();
    }

    @Override
    public List<RunPhases.Interval> timeline() {
        return phases.timeline();
    }

    @Override
    public Map<String, Long> unanswered() {
        return phases.unanswered();
    }

    @Override
    public void stop(boolean now) {
        if (request != null) {
            request.close();
        }
        RunPhasesSnapshot run = phases.snapshot();
        if (!run.phases().isEmpty() && !run.ended()) {
            controller.dispatch(now ? ActionNames.ACTION_STOP : ActionNames.ACTION_SHUTDOWN);
        }
    }
}
