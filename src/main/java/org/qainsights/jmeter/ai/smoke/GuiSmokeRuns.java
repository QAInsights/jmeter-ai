package org.qainsights.jmeter.ai.smoke;

import java.awt.event.ActionEvent;
import java.lang.reflect.Field;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import org.apache.jmeter.engine.StandardJMeterEngine;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.action.ActionNames;
import org.apache.jmeter.gui.action.ActionRouter;
import org.apache.jmeter.gui.action.Save;
import org.apache.jmeter.gui.action.Start;
import org.apache.jmeter.testelement.TestStateListener;
import org.apache.jorphan.collections.HashTree;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunController;
import org.qainsights.jmeter.ai.service.session.TestPlanContext;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Source;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class GuiSmokeRuns {
    private static final Logger log = LoggerFactory.getLogger(GuiSmokeRuns.class);
    private static final Set<String> START_ACTIONS = Set.of(ActionNames.ACTION_START,
            ActionNames.ACTION_START_NO_TIMERS, ActionNames.RUN_TG, ActionNames.RUN_TG_NO_TIMERS,
            ActionNames.VALIDATE_TG);
    private static GuiSmokeRuns live;

    private final Supplier<HashTree> executionTree;
    private Hook armed;
    private Hook active;
    private RunPhases requestedPhases;

    GuiSmokeRuns(Supplier<HashTree> executionTree) {
        this.executionTree = executionTree;
    }

    public static synchronized void initialize() throws ReflectiveOperationException {
        if (live != null) {
            return;
        }
        Field engine = StandardJMeterEngine.class.getDeclaredField("engine");
        Field test = StandardJMeterEngine.class.getDeclaredField("test");
        engine.setAccessible(true);
        test.setAccessible(true);
        GuiSmokeRuns capture = new GuiSmokeRuns(() -> {
            try {
                Object active = engine.get(null);
                HashTree tree = active == null ? null : (HashTree) test.get(active);
                GuiPackage gui = GuiPackage.getInstance();
                if (tree != null && gui != null && gui.getMainFrame() != null) {
                    Object mainFrame = gui.getMainFrame();
                    for (Object root : tree.list()) {
                        if (tree.getTree(root).containsKey(mainFrame)) {
                            return tree;
                        }
                    }
                }
                return null;
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        });
        ActionRouter.getInstance().addPreActionListener(Start.class, capture::beforeAction);
        ActionRouter.getInstance().addPostActionListener(Save.class, capture::afterSave);
        live = capture;
    }

    /**
     * Splits the next local run into {@code phases}. Close the subscription to withdraw a request
     * that no run has picked up yet.
     */
    public static SmokeRunEvents.Subscription splitNextRun(RunPhases phases) {
        GuiSmokeRuns runs;
        synchronized (GuiSmokeRuns.class) {
            runs = live;
        }
        if (runs == null) {
            throw new IllegalStateException("Run capture is not available");
        }
        return runs.requestPhases(phases);
    }

    synchronized SmokeRunEvents.Subscription requestPhases(RunPhases phases) {
        if (requestedPhases != null) {
            throw new IllegalStateException("Another request to split the next run is pending");
        }
        requestedPhases = Objects.requireNonNull(phases);
        return () -> withdrawPhases(phases);
    }

    private synchronized void withdrawPhases(RunPhases phases) {
        if (requestedPhases == phases) {
            requestedPhases = null;
        }
    }

    synchronized void beforeAction(ActionEvent event) {
        if (START_ACTIONS.contains(event.getActionCommand())) {
            arm(TestPlanContext.currentForRun(), event.getSource() == TestRunController.class
                    ? Source.AGENT : Source.MANUAL, event.getSource());
        } else if (active != null && (ActionNames.ACTION_STOP.equals(event.getActionCommand())
                || ActionNames.ACTION_SHUTDOWN.equals(event.getActionCommand()))) {
            active.stopped = true;
            if (active.phases != null) {
                active.phases.end();
            }
        }
    }

    synchronized void afterSave(ActionEvent event) {
        if (armed != null && ActionNames.SAVE.equals(event.getActionCommand())
                && event.getSource() == armed.eventSource) {
            armed.plan = TestPlanContext.currentForRun();
        }
    }

    synchronized void arm(TestPlanContext plan, Source source, Object eventSource) {
        if (armed == null) {
            armed = new Hook(plan, source, eventSource);
            StandardJMeterEngine.register(armed);
        } else {
            armed.plan = plan;
            armed.source = source;
            armed.eventSource = eventSource;
        }
    }

    private final class Hook implements TestStateListener {
        private TestPlanContext plan;
        private Source source;
        private Object eventSource;
        private SmokeRunProbe probe;
        private RunPhases phases;
        private boolean stopped;

        private Hook(TestPlanContext plan, Source source, Object eventSource) {
            this.plan = plan;
            this.source = source;
            this.eventSource = eventSource;
        }

        @Override
        public void testStarted() {
            synchronized (GuiSmokeRuns.this) {
                if (armed != this) {
                    return;
                }
                try {
                    HashTree tree = executionTree.get();
                    // JMeter 5.6.3 calls testStarted before collecting root-scoped elements for thread groups.
                    probe = tree == null ? null : SmokeRunProbe.attach(tree, plan, source, requestedPhases);
                    if (probe == null) {
                        armed = new Hook(plan, source, eventSource);
                        StandardJMeterEngine.register(armed);
                        return;
                    }
                    active = this;
                    if (requestedPhases != null) {
                        phases = requestedPhases;
                        requestedPhases = null;
                        phases.begin();
                    }
                } catch (RuntimeException e) {
                    log.warn("Could not attach smoke capture to the JMeter execution tree", e);
                }
                armed = null;
            }
        }

        @Override
        public void testEnded() {
            SmokeRunSnapshot snapshot;
            synchronized (GuiSmokeRuns.this) {
                if (probe == null) {
                    return;
                }
                if (phases != null) {
                    phases.end();
                }
                snapshot = probe.stoppedSnapshot(stopped);
                if (active == this) {
                    active = null;
                }
                probe = null;
            }
            SmokeRunEvents.publish(snapshot);
        }

        @Override
        public void testStarted(String host) { }

        @Override
        public void testEnded(String host) { }
    }
}
