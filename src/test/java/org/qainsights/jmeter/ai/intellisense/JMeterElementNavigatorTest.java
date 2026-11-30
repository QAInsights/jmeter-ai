package org.qainsights.jmeter.ai.intellisense;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import org.junit.jupiter.api.Test;

class JMeterElementNavigatorTest {

    @Test
    void selectsExactNodeByNameAndPathWhenDuplicateNamesExist() {
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("Test Plan");
        DefaultMutableTreeNode smoke = new DefaultMutableTreeNode("Smoke Thread Group");
        DefaultMutableTreeNode soak = new DefaultMutableTreeNode("Soak Thread Group");
        DefaultMutableTreeNode smokeLogin = new DefaultMutableTreeNode("Login API");
        DefaultMutableTreeNode soakLogin = new DefaultMutableTreeNode("Login API");
        smoke.add(smokeLogin);
        soak.add(soakLogin);
        root.add(smoke);
        root.add(soak);

        JTree tree = new JTree(new DefaultTreeModel(root));
        tree.collapsePath(new TreePath(new Object[]{root, soak}));

        ElementMention target = new ElementMention(
                "Login API", "JMeter Element", "Test Plan / Soak Thread Group");

        assertTrue(JMeterElementNavigator.selectNode(root, tree, target));
        assertSame(soakLogin, tree.getLastSelectedPathComponent());
        assertTrue(tree.isExpanded(new TreePath(new Object[]{root, soak})));
    }

    @Test
    void fallsBackToUniqueNameWhenNodeMovedToDifferentPath() {
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("Test Plan");
        DefaultMutableTreeNode group = new DefaultMutableTreeNode("Checkout Group");
        DefaultMutableTreeNode checkout = new DefaultMutableTreeNode("Checkout Request");
        group.add(checkout);
        root.add(group);

        JTree tree = new JTree(new DefaultTreeModel(root));
        ElementMention movedTarget = new ElementMention(
                "Checkout Request", "JMeter Element", "Test Plan / Old Group");

        assertTrue(JMeterElementNavigator.selectNode(root, tree, movedTarget));
        assertEquals(checkout, tree.getLastSelectedPathComponent());
    }


    @Test
    void hiddenDuplicateWrapperSelectsVisibleTestPlanChild() {
        DefaultMutableTreeNode hiddenRoot = new DefaultMutableTreeNode("Test Plan");
        DefaultMutableTreeNode visiblePlan = new DefaultMutableTreeNode("Test Plan");
        hiddenRoot.add(visiblePlan);
        JTree tree = new JTree(new DefaultTreeModel(hiddenRoot));
        tree.setRootVisible(false);

        assertTrue(JMeterElementNavigator.selectNode(
                hiddenRoot, tree, new ElementMention("Test Plan", "Test Plan", "")));
        assertSame(visiblePlan, tree.getLastSelectedPathComponent());
    }


    @Test
    void sameNamedChildDoesNotStealExactParentSelection() {
        DefaultMutableTreeNode hiddenRoot = new DefaultMutableTreeNode("Test Plan");
        DefaultMutableTreeNode visiblePlan = new DefaultMutableTreeNode("Test Plan");
        DefaultMutableTreeNode parent = new DefaultMutableTreeNode("Login API");
        DefaultMutableTreeNode child = new DefaultMutableTreeNode("Login API");
        parent.add(child);
        visiblePlan.add(parent);
        hiddenRoot.add(visiblePlan);
        JTree tree = new JTree(new DefaultTreeModel(hiddenRoot));
        tree.setRootVisible(false);

        assertTrue(JMeterElementNavigator.selectNode(hiddenRoot, tree,
                new ElementMention("Login API", "JMeter Element", "Test Plan")));
        assertSame(parent, tree.getLastSelectedPathComponent());
    }

    @Test
    void returnsFalseWhenNodeDoesNotExistOrTargetIsNull() {
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("Test Plan");
        JTree tree = new JTree(new DefaultTreeModel(root));

        assertFalse(JMeterElementNavigator.selectNode(root, tree, null));
        assertFalse(JMeterElementNavigator.selectNode(
                root, tree, new ElementMention("Missing", "HTTP Request", "Test Plan")));
    }
}
