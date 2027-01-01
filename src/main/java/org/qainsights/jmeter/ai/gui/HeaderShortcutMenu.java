package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.util.EnumMap;
import java.util.Map;
import javax.swing.Icon;
import javax.swing.SwingUtilities;
import org.qainsights.jmeter.ai.chaos.ChaosRequest;
import org.qainsights.jmeter.ai.claudecode.ClaudeCodeMenuItem;
import org.qainsights.jmeter.ai.gui.desktop.EnhancedUi;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * The configurable Feather Wand shortcuts hosted by the main JMeter menu bar, in the user's order.
 * The menu bar is the primary top-right shortcut location and remains available when chat is closed.
 */
public final class HeaderShortcutMenu extends javax.swing.JPanel {
    private final Component owner;
    private final Runnable showSettings;
    private final Map<HeaderShortcut, DsButton> buttons = new EnumMap<>(HeaderShortcut.class);

    public HeaderShortcutMenu(Component owner, Runnable showSettings) {
        super(new FlowLayout(FlowLayout.RIGHT, UiTokens.HEADER_ACTION_GAP, 0));
        this.owner = owner;
        this.showSettings = showSettings;
        setOpaque(false);
        refreshFromPreferences();
    }

    /**
     * The group must never stretch. A menu bar shares spare width between everything that can grow,
     * and the title bar needs that spare width in the glue for the window title. When the group took
     * it instead, FlatLaf pushed the group right to make room and the last icons were cut off.
     */
    @Override public Dimension getMaximumSize() {
        return getPreferredSize();
    }

    /** Re-reads the saved order and visibility, then reflows the menu bar. */
    public void refreshFromPreferences() {
        HeaderShortcut.State state = HeaderShortcut.load();
        removeAll();
        buttons.clear();
        for (HeaderShortcut shortcut : state.visible()) {
            DsButton button = new DsButton("", DsButton.Kind.GHOST);
            button.iconOnly(UiTokens.HEADER_CONTROL_HEIGHT);
            button.addActionListener(event -> activate(shortcut));
            buttons.put(shortcut, button);
            add(button);
        }
        setVisible(!buttons.isEmpty());
        refreshTheme();
    }

    /** Refreshes icons, accessible names and state colors after a theme or zoom change. */
    public void refreshTheme() {
        int side = Math.round(UiTokens.HEADER_CONTROL_HEIGHT * UiTokens.zoom());
        buttons.forEach((shortcut, button) -> {
            button.iconOnly(side);
            button.setIcon(shortcut.icon(HeaderShortcut.ICON_SIZE));
            button.setToolTipText(shortcut.tooltip());
            button.getAccessibleContext().setAccessibleName(shortcut.tooltip());
        });
        revalidate();
        repaint();
    }

    /** A native look-and-feel change reaches this group only here; its icons carry theme colors. */
    @Override public void updateUI() {
        super.updateUI();
        // The superclass constructor calls this before the buttons exist.
        if (buttons != null) {
            refreshTheme();
        }
    }

    /** The icon shown for {@code shortcut}, or null when it is hidden. */
    Icon iconFor(HeaderShortcut shortcut) {
        DsButton button = buttons.get(shortcut);
        return button == null ? null : button.getIcon();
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
