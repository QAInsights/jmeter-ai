package org.qainsights.jmeter.ai.chaos;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import org.qainsights.jmeter.ai.chaos.ChaosSla.Result;
import org.qainsights.jmeter.ai.chaos.ChaosTest.Step;
import org.qainsights.jmeter.ai.chaos.ChaosVerdict.Outcome;
import org.qainsights.jmeter.ai.chaos.ChaosVerdict.Row;
import org.qainsights.jmeter.ai.smoke.RunPhase;

/** What a search over several fault levels found. The last step is the only one that may not have passed. */
public record BreakingPoint(ChaosLevels levels, List<Step> steps) {

    /** One name across all levels tried; {@code cells} has one entry per step. */
    public record Line(String name, String breaksAt, boolean broke, String baseline, List<Cell> cells) {
    }

    public record Cell(String text, boolean broke) {
    }

    public BreakingPoint {
        steps = List.copyOf(steps);
    }

    private Step last() {
        return steps.get(steps.size() - 1);
    }

    /** The outcome of the last level: {@link Outcome#FAILED} means the breaking point was found. */
    public Outcome outcome() {
        return last().verdict().outcome();
    }

    private Optional<String> held() {
        return steps.stream().filter(step -> step.verdict().outcome() == Outcome.PASSED)
                .reduce((first, second) -> second).map(step -> step.plan().kind().level());
    }

    public String title() {
        String level = last().plan().kind().level();
        return switch (outcome()) {
            case FAILED -> "Breaks at " + level;
            case PASSED -> "Held up to " + level;
            case INCONCLUSIVE -> Outcome.INCONCLUSIVE.label();
        };
    }

    public String summary() {
        String level = last().plan().kind().level();
        return switch (outcome()) {
            case FAILED -> held().map(held -> "The SLA held at " + held + " and broke at " + level + ".")
                    .orElse("The SLA broke at the first level, " + level + ". Start lower to find where it holds.")
                    + " " + last().verdict().reason();
            case PASSED -> "The SLA held at every level. The breaking point, if there is one, is above " + level + ".";
            case INCONCLUSIVE -> (last().run().phase(RunPhase.INJECTING).isEmpty()
                    ? "No level was tried. "
                    : held().map(held -> "The SLA held up to " + held + ". ").orElse("") + "No answer for " + level + ". ")
                    + last().verdict().reason();
        };
    }

    public List<Line> lines() {
        TreeSet<String> names = new TreeSet<>();
        steps.forEach(step -> step.verdict().rows().forEach(row -> names.add(row.name())));
        return names.stream().map(this::line).toList();
    }

    private Line line(String name) {
        List<Optional<Row>> rows = steps.stream().map(step -> step.verdict().rows().stream()
                .filter(row -> row.name().equals(name)).findFirst()).toList();
        String breaksAt = null;
        for (int i = 0; i < rows.size() && breaksAt == null; i++) {
            if (rows.get(i).filter(BreakingPoint::broke).isPresent()) {
                breaksAt = steps.get(i).plan().kind().level();
            }
        }
        boolean held = rows.stream().allMatch(row -> row.isPresent() && row.get().duringFault() == Result.MET
                && row.get().afterFault() == Result.MET);
        String baseline = ChaosVerdict.describe(rows.stream().flatMap(Optional::stream).map(Row::baseline)
                .filter(Objects::nonNull).findFirst().orElse(null));
        return new Line(name, breaksAt != null ? breaksAt : ChaosVerdict.describe(held ? Result.MET : Result.UNKNOWN),
                breaksAt != null, baseline, rows.stream().map(row -> new Cell(
                        ChaosVerdict.describe(row.map(Row::fault).orElse(null)),
                        row.filter(BreakingPoint::broke).isPresent())).toList());
    }

    private static boolean broke(Row row) {
        return row.duringFault() == Result.BROKEN || row.afterFault() == Result.BROKEN;
    }

    /** Report for tickets and chat. */
    public String markdown() {
        ChaosPlan plan = levels.first();
        ChaosVerdict verdict = last().verdict();
        StringBuilder text = new StringBuilder("**Breaking point: ").append(title()).append("**\n\n")
                .append(summary()).append("\n\n- Levels planned: ").append(levels.describe()).append("\n- Weakest fault: ")
                .append(verdict.settings(plan));
        verdict.notes().forEach(note -> text.append("- At ").append(last().plan().kind().level()).append(": ")
                .append(note).append("\n"));
        text.append("\np95 in the baseline and at each fault level:\n\n| Name | Breaks at | Baseline |");
        steps.forEach(step -> text.append(" ").append(step.plan().kind().level()).append(" |"));
        text.append("\n|---|---|---|").append("---|".repeat(steps.size())).append("\n");
        for (Line line : lines()) {
            text.append("| ").append(line.name().replace("|", "\\|")).append(" | ").append(line.breaksAt()).append(" | ")
                    .append(line.baseline()).append(" |");
            line.cells().forEach(cell -> text.append(" ").append(cell.broke() ? "**" + cell.text() + "**" : cell.text())
                    .append(" |"));
            text.append("\n");
        }
        return text.toString();
    }
}
