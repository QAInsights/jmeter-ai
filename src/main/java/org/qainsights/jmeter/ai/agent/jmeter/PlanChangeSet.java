package org.qainsights.jmeter.ai.agent.jmeter;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.apache.jmeter.testelement.property.CollectionProperty;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.MultiProperty;
import org.apache.jmeter.testelement.property.StringProperty;
import org.qainsights.jmeter.ai.agent.schema.ElementPropertyCatalog;
import org.qainsights.jmeter.ai.fix.PlanDiff;
import org.qainsights.jmeter.ai.utils.SafeText;

/** A review snapshot; group IDs are the units of selection. */
public record PlanChangeSet(List<Group> groups) {
    public PlanChangeSet {
        groups = List.copyOf(groups);
    }

    public List<Group> selected(Set<NodeId> requested) {
        return PlanProposalChanges.selected(this, requested);
    }

    public record NodeId(UUID value) { }

    public record Position(NodeId parent, int index) { }

    public record PathEntry(NodeId id, String name, String guiClass) { }

    public enum Kind { ADDED, REMOVED, CHANGED, MOVED }

    public record Group(NodeId id, List<NodeChange> nodes, Set<NodeId> requires) {
        public Group {
            nodes = List.copyOf(nodes);
            requires = Set.copyOf(requires);
        }
    }

    public record NodeChange(NodeId id, Set<Kind> kinds, String name, String className,
                             Position before, Position after, List<PathEntry> beforePath, List<PathEntry> afterPath,
                             List<PropertyChange> properties, List<String> deferredJavaClients) {
        public NodeChange(NodeId id, Set<Kind> kinds, String name, String className,
                          Position before, Position after, List<PathEntry> beforePath, List<PathEntry> afterPath,
                          List<PropertyChange> properties) {
            this(id, kinds, name, className, before, after, beforePath, afterPath, properties, List.of());
        }

        public NodeChange {
            kinds = Set.copyOf(kinds);
            beforePath = List.copyOf(beforePath);
            afterPath = List.copyOf(afterPath);
            properties = List.copyOf(properties);
            deferredJavaClients = List.copyOf(deferredJavaClients);
        }
    }

    public static final class PropertyChange {
        private final String name;
        private final JMeterProperty before;
        private final JMeterProperty after;

        PropertyChange(String name, JMeterProperty before, JMeterProperty after) {
            this.name = name;
            this.before = copy(before);
            this.after = copy(after);
        }

        public String name() { return name; }
        public JMeterProperty before() { return copy(before); }
        public JMeterProperty after() { return copy(after); }
        public String displayBefore() { return display(before); }
        public String displayAfter() { return display(after); }

        private static JMeterProperty copy(JMeterProperty property) {
            return property == null ? null : property.clone();
        }

        private static String display(JMeterProperty property) {
            if (property == null) {
                return null;
            }
            if (property instanceof CollectionProperty list
                    && ElementPropertyCatalog.flatStringListPropertiesFor("ResponseAssertion")
                    .contains(property.getName())) {
                List<String> patterns = new ArrayList<>();
                for (JMeterProperty entry : list) {
                    if (!(entry instanceof StringProperty)) {
                        return "[structured value]";
                    }
                    patterns.add(SafeText.redactUrls(PlanDiff.displayProperty(entry)));
                }
                return String.join("\n", patterns);
            }
            // Nested lists can store a credential's name and value in separate fields.
            return property instanceof MultiProperty ? "[structured value]" : PlanDiff.displayProperty(property);
        }
    }
}
