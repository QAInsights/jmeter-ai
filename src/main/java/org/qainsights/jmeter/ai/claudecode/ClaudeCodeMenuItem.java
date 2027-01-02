package org.qainsights.jmeter.ai.claudecode;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.MainFrame;
import org.apache.jmeter.gui.util.JMeterToolBar;
import org.qainsights.jmeter.ai.gui.ComponentFinder;
import org.qainsights.jmeter.ai.gui.FeatherWandToolbar;
import org.qainsights.jmeter.ai.gui.SidePanelDock;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;

/**
 * Menu item and toolbar button for launching the AI CLI terminal panel.
 * <p>
 * Adds the Feather Wand terminal mark to the JMeter toolbar, next to the
 * Feather Wand button. Clicking toggles a split pane with the
 * {@link ClaudeCodePanel} on the right side.
 */
public class ClaudeCodeMenuItem extends JMenuItem implements ActionListener {
    private static final Logger log = LoggerFactory.getLogger(ClaudeCodeMenuItem.class);

    /**
     * The menu item that owns the terminal session. Run-menu rebuilds construct new items,
     * but the open panel stays on this one so Settings does not start a second session.
     */
    private static volatile ClaudeCodeMenuItem sessionOwner;

    private ClaudeCodePanel currentPanel;
    private JSplitPane splitPane;
    private final JComponent parent;

    public ClaudeCodeMenuItem(JComponent parent) {
        super("AI CLI Terminal", getClaudeCodeIcon(16));
        this.parent = parent;
        addActionListener(this);
        if (sessionOwner == null) {
            sessionOwner = this;
        }
        addToolbarIcon();
    }

    /** Toggles the terminal panel, for entry points other than the Run menu (Settings, palette). */
    public static void toggleTerminal() {
        ClaudeCodeMenuItem item = sessionOwner;
        if (item != null) {
            item.actionPerformed(new ActionEvent(item, ActionEvent.ACTION_PERFORMED, "toggle_claude_code_panel"));
        }
    }

    /**
     * Opens the terminal panel when hidden, or brings it forward when already open. Unlike
     * {@link #toggleTerminal()} this never closes an open panel, which matches what an
     * "Open…" button in Settings promises.
     */
    public static void openOrFocusTerminal() {
        ClaudeCodeMenuItem item = sessionOwner;
        if (item != null) {
            item.openOrFocusPanel();
        }
    }

    /** Refreshes the CLI list of an open panel, after enablement changes in Settings. */
    public static void refreshOpenPanel() {
        ClaudeCodeMenuItem item = sessionOwner;
        if (item != null && item.currentPanel != null) {
            item.currentPanel.refreshAvailableClis();
        }
    }

    /**
     * Loads the Feather Wand terminal mark at the requested UI size.
     *
     * @param size the pixel size of the icon (square)
     * @return the branded terminal icon
     */
    public static ImageIcon getClaudeCodeIcon(int size) {
        String path = String.format(
                "/org/qainsights/jmeter/ai/featherwand-terminal-%dx%d.png", size, size);
        java.net.URL resource = java.util.Objects.requireNonNull(
                ClaudeCodeMenuItem.class.getResource(path), "Missing CLI terminal icon: " + path);
        ImageIcon icon = new ImageIcon(resource);
        icon.setDescription("Feather Wand AI CLI Terminal");
        return icon;
    }

    /**
     * Adds the AI CLI terminal icon to JMeter's toolbar.
     */
    private void addToolbarIcon() {
        GuiPackage instance = GuiPackage.getInstance();
        if (instance != null) {
            final MainFrame mf = instance.getMainFrame();
            SwingUtilities.invokeLater(() -> {
                log.debug("Searching for toolbar for Claude Code icon...");
                ComponentFinder.whenFound(mf, JMeterToolBar.class, 500, 120, toolbar -> {
                    // Insert right after the last button (which should include the Feather Wand
                    // button)
                    int pos = getPositionAfterFeatherWand(toolbar.getComponents());
                    log.debug("Claude Code icon position: {}", pos);
                    Component toolbarButton = getToolbarButton();
                    toolbarButton
                            .setSize(toolbar.getComponent(Math.min(pos, toolbar.getComponentCount() - 1)).getSize());
                    toolbar.add(toolbarButton, pos);
                });
            });
        }
    }

    /**
     * Creates the toolbar button with the terminal icon.
     */
    private JButton getToolbarButton() {
        JButton button = new JButton(getClaudeCodeIcon(22));
        button.setToolTipText("Toggle AI CLI Terminal");
        button.getAccessibleContext().setAccessibleName("AI CLI Terminal");
        button.addActionListener(this);
        button.setActionCommand("toggle_claude_code_panel");
        return button;
    }

    /**
     * Finds the position right after the Feather Wand button (or before the
     * "start" button as fallback).
     */
    private int getPositionAfterFeatherWand(Component[] toolbarComponents) {
        int featherWandPos = -1;
        int startPos = 0;

        for (int i = 0; i < toolbarComponents.length; i++) {
            Component item = toolbarComponents[i];
            if (item instanceof JButton) {
                JButton btn = (JButton) item;

                // Find the Feather Wand button (action command or brand tooltip)
                if (FeatherWandToolbar.isFeatherWandButton(btn)) {
                    featherWandPos = i;
                }

                // Find the start button as a fallback reference
                if ("start".equals(btn.getModel().getActionCommand())) {
                    startPos = i;
                }
            }
        }

        // Place right after Feather Wand if found, otherwise before start
        return featherWandPos >= 0 ? featherWandPos + 1 : startPos;
    }

    @Override
    public void actionPerformed(ActionEvent e) {
        Telemetry.record(TelemetryFeature.AI_TERMINAL_TOGGLE);
        log.debug("Claude Code action: {}", e.getActionCommand());
        try {
            ClaudeCodeMenuItem owner = sessionOwner != null ? sessionOwner : this;
            owner.toggleClaudeCodePanel();
        } catch (Exception err) {
            log.error("Error toggling Claude Code panel", err);
        }
    }

    /** Shows the panel when hidden and focuses the main window either way. */
    private void openOrFocusPanel() {
        GuiPackage guiPackage = GuiPackage.getInstance();
        if (guiPackage == null) {
            return;
        }
        MainFrame mainFrame = guiPackage.getMainFrame();
        boolean showing = currentPanel != null && splitPane != null && splitPane.isShowing();
        if (!showing) {
            toggleClaudeCodePanel();
        }
        mainFrame.toFront();
        mainFrame.requestFocus();
        if (currentPanel != null && splitPane != null) {
            currentPanel.focusTerminal();
        }
    }

    /**
     * Toggles the Claude Code terminal panel on/off.
     * Uses the same split-pane approach as AiMenuItem.openAiChatPanel().
     */
    private void toggleClaudeCodePanel() {
        GuiPackage guiPackage = GuiPackage.getInstance();
        if (guiPackage == null)
            return;

        MainFrame mainFrame = guiPackage.getMainFrame();

        if (currentPanel != null && splitPane != null && splitPane.isShowing()) {
            SidePanelDock.undock(splitPane);
            splitPane = null;
            log.info("Claude Code panel hidden (session preserved)");
        } else {
            // Panel is not shown; create or re-dock the existing session
            if (currentPanel == null) {
                currentPanel = new ClaudeCodePanel();
                ClaudeCodePanel panelRef = currentPanel;
                Runtime.getRuntime().addShutdownHook(new Thread(panelRef::stopForShutdown, "feather-wand-cli-shutdown"));
                log.info("Created new Claude Code panel");
            }

            Container contentPane = mainFrame.getContentPane();
            splitPane = SidePanelDock.dock(contentPane, currentPanel, 0.65, mainFrame.getWidth());
            if (splitPane != null) {
                currentPanel.focusTerminal();
                log.info("Claude Code panel displayed");
            }
        }

        mainFrame.revalidate();
        mainFrame.repaint();
    }
}
