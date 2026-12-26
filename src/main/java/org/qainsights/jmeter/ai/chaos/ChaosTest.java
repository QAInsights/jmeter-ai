package org.qainsights.jmeter.ai.chaos;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import org.qainsights.jmeter.ai.chaos.ChaosSla.Result;
import org.qainsights.jmeter.ai.chaos.ChaosVerdict.Row;
import org.qainsights.jmeter.ai.smoke.RunPhase;
import org.qainsights.jmeter.ai.smoke.RunPhases.Interval;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot.Stats;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs {@link ChaosLevels}: one baseline, then fault, recovery and verdict per level until one does not pass.
 * {@link #run} blocks for the whole test, so give it its own thread. However it ends, removal of the fault is
 * requested before it returns.
 */
public final class ChaosTest {

    static final Duration START_TIMEOUT = Duration.ofSeconds(60);
    static final Duration LANDING_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration TICK = Duration.ofMillis(500);
    private static final Duration STATUS_CHECK = Duration.ofSeconds(5);
    private static final Logger log = LoggerFactory.getLogger(ChaosTest.class);

    /** Time source, replaced in tests. */
    interface Ticker {
        long nanos();

        void sleep(Duration time) throws InterruptedException;

        Ticker SYSTEM = new Ticker() {
            @Override
            public long nanos() {
                return System.nanoTime();
            }

            @Override
            public void sleep(Duration time) throws InterruptedException {
                Thread.sleep(time.toMillis());
            }
        };
    }

    /** Ends the run before its last phase; the message is shown to the user. */
    private static final class CutShort extends Exception {
        CutShort(String reason) {
            super(reason);
        }
    }

    /** One level that was judged. */
    public record Step(ChaosPlan plan, RunPhasesSnapshot run, ChaosVerdict verdict) {
    }

    private final ChaosLevels levels;
    private final List<ChaosExperiment> experiments;
    private final List<Step> steps = new CopyOnWriteArrayList<>();
    private final ChaosMesh mesh;
    private final LoadRun load;
    private final Ticker ticker;

    private volatile String activity = "Starting the test";
    private volatile long phaseEndsAt;
    private volatile boolean faultRequested;
    private volatile Set<String> pods = Set.of();
    private ChaosPlan plan;
    private ChaosExperiment experiment;
    private boolean landed;
    private boolean autoStopped;
    private String cleanupProblem = "";

    private Thread worker;
    private boolean cancelled;

    /** @param experiments one per level, in the same order */
    public ChaosTest(ChaosLevels levels, List<ChaosExperiment> experiments, ChaosMesh mesh, LoadRun load) {
        this(levels, experiments, mesh, load, Ticker.SYSTEM);
    }

    ChaosTest(ChaosLevels levels, List<ChaosExperiment> experiments, ChaosMesh mesh, LoadRun load, Ticker ticker) {
        if (experiments.size() != levels.plans().size()) {
            throw new IllegalArgumentException("Each level needs its own experiment");
        }
        this.levels = levels;
        this.experiments = List.copyOf(experiments);
        this.plan = levels.first();
        this.experiment = experiments.get(0);
        this.mesh = mesh;
        this.load = load;
        this.ticker = ticker;
    }

    /** @return the verdict on the last level tried; {@link #steps} has all of them */
    public ChaosVerdict run() {
        String cutShort = "";
        Step last = null;
        try {
            interruptible(true);
            last = drive();
        } catch (CutShort e) {
            cutShort = e.getMessage();
        } catch (InterruptedException e) {
            cutShort = "";
        } catch (ChaosException e) {
            cutShort = e.getMessage();
        } catch (RuntimeException e) {
            log.error("Chaos test failed", e);
            cutShort = "The chaos test failed: " + e.getMessage();
        } finally {
            interruptible(false);
            removeFault();
        }
        if (last == null && isCancelled()) {
            cutShort = "You stopped the test before it finished.";
        }
        activity = "Finished";
        if (last == null) {
            last = judge(cutShort);
        }
        steps.add(last);
        load.stop(!cutShort.isEmpty());
        return last.verdict();
    }

    private Step judge(String cutShort) {
        RunPhasesSnapshot run = load.snapshot();
        List<Interval> timeline = load.timeline();
        Map<String, Long> unanswered = cutShort.isEmpty() ? load.unanswered() : Map.of();
        return new Step(plan, run, ChaosVerdict.judge(plan, run, timeline, unanswered, landed, cutShort, autoStopped,
                pods, cleanupProblem));
    }

    /** @return the last level tried, judged once: later samples must not change why the search stopped */
    private Step drive() throws CutShort, InterruptedException {
        load.start();
        long deadline = deadline(START_TIMEOUT);
        while (load.snapshot().phases().isEmpty()) {
            if (ticker.nanos() >= deadline) {
                throw new CutShort(!load.problem().isEmpty() ? load.problem() : "JMeter did not start the test. Check that the plan has an enabled Thread Group.");
            }
            ticker.sleep(TICK);
        }

        hold("Warming up", plan.warmUp(), () -> true);
        load.advance(RunPhase.BASELINE);
        hold("Measuring the baseline", plan.baseline(), () -> true);
        requireHealthyBaseline();

        load.advance(RunPhase.INJECTING);
        for (int level = 0; ; level++) {
            tryLevel();
            Step step = judge("");
            if (level == levels.plans().size() - 1 || step.verdict().outcome() != ChaosVerdict.Outcome.PASSED) {
                return step;
            }
            steps.add(step);
            plan = levels.plans().get(level + 1);
            experiment = experiments.get(level + 1);
            landed = false;
            pods = Set.of();
            if (!load.repeatFault()) {
                requireRunning();
                throw new IllegalStateException("The next level could not start");
            }
        }
    }

    private void tryLevel() throws CutShort, InterruptedException {
        inject();
        holdFault();
        removeFault();
        if (!cleanupProblem.isEmpty()) {
            throw new CutShort("The fault could not be removed in time, so recovery was not measured.");
        }
        load.advance(RunPhase.RECOVERY);
        hold("Measuring the recovery", plan.recovery(), () -> true);
    }

    private void requireHealthyBaseline() throws CutShort {
        List<Row> rows = ChaosVerdict.rows(plan.sla(), load.snapshot());
        List<String> broken = rows.stream()
                .filter(row -> plan.sla().check(row.baseline()) == Result.BROKEN).map(Row::name).toList();
        if (!broken.isEmpty()) {
            throw new CutShort("The SLA already fails without a fault for " + ChaosVerdict.list(broken)
                    + ", so no fault was injected.");
        }
        if (rows.stream().noneMatch(row -> plan.sla().check(row.baseline()) == Result.MET)) {
            throw new CutShort(rows.isEmpty() && plan.sla().scope() == ChaosSla.Scope.TRANSACTIONS
                    ? "The baseline has no transactions, so no fault was injected. Judge each request instead, or "
                            + "add Transaction Controllers."
                    : "The baseline has too few samples, so no fault was injected. Each name needs 100: use more "
                            + "load or a longer baseline.");
        }
    }

    private void inject() throws CutShort, InterruptedException {
        activity = "Injecting the fault";
        phaseEndsAt = 0;
        faultRequested = true;
        mesh.start(experiment);
        long deadline = deadline(LANDING_TIMEOUT);
        String problem = "";
        while (true) {
            requireRunning();
            try {
                ChaosStatus status = mesh.status(experiment);
                pods = status.affectedPods();
                if (status.landed()) {
                    landed = true;
                    load.advance(RunPhase.FAULT);
                    return;
                }
                problem = status.problem();
            } catch (ChaosException e) {
                problem = e.getMessage();
            }
            if (ticker.nanos() >= deadline) {
                throw new CutShort("The fault did not land within " + LANDING_TIMEOUT.toSeconds() + " seconds"
                        + (problem.isEmpty() ? "." : ": " + problem));
            }
            ticker.sleep(TICK);
        }
    }

    private void holdFault() throws CutShort, InterruptedException {
        long[] nextCheck = {deadline(STATUS_CHECK)};
        String[] ended = {""};
        hold(levels.isSearch() ? "Fault active: " + plan.kind().level() : "Fault active", plan.fault(), () -> {
            Stats requests = load.snapshot().phase(RunPhase.FAULT).orElseThrow().requests();
            if (requests.samples() >= ChaosSla.MIN_ERROR_SAMPLES
                    && ChaosSla.exceeds(requests.jmeterErrors(), requests.samples(), plan.stopErrorPercent())) {
                autoStopped = true;
                return false;
            }
            if (experiment.duration() != null && ticker.nanos() >= nextCheck[0]) {
                nextCheck[0] = deadline(STATUS_CHECK);
                try {
                    ChaosStatus.State state = mesh.status(experiment).state();
                    if (state != ChaosStatus.State.INJECTED && state != ChaosStatus.State.PENDING) {
                        ended[0] = "The fault ended early: something other than Feather Wand removed it.";
                        return false;
                    }
                } catch (ChaosException e) {
                    log.warn("Could not check the fault while it is active: {}", e.getMessage());
                }
            }
            return true;
        });
        if (!ended[0].isEmpty()) {
            throw new CutShort(ended[0]);
        }
    }

    private void removeFault() {
        if (!faultRequested) {
            return;
        }
        activity = "Removing the fault";
        phaseEndsAt = 0;
        load.advance(RunPhase.RECOVERING);
        // An interrupted kubectl would leave it unknown whether the fault is gone.
        boolean wasInterruptible = interruptible(false);
        try {
            mesh.stop(experiment);
            faultRequested = false;
            cleanupProblem = "";
        } catch (ChaosException e) {
            cleanupProblem = e.getMessage();
        } finally {
            if (wasInterruptible) {
                interruptible(true);
            }
        }
    }

    /** Tries again to remove a fault whose removal was not confirmed. Blocks on the cluster. */
    public String retryCleanup() {
        removeFault();
        int last = steps.size() - 1;
        Step step = steps.get(last);
        steps.set(last, new Step(step.plan(), step.run(), step.verdict().withCleanupProblem(cleanupProblem)));
        return cleanupProblem;
    }

    private interface Check {
        /** @return false to end the phase early */
        boolean keepGoing();
    }

    private void hold(String name, Duration time, Check check) throws CutShort, InterruptedException {
        activity = name;
        phaseEndsAt = deadline(time);
        while (ticker.nanos() < phaseEndsAt) {
            requireRunning();
            if (!check.keepGoing()) {
                return;
            }
            ticker.sleep(TICK);
        }
        requireRunning();
    }

    private void requireRunning() throws CutShort, InterruptedException {
        if (isCancelled()) {
            throw new InterruptedException();
        }
        if (load.snapshot().ended()) {
            throw new CutShort(!load.problem().isEmpty() ? load.problem() : "The JMeter test ended before the chaos test did. It has to run for at least "
                    + levels.loadNeeded().toSeconds() + " seconds.");
        }
    }

    private long deadline(Duration time) {
        return ticker.nanos() + time.toNanos();
    }

    /** Removes the fault and ends the test. {@link #run} returns once removal was confirmed or gave up. */
    public synchronized void cancel() {
        cancelled = true;
        if (worker != null) {
            worker.interrupt();
        }
    }

    private synchronized boolean isCancelled() {
        return cancelled;
    }

    /** @return the previous setting */
    private synchronized boolean interruptible(boolean on) {
        boolean before = worker != null;
        worker = on ? Thread.currentThread() : null;
        if (!on) {
            Thread.interrupted();
        } else if (cancelled) {
            worker.interrupt();
        }
        return before;
    }

    /** What is happening now, for the user. */
    public String activity() {
        return activity;
    }

    /** Time left in the current step, or zero when it has no fixed length. */
    public Duration remaining() {
        long end = phaseEndsAt;
        return end == 0 ? Duration.ZERO : Duration.ofNanos(Math.max(0, end - ticker.nanos()));
    }

    /** True from asking for the fault until its removal is confirmed. */
    public boolean faultMayBeActive() {
        return faultRequested;
    }

    public Set<String> affectedPods() {
        return pods;
    }

    /** Levels judged so far, weakest first. */
    public List<Step> steps() {
        return List.copyOf(steps);
    }

    public LoadRun load() {
        return load;
    }
}
