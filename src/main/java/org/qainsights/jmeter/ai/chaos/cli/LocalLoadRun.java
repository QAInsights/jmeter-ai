package org.qainsights.jmeter.ai.chaos.cli;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.apache.jmeter.engine.JMeterEngineException;
import org.apache.jmeter.engine.StandardJMeterEngine;
import org.apache.jorphan.collections.HashTree;
import org.qainsights.jmeter.ai.chaos.ChaosException;
import org.qainsights.jmeter.ai.chaos.LoadRun;
import org.qainsights.jmeter.ai.smoke.LocalRunCapture;
import org.qainsights.jmeter.ai.smoke.RunPhase;
import org.qainsights.jmeter.ai.smoke.RunPhases;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot;

/** Runs a plan in this process without the JMeter window. */
final class LocalLoadRun implements LoadRun {
    private final HashTree plan;
    private final RunPhases phases;
    private final StandardJMeterEngine engine = new StandardJMeterEngine();
    private LocalRunCapture capture;

    LocalLoadRun(HashTree plan, RunPhases phases) {
        this.plan = plan;
        this.phases = phases;
    }

    @Override
    public void start() {
        capture = LocalRunCapture.attach(plan, phases);
        engine.configure(plan);
        try {
            engine.runTest();
        } catch (JMeterEngineException e) {
            throw new ChaosException("JMeter could not start the test: " + e.getMessage(), e);
        }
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
    public void awaitEnd(Duration limit) throws InterruptedException {
        if (capture != null) {
            capture.awaitEnd(limit);
        }
    }

    @Override
    public void stop(boolean now) {
        if (capture != null) {
            capture.end();
            engine.stopTest(now);
        }
    }
}
