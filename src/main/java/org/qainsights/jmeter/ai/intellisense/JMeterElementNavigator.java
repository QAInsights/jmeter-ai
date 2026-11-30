package org.qainsights.jmeter.ai.intellisense;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import javax.swing.JTree;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestElement;

/**
 * Resolves an {@link ElementMention} back to its live JMeter test-plan node
 * and selects it in the JMeter tree, expanding collapsed ancestors as needed.
 */
public final class JMeterElementNavigator {

    private JMeterElementNavigator() {
    }

    /** Navigates to the mentioned element in the active JMeter GUI tree. */
    public static boolean selectLive(ElementMention target) {
        if (target == null) {
            return false;
        }
        try {
            GuiPackage gui = GuiPackage.getInstance();
            if (gui == null || gui.getTreeModel() == null || gui.getTreeListener() == null) {
                return false;
            }
            JTree tree = gui.getTreeListener().getJTree();
            Object root = gui.getTreeModel().getRoot();
            if (tree == null || !(root instanceof TreeNode rootNode)) {
                return false;
            }
            return selectNode(rootNode, tree, target);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Selects the best-matching node for {@code target} in the provided tree. */
    public static boolean selectNode(TreeNode root, JTree tree, ElementMention target) {
        if (root == null || tree == null || target == null) {
            return false;
        }
        Optional<TreeNode> match = findNode(root, target);
        if (match.isEmpty()) {
            return false;
        }
        TreeNode selected = visibleMatch(match.get(), tree);
        TreePath treePath = toTreePath(selected);
        TreePath parentPath = treePath.getParentPath();
        if (parentPath != null) {
            tree.expandPath(parentPath);
        }
        tree.setSelectionPath(treePath);
        tree.scrollPathToVisible(treePath);
        return true;
    }

    /**
     * Finds the matching node in priority order:
     * exact (name + path + type), then (name + path), then (name + type),
     * then unique name match.
     */
    public static Optional<TreeNode> findNode(TreeNode root, ElementMention target) {
        if (root == null || target == null || target.name() == null || target.name().isBlank()) {
            return Optional.empty();
        }
        List<IndexedNode> all = new ArrayList<>();
        collect(root, "", all);

        String targetName = normalize(target.name());
        String targetType = normalize(target.type());
        String targetPath = normalizePath(target.path());

        Optional<TreeNode> exact = all.stream()
                .filter(n -> n.name.equals(targetName) && n.path.equals(targetPath) && n.type.equals(targetType))
                .map(IndexedNode::node)
                .findFirst();
        if (exact.isPresent()) {
            return exact;
        }

        Optional<TreeNode> byNameAndPath = all.stream()
                .filter(n -> n.name.equals(targetName) && n.path.equals(targetPath))
                .map(IndexedNode::node)
                .findFirst();
        if (byNameAndPath.isPresent()) {
            return byNameAndPath;
        }

        List<TreeNode> byNameAndType = all.stream()
                .filter(n -> n.name.equals(targetName) && n.type.equals(targetType))
                .map(IndexedNode::node)
                .toList();
        if (byNameAndType.size() == 1) {
            return Optional.of(byNameAndType.get(0));
        }

        List<TreeNode> byName = all.stream()
                .filter(n -> n.name.equals(targetName))
                .map(IndexedNode::node)
                .toList();
        return byName.size() == 1 ? Optional.of(byName.get(0)) : Optional.empty();
    }

    private static void collect(TreeNode node, String parentPath, List<IndexedNode> results) {
        String name = nodeName(node);
        String childPath = appendPath(parentPath, name);
        boolean syntheticDuplicate = "Test Plan".equals(name) && !parentPath.isBlank()
                && parentPath.substring(parentPath.lastIndexOf('/') + 1).trim().equals(name);
        if (!name.isBlank() && !syntheticDuplicate) {
            TestElement element = node instanceof JMeterTreeNode jmeterNode ? jmeterNode.getTestElement() : null;
            String type = element == null ? "JMeter Element" : JMeterElementIntellisenseProvider.friendlyType(element);
            results.add(new IndexedNode(node, normalize(name), normalize(type), normalizePath(parentPath)));
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            TreeNode child = node.getChildAt(i);
            if (child != null) {
                collect(child, childPath, results);
            }
        }
    }

    private static TreeNode visibleMatch(TreeNode match, JTree tree) {
        if (tree == null || tree.isRootVisible() || match == null || match.getChildCount() == 0
                || tree.getModel() == null || tree.getModel().getRoot() != match) {
            return match;
        }
        TreeNode child = match.getChildAt(0);
        return child != null && nodeName(child).equals(nodeName(match)) ? child : match;
    }

    private static TreePath toTreePath(TreeNode node) {
        if (node instanceof JMeterTreeNode jmeterNode) {
            return new TreePath(jmeterNode.getPath());
        }
        List<TreeNode> chain = new ArrayList<>();
        for (TreeNode current = node; current != null; current = current.getParent()) {
            chain.add(current);
        }
        Collections.reverse(chain);
        return new TreePath(chain.toArray());
    }

    private static String appendPath(String parentPath, String name) {
        if (name.isBlank()) {
            return parentPath;
        }
        if (parentPath.isBlank()) {
            return name;
        }
        String leaf = parentPath.substring(parentPath.lastIndexOf('/') + 1).trim();
        return leaf.equals(name) ? parentPath : parentPath + " / " + name;
    }

    private static String nodeName(TreeNode node) {
        if (node instanceof JMeterTreeNode jmeterNode) {
            String name = jmeterNode.getName();
            return name == null ? "" : name.trim();
        }
        String value = node.toString();
        return value == null ? "" : value.trim();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizePath(String path) {
        String normalized = normalize(path);
        return "test plan root".equals(normalized) ? "" : normalized;
    }

    private record IndexedNode(TreeNode node, String name, String type, String path) {
    }
}
