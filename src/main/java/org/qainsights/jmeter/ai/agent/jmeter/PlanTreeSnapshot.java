package org.qainsights.jmeter.ai.agent.jmeter;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.property.BooleanProperty;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.MultiProperty;
import org.apache.jmeter.testelement.property.StringProperty;
import org.apache.jmeter.testelement.property.TestElementProperty;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeId;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Position;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.PropertyChange;

/** Ordered, typed structural fingerprint. Unlike JMX, it preserves equal siblings and native property types. */
final class PlanTreeSnapshot {
    record Node(Position position, TestElement element, Map<String, JMeterProperty> properties) { }

    final Map<NodeId, Node> nodes = new LinkedHashMap<>();

    PlanTreeSnapshot(JMeterTreeNode root, Function<JMeterTreeNode, NodeId> identity) {
        walk(root, new Position(null, 0), identity);
    }

    private void walk(JMeterTreeNode source, Position position, Function<JMeterTreeNode, NodeId> identity) {
        NodeId id = identity.apply(source);
        TestElement copy = (TestElement) source.getTestElement().clone();
        nodes.put(id, new Node(position, copy, properties(copy)));
        for (int i = 0; i < source.getChildCount(); i++) {
            walk((JMeterTreeNode) source.getChildAt(i), new Position(id, i), identity);
        }
    }

    boolean matches(PlanTreeSnapshot other) {
        if (!nodes.keySet().equals(other.nodes.keySet())) {
            return false;
        }
        for (Map.Entry<NodeId, Node> entry : nodes.entrySet()) {
            Node before = entry.getValue();
            Node after = other.nodes.get(entry.getKey());
            if (!before.position().equals(after.position()) || before.element().getClass() != after.element().getClass()
                    || !sameProperties(before.properties(), after.properties())) {
                return false;
            }
        }
        return true;
    }

    static List<PropertyChange> diff(Node before, Node after) {
        return diffProperties(before == null ? Map.of() : before.properties(),
                after == null ? Map.of() : after.properties());
    }

    static List<PropertyChange> diffProperties(Map<String, JMeterProperty> oldProps,
                                               Map<String, JMeterProperty> newProps) {
        Set<String> names = new LinkedHashSet<>(oldProps.keySet());
        names.addAll(newProps.keySet());
        List<PropertyChange> result = new ArrayList<>();
        for (String name : names) {
            if (!sameProperty(oldProps.get(name), newProps.get(name))) {
                result.add(new PropertyChange(name, oldProps.get(name), newProps.get(name)));
            }
        }
        return result;
    }

    static Map<String, JMeterProperty> properties(TestElement element) {
        Map<String, JMeterProperty> result = new LinkedHashMap<>();
        element.propertyIterator().forEachRemaining(property -> result.put(property.getName(), property));
        return result;
    }

    private static boolean sameProperties(Map<String, JMeterProperty> left, Map<String, JMeterProperty> right) {
        Set<String> names = new LinkedHashSet<>(left.keySet());
        names.addAll(right.keySet());
        return names.stream().allMatch(name -> equivalent(name, left.get(name), right.get(name)));
    }

    private static boolean equivalent(String name, JMeterProperty left, JMeterProperty right) {
        if (TestElement.ENABLED.equals(name)) {
            Boolean leftValue = literal(left);
            Boolean rightValue = literal(right);
            if (leftValue != null && rightValue != null) {
                return leftValue.equals(rightValue);
            }
        }
        return sameProperty(left, right);
    }

    private static Boolean literal(JMeterProperty property) {
        if (property == null) {
            return Boolean.TRUE;
        }
        if (property instanceof BooleanProperty booleanProperty) {
            return booleanProperty.getBooleanValue();
        }
        if (property instanceof StringProperty stringProperty) {
            String value = stringProperty.getStringValue();
            if (value != null) {
                if ("true".equalsIgnoreCase(value.trim())) {
                    return Boolean.TRUE;
                }
                if ("false".equalsIgnoreCase(value.trim())) {
                    return Boolean.FALSE;
                }
            }
        }
        return null;
    }

    private static boolean sameProperty(JMeterProperty left, JMeterProperty right) {
        if (left == null || right == null) {
            return left == right;
        }
        if (left.getClass() != right.getClass() || !left.getName().equals(right.getName())) {
            return false;
        }
        if (left instanceof TestElementProperty nested) {
            TestElement a = nested.getElement();
            TestElement b = ((TestElementProperty) right).getElement();
            return a == null || b == null ? a == b
                    : a.getClass() == b.getClass() && sameProperties(properties(a), properties(b));
        }
        if (left instanceof MultiProperty multi) {
            Iterator<JMeterProperty> a = multi.iterator();
            Iterator<JMeterProperty> b = ((MultiProperty) right).iterator();
            while (a.hasNext() && b.hasNext()) {
                if (!sameProperty(a.next(), b.next())) {
                    return false;
                }
            }
            return !a.hasNext() && !b.hasNext();
        }
        return Objects.deepEquals(left.getObjectValue(), right.getObjectValue());
    }
}
