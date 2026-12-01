package org.qainsights.jmeter.ai.intellisense;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;
import javax.swing.tree.TreeNode;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestElement;

/**
 * Supplies live test-plan elements for @ mention completion. The tree is read
 * on every query so renames, additions, deletions, and newly opened plans are
 * reflected without maintaining a stale index.
 */
public class JMeterElementIntellisenseProvider {

    private static final int DEFAULT_LIMIT = 6;

    private final Supplier<TreeNode> rootSupplier;
    private final int limit;

    public JMeterElementIntellisenseProvider(Supplier<TreeNode> rootSupplier) {
        this(rootSupplier, DEFAULT_LIMIT);
    }

    JMeterElementIntellisenseProvider(Supplier<TreeNode> rootSupplier, int limit) {
        this.rootSupplier = rootSupplier;
        this.limit = limit;
    }

    public static JMeterElementIntellisenseProvider live() {
        return new JMeterElementIntellisenseProvider(() -> {
            try {
                GuiPackage gui = GuiPackage.getInstance();
                if (gui == null || gui.getTreeModel() == null) {
                    return null;
                }
                Object root = gui.getTreeModel().getRoot();
                return root instanceof TreeNode treeNode ? treeNode : null;
            } catch (RuntimeException e) {
                return null;
            }
        });
    }

    public List<ElementMention> suggestions(String query) {
        List<ElementMention> all = allElements();
        String normalized = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return all.stream().limit(limit).toList();
        }

        record Ranked(ElementMention mention, int rank, int index) {
        }
        List<Ranked> ranked = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            ElementMention mention = all.get(i);
            String name = mention.name().toLowerCase(Locale.ROOT);
            String type = mention.type().toLowerCase(Locale.ROOT);
            String path = mention.path().toLowerCase(Locale.ROOT);
            int rank = -1;
            if (name.startsWith(normalized)) {
                rank = 0;
            } else if (name.contains(normalized)) {
                rank = 1;
            } else if (type.contains(normalized)) {
                rank = 2;
            } else if (path.contains(normalized)) {
                rank = 3;
            }
            if (rank >= 0) {
                ranked.add(new Ranked(mention, rank, i));
            }
        }
        return ranked.stream()
                .sorted(Comparator.comparingInt(Ranked::rank).thenComparingInt(Ranked::index))
                .limit(limit)
                .map(Ranked::mention)
                .toList();
    }

    /** Resolves an exact typed mention only when the name is unambiguous. */
    public Optional<ElementMention> exactMatch(String typedName) {
        if (typedName == null || typedName.isBlank()) {
            return Optional.empty();
        }
        String normalized = typedName.trim().toLowerCase(Locale.ROOT);
        List<ElementMention> matches = allElements().stream()
                .filter(mention -> mention.name().toLowerCase(Locale.ROOT).equals(normalized))
                .toList();
        return matches.size() == 1 ? Optional.of(matches.get(0)) : Optional.empty();
    }

    public List<ElementMention> allElements() {
        List<ElementMention> elements = new ArrayList<>();
        TreeNode root = rootSupplier == null ? null : rootSupplier.get();
        if (root != null) {
            collect(root, "", elements);
        }
        return elements;
    }

    private void collect(TreeNode node, String parentPath, List<ElementMention> elements) {
        String name = nodeName(node);
        String childPath = appendPath(parentPath, name);
        boolean syntheticDuplicate = "Test Plan".equals(name) && !parentPath.isBlank()
                && parentPath.substring(parentPath.lastIndexOf('/') + 1).trim().equals(name);
        if (!name.isBlank() && !syntheticDuplicate) {
            TestElement element = testElement(node);
            String type = element == null ? "JMeter Element" : friendlyType(element);
            elements.add(new ElementMention(name, type, parentPath));
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            TreeNode child = node.getChildAt(i);
            if (child != null) {
                collect(child, childPath, elements);
            }
        }
    }

    /** Appends a tree node while collapsing duplicate synthetic wrapper nodes. */
    private static String appendPath(String parentPath, String name) {
        if (name.isBlank()) {
            return parentPath;
        }
        if (parentPath.isBlank()) {
            return name;
        }
        String leaf = parentPath.substring(parentPath.lastIndexOf('/') + 1).trim();
        if (leaf.equals(name)) {
            return parentPath;
        }
        return parentPath + " / " + name;
    }

    private static String nodeName(TreeNode node) {
        if (node instanceof JMeterTreeNode jmeterNode) {
            String name = jmeterNode.getName();
            return name == null ? "" : name.trim();
        }
        String value = node.toString();
        return value == null ? "" : value.trim();
    }

    private static TestElement testElement(TreeNode node) {
        return node instanceof JMeterTreeNode jmeterNode ? jmeterNode.getTestElement() : null;
    }

    static String friendlyType(TestElement element) {
        String guiClass = element.getPropertyAsString(TestElement.GUI_CLASS);
        String simple = guiClass == null || guiClass.isBlank()
                ? element.getClass().getSimpleName()
                : guiClass.substring(guiClass.lastIndexOf('.') + 1);
        if (simple.endsWith("Gui")) {
            simple = simple.substring(0, simple.length() - 3);
        }
        return switch (simple) {
            case "HttpTestSample" -> "HTTP Request";
            case "GraphQLHTTPSampler" -> "GraphQL HTTP Request";
            case "TestPlan" -> "Test Plan";
            case "ThreadGroup" -> "Thread Group";
            case "TransactionController" -> "Transaction Controller";
            case "ResponseAssertion", "Assertion" -> "Response Assertion";
            case "JSR223PostProcessor" -> "JSR223 PostProcessor";
            case "JSR223PreProcessor" -> "JSR223 PreProcessor";
            case "JSR223Sampler" -> "JSR223 Sampler";
            case "CSVDataSet" -> "CSV Data Set";
            default -> humanize(simple);
        };
    }

    private static String humanize(String value) {
        if (value == null || value.isBlank()) {
            return "JMeter Element";
        }
        String spaced = value
                .replace("Proxy", "")
                .replaceAll("([a-z])([A-Z])", "$1 $2")
                .replaceAll("([A-Z]+)([A-Z][a-z])", "$1 $2")
                .trim();
        return spaced
                .replace("Http", "HTTP")
                .replace("Jsr", "JSR")
                .replace("Csv", "CSV")
                .replace("Json", "JSON")
                .replace("Xpath", "XPath")
                .replace("Jdbc", "JDBC")
                .replace("Ftp", "FTP")
                .replace("Tcp", "TCP")
                .replace("Jms", "JMS");
    }
}
