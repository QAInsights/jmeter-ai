package org.qainsights.jmeter.ai.gui;

import javax.swing.JSplitPane;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.util.function.Supplier;

final class AgentViewLayout {
    private final Container contentPane;
    private final Supplier<Component> workspaceLocator;
    private Component workspace;
    private Component panel;
    private Component restoredWorkspace;
    private JSplitPane restoreSplit;
    private int restoreRightWidth;

    AgentViewLayout(Container contentPane, Supplier<Component> workspaceLocator) {
        this.contentPane = contentPane;
        this.workspaceLocator = workspaceLocator;
    }

    boolean canEnter() {
        Component locatedWorkspace = workspaceLocator.get();
        if (locatedWorkspace == null || !SwingUtilities.isDescendingFrom(locatedWorkspace, contentPane)) {
            return false;
        }
        Container parent = locatedWorkspace.getParent();
        return parent instanceof JSplitPane || parent != null && parent.getLayout() instanceof BorderLayout;
    }

    boolean enter(Component panel) {
        if (panel == null || panel.getParent() != null || !canEnter()) {
            return false;
        }
        Component locatedWorkspace = workspaceLocator.get();
        restoreSplit = null;
        restoreRightWidth = 0;
        restoredWorkspace = null;
        Container workspaceParent = locatedWorkspace.getParent();
        if (workspaceParent instanceof JSplitPane split && split.getLeftComponent() == locatedWorkspace) {
            Component right = split.getRightComponent();
            if (right != null && right.getWidth() > 0) {
                restoreSplit = split;
                restoreRightWidth = right.getWidth();
            }
        }
        if (!SidePanelDock.replace(locatedWorkspace, panel)) {
            restoreSplit = null;
            restoreRightWidth = 0;
            return false;
        }
        workspace = locatedWorkspace;
        this.panel = panel;
        fitPanel();
        return true;
    }

    void fitPanel() {
        if (!isActive()) {
            return;
        }
        Container parent = panel.getParent();
        if (parent instanceof JSplitPane split && split.getLeftComponent() == panel && split.getWidth() > 0) {
            int minimumWidth = panel.getMinimumSize().width;
            if (split.getDividerLocation() < minimumWidth) {
                split.setDividerLocation(Math.min(minimumWidth, split.getWidth() - split.getDividerSize()));
            }
        }
    }

    boolean exit() {
        if (!isActive()) {
            return false;
        }
        Component restored = workspace;
        if (panel.getParent() == null) {
            contentPane.add(restored, BorderLayout.CENTER);
            contentPane.revalidate();
            contentPane.repaint();
        } else if (!SidePanelDock.replace(panel, restored)) {
            return false;
        }
        restoredWorkspace = restored;
        workspace = null;
        panel = null;
        settleSplit();
        return true;
    }

    void settleSplit() {
        if (restoreSplit != null && restoredWorkspace != null
                && restoreSplit.getLeftComponent() == restoredWorkspace && restoreSplit.getWidth() > 0) {
            int available = restoreSplit.getWidth() - restoreSplit.getDividerSize();
            int divider = Math.max(available - restoreRightWidth, available / 2);
            restoreSplit.setDividerLocation(Math.max(0, divider));
        }
    }

    boolean isActive() {
        return workspace != null;
    }
}
