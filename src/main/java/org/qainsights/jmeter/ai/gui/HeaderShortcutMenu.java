package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Window;
import javax.swing.Icon;
import javax.swing.SwingUtilities;
import org.qainsights.jmeter.ai.chaos.ChaosRequest;
import org.qainsights.jmeter.ai.claudecode.ClaudeCodeMenuItem;
import org.qainsights.jmeter.ai.gui.desktop.EnhancedUi;
import org.qainsights.jmeter.ai.gui.ds.DsToast;

/**
 * The configurable Feather Wand shortcuts hosted by the main JMeter menu bar, in the user's order.
 * The menu bar is the primary top-right shortcut location and remains available when chat is closed.
 */
public final class HeaderShortcutMenu extends javax.swing.JPanel {
    private final Component owner;
    private final Runnable showSettings;
    private final HeaderShortcutBar bar;

    public HeaderShortcutMenu(Component owner, Runnable showSettings) {
        super(new BorderLayout());
        this.owner = owner;
        this.showSettings = showSettings;
        setOpaque(false);
        bar = new HeaderShortcutBar(this::activate);
        add(bar, BorderLayout.CENTER);
    }

    @Override public Dimension getPreferredSize() {
        return bar.getPreferredSize();
    }

    @Override public Dimension getMinimumSize() {
        return bar.getMinimumSize();
    }

    /**
     * The group must never stretch beyond its configured width. A menu bar shares spare width
     * between everything that can grow, and the title bar needs that spare width in the glue for
     * the window title. Its minimum is small, though, so narrow windows can collapse tools into More.
     */
    @Override public Dimension getMaximumSize() {
        return bar.getMaximumSize();
    }

    /** Menu-bar layout can resize a valid child without running its layout again. */
    @Override public void setBounds(int x, int y, int width, int height) {
        super.setBounds(x, y, width, height);
        fitBarToWidth();
    }

    @Override public void setSize(int width, int height) {
        super.setSize(width, height);
        fitBarToWidth();
    }

    @Override public void setSize(Dimension size) {
        super.setSize(size);
        fitBarToWidth();
    }

    private void fitBarToWidth() {
        if (bar != null) {
            bar.fitToWidth(getWidth());
        }
    }

    /** Re-reads the saved order and visibility, then reflows the menu bar. */
    public void refreshFromPreferences() {
        bar.refreshFromPreferences();
    }

    /** Refreshes icons, accessible names and state colors after a theme or zoom change. */
    public void refreshTheme() {
        bar.refreshTheme();
    }

    /** The icon shown for {@code shortcut}, or null when it is hidden. */
    Icon iconFor(HeaderShortcut shortcut) {
        return bar.iconFor(shortcut);
    }

    HeaderShortcutBar bar() {
        return bar;
    }

    void activate(HeaderShortcut shortcut) {
        switch (shortcut) {
            case CLI -> ClaudeCodeMenuItem.toggleTerminal();
            case MCP -> McpServerMenuItem.showDialogFor(owner);
            case CHAOS -> ChaosTestDialog.open(ChaosRequest.parse(""));
            case WORKLOAD -> WorkloadDesignerLauncher.open();
            case ENHANCED_UI -> toggleEnhancedUi();
            case THEME -> toggleTheme();
            case APPEARANCE -> openAppearance();
            case SETTINGS -> openSettings();
        }
    }

    private void toggleEnhancedUi() {
        EnhancedUi ui = EnhancedUi.current();
        if (ui == null) {
            DsToast.info(owner, "Enhanced UI is not available in this window.");
            return;
        }
        ui.toggleEnabledFromShortcut();
    }

    private void toggleTheme() {
        EnhancedUi ui = EnhancedUi.current();
        if (ui == null) {
            DsToast.info(owner, "Light/Dark mode is not available in this window.");
            return;
        }
        ui.toggleModeFromShortcut();
    }

    private void openAppearance() {
        EnhancedUi ui = EnhancedUi.current();
        if (ui == null) {
            DsToast.info(owner, "Appearance is not available in this window.");
            return;
        }
        ui.openAppearanceFromShortcut();
    }

    private void openSettings() {
        if (showSettings != null) {
            showSettings.run();
            return;
        }
        Window window = owner instanceof Window owned
                ? owned : owner == null ? null : SwingUtilities.getWindowAncestor(owner);
        SettingsLauncher.open(window, null, SettingsDialog.Section.HEADER_SHORTCUTS);
    }
}
