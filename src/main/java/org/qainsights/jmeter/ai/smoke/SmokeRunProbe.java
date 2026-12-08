package org.qainsights.jmeter.ai.smoke;

import org.apache.jmeter.engine.util.NoThreadClone;
import org.apache.jmeter.samplers.SampleEvent;
import org.apache.jmeter.samplers.SampleListener;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.testelement.AbstractTestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.ThreadListener;
import org.apache.jorphan.collections.HashTree;
import org.qainsights.jmeter.ai.fix.SoftFailureDetector;
import org.qainsights.jmeter.ai.service.session.TestPlanContext;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Source;

/** One execution-tree-only listener, shared by all of that run's JMeter threads. */
public final class SmokeRunProbe extends AbstractTestElement implements SampleListener, ThreadListener, NoThreadClone {
    private final SmokeRunCapture capture;

    private SmokeRunProbe(TestPlanContext plan, Source source) {
        this(new SmokeRunCapture(plan, source));
    }

    private SmokeRunProbe(SmokeRunCapture capture) {
        this.capture = capture;
    }

    public static SmokeRunProbe attach(HashTree executionTree, TestPlanContext plan, Source source) {
        for (Object key : executionTree.list()) {
            if (key instanceof TestPlan) {
                HashTree subtree = executionTree.getTree(key);
                if (subtree.list().stream().anyMatch(SmokeRunProbe.class::isInstance)) {
                    return null;
                }
                SmokeRunProbe probe = new SmokeRunProbe(plan, source);
                subtree.add(probe);
                return probe;
            }
        }
        return null;
    }

    @Override
    public Object clone() {
        return new SmokeRunProbe(capture);
    }

    @Override
    public void sampleOccurred(SampleEvent event) {
        SampleResult result = event.getResult();
        if (result != null && result.getParent() == null) {
            capture.record(result, SoftFailureDetector.reason(result) != null);
        }
    }

    @Override
    public void sampleStarted(SampleEvent event) { }

    @Override
    public void sampleStopped(SampleEvent event) { }

    @Override
    public void threadStarted() {
        capture.threadStarted();
    }

    @Override
    public void threadFinished() {
        capture.threadFinished();
    }

    public SmokeRunSnapshot snapshot(boolean timedOut) {
        return capture.snapshot(timedOut);
    }

    SmokeRunSnapshot stoppedSnapshot(boolean stopped) {
        return capture.snapshot(false, stopped);
    }
}
