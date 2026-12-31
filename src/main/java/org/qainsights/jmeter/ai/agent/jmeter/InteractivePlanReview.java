package org.qainsights.jmeter.ai.agent.jmeter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.apache.jmeter.testelement.property.TestElementProperty;
import org.qainsights.jmeter.ai.agent.AgentReviewMode;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Group;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Kind;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeId;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.PropertyChange;
import org.qainsights.jmeter.ai.agent.loop.AssistantTurn.ToolCall;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.handlers.DeleteElementHandler;

/** Per-run approval state; only the interactive agent supplies a reviewer. */
public final class InteractivePlanReview {
    public record Decision(Set<NodeId> selected, boolean acceptForRun, boolean stale) {
        public Decision {
            selected = Set.copyOf(selected);
        }

        public Decision(Set<NodeId> selected, boolean acceptForRun) {
            this(selected, acceptForRun, false);
        }

        public static Decision stalePlan() {
            return new Decision(Set.of(), false, true);
        }
    }

    public interface Reviewer {
        Decision decide(PlanEditProposal proposal, PlanChangeSet changes, BooleanSupplier stopped);

        void completed(PlanEditProposal.CommitResult result);
    }

    private final AgentReviewMode mode;
    private final Reviewer reviewer;
    private final Supplier<PlanEditProposal> capture;
    private final Consumer<PlanEditProposal.CommitResult> onApplied;
    private boolean acceptForRun;
    private boolean appliedWithoutReview;
    private int appliedGroups;

    public InteractivePlanReview(AgentReviewMode mode, Reviewer reviewer,
                                 Consumer<PlanEditProposal.CommitResult> onApplied) {
        this(mode, reviewer, PlanEditProposal::capture, onApplied);
    }

    InteractivePlanReview(AgentReviewMode mode, Reviewer reviewer, Supplier<PlanEditProposal> capture) {
        this(mode, reviewer, capture, ignored -> { });
    }

    public InteractivePlanReview(AgentReviewMode mode, Reviewer reviewer, Supplier<PlanEditProposal> capture,
                                 Consumer<PlanEditProposal.CommitResult> onApplied) {
        this.mode = mode;
        this.reviewer = reviewer;
        this.capture = capture;
        this.onApplied = onApplied;
    }

    public AgentReviewMode mode() {
        return mode;
    }

    public int appliedGroups() {
        return appliedGroups;
    }

    public boolean appliedWithoutReview() {
        return appliedWithoutReview;
    }

    public static boolean stages(String toolName) {
        return StagedPlanTools.support(toolName) != StagedPlanTools.Support.NONE;
    }

    public static boolean readsProposal(String toolName) {
        return StagedPlanTools.reads(toolName);
    }

    public boolean joins(String firstTool, String nextTool) {
        return StagedPlanTools.reads(nextTool) || (stages(nextTool)
                && prompts(firstTool) == prompts(nextTool));
    }

    private boolean prompts(String toolName) {
        return !acceptForRun && mode != AgentReviewMode.FULL_AUTO
                && (mode == AgentReviewMode.REVIEW || StagedPlanTools.support(toolName)
                        == StagedPlanTools.Support.STRUCTURAL);
    }

    public ToolResult execute(String toolName, Map<String, Object> arguments, BooleanSupplier stopped) {
        return execute(List.of(new ToolCall("", toolName, arguments)), stopped).get(0);
    }

    public List<ToolResult> execute(List<ToolCall> calls, BooleanSupplier stopped) {
        if (stopped.getAsBoolean()) {
            return repeat(calls, cancelled());
        }
        PlanEditProposal proposal = capture.get();
        List<PlanEditProposal.StagedCall> staged = new ArrayList<>();
        for (int i = 0; i < calls.size();) {
            if (stopped.getAsBoolean()) {
                return repeat(calls, cancelled());
            }
            ToolCall call = calls.get(i);
            int end = i + 1;
            if (DeleteElementHandler.DELETE_ELEMENT.equals(call.getName())) {
                while (end < calls.size() && DeleteElementHandler.DELETE_ELEMENT.equals(calls.get(end).getName())) {
                    end++;
                }
            }
            if (end == i + 1) {
                staged.add(proposal.stageCall(call.getName(), call.getArguments()));
            } else {
                staged.addAll(proposal.stageDeletes(calls.subList(i, end), stopped));
                if (staged.size() != end) {
                    return repeat(calls, cancelled());
                }
            }
            i = end;
        }
        PlanChangeSet changes = proposal.review();
        if (changes.groups().isEmpty()) {
            return outcomes(calls, staged, changes, List.of(), null);
        }
        boolean prompts = prompts(calls.get(0).getName());
        if (prompts && reviewer == null) {
            return repeat(calls, ToolResult.error("review_unavailable", "Plan review is unavailable. Nothing applied."));
        }
        Decision decision = prompts ? reviewer.decide(proposal, changes, stopped)
                : new Decision(changes.groups().stream().map(Group::id).collect(Collectors.toSet()), false);
        if (stopped.getAsBoolean()) {
            if (prompts) {
                reviewer.completed(new PlanEditProposal.CommitResult(PlanEditProposal.Status.CANCELLED,
                        java.util.List.of(), Map.of()));
            }
            return repeat(calls, cancelled());
        }
        if (decision != null && decision.stale()) {
            return outcomes(calls, staged, changes, List.of(), stale());
        }
        if (decision == null || decision.selected().isEmpty()) {
            return outcomes(calls, staged, changes, List.of(), declined());
        }
        PlanEditProposal.CommitResult result = proposal.commit(changes, decision.selected(), stopped);
        if (prompts) {
            reviewer.completed(result);
        }
        if (result.status() == PlanEditProposal.Status.CANCELLED) {
            return repeat(calls, cancelled());
        }
        if (result.status() == PlanEditProposal.Status.INVALID_JAVA_CLIENT) {
            return outcomes(calls, staged, changes, List.of(),
                    ToolResult.error("invalid_classname", result.message()));
        }
        if (result.status() != PlanEditProposal.Status.APPLIED) {
            return outcomes(calls, staged, changes, List.of(), stale());
        }
        appliedGroups += result.applied().size();
        appliedWithoutReview |= !prompts && !result.applied().isEmpty();
        if (!result.survivingNodes().isEmpty()) {
            onApplied.accept(result);
        }
        acceptForRun |= decision.acceptForRun() && result.applied().size() == changes.groups().size();
        return outcomes(calls, staged, changes, result.applied(), null);
    }

    private static List<ToolResult> repeat(List<ToolCall> calls, ToolResult result) {
        return calls.stream().map(call -> result).toList();
    }

    private static List<ToolResult> outcomes(List<ToolCall> calls, List<PlanEditProposal.StagedCall> staged,
                                             PlanChangeSet changes, List<Group> applied, ToolResult refusal) {
        Set<NodeId> appliedIds = applied.stream().map(Group::id).collect(Collectors.toSet());
        Set<NodeId> removedNodes = changes.groups().stream()
                .flatMap(group -> group.nodes().stream())
                .filter(node -> node.kinds().contains(Kind.REMOVED))
                .map(PlanChangeSet.NodeChange::id)
                .collect(Collectors.toSet());
        Set<NodeId> appliedRemovedNodes = applied.stream()
                .flatMap(group -> group.nodes().stream())
                .filter(node -> node.kinds().contains(Kind.REMOVED))
                .map(PlanChangeSet.NodeChange::id)
                .collect(Collectors.toSet());
        String summary = "Applied " + applied.size() + " of " + changes.groups().size() + " changes."
                + "\nApplied: " + describe(changes, appliedIds, true)
                + "\nNot applied: " + describe(changes, appliedIds, false);
        Map<Effect, Integer> lastWriter = new LinkedHashMap<>();
        for (int i = 0; i < staged.size(); i++) {
            for (Group group : staged.get(i).changes().groups()) {
                for (Effect effect : effects(group).keySet()) {
                    lastWriter.put(effect, i);
                }
            }
        }
        List<Map<String, Boolean>> perCall = new ArrayList<>();
        calls.forEach(ignored -> perCall.add(new LinkedHashMap<>()));
        for (Group group : changes.groups()) {
            effects(group).forEach((effect, description) -> {
                Integer writer = lastWriter.get(effect);
                if (writer != null) {
                    perCall.get(writer).put(description, appliedIds.contains(group.id()));
                }
            });
        }
        List<ToolResult> results = new ArrayList<>();
        for (int i = 0; i < calls.size(); i++) {
            var step = staged.get(i);
            if (!step.result().isSuccess()) {
                results.add(step.result());
            } else if (StagedPlanTools.reads(calls.get(i).getName())) {
                results.add(ToolResult.ok("Read from the proposal at this step, not necessarily the live plan."
                        + "\n" + summary + "\nRead the live plan before using these IDs in future calls.\n"
                        + step.result().getData()));
            } else if (refusal != null) {
                results.add(refusal);
            } else if (step.alreadyRemovedNode() != null) {
                if (!removedNodes.contains(step.alreadyRemovedNode())
                        || appliedRemovedNodes.contains(step.alreadyRemovedNode())) {
                    results.add(ToolResult.ok(step.result().getData() + "\n" + summary));
                } else {
                    String details = "The removal for '" + calls.get(i).getArguments().get("element_id")
                            + "' was not applied.\n" + summary
                            + "\nDo not retry unapproved changes. Read the live tree for current IDs.";
                    results.add(ToolResult.error("declined_by_user", details));
                }
            } else if (perCall.get(i).isEmpty()) {
                results.add(ToolResult.ok("This call left no test plan changes to apply. A later call may have superseded it."));
            } else if (calls.size() == 1 && applied.size() == changes.groups().size()) {
                results.add(step.result());
            } else {
                var effects = perCall.get(i);
                String details = "This call applied: " + describeEffects(effects, true)
                        + "\nThis call did not apply: " + describeEffects(effects, false)
                        + "\n" + summary + "\nDo not retry unapproved changes. Read the live tree for current IDs.";
                results.add(effects.containsValue(true) ? ToolResult.ok(details)
                        : ToolResult.error("declined_by_user", details));
            }
        }
        return results;
    }

    private record Effect(NodeId node, Kind kind, List<String> property) { }

    private static Map<Effect, String> effects(Group group) {
        Map<Effect, String> effects = new LinkedHashMap<>();
        for (var node : group.nodes()) {
            var path = node.afterPath().isEmpty() ? node.beforePath() : node.afterPath();
            String label = path.stream().map(PlanChangeSet.PathEntry::name).collect(Collectors.joining(" / "));
            node.kinds().stream().filter(kind -> kind != Kind.CHANGED)
                    .forEach(kind -> effects.put(new Effect(node.id(), kind, null), kind + " " + label));
            node.properties().forEach(property -> propertyEffects(effects, node.id(), label, List.of(), property));
        }
        return effects;
    }

    private static void propertyEffects(Map<Effect, String> effects, NodeId node, String label,
                                        List<String> parent, PropertyChange property) {
        List<String> path = new ArrayList<>(parent);
        path.add(property.name());
        var before = property.before();
        var after = property.after();
        var beforeElement = before instanceof TestElementProperty nested ? nested.getElement() : null;
        var afterElement = after instanceof TestElementProperty nested ? nested.getElement() : null;
        if (beforeElement != null && afterElement != null && beforeElement.getClass() == afterElement.getClass()
                || before == null && afterElement != null || after == null && beforeElement != null) {
            var nested = PlanTreeSnapshot.diffProperties(
                    beforeElement == null ? Map.of() : PlanTreeSnapshot.properties(beforeElement),
                    afterElement == null ? Map.of() : PlanTreeSnapshot.properties(afterElement));
            if (!nested.isEmpty()) {
                nested.forEach(child -> propertyEffects(effects, node, label, path, child));
                return;
            }
        }
        effects.put(new Effect(node, Kind.CHANGED, List.copyOf(path)), label + ": " + String.join(" / ", path));
    }

    private static String describeEffects(Map<String, Boolean> effects, boolean applied) {
        String result = effects.entrySet().stream().filter(entry -> entry.getValue() == applied)
                .map(Map.Entry::getKey).collect(Collectors.joining(", "));
        return result.isEmpty() ? "none" : result;
    }

    private static ToolResult declined() {
        return ToolResult.error("declined_by_user",
                "The user rejected the proposed test plan changes for this call. Nothing applied. Do not retry automatically.");
    }

    private static String describe(PlanChangeSet changes, Set<NodeId> appliedIds, boolean applied) {
        String summary = changes.groups().stream().filter(group -> appliedIds.contains(group.id()) == applied)
                .flatMap(group -> group.nodes().stream())
                .map(node -> node.kinds() + " " + node.name()).collect(Collectors.joining(", "));
        return summary.isEmpty() ? "none" : summary;
    }

    private static ToolResult cancelled() {
        return ToolResult.error("cancelled", "Tool execution was stopped.");
    }

    private static ToolResult stale() {
        return ToolResult.error("stale_plan",
                "The test plan changed during review. Nothing applied. Read the current plan before proposing again.");
    }
}
