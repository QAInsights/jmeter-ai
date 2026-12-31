package org.qainsights.jmeter.ai.agent.jmeter;

import java.util.ArrayList;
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
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeChange;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeId;
import org.qainsights.jmeter.ai.agent.loop.AssistantTurn.ToolCall;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.handlers.DeleteElementHandler;

/** A single review session. Only capture and commit access the live plan. */
public final class PlanEditProposal {
    record StagedCall(ToolResult result, PlanChangeSet changes, NodeId alreadyRemovedNode) {
        StagedCall(ToolResult result, PlanChangeSet changes) {
            this(result, changes, null);
        }
    }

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

    public record LivePlan(JMeterTreeModel model, Object owner, String file, Runnable flush, Runnable changed) {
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
    private final Map<JavaSampler, List<String>> pendingClients = new IdentityHashMap<>();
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

    public static PlanEditProposal capture(EdtExecutor edt, Supplier<LivePlan> currentPlan) {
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
        return stageCall(tool, arguments, null);
    }

    private StagedCall stageCall(String tool, Map<String, Object> arguments, JMeterTreeNode resolvedDeleteTarget) {
        StagedCall[] result = new StagedCall[1];
        edt.run(() -> {
            if (closed) {
                result[0] = new StagedCall(ToolResult.error("proposal_closed", "This plan proposal is closed."),
                        new PlanChangeSet(List.of()));
                return;
            }
            PlanTreeSnapshot previous = stagedSnapshot;
            StagedPlanTools tools = new StagedPlanTools(staged, pendingClients);
            ToolResult outcome = resolvedDeleteTarget != null
                    ? tools.deleteNode(resolvedDeleteTarget, arguments)
                    : tools.execute(tool, arguments);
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

    List<StagedCall> stageDeletes(List<ToolCall> calls, BooleanSupplier stopped) {
        List<StagedCall> results = new ArrayList<>();
        edt.run(() -> {
            ElementIdResolver ids = new ElementIdResolver();
            JMeterTreeNode proposalRoot = root(staged);
            var targets = calls.stream().map(call -> call.getArguments().get("element_id"))
                    .map(id -> id instanceof String text && !text.isBlank() ? ids.resolve(proposalRoot, text) : null)
                    .toList();
            var targetIds = targets.stream()
                    .map(target -> target == null ? null : stagedIds.get(target))
                    .toList();
            for (int i = 0; i < calls.size() && !stopped.getAsBoolean(); i++) {
                Map<String, Object> arguments = calls.get(i).getArguments();
                JMeterTreeNode target = targets.get(i);
                if (!closed && target == null
                        && arguments.get("element_id") instanceof String elementId && !elementId.isBlank()) {
                    results.add(new StagedCall(DeleteElementHandler.elementNotFound(elementId),
                            new PlanChangeSet(List.of())));
                    continue;
                }
                if (target != null && !closed) {
                    if (target.getRoot() != proposalRoot) {
                        String reason = target.getParent() == null ? "" : " with its ancestor";
                        ToolResult removed = ToolResult.ok("'" + arguments.get("element_id")
                                + "' was already removed from the proposal" + reason + ".");
                        results.add(new StagedCall(removed, new PlanChangeSet(List.of()), targetIds.get(i)));
                        continue;
                    }
                    results.add(stageCall(DeleteElementHandler.DELETE_ELEMENT, arguments, target));
                    continue;
                }
                results.add(stageCall(DeleteElementHandler.DELETE_ELEMENT, arguments));
            }
        });
        return results;
    }

    public PlanChangeSet review() {
        PlanChangeSet[] result = new PlanChangeSet[1];
        edt.run(() -> result[0] = review);
        return result[0];
    }

    public PlanPreview preview() {
        PlanPreview[] result = new PlanPreview[1];
        edt.run(() -> {
            if (closed || review == null || review.groups().isEmpty()) {
                return;
            }
            Map<NodeId, JMeterTreeNode> nodes = new LinkedHashMap<>();
            liveIds.forEach((node, id) -> nodes.put(id, node));
            result[0] = new PlanPreview(review, nodes);
        });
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
        String classpathError = classpathRemovalError(selected);
        if (classpathError != null) {
            return new CommitResult(Status.INVALID_JAVA_CLIENT, List.of(), Map.of(), classpathError);
        }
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

    private String classpathRemovalError(List<Group> selected) {
        Map<NodeId, NodeChange> approved = new LinkedHashMap<>();
        selected.forEach(group -> group.nodes().forEach(change -> approved.put(change.id(), change)));
        for (var change : approved.values()) {
            if (!changesClasspath(change) || !change.kinds().contains(Kind.CHANGED)
                    || !(baseline.nodes.get(change.id()).element() instanceof TestPlan oldPlan)
                    || !(stagedSnapshot.nodes.get(change.id()).element() instanceof TestPlan newPlan)) {
                continue;
            }
            for (var entry : baseline.nodes.entrySet()) {
                if (!(entry.getValue().element() instanceof JavaSampler original)
                        || !change.id().equals(testPlanAncestor(baseline, entry.getKey()))) {
                    continue;
                }
                NodeChange samplerEdit = approved.get(entry.getKey());
                if (samplerEdit != null && samplerEdit.kinds().contains(Kind.REMOVED)) {
                    continue;
                }
                String name = samplerEdit != null && changesClassname(samplerEdit)
                        ? ((JavaSampler) stagedSnapshot.nodes.get(entry.getKey()).element()).getClassname()
                        : original.getClassname();
                if (JavaSamplerClients.loadable(original.getClassname(), oldPlan)
                        && !JavaSamplerClients.loadable(name, newPlan)) {
                    return "The selected Test Plan classpath would leave Java Request '" + original.getName()
                            + "' unable to load '" + name + "'. Keep the required JAR or also approve changing "
                            + "or removing the sampler.";
                }
            }
        }
        return null;
    }

    private static NodeId testPlanAncestor(PlanTreeSnapshot snapshot, NodeId id) {
        for (NodeId parent = snapshot.nodes.get(id).position().parent(); parent != null;
                parent = snapshot.nodes.get(parent).position().parent()) {
            if (snapshot.nodes.get(parent).element() instanceof TestPlan) {
                return parent;
            }
        }
        return null;
    }

    private static boolean changesClasspath(NodeChange change) {
        return change.properties().stream().anyMatch(p -> JavaSamplerClients.TEST_PLAN_CLASSPATH.equals(p.name()));
    }

    private static boolean changesClassname(NodeChange change) {
        return change.properties().stream().anyMatch(p -> JavaSampler.CLASSNAME.equals(p.name()));
    }

    private Map<NodeId, JavaSampler> configureApprovedClients(List<Group> selected) {
        Set<NodeId> classpathEdits = new LinkedHashSet<>();
        selected.stream().flatMap(group -> group.nodes().stream())
                .filter(PlanEditProposal::changesClasspath)
                .forEach(change -> classpathEdits.add(change.id()));
        Map<NodeId, JavaSampler> configured = new LinkedHashMap<>();
        for (Group group : selected) {
            for (NodeChange change : group.nodes()) {
                if (change.deferredJavaClients().isEmpty()) {
                    continue;
                }
                NodeId id = change.id();
                String[] paths = new String[0];
                NodeId parent = testPlanAncestor(stagedSnapshot, id);
                if (parent != null) {
                    var snapshot = !baseline.nodes.containsKey(parent) || classpathEdits.contains(parent)
                            ? stagedSnapshot : baseline;
                    paths = ((TestPlan) snapshot.nodes.get(parent).element()).getTestPlanClasspathArray();
                }
                JavaSampler copy = (JavaSampler) stagedSnapshot.nodes.get(id).element().clone();
                List<String> clients = change.deferredJavaClients();
                int last = clients.size() - 1;
                for (int i = 0; i < last; i++) {
                    String name = clients.get(i);
                    if (JavaSamplerClients.loadable(name, paths)) {
                        JavaSamplerClients.configure(copy, name, paths);
                    }
                }
                JavaSamplerClients.configure(copy, clients.get(last), paths);
                configured.put(id, copy);
            }
        }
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
        Map<NodeId, List<String>> deferredJavaClients = new LinkedHashMap<>();
        stagedIds.forEach((node, id) -> {
            if (node.getTestElement() instanceof JavaSampler sampler && pendingClients.containsKey(sampler)) {
                var old = baseline.nodes.get(id);
                if (old == null || !sampler.getClassname().equals(((JavaSampler) old.element()).getClassname())) {
                    deferredJavaClients.put(id, pendingClients.get(sampler));
                }
            }
        });
        review = PlanProposalChanges.between(baseline, stagedSnapshot, relocated, deferredJavaClients);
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
