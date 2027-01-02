package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Graphics;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.util.List;
import java.util.function.IntFunction;
import javax.swing.Icon;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import org.apache.jmeter.gui.GuiPackage;
import org.qainsights.jmeter.ai.chaos.ChaosRequest;
import org.qainsights.jmeter.ai.correlation.CorrelationMenuItem;
import org.qainsights.jmeter.ai.claudecode.ClaudeCodeMenuItem;
import org.qainsights.jmeter.ai.gui.desktop.EnhancedUi;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.param.ParameterizeThisMenu;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.utils.Constants;

/** Every Feather Wand tool in one top-level menu, between JMeter's Tools and Help. */
final class FeatherWandMenu extends JMenu implements MenuListener {
    private final JMenuItem chat;
    private final JMenuItem parameterize;
    private final JCheckBoxMenuItem enhancedUi;
    private final JMenuItem appearance;

    FeatherWandMenu(List<JMenuItem> developerItems) {
        super("Feather Wand");
        mnemonic(this, 'W');
        chat = add(item(AiMenuItem.OPEN_LABEL, BrandLogo::featherWand, 'O', AiMenuItem::togglePanel));
        chat.setAccelerator(FeatherWandToolbar.toggleKeyStroke());
        add(item("Agent view", ActionIcons::agentView, 'V', AiMenuItem::toggleAgentView))
                .setAccelerator(FeatherWandToolbar.viewKeyStroke());
        if (!CommandCenterConfig.isStandaloneSuperKeyPresent()) {
            add(superKey());
        }
        addSeparator();
        add(item("Record browser flow\u2026", size -> BrandLogo.toolIcon("record", size), 'R', AiMenuItem::openRecordSetup));
        add(named(new WorkloadDesignerMenuItem(), "Workload Designer\u2026", size -> BrandLogo.toolIcon("load", size), 'W'));
        add(named(new CorrelationMenuItem(), "Correlation Studio\u2026", SettingsIcon.CORRELATION::at, 'C'));
        parameterize = add(item("Parameterize this\u2026", SettingsIcon.PARAMETERIZE::at, 'P', ParameterizeThisMenu::open));
        parameterize.setVisible(ParameterizeThisMenu.enabled());
        add(item("Chaos Test\u2026", SettingsIcon.CHAOS::at, 'T', () -> ChaosTestDialog.open(ChaosRequest.parse(""))));
        addSeparator();
        add(named(new ClaudeCodeMenuItem(this), "AI CLI Terminal", size -> BrandLogo.toolIcon("terminal", size), 'L'));
        add(named(new McpServerMenuItem(), "MCP Server\u2026", SettingsIcon.SERVER::at, 'M'));
        addSeparator();
        enhancedUi = new JCheckBoxMenuItem("Enhanced UI");
        mnemonic(enhancedUi, 'E');
        enhancedUi.addActionListener(event -> {
            EnhancedUi ui = EnhancedUi.current();
            if (ui != null) {
                ui.toggleEnabledFromShortcut();
                enhancedUi.setSelected(ui.isEnabled());
            }
        });
        add(enhancedUi);
        appearance = add(item("Appearance\u2026", SettingsIcon.APPEARANCE::at, 'A', () -> {
            EnhancedUi ui = EnhancedUi.current();
            if (ui != null) {
                ui.openAppearanceFromShortcut();
            }
        }));
        add(item("Settings\u2026", SettingsIcon.SETTINGS::at, 'S', AiMenuItem::openSettings));
        addSeparator();
        add(item("Guided first run", SettingsIcon.FIRST_RUN::at, 'G', AiMenuItem::startGuidedFirstRun));
        add(help());
        if (!developerItems.isEmpty()) {
            addSeparator();
            developerItems.forEach(this::add);
        }
        addMenuListener(this);
    }

    /** A 16 px icon that grows with zoom, like the text beside it. */
    private record RowIcon(IntFunction<Icon> source) implements Icon {
        @Override public int getIconWidth() {
            return Math.round(UiTokens.SPACE_4 * UiTokens.zoom());
        }

        @Override public int getIconHeight() {
            return getIconWidth();
        }

        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            source.apply(getIconWidth()).paintIcon(component, graphics, x, y);
        }
    }

    private static JMenuItem superKey() {
        JMenuItem item = item("Super Key", SettingsIcon.SUPER_KEY::at, 'K', () -> {
            CommandCenterController controller = CommandCenterController.current();
            if (controller != null && controller.isEnabled()) {
                controller.open(null);
            }
        });
        item.setActionCommand(CommandCenterController.ACTION_CMD);
        CommandCenterController.registerSearchMenuItem(item);
        return item;
    }

    private static JMenu help() {
        JMenu help = new JMenu("Help");
        help.setIcon(new RowIcon(SettingsIcon.HELP::at));
        mnemonic(help, 'H');
        help.add(item("Documentation", SettingsIcon.BOOK::at, 'D',
                () -> MarkdownLinkSupport.openUrl(Constants.HELP_LINK)));
        help.add(item("Keyboard shortcuts", SettingsIcon.KEYBOARD::at, 'K',
                () -> SessionMenuButton.showShortcutsDialog(mainWindow())));
        help.add(item("What's new", SettingsIcon.NEWS::at, 'W', () -> {
            Telemetry.record(TelemetryFeature.WHATS_NEW_CLICK);
            MarkdownLinkSupport.openUrl(Constants.WHATS_NEW_LINK);
        }));
        help.addSeparator();
        help.add(item("About Feather Wand", SettingsIcon.INFO::at, 'A',
                () -> SessionMenuButton.showAboutDialog(mainWindow())));
        return help;
    }

    private static Window mainWindow() {
        GuiPackage gui = GuiPackage.getInstance();
        return gui == null ? null : gui.getMainFrame();
    }

    private static JMenuItem item(String text, IntFunction<Icon> icon, char mnemonic, Runnable action) {
        JMenuItem item = named(new JMenuItem(), text, icon, mnemonic);
        item.addActionListener(event -> action.run());
        return item;
    }

    private static JMenuItem named(JMenuItem item, String text, IntFunction<Icon> icon, char mnemonic) {
        item.setText(text);
        Icon row = new RowIcon(icon);
        item.setIcon(row);
        // Swing makes a disabled version only of pictures. These icons mute themselves.
        item.setDisabledIcon(row);
        mnemonic(item, mnemonic);
        return item;
    }

    private static void mnemonic(JMenuItem item, char key) {
        if (!FeatherWandToolbar.isMac()) {
            item.setMnemonic(KeyEvent.getExtendedKeyCodeForChar(key));
        }
    }

    /** State can change from the toolbar, tree and Settings, so read it each time the menu opens. */
    @Override public void menuSelected(MenuEvent event) {
        chat.setText(AiMenuItem.panelLabel());
        parameterize.setVisible(ParameterizeThisMenu.enabled());
        parameterize.setEnabled(ParameterizeThisMenu.available());
        EnhancedUi ui = EnhancedUi.current();
        enhancedUi.setEnabled(ui != null);
        enhancedUi.setSelected(ui != null && ui.isEnabled());
        appearance.setEnabled(ui != null && ui.isEnabled());
    }

    @Override public void menuDeselected(MenuEvent event) {
        parameterize.setEnabled(true);
    }

    @Override public void menuCanceled(MenuEvent event) {
    }
}
