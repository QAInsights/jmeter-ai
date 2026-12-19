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
        if (!SidePanelDock.replace(locatedWorkspace, panel)) {
            return false;
        }
        workspace = locatedWorkspace;
        this.panel = panel;
        Container parent = panel.getParent();
        if (parent instanceof JSplitPane split && split.getLeftComponent() == panel && split.getWidth() > 0) {
            int minimumWidth = panel.getMinimumSize().width;
            if (split.getDividerLocation() < minimumWidth) {
                split.setDividerLocation(Math.min(minimumWidth, split.getWidth() - split.getDividerSize()));
            }
        }
        return true;
    }

    boolean exit() {
        if (!isActive()) {
            return false;
        }
        if (panel.getParent() == null) {
            contentPane.add(workspace, BorderLayout.CENTER);
            contentPane.revalidate();
            contentPane.repaint();
        } else if (!SidePanelDock.replace(panel, workspace)) {
            return false;
        }
        workspace = null;
        panel = null;
        return true;
    }

    boolean isActive() {
        return workspace != null;
    }
}
