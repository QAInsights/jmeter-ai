package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.Test;

import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class AgentViewLayoutTest {

    @Test
    void enteringAndExitingAtCenterRestoresWorkspaceInstance() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            try {
                JPanel workspace = new JPanel();
                JPanel panel = new JPanel();
                frame.getContentPane().add(workspace, BorderLayout.CENTER);
                AgentViewLayout layout = new AgentViewLayout(frame.getContentPane(), () -> workspace);

                assertTrue(layout.canEnter());
                assertTrue(layout.enter(panel));
                assertSame(panel, center(frame.getContentPane()));
                assertTrue(layout.isActive());
                assertTrue(layout.exit());
                assertSame(workspace, center(frame.getContentPane()));
                assertFalse(layout.isActive());
            } finally {
                frame.dispose();
            }
        });
    }

    @Test
    void enteringBesideCliSplitRestoresWorkspaceAndSurvivesCliUndock() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            try {
                JPanel workspace = new JPanel();
                JPanel cli = new JPanel();
                JPanel panel = new JPanel();
                frame.getContentPane().add(workspace, BorderLayout.CENTER);
                JSplitPane cliSplit = SidePanelDock.dock(frame.getContentPane(), cli, 0.65, 800);
                AgentViewLayout layout = new AgentViewLayout(frame.getContentPane(), () -> workspace);

                assertTrue(layout.enter(panel));
                assertSame(panel, cliSplit.getLeftComponent());
                assertTrue(layout.exit());
                assertSame(workspace, cliSplit.getLeftComponent());

                assertTrue(layout.enter(panel));
                SidePanelDock.undock(cliSplit);
                assertSame(panel, center(frame.getContentPane()));
                assertTrue(layout.exit());
                assertSame(workspace, center(frame.getContentPane()));
            } finally {
                frame.dispose();
            }
        });
    }

    @Test
    void enteringBesideCliSplitKeepsAgentPaneAtMinimumWidth() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            try {
                JPanel workspace = new JPanel();
                JPanel cli = new JPanel();
                JPanel panel = new JPanel();
                panel.setMinimumSize(new Dimension(260, 120));
                frame.getContentPane().add(workspace, BorderLayout.CENTER);
                JSplitPane cliSplit = SidePanelDock.dock(frame.getContentPane(), cli, 0.5, 800);
                frame.setSize(800, 500);
                frame.setVisible(true);
                frame.validate();
                cliSplit.setDividerLocation(100);
                frame.validate();
                AgentViewLayout layout = new AgentViewLayout(frame.getContentPane(), () -> workspace);

                assertTrue(cliSplit.getWidth() > 0);
                assertTrue(layout.enter(panel));
                assertTrue(cliSplit.getDividerLocation() >= panel.getMinimumSize().width);
            } finally {
                frame.dispose();
            }
        });
    }

    @Test
    void cannotEnterWhenWorkspaceIsOutsideOrMissing() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            try {
                JPanel workspace = new JPanel();
                JPanel outside = new JPanel();
                frame.getContentPane().add(workspace, BorderLayout.CENTER);
                AtomicReference<Component> located = new AtomicReference<>(outside);
                AgentViewLayout layout = new AgentViewLayout(frame.getContentPane(), located::get);
                int count = frame.getContentPane().getComponentCount();

                assertFalse(layout.canEnter());
                assertFalse(layout.enter(new JPanel()));
                assertEquals(count, frame.getContentPane().getComponentCount());
                assertSame(workspace, center(frame.getContentPane()));
                located.set(null);
                assertFalse(layout.canEnter());
                assertEquals(count, frame.getContentPane().getComponentCount());
            } finally {
                frame.dispose();
            }
        });
    }

    private static Component center(Container container) {
        return ((BorderLayout) container.getLayout()).getLayoutComponent(BorderLayout.CENTER);
    }
}
