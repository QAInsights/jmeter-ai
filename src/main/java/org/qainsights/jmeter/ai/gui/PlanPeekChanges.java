package org.qainsights.jmeter.ai.gui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;

import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestPlan;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Kind;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeChange;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeId;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.PathEntry;
import org.qainsights.jmeter.ai.agent.jmeter.PlanPreview;

/** Overlays a pending plan review on the live tree so proposed changes show in their final position. */
public final class PlanPeekChanges {
    private static final Logger log = LoggerFactory.getLogger(PlanPeekChanges.class);

    private PlanPeekChanges() {
    }

    public static DefaultTreeModel build(JMeterTreeNode liveRoot, PlanPreview preview) {
        Objects.requireNonNull(liveRoot);
        Objects.requireNonNull(preview);

        Map<NodeId, NodeChange> changesById = new LinkedHashMap<>();
        List<NodeChange> added = new ArrayList<>();
        for (PlanChangeSet.Group group : preview.changes().groups()) {
            for (NodeChange change : group.nodes()) {
                changesById.put(change.id(), change);
                if (change.kinds().contains(Kind.ADDED)) {
                    added.add(change);
                }
            }
        }
        Map<JMeterTreeNode, NodeId> idsByLiveNode = new IdentityHashMap<>();
        preview.liveNodes().forEach((id, node) -> idsByLiveNode.put(node, id));

        NodeId rootId = idsByLiveNode.get(liveRoot);
        NodeChange rootChange = changesById.get(rootId);
        PeekRow root = new PeekRow(liveRoot, rootChange, rootId, marker(rootChange));
        Map<NodeId, PeekRow> rowsById = new LinkedHashMap<>();
        if (rootId != null) {
            rowsById.put(rootId, root);
        }
        addLiveChildren(root, liveRoot, idsByLiveNode, changesById, rowsById);

        DefaultTreeModel model = new DefaultTreeModel(root);
        added.sort(Comparator.comparingInt((NodeChange change) -> change.afterPath().size())
                .thenComparingInt(change -> change.after().index()));
        for (NodeChange change : added) {
            rowsById.put(change.id(), new PeekRow(null, change, change.id(), Kind.ADDED));
        }
        for (NodeChange change : added) {
            PeekRow parent = rowsById.get(change.after().parent());
            if (parent == null) {
                parent = testPlanChildOrRoot(root);
                log.debug("Could not find preview parent for {}; placing it under the Test Plan.", change.name());
            }
            PeekRow row = rowsById.get(change.id());
            model.insertNodeInto(row, parent, insertionIndex(parent, row, changesById, rowsById));
        }
        return model;
    }

    /** Describes a move target, for example {@code "Checkout › Login, position 2"}. */
    public static String position(List<PathEntry> path, int index) {
        return PlanReviewCard.position(path, index);
    }

    private static void addLiveChildren(PeekRow parent, JMeterTreeNode liveParent,
            Map<JMeterTreeNode, NodeId> idsByLiveNode, Map<NodeId, NodeChange> changesById,
            Map<NodeId, PeekRow> rowsById) {
        for (int i = 0; i < liveParent.getChildCount(); i++) {
            JMeterTreeNode live = (JMeterTreeNode) liveParent.getChildAt(i);
            NodeId id = idsByLiveNode.get(live);
            NodeChange change = changesById.get(id);
            PeekRow row = new PeekRow(live, change, id, marker(change));
            parent.add(row);
            if (id != null) {
                rowsById.put(id, row);
            }
            addLiveChildren(row, live, idsByLiveNode, changesById, rowsById);
        }
    }

    private static int insertionIndex(PeekRow parent, PeekRow addition,
            Map<NodeId, NodeChange> changesById, Map<NodeId, PeekRow> rowsById) {
        NodeChange change = addition.change;
        if (change.after() == null) {
            return parent.getChildCount();
        }
        if (!Objects.equals(change.after().parent(), parent.id)) {
            return Math.min(change.after().index(), parent.getChildCount());
        }
        List<PeekRow> finalOrder = proposedFinalOrder(parent, changesById, rowsById);
        int additionPosition = finalOrder.indexOf(addition);
        if (additionPosition < 0) {
            return parent.getChildCount();
        }
        for (int i = additionPosition + 1; i < finalOrder.size(); i++) {
            PeekRow candidate = finalOrder.get(i);
            if (candidate != null && isInsertionAnchor(candidate, parent)) {
                return parent.getIndex(candidate);
            }
        }
        for (int i = additionPosition - 1; i >= 0; i--) {
            PeekRow candidate = finalOrder.get(i);
            if (candidate != null && isInsertionAnchor(candidate, parent)) {
                return parent.getIndex(candidate) + 1;
            }
        }
        return parent.getChildCount();
    }

    private static List<PeekRow> proposedFinalOrder(PeekRow parent,
            Map<NodeId, NodeChange> changesById, Map<NodeId, PeekRow> rowsById) {
        Map<Integer, PeekRow> positioned = new LinkedHashMap<>();
        for (NodeChange change : changesById.values()) {
            if (change.after() == null || !Objects.equals(change.after().parent(), parent.id)
                    || (!change.kinds().contains(Kind.ADDED) && !change.kinds().contains(Kind.MOVED))) {
                continue;
            }
            PeekRow row = rowsById.get(change.id());
            if (row != null && change.after().index() >= 0) {
                positioned.put(change.after().index(), row);
            }
        }

        List<PeekRow> stable = new ArrayList<>();
        for (int i = 0; i < parent.getChildCount(); i++) {
            PeekRow child = (PeekRow) parent.getChildAt(i);
            if (isStableLiveChild(child)) {
                stable.add(child);
            }
        }
        int size = stable.size() + positioned.size();
        if (!positioned.isEmpty()) {
            size = Math.max(size, positioned.keySet().stream().mapToInt(Integer::intValue).max().orElse(-1) + 1);
        }
        List<PeekRow> order = new ArrayList<>(java.util.Collections.nCopies(size, null));
        positioned.forEach(order::set);
        int stableIndex = 0;
        for (int i = 0; i < order.size() && stableIndex < stable.size(); i++) {
            if (order.get(i) == null) {
                order.set(i, stable.get(stableIndex++));
            }
        }
        return order;
    }

    private static boolean isInsertionAnchor(PeekRow row, PeekRow parent) {
        if (row == null || row.getParent() != parent) {
            return false;
        }
        if (isStableLiveChild(row)) {
            return true;
        }
        return row.change != null && row.change.kinds().contains(Kind.ADDED)
                && Objects.equals(row.change.after().parent(), parent.id);
    }

    private static boolean isStableLiveChild(PeekRow row) {
        return row.live != null && (row.change == null
                || (!row.change.kinds().contains(Kind.REMOVED) && !row.change.kinds().contains(Kind.MOVED)));
    }

    private static PeekRow testPlanChildOrRoot(PeekRow root) {
        for (int i = 0; i < root.getChildCount(); i++) {
            PeekRow child = (PeekRow) root.getChildAt(i);
            if (child.live != null && child.live.getTestElement() instanceof TestPlan) {
                return child;
            }
        }
        return root;
    }

    private static Kind marker(NodeChange change) {
        if (change == null) {
            return null;
        }
        if (change.kinds().contains(Kind.REMOVED)) {
            return Kind.REMOVED;
        }
        if (change.kinds().contains(Kind.CHANGED)) {
            return Kind.CHANGED;
        }
        if (change.kinds().contains(Kind.MOVED)) {
            return Kind.MOVED;
        }
        return null;
    }

    public static final class PeekRow extends DefaultMutableTreeNode {
        public final JMeterTreeNode live;
        public final NodeChange change;
        final NodeId id;
        public final Kind marker;

        private PeekRow(JMeterTreeNode live, NodeChange change, NodeId id, Kind marker) {
            super(live == null ? change : live);
            this.live = live;
            this.change = change;
            this.id = id;
            this.marker = marker;
        }
    }
}
