package org.qainsights.jmeter.ai.chaos;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.qainsights.jmeter.ai.smoke.RunPhase;
import org.qainsights.jmeter.ai.smoke.RunPhases.Interval;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot;

/** The load test a fault is injected into. */
public interface LoadRun {

    /** Asks for the start; the snapshot has its first phase once the test is running. */
    void start();

    boolean advance(RunPhase phase);

    /** Drops the last fault's results and starts injecting the next one, against the same baseline. */
    boolean repeatFault();

    RunPhasesSnapshot snapshot();

    List<Interval> timeline();

    /** Requests per name that were sent before the fault was gone and are still waiting for an answer. */
    Map<String, Long> unanswered();

    /** @return why the run ended by itself or did not start, or empty when unknown */
    default String problem() {
        return "";
    }

    /** Waits until JMeter has written the last results; call after {@link #stop}. Gives up after {@code limit}. */
    default void awaitEnd(Duration limit) throws InterruptedException {
    }

    /** @param now true to abort requests in flight instead of letting them finish */
    void stop(boolean now);
}
