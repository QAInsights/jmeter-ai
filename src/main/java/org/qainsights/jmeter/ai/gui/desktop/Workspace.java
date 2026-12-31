package org.qainsights.jmeter.ai.gui.desktop;

import com.formdev.flatlaf.ui.FlatUIUtils;
import java.awt.*;
import java.awt.event.*;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Enumeration;
import java.util.Locale;
import java.util.function.IntConsumer;
import javax.swing.*;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.FontUIResource;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.MainFrame;
import org.apache.jmeter.gui.action.ActionNames;
import org.apache.jmeter.gui.action.ActionRouter;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jorphan.gui.JFactory;
import org.apache.jorphan.gui.JMeterUIDefaults;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

import static org.qainsights.jmeter.ai.gui.theme.UiTokens.*;

/** A reversible set of decorations. Never recreate TestElement editors or listener models. */
final class Workspace {
    private final MainFrame frame;
    private final Appearance style;
    private final LastRunPanel results;
    private final WorkspaceIcons icons;
    private final LookAndFeel classic;
    private final Deque<Runnable> restore = new ArrayDeque<>();
    private final NativeEditors editors;
    private final JTextField search = new JTextField();

    Workspace(MainFrame frame, Appearance style, LastRunPanel results, Workspace previous) {
        classic = previous == null ? UIManager.getLookAndFeel() : previous.classic;
        if (previous != null) search.setText(previous.search.getText());
        this.frame = frame;
        this.style = style;
        this.results = results;
        icons = new WorkspaceIcons(style.scale(COMPOSER_TOOL_ICON));
        editors = new NativeEditors(style, icons);
    }

    void apply(IntConsumer zoom, Runnable settings) {
        LookAndFeel laf = style.theme().createLaf();
        // JMeter eagerly resolves and scales FlatLaf's lazy fonts during
        // installation when classic zoom differs from 100%.
        float classicScale = JMeterUIDefaults.INSTANCE.getScale();
        try {
            JMeterUIDefaults.INSTANCE.setScale(1f);
            setLookAndFeel(laf);
        } finally {
            JMeterUIDefaults.INSTANCE.setScale(classicScale);
        }
        defaults();
        refresh();
        plan(frame.getTree());
        JToolBar bar = GuiPackage.getInstance().getMainToolbar();
        if (style.lastRun() && MacAppearanceControls.workspaceOf(bar) instanceof JPanel panel
                && panel.getLayout() instanceof BorderLayout layout && layout.getLayoutComponent(BorderLayout.SOUTH) == null) {
            panel.add(results, BorderLayout.SOUTH);
            restore.push(() -> panel.remove(results));
            results.attach(style);
        }
        shortcuts(zoom, settings);
        editors.install(frame);
    }

    private static void setLookAndFeel(LookAndFeel laf) {
        try {
            UIManager.setLookAndFeel(laf);
        } catch (UnsupportedLookAndFeelException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private void refresh() {
        // JMeter's epoch will also update editors currently detached from the viewport.
        GuiPackage.getInstance().updateUIForHiddenComponents();
        for (Window window : Window.getWindows()) {
            if (window == frame && UIManager.getLookAndFeel() == classic) {
                // Swing alone skips JMeter's dynamic title fonts, syntax themes
                // and scaled control sizes, especially for newly created editors.
                JFactory.updateUi(frame.getRootPane());
            } else if (window.isDisplayable() || window instanceof MainFrame) {
                SwingUtilities.updateComponentTreeUI(window);
            }
        }
    }

    void detach() {
        editors.close();
        while (!restore.isEmpty()) {
            restore.pop().run();
        }
    }

    void close() {
        setLookAndFeel(classic);
        detach();
        refresh();
    }

    private void defaults() {
        styleDefaults(style);
    }

    static void styleDefaults(Appearance style) {
        // Put the overrides in the temporary LAF table. Swing discards it on restore.
        UIDefaults ui = UIManager.getLookAndFeelDefaults();
        ui.put("defaultFont", new FontUIResource(style.font()));
        ui.put("FeatherWand.interfaceFont", style.font());
        ui.put("FeatherWand.editorFont", style.codeFont());
        ui.put("FeatherWand.zoom", style.zoom());
        Color accent = style.theme().takesAccent() ? style.accent()
                : ThemeColors.themeColor("Component.accentColor", style.accent());
        Color[] surfaces = {ThemeColors.canvas(), ThemeColors.themeColor("Panel.background", ThemeColors.canvas()),
                ThemeColors.themeColor("Tree.background", ThemeColors.canvas())};
        for (int step = 0; step < 100 && !readable(accent, surfaces); step++) {
            accent = ThemeColors.blend(style.dark() ? Color.WHITE : Color.BLACK, accent, 0.12f);
        }
        var highlight = new ColorUIResource(accent);
        ui.put("FeatherWand.accent", highlight);
        for (String key : new String[]{"Component.focusColor", "Component.focusedBorderColor", "Component.accentColor",
                "TabbedPane.underlineColor", "TabbedPane.selectedForeground", "CheckBox.icon.selectedBackground",
                "CheckBox.icon.selectedBorderColor", "Slider.thumbColor", "Slider.trackValueColor"}) {
            ui.put(key, highlight);
        }
        ui.put("ToolBar.background", new ColorUIResource(ThemeColors.subtleSurface()));
        ui.put("TableHeader.background", new ColorUIResource(ThemeColors.subtleSurface()));
        if (!style.theme().takesAccent()) {
            readableText(ui);
            for (String prefix : new String[]{"Tree", "Table", "List"}) {
                ui.put(prefix + ".selectionInactiveBackground", new ColorUIResource(ThemeColors.accentSoft()));
                ui.put(prefix + ".selectionInactiveForeground", new ColorUIResource(ThemeColors.foreground()));
            }
            visibleBorders(ui);
            controlStates(ui, accent);
            readableButton(ui, "Button.");
            readableButton(ui, "Button.default.");
        }
        ui.put("CheckBox.icon.checkmarkColor", new ColorUIResource(ThemeColors.onAccent()));
        for (String prefix : new String[]{"Tree", "Table", "List", "Menu", "MenuItem", "TextField", "ComboBox"}) {
            ui.put(prefix + ".selectionBackground", new ColorUIResource(ThemeColors.selectedBackground()));
            ui.put(prefix + ".selectionForeground", new ColorUIResource(ThemeColors.foreground()));
        }
        ui.put("Tree.paintLines", style.guides());
        ui.put("Tree.lineColor", new ColorUIResource(ThemeColors.border()));
        ui.put("Tree.wideSelection", true);
        ui.put("Tree.leftChildIndent", COMPOSER_INSET);
        ui.put("Tree.rightChildIndent", COMPOSER_INSET);
        ui.put("Tree.rowHeight", style.rowHeight());
        ui.put("Table.rowHeight", style.rowHeight());
        ui.put("TabbedPane.tabHeight", style.rowHeight());
        ui.put("Component.minimumHeight", style.rowHeight());
        ui.put("Component.focusWidth", 1);
        ui.put("Component.arc", RADIUS_SMALL);
        ui.put("Button.arc", RADIUS_SMALL);
        ui.put("TextComponent.arc", RADIUS_SMALL);
        ui.put("MenuItem.selectionArc", RADIUS_SMALL);
        ui.put("MenuItem.selectionInsets", new Insets(1, SPACE_1, 1, SPACE_1));
        ui.put("TitledBorder.titleColor", highlight);
        ui.put("TitledBorder.font", new FontUIResource(heading(style.font())));
    }

    private static boolean readable(Color color, Color... backgrounds) {
        for (Color background : backgrounds) {
            if (ThemeColors.contrastRatio(color, background) < 4.5) return false;
        }
        return true;
    }

    /** Several IDE palettes ship tree, button and disabled text that is too faint for JMeter's dense forms. */
    private static void readableText(UIDefaults ui) {
        // Selected rows and Feather Wand surfaces reuse the label color on an accent tint.
        ui.put("Label.foreground", new ColorUIResource(
                ThemeColors.readable(ThemeColors.foreground(), ThemeColors.selectedBackground())));
        for (String prefix : new String[]{"Label", "Tree", "Table", "TableHeader", "List", "MenuBar", "Menu", "MenuItem",
                "CheckBoxMenuItem", "RadioButtonMenuItem", "PopupMenu", "Button", "ToggleButton", "CheckBox", "RadioButton",
                "ComboBox", "Spinner", "TextField", "FormattedTextField", "PasswordField", "TextArea", "TextPane",
                "EditorPane", "TabbedPane", "ToolTip", "OptionPane"}) {
            Color background = ui.getColor(prefix + ".background");
            if (background == null) background = ThemeColors.themeColor("Panel.background", ThemeColors.canvas());
            Color foreground = ui.getColor(prefix + ".foreground");
            if (foreground != null) {
                ui.put(prefix + ".foreground", new ColorUIResource(ThemeColors.readable(foreground, background)));
            }
            for (String state : new String[]{".disabledForeground", ".disabledText", ".inactiveForeground",
                    ".acceleratorForeground"}) {
                Color muted = ui.getColor(prefix + state);
                if (muted == null) continue;
                Color text = ThemeColors.themeColor("Label.foreground", Color.GRAY);
                for (int step = 1; step <= 20 && ThemeColors.contrastRatio(muted, background) < 3; step++) {
                    muted = ThemeColors.blend(text, muted, 0.1f);
                }
                ui.put(prefix + state, new ColorUIResource(muted));
            }
        }
    }

    private static void readableButton(UIDefaults ui, String prefix) {
        // FlatLaf paints the start and end colors instead of the background when a theme sets them.
        Color fill = ui.getColor(prefix + "startBackground");
        if (fill == null) fill = ui.getColor(prefix + "background");
        Color text = ui.getColor(prefix + "foreground");
        if (fill == null || text == null) return;
        text = ThemeColors.readable(text, fill);
        ui.put(prefix + "foreground", new ColorUIResource(text));
        // Adjust the fill, not the text: a state text color would override the label color of custom painted buttons.
        Color away = ThemeColors.contrastRatio(text, Color.BLACK) > ThemeColors.contrastRatio(text, Color.WHITE)
                ? Color.BLACK : Color.WHITE;
        for (String state : new String[]{"focused", "hover", "pressed"}) {
            Color raw = ui.getColor(prefix + state + "Background");
            if (raw == null) continue;
            // FlatLaf derives state colors from the painted fill, so the raw value is not what shows.
            Color painted = FlatUIUtils.deriveColor(raw, fill);
            if (ThemeColors.contrastRatio(text, painted) >= 4.5) continue;
            for (int step = 1; step <= 20 && ThemeColors.contrastRatio(text, painted) < 4.5; step++) {
                painted = ThemeColors.blend(away, painted, 0.1f);
            }
            ui.put(prefix + state + "Background", new ColorUIResource(painted));
        }
    }

    /** Some palettes draw field and button outlines in almost the panel color. */
    private static void visibleBorders(UIDefaults ui) {
        Color panel = ThemeColors.themeColor("Panel.background", ThemeColors.canvas());
        for (String key : new String[]{"Component.borderColor", "Button.borderColor", "Button.startBorderColor",
                "Button.endBorderColor", "ToggleButton.borderColor", "CheckBox.icon.borderColor", "Table.gridColor",
                "Separator.foreground", "PopupMenu.borderColor"}) {
            Color border = ui.getColor(key);
            if (border == null) continue;
            for (int step = 0; step < 20 && ThemeColors.contrastRatio(border, panel) < 1.5; step++) {
                border = ThemeColors.blend(ThemeColors.foreground(), border, 0.1f);
            }
            ui.put(key, new ColorUIResource(border));
        }
    }

    /** Each palette styles selected, hover and disabled controls differently, or not at all. */
    private static void controlStates(UIDefaults ui, Color accent) {
        Color panel = ThemeColors.themeColor("Panel.background", ThemeColors.canvas());
        Color outline = ThemeColors.readable(ThemeColors.blend(ThemeColors.foreground(), panel, 0.5f), panel);
        for (String icon : new String[]{"CheckBox.icon", "CheckBox.icon[filled]"}) {
            ui.put(icon + ".background", new ColorUIResource(ThemeColors.canvas()));
            ui.put(icon + ".borderColor", new ColorUIResource(outline));
            for (String state : new String[]{".selected", ".focusedSelected", ".hoverSelected", ".pressedSelected"}) {
                ui.put(icon + state + "Background", new ColorUIResource(accent));
                ui.put(icon + state + "BorderColor", new ColorUIResource(accent));
            }
            for (String state : new String[]{".checkmarkColor", ".focusedCheckmarkColor"}) {
                ui.put(icon + state, new ColorUIResource(ThemeColors.onAccent()));
            }
        }
        for (String button : new String[]{"Button.toolbar", "ToggleButton.toolbar"}) {
            ui.put(button + ".hoverBackground", new ColorUIResource(ThemeColors.hoverBackground()));
            ui.put(button + ".pressedBackground", new ColorUIResource(ThemeColors.accentHover()));
            ui.put(button + ".selectedBackground", new ColorUIResource(ThemeColors.accentSoft()));
        }
        var disabled = new ColorUIResource(ThemeColors.blend(ThemeColors.border(), panel, 0.6f));
        for (String key : new String[]{"Component.disabledBorderColor", "Button.disabledBorderColor"}) {
            ui.put(key, disabled);
        }
    }

    private void plan(JTree tree) {
        var renderer = tree.getCellRenderer();
        int gap = renderer instanceof JLabel label ? label.getIconTextGap() : 0;
        var scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, tree);
        JViewport previous = scroll.getColumnHeader();
        var border = scroll.getBorder();
        scroll.setBorder(BorderFactory.createEmptyBorder());
        restore.push(() -> {
            if (renderer instanceof JLabel label) label.setIconTextGap(gap);
            tree.setCellRenderer(renderer);
            scroll.setColumnHeader(previous);
            scroll.setBorder(border);
        });
        // Let the Tree.rowHeight UI default track the active look and feel.
        // An explicit setRowHeight would permanently disable Swing's updates.
        tree.setCellRenderer((t, value, selected, expanded, leaf, row, focus) -> {
            Component component = renderer.getTreeCellRendererComponent(t, value, selected, expanded, leaf, row, focus);
            if (component instanceof JLabel label && value instanceof JMeterTreeNode node) {
                var element = node.getTestElement();
                Icon icon = icons.get(WorkspaceIcons.element(element));
                label.setIcon(icon);
                if (!node.isEnabled()) {
                    label.setDisabledIcon(UIManager.getLookAndFeel().getDisabledIcon(label, icon));
                }
                label.setIconTextGap(BUTTON_COMPACT_HORIZONTAL_INSET);
                if (style.methods() && element instanceof HTTPSamplerBase http) {
                    label.setText(http.getMethod() + "   " + node.getName());
                }
            }
            return component;
        });
        JPanel tools = new JPanel(new BorderLayout(SPACE_1, 0));
        tools.setBorder(BorderFactory.createEmptyBorder(SPACE_2, SPACE_2, SPACE_2, SPACE_2));
        search.updateUI();
        search.putClientProperty("JTextField.placeholderText", "Find element");
        search.putClientProperty("JTextField.leadingIcon", icons.get("magnifyingglass"));
        search.putClientProperty("JTextField.showClearButton", true);
        search.getAccessibleContext().setAccessibleName("Find next element by name");
        search.addActionListener(event -> find(tree, search.getText()));
        tools.add(search);
        var menu = new DsButton(icons.get("plus"), "Actions for selected element");
        menu.addActionListener(event -> {
            if (tree.getLastSelectedPathComponent() instanceof JMeterTreeNode node) {
                JPopupMenu popup = node.createPopupMenu();
                if (popup != null) popup.show(menu, 0, menu.getHeight());
            }
        });
        tools.add(menu, BorderLayout.EAST);
        var header = new JViewport();
        header.setView(tools);
        scroll.setColumnHeader(header);
    }

    private static void find(JTree tree, String input) {
        String query = input.strip().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) return;
        var root = (DefaultMutableTreeNode) tree.getModel().getRoot();
        Enumeration<?> nodes = root.preorderEnumeration();
        Object current = tree.getLastSelectedPathComponent();
        boolean afterCurrent = current == null;
        JMeterTreeNode match = null;
        while (nodes.hasMoreElements()) {
            Object value = nodes.nextElement();
            if (value != root && value instanceof JMeterTreeNode node
                    && node.getName().toLowerCase(Locale.ROOT).contains(query)) {
                if (afterCurrent) {
                    match = node;
                    break;
                }
                if (match == null) match = node;
            }
            if (current == value) afterCurrent = true;
        }
        if (match != null) {
            TreePath path = new TreePath(match.getPath());
            tree.setSelectionPath(path);
            tree.scrollPathToVisible(path);
        } else {
            Toolkit.getDefaultToolkit().beep();
        }
    }

    private void shortcuts(IntConsumer zoom, Runnable settings) {
        int mask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        Runnable in = () -> zoom.accept(Appearance.ZOOM_STEP);
        Runnable out = () -> zoom.accept(-Appearance.ZOOM_STEP);
        for (Component component : frame.getJMenuBar().getComponents()) {
            if (!(component instanceof JMenu menu)) continue;
            for (Component child : menu.getMenuComponents()) {
                if (!(child instanceof JMenuItem item)) continue;
                String command = item.getActionCommand();
                if (ActionNames.COLLAPSE_ALL.equals(command)) {
                    // JMeter assigns Ctrl+- to Collapse All in classic mode.
                    KeyStroke original = item.getAccelerator();
                    item.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, mask | InputEvent.ALT_DOWN_MASK));
                    restore.push(() -> item.setAccelerator(original));
                } else if (ActionNames.ZOOM_IN.equals(command) || ActionNames.ZOOM_OUT.equals(command)) {
                    ActionListener listener = event -> {
                        if (ActionNames.ZOOM_IN.equals(command)) in.run();
                        else out.run();
                    };
                    item.removeActionListener(ActionRouter.getInstance());
                    item.addActionListener(listener);
                    restore.push(() -> {
                        item.removeActionListener(listener);
                        item.addActionListener(ActionRouter.getInstance());
                    });
                }
            }
        }
        // JMeter registers Ctrl+0 on the tree for the entire window and handles
        // keypad minus in a KeyListener. Root-pane bindings can lose to both.
        var manager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        KeyEventDispatcher dispatcher = event -> {
            if (event.getID() != KeyEvent.KEY_PRESSED || event.isConsumed()
                    || manager.getFocusedWindow() != frame) return false;
            int modifiers = event.getModifiersEx();
            int key = event.getKeyCode();
            if (modifiers == mask) {
                switch (key) {
                    case KeyEvent.VK_EQUALS, KeyEvent.VK_ADD, KeyEvent.VK_PLUS -> in.run();
                    case KeyEvent.VK_MINUS, KeyEvent.VK_SUBTRACT -> out.run();
                    case KeyEvent.VK_0, KeyEvent.VK_NUMPAD0 -> zoom.accept(0);
                    case KeyEvent.VK_COMMA -> settings.run();
                    default -> { return false; }
                }
            } else if (key == KeyEvent.VK_EQUALS && modifiers == (mask | InputEvent.SHIFT_DOWN_MASK)) {
                in.run();
            } else {
                return false;
            }
            event.consume();
            return true;
        };
        manager.addKeyEventDispatcher(dispatcher);
        restore.push(() -> manager.removeKeyEventDispatcher(dispatcher));
        var inputs = frame.getTree().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        Object quick = inputs.get(KeyStroke.getKeyStroke(KeyEvent.VK_0, mask));
        KeyStroke alternate = KeyStroke.getKeyStroke(KeyEvent.VK_0, mask | InputEvent.ALT_DOWN_MASK);
        if (quick != null && inputs.get(alternate) == null) {
            inputs.put(alternate, quick);
            restore.push(() -> inputs.remove(alternate));
        }
    }
}
