package org.qainsights.jmeter.ai.agent.jmeter;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.jmeter.protocol.java.sampler.JavaSampler;
import org.apache.jmeter.testelement.TestPlan;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Group;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Kind;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeChange;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeId;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.PathEntry;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.PropertyChange;
import org.qainsights.jmeter.ai.agent.jmeter.PlanTreeSnapshot.Node;

final class PlanProposalChanges {
    private PlanProposalChanges() { }

    static PlanChangeSet between(PlanTreeSnapshot baseline, PlanTreeSnapshot staged, Set<NodeId> relocated) {
        return between(baseline, staged, relocated, Map.of());
    }

    static PlanChangeSet between(PlanTreeSnapshot baseline, PlanTreeSnapshot staged, Set<NodeId> relocated,
                                 Map<NodeId, List<String>> deferredJavaClients) {
        Map<NodeId, Node> before = baseline.nodes;
        Map<NodeId, Node> after = staged.nodes;
        Map<NodeId, List<NodeChange>> changes = new LinkedHashMap<>();
        Map<NodeId, NodeId> groupIds = new LinkedHashMap<>();
        Set<NodeId> ids = new LinkedHashSet<>(after.keySet());
        ids.addAll(before.keySet());
        for (NodeId id : ids) {
            Node old = before.get(id);
            Node next = after.get(id);
            NodeId groupId = id;
            EnumSet<Kind> kinds = EnumSet.noneOf(Kind.class);
            if (old == null) {
                kinds.add(Kind.ADDED);
                groupId = outermostAbsent(id, after, before);
            } else if (next == null) {
                kinds.add(Kind.REMOVED);
                groupId = outermostAbsent(id, before, after);
            } else if (relocated.contains(id) && moved(id, before, after)) {
                kinds.add(Kind.MOVED);
            }
            List<PropertyChange> properties = PlanTreeSnapshot.diff(old, next);
            if (old != null && next != null && !properties.isEmpty()) {
                kinds.add(Kind.CHANGED);
            }
            if (!kinds.isEmpty()) {
                groupIds.put(id, groupId);
                var element = (next == null ? old : next).element();
                changes.computeIfAbsent(groupId, key -> new ArrayList<>()).add(new NodeChange(id, kinds,
                        element.getName(), element.getClass().getName(),
                        old == null ? null : old.position(), next == null ? null : next.position(),
                        path(id, before), path(id, after), properties,
                        deferredJavaClients.getOrDefault(id, List.of())));
            }
        }

        Map<NodeId, Set<NodeId>> requires = new LinkedHashMap<>();
        for (Map.Entry<NodeId, List<NodeChange>> group : changes.entrySet()) {
            NodeId groupId = group.getKey();
            for (NodeChange node : group.getValue()) {
                if (node.after() != null) {
                    NodeId parent = node.after().parent();
                    while (parent != null) {
                        Node previous = before.get(parent);
                        Node stagedParent = after.get(parent);
                        if (previous == null || !Objects.equals(previous.position().parent(),
                                stagedParent.position().parent())) {
                            require(requires, groupId, groupIds.get(parent));
                        }
                        if (previous != null && previous.element() instanceof TestPlan originalPlan
                                && stagedParent.element() instanceof TestPlan stagedPlan
                                && after.get(node.id()).element() instanceof JavaSampler javaSampler
                                && node.properties().stream().anyMatch(p -> JavaSampler.CLASSNAME.equals(p.name()))
                                && !originalPlan.getTestPlanClasspath().equals(stagedPlan.getTestPlanClasspath())
                                && !JavaSamplerClients.loadable(javaSampler.getClassname(), originalPlan)) {
                            require(requires, groupId, groupIds.get(parent));
                        }
                        parent = stagedParent.position().parent();
                    }
                }
                if (node.kinds().contains(Kind.MOVED)) {
                    NodeId parent = node.before().parent();
                    while (parent != null) {
                        if (!after.containsKey(parent)) {
                            require(requires, groupIds.get(parent), groupId);
                        }
                        parent = before.get(parent).position().parent();
                    }
                    // A move beneath a former descendant requires the move that broke the original ancestry.
                    parent = node.after().parent();
                    while (parent != null && !before.containsKey(parent)) {
                        parent = after.get(parent).position().parent();
                    }
                    NodeId escape = null;
                    while (parent != null && !parent.equals(node.id())) {
                        NodeId previous = before.get(parent).position().parent();
                        Node parentAfter = after.get(parent);
                        if (parentAfter != null && !Objects.equals(previous, parentAfter.position().parent())) {
                            escape = parent;
                        }
                        parent = previous;
                    }
                    if (node.id().equals(parent)) {
                        require(requires, groupId, groupIds.get(escape));
                    }
                }
            }
        }
        return new PlanChangeSet(changes.entrySet().stream()
                .map(e -> new Group(e.getKey(), e.getValue(), requires.getOrDefault(e.getKey(), Set.of())))
                .toList());
    }

    private static List<PathEntry> path(NodeId id, Map<NodeId, Node> nodes) {
        java.util.ArrayDeque<PathEntry> path = new java.util.ArrayDeque<>();
        Node node = nodes.get(id);
        while (node != null && node.position().parent() != null) {
            path.addFirst(new PathEntry(id, node.element().getName(),
                    node.element().getPropertyAsString("TestElement.gui_class")));
            id = node.position().parent();
            node = nodes.get(id);
        }
        return List.copyOf(path);
    }

    private static boolean moved(NodeId id, Map<NodeId, Node> before, Map<NodeId, Node> after) {
        var old = before.get(id).position();
        var next = after.get(id).position();
        if (!Objects.equals(old.parent(), next.parent())) {
            return true;
        }
        for (Map.Entry<NodeId, Node> entry : before.entrySet()) {
            Node sibling = after.get(entry.getKey());
            var siblingBefore = entry.getValue().position();
            if (sibling != null && Objects.equals(old.parent(), siblingBefore.parent())
                    && Objects.equals(next.parent(), sibling.position().parent())
                    && (siblingBefore.index() < old.index()) != (sibling.position().index() < next.index())) {
                return true;
            }
        }
        return false;
    }

    private static NodeId outermostAbsent(NodeId id, Map<NodeId, Node> present, Map<NodeId, Node> absent) {
        NodeId parent = present.get(id).position().parent();
        while (parent != null && !absent.containsKey(parent)) {
            id = parent;
            parent = present.get(id).position().parent();
        }
        return id;
    }

    private static void require(Map<NodeId, Set<NodeId>> requires, NodeId group, NodeId dependency) {
        if (dependency != null && !dependency.equals(group)) {
            requires.computeIfAbsent(group, key -> new LinkedHashSet<>()).add(dependency);
        }
    }

    static List<Group> selected(PlanChangeSet review, Set<NodeId> requested) {
        Set<NodeId> allowed = new LinkedHashSet<>(requested);
        allowed.retainAll(review.groups().stream().map(Group::id).toList());
        boolean pruned;
        do {
            pruned = false;
            for (Group group : review.groups()) {
                if (!allowed.containsAll(group.requires())) {
                    pruned |= allowed.remove(group.id());
                }
            }
        } while (pruned);
        return review.groups().stream().filter(group -> allowed.contains(group.id())).toList();
    }

    static Set<NodeId> rejectedMoves(PlanChangeSet review, List<Group> selected) {
        Set<Group> accepted = Set.copyOf(selected);
        Set<NodeId> rejected = new LinkedHashSet<>();
        for (Group group : review.groups()) {
            if (!accepted.contains(group)) {
                group.nodes().stream().filter(node -> node.kinds().contains(Kind.MOVED))
                        .forEach(node -> rejected.add(node.id()));
            }
        }
        return rejected;
    }
}
