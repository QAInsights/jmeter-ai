package org.qainsights.jmeter.ai.chaos;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.qainsights.jmeter.ai.chaos.ChaosSla.Result;
import org.qainsights.jmeter.ai.smoke.RunPhase;
import org.qainsights.jmeter.ai.smoke.RunPhases.Interval;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot.PhaseResult;
import org.qainsights.jmeter.ai.smoke.RunPhasesSnapshot.Stats;

/**
 * Whether the SLA held. A pass needs proof: the fault landed, the run finished, and every name measured
 * in the baseline was measured again during the fault and the recovery.
 *
 * @param recoveredAfter time from asking for the fault's removal until the SLA held again
 * @param cleanupProblem why removal of the fault is not confirmed, or empty
 */
public record ChaosVerdict(Outcome outcome, String reason, List<Row> rows, List<String> notes,
                           Optional<Duration> recoveredAfter, Set<String> affectedPods, String cleanupProblem) {

    private static final int STEADY_INTERVALS = 3;
    private static final double LOAD_DROP = 0.8;

    public enum Outcome {
        PASSED("Passed"),
        FAILED("Failed"),
        INCONCLUSIVE("Inconclusive");

        private final String label;

        Outcome(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Before, during and after for one name. A phase in which it did not finish once is null. */
    public record Row(String name, Stats baseline, Stats fault, Stats recovery, Result duringFault,
                      Result afterFault) {
    }

    public ChaosVerdict {
        rows = List.copyOf(rows);
        notes = List.copyOf(notes);
        affectedPods = Set.copyOf(affectedPods);
    }

    /**
     * @param unanswered  requests per name that were sent before the fault was gone and never answered
     * @param cutShort    why the run did not finish, or empty
     * @param autoStopped true when too many requests failed and the fault was removed early
     */
    static ChaosVerdict judge(ChaosPlan plan, RunPhasesSnapshot run, List<Interval> timeline,
                              Map<String, Long> unanswered, boolean landed,
                              String cutShort, boolean autoStopped, Set<String> pods, String cleanupProblem) {
        ChaosSla sla = plan.sla();
        List<Row> rows = rows(sla, run);
        List<String> notes = new ArrayList<>();
        Optional<Duration> recovered = landed ? recoveredAfter(sla, run, timeline) : Optional.empty();

        List<String> broken = names(rows, row -> row.duringFault() == Result.BROKEN);
        List<String> stillBroken = names(rows, row -> row.afterFault() == Result.BROKEN);
        List<String> measured = names(rows, row -> sla.check(row.baseline()) == Result.MET);
        List<String> unproven = names(rows, row -> measured.contains(row.name())
                && (row.duringFault() == Result.UNKNOWN || row.afterFault() == Result.UNKNOWN));

        Outcome outcome;
        String reason;
        if (landed && autoStopped) {
            outcome = Outcome.FAILED;
            reason = "More than " + percent(plan.stopErrorPercent())
                    + " of requests failed, so the fault was removed early.";
        } else if (landed && !broken.isEmpty()) {
            outcome = Outcome.FAILED;
            reason = "The SLA broke during the fault for " + list(broken) + ".";
        } else if (!cutShort.isEmpty()) {
            outcome = Outcome.INCONCLUSIVE;
            reason = cutShort;
        } else if (!cleanupProblem.isEmpty()) {
            outcome = Outcome.INCONCLUSIVE;
            reason = "Recovery could not be measured because removal of the fault is not confirmed.";
        } else if (!landed) {
            outcome = Outcome.INCONCLUSIVE;
            reason = "The fault never landed.";
        } else if (!stillBroken.isEmpty()) {
            outcome = Outcome.FAILED;
            reason = "The SLA held during the fault but broke during recovery for " + list(stillBroken) + ".";
        } else if (measured.isEmpty() || !unproven.isEmpty()) {
            outcome = Outcome.INCONCLUSIVE;
            reason = "Too few samples to judge " + (measured.isEmpty() ? "any name" : list(unproven))
                    + ". Each needs 100 per phase: use more load or longer phases.";
        } else if (!unanswered.isEmpty()) {
            outcome = Outcome.INCONCLUSIVE;
            reason = "The SLA held for every answered request, but some never got an answer.";
        } else {
            outcome = Outcome.PASSED;
            reason = "The SLA held during the fault and the recovery.";
        }

        if (outcome == Outcome.FAILED && !cutShort.isEmpty()) {
            notes.add(cutShort);
        }
        if (landed) {
            List<String> skipped = names(rows, row -> !measured.contains(row.name())
                    && row.duringFault() != Result.BROKEN && row.afterFault() != Result.BROKEN);
            if (!measured.isEmpty() && !skipped.isEmpty()) {
                notes.add("Not judged, because the baseline has too few samples: " + list(skipped) + ".");
            }
            List<String> edges = names(rows, row -> row.duringFault() == Result.BROKEN
                    && sla.check(row.fault()) != Result.BROKEN);
            if (!edges.isEmpty()) {
                notes.add("Broke while the fault was starting or being removed, which the fault column leaves out: "
                        + list(edges) + ".");
            }
            Map<String, Stats> removal = sla.named(run.phase(RunPhase.RECOVERING));
            List<String> slowRemoval = names(rows, row -> row.duringFault() != Result.BROKEN
                    && sla.check(removal.get(row.name())) == Result.BROKEN);
            if (!slowRemoval.isEmpty()) {
                notes.add("Over the p95 limit only while the fault was being removed: " + list(slowRemoval)
                        + ". This is not counted, because removing a network fault slows requests by itself.");
            }
            rows.stream().filter(row -> row.fault() != null && row.fault().percentiles().isEmpty()
                    && sla.allTooSlow(row.fault())).forEach(row -> notes.add("All " + row.fault().samples() + " "
                    + row.name() + " answers during the fault were over the limit. The fastest took "
                    + row.fault().minMillis() + " ms."));
            if (!unanswered.isEmpty()) {
                notes.add("Sent before the fault was gone and still waiting when the test ended: "
                        + list(unanswered.entrySet().stream().map(e -> e.getValue() + " " + e.getKey()).toList())
                        + ". Set a response timeout on these requests to count them as errors.");
            }
            loadDrop(run).ifPresent(notes::add);
            if (run.phases().values().stream().anyMatch(phase -> phase.untracked() > 0)) {
                notes.add("The plan has more names than Feather Wand tracks, so some were not judged.");
            }
            if (cutShort.isEmpty() && cleanupProblem.isEmpty() && recovered.isEmpty()) {
                notes.add("Requests were not steadily back within the SLA before the test ended.");
            }
        }
        return new ChaosVerdict(outcome, reason, rows, notes, recovered, pods, cleanupProblem);
    }

    public ChaosVerdict withCleanupProblem(String problem) {
        return new ChaosVerdict(outcome, reason, rows, notes, recoveredAfter, affectedPods, problem);
    }

    static List<Row> rows(ChaosSla sla, RunPhasesSnapshot run) {
        Map<String, Stats> baseline = sla.named(run.phase(RunPhase.BASELINE));
        Map<String, Stats> fault = sla.named(run.phase(RunPhase.FAULT));
        Map<String, Stats> recovery = sla.named(run.phase(RunPhase.RECOVERY));
        Set<String> names = new TreeSet<>(baseline.keySet());
        names.addAll(fault.keySet());
        names.addAll(recovery.keySet());
        names.addAll(sla.named(run.phase(RunPhase.INJECTING)).keySet());
        names.addAll(sla.named(run.phase(RunPhase.RECOVERING)).keySet());
        return names.stream()
                .map(name -> new Row(name, baseline.get(name), fault.get(name), recovery.get(name),
                        duringFault(sla, run, name), sla.check(recovery.get(name))))
                .toList();
    }

    /**
     * The fault may already work before Chaos Mesh confirms it, and still work while it is being removed. Only errors
     * count during removal: taking away a network fault drops the packets it held back, and resending them slows
     * the requests in flight however healthy the app is.
     */
    private static Result duringFault(ChaosSla sla, RunPhasesSnapshot run, String name) {
        long samples = 0;
        long errors = 0;
        for (RunPhase phase : new RunPhase[]{RunPhase.INJECTING, RunPhase.FAULT, RunPhase.RECOVERING}) {
            Stats stats = sla.named(run.phase(phase)).get(name);
            if (phase == RunPhase.RECOVERING ? sla.tooManyErrors(stats) : sla.check(stats) == Result.BROKEN) {
                return Result.BROKEN;
            }
            samples += stats == null ? 0 : stats.samples();
            errors += stats == null ? 0 : stats.jmeterErrors();
        }
        return samples >= ChaosSla.MIN_ERROR_SAMPLES && ChaosSla.exceeds(errors, samples, sla.maxErrorPercent())
                ? Result.BROKEN : sla.check(sla.named(run.phase(RunPhase.FAULT)).get(name));
    }

    /** Measured on all requests together, because single names have too few samples per interval. */
    private static Optional<Duration> recoveredAfter(ChaosSla sla, RunPhasesSnapshot run, List<Interval> timeline) {
        Optional<PhaseResult> removal = run.phase(RunPhase.RECOVERING);
        if (removal.isEmpty() || run.phases().isEmpty()) {
            return Optional.empty();
        }
        Duration removedAt = Duration.between(run.phases().values().iterator().next().startedAt(),
                removal.get().startedAt());
        List<Interval> after = timeline.stream().filter(i -> i.start().compareTo(removedAt) >= 0).toList();
        int steady = 0;
        for (int i = 0; i < after.size(); i++) {
            Interval interval = after.get(i);
            boolean within = interval.p95Millis() <= sla.p95Millis()
                    && !ChaosSla.exceeds(interval.errors(), interval.samples(), sla.maxErrorPercent());
            if (i > 0 && !interval.continues(after.get(i - 1))) {
                steady = 0;
            }
            steady = within ? steady + 1 : 0;
            if (steady == STEADY_INTERVALS) {
                return Optional.of(after.get(i - STEADY_INTERVALS + 1).start().minus(removedAt));
            }
        }
        return Optional.empty();
    }

    private static Optional<String> loadDrop(RunPhasesSnapshot run) {
        double before = run.phase(RunPhase.BASELINE).map(ChaosVerdict::rate).orElse(0d);
        double during = run.phase(RunPhase.FAULT).map(ChaosVerdict::rate).orElse(0d);
        if (before == 0 || during >= before * LOAD_DROP) {
            return Optional.empty();
        }
        return Optional.of(String.format(Locale.ROOT, "Load dropped from %.1f to %.1f requests/s during the fault, "
                + "so real users may be hit harder than this shows. An Open Model Thread Group keeps the rate "
                + "steady.", before, during));
    }

    private static double rate(PhaseResult phase) {
        return phase.duration().isZero() ? 0 : phase.requests().samples() * 1000.0 / phase.duration().toMillis();
    }

    private static List<String> names(List<Row> rows, java.util.function.Predicate<Row> filter) {
        return rows.stream().filter(filter).map(Row::name).toList();
    }

    static String list(List<String> names) {
        int shown = Math.min(3, names.size());
        String text = String.join(", ", names.subList(0, shown));
        return names.size() > shown ? text + " and " + (names.size() - shown) + " more" : text;
    }

    public static String percent(double value) {
        return (value == Math.rint(value) ? Long.toString((long) value) : String.format(Locale.ROOT, "%.1f", value))
                + "%";
    }

    /** Plain-text report for tickets and chat. */
    public String markdown(ChaosPlan plan) {
        StringBuilder text = new StringBuilder("**Chaos test: ").append(outcome.label()).append("**\n\n")
                .append(reason).append("\n\n- Fault: ").append(settings(plan));
        recoveredAfter.ifPresent(time -> text.append("- ").append(describeRecovery(time)).append("\n"));
        notes.forEach(note -> text.append("- ").append(note).append("\n"));
        if (!rows.isEmpty()) {
            text.append("\n| Name | Baseline | Fault | Recovery | During fault | After fault |\n")
                    .append("|---|---|---|---|---|---|\n");
            for (Row row : rows) {
                text.append("| ").append(row.name().replace("|", "\\|")).append(" | ").append(describe(row.baseline()))
                        .append(" | ").append(describe(row.fault())).append(" | ").append(describe(row.recovery()))
                        .append(" | ").append(describe(row.duringFault())).append(" | ")
                        .append(describe(row.afterFault())).append(" |\n");
            }
        }
        return text.toString();
    }

    /** Fault, target, SLA, pods hit and any cleanup problem, as Markdown list items after "Fault: ". */
    String settings(ChaosPlan plan) {
        StringBuilder text = new StringBuilder(plan.kind().describe()).append(" on ").append(plan.target().selector())
                .append(" in ").append(plan.target().namespace()).append(" (").append(plan.context()).append(")\n")
                .append("- SLA: p95 up to ").append(plan.sla().p95Millis()).append(" ms, errors up to ")
                .append(percent(plan.sla().maxErrorPercent())).append(", ")
                .append(plan.sla().scope().toString().toLowerCase(Locale.ROOT)).append("\n");
        if (!affectedPods.isEmpty()) {
            text.append("- Pods hit: ").append(String.join(", ", new TreeSet<>(affectedPods))).append("\n");
        }
        if (!cleanupProblem.isEmpty()) {
            text.append("- **").append(cleanupProblem).append("**\n");
        }
        return text.toString();
    }

    public static String describe(Stats stats) {
        if (stats == null) {
            return "No samples";
        }
        String latency = stats.percentiles().map(p -> p.p95Millis() + " ms").orElse(stats.samples() + " samples");
        return stats.jmeterErrors() == 0 ? latency : latency + ", " + percent(stats.errorRate() * 100) + " errors";
    }

    public static String describeRecovery(Duration time) {
        return "All requests together were back within the SLA " + (time.toSeconds() == 0 ? "as soon as"
                : time.toSeconds() + " s after") + " the fault was removed";
    }

    public static String describe(Result result) {
        return switch (result) {
            case MET -> "Held";
            case BROKEN -> "Broke";
            case UNKNOWN -> "Not enough data";
        };
    }
}
