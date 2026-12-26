package org.qainsights.jmeter.ai.chaos;

import java.util.List;
import org.qainsights.jmeter.ai.smoke.RunPhase;
import org.qainsights.jmeter.ai.smoke.RunPhases.Interval;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot;

/** The load test a fault is injected into. */
public interface LoadRun {

    /** Asks for the start; the snapshot has its first phase once the test is running. */
    void start();

    boolean advance(RunPhase phase);

    RunPhasesSnapshot snapshot();

    List<Interval> timeline();

    /** @param now true to abort requests in flight instead of letting them finish */
    void stop(boolean now);
}
