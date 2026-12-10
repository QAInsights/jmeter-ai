package org.qainsights.jmeter.ai.agent.jmeter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.java.sampler.JavaSampler;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Group;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Kind;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeChange;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeId;
import org.qainsights.jmeter.ai.agent.jmeter.PlanEditProposal.CommitResult;
import org.qainsights.jmeter.ai.agent.jmeter.PlanEditProposal.Status;
import org.qainsights.jmeter.ai.agent.jmeter.PlanTreeSnapshot.Node;

final class PlanProposalCommit {
    private PlanProposalCommit() { }

    static CommitResult apply(JMeterTreeModel model, List<Group> selected, PlanTreeSnapshot staged,
                              Map<NodeId, JMeterTreeNode> live, Set<NodeId> rejectedMoves,
                              Map<NodeId, JavaSampler> configuredClients) {
        List<NodeChange> changes = selected.stream().flatMap(group -> group.nodes().stream()).toList();
        Set<NodeId> insert = new HashSet<>();
        Set<NodeId> remove = new HashSet<>();
        for (NodeChange change : changes) {
            if (change.kinds().contains(Kind.MOVED)) {
                model.removeNodeFromParent(live.get(change.id()));
                insert.add(change.id());
            } else if (change.kinds().contains(Kind.ADDED)) {
                TestElement copy = configuredClients.get(change.id());
                if (copy == null) {
                    copy = (TestElement) staged.nodes.get(change.id()).element().clone();
                }
                live.put(change.id(), new JMeterTreeNode(copy, model));
                insert.add(change.id());
            } else if (change.kinds().contains(Kind.REMOVED)) {
                remove.add(change.id());
            }
        }
        for (NodeChange change : changes) {
            if (remove.contains(change.id()) && !remove.contains(change.before().parent())) {
                model.removeNodeFromParent(live.get(change.id()));
            }
        }
        remove.forEach(live::remove);

        Map<NodeId, List<NodeId>> siblings = new LinkedHashMap<>();
        for (Map.Entry<NodeId, Node> entry : staged.nodes.entrySet()) {
            NodeId parent = entry.getValue().position().parent();
            if (parent != null) {
                siblings.computeIfAbsent(parent, key -> new ArrayList<>()).add(entry.getKey());
            }
        }
        for (Map.Entry<NodeId, Node> entry : staged.nodes.entrySet()) {
            NodeId id = entry.getKey();
            if (insert.contains(id)) {
                NodeId parentId = entry.getValue().position().parent();
                JMeterTreeNode parent = live.get(parentId);
                List<NodeId> order = siblings.get(parentId);
                int index = insertionIndex(order, entry.getValue().position().index(), parent, live, rejectedMoves);
                model.insertNodeInto(live.get(id), parent, index);
            }
        }

        Map<NodeId, JMeterTreeNode> surviving = new LinkedHashMap<>();
        for (NodeChange change : changes) {
            JMeterTreeNode node = live.get(change.id());
            if (node == null) {
                NodeId parent = change.before().parent();
                if (live.containsKey(parent)) {
                    surviving.put(parent, live.get(parent));
                }
                continue;
            }
            if (change.kinds().contains(Kind.CHANGED)) {
                for (PlanChangeSet.PropertyChange property : change.properties()) {
                    JMeterTreeMutator.clearModuleSelectionForProperty(node.getTestElement(), property.name());
                    JMeterProperty value = property.after();
                    if (value == null) {
                        node.getTestElement().removeProperty(property.name());
                    } else {
                        node.getTestElement().setProperty(value);
                    }
                }
                JavaSampler configured = configuredClients.get(change.id());
                if (configured != null) {
                    ((JavaSampler) node.getTestElement()).setArguments(configured.getArguments());
                }
                model.nodeChanged(node);
            }
            surviving.put(change.id(), node);
        }
        return new CommitResult(Status.APPLIED, selected, surviving);
    }

    private static int insertionIndex(List<NodeId> order, int target, JMeterTreeNode parent,
                                      Map<NodeId, JMeterTreeNode> live, Set<NodeId> rejectedMoves) {
        if (target == order.size() - 1) {
            return parent.getChildCount();
        }
        if (target == 0) {
            return 0;
        }
        for (int i = target + 1; i < order.size(); i++) {
            int sibling = liveAnchor(order.get(i), parent, live, rejectedMoves);
            if (sibling >= 0) {
                return sibling;
            }
        }
        if (order.stream().anyMatch(rejectedMoves::contains)) {
            for (int i = target - 1; i >= 0; i--) {
                int sibling = liveAnchor(order.get(i), parent, live, rejectedMoves);
                if (sibling >= 0) {
                    return sibling + 1;
                }
            }
            return Math.min(target, parent.getChildCount());
        }
        return parent.getChildCount();
    }

    private static int liveAnchor(NodeId id, JMeterTreeNode parent, Map<NodeId, JMeterTreeNode> live,
                                  Set<NodeId> rejectedMoves) {
        JMeterTreeNode sibling = live.get(id);
        return !rejectedMoves.contains(id) && sibling != null && sibling.getParent() == parent
                ? parent.getIndex(sibling) : -1;
    }
}
