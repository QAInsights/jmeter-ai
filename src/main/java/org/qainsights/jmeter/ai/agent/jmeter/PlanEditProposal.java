package org.qainsights.jmeter.ai.agent.jmeter;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Group;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeId;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;

/** A single review session. Only capture and commit access the live plan. */
public final class PlanEditProposal {
    public enum Status { APPLIED, STALE, REVIEW_CHANGED, CLOSED }

    public record CommitResult(Status status, List<Group> applied, Map<NodeId, JMeterTreeNode> survivingNodes) {
        public CommitResult {
            applied = List.copyOf(applied);
            survivingNodes = Map.copyOf(survivingNodes);
        }
    }

    record LivePlan(JMeterTreeModel model, Object owner, String file, Runnable flush, Runnable changed) {
        void apply(Runnable edits) {
            if (owner instanceof GuiPackage gui) {
                gui.beginUndoTransaction();
                try {
                    gui.setDirty(true);
                    edits.run();
                } finally {
                    gui.endUndoTransaction();
                }
            } else {
                edits.run();
            }
        }
    }

    private final EdtExecutor edt;
    private final Supplier<LivePlan> currentPlan;
    private final LivePlan original;
    private final JMeterTreeNode originalRoot;
    private final JMeterTreeModel staged = new JMeterTreeModel(new Object());
    private final Map<JMeterTreeNode, NodeId> liveIds = new IdentityHashMap<>();
    private final Map<JMeterTreeNode, NodeId> stagedIds = new IdentityHashMap<>();
    private final Set<NodeId> relocated = new LinkedHashSet<>();
    private final PlanTreeSnapshot baseline;
    private PlanTreeSnapshot stagedSnapshot;
    private PlanChangeSet review;
    private boolean closed;

    public static PlanEditProposal capture() {
        return capture(EdtExecutor.swing(), () -> {
            GuiPackage gui = GuiPackage.getInstance();
            return gui == null ? null : new LivePlan(gui.getTreeModel(), gui, gui.getTestPlanFile(),
                    () -> {
                        gui.updateCurrentNode();
                        // Keep JMeter tracking edits to the open editor after a programmatic flush.
                        gui.refreshCurrentGui();
                    }, gui::refreshCurrentGui);
        });
    }

    static PlanEditProposal capture(EdtExecutor edt, Supplier<LivePlan> currentPlan) {
        PlanEditProposal[] result = new PlanEditProposal[1];
        edt.run(() -> result[0] = new PlanEditProposal(edt, currentPlan));
        return result[0];
    }

    private PlanEditProposal(EdtExecutor edt, Supplier<LivePlan> currentPlan) {
        this.edt = edt;
        this.currentPlan = currentPlan;
        original = currentPlan.get();
        if (original == null || original.model() == null) {
            throw new IllegalStateException("No test plan is open.");
        }
        original.flush().run();
        originalRoot = root(original.model());
        staged.setRoot(TreeNodeCloner.cloneInto(originalRoot, staged, (live, copy) -> {
            NodeId id = newId();
            liveIds.put(live, id);
            stagedIds.put(copy, id);
        }));
        baseline = new PlanTreeSnapshot(originalRoot, liveIds::get);
        updateReview();
    }

    public ToolResult stage(String tool, Map<String, Object> arguments) {
        ToolResult[] result = new ToolResult[1];
        edt.run(() -> {
            if (closed) {
                result[0] = ToolResult.error("proposal_closed", "This plan proposal is closed.");
                return;
            }
            StagedPlanTools tools = new StagedPlanTools(staged);
            result[0] = tools.execute(tool, arguments);
            if (result[0].isSuccess()) {
                if (tools.movedNode() != null) {
                    relocated.add(stagedIds.get(tools.movedNode()));
                }
                updateReview();
            }
        });
        return result[0];
    }

    public PlanChangeSet review() {
        PlanChangeSet[] result = new PlanChangeSet[1];
        edt.run(() -> result[0] = review);
        return result[0];
    }

    public CommitResult commit(PlanChangeSet reviewed, Set<NodeId> requested) {
        CommitResult[] result = new CommitResult[1];
        Set<NodeId> selection = Set.copyOf(requested);
        edt.run(() -> result[0] = commitOnEdt(reviewed, selection));
        return result[0];
    }

    private CommitResult commitOnEdt(PlanChangeSet reviewed, Set<NodeId> requested) {
        if (closed) {
            return refused(Status.CLOSED);
        }
        if (reviewed != review) {
            return refused(Status.REVIEW_CHANGED);
        }
        LivePlan live = currentPlan.get();
        if (live == null || live.model() != original.model() || live.owner() != original.owner()
                || !Objects.equals(live.file(), original.file()) || root(live.model()) != originalRoot) {
            return refused(Status.STALE);
        }
        live.flush().run();
        if (!baseline.matches(new PlanTreeSnapshot(root(live.model()), liveIds::get))) {
            return refused(Status.STALE);
        }
        List<Group> selected = PlanProposalChanges.selected(review, requested);
        closed = true;
        if (selected.isEmpty()) {
            return new CommitResult(Status.APPLIED, List.of(), Map.of());
        }
        Map<NodeId, JMeterTreeNode> nodes = new LinkedHashMap<>();
        liveIds.forEach((node, id) -> nodes.put(id, node));
        Set<NodeId> rejectedMoves = PlanProposalChanges.rejectedMoves(review, selected);
        CommitResult[] result = new CommitResult[1];
        live.apply(() -> result[0] = PlanProposalCommit.apply(live.model(), selected, stagedSnapshot, nodes,
                rejectedMoves));
        live.changed().run();
        return result[0];
    }

    private void updateReview() {
        Set<JMeterTreeNode> present = Collections.newSetFromMap(new IdentityHashMap<>());
        stagedSnapshot = new PlanTreeSnapshot(root(staged), node -> {
            present.add(node);
            return stagedIds.computeIfAbsent(node, key -> newId());
        });
        stagedIds.keySet().retainAll(present);
        review = PlanProposalChanges.between(baseline, stagedSnapshot, relocated);
    }

    private static JMeterTreeNode root(JMeterTreeModel model) {
        return (JMeterTreeNode) model.getRoot();
    }

    private static NodeId newId() {
        return new NodeId(UUID.randomUUID());
    }

    private static CommitResult refused(Status status) {
        return new CommitResult(status, List.of(), Map.of());
    }
}
