package org.qainsights.jmeter.ai.gui.desktop;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.util.SystemInfo;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.HierarchyEvent;
import java.awt.event.ItemListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.*;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.MainFrame;
import org.apache.jmeter.gui.action.ActionRouter;
import org.apache.jmeter.gui.action.LookAndFeelCommand;
import org.apache.jmeter.util.JMeterUtils;
import org.qainsights.jmeter.ai.gui.BrandLogo;
import org.qainsights.jmeter.ai.gui.HeaderShortcutMenu;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.utils.UserPropertiesWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** One controller per JMeter frame. All Swing changes run on the EDT. */
public final class EnhancedUi {
    private static final Logger log = LoggerFactory.getLogger(EnhancedUi.class);
    private static final String KEY = EnhancedUi.class.getName();
    private final MainFrame frame;
    private final JToggleButton toggle = new JToggleButton() {
        @Override public void updateUI() {
            super.updateUI();
            // Native look-and-feel changes also refresh the wand in classic mode.
            int side = Math.round(UiTokens.HEADER_CONTROL_HEIGHT * UiTokens.zoom());
            var bounds = new Dimension(side, side);
            setMinimumSize(bounds);
            setPreferredSize(bounds);
            setMaximumSize(bounds);
            setMargin(new Insets(0, 0, 0, 0));
            int size = Math.round(UiTokens.DIALOG_HEADER_ICON_SIZE * UiTokens.zoom());
            setIcon(BrandLogo.workspaceIcon("magicwand", size, ThemeColors.foreground()));
            setSelectedIcon(BrandLogo.workspaceIcon("magicwand", size, ThemeColors.accent()));
            putClientProperty(FlatClientProperties.STYLE, Map.of("toolbar.selectedBackground", ThemeColors.accentSoft()));
        }
    };
    private final DsButton palette = new DsButton("", DsButton.Kind.GHOST);
    private final DsButton settings = new DsButton("", DsButton.Kind.GHOST);
    private final DsButton mode = new DsButton("", DsButton.Kind.GHOST);
    private final LastRunPanel results;
    private Appearance appearance;
    private Workspace workspace;
    private Appearance pendingZoom;
    private final Timer zoomTimer = new Timer(90, event -> change(true, pendingZoom, true));
    private final java.util.List<Runnable> stateListeners =
            new java.util.concurrent.CopyOnWriteArrayList<>();
    private final HeaderShortcutMenu shortcuts;
    private final Runnable shortcutsListener;

    public static void install(MainFrame frame, Runnable showSettings) {
        install(frame, showSettings, showSettings);
    }

    public static void install(MainFrame frame, Runnable showSettings, Runnable showHeaderShortcuts) {
        if (frame.getRootPane().getClientProperty(KEY) == null) {
            EnhancedUi ui = new EnhancedUi(frame, showSettings, showHeaderShortcuts);
            frame.getRootPane().putClientProperty(KEY, ui);
            ui.refreshShortcuts();
            if (JMeterUtils.getPropDefault(Appearance.PREFIX, false)) {
                ui.change(true, ui.appearance, false);
            }
        }
    }

    public static EnhancedUi current() {
        GuiPackage gui = GuiPackage.getInstance();
        if (gui == null || gui.getMainFrame() == null) {
            return null;
        }
        return (EnhancedUi) gui.getMainFrame().getRootPane().getClientProperty(KEY);
    }

    public boolean isEnabled() {
        return workspace != null;
    }

    public boolean isDark() {
        return workspace != null ? appearance.dark() : ThemeColors.isDark();
    }

    /** Toggles the enhanced workspace for the menu-bar shortcut. */
    public void toggleEnabledFromShortcut() {
        change(workspace == null, appearance, true);
    }

    /**
     * Switches the resolved light/dark mode. When Enhanced UI is off, the first
     * switch also turns it on because its appearance controls own that setting.
     */
    public void toggleModeFromShortcut() {
        Appearance base = appearance;
        boolean resolvedDark = isDark();
        if (base.dark() != resolvedDark) {
            base = base.toggleMode();
        }
        change(true, base.toggleMode(), true);
    }

    /** Opens the Appearance dialog for the menu-bar shortcut. */
    public void openAppearanceFromShortcut() {
        if (workspace == null) {
            DsToast.info(frame, "Turn on Enhanced UI to customize appearance.");
            return;
        }
        edit(frame);
    }

    public void addStateListener(Runnable listener) {
        if (listener != null) {
            stateListeners.add(listener);
        }
    }

    public void removeStateListener(Runnable listener) {
        stateListeners.remove(listener);
    }

    /** Re-reads the configurable menu-bar shortcuts after Settings saves them. */
    public void refreshShortcuts() {
        if (shortcuts != null) {
            shortcuts.refreshFromPreferences();
            shortcuts.refreshTheme();
            fitShortcuts();
        }
    }

    private void fitShortcuts() {
        if (shortcuts != null) {
            // The user's enabled shortcuts stay visible; Settings is the place
            // to remove any that do not fit their workflow or window.
            shortcuts.fitToWidth(Integer.MAX_VALUE);
        }
    }

    private EnhancedUi(MainFrame frame, Runnable showSettings, Runnable showHeaderShortcuts) {
        this.frame = frame;
        zoomTimer.setRepeats(false);
        appearance = Appearance.read(JMeterUtils::getProperty, ThemeColors.isDark());
        results = new LastRunPanel(frame.getTree(), appearance.lastRunAggregate(), this::setLastRunAggregate);
        toggle.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        toggle.getAccessibleContext().setAccessibleName("Enhanced UI");
        toggle.addActionListener(event -> change(toggle.isSelected(), appearance, true));
        mode.addActionListener(event -> change(true, (zoomTimer.isRunning() ? pendingZoom : appearance).toggleMode(), true));
        palette.addActionListener(event -> edit(frame));
        settings.addActionListener(event -> showSettings.run());
        shortcuts = new HeaderShortcutMenu(frame, showHeaderShortcuts);
        shortcutsListener = shortcuts::refreshTheme;
        addStateListener(shortcutsListener);
        updateMenu();
        shortcuts.refreshTheme();
        var menu = frame.getJMenuBar();
        if (SystemInfo.isMacOS || Boolean.getBoolean("apple.laf.useScreenMenuBar")) {
            shortcuts.fitToWidth(Integer.MAX_VALUE);
            MacAppearanceControls.install(frame.getContentPane(), menu, GuiPackage.getInstance().getMainToolbar(),
                    mode, palette, settings, toggle, shortcuts);
        } else {
            menu.add(Box.createHorizontalGlue());
            menu.add(shortcuts);
            menu.add(Box.createHorizontalStrut(UiTokens.SPACE_2));
            menu.revalidate();
            fitShortcuts();
        }
        // JMeter installs the selected native theme even if the user declines
        // its restart prompt. Release our decorations before that happens.
        java.awt.event.ActionListener nativeTheme = event -> {
            if (workspace != null) change(false, appearance, true);
        };
        ActionRouter.getInstance().addPreActionListener(LookAndFeelCommand.class, nativeTheme);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent event) {
                ActionRouter.getInstance().removePreActionListener(LookAndFeelCommand.class, nativeTheme);
                removeStateListener(shortcutsListener);
                shortcuts.dispose();
                results.close();
                change(false, appearance, false);
            }
        });
    }

    private void updateMenu() {
        boolean enabled = workspace != null;
        toggle.setSelected(enabled);
        toggle.setToolTipText(enabled ? "Turn off Enhanced UI" : "Turn on Enhanced UI");
        mode.setVisible(enabled);
        palette.setVisible(enabled);
        settings.setVisible(enabled);
        if (enabled) {
            menuIcon(mode, appearance.dark() ? "sun" : "moon",
                    appearance.dark() ? "Switch to light mode" : "Switch to dark mode");
            menuIcon(palette, "palette", "Appearance");
            menuIcon(settings, "gearsix", "Feather Wand Settings");
        }
        for (Runnable listener : stateListeners) {
            listener.run();
        }
    }

    private void menuIcon(DsButton button, String icon, String label) {
        button.iconOnly(appearance.scale(UiTokens.HEADER_CONTROL_HEIGHT));
        button.setIcon(BrandLogo.workspaceIcon(icon, appearance.scale(UiTokens.DIALOG_HEADER_ICON_SIZE),
                ThemeColors.foreground()));
        button.getAccessibleContext().setAccessibleName(label);
        button.setToolTipText(label);
    }

    public JComponent controls() {
        var panel = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
        panel.setOpaque(false);
        var check = new DsCheckBox("", workspace != null);
        check.getAccessibleContext().setAccessibleName("Enhanced UI");
        var edit = new DsButton("Appearance…", DsButton.Kind.OUTLINED);
        edit.setEnabled(check.isSelected());
        edit.addActionListener(event -> edit(SwingUtilities.getWindowAncestor(edit)));
        check.addActionListener(event -> change(check.isSelected(), appearance, true));
        ItemListener sync = event -> {
            check.setSelected(toggle.isSelected());
            edit.setEnabled(toggle.isSelected());
        };
        panel.addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.DISPLAYABILITY_CHANGED) == 0) return;
            if (panel.isDisplayable()) {
                toggle.addItemListener(sync);
                check.setSelected(toggle.isSelected());
                edit.setEnabled(toggle.isSelected());
            } else {
                toggle.removeItemListener(sync);
            }
        });
        panel.add(edit);
        panel.add(Box.createHorizontalStrut(UiTokens.SPACE_3));
        panel.add(check);
        return panel;
    }

    private void edit(Window owner) {
        if (zoomTimer.isRunning()) change(true, pendingZoom, true);
        Appearance original = appearance;
        var dialog = new AppearanceDialog(owner, original, next -> change(true, next, false));
        Appearance selected = dialog.showPreview();
        if (frame.isDisplayable()) {
            change(true, selected == null ? original : selected, selected != null);
        }
    }

    private void zoom(int step) {
        pendingZoom = (zoomTimer.isRunning() ? pendingZoom : appearance).zoomed(step);
        zoomTimer.restart();
    }

    private void setLastRunAggregate(boolean aggregate) {
        if (appearance.lastRunAggregate() == aggregate) {
            return;
        }
        appearance = appearance.withLastRunAggregate(aggregate);
        saveAppearance();
    }

    private void change(boolean enabled, Appearance next, boolean save) {
        zoomTimer.stop();
        if (enabled && workspace != null && appearance.equals(next)) {
            // Apply can commit the already displayed preview without repainting it.
            if (save) saveAppearance();
            return;
        }
        try {
            if (enabled) {
                if (workspace != null) workspace.detach();
                workspace = new Workspace(frame, next, results, workspace);
                workspace.apply(this::zoom, () -> edit(frame));
            } else if (workspace != null) {
                workspace.close();
                workspace = null;
            }
            appearance = next;
        } catch (RuntimeException | LinkageError failure) {
            log.warn("Could not refresh Enhanced UI", failure);
            if (workspace != null) {
                workspace.close();
                workspace = null;
            }
            DsToast.warning(frame, "Enhanced UI could not be applied. See the JMeter log.");
        }
        updateMenu();
        frame.revalidate();
        frame.repaint();
        if (save) saveAppearance();
    }

    private void saveAppearance() {
        LinkedHashMap<String, String> properties = appearance.properties(workspace != null);
        try {
            UserPropertiesWriter.apply(UserPropertiesWriter.resolve(), properties);
        } catch (IOException | RuntimeException failure) {
            UserPropertiesWriter.applyInMemory(properties);
            log.warn("Could not save JMeter appearance", failure);
            DsToast.warning(frame, "Appearance applies to this session. Could not save user.properties.");
        }
    }
}
