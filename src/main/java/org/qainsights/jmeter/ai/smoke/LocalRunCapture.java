package org.qainsights.jmeter.ai.smoke;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.apache.jmeter.engine.StandardJMeterEngine;
import org.apache.jmeter.testelement.TestStateListener;
import org.apache.jorphan.collections.HashTree;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Source;

/** Feeds a run without the JMeter window into {@link RunPhases}. */
public final class LocalRunCapture implements TestStateListener {
    private final RunPhases phases;
    private final CountDownLatch running = new CountDownLatch(1);

    private LocalRunCapture(RunPhases phases) {
        this.phases = phases;
    }

    /** Call before the engine is given {@code tree}, and start no other run before it. */
    public static LocalRunCapture attach(HashTree tree, RunPhases phases) {
        SmokeRunProbe.attach(tree, null, Source.MANUAL, phases);
        LocalRunCapture capture = new LocalRunCapture(phases);
        StandardJMeterEngine.register(capture);
        return capture;
    }

    public void awaitEnd(Duration limit) throws InterruptedException {
        running.await(limit.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** Ends the results as planned, so requests that are aborted by the stop do not count. */
    public void end() {
        phases.end();
    }

    @Override
    public void testStarted() {
        phases.begin();
    }

    @Override
    public void testEnded() {
        phases.end();
        running.countDown();
    }

    @Override
    public void testStarted(String host) {
        testStarted();
    }

    @Override
    public void testEnded(String host) {
        testEnded();
    }
}
