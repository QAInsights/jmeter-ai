package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import javax.swing.JButton;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.MainFrame;
import org.apache.jmeter.gui.util.JMeterToolBar;
import org.qainsights.jmeter.ai.chaos.ChaosRequest;
import org.qainsights.jmeter.ai.claudecode.ClaudeCodeMenuItem;
import org.qainsights.jmeter.ai.correlation.CorrelationReviewDialog;
import org.qainsights.jmeter.ai.intellisense.CommandIntellisenseProvider;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.param.ParameterizeThisMenu;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Global controller for the unified Feather Wand Command Center (Super Key) per JMeter {@link MainFrame}.
 * <p>
 * Manages the global keyboard shortcut ({@code Ctrl+K} / {@code ⌘K} and {@code Ctrl+Shift+P} / {@code ⌘⇧P}),
 * optional toolbar quick-launch button, live enable/disable from Settings without restart, and assembly
 * of the unified command catalog (Feather Wand actions, JMeter elements, JMeter GUI actions, Test Plan
 * nodes, Git commands, and AI handoff).
 */
final class CommandCenterController {

    private static final Logger log = LoggerFactory.getLogger(CommandCenterController.class);
    private static final String CLIENT_KEY = CommandCenterController.class.getName();
    static final String ACTION_CMD = "feather_wand_command_center";

    private final MainFrame frame;
    private final Supplier<List<CommandPalette.Command>> chatCommandsSupplier;
    private final Runnable toggleFeatherWand;
    private final Runnable toggleAgentView;

    private static volatile javax.swing.JMenuItem searchMenuItem;

    private boolean enabled;
    private KeyEventDispatcher keyDispatcher;
    private JButton toolbarButton;
    private JToolBar attachedToolbar;
    private CommandPalette activePalette;

    private CommandCenterController(
            MainFrame frame,
            Supplier<List<CommandPalette.Command>> chatCommandsSupplier,
            Runnable toggleFeatherWand,
            Runnable toggleAgentView) {
        this.frame = frame;
        this.chatCommandsSupplier = chatCommandsSupplier;
        this.toggleFeatherWand = toggleFeatherWand;
        this.toggleAgentView = toggleAgentView;
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                detach();
            }
        });
    }

    static void registerSearchMenuItem(javax.swing.JMenuItem item) {
        searchMenuItem = item;
        CommandCenterController controller = current();
        syncSearchMenuItem(controller != null ? controller.isEnabled() : CommandCenterConfig.isEnabled());
    }

    static void syncSearchMenuItem(boolean active) {
        javax.swing.JMenuItem item = searchMenuItem;
        if (item == null) {
            return;
        }
        Runnable apply = () -> {
            item.setVisible(active);
            item.setEnabled(active);
            item.setAccelerator(active ? CommandCenterConfig.globalShortcut() : null);
        };
        if (SwingUtilities.isEventDispatchThread()) {
            apply.run();
        } else {
            SwingUtilities.invokeLater(apply);
        }
    }

    static CommandCenterController install(
            MainFrame frame,
            Supplier<List<CommandPalette.Command>> chatCommandsSupplier,
            Runnable toggleFeatherWand,
            Runnable toggleAgentView) {
        if (frame == null) {
            return null;
        }
        Object existing = frame.getRootPane().getClientProperty(CLIENT_KEY);
        if (existing instanceof CommandCenterController controller) {
            return controller;
        }
        CommandCenterController controller = new CommandCenterController(
                frame, chatCommandsSupplier, toggleFeatherWand, toggleAgentView);
        frame.getRootPane().putClientProperty(CLIENT_KEY, controller);
        controller.setEnabled(CommandCenterConfig.isEnabled());
        CommandCenterGitRunner.registerCleanPlanTracking();
        // Pre-warm JMeter element discovery and stats off the EDT so the first Ctrl+K opens instantaneously.
        CommandCenterStats.warmupAsync();
        Thread warm = new Thread(JMeterCatalogProvider::discoverElements, "FeatherWand-CommandCenter-Warmup");
        warm.setDaemon(true);
        warm.start();
        return controller;
    }

    static CommandCenterController current() {
        GuiPackage gui = GuiPackage.getInstance();
        if (gui == null || gui.getMainFrame() == null) {
            return null;
        }
        Object value = gui.getMainFrame().getRootPane().getClientProperty(CLIENT_KEY);
        return value instanceof CommandCenterController controller ? controller : null;
    }

    boolean isEnabled() {
        return enabled;
    }

    /** Re-applies shortcut, toolbar visibility, and Search menu accelerator live after Settings edits. */
    void reloadBindings() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::reloadBindings);
            return;
        }
        boolean wasEnabled = this.enabled;
        detach();
        this.enabled = false;
        setEnabled(wasEnabled);
    }

    /** Enables or disables the global Command Center live on the EDT without restarting JMeter. */
    void setEnabled(boolean enable) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> setEnabled(enable));
            return;
        }
        this.enabled = enable;
        syncSearchMenuItem(enable);
        if (enable) {
            installKeyDispatcher();
            if (CommandCenterConfig.isToolbarButtonEnabled()
                    && !CommandCenterConfig.isStandaloneSuperKeyPresent()) {
                attachToolbarButton();
            }
        } else {
            detach();
        }
    }

    private void detach() {
        if (keyDispatcher != null) {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keyDispatcher);
            keyDispatcher = null;
        }
        if (toolbarButton != null && attachedToolbar != null) {
            attachedToolbar.remove(toolbarButton);
            attachedToolbar.revalidate();
            attachedToolbar.repaint();
            toolbarButton = null;
            attachedToolbar = null;
        }
        if (activePalette != null) {
            if (activePalette.isDisplayable()) {
                activePalette.dispose();
            }
            activePalette = null;
        }
    }

    private void installKeyDispatcher() {
        if (keyDispatcher != null) {
            return;
        }
        boolean standalonePresent = CommandCenterConfig.isStandaloneSuperKeyPresent();
        if (standalonePresent) {
            log.info("Standalone SuperKey plugin detected; keeping Ctrl/Cmd+Shift+P for Feather Wand Command Center");
        }
        KeyStroke primary = standalonePresent ? null : CommandCenterConfig.globalShortcut();
        int mask = CommandCenterConfig.menuShortcutMask();
        KeyStroke secondary = KeyStroke.getKeyStroke(KeyEvent.VK_P, mask | InputEvent.SHIFT_DOWN_MASK);

        KeyboardFocusManager manager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        keyDispatcher = event -> {
            if (!enabled || event.getID() != KeyEvent.KEY_PRESSED || event.isConsumed()) {
                return false;
            }
            Window focused = manager.getFocusedWindow();
            if (focused == null || !isManagedWindow(focused)) {
                return false;
            }
            KeyStroke pressed = KeyStroke.getKeyStrokeForEvent(event);
            if ((primary != null && matches(pressed, primary)) || matches(pressed, secondary)) {
                event.consume();
                SwingUtilities.invokeLater(() -> open(focused));
                return true;
            }
            return false;
        };
        manager.addKeyEventDispatcher(keyDispatcher);
    }

    boolean isManagedWindow(Window focused) {
        if (focused == null || focused instanceof CommandPalette) {
            return false;
        }
        if (focused == frame) {
            return true;
        }
        return focused instanceof javax.swing.RootPaneContainer rpc
                && rpc.getRootPane() != null
                && Boolean.TRUE.equals(rpc.getRootPane().getClientProperty(FeatherWandWindow.FLOATING_WINDOW_KEY));
    }

    static boolean matches(KeyStroke pressed, KeyStroke target) {
        if (pressed == null || target == null) {
            return false;
        }
        return pressed.getKeyCode() == target.getKeyCode()
                && normalizeModifiers(pressed.getModifiers()) == normalizeModifiers(target.getModifiers());
    }

    private static int normalizeModifiers(int modifiers) {
        int out = 0;
        if ((modifiers & (InputEvent.CTRL_DOWN_MASK | InputEvent.CTRL_MASK)) != 0) out |= InputEvent.CTRL_DOWN_MASK;
        if ((modifiers & (InputEvent.META_DOWN_MASK | InputEvent.META_MASK)) != 0) out |= InputEvent.META_DOWN_MASK;
        if ((modifiers & (InputEvent.SHIFT_DOWN_MASK | InputEvent.SHIFT_MASK)) != 0) out |= InputEvent.SHIFT_DOWN_MASK;
        if ((modifiers & (InputEvent.ALT_DOWN_MASK | InputEvent.ALT_MASK)) != 0) out |= InputEvent.ALT_DOWN_MASK;
        return out;
    }

    private void attachToolbarButton() {
        ComponentFinder.whenFound(frame, JMeterToolBar.class, 500, 120, toolbar -> {
            if (!enabled || toolbarButton != null) {
                return;
            }
            for (Component comp : toolbar.getComponents()) {
                if (comp instanceof JButton existing && ACTION_CMD.equals(existing.getActionCommand())) {
                    return;
                }
            }
            JButton btn = new JButton(new ZoomIcon(SettingsIcon.SUPER_KEY.at(UiTokens.TOOLBAR_ICON)));
            btn.setActionCommand(ACTION_CMD);
            btn.setToolTipText("Super Key (" + CommandCenterConfig.shortcutHint() + ")");
            btn.getAccessibleContext().setAccessibleName("Super Key");
            btn.setFocusable(false);
            btn.addActionListener(e -> open(frame));

            int pos = insertPosition(toolbar.getComponents());
            if (pos >= 0 && pos < toolbar.getComponentCount()) {
                btn.setSize(toolbar.getComponent(pos).getSize());
                toolbar.add(btn, pos);
            } else {
                toolbar.add(btn);
            }
            toolbar.revalidate();
            toolbar.repaint();
            toolbarButton = btn;
            attachedToolbar = toolbar;
        });
    }

    private static int insertPosition(Component[] components) {
        for (int i = 0; i < components.length; i++) {
            if (components[i] instanceof JButton b && FeatherWandToolbar.isFeatherWandButton(b)) {
                return Math.min(i + 1, components.length);
            }
        }
        for (int i = 0; i < components.length; i++) {
            if (components[i] instanceof JButton b && "start".equals(b.getModel().getActionCommand())) {
                return i;
            }
        }
        return components.length;
    }

    /** Opens the unified Command Center anchored to {@code anchor} (or the main JMeter frame). */
    void open(Component anchor) {
        if (!enabled) {
            return;
        }
        if (activePalette != null && activePalette.isDisplayable()) {
            activePalette.dispose();
            activePalette = null;
        }
        Component target = anchor != null ? anchor : frame;
        List<CommandPalette.Command> all = collectUnifiedCommands();
        CommandPalette palette = CommandPalette.openUnified(
                target,
                all,
                true,
                CommandCenterConfig.dialogStyle(),
                CommandCenterConfig.openMode(),
                true,
                AiMenuItem::prefillInChat);
        activePalette = palette;
        palette.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                if (activePalette == palette) {
                    activePalette = null;
                }
            }
        });
    }

    /** Collects all Feather Wand, JMeter Element, JMeter Action, and Test Plan Node commands. */
    List<CommandPalette.Command> collectUnifiedCommands() {
        List<CommandPalette.Command> out = new ArrayList<>();
        Set<String> seenTitles = new LinkedHashSet<>();

        // 1. Global Feather Wand commands (work even before opening chat panel)
        addUnique(out, seenTitles, globalFeatherWandCommands());

        // 2. Active chat / session / settings commands
        if (chatCommandsSupplier != null) {
            List<CommandPalette.Command> chatCmds = chatCommandsSupplier.get();
            if (chatCmds != null) {
                addUnique(out, seenTitles, chatCmds);
            }
        }

        // 3. Feather Wand @ commands
        addUnique(out, seenTitles, atWorkflowCommands());

        // 4. All JMeter elements (with user + default aliases)
        Map<String, String> aliases = CommandCenterConfig.loadAliases();
        out.addAll(JMeterCatalogProvider.elementCommands(aliases));

        // 5. All native JMeter GUI actions
        out.addAll(JMeterCatalogProvider.actionCommands(frame));

        // 6. Live Test Plan tree nodes (for @ jump-to-element)
        out.addAll(JMeterCatalogProvider.planNodeCommands());

        return out;
    }

    private static void addUnique(
            List<CommandPalette.Command> target, Set<String> seenTitles, List<CommandPalette.Command> source) {
        for (CommandPalette.Command cmd : source) {
            if (seenTitles.add(cmd.title().toLowerCase(java.util.Locale.ROOT))) {
                target.add(cmd);
            }
        }
    }

    private List<CommandPalette.Command> globalFeatherWandCommands() {
        List<CommandPalette.Command> list = new ArrayList<>();
        if (toggleFeatherWand != null) {
            list.add(CommandPalette.Command.featherWand(
                    "Toggle Feather Wand", AiChatPanel.shortcutHint("A"), "Feather Wand",
                    "ai chat panel assistant", SettingsIcon.AGENT, toggleFeatherWand));
        }
        if (toggleAgentView != null) {
            list.add(CommandPalette.Command.featherWand(
                    "Full-window Agent view", FeatherWandToolbar.viewShortcutHint(), "Feather Wand",
                    "agent view fullscreen maximize", SettingsIcon.SCREEN, toggleAgentView));
        }
        list.add(CommandPalette.Command.featherWand(
                "Workload Designer", "", "Feather Wand",
                "@load rps throughput threads capacity", SettingsIcon.RUN,
                () -> AiMenuItem.runInChat("@load")));
        list.add(CommandPalette.Command.featherWand(
                "Correlation Studio", "", "Feather Wand",
                "correlate dynamic values extractor", SettingsIcon.CORRELATION,
                () -> new CorrelationReviewDialog(frame).setVisible(true)));
        list.add(CommandPalette.Command.featherWand(
                "Chaos Test", "", "Feather Wand",
                "@chaos kubernetes fault injection sla", SettingsIcon.CHAOS,
                () -> ChaosTestDialog.open(ChaosRequest.parse(""))));
        list.add(CommandPalette.Command.featherWand(
                "Record browser flow", "", "Feather Wand",
                "recording recorder capture browser playwright", SettingsIcon.RECORD, AiMenuItem::openRecordSetup));
        if (ParameterizeThisMenu.enabled()) {
            list.add(CommandPalette.Command.featherWand(
                    "Parameterize this", "", "Feather Wand",
                    "@param parameter variable csv data", SettingsIcon.PARAMETERIZE, ParameterizeThisMenu::open));
        }
        list.add(CommandPalette.Command.featherWand(
                "AI CLI Terminal", "", "Feather Wand",
                "claude code codex opencode cli terminal shell", SettingsIcon.TERMINAL,
                ClaudeCodeMenuItem::toggleTerminal));
        list.add(CommandPalette.Command.featherWand(
                "MCP Server", "", "Feather Wand",
                "mcp claude desktop cursor ide server", SettingsIcon.SERVER,
                () -> McpServerMenuItem.showDialogFor(frame)));
        list.add(CommandPalette.Command.featherWand(
                "Super Key: Time Saved Stats", "", "Feather Wand",
                "stats time saved speedup productivity impact metrics", SettingsIcon.STATS,
                () -> new CommandCenterStatsDialog(frame).setVisible(true)));
        list.add(CommandPalette.Command.featherWand(
                "Settings", "", "Feather Wand",
                "preferences options configure", SettingsIcon.SETTINGS,
                () -> SettingsLauncher.open(frame, null)));
        for (SettingsDialog.Section section : SettingsDialog.Section.values()) {
            list.add(CommandPalette.Command.featherWand(
                    "Settings: " + section.title, "", "Feather Wand",
                    "preferences options configure " + section.title.toLowerCase(java.util.Locale.ROOT),
                    section.icon, () -> SettingsLauncher.open(frame, section)));
        }
        return list;
    }

    private List<CommandPalette.Command> cachedAtWorkflowCommands;

    private List<CommandPalette.Command> atWorkflowCommands() {
        if (cachedAtWorkflowCommands != null) {
            return cachedAtWorkflowCommands;
        }
        List<CommandPalette.Command> list = new ArrayList<>();
        CommandIntellisenseProvider provider = new CommandIntellisenseProvider();
        for (String cmd : provider.getSuggestions("@")) {
            if ("@code".equals(cmd) || "@load".equals(cmd) || "@chaos".equals(cmd)) {
                continue;
            }
            String desc = CommandIntellisenseProvider.getDescription(cmd);
            boolean prefill = "@sla".equals(cmd) || "@this".equals(cmd) || "@testplan".equals(cmd)
                    || "@prompts".equals(cmd) || "@skills".equals(cmd);
            list.add(CommandPalette.Command.featherWand(
                    cmd + (desc.isEmpty() ? "" : " — " + desc),
                    "",
                    "Feather Wand",
                    cmd + " " + desc,
                    SettingsIcon.SUGGEST,
                    () -> {
                        if (prefill) {
                            AiMenuItem.prefillInChat(cmd + " ");
                        } else {
                            AiMenuItem.runInChat(cmd);
                        }
                    }));
        }
        cachedAtWorkflowCommands = List.copyOf(list);
        return cachedAtWorkflowCommands;
    }
}
