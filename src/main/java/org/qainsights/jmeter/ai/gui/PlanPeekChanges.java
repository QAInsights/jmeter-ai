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
import org.qainsights.jmeter.ai.agent.jmeter.PlanPreview;

final class PlanPeekChanges {
    private static final Logger log = LoggerFactory.getLogger(PlanPeekChanges.class);

    private PlanPeekChanges() {
    }

    static DefaultTreeModel build(JMeterTreeNode liveRoot, PlanPreview preview) {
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
        added.sort(Comparator.comparingInt(change -> change.afterPath().size()));
        for (NodeChange change : added) {
            PeekRow parent = rowsById.get(change.after().parent());
            if (parent == null) {
                parent = testPlanChildOrRoot(root);
                log.debug("Could not find preview parent for {}; placing it under the Test Plan.", change.name());
            }
            PeekRow row = new PeekRow(null, change, change.id(), Kind.ADDED);
            rowsById.put(change.id(), row);
            model.insertNodeInto(row, parent, insertionIndex(parent, change.after().index()));
        }
        return model;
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

    private static int insertionIndex(PeekRow parent, int index) {
        int visibleIndex = 0;
        for (int i = 0; i < parent.getChildCount(); i++) {
            PeekRow child = (PeekRow) parent.getChildAt(i);
            if (child.marker == Kind.REMOVED || movedOutOfParent(child, parent)) {
                continue;
            }
            if (visibleIndex == index) {
                return i;
            }
            visibleIndex++;
        }
        return parent.getChildCount();
    }

    private static boolean movedOutOfParent(PeekRow child, PeekRow parent) {
        return child.change != null
                && child.change.kinds().contains(Kind.MOVED)
                && !Objects.equals(child.change.after().parent(), parent.id);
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

    static final class PeekRow extends DefaultMutableTreeNode {
        final JMeterTreeNode live;
        final NodeChange change;
        final NodeId id;
        final Kind marker;

        private PeekRow(JMeterTreeNode live, NodeChange change, NodeId id, Kind marker) {
            super(live == null ? change : live);
            this.live = live;
            this.change = change;
            this.id = id;
            this.marker = marker;
        }
    }
}
