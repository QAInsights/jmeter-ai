package org.qainsights.jmeter.ai.gui;

import java.util.List;
import java.util.stream.IntStream;

import javax.swing.JComponent;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.border.Border;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;

import org.apache.jmeter.config.ConfigTestElement;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeListener;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.qainsights.jmeter.ai.utils.AiConfig;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link TreeActivityGlowController}, using {@code MockedStatic}
 * for {@code GuiPackage} (per {@code TreeNavigationButtonsTest}'s established
 * pattern) and a real {@link JTree}/{@link JMeterTreeNode} tree so renderer
 * installation and row-bounds lookups exercise real Swing tree behavior.
 */
class TreeActivityGlowControllerTest {

    private static JMeterTreeNode node(String name) {
        ConfigTestElement element = new ConfigTestElement();
        element.setName(name);
        return new JMeterTreeNode(element, null);
    }

    private static JTree realTreeFor(JMeterTreeNode wrapperRoot) {
        return new JTree(new DefaultTreeModel(wrapperRoot));
    }

    @Test
    void handleToolCallStarted_guiPackageNull_doesNotThrowAndDoesNotStartAnimating() {
        TreeActivityGlowController controller = new TreeActivityGlowController();
        try (MockedStatic<GuiPackage> mocked = mockStatic(GuiPackage.class)) {
            mocked.when(GuiPackage::getInstance).thenReturn(null);

            assertDoesNotThrow(() -> controller.handleToolCallStarted(null));
            assertFalse(controller.isAnimating());
        }
    }

    @Test
    void handleToolCallStarted_treeModelNull_doesNotThrow() {
        TreeActivityGlowController controller = new TreeActivityGlowController();
        GuiPackage gui = mock(GuiPackage.class);
        when(gui.getTreeModel()).thenReturn(null);
        try (MockedStatic<GuiPackage> mocked = mockStatic(GuiPackage.class)) {
            mocked.when(GuiPackage::getInstance).thenReturn(gui);

            assertDoesNotThrow(() -> controller.handleToolCallStarted("Test Plan"));
            assertFalse(controller.isAnimating());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void handleToolCallStarted_validSetup_installsRendererAndAnimatesUnlessReduceMotion(boolean reduceMotion) {
        JMeterTreeNode wrapperRoot = new JMeterTreeNode();
        JMeterTreeNode testPlan = node("Test Plan");
        wrapperRoot.add(testPlan);
        JTree tree = realTreeFor(wrapperRoot);

        GuiPackage gui = mock(GuiPackage.class);
        JMeterTreeModel model = mock(JMeterTreeModel.class);
        JMeterTreeListener listener = mock(JMeterTreeListener.class);
        when(gui.getTreeModel()).thenReturn(model);
        when(model.getRoot()).thenReturn(wrapperRoot);
        when(gui.getTreeListener()).thenReturn(listener);
        when(listener.getJTree()).thenReturn(tree);

        TreeActivityGlowController controller = new TreeActivityGlowController();
        try (MockedStatic<GuiPackage> mocked = mockStatic(GuiPackage.class);
             MockedStatic<AiConfig> config = mockStatic(AiConfig.class)) {
            mocked.when(GuiPackage::getInstance).thenReturn(gui);
            config.when(() -> AiConfig.getProperty(MotionPreference.REDUCE_MOTION_KEY, "false"))
                    .thenReturn(Boolean.toString(reduceMotion));

            controller.handleToolCallStarted(null);

            assertTrue(tree.getCellRenderer() instanceof AgentActivityCellRenderer);
            assertSame(tree, controller.getInstalledTree());
            assertEquals(!reduceMotion, controller.isAnimating());
        } finally {
            controller.handleRunFinished();
        }
    }

    @Test
    void handleToolCallStarted_calledTwice_installsRendererOnlyOnce() {
        JMeterTreeNode wrapperRoot = new JMeterTreeNode();
        JMeterTreeNode testPlan = node("Test Plan");
        wrapperRoot.add(testPlan);
        JTree tree = realTreeFor(wrapperRoot);

        GuiPackage gui = mock(GuiPackage.class);
        JMeterTreeModel model = mock(JMeterTreeModel.class);
        JMeterTreeListener listener = mock(JMeterTreeListener.class);
        when(gui.getTreeModel()).thenReturn(model);
        when(model.getRoot()).thenReturn(wrapperRoot);
        when(gui.getTreeListener()).thenReturn(listener);
        when(listener.getJTree()).thenReturn(tree);

        TreeActivityGlowController controller = new TreeActivityGlowController();
        try (MockedStatic<GuiPackage> mocked = mockStatic(GuiPackage.class)) {
            mocked.when(GuiPackage::getInstance).thenReturn(gui);

            controller.handleToolCallStarted(null);
            Object firstRenderer = tree.getCellRenderer();
            controller.handleToolCallStarted("Test Plan");

            assertSame(firstRenderer, tree.getCellRenderer());
        } finally {
            controller.handleRunFinished();
        }
    }

    @Test
    void reducedMotionCommitHighlightsCollapsedAncestorWithoutStartingAnimation() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JMeterTreeNode root = new JMeterTreeNode();
            JMeterTreeNode parent = node("Controller");
            JMeterTreeNode accepted = node("Accepted");
            root.add(parent);
            parent.add(accepted);
            JTree tree = realTreeFor(root);
            tree.collapsePath(new TreePath(parent.getPath()));
            GuiPackage gui = mock(GuiPackage.class);
            JMeterTreeListener listener = mock(JMeterTreeListener.class);
            when(gui.getTreeListener()).thenReturn(listener);
            when(listener.getJTree()).thenReturn(tree);
            var controller = new TreeActivityGlowController();
            try (MockedStatic<GuiPackage> mocked = mockStatic(GuiPackage.class);
                 MockedStatic<AiConfig> config = mockStatic(AiConfig.class)) {
                mocked.when(GuiPackage::getInstance).thenReturn(gui);
                config.when(() -> AiConfig.getProperty(MotionPreference.REDUCE_MOTION_KEY, "false"))
                        .thenReturn("true");
                controller.handlePlanApplied(List.of(accepted));
                controller.handleRunFinished();
                assertSame(parent, controller.visibleNodeOrAncestor(accepted));
                assertFalse(controller.isAnimating());
                assertInstanceOf(AgentActivityCellRenderer.class, tree.getCellRenderer());
            } finally {
                controller.clear();
            }
        });
    }

    @Test
    void allRowsInALargeCommitGlowTogether() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var root = node("Root");
            var accepted = IntStream.range(0, 14).mapToObj(i -> node("Accepted " + i)).toList();
            accepted.forEach(root::add);
            var unchanged = node("Unchanged");
            root.add(unchanged);
            JTree tree = realTreeFor(root);
            GuiPackage gui = mock(GuiPackage.class);
            JMeterTreeListener listener = mock(JMeterTreeListener.class);
            when(gui.getTreeListener()).thenReturn(listener);
            when(listener.getJTree()).thenReturn(tree);
            var controller = new TreeActivityGlowController();
            try (MockedStatic<GuiPackage> mocked = mockStatic(GuiPackage.class)) {
                mocked.when(GuiPackage::getInstance).thenReturn(gui);
                controller.handlePlanApplied(accepted);
                Border inactive = renderedBorder(tree, unchanged);
                for (JMeterTreeNode node : accepted) {
                    assertNotSame(inactive, renderedBorder(tree, node), node.getName());
                }
                controller.clear();
                for (JMeterTreeNode node : accepted) {
                    assertSame(inactive, renderedBorder(tree, node), node.getName());
                }
            } finally {
                controller.clear();
            }
        });
    }

    private static Border renderedBorder(JTree tree, JMeterTreeNode node) {
        int row = tree.getRowForPath(new TreePath(node.getPath()));
        assertTrue(row >= 0);
        return ((JComponent) tree.getCellRenderer()
                .getTreeCellRendererComponent(tree, node, false, false, true, row, false)).getBorder();
    }

    @Test
    void handleRunFinished_withNothingStarted_doesNotThrow() {
        TreeActivityGlowController controller = new TreeActivityGlowController();
        assertDoesNotThrow(controller::handleRunFinished);
        assertFalse(controller.isAnimating());
    }

    @Test
    void onToolCallStarted_andOnRunFinished_areSafeToCallFromAnyThread() {
        TreeActivityGlowController controller = new TreeActivityGlowController();
        try (MockedStatic<GuiPackage> mocked = mockStatic(GuiPackage.class)) {
            mocked.when(GuiPackage::getInstance).thenReturn(null);

            assertDoesNotThrow(() -> controller.onToolCallStarted("Test Plan"));
            assertDoesNotThrow(controller::onRunFinished);
        }
    }

    @Test
    void peekActivityListener_notifiesWithoutMainTreeAndClearsOnFinish() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JMeterTreeNode wrapperRoot = new JMeterTreeNode();
            JMeterTreeNode testPlan = node("Test Plan");
            JMeterTreeNode child = node("Login Request");
            testPlan.add(child);
            wrapperRoot.add(testPlan);

            GuiPackage gui = mock(GuiPackage.class);
            JMeterTreeModel model = mock(JMeterTreeModel.class);
            when(gui.getTreeModel()).thenReturn(model);
            when(model.getRoot()).thenReturn(wrapperRoot);
            when(gui.getTreeListener()).thenReturn(null);

            List<JMeterTreeNode> events = new java.util.ArrayList<>();
            TreeActivityGlowController controller = new TreeActivityGlowController();
            controller.setPeekActivityListener(events::add);

            try (MockedStatic<GuiPackage> mocked = mockStatic(GuiPackage.class)) {
                mocked.when(GuiPackage::getInstance).thenReturn(gui);

                controller.handleToolCallStarted("Test Plan/Login Request");
                assertEquals(1, events.size());
                assertSame(child, events.get(0));

                controller.handlePlanApplied(List.of(testPlan));
                assertEquals(2, events.size());
                assertSame(testPlan, events.get(1));

                controller.handleRunFinished();
                assertEquals(3, events.size());
                assertNull(events.get(2));

                controller.handleToolCallStarted("Test Plan/Login Request");
                controller.clear();
                assertEquals(5, events.size());
                assertNull(events.get(4));
            }
        });
    }
}
