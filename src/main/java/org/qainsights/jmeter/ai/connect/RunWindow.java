package org.qainsights.jmeter.ai.connect;

import java.time.Instant;
import org.apache.jmeter.engine.StandardJMeterEngine;
import org.apache.jmeter.testelement.TestStateListener;

/**
 * Remembers when the most recent test run started and ended, so the Agent can query a metrics connector
 * for exactly that period. JMeter clears its listener list at the start of every run, so this re-registers
 * itself when a run ends.
 */
public final class RunWindow implements TestStateListener {

    private static final RunWindow INSTANCE = new RunWindow();
    private static boolean installed;

    private long started;
    private long ended;

    private RunWindow() {
    }

    /** Starts tracking runs. Safe to call more than once. */
    public static synchronized void install() {
        if (!installed) {
            installed = true;
            StandardJMeterEngine.register(INSTANCE);
        }
    }

    public static RunWindow get() {
        return INSTANCE;
    }

    @Override
    public synchronized void testStarted() {
        started = System.currentTimeMillis();
        ended = 0;
    }

    @Override
    public void testStarted(String host) {
        testStarted();
    }

    @Override
    public void testEnded() {
        synchronized (this) {
            ended = System.currentTimeMillis();
        }
        StandardJMeterEngine.register(this);
    }

    @Override
    public void testEnded(String host) {
        testEnded();
    }

    /** A sentence for the model: the last run's start and end in UTC and epoch milliseconds. */
    public synchronized String describe() {
        return describe(started, ended, System.currentTimeMillis());
    }

    static String describe(long started, long ended, long now) {
        if (started == 0) {
            return "No test has run in this JMeter session yet, so there is no run window. Ask the user for "
                    + "the time range.";
        }
        String from = "started " + Instant.ofEpochMilli(started) + " (epoch ms " + started + ")";
        if (ended == 0) {
            return "A test is running now: " + from + ", current time " + Instant.ofEpochMilli(now)
                    + " (epoch ms " + now + ").";
        }
        return "Last test run: " + from + ", ended " + Instant.ofEpochMilli(ended) + " (epoch ms " + ended
                + "), duration " + (ended - started) / 1000 + " s. Times are UTC.";
    }
}
