package org.qainsights.jmeter.ai.chaos;

import java.awt.event.ActionEvent;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.rmi.NotBoundException;
import java.rmi.Remote;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;
import org.apache.jmeter.JMeter;
import org.apache.jmeter.engine.ClientJMeterEngine;
import org.apache.jmeter.engine.JMeterEngineException;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.action.AbstractAction;
import org.apache.jmeter.threads.JMeterContextService;
import org.apache.jmeter.threads.RemoteThreadsListenerTestElement;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jorphan.collections.HashTree;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunController;
import org.qainsights.jmeter.ai.smoke.RemoteRunCapture;
import org.qainsights.jmeter.ai.smoke.RunPhase;
import org.qainsights.jmeter.ai.smoke.RunPhases;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Runs a plan on remote JMeter servers, as Remote Start All would. */
public final class RemoteLoadRun implements LoadRun {
    private static final Logger log = LoggerFactory.getLogger(RemoteLoadRun.class);
    private static final String SENDER_MODE = "mode";
    /** JMeter does not notice a server that died, so one that is quiet this long is contacted. */
    private static final long QUIET_MILLIS = 5000;
    private static final long CHECK_MILLIS = 2000;
    private static final long STOP_MILLIS = 3000;
    private static final int LOST_AFTER = 2;

    private final List<String> servers;
    private final Supplier<HashTree> plan;
    private final Properties serverProperties;
    private final RunPhases phases;
    private final RemoteRunCapture capture;
    private final Map<String, Remote> engines = new HashMap<>();
    private final Map<String, Integer> missedChecks = new HashMap<>();
    private final ScheduledExecutorService watch = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "chaos-servers");
        thread.setDaemon(true);
        return thread;
    });
    /** Only these are stopped: a server that refused the plan may be busy with someone else's test. */
    private final List<ClientJMeterEngine> started = new ArrayList<>();

    /** Runs the plan that is open in the JMeter window. */
    public RemoteLoadRun(List<String> servers, Duration expected, long p95Limit) {
        this(servers, RemoteLoadRun::openPlan, new Properties(), expected, p95Limit);
    }

    /** @param serverProperties set on the servers for this run, as {@code -G} does */
    public RemoteLoadRun(List<String> servers, Supplier<HashTree> plan, Properties serverProperties,
                         Duration expected, long p95Limit) {
        this.plan = plan;
        this.serverProperties = serverProperties;
        this.servers = List.copyOf(servers);
        this.phases = GuiLoadRun.phases(expected, p95Limit);
        this.capture = new RemoteRunCapture(servers, phases);
    }

    @Override
    public void start() {
        if (TestRunController.live().isRunning()) {
            throw new ChaosException("A test is already running. Stop it first.");
        }
        HashTree tree = plan.get();
        tree.add(tree.getArray()[0], capture);
        RemoteServers.requireReachable(servers);
        String mode = JMeterUtils.getProperty(SENDER_MODE);
        JMeterUtils.setProperty(SENDER_MODE, liveMode(mode));
        try {
            for (String server : servers) {
                start(server, tree);
            }
        } finally {
            if (mode == null) {
                JMeterUtils.getJMeterProperties().remove(SENDER_MODE);
            } else {
                JMeterUtils.setProperty(SENDER_MODE, mode);
            }
        }
        watch.scheduleWithFixedDelay(this::checkServers, CHECK_MILLIS, CHECK_MILLIS, TimeUnit.MILLISECONDS);
    }

    private void start(String server, HashTree tree) {
        try {
            engines.put(server, RemoteServers.engine(server));
            ClientJMeterEngine engine = new ClientJMeterEngine(server);
            engine.configure(tree);
            if (!serverProperties.isEmpty()) {
                engine.setProperties(serverProperties);
            }
            engine.runTest();
            started.add(engine);
        } catch (IOException | NotBoundException | JMeterEngineException | RuntimeException e) {
            throw new ChaosException("The JMeter server " + server + " could not start the test: " + e.getMessage(), e);
        }
    }

    /** The other modes hold results back, by default up to 100 of them or for a minute. */
    static String liveMode(String mode) {
        if (mode != null) {
            for (String live : List.of("Standard", "Stripped", "Asynch", "StrippedAsynch")) {
                if (live.equalsIgnoreCase(mode)) {
                    return mode;
                }
            }
            if ("Batch".equalsIgnoreCase(mode)) {
                return "Asynch";
            }
        }
        return "StrippedAsynch";
    }

    private static HashTree openPlan() {
        HashTree[] plan = new HashTree[1];
        try {
            SwingUtilities.invokeAndWait(() -> plan[0] = new OpenPlan().read());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ChaosException("The test was stopped before it started.", e);
        } catch (InvocationTargetException e) {
            throw new ChaosException("The test plan could not be read: " + e.getCause().getMessage(), e);
        }
        if (plan[0] == null) {
            throw new ChaosException("The test was not started.");
        }
        return plan[0];
    }

    /** JMeter only offers its question about existing result files to actions. This one handles no commands. */
    public static final class OpenPlan extends AbstractAction {
        /** @return the plan as Remote Start All prepares it, or null when the user cancelled */
        HashTree read() {
            GuiPackage gui = GuiPackage.getInstance();
            gui.updateCurrentNode();
            HashTree plan = JMeter.convertSubTree(gui.getTreeModel().getTestPlan(), true);
            plan.add(plan.getArray()[0], gui.getMainFrame());
            plan.add(plan.getArray()[0], new RemoteThreadsListenerTestElement());
            return popupCheckExistingFileListener(plan) ? plan : null;
        }

        @Override
        public void doAction(ActionEvent event) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Set<String> getActionNames() {
            return Set.of();
        }
    }

    private void checkServers() {
        List<String> quiet = capture.silentServers(QUIET_MILLIS);
        missedChecks.keySet().retainAll(quiet);
        for (String server : quiet) {
            boolean same;
            try {
                same = RemoteServers.engine(server).equals(engines.get(server));
            } catch (IOException e) {
                log.warn("The JMeter server {} did not answer: {}", server, e.getMessage());
                if (missedChecks.merge(server, 1, Integer::sum) < LOST_AFTER) {
                    continue;
                }
                same = false;
            }
            if (!same) {
                capture.fail("The JMeter server " + server + " stopped or restarted, so part of the load was lost.");
                return;
            }
            missedChecks.remove(server);
        }
    }

    @Override
    public boolean advance(RunPhase phase) {
        boolean advanced = phases.advance(phase);
        if (advanced && phase == RunPhase.RECOVERY) {
            capture.expectAnswers();
        }
        return advanced;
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

    /** Servers report only finished requests, so these have no names. */
    @Override
    public Map<String, Long> unanswered() {
        int silent = capture.silentUsers();
        return silent == 0 ? Map.of() : Map.of("remote users", (long) silent);
    }

    @Override
    public String problem() {
        return capture.problem();
    }

    @Override
    public void awaitEnd(Duration limit) throws InterruptedException {
        if (!started.isEmpty()) {
            capture.awaitEnd(limit);
        }
    }

    @Override
    public void stop(boolean now) {
        boolean lost = !started.isEmpty() && !capture.problem().isEmpty();
        watch.shutdownNow();
        capture.end();
        List<Thread> stopping = started.stream()
                .map(engine -> RemoteServers.inBackground(() -> engine.stopTest(now))).toList();
        for (Thread thread : stopping) {
            try {
                // A frozen server never answers; the others have been told by now.
                thread.join(STOP_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (lost) {
            // A lost server never reports its users as finished, which would block the next run. Only the start of a
            // new test sets the count to zero.
            JMeterContextService.endTest();
            JMeterContextService.startTest();
            JMeterContextService.endTest();
        }
    }
}
