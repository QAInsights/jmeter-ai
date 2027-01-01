package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Window;
import javax.swing.SwingUtilities;
import org.qainsights.jmeter.ai.chaos.ChaosRequest;
import org.qainsights.jmeter.ai.claudecode.ClaudeCodeMenuItem;
import org.qainsights.jmeter.ai.gui.desktop.EnhancedUi;
import org.qainsights.jmeter.ai.gui.ds.DsToast;

/**
 * The configurable Feather Wand shortcuts hosted by the main JMeter menu bar.
 * This is deliberately separate from the chat header: the menu bar is the
 * primary top-right shortcut location and remains available when chat is closed.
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

    /** Re-reads the saved order and visibility, then reflows the menu bar. */
    public void refreshFromPreferences() {
        bar.refreshFromPreferences();
    }

    /** Refreshes icons and accessible names after a theme or zoom change. */
    public void refreshTheme() {
        bar.refreshTheme();
    }

    /** Fits the configured tools into the width the menu bar can spare. */
    public void fitToWidth(int availableWidth) {
        bar.fitToWidth(availableWidth);
    }

    public int minimumWidth() {
        return bar.minimumWidth();
    }

    public int preferredWidth() {
        return bar.getPreferredSize().width;
    }

    public void dispose() {
        // The bar owns no listeners or timers.
    }

    HeaderShortcutBar bar() {
        return bar;
    }

    void activate(HeaderShortcut shortcut) {
        switch (shortcut) {
            case CLI -> ClaudeCodeMenuItem.toggleTerminal();
            case MCP -> McpServerMenuItem.showDialogFor(owner);
            case CHAOS -> ChaosTestDialog.open(ChaosRequest.parse(""));
            case WORKLOAD -> AiMenuItem.runInChat("@load");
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
