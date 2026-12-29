package org.qainsights.jmeter.ai.smoke;

import java.util.ArrayList;
import java.util.List;
import org.apache.jmeter.control.TransactionController;
import org.apache.jmeter.engine.util.NoThreadClone;
import org.apache.jmeter.samplers.SampleEvent;
import org.apache.jmeter.samplers.SampleListener;
import org.apache.jmeter.samplers.SampleMonitor;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.samplers.Sampler;
import org.apache.jmeter.testelement.AbstractTestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.ThreadListener;
import org.apache.jmeter.threads.JMeterContextService;
import org.apache.jorphan.collections.HashTree;
import org.qainsights.jmeter.ai.fix.SoftFailureDetector;
import org.qainsights.jmeter.ai.service.session.TestPlanContext;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.FailingRequest;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Source;

/** One execution-tree-only listener, shared by all of that run's JMeter threads. */
public final class SmokeRunProbe extends AbstractTestElement implements SampleListener, ThreadListener, NoThreadClone, SampleMonitor {
    private final SmokeRunCapture capture;

    private SmokeRunProbe(SmokeRunCapture capture) {
        this.capture = capture;
    }

    public static SmokeRunProbe attach(HashTree executionTree, TestPlanContext plan, Source source) {
        return attach(executionTree, plan, source, null);
    }

    static SmokeRunProbe attach(HashTree executionTree, TestPlanContext plan, Source source, RunPhases phases) {
        for (Object key : executionTree.list()) {
            if (key instanceof TestPlan) {
                HashTree subtree = executionTree.getTree(key);
                if (subtree.list().stream().anyMatch(SmokeRunProbe.class::isInstance)) {
                    return null;
                }
                SmokeRunProbe probe = new SmokeRunProbe(new SmokeRunCapture(plan, source, phases));
                subtree.add(probe);
                attachDefaultTransactionListeners(subtree, probe.capture, List.of());
                return probe;
            }
        }
        return null;
    }

    private static void attachDefaultTransactionListeners(HashTree tree, SmokeRunCapture capture, List<String> ancestors) {
        for (Object key : tree.list()) {
            HashTree subtree = tree.getTree(key);
            List<String> nestedAncestors = ancestors;
            if (key instanceof TransactionController controller) {
                capture.registerTransactionHierarchy(controller.getName(), ancestors);
                if (!controller.isGenerateParentSample()) {
                    subtree.add(new DefaultTransactionFailures(controller.getName(), capture));
                }
                nestedAncestors = new ArrayList<>(ancestors);
                nestedAncestors.add(controller.getName());
            }
            attachDefaultTransactionListeners(subtree, capture, nestedAncestors);
        }
    }

    @Override
    public Object clone() {
        return new SmokeRunProbe(capture);
    }

    @Override
    public void sampleOccurred(SampleEvent event) {
        SampleResult result = event.getResult();
        if (result != null && result.getParent() == null) {
            record(result);
        }
    }

    private FailingRequest record(SampleResult result) {
        if (!isTransaction(result)) {
            capture.record(result, SoftFailureDetector.reason(result) != null);
            return result.isSuccessful() ? null : SmokeRunCapture.failingRequest(result);
        }
        FailingRequest failed = null;
        for (SampleResult child : result.getSubResults()) {
            FailingRequest childFailure = record(child);
            if (failed == null) {
                failed = childFailure;
            }
        }
        capture.recordTransaction(result, failed);
        return failed;
    }

    private static SampleResult firstFailedRequest(SampleResult result) {
        if (isTransaction(result)) {
            for (SampleResult child : result.getSubResults()) {
                SampleResult failed = firstFailedRequest(child);
                if (failed != null) {
                    return failed;
                }
            }
            return null;
        }
        return result.isSuccessful() ? null : result;
    }

    private static boolean isTransaction(SampleResult result) {
        if (TransactionController.isFromTransactionController(result)) {
            return true;
        }
        // JMeter can publish parent samples on stop before setting the transaction response message.
        // Only the transaction wrappers are ancestors of the last request in the JMeter thread context.
        SampleResult previous = JMeterContextService.getContext().getPreviousResult();
        for (SampleResult parent = previous == null ? null : previous.getParent();
                parent != null; parent = parent.getParent()) {
            if (parent == result) {
                return true;
            }
        }
        return false;
    }

    private static final class DefaultTransactionFailures extends AbstractTestElement implements SampleListener {
        private final SmokeRunCapture capture;
        private FailingRequest failure;
        private long failureStartedAt;

        DefaultTransactionFailures(String name, SmokeRunCapture capture) {
            setName(name);
            this.capture = capture;
        }

        @Override
        public Object clone() {
            return new DefaultTransactionFailures(getName(), capture);
        }

        @Override
        public void sampleOccurred(SampleEvent event) {
            SampleResult result = event.getResult();
            if (event.isTransactionSampleEvent()) {
                if (getName().equals(result.getSampleLabel())) {
                    if (failure != null && failureStartedAt >= result.getStartTime()) {
                        capture.recordTransactionFailure(result, failure);
                        failure = null;
                    }
                }
                return;
            }
            if (failure == null) {
                SampleResult failed = firstFailedRequest(result);
                if (failed != null) {
                    failure = SmokeRunCapture.failingRequest(failed);
                    failureStartedAt = failed.getStartTime();
                }
            }
        }

        @Override public void sampleStarted(SampleEvent event) { }

        @Override public void sampleStopped(SampleEvent event) { }
    }

    @Override
    public void sampleStarted(SampleEvent event) { }

    @Override
    public void sampleStopped(SampleEvent event) { }

    @Override
    public void sampleStarting(Sampler sampler) {
        capture.requestStarted(sampler.getName());
    }

    @Override
    public void sampleEnded(Sampler sampler) {
        capture.requestEnded();
    }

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
