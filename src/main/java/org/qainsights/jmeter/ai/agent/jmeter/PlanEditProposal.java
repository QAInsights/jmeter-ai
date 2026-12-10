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
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.java.sampler.JavaSampler;
import org.apache.jmeter.testelement.TestPlan;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Group;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Kind;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeId;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;

/** A single review session. Only capture and commit access the live plan. */
public final class PlanEditProposal {
    record StagedCall(ToolResult result, PlanChangeSet changes) { }

    public enum Status { APPLIED, STALE, REVIEW_CHANGED, CLOSED, CANCELLED, INVALID_JAVA_CLIENT }

    public record CommitResult(Status status, List<Group> applied, Map<NodeId, JMeterTreeNode> survivingNodes,
                               String message) {
        public CommitResult(Status status, List<Group> applied, Map<NodeId, JMeterTreeNode> survivingNodes) {
            this(status, applied, survivingNodes, null);
        }
        public CommitResult {
            applied = List.copyOf(applied);
            survivingNodes = Collections.unmodifiableMap(new LinkedHashMap<>(survivingNodes));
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
    private final Set<JavaSampler> pendingClients = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<JMeterTreeNode, NodeId> liveIds = new IdentityHashMap<>();
    private final Map<JMeterTreeNode, NodeId> stagedIds = new IdentityHashMap<>();
    private final Set<NodeId> relocated = new LinkedHashSet<>();
    private final PlanTreeSnapshot baseline;
    private PlanTreeSnapshot stagedSnapshot;
    private PlanChangeSet review;
    private boolean closed;
    private PlanTreeSnapshot committed;
    private Map<NodeId, JMeterTreeNode> committedNodes;
    private Set<NodeId> committedMoves;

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
        return stageCall(tool, arguments).result();
    }

    StagedCall stageCall(String tool, Map<String, Object> arguments) {
        StagedCall[] result = new StagedCall[1];
        edt.run(() -> {
            if (closed) {
                result[0] = new StagedCall(ToolResult.error("proposal_closed", "This plan proposal is closed."),
                        new PlanChangeSet(List.of()));
                return;
            }
            PlanTreeSnapshot previous = stagedSnapshot;
            StagedPlanTools tools = new StagedPlanTools(staged, pendingClients);
            ToolResult outcome = tools.execute(tool, arguments);
            PlanChangeSet delta = new PlanChangeSet(List.of());
            if (outcome.isSuccess() && !StagedPlanTools.reads(tool)) {
                NodeId moved = stagedIds.get(tools.movedNode());
                if (moved != null) {
                    relocated.add(moved);
                }
                updateReview();
                delta = PlanProposalChanges.between(previous, stagedSnapshot,
                        moved == null ? Set.of() : Set.of(moved));
            }
            result[0] = new StagedCall(outcome, delta);
        });
        return result[0];
    }

    public PlanChangeSet review() {
        PlanChangeSet[] result = new PlanChangeSet[1];
        edt.run(() -> result[0] = review);
        return result[0];
    }

    public CommitResult commit(PlanChangeSet reviewed, Set<NodeId> requested) {
        return commit(reviewed, requested, () -> false);
    }

    CommitResult commit(PlanChangeSet reviewed, Set<NodeId> requested, BooleanSupplier stopped) {
        CommitResult[] result = new CommitResult[1];
        Set<NodeId> selection = Set.copyOf(requested);
        edt.run(() -> result[0] = commitOnEdt(reviewed, selection, stopped));
        return result[0];
    }

    public boolean isCurrent() {
        boolean[] current = new boolean[1];
        edt.run(() -> {
            LivePlan live = sameLivePlan(true);
            current[0] = !closed && live != null && matchesBaseline(live);
        });
        return current[0];
    }

    public boolean undo() {
        boolean[] undone = new boolean[1];
        edt.run(() -> {
            LivePlan live = sameLivePlan(false);
            if (live == null || committed == null) {
                return;
            }
            live.flush().run();
            if (!committed.matches(snapshot(live, committedNodes))) {
                return;
            }
            PlanChangeSet inverse = PlanProposalChanges.between(committed, baseline, committedMoves);
            live.apply(() -> PlanProposalCommit.apply(live.model(), inverse.groups(), baseline, committedNodes,
                    Set.of(), Map.of()));
            committed = null;
            committedNodes = null;
            committedMoves = null;
            live.changed().run();
            undone[0] = true;
        });
        return undone[0];
    }

    private CommitResult commitOnEdt(PlanChangeSet reviewed, Set<NodeId> requested, BooleanSupplier stopped) {
        if (closed) {
            return refused(Status.CLOSED);
        }
        if (reviewed != review) {
            return refused(Status.REVIEW_CHANGED);
        }
        if (stopped.getAsBoolean()) {
            return refused(Status.CANCELLED);
        }
        LivePlan live = currentLivePlan();
        if (live == null) {
            return refused(Status.STALE);
        }
        if (stopped.getAsBoolean()) {
            return refused(Status.CANCELLED);
        }
        List<Group> selected = review.selected(requested);
        closed = true;
        if (selected.isEmpty()) {
            return new CommitResult(Status.APPLIED, List.of(), Map.of());
        }
        Map<NodeId, JMeterTreeNode> nodes = new LinkedHashMap<>();
        liveIds.forEach((node, id) -> nodes.put(id, node));
        Set<NodeId> rejectedMoves = PlanProposalChanges.rejectedMoves(review, selected);
        Map<NodeId, JavaSampler> configuredClients;
        try {
            configuredClients = configureApprovedClients(selected);
        } catch (JavaSamplerClients.InvalidClientException e) {
            return new CommitResult(Status.INVALID_JAVA_CLIENT, List.of(), Map.of(), e.getMessage());
        }
        CommitResult[] result = new CommitResult[1];
        live.apply(() -> result[0] = PlanProposalCommit.apply(live.model(), selected, stagedSnapshot, nodes,
                rejectedMoves, configuredClients));
        live.changed().run();
        committed = snapshot(live, nodes);
        committedNodes = nodes;
        committedMoves = new LinkedHashSet<>();
        selected.stream().flatMap(group -> group.nodes().stream())
                .filter(node -> node.kinds().contains(PlanChangeSet.Kind.MOVED))
                .forEach(node -> committedMoves.add(node.id()));
        return result[0];
    }

    private Map<NodeId, JavaSampler> configureApprovedClients(List<Group> selected) {
        Set<NodeId> classpathEdits = new LinkedHashSet<>();
        selected.stream().flatMap(group -> group.nodes().stream())
                .filter(change -> change.properties().stream()
                        .anyMatch(property -> JavaSamplerClients.TEST_PLAN_CLASSPATH.equals(property.name())))
                .forEach(change -> classpathEdits.add(change.id()));
        Map<NodeId, JavaSampler> configured = new LinkedHashMap<>();
        stagedIds.forEach((node, id) -> {
            if (node.getTestElement() instanceof JavaSampler sampler && pendingClients.contains(sampler)) {
                boolean approved = selected.stream().flatMap(group -> group.nodes().stream())
                        .anyMatch(change -> id.equals(change.id()) && (change.kinds().contains(Kind.ADDED)
                                || change.properties().stream().anyMatch(p -> JavaSampler.CLASSNAME.equals(p.name()))));
                if (!approved) {
                    return;
                }
                String[] paths = new String[0];
                for (NodeId parent = stagedSnapshot.nodes.get(id).position().parent(); parent != null;
                        parent = stagedSnapshot.nodes.get(parent).position().parent()) {
                    var candidate = stagedSnapshot.nodes.get(parent);
                    if (candidate.element() instanceof TestPlan plan) {
                        var old = baseline.nodes.get(parent);
                        paths = (old == null || classpathEdits.contains(parent)
                                ? plan : (TestPlan) old.element()).getTestPlanClasspathArray();
                        break;
                    }
                }
                JavaSampler copy = (JavaSampler) sampler.clone();
                JavaSamplerClients.configure(copy, copy.getClassname(), paths);
                configured.put(id, copy);
            }
        });
        return configured;
    }

    private LivePlan currentLivePlan() {
        LivePlan live = sameLivePlan(true);
        if (live == null) {
            return null;
        }
        live.flush().run();
        return matchesBaseline(live) ? live : null;
    }

    private boolean matchesBaseline(LivePlan live) {
        return baseline.matches(new PlanTreeSnapshot(root(live.model()), liveIds::get));
    }

    private LivePlan sameLivePlan(boolean requireOriginalFile) {
        LivePlan live = currentPlan.get();
        if (live == null || live.model() != original.model() || live.owner() != original.owner()
                || (requireOriginalFile && !Objects.equals(live.file(), original.file()))
                || root(live.model()) != originalRoot) {
            return null;
        }
        return live;
    }

    private static PlanTreeSnapshot snapshot(LivePlan live, Map<NodeId, JMeterTreeNode> nodes) {
        Map<JMeterTreeNode, NodeId> ids = new IdentityHashMap<>();
        nodes.forEach((id, node) -> ids.put(node, id));
        return new PlanTreeSnapshot(root(live.model()), ids::get);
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
