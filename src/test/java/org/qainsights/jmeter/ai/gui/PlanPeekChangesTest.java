package org.qainsights.jmeter.ai.gui;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.swing.tree.DefaultTreeModel;

import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;
import org.apache.jmeter.testelement.property.StringProperty;
import org.apache.jmeter.threads.ThreadGroup;
import org.junit.jupiter.api.Test;

import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Group;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Kind;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeChange;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeId;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.PathEntry;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Position;
import org.qainsights.jmeter.ai.agent.jmeter.PlanPreview;
import org.qainsights.jmeter.ai.gui.PlanPeekChanges.PeekRow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlanPeekChangesTest {
    @Test
    void overlaysAddsChangesRemovalsAndMovesWithoutMutatingTheLiveTree() throws Exception {
        Fixture fixture = fixture();
        Map<JMeterTreeNode, List<String>> before = snapshot(fixture.root());

        DefaultTreeModel model = PlanPeekChanges.build(fixture.root(), fixture.preview());

        assertSnapshotUnchanged(before, snapshot(fixture.root()));
        PeekRow root = assertInstanceOf(PeekRow.class, model.getRoot());
        assertEquals(fixture.root(), root.live);
        PeekRow plan = rowFor(root, fixture.plan());
        PeekRow group = rowFor(plan, fixture.firstGroup());
        assertEquals(List.of("A", "B", "C"), childNames(group));
        assertEquals(Kind.CHANGED, rowNamed(group, "A changed").marker);
        assertEquals(Kind.ADDED, rowNamed(group, "C").marker);
        assertEquals(Kind.REMOVED, rowNamed(group, "B").marker);
        assertEquals(List.of("D"), childNames(rowNamed(group, "C")));
        assertEquals(Kind.MOVED, rowFor(rowFor(plan, fixture.secondGroup()), fixture.moved()).marker);
        assertEquals(List.of("TestElement.name", "HTTPSampler.path"),
                rowNamed(group, "A changed").change.properties().stream().map(PlanChangeSet.PropertyChange::name).toList());
    }

    @Test
    void additionsFollowSurvivingSiblingsWhenEarlierSiblingMovesOut() {
        Fixture fixture = fixture();
        NodeId rootId = idFor(fixture, fixture.root());
        NodeId firstGroupId = idFor(fixture, fixture.firstGroup());
        NodeId secondGroupId = idFor(fixture, fixture.secondGroup());
        NodeId movedId = idFor(fixture, fixture.a());
        NodeId copyId = id();
        NodeChange movedOut = new NodeChange(movedId, Set.of(Kind.MOVED), "A", "HTTPSamplerProxy",
                new Position(firstGroupId, 0), new Position(secondGroupId, 1),
                List.of(path(rootId, "Hidden root"), path(fixture.planId(), "Test Plan"),
                        path(firstGroupId, "First Group"), path(movedId, "A")),
                List.of(path(rootId, "Hidden root"), path(fixture.planId(), "Test Plan"),
                        path(secondGroupId, "Second Group"), path(movedId, "A")),
                List.of());
        NodeChange copy = added(copyId, "B copy", firstGroupId, 1,
                List.of(path(rootId, "Hidden root"), path(fixture.planId(), "Test Plan"),
                        path(firstGroupId, "First Group"), path(copyId, "B copy")));
        PlanPreview preview = new PlanPreview(
                new PlanChangeSet(List.of(
                        new Group(movedId, List.of(movedOut), Set.of()),
                        new Group(copyId, List.of(copy), Set.of()))),
                fixture.liveNodes());

        DefaultTreeModel model = PlanPeekChanges.build(fixture.root(), preview);

        PeekRow root = assertInstanceOf(PeekRow.class, model.getRoot());
        PeekRow group = rowFor(rowFor(root, fixture.plan()), fixture.firstGroup());
        assertEquals(List.of("A", "B", "B copy"), childNames(group));
        assertEquals(movedId, rowFor(group, fixture.a()).id);
        assertEquals(copyId, rowNamed(group, "B copy").id);
    }

    @Test
    void additionsFollowStagedOrderWhenSiblingMovesWithinTheSameParent() {
        JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Test Plan"));
        JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
        JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);
        ThreadGroup groupElement = new ThreadGroup();
        groupElement.setName("TG");
        JMeterTreeNode group = insert(model, plan, groupElement);
        JMeterTreeNode x = insert(model, group, sampler("X", "/x"));
        JMeterTreeNode y = insert(model, group, sampler("Y", "/y"));
        JMeterTreeNode z = insert(model, group, sampler("Z", "/z"));

        NodeId rootId = id();
        NodeId planId = id();
        NodeId groupId = id();
        NodeId xId = id();
        NodeId yId = id();
        NodeId zId = id();
        NodeId addedId = id();
        Map<NodeId, JMeterTreeNode> liveNodes = new LinkedHashMap<>();
        liveNodes.put(rootId, root);
        liveNodes.put(planId, plan);
        liveNodes.put(groupId, group);
        liveNodes.put(xId, x);
        liveNodes.put(yId, y);
        liveNodes.put(zId, z);
        NodeChange movedZ = new NodeChange(zId, Set.of(Kind.MOVED), "Z", "HTTPSamplerProxy",
                new Position(groupId, 2), new Position(groupId, 0),
                List.of(path(rootId, "Hidden root"), path(planId, "Test Plan"),
                        path(groupId, "TG"), path(zId, "Z")),
                List.of(path(rootId, "Hidden root"), path(planId, "Test Plan"),
                        path(groupId, "TG"), path(zId, "Z")),
                List.of());
        NodeChange added = added(addedId, "NEW", groupId, 1,
                List.of(path(rootId, "Hidden root"), path(planId, "Test Plan"),
                        path(groupId, "TG"), path(addedId, "NEW")));
        PlanPreview preview = new PlanPreview(new PlanChangeSet(List.of(
                new Group(zId, List.of(movedZ), Set.of()),
                new Group(addedId, List.of(added), Set.of()))), liveNodes);

        DefaultTreeModel result = PlanPeekChanges.build(root, preview);

        PeekRow resultGroup = rowFor(rowFor((PeekRow) result.getRoot(), plan), group);
        assertEquals(List.of("NEW", "X", "Y", "Z"), childNames(resultGroup));
        assertEquals(Kind.MOVED, rowNamed(resultGroup, "Z").marker);
    }

    @Test
    void missingParentFallsBackToTheTestPlanChild() {
        Fixture fixture = fixture();
        NodeId missing = id();
        NodeId addedId = id();
        NodeChange orphan = added(addedId, "Orphan", missing, 0,
                List.of(path(id(), "Hidden root"), path(fixture.planId(), "Test Plan"),
                        path(addedId, "Orphan")));
        PlanPreview preview = new PlanPreview(
                new PlanChangeSet(List.of(new Group(addedId, List.of(orphan), Set.of()))),
                fixture.liveNodes());

        DefaultTreeModel model = PlanPeekChanges.build(fixture.root(), preview);

        PeekRow root = assertInstanceOf(PeekRow.class, model.getRoot());
        PeekRow added = rowNamed(rowFor(root, fixture.plan()), "Orphan");
        assertNotNull(added);
        assertEquals(fixture.plan(), ((PeekRow) added.getParent()).live);
    }

    static Fixture fixture() {
        JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Test Plan"));
        JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
        JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);
        NodeId rootId = id();
        NodeId planId = id();
        var liveNodes = new LinkedHashMap<NodeId, JMeterTreeNode>();
        liveNodes.put(rootId, root);
        liveNodes.put(planId, plan);

        ThreadGroup firstGroupElement = new ThreadGroup();
        firstGroupElement.setName("First Group");
        firstGroupElement.setNumThreads(7);
        firstGroupElement.setRampUp(60);
        LoopController firstLoop = new LoopController();
        firstLoop.setLoops(10);
        firstGroupElement.setSamplerController(firstLoop);
        JMeterTreeNode firstGroup = insert(model, plan, firstGroupElement);
        NodeId firstGroupId = id();
        liveNodes.put(firstGroupId, firstGroup);
        HTTPSamplerProxy aElement = sampler("A", "/a");
        JMeterTreeNode a = insert(model, firstGroup, aElement);
        NodeId aId = id();
        liveNodes.put(aId, a);
        HTTPSamplerProxy bElement = sampler("B", "/b");
        JMeterTreeNode b = insert(model, firstGroup, bElement);
        NodeId bId = id();
        liveNodes.put(bId, b);

        ThreadGroup secondGroupElement = new ThreadGroup();
        secondGroupElement.setName("Second Group");
        secondGroupElement.setNumThreads(3);
        secondGroupElement.setRampUp(5);
        LoopController secondLoop = new LoopController();
        secondLoop.setLoops(2);
        secondGroupElement.setSamplerController(secondLoop);
        JMeterTreeNode secondGroup = insert(model, plan, secondGroupElement);
        NodeId secondGroupId = id();
        liveNodes.put(secondGroupId, secondGroup);
        HTTPSamplerProxy movedElement = sampler("Moved", "/moved");
        JMeterTreeNode moved = insert(model, secondGroup, movedElement);
        NodeId movedId = id();
        liveNodes.put(movedId, moved);

        NodeId cId = id();
        NodeId dId = id();
        NodeChange changedA = new NodeChange(aId, Set.of(Kind.CHANGED, Kind.MOVED),
                "A changed", "HTTPSamplerProxy",
                new Position(firstGroupId, 0), new Position(secondGroupId, 1),
                List.of(path(rootId, "Hidden root"), path(planId, "Test Plan"),
                        path(firstGroupId, "First Group"), path(aId, "A")),
                List.of(path(rootId, "Hidden root"), path(planId, "Test Plan"),
                        path(secondGroupId, "Second Group"), path(aId, "A changed")),
                List.of(property("TestElement.name", "A", "A changed"),
                        property("HTTPSampler.path", "/a", "/changed")));
        NodeChange removedB = new NodeChange(bId, Set.of(Kind.REMOVED), "B", "HTTPSamplerProxy",
                new Position(firstGroupId, 1), null,
                List.of(path(rootId, "Hidden root"), path(planId, "Test Plan"),
                        path(firstGroupId, "First Group"), path(bId, "B")),
                List.of(), List.of());
        NodeChange addedC = added(cId, "C", firstGroupId, 1,
                List.of(path(rootId, "Hidden root"), path(planId, "Test Plan"),
                        path(firstGroupId, "First Group"), path(cId, "C")),
                List.of(property("TestElement.name", null, "C"),
                        property("HTTPSampler.path", null, "/c")));
        NodeChange addedD = added(dId, "D", cId, 0,
                List.of(path(rootId, "Hidden root"), path(planId, "Test Plan"),
                        path(firstGroupId, "First Group"), path(cId, "C"), path(dId, "D")));
        NodeChange movedNode = new NodeChange(movedId, Set.of(Kind.MOVED), "Moved", "HTTPSamplerProxy",
                new Position(secondGroupId, 0), new Position(firstGroupId, 2),
                List.of(path(rootId, "Hidden root"), path(planId, "Test Plan"),
                        path(secondGroupId, "Second Group"), path(movedId, "Moved")),
                List.of(path(rootId, "Hidden root"), path(planId, "Test Plan"),
                        path(firstGroupId, "First Group"), path(movedId, "Moved")),
                List.of());
        var changes = new PlanChangeSet(List.of(
                new Group(aId, List.of(changedA), Set.of()),
                new Group(cId, List.of(addedC, addedD), Set.of()),
                new Group(bId, List.of(removedB), Set.of()),
                new Group(movedId, List.of(movedNode), Set.of())));
        return new Fixture(model, root, plan, firstGroup, secondGroup, a, b, moved, planId, liveNodes,
                new PlanPreview(changes, liveNodes));
    }

    private static NodeChange added(NodeId id, String name, NodeId parent, int index, List<PathEntry> path) {
        return new NodeChange(id, Set.of(Kind.ADDED), name, "HTTPSamplerProxy", null,
                new Position(parent, index), List.of(), path, List.of());
    }

    private static NodeChange added(
            NodeId id, String name, NodeId parent, int index, List<PathEntry> path,
            List<PlanChangeSet.PropertyChange> properties) {
        return new NodeChange(id, Set.of(Kind.ADDED), name, "HTTPSamplerProxy", null,
                new Position(parent, index), List.of(), path, properties);
    }

    private static PlanChangeSet.PropertyChange property(String name, String before, String after) {
        try {
            Constructor<PlanChangeSet.PropertyChange> constructor = PlanChangeSet.PropertyChange.class
                    .getDeclaredConstructor(String.class, JMeterProperty.class, JMeterProperty.class);
            constructor.setAccessible(true);
            return constructor.newInstance(name,
                    before == null ? null : new StringProperty(name, before),
                    after == null ? null : new StringProperty(name, after));
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    private static JMeterTreeNode insert(JMeterTreeModel model, JMeterTreeNode parent, TestElement element) {
        JMeterTreeNode node = new JMeterTreeNode(element, model);
        model.insertNodeInto(node, parent, parent.getChildCount());
        return node;
    }

    private static HTTPSamplerProxy sampler(String name, String path) {
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setName(name);
        sampler.setPath(path);
        return sampler;
    }

    private static Map<JMeterTreeNode, List<String>> snapshot(JMeterTreeNode root) {
        Map<JMeterTreeNode, List<String>> result = new IdentityHashMap<>();
        snapshot(root, result);
        return result;
    }

    private static void assertSnapshotUnchanged(
            Map<JMeterTreeNode, List<String>> before, Map<JMeterTreeNode, List<String>> after) {
        assertEquals(before.size(), after.size());
        before.forEach((node, properties) -> {
            assertTrue(after.containsKey(node));
            assertEquals(properties, after.get(node));
        });
    }

    private static void snapshot(JMeterTreeNode node, Map<JMeterTreeNode, List<String>> result) {
        List<String> properties = new ArrayList<>();
        PropertyIterator iterator = node.getTestElement().propertyIterator();
        while (iterator.hasNext()) {
            JMeterProperty property = iterator.next();
            properties.add(property.getName() + "=" + property.getStringValue());
        }
        result.put(node, List.copyOf(properties));
        for (int i = 0; i < node.getChildCount(); i++) {
            snapshot((JMeterTreeNode) node.getChildAt(i), result);
        }
    }

    private static PeekRow rowFor(PeekRow parent, JMeterTreeNode live) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            PeekRow child = (PeekRow) parent.getChildAt(i);
            if (child.live == live) {
                return child;
            }
        }
        throw new AssertionError("Live row not found: " + live);
    }

    private static PeekRow rowNamed(PeekRow parent, String name) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            PeekRow child = (PeekRow) parent.getChildAt(i);
            String rowName = child.change == null ? child.live.getName() : child.change.name();
            if (name.equals(rowName)) {
                return child;
            }
        }
        throw new AssertionError("Row not found: " + name);
    }

    private static NodeId idFor(Fixture fixture, JMeterTreeNode live) {
        return fixture.liveNodes().entrySet().stream()
                .filter(entry -> entry.getValue() == live)
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseThrow();
    }

    private static List<String> childNames(PeekRow parent) {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < parent.getChildCount(); i++) {
            PeekRow child = (PeekRow) parent.getChildAt(i);
            names.add(child.live == null ? child.change.name() : child.live.getName());
        }
        return List.copyOf(names);
    }

    private static PathEntry path(NodeId id, String name) {
        return new PathEntry(id, name, "");
    }

    private static NodeId id() {
        return new NodeId(UUID.randomUUID());
    }

    record Fixture(JMeterTreeModel model, JMeterTreeNode root, JMeterTreeNode plan,
                   JMeterTreeNode firstGroup, JMeterTreeNode secondGroup, JMeterTreeNode a, JMeterTreeNode b,
                   JMeterTreeNode moved, NodeId planId, Map<NodeId, JMeterTreeNode> liveNodes,
                   PlanPreview preview) {
    }
}
