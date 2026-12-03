package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.JMeterGUIComponent;
import org.apache.jmeter.gui.tree.JMeterTreeListener;
import org.apache.jmeter.gui.tree.JMeterTreeNode;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.ThreadGroup;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TreeNavigationButtonsTest {

    @Mock
    private GuiPackage guiPackage;

    @Mock
    private JMeterTreeListener treeListener;

    @Mock
    private JTree jTree;

    @Mock
    private JMeterTreeNode currentNode;

    @Mock
    private JMeterTreeNode parentNode;

    @Test
    void testConstructorAndGetters() {
        TreeNavigationButtons buttons = new TreeNavigationButtons();
        assertNotNull(buttons.getUpButton());
        assertNotNull(buttons.getDownButton());
    }

    @Test
    void testSetUpButtonActionListener_GuiPackageNull() {
        TreeNavigationButtons buttons = new TreeNavigationButtons();
        try (MockedStatic<GuiPackage> guiPackageMockedStatic = mockStatic(GuiPackage.class)) {
            guiPackageMockedStatic.when(GuiPackage::getInstance).thenReturn(null);

            // This should not throw any exception
            assertDoesNotThrow(buttons::setUpButtonActionListener);
            assertFalse(buttons.getUpButton().isEnabled());
            assertFalse(buttons.getDownButton().isEnabled());
        }
    }

    @Test
    void testSetUpButtonActionListener_WithGuiPackage() {
        TreeNavigationButtons buttons = new TreeNavigationButtons();
        try (MockedStatic<GuiPackage> guiPackageMockedStatic = mockStatic(GuiPackage.class)) {
            guiPackageMockedStatic.when(GuiPackage::getInstance).thenReturn(guiPackage);
            when(guiPackage.getTreeListener()).thenReturn(treeListener);
            when(treeListener.getJTree()).thenReturn(jTree);
            when(treeListener.getCurrentNode()).thenReturn(currentNode);
            when(currentNode.getParent()).thenReturn(parentNode);
            when(currentNode.getName()).thenReturn("Child Node");
            when(currentNode.getStaticLabel()).thenReturn("HTTP Request");

            assertDoesNotThrow(buttons::setUpButtonActionListener);
            assertTrue(buttons.getUpButton().isEnabled());
        }
    }

    @Test
    void bothButtonsAreDisabledWhenTheTreeSelectionIsCleared() {
        TreeNavigationButtons buttons = new TreeNavigationButtons();
        try (MockedStatic<GuiPackage> gui = mockStatic(GuiPackage.class)) {
            gui.when(GuiPackage::getInstance).thenReturn(guiPackage);
            when(guiPackage.getTreeListener()).thenReturn(treeListener);
            when(treeListener.getJTree()).thenReturn(jTree);
            when(jTree.isSelectionEmpty()).thenReturn(true);

            buttons.setUpButtonActionListener();

            assertFalse(buttons.getUpButton().isEnabled());
            assertFalse(buttons.getDownButton().isEnabled());
        }
    }

    @Test
    void downTracksModelEditsWithoutASelectionEvent() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JMeterTreeNode plan = new JMeterTreeNode(new TestPlan(), null);
            ThreadGroup group = new ThreadGroup();
            JMeterTreeNode lastLeaf = new JMeterTreeNode(group, null);
            plan.add(lastLeaf);
            DefaultTreeModel model = new DefaultTreeModel(plan);
            JTree tree = new JTree(model);
            TreePath selection = new TreePath(lastLeaf.getPath());
            tree.setSelectionPath(selection);
            try (MockedStatic<GuiPackage> gui = mockStatic(GuiPackage.class)) {
                gui.when(GuiPackage::getInstance).thenReturn(guiPackage);
                when(guiPackage.getTreeListener()).thenReturn(treeListener);
                when(treeListener.getJTree()).thenReturn(tree);
                when(treeListener.getCurrentNode()).thenReturn(lastLeaf);
                JMeterGUIComponent groupGui = mock(JMeterGUIComponent.class);
                when(guiPackage.getGui(group)).thenReturn(groupGui);
                when(groupGui.getStaticLabel()).thenReturn("Thread Group");
                TreeNavigationButtons buttons = new TreeNavigationButtons();
                buttons.setUpButtonActionListener();
                assertFalse(buttons.getDownButton().isEnabled());

                JMeterTreeNode child = new JMeterTreeNode(new TestPlan(), null);
                model.insertNodeInto(child, lastLeaf, 0);
                assertEquals(selection, tree.getSelectionPath());
                assertTrue(buttons.getDownButton().isEnabled());

                model.removeNodeFromParent(child);
                assertEquals(selection, tree.getSelectionPath());
                assertFalse(buttons.getDownButton().isEnabled());
            }
        });
    }

    @Test
    void testSetDownButtonActionListener_GuiPackageNull() {
        TreeNavigationButtons buttons = new TreeNavigationButtons();
        assertDoesNotThrow(buttons::setDownButtonActionListener);

        // Click the down button and ensure it doesn't crash when GuiPackage is null
        JButton downButton = buttons.getDownButton();
        try (MockedStatic<GuiPackage> guiPackageMockedStatic = mockStatic(GuiPackage.class)) {
            guiPackageMockedStatic.when(GuiPackage::getInstance).thenReturn(null);

            for (ActionListener al : downButton.getActionListeners()) {
                assertDoesNotThrow(() -> al.actionPerformed(new ActionEvent(downButton, ActionEvent.ACTION_PERFORMED, "down")));
            }
        }
    }
}
