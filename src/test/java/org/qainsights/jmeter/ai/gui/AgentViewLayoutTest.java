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
                workspace.setMinimumSize(new Dimension(150, 200));
                workspace.setPreferredSize(new Dimension(300, 400));
                cli.setMinimumSize(new Dimension(100, 100));
                cli.setPreferredSize(new Dimension(180, 240));
                panel.setMinimumSize(new Dimension(260, 120));
                panel.setPreferredSize(new Dimension(320, 240));
                frame.getContentPane().add(workspace, BorderLayout.CENTER);
                JSplitPane cliSplit = SidePanelDock.dock(frame.getContentPane(), cli, 0.5, 520);
                frame.setSize(520, 500);
                frame.setVisible(true);
                frame.validate();
                cliSplit.setDividerLocation(250);
                frame.validate();
                int originalCliWidth = cli.getWidth();
                AgentViewLayout layout = new AgentViewLayout(frame.getContentPane(), () -> workspace);

                assertTrue(cliSplit.getWidth() > 0);
                assertTrue(cliSplit.getDividerLocation() < panel.getMinimumSize().width);
                assertTrue(layout.enter(panel));
                assertTrue(cliSplit.getDividerLocation() >= panel.getMinimumSize().width);
                assertTrue(layout.exit());
                frame.validate();
                assertTrue(Math.abs(cli.getWidth() - originalCliWidth) <= cliSplit.getDividerSize());
            } finally {
                frame.dispose();
            }
        });
    }

    @Test
    void fitPanelUsesUpdatedMinimumWidth() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            try {
                JPanel workspace = new JPanel();
                JPanel cli = new JPanel();
                JPanel panel = new JPanel();
                panel.setMinimumSize(new Dimension(100, 120));
                frame.getContentPane().add(workspace, BorderLayout.CENTER);
                JSplitPane cliSplit = SidePanelDock.dock(frame.getContentPane(), cli, 0.5, 800);
                frame.setSize(800, 500);
                frame.setVisible(true);
                frame.validate();
                cliSplit.setDividerLocation(80);
                frame.validate();
                AgentViewLayout layout = new AgentViewLayout(frame.getContentPane(), () -> workspace);

                assertTrue(layout.enter(panel));
                assertTrue(cliSplit.getDividerLocation() >= panel.getMinimumSize().width);
                panel.setMinimumSize(new Dimension(340, 120));
                layout.fitPanel();
                assertTrue(cliSplit.getDividerLocation() >= panel.getMinimumSize().width);
            } finally {
                frame.dispose();
            }
        });
    }

    @Test
    void redockingAgentPanelPreservesCliWidthWhenWorkspaceIsInLeftSplit() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            try {
                JPanel workspace = new JPanel();
                JPanel featherWand = new JPanel();
                JPanel cli = new JPanel();
                workspace.setMinimumSize(new Dimension(400, 300));
                workspace.setPreferredSize(new Dimension(800, 600));
                featherWand.setMinimumSize(new Dimension(560, 400));
                featherWand.setPreferredSize(new Dimension(560, 400));
                cli.setMinimumSize(new Dimension(300, 120));
                cli.setPreferredSize(new Dimension(500, 400));
                Container contentPane = frame.getContentPane();
                contentPane.add(workspace, BorderLayout.CENTER);
                frame.setSize(1600, 900);
                frame.setVisible(true);

                JSplitPane featherWandSplit = SidePanelDock.dock(contentPane, featherWand, 0.7,
                        frame.getWidth(), true);
                frame.validate();
                JSplitPane cliSplit = SidePanelDock.dock(contentPane, cli, 0.65, frame.getWidth());
                frame.validate();
                int originalCliWidth = cli.getWidth();
                assertTrue(originalCliWidth > 0);

                SidePanelDock.undock(featherWandSplit);
                featherWandSplit.setRightComponent(null);
                frame.validate();
                AgentViewLayout layout = new AgentViewLayout(contentPane, () -> workspace);
                assertTrue(layout.enter(featherWand));
                frame.validate();
                assertSame(featherWand, cliSplit.getLeftComponent());
                assertTrue(layout.exit());
                frame.validate();

                JSplitPane redockedSplit = SidePanelDock.dock(contentPane, featherWand, 0.7,
                        frame.getWidth(), true);
                frame.validate();
                layout.settleSplit();
                frame.validate();

                assertSame(workspace, cliSplit.getLeftComponent());
                assertSame(cliSplit, redockedSplit.getLeftComponent());
                assertTrue(Math.abs(cli.getWidth() - originalCliWidth) <= cliSplit.getDividerSize());
                assertTrue(workspace.getWidth() > 0);
                int settledCliWidth = cli.getWidth();
                layout.settleSplit();
                frame.validate();
                assertEquals(settledCliWidth, cli.getWidth());
            } finally {
                frame.dispose();
            }
        });
    }

    @Test
    void redockingWithOversizedCliWidthKeepsWorkspaceAndTerminalVisible() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            try {
                JPanel workspace = new JPanel();
                JPanel featherWand = new JPanel();
                JPanel cli = new JPanel();
                workspace.setMinimumSize(new Dimension(300, 300));
                workspace.setPreferredSize(new Dimension(800, 600));
                featherWand.setMinimumSize(new Dimension(400, 400));
                featherWand.setPreferredSize(new Dimension(900, 400));
                cli.setMinimumSize(new Dimension(300, 120));
                cli.setPreferredSize(new Dimension(750, 400));
                Container contentPane = frame.getContentPane();
                contentPane.add(workspace, BorderLayout.CENTER);
                frame.setSize(1600, 900);
                frame.setVisible(true);

                JSplitPane featherWandSplit = SidePanelDock.dock(contentPane, featherWand, 0.7,
                        frame.getWidth(), true);
                frame.validate();
                JSplitPane cliSplit = SidePanelDock.dock(contentPane, cli, 0.65, frame.getWidth());
                frame.validate();
                int originalCliWidth = cli.getWidth();
                assertTrue(originalCliWidth > 0);

                SidePanelDock.undock(featherWandSplit);
                featherWandSplit.setRightComponent(null);
                frame.validate();
                AgentViewLayout layout = new AgentViewLayout(contentPane, () -> workspace);
                assertTrue(layout.enter(featherWand));
                frame.validate();
                assertTrue(layout.exit());
                frame.validate();

                SidePanelDock.dock(contentPane, featherWand, 0.7, frame.getWidth(), true);
                frame.validate();
                int available = cliSplit.getWidth() - cliSplit.getDividerSize();
                assertTrue(originalCliWidth > available);
                layout.settleSplit();
                frame.validate();

                assertTrue(workspace.getWidth() >= available / 2 - 1);
                assertTrue(cli.getWidth() > 0);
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
