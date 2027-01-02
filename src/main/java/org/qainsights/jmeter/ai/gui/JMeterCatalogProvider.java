package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.event.ActionEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.stream.Collectors;
import javax.swing.Icon;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.MainFrame;
import org.apache.jmeter.gui.action.ActionNames;
import org.apache.jmeter.gui.action.ActionRouter;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.gui.util.MenuFactory;
import org.qainsights.jmeter.ai.gui.desktop.WorkspaceIcons;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Discovers JMeter elements (across all {@link MenuFactory} categories including installed plugins),
 * native JMeter GUI actions (from the live menu bar + {@link ActionNames}), and nodes in the
 * currently open Test Plan tree for the unified Command Center.
 */
final class JMeterCatalogProvider {

    private static final Logger log = LoggerFactory.getLogger(JMeterCatalogProvider.class);
    private static final Map<JMeterTreeNode, String> PLAN_NODE_IDENTITIES = new WeakHashMap<>();

    /** Context-only or internal JMeter action commands that shouldn't be triggered blindly. */
    private static final Set<String> IGNORED_ACTIONS = Set.of(
            "add", "add_all", "addParent", "change_language", "laf", "Change Parent",
            "check_dirty", "check_remove", "check_cut", "sub_tree_saved", "sub_tree_loaded",
            "duplicate", "remove", "insert_after", "insert_before", "drag_n_drop", "change_parent",
            "super_key_action", CommandCenterController.ACTION_CMD,
            FeatherWandToolbar.TOGGLE_ACTION, "toggle_claude_code_panel");

    private record CategorySpec(String menuFactoryKey, String label) { }

    private static final List<CategorySpec> CATEGORIES = List.of(
            new CategorySpec(MenuFactory.THREADS, "Thread Group"),
            new CategorySpec(MenuFactory.SAMPLERS, "Sampler"),
            new CategorySpec(MenuFactory.CONTROLLERS, "Controller"),
            new CategorySpec(MenuFactory.CONFIG_ELEMENTS, "Config"),
            new CategorySpec(MenuFactory.TIMERS, "Timer"),
            new CategorySpec(MenuFactory.PRE_PROCESSORS, "Pre-Processor"),
            new CategorySpec(MenuFactory.POST_PROCESSORS, "Post-Processor"),
            new CategorySpec(MenuFactory.ASSERTIONS, "Assertion"),
            new CategorySpec(MenuFactory.LISTENERS, "Listener"),
            new CategorySpec(MenuFactory.FRAGMENTS, "Fragment"),
            new CategorySpec(MenuFactory.NON_TEST_ELEMENTS, "Non-Test"));

    /** Parameterized actions that require a specific JMenuItem source (never invoke reflectively without one). */
    private static final Set<String> MENU_SOURCE_ONLY_ACTIONS = Set.of(
            "open_recent", "remote_start", "remote_stop", "remote_shut", "remote_exit");

    record ElementEntry(String name, String className, String categoryKey, String categoryLabel) { }

    private record ElementSearchAliases(String searchText, List<String> primaryAliases) { }

    record ActionEntry(String title, String actionCommand, String shortcut, JMenuItem menuItem) {
        ActionEntry(String title, String actionCommand, String shortcut) {
            this(title, actionCommand, shortcut, null);
        }
    }

    private record ElementCommandsCache(
            Map<String, String> aliases, int iconSize, String themeKey,
            List<CommandPalette.Command> commands) { }

    private static List<ElementEntry> cachedElements;
    private static List<ActionEntry> cachedReflectiveActions;
    private static ElementCommandsCache cachedElementCommands;

    private JMeterCatalogProvider() {
    }

    static synchronized void resetCache() {
        cachedElements = null;
        cachedElementCommands = null;
    }

    static synchronized Map<String, String> cachedElementAliasesForTest() {
        return cachedElementCommands != null ? cachedElementCommands.aliases() : null;
    }

    /** Returns all JMeter elements registered with {@link MenuFactory}, sorted alphabetically. */
    static synchronized List<ElementEntry> discoverElements() {
        if (cachedElements != null) {
            return cachedElements;
        }
        Map<String, ElementEntry> byClass = new LinkedHashMap<>();
        for (CategorySpec cat : CATEGORIES) {
            try {
                JMenu menu = MenuFactory.makeMenu(cat.menuFactoryKey(), ActionNames.ADD);
                if (menu != null) {
                    extractMenuItems(menu, cat, byClass);
                }
            } catch (Throwable t) {
                log.debug("Could not inspect MenuFactory category {}", cat.menuFactoryKey(), t);
            }
        }
        List<ElementEntry> sorted = new ArrayList<>(byClass.values());
        sorted.sort(Comparator.comparing(ElementEntry::name, String.CASE_INSENSITIVE_ORDER));
        cachedElements = List.copyOf(sorted);
        return cachedElements;
    }

    private static void extractMenuItems(Component comp, CategorySpec cat, Map<String, ElementEntry> out) {
        if (comp instanceof JMenuItem item && !(comp instanceof JMenu)) {
            String text = item.getText();
            String className = item.getName();
            if (className != null && !className.isBlank() && text != null && !text.isBlank()) {
                out.putIfAbsent(className, new ElementEntry(text.strip(), className.strip(),
                        cat.menuFactoryKey(), cat.label()));
            }
        }
        if (comp instanceof JMenu menu) {
            for (Component child : menu.getMenuComponents()) {
                extractMenuItems(child, cat, out);
            }
        } else if (comp instanceof JPopupMenu popup) {
            for (Component child : popup.getComponents()) {
                extractMenuItems(child, cat, out);
            }
        }
    }

    /**
     * Harvests native JMeter GUI actions from the live {@link JMenuBar} (preserving localized labels,
     * real accelerators, and {@link JMenuItem} targets for recent files / remote hosts) and
     * supplements only with {@link ActionNames} constants not present anywhere in the menu bar.
     */
    static List<ActionEntry> discoverActions(MainFrame mainFrame) {
        return discoverActions(mainFrame != null ? mainFrame.getJMenuBar() : null);
    }

    static List<ActionEntry> discoverActions(JMenuBar menuBar) {
        Map<String, ActionEntry> entries = new LinkedHashMap<>();
        Set<String> seenMenuCommands = new HashSet<>();
        boolean isMac = FeatherWandToolbar.isMac();
        if (menuBar != null) {
            harvestMenuBar(menuBar, entries, seenMenuCommands, isMac);
        }
        harvestReflectiveActionNames(entries, seenMenuCommands);
        List<ActionEntry> sorted = new ArrayList<>(entries.values());
        sorted.sort(Comparator.comparing(ActionEntry::title, String.CASE_INSENSITIVE_ORDER));
        return sorted;
    }

    private static void harvestMenuBar(
            JMenuBar bar, Map<String, ActionEntry> out, Set<String> seenMenuCommands, boolean isMac) {
        for (int i = 0; i < bar.getMenuCount(); i++) {
            JMenu top = bar.getMenu(i);
            if (top == null || top instanceof FeatherWandMenu) {
                continue;
            }
            harvestMenu(top, "", out, seenMenuCommands, isMac);
        }
    }

    private static void harvestMenu(
            JMenu menu, String submenuPrefix, Map<String, ActionEntry> out,
            Set<String> seenMenuCommands, boolean isMac) {
        for (Component child : menu.getMenuComponents()) {
            if (child instanceof JMenu sub) {
                // Skip Look & Feel / Language submenus that flood the palette with 50+ items.
                String cmd = sub.getActionCommand();
                if (!"laf".equalsIgnoreCase(cmd) && !"change_language".equalsIgnoreCase(cmd)) {
                    String subName = cleanMenuText(sub.getText());
                    String nextPrefix = subName.isEmpty() ? submenuPrefix
                            : (submenuPrefix.isEmpty() ? subName + ": " : submenuPrefix + subName + ": ");
                    harvestMenu(sub, nextPrefix, out, seenMenuCommands, isMac);
                }
            } else if (child instanceof JMenuItem item) {
                String cmd = item.getActionCommand();
                if (cmd == null || cmd.isBlank()) {
                    continue;
                }
                // Record every menu-bar command (enabled OR disabled) so reflective discovery
                // never re-adds a command that JMeter intentionally disabled (e.g. Start while running).
                seenMenuCommands.add(cmd);
                if (!item.isEnabled()) {
                    continue;
                }
                String text = cleanMenuText(item.getText());
                if (text.isEmpty() || IGNORED_ACTIONS.contains(cmd) || isFeatherWandMenuItem(item)) {
                    continue;
                }
                KeyStroke accel = item.getAccelerator();
                String shortcut = accel != null ? CommandCenterConfig.formatShortcut(accel, isMac) : "";
                boolean parameterized = MENU_SOURCE_ONLY_ACTIONS.contains(cmd)
                        || (!submenuPrefix.isEmpty() && item.getName() != null && !item.getName().isBlank());
                String displayTitle = parameterized && !submenuPrefix.isEmpty()
                        ? submenuPrefix + text
                        : text;
                String identity = parameterized
                        ? cmd + "::" + (item.getName() != null ? item.getName() : "") + "::" + displayTitle
                        : cmd;
                out.putIfAbsent(identity, new ActionEntry(displayTitle, cmd, shortcut, item));
            }
        }
    }

    private static String cleanMenuText(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String cleaned = text.strip();
        if (cleaned.endsWith("...") || cleaned.endsWith("\u2026")) {
            cleaned = cleaned.replaceAll("(\\.\\.\\.|\\u2026)$", "").strip();
        }
        return cleaned;
    }

    private static boolean isFeatherWandMenuItem(JMenuItem item) {
        String pkg = item.getClass().getName();
        return pkg.startsWith("org.qainsights.jmeter.ai.");
    }

    private static synchronized List<ActionEntry> reflectiveActionNames() {
        if (cachedReflectiveActions != null) {
            return cachedReflectiveActions;
        }
        List<ActionEntry> discovered = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        try {
            for (Field field : ActionNames.class.getDeclaredFields()) {
                int mods = field.getModifiers();
                if (Modifier.isPublic(mods) && Modifier.isStatic(mods) && Modifier.isFinal(mods)
                        && field.getType() == String.class) {
                    String cmd = (String) field.get(null);
                    if (cmd == null || cmd.isBlank()
                            || IGNORED_ACTIONS.contains(cmd)
                            || MENU_SOURCE_ONLY_ACTIONS.contains(cmd)
                            || !seen.add(cmd)) {
                        continue;
                    }
                    discovered.add(new ActionEntry(humanizeActionCommand(cmd), cmd, "", null));
                }
            }
        } catch (Exception e) {
            log.debug("Could not reflectively enumerate ActionNames", e);
        }
        cachedReflectiveActions = List.copyOf(discovered);
        return cachedReflectiveActions;
    }

    private static void harvestReflectiveActionNames(
            Map<String, ActionEntry> out, Set<String> seenMenuCommands) {
        for (ActionEntry entry : reflectiveActionNames()) {
            if (!seenMenuCommands.contains(entry.actionCommand()) && !out.containsKey(entry.actionCommand())) {
                out.put(entry.actionCommand(), entry);
                seenMenuCommands.add(entry.actionCommand());
            }
        }
    }

    static String humanizeActionCommand(String actionCommand) {
        if (actionCommand == null || actionCommand.isBlank()) {
            return "";
        }
        String normalized = actionCommand.replace("action.", "").replace('.', '_').replace(' ', '_');
        return Arrays.stream(normalized.split("_"))
                .filter(w -> !w.isEmpty())
                .map(w -> Character.toUpperCase(w.charAt(0)) + w.substring(1).toLowerCase(Locale.ROOT))
                .collect(Collectors.joining(" "));
    }

    /** Builds unified {@link CommandPalette.Command} entries for all discovered JMeter elements. */
    static synchronized List<CommandPalette.Command> elementCommands(Map<String, String> aliases) {
        int iconSize = Math.round(UiTokens.COMPOSER_MENU_ICON * UiTokens.zoom());
        Map<String, String> normalizedAliases = aliases == null ? Map.of() : aliases;
        ElementCommandsCache cache = cachedElementCommands;
        String themeKey = ThemeColors.isDark() + ":" + ThemeColors.accent().getRGB();
        if (cache != null && cache.iconSize() == iconSize && cache.aliases().equals(normalizedAliases)
                && cache.themeKey().equals(themeKey)) {
            return cache.commands();
        }
        List<CommandPalette.Command> out = new ArrayList<>();
        for (ElementEntry entry : discoverElements()) {
            Icon icon = WorkspaceIcons.forElementClass(entry.className(), entry.categoryKey(), iconSize);
            ElementSearchAliases searchAliases = buildElementSearchAliases(entry, normalizedAliases);
            out.add(CommandPalette.Command.elementWithCount(
                    entry.name(),
                    entry.categoryLabel(),
                    entry.className(),
                    searchAliases.searchText(),
                    icon,
                    count -> CommandCenterInjector.injectCount(entry.className(), count),
                    searchAliases.primaryAliases()));
        }
        List<CommandPalette.Command> snapshot = List.copyOf(out);
        cachedElementCommands = new ElementCommandsCache(
                Map.copyOf(normalizedAliases), iconSize, themeKey, snapshot);
        return snapshot;
    }

    private static ElementSearchAliases buildElementSearchAliases(ElementEntry entry, Map<String, String> aliases) {
        List<String> primaryAliases = new ArrayList<>();
        StringBuilder primary = new StringBuilder();
        StringBuilder secondary = new StringBuilder();
        String simple = entry.className();
        int dot = simple.lastIndexOf('.');
        String simpleName = dot >= 0 && dot + 1 < simple.length() ? simple.substring(dot + 1) : simple;
        if (aliases != null && !aliases.isEmpty()) {
            String lowerName = entry.name().toLowerCase(Locale.ROOT);
            String lowerClass = entry.className().toLowerCase(Locale.ROOT);
            String lowerSimple = simpleName.toLowerCase(Locale.ROOT);
            for (Map.Entry<String, String> alias : aliases.entrySet()) {
                String target = alias.getValue();
                boolean exactTarget = lowerName.equals(target) || lowerSimple.equals(target);
                if (exactTarget) {
                    primaryAliases.add(alias.getKey());
                    primary.append(alias.getKey()).append(' ');
                } else if (lowerName.contains(target) || lowerClass.contains(target)) {
                    secondary.append(alias.getKey()).append(' ');
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append(primary);
        sb.append(entry.categoryLabel()).append(' ');
        if (!simpleName.isBlank()) {
            sb.append(simpleName).append(' ');
        }
        sb.append(secondary);
        return new ElementSearchAliases(sb.toString().strip(), List.copyOf(primaryAliases));
    }

    /** Builds unified {@link CommandPalette.Command} entries for native JMeter GUI actions. */
    static List<CommandPalette.Command> actionCommands(MainFrame mainFrame) {
        int iconSize = Math.round(UiTokens.COMPOSER_MENU_ICON * UiTokens.zoom());
        List<CommandPalette.Command> out = new ArrayList<>();
        for (ActionEntry entry : discoverActions(mainFrame)) {
            Icon icon = WorkspaceIcons.forActionCommand(entry.actionCommand(), iconSize);
            if (icon == null) {
                icon = SettingsIcon.RUN;
            }
            out.add(CommandPalette.Command.jmeterAction(
                    entry.title(),
                    entry.shortcut(),
                    entry.actionCommand(),
                    icon,
                    () -> {
                        try {
                            if (entry.menuItem() != null) {
                                // Re-check enabled state at execution time and click the real JMenuItem
                                // so LoadRecentProject / RemoteStart receive their expected event source.
                                if (entry.menuItem().isEnabled()) {
                                    entry.menuItem().doClick(0);
                                }
                            } else {
                                ActionRouter.getInstance().doActionNow(
                                        new ActionEvent(
                                                mainFrame != null ? mainFrame : new Object(),
                                                ActionEvent.ACTION_PERFORMED,
                                                entry.actionCommand()));
                            }
                        } catch (Exception e) {
                            log.warn("Failed to run JMeter action '{}'", entry.actionCommand(), e);
                        }
                    }));
        }
        return out;
    }

    /** Builds navigation commands for every node currently in the open JMeter Test Plan tree. */
    static List<CommandPalette.Command> planNodeCommands() {
        List<CommandPalette.Command> out = new ArrayList<>();
        GuiPackage gui = GuiPackage.getInstance();
        if (gui == null || gui.getTreeModel() == null) {
            return out;
        }
        JMeterTreeModel model = gui.getTreeModel();
        if (!(model.getRoot() instanceof DefaultMutableTreeNode root)) {
            return out;
        }
        int iconSize = Math.round(UiTokens.COMPOSER_MENU_ICON * UiTokens.zoom());
        Enumeration<?> nodes = root.preorderEnumeration();
        while (nodes.hasMoreElements()) {
            Object next = nodes.nextElement();
            if (next == root || !(next instanceof JMeterTreeNode node)) {
                continue;
            }
            String name = node.getName();
            if (name == null || name.isBlank()) {
                continue;
            }
            String typeLabel = node.getTestElement() != null
                    ? node.getTestElement().getClass().getSimpleName()
                    : "Element";
            Icon icon = WorkspaceIcons.forTestElement(node.getTestElement(), iconSize);
            String displayName = node.isEnabled() ? name : name + " (disabled)";
            out.add(CommandPalette.Command.planNode(
                    displayName,
                    "In Plan",
                    typeLabel,
                    icon,
                    () -> selectNodeInTree(node),
                    planNodeIdentity(node)));
        }
        return out;
    }

    static String planNodeIdentity(JMeterTreeNode node) {
        synchronized (PLAN_NODE_IDENTITIES) {
            return PLAN_NODE_IDENTITIES.computeIfAbsent(node, key -> UUID.randomUUID().toString());
        }
    }

    private static void selectNodeInTree(JMeterTreeNode node) {
        GuiPackage gui = GuiPackage.getInstance();
        if (gui == null || gui.getTreeListener() == null) {
            return;
        }
        JTree tree = gui.getTreeListener().getJTree();
        if (tree == null) {
            return;
        }
        TreePath path = new TreePath(node.getPath());
        tree.setSelectionPath(path);
        tree.scrollPathToVisible(path);
        tree.requestFocusInWindow();
    }
}
