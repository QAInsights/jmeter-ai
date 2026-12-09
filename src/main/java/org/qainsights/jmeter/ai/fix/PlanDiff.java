package org.qainsights.jmeter.ai.fix;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;
import org.apache.jorphan.collections.HashTree;
import org.qainsights.jmeter.ai.agent.jmeter.EdtExecutor;
import org.qainsights.jmeter.ai.utils.SafeText;

/** Structural before-and-after diff of a JMeter test plan. */
public final class PlanDiff {
    private static final Set<String> SENSITIVE_FIELD_PARTS = Set.of(
            "password", "passwd", "pwd", "secret", "token", "session", "cookie", "auth", "api_key", "apikey");
    private static final Set<String> RESULT_LISTENER_GUI_CLASSES = Set.of(
            "org.apache.jmeter.visualizers.ViewResultsFullVisualizer",
            "org.apache.jmeter.visualizers.StatVisualizer",
            "org.apache.jmeter.visualizers.SummaryReport");

    private final Map<String, ElementSnapshot> before;
    private final Map<String, ElementSnapshot> after;
    private final List<ElementChange> added;
    private final List<ElementChange> removed;
    private final List<ElementChange> modified;

    private PlanDiff(Map<String, ElementSnapshot> before, Map<String, ElementSnapshot> after) {
        this.before = orderedMap(before);
        this.after = orderedMap(after);
        List<ElementChange> additions = new ArrayList<>();
        List<ElementChange> removals = new ArrayList<>();
        List<ElementChange> modifications = new ArrayList<>();
        Map<String, String> matches = matchElements(before, after);
        Set<String> matchedAfterPaths = new HashSet<>(matches.values());
        before.forEach((path, oldElement) -> {
            String newPath = matches.get(path);
            ElementSnapshot newElement = newPath == null ? null : after.get(newPath);
            if (newElement == null) {
                removals.add(ElementChange.removed(path, oldElement));
            } else if (!sameForComparison(oldElement, newElement)
                    || (oldElement.node != null && oldElement.node == newElement.node
                        && !Objects.equals(matches.get(oldElement.parentPath), newElement.parentPath))) {
                modifications.add(ElementChange.modified(newPath, oldElement, newElement));
            }
        });
        after.forEach((path, newElement) -> {
            if (!matchedAfterPaths.contains(path)) {
                additions.add(ElementChange.element(path, newElement));
            }
        });
        this.added = List.copyOf(additions);
        this.removed = List.copyOf(removals);
        this.modified = List.copyOf(modifications);
    }

    private static Map<String, String> matchElements(Map<String, ElementSnapshot> before,
                                                      Map<String, ElementSnapshot> after) {
        Map<JMeterTreeNode, String> afterByNode = new IdentityHashMap<>();
        after.forEach((path, element) -> {
            if (element.node != null) {
                afterByNode.put(element.node, path);
            }
        });
        Map<String, String> matches = new LinkedHashMap<>();
        Set<String> used = new HashSet<>();
        before.forEach((path, element) -> {
            String newPath = afterByNode.get(element.node);
            if (newPath != null) {
                matches.put(path, newPath);
                used.add(newPath);
            }
        });
        before.keySet().forEach(path -> {
            if (!matches.containsKey(path) && after.containsKey(path) && used.add(path)) {
                matches.put(path, path);
            }
        });
        return matches;
    }

    private static boolean sameForComparison(ElementSnapshot before, ElementSnapshot after) {
        return before.className.equals(after.className)
                && comparisonProperties(before).equals(comparisonProperties(after));
    }

    private static Map<String, String> comparisonProperties(ElementSnapshot element) {
        boolean testPlan = TestPlan.class.getName().equals(element.className);
        if (!testPlan && element.properties.containsKey(TestElement.ENABLED)) {
            return element.properties;
        }
        Map<String, String> normalized = new LinkedHashMap<>(element.properties);
        normalized.putIfAbsent(TestElement.ENABLED, "true");
        if (testPlan) {
            normalized.putIfAbsent("TestPlan.functional_mode", "false");
            normalized.putIfAbsent("TestPlan.serialize_threadgroups", "false");
            normalized.putIfAbsent("TestPlan.user_define_classpath", "");
        }
        return normalized;
    }

    public static Map<String, ElementSnapshot> snapshot(HashTree tree) {
        return snapshot(tree, false);
    }

    public static Map<String, ElementSnapshot> snapshotWithNodeIdentity(HashTree tree) {
        return snapshot(tree, true);
    }

    private static Map<String, ElementSnapshot> snapshot(HashTree tree, boolean trackNodes) {
        Map<String, ElementSnapshot> result = new LinkedHashMap<>();
        walk(tree, null, result, trackNodes);
        return orderedMap(result);
    }

    public static Map<String, ElementSnapshot> liveSnapshot() {
        GuiPackage gui = GuiPackage.getInstance();
        if (gui == null || gui.getTreeModel() == null) {
            return Map.of();
        }
        AtomicReference<Map<String, ElementSnapshot>> result = new AtomicReference<>(Map.of());
        EdtExecutor.swing().run(() -> {
            gui.updateCurrentNode();
            result.set(snapshot(gui.getTreeModel().getTestPlan()));
        });
        return result.get();
    }

    public static PlanDiff between(Map<String, ElementSnapshot> before, Map<String, ElementSnapshot> after) {
        return new PlanDiff(before == null ? Map.of() : before, after == null ? Map.of() : after);
    }

    public List<ElementChange> added() {
        return added;
    }

    public List<ElementChange> removed() {
        return removed;
    }

    public List<ElementChange> modified() {
        return modified;
    }

    public Map<String, ElementSnapshot> before() {
        return before;
    }

    public Map<String, ElementSnapshot> after() {
        return after;
    }

    private static void walk(HashTree tree, String parentPath, Map<String, ElementSnapshot> result,
                             boolean trackNodes) {
        if (tree == null) {
            return;
        }
        Map<String, Integer> siblingCounts = new LinkedHashMap<>();
        for (Object key : tree.list()) {
            TestElement element = element(key);
            if (element == null) {
                continue;
            }
            String segment = element.getName() == null ? "" : element.getName();
            int occurrence = siblingCounts.merge(segment, 1, Integer::sum);
            if (occurrence > 1) {
                segment += "[" + occurrence + "]";
            }
            String path = parentPath == null || parentPath.isEmpty() ? segment : parentPath + "/" + segment;
            JMeterTreeNode node = trackNodes && key instanceof JMeterTreeNode treeNode ? treeNode : null;
            result.put(path, new ElementSnapshot(element.getClass().getName(), properties(element), node, parentPath));
            walk(tree.getTree(key), path, result, trackNodes);
        }
    }

    private static Map<String, String> properties(TestElement element) {
        Map<String, String> properties = new LinkedHashMap<>();
        PropertyIterator iterator = element.propertyIterator();
        while (iterator.hasNext()) {
            JMeterProperty property = iterator.next();
            String name = property.getName();
            String value = displayProperty(property);
            properties.put(name, value == null ? "" : value);
        }
        return orderedMap(properties);
    }

    public static String displayProperty(JMeterProperty property) {
        return isSensitive(property.getName()) ? "[REDACTED]"
                : SafeText.redactSensitiveValues(property.getStringValue());
    }

    private static <K, V> Map<K, V> orderedMap(Map<K, V> values) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    private static boolean isSensitive(String name) {
        String normalized = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "");
        return SENSITIVE_FIELD_PARTS.stream().anyMatch(normalized::contains);
    }

    private static TestElement element(Object key) {
        return key instanceof JMeterTreeNode ? ((JMeterTreeNode) key).getTestElement()
                : key instanceof TestElement ? (TestElement) key : null;
    }

    public static final class ElementSnapshot {
        private final String className;
        private final Map<String, String> properties;
        private final JMeterTreeNode node;
        private final String parentPath;

        ElementSnapshot(String className, Map<String, String> properties) {
            this(className, properties, null, null);
        }

        private ElementSnapshot(String className, Map<String, String> properties,
                                JMeterTreeNode node, String parentPath) {
            this.className = className;
            this.properties = orderedMap(properties);
            this.node = node;
            this.parentPath = parentPath;
        }

        public String className() {
            return className;
        }

        public Map<String, String> properties() {
            return properties;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof ElementSnapshot)) {
                return false;
            }
            ElementSnapshot that = (ElementSnapshot) other;
            return className.equals(that.className) && properties.equals(that.properties);
        }

        @Override
        public int hashCode() {
            return className.hashCode() * 31 + properties.hashCode();
        }
    }

    public static final class ElementChange {
        private final String path;
        private final String className;
        private final Map<String, String> beforeProperties;
        private final Map<String, String> afterProperties;

        private ElementChange(String path, String className, Map<String, String> beforeProperties,
                              Map<String, String> afterProperties) {
            this.path = path;
            this.className = className;
            this.beforeProperties = orderedMap(beforeProperties);
            this.afterProperties = orderedMap(afterProperties);
        }

        private static ElementChange element(String path, ElementSnapshot snapshot) {
            return new ElementChange(path, snapshot.className, Map.of(), snapshot.properties);
        }

        private static ElementChange removed(String path, ElementSnapshot snapshot) {
            return new ElementChange(path, snapshot.className, snapshot.properties, Map.of());
        }

        private static ElementChange modified(String path, ElementSnapshot before, ElementSnapshot after) {
            return new ElementChange(path, before.className,
                    comparisonProperties(before), comparisonProperties(after));
        }

        public String path() { return path; }
        public String className() { return className; }
        public String guiClass() {
            return afterProperties.getOrDefault(TestElement.GUI_CLASS,
                    beforeProperties.getOrDefault(TestElement.GUI_CLASS, ""));
        }
        public boolean isResponseAssertion() {
            return className.equals("org.apache.jmeter.assertions.ResponseAssertion")
                    && guiClass().equals("org.apache.jmeter.assertions.gui.AssertionGui");
        }
        public boolean isResultListener() { return RESULT_LISTENER_GUI_CLASSES.contains(guiClass()); }
        public Map<String, String> beforeProperties() { return beforeProperties; }
        public Map<String, String> afterProperties() { return afterProperties; }
    }
}
