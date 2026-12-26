package org.qainsights.jmeter.ai.chaos;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.cli.CliProcessResult;
import org.qainsights.jmeter.ai.smoke.RunPhase;
import org.qainsights.jmeter.ai.smoke.RunPhases.Interval;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot.PhaseResult;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot.Stats;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Percentiles;
import static org.junit.jupiter.api.Assertions.*;

class ChaosTestTest {

    private static final String INJECTED = """
            {"status":{"conditions":[{"type":"AllInjected","status":"True"}],"experiment":{"desiredPhase":"Run",
            "containerRecords":[{"id":"shop/payment-1","injectedCount":1}]}}}""";
    private static final String PENDING = """
            {"status":{"conditions":[],"experiment":{"desiredPhase":"Run","containerRecords":[]}}}""";
    private static final Stats FAST = stats(500, 0, 60);
    private static final Stats SLOW = stats(500, 0, 900);

    private final List<String> kubectl = new ArrayList<>();
    private final FakeLoad load = new FakeLoad();
    private long now;
    private String status = INJECTED;
    private boolean deleteWorks = true;
    private Runnable onSleep = () -> { };

    @Test
    void passes_whenEveryNameHeldThroughFaultAndRecovery() {
        ChaosVerdict verdict = run(plan(new ChaosFault.NetworkDelay(300)));

        assertEquals(ChaosVerdict.Outcome.PASSED, verdict.outcome(), verdict.reason());
        assertEquals(List.of(RunPhase.values()), load.entered);
        assertEquals(Set.of("payment-1"), verdict.affectedPods());
        assertEquals("shutdown", load.stopped);
        assertTrue(kubectl.stream().anyMatch(c -> c.contains(" delete networkchaos")));
    }

    @Test
    void fails_andNamesWhatBroke() {
        load.phase(RunPhase.FAULT, Map.of("Pay", SLOW, "Login", FAST));
        ChaosVerdict verdict = run(plan(new ChaosFault.NetworkDelay(300)));

        assertEquals(ChaosVerdict.Outcome.FAILED, verdict.outcome());
        assertEquals("The SLA broke during the fault for Pay.", verdict.reason());
    }

    @Test
    void neverInjects_whenTheBaselineAlreadyBreaksTheSla() {
        load.phase(RunPhase.BASELINE, Map.of("Pay", SLOW));
        ChaosVerdict verdict = run(plan(new ChaosFault.NetworkDelay(300)));

        assertEquals(ChaosVerdict.Outcome.INCONCLUSIVE, verdict.outcome());
        assertTrue(verdict.reason().contains("already fails without a fault for Pay"), verdict.reason());
        assertEquals(List.of(), kubectl);
        assertEquals("stop", load.stopped);
    }

    @Test
    void neverInjects_whenTheBaselineHasTooFewSamples() {
        load.phase(RunPhase.BASELINE, Map.of("Pay", stats(40, 0, 60)));
        assertTrue(run(plan(new ChaosFault.NetworkDelay(300))).reason().contains("too few samples"));
        assertEquals(List.of(), kubectl);
    }

    @Test
    void isInconclusive_andRemovesTheFault_whenItNeverLands() {
        status = PENDING;
        ChaosVerdict verdict = run(plan(new ChaosFault.NetworkDelay(300)));

        assertEquals(ChaosVerdict.Outcome.INCONCLUSIVE, verdict.outcome());
        assertTrue(verdict.reason().contains("did not land within 30 seconds: no pod is selected"), verdict.reason());
        assertTrue(kubectl.get(kubectl.size() - 1).contains(" delete "));
    }

    @Test
    void isInconclusive_whenANameStoppedAnsweringDuringTheFault() {
        load.phase(RunPhase.FAULT, Map.of("Login", FAST));
        ChaosVerdict verdict = run(plan(new ChaosFault.NetworkDelay(300)));

        assertEquals(ChaosVerdict.Outcome.INCONCLUSIVE, verdict.outcome());
        assertTrue(verdict.reason().contains("Too few samples to judge Pay"), verdict.reason());
    }

    @Test
    void fails_whenAStalledAppAnswersRarelyAndAlwaysTooLate() {
        load.phase(RunPhase.FAULT, Map.of("Pay", stats(10, 0, 15_000)));
        ChaosVerdict verdict = run(plan(new ChaosFault.PacketLoss(100)));

        assertEquals(ChaosVerdict.Outcome.FAILED, verdict.outcome());
        assertEquals("The SLA broke during the fault for Pay.", verdict.reason());
        assertTrue(verdict.notes().get(0).contains("All 10 Pay answers"), verdict.notes().toString());
    }

    @Test
    void staysInconclusive_whenOnlyAFewAnswersWereSlow() {
        load.phase(RunPhase.FAULT, Map.of("Pay", stats(4, 0, 15_000), "Login", FAST));
        assertEquals(ChaosVerdict.Outcome.INCONCLUSIVE, run(plan(new ChaosFault.PacketLoss(100))).outcome());
    }

    @Test
    void isInconclusive_whenRequestsNeverGotAnAnswer() {
        load.unanswered = Map.of("Pay", 4L);
        ChaosVerdict verdict = run(plan(new ChaosFault.PacketLoss(100)));

        assertEquals(ChaosVerdict.Outcome.INCONCLUSIVE, verdict.outcome());
        assertTrue(verdict.notes().get(0).contains("4 Pay"), verdict.notes().toString());
    }

    @Test
    void fails_whenRequestsBreakWhileTheFaultStarts() {
        load.phase(RunPhase.INJECTING, Map.of("Pay", stats(15, 15, 60)));
        ChaosVerdict verdict = run(plan(new ChaosFault.PodKill()));

        assertEquals(ChaosVerdict.Outcome.FAILED, verdict.outcome());
        assertTrue(verdict.notes().get(0).contains("starting or being removed"), verdict.notes().toString());
    }

    @Test
    void ignoresSlowRequestsButNotErrorsWhileTheFaultIsRemoved() {
        load.phase(RunPhase.RECOVERING, Map.of("Pay", stats(10, 0, 900)));
        ChaosVerdict slow = run(plan(new ChaosFault.NetworkDelay(300)));
        assertEquals(ChaosVerdict.Outcome.PASSED, slow.outcome(), slow.reason());
        assertTrue(slow.notes().get(0).startsWith("Over the p95 limit only while the fault was being removed: Pay"),
                slow.notes().toString());

        load.phase(RunPhase.RECOVERING, Map.of("Refund", stats(20, 20, 60)));
        assertEquals("The SLA broke during the fault for Refund.",
                run(plan(new ChaosFault.NetworkDelay(300))).reason());
    }

    @Test
    void fails_whenANameSeenOnlyWhileTheFaultStartsBreaks() {
        load.phase(RunPhase.INJECTING, Map.of("Refund", stats(20, 20, 60)));
        ChaosVerdict verdict = run(plan(new ChaosFault.PodKill()));

        assertEquals("The SLA broke during the fault for Refund.", verdict.reason());
    }

    @Test
    void sla_allowsExactlyItsErrorLimit() {
        ChaosSla sla = new ChaosSla(800, 7, ChaosSla.Scope.REQUESTS);
        assertEquals(ChaosSla.Result.MET, sla.check(stats(100, 7, 60)));
        assertEquals(ChaosSla.Result.BROKEN, sla.check(stats(100, 8, 60)));
    }

    @Test
    void stopsEarly_whenTooManyRequestsFail() {
        load.phase(RunPhase.FAULT, Map.of("Pay", stats(100, 80, 60)));
        ChaosVerdict verdict = run(plan(new ChaosFault.PacketLoss(90)));

        assertEquals(ChaosVerdict.Outcome.FAILED, verdict.outcome());
        assertTrue(verdict.reason().contains("More than 50% of requests failed"), verdict.reason());
        assertTrue(load.entered.contains(RunPhase.RECOVERY));
        assertTrue(Duration.ofNanos(now).compareTo(Duration.ofSeconds(60)) < 0, "fault was held for its full time");
    }

    @Test
    void removesTheFault_whenTheUserStops() {
        ChaosPlan plan = plan(new ChaosFault.NetworkDelay(300));
        ChaosTest test = test(plan);
        onSleep = () -> {
            if (load.entered.contains(RunPhase.FAULT)) {
                test.cancel();
            }
        };
        ChaosVerdict verdict = test.run();

        assertEquals("You stopped the test before it finished.", verdict.reason());
        assertFalse(test.faultMayBeActive());
        assertFalse(Thread.currentThread().isInterrupted());
        assertTrue(kubectl.get(kubectl.size() - 1).contains(" delete "));
        assertEquals("stop", load.stopped);
    }

    @Test
    void removesTheFault_whenJMeterStopsFirst() {
        onSleep = () -> load.ended = load.entered.contains(RunPhase.FAULT);
        ChaosVerdict verdict = run(plan(new ChaosFault.NetworkDelay(300)));

        assertTrue(verdict.reason().contains("ended before the chaos test did"), verdict.reason());
        assertTrue(kubectl.get(kubectl.size() - 1).contains(" delete "));
    }

    @Test
    void saysTheFaultMayBeActive_untilARetryRemovesIt() {
        deleteWorks = false;
        ChaosTest test = test(plan(new ChaosFault.NetworkDelay(300)));
        ChaosVerdict verdict = test.run();

        assertEquals(ChaosVerdict.Outcome.INCONCLUSIVE, verdict.outcome());
        assertTrue(verdict.cleanupProblem().contains("may still be active"), verdict.cleanupProblem());
        assertTrue(test.faultMayBeActive());
        deleteWorks = true;
        assertEquals("", test.retryCleanup());
        assertFalse(test.faultMayBeActive());
    }

    @Test
    void isInconclusive_whenSomethingElseRemovesTheFault() {
        onSleep = () -> {
            if (load.entered.contains(RunPhase.FAULT)) {
                status = "";
            }
        };
        assertTrue(run(plan(new ChaosFault.NetworkDelay(300))).reason().contains("ended early"));
    }

    @Test
    void saysWhyTheLoadEnded_evenWhenTheSlaAlreadyBroke() {
        load.phase(RunPhase.FAULT, Map.of("Pay", SLOW, "Login", FAST));
        load.ended = true;
        load.problem = "The JMeter server b stopped.";
        assertEquals("The JMeter server b stopped.", run(plan(new ChaosFault.NetworkDelay(300))).reason());
        ChaosVerdict broken = ChaosVerdict.judge(plan(new ChaosFault.NetworkDelay(300)), load.finished(), List.of(),
                Map.of(), true, load.problem, false, Set.of(), "");
        assertEquals(ChaosVerdict.Outcome.FAILED, broken.outcome());
        assertTrue(broken.notes().contains(load.problem), broken.notes().toString());
    }

    @Test
    void givesUp_whenJMeterNeverStarts() {
        load.starts = false;
        assertTrue(run(plan(new ChaosFault.NetworkDelay(300))).reason().contains("did not start the test"));
        assertEquals(List.of(), kubectl);
    }

    @Test
    void recoveryStartsAfterTheLastSilence() {
        load.timeline = List.of(at(0, 60), at(21, 60), at(22, 60), at(32, 60), at(33, 60), at(34, 60));
        assertEquals(Optional.of(Duration.ofSeconds(12)),
                run(plan(new ChaosFault.PacketLoss(100))).recoveredAfter());
    }

    @Test
    void reportsRecoveryTimeAndLostLoad() {
        load.phase(RunPhase.FAULT, Map.of("Pay", stats(150, 0, 900), "Login", FAST));
        load.timeline = List.of(at(0, 60), at(21, 900), at(22, 60), at(23, 900), at(24, 60), at(25, 60), at(26, 60));
        ChaosVerdict verdict = run(plan(new ChaosFault.NetworkDelay(300)));

        // The fault is removed 20 s into the run (10 s baseline, 10 s fault).
        assertEquals(Optional.of(Duration.ofSeconds(4)), verdict.recoveredAfter());
        assertTrue(verdict.notes().stream().anyMatch(note -> note.startsWith("Load dropped from ")),
                verdict.notes().toString());
        String report = verdict.markdown(plan(new ChaosFault.NetworkDelay(300)));
        assertTrue(report.contains("| Pay | 60 ms | 900 ms | 60 ms | Broke | Held |"), report);
    }

    private ChaosPlan plan(ChaosFault fault) {
        return new ChaosPlan("staging", new ChaosTarget("shop", Map.of("app", "payment"), 1), fault,
                new ChaosSla(800, 1, ChaosSla.Scope.REQUESTS), Duration.ZERO, Duration.ofSeconds(10),
                Duration.ofSeconds(10), Duration.ofSeconds(10), 50);
    }

    private ChaosVerdict run(ChaosPlan plan) {
        return test(plan).run();
    }

    private static ChaosLevels search(ChaosPlan plan) {
        return ChaosLevels.search(plan, ChaosPreset.DELAY, List.of(), new ChaosLevels.Range(100, 100, 300));
    }

    @Test
    void search_stopsAtTheFirstLevelThatBreaks() {
        load.onRepeat = () -> load.phase(RunPhase.FAULT, Map.of("Pay", SLOW, "Login", FAST));
        ChaosLevels levels = search(plan(new ChaosFault.NetworkDelay(100)));
        ChaosTest test = test(levels);
        test.run();

        BreakingPoint found = new BreakingPoint(levels, test.steps());
        assertEquals("Breaks at 200 ms", found.title());
        assertEquals("The SLA held at 100 ms and broke at 200 ms. The SLA broke during the fault for Pay.",
                found.summary());
        assertEquals(List.of("Held", "200 ms"), found.lines().stream().map(BreakingPoint.Line::breaksAt).toList());
        assertTrue(found.markdown().contains("| Pay | 200 ms | 60 ms | 60 ms | **900 ms** |"), found.markdown());
        assertEquals(2, kubectl.stream().filter(c -> c.contains(" delete networkchaos")).count());
    }

    @Test
    void search_reportsWhenEveryLevelHeld() {
        ChaosLevels levels = search(plan(new ChaosFault.NetworkDelay(100)));
        ChaosTest test = test(levels);
        test.run();
        assertEquals(3, test.steps().size());
        assertEquals("Held up to 300 ms", new BreakingPoint(levels, test.steps()).title());
    }

    @Test
    void search_keepsWhatHeldWhenALaterLevelIsInconclusive() {
        load.onRepeat = () -> status = PENDING;
        ChaosLevels levels = search(plan(new ChaosFault.NetworkDelay(100)));
        ChaosTest test = test(levels);
        test.run();
        String summary = new BreakingPoint(levels, test.steps()).summary();
        assertTrue(summary.startsWith("The SLA held up to 100 ms. No answer for 200 ms. The fault did not land"),
                summary);
    }

    @Test
    void search_keepsTheVerdictThatStoppedItWhenAnAnswerArrivesLater() {
        load.unanswered = Map.of("Pay", 1L);
        load.onUnanswered = () -> load.unanswered = Map.of();
        ChaosLevels levels = search(plan(new ChaosFault.NetworkDelay(100)));
        ChaosTest test = test(levels);
        assertEquals(ChaosVerdict.Outcome.INCONCLUSIVE, test.run().outcome());
        assertEquals("Inconclusive", new BreakingPoint(levels, test.steps()).title());
    }

    @Test
    void search_triesNoLevelOnASickApp() {
        load.phase(RunPhase.BASELINE, Map.of("Pay", SLOW));
        ChaosLevels levels = search(plan(new ChaosFault.NetworkDelay(100)));
        ChaosTest test = test(levels);
        test.run();
        assertTrue(new BreakingPoint(levels, test.steps()).summary().startsWith("No level was tried."));
        assertEquals(List.of(), kubectl);
    }

    private ChaosTest test(ChaosPlan plan) {
        return test(new ChaosLevels(List.of(plan)));
    }

    private ChaosTest test(ChaosLevels levels) {
        ChaosMesh mesh = new ChaosMesh((command, stdin, timeout) -> {
            String line = String.join(" ", command);
            kubectl.add(line);
            if (line.contains(" delete ") && !deleteWorks) {
                return new CliProcessResult(1, "", "timed out", false, 1);
            }
            return new CliProcessResult(0, line.contains("get events") ? "no pod is selected"
                    : line.contains(" get ") ? status : "", "", false, 1);
        }, "kubectl", new ChaosPolicy(true, Set.of("shop"), false));
        return new ChaosTest(levels, levels.plans().stream().map(ChaosPlan::experiment).toList(), mesh, load, new ChaosTest.Ticker() {
            @Override
            public long nanos() {
                return now;
            }

            @Override
            public void sleep(Duration time) throws InterruptedException {
                now += time.toNanos();
                onSleep.run();
                if (Thread.interrupted()) {
                    throw new InterruptedException();
                }
            }
        });
    }

    private static Stats stats(long samples, long errors, long p95) {
        return new Stats(samples, errors, 0, p95, p95,
                samples < 100 ? Optional.empty() : Optional.of(new Percentiles(p95, p95, p95)));
    }

    private static Interval at(int second, long p95) {
        return new Interval(Duration.ofSeconds(second), Duration.ofSeconds(1), 10, 0, p95);
    }

    private final class FakeLoad implements LoadRun {
        private final List<RunPhase> entered = new ArrayList<>();
        private final Map<RunPhase, Instant> startedAt = new EnumMap<>(RunPhase.class);
        private final Map<RunPhase, Map<String, Stats>> results = new EnumMap<>(RunPhase.class);
        private List<Interval> timeline = List.of();
        private Map<String, Long> unanswered = Map.of();
        private boolean starts = true;
        private boolean ended;
        private String stopped = "";
        private String problem = "";
        private Runnable onRepeat = () -> { };
        private Runnable onUnanswered = () -> { };

        void phase(RunPhase phase, Map<String, Stats> samplers) {
            results.put(phase, samplers);
        }

        @Override
        public void start() {
            if (starts) {
                advance(RunPhase.WARM_UP);
            }
        }

        @Override
        public boolean advance(RunPhase phase) {
            if (!entered.contains(phase)) {
                entered.add(phase);
                startedAt.put(phase, Instant.EPOCH.plusNanos(now));
            }
            return true;
        }

        @Override
        public String problem() {
            return problem;
        }

        RunPhasesSnapshot finished() {
            for (RunPhase phase : RunPhase.values()) {
                advance(phase);
            }
            return snapshot();
        }

        @Override
        public boolean repeatFault() {
            entered.removeIf(phase -> phase.compareTo(RunPhase.INJECTING) >= 0);
            onRepeat.run();
            return advance(RunPhase.INJECTING);
        }

        @Override
        public RunPhasesSnapshot snapshot() {
            Map<RunPhase, PhaseResult> phases = new EnumMap<>(RunPhase.class);
            for (RunPhase phase : entered) {
                Map<String, Stats> samplers = results.getOrDefault(phase, Map.of("Pay", FAST, "Login", FAST));
                long samples = samplers.values().stream().mapToLong(Stats::samples).sum();
                long errors = samplers.values().stream().mapToLong(Stats::jmeterErrors).sum();
                phases.put(phase, new PhaseResult(startedAt.get(phase), Duration.ofSeconds(10),
                        stats(samples, errors, 60), samplers, Map.of(), 0));
            }
            return new RunPhasesSnapshot(phases, ended);
        }

        @Override
        public List<Interval> timeline() {
            return timeline;
        }

        @Override
        public Map<String, Long> unanswered() {
            Map<String, Long> now = unanswered;
            onUnanswered.run();
            return now;
        }

        @Override
        public void stop(boolean aborted) {
            stopped = aborted ? "stop" : "shutdown";
        }
    }
}
