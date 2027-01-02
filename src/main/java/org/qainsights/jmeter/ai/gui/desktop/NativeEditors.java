package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.*;
import java.awt.event.*;
import java.beans.PropertyChangeListener;
import java.util.Collections;
import java.util.WeakHashMap;
import java.util.Set;
import javax.swing.*;
import javax.swing.event.ChangeListener;
import javax.swing.text.JTextComponent;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import javax.swing.tree.DefaultMutableTreeNode;
import net.miginfocom.swing.MigLayout;
import org.apache.jmeter.gui.MainFrame;
import org.apache.jmeter.assertions.gui.AssertionGui;
import org.apache.jmeter.gui.util.FilePanel;
import org.apache.jmeter.gui.util.JMeterToolBar;
import org.apache.jmeter.gui.util.TextAreaCellRenderer;
import org.apache.jmeter.gui.util.TextAreaTableCellEditor;
import org.apache.jmeter.assertions.AssertionResult;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.protocol.http.config.gui.UrlConfigGui;
import org.apache.jmeter.threads.gui.ThreadGroupGui;
import org.apache.jmeter.util.ScopePanel;
import org.apache.jmeter.visualizers.SearchTreePanel;
import org.apache.jmeter.visualizers.ViewResultsFullVisualizer;
import org.apache.jorphan.gui.ui.TextComponentUI;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.Style;
import org.fife.ui.rsyntaxtextarea.SyntaxScheme;
import org.fife.ui.rsyntaxtextarea.Theme;
import org.qainsights.jmeter.ai.gui.BrandLogo;
import org.qainsights.jmeter.ai.gui.FeatherWandToolbar;
import org.qainsights.jmeter.ai.gui.SettingsIcon;
import org.qainsights.jmeter.ai.gui.WrapLayout;
import org.qainsights.jmeter.ai.gui.ZoomIcon;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

import static org.qainsights.jmeter.ai.gui.theme.UiTokens.*;

/** Update mounted editor subtrees and menu items once, without polling or scanning the sample model. */
final class NativeEditors {
    private static final int MIN_RESULTS_WIDTH = 300;
    private static final int SIDE_BY_SIDE_WIDTH = 520;
    private final Appearance style;
    private final WorkspaceIcons icons;
    private final Set<JComponent> changed = Collections.newSetFromMap(new WeakHashMap<>());
    private final Object undo = new Object();
    private final Set<Component> visited = Collections.newSetFromMap(new WeakHashMap<>());
    private final AWTEventListener mounts = this::mounted;
    private final ChangeListener menus = event -> menuChanged();
    private boolean active;

    NativeEditors(Appearance style, WorkspaceIcons icons) {
        this.style = style;
        this.icons = icons;
    }

    void install(MainFrame frame) {
        active = true;
        visit(frame);
        Toolkit.getDefaultToolkit().addAWTEventListener(mounts, AWTEvent.CONTAINER_EVENT_MASK);
        MenuSelectionManager.defaultManager().addChangeListener(menus);
    }

    private void mounted(AWTEvent event) {
        if (event instanceof ContainerEvent added && added.getID() == ContainerEvent.COMPONENT_ADDED
                && (added.getContainer() instanceof JViewport || added.getContainer() instanceof JTabbedPane
                || added.getContainer() instanceof JMeterToolBar || added.getContainer() instanceof JSplitPane)) {
            Component child = added.getChild();
            SwingUtilities.invokeLater(() -> {
                if (active && child.isDisplayable() && !visited.contains(child)) visit(child);
            });
        }
    }

    private void menuChanged() {
        for (MenuElement element : MenuSelectionManager.defaultManager().getSelectedPath()) {
            if (element instanceof JMenu menu) {
                // Style the selected submenu before JMeter's MenuScroller hides off-screen rows.
                decorateMenu(menu.getPopupMenu());
            } else if (element instanceof JPopupMenu popup) {
                decorateMenu(popup);
            }
        }
    }

    void decorateMenu(JPopupMenu popup) {
        if (popup.getClientProperty(undo) != null) return;
        remember(popup, () -> {});
        String category = popup.getInvoker() instanceof JMenu parent ? WorkspaceIcons.category(parent.getText()) : null;
        for (Component child : popup.getComponents()) {
            if (!(child instanceof JMenuItem item) || item.getIcon() != null) continue;
            String name = item instanceof JMenu ? WorkspaceIcons.category(item.getText()) : null;
            if (name == null) name = WorkspaceIcons.menuItem(item.getActionCommand(), item.getName(), category);
            button(item, name);
        }
    }

    private void remember(JComponent component, Runnable restore) {
        // The closure lives with its component. Disposed dialogs and replaced result tabs can be collected.
        component.putClientProperty(undo, restore);
        changed.add(component);
    }

    void close() {
        active = false;
        Toolkit.getDefaultToolkit().removeAWTEventListener(mounts);
        MenuSelectionManager.defaultManager().removeChangeListener(menus);
        for (var component : changed) {
            if (component.getClientProperty(undo) instanceof Runnable restore) {
                component.putClientProperty(undo, null);
                restore.run();
            }
        }
        changed.clear();
        visited.clear();
    }

    private void visit(Component component) {
        if (!visited.add(component)) return;
        if (component instanceof JComponent child && child.getClientProperty(undo) == null) {
            if (child instanceof JButton button && button.getParent() instanceof JMeterToolBar) {
                button(button, WorkspaceIcons.action(button.getActionCommand()));
            } else if (child instanceof ThreadGroupGui group) {
                preview(group);
            } else if (child instanceof JPanel panel
                    && SwingUtilities.getAncestorOfClass(AssertionGui.class, panel) != null) {
                assertionPanel(panel);
            } else if (child instanceof ViewResultsFullVisualizer results) {
                fitResults(results);
            } else if (child instanceof SearchTreePanel search) {
                search(search);
            } else if (child instanceof FilePanel files
                    && SwingUtilities.getAncestorOfClass(ViewResultsFullVisualizer.class, files) != null) {
                fileControls(files);
            } else if (child instanceof RSyntaxTextArea area) {
                code(area);
            } else if (child instanceof JTable table
                    && table.getDefaultRenderer(String.class) instanceof TextAreaCellRenderer renderer
                    && table.getDefaultEditor(String.class) instanceof TextAreaTableCellEditor editor) {
                assertionPatterns(table, renderer, editor);
            } else if (child instanceof JPanel panel && panel.getLayout() instanceof FlowLayout
                    && SwingUtilities.getAncestorOfClass(UrlConfigGui.class, panel) != null
                    && panel.getComponentCount() >= 4 && panel.getComponent(0) instanceof JCheckBox) {
                layout(panel, new MigLayout("insets 0, wrap 3, hidemode 3"));
            } else if (child instanceof JLabel label && isTitle(label)) {
                titlePanel(label);
            } else if (SwingUtilities.getAncestorOfClass(ViewResultsFullVisualizer.class, child) != null) {
                if (child instanceof JTabbedPane tabs) {
                    tabs(tabs);
                } else if (child instanceof JTree tree) {
                    resultTree(tree);
                } else if (child instanceof JTextField field && field.getColumns() > 0
                        && field.getParent() instanceof JToolBar) {
                    fitFindBar(field);
                } else if (child instanceof JEditorPane text && !text.isEditable()) {
                    resultText(text);
                }
            }
        }
        if (component instanceof Container parent && !(component instanceof CellRendererPane)) {
            for (Component child : parent.getComponents()) visit(child);
        }
    }

    private static boolean isTitle(JLabel label) {
        Container parent = label.getParent();
        return parent != null && parent.getLayout() instanceof MigLayout && parent.getComponentCount() == 5
                && parent.getComponent(0) == label && parent.getComponent(2) instanceof JTextField
                && parent.getComponent(4) instanceof JTextArea;
    }

    private void titlePanel(JLabel label) {
        Font font = label.getFont();
        var layout = (MigLayout) label.getParent().getLayout();
        var comments = (JTextArea) label.getParent().getComponent(4);
        var constraints = layout.getComponentConstraints(comments);
        // A wrapping JTextArea reports its last allocated width as preferred.
        // Let the Name column determine the width, including after a zoom change.
        layout.setComponentConstraints(comments, "w 0:0:, growx");
        label.setFont(title(style.font()));
        comments.setFont(style.font());
        remember(label, () -> {
            label.setFont(font);
            layout.setComponentConstraints(comments, constraints);
            comments.setSize(0, 0);
            comments.setFont(UIManager.getFont("TextArea.font"));
        });
    }

    private void button(AbstractButton button, String name) {
        Icon icon = name != null ? icons.get(name) : null;
        if (button instanceof JButton b && FeatherWandToolbar.isFeatherWandButton(b)) {
            icon = BrandLogo.featherWand(style.scale(SPACE_6));
        } else if (button.getIcon() instanceof ZoomIcon zoomed
                && zoomed.picture() instanceof SettingsIcon.Sized tool) {
            icon = tool.icon().at(style.scale(COMPOSER_TOOL_ICON));
        }
        if (icon == null) return;
        Icon classic = button.getIcon();
        Icon pressed = button.getPressedIcon();
        Icon disabled = button.getDisabledIcon();
        Icon hover = button.getRolloverIcon();
        remember(button, () -> {
            button.setIcon(classic);
            button.setPressedIcon(pressed);
            button.setDisabledIcon(disabled);
            button.setRolloverIcon(hover);
        });
        button.setIcon(icon);
        button.setPressedIcon(null);
        button.setRolloverIcon(null);
        button.setDisabledIcon(null);
    }

    private void layout(JPanel panel, LayoutManager layout) {
        var old = panel.getLayout();
        remember(panel, () -> panel.setLayout(old));
        panel.setLayout(layout);
        for (Component child : panel.getComponents()) layout.addLayoutComponent(null, child);
        panel.revalidate();
    }

    private void preview(ThreadGroupGui group) {
        if (!(group.getLayout() instanceof BorderLayout layout) || layout.getLayoutComponent(BorderLayout.EAST) != null
                || !(layout.getLayoutComponent(BorderLayout.CENTER) instanceof JPanel props)) return;
        JTextComponent threads = null;
        JTextComponent ramp = null;
        for (Component child : props.getComponents()) {
            if (child instanceof JTextComponent field) {
                if ("Thread Field".equals(field.getName())) threads = field;
                if ("Ramp Up Field".equals(field.getName())) ramp = field;
            }
        }
        if (threads == null || ramp == null) return;
        var chart = new RampPreview(threads, ramp, style);
        group.add(chart, BorderLayout.EAST);
        remember(group, () -> {
            chart.detach();
            group.remove(chart);
        });
    }

    private void code(RSyntaxTextArea area) {
        Theme original = new Theme(area);
        Color foreground = area.getForeground();
        Theme enhanced = styleCode(area, style);
        // JMeter reapplies the native syntax theme when docking refreshes the
        // editor. Wait for that update (including native zoom) to finish.
        PropertyChangeListener fonts = event -> {
            if (!enhanced.baseFont.equals(event.getNewValue())) {
                SwingUtilities.invokeLater(() -> {
                    if (active && !enhanced.baseFont.equals(area.getFont())) {
                        applyCodeTheme(area, enhanced);
                    }
                });
            }
        };
        area.addPropertyChangeListener("font", fonts);
        remember(area, () -> {
            area.removePropertyChangeListener("font", fonts);
            original.apply(area);
            area.setForeground(foreground);
        });
    }

    /** Give a code editor the chosen font and the colors of the active theme. The Appearance preview uses this too. */
    static Theme styleCode(RSyntaxTextArea area, Appearance style) {
        Theme enhanced = codeTheme(area, style);
        enhanced.baseFont = style.codeFont();
        enhanced.bgColor = ThemeColors.codeBackground();
        enhanced.gutterBackgroundColor = ThemeColors.codeBackground();
        enhanced.gutterBorderColor = ThemeColors.border();
        enhanced.lineNumberColor = ThemeColors.secondaryText(ThemeColors.codeBackground());
        enhanced.caretColor = ThemeColors.foreground();
        enhanced.currentLineHighlight = ThemeColors.subtleSurface();
        readableCode(enhanced);
        applyCodeTheme(area, enhanced);
        return enhanced;
    }

    /** The stock syntax palettes assume their own background. Fit them to the active theme. */
    static void readableCode(Theme theme) {
        Color background = theme.bgColor;
        theme.scheme = (SyntaxScheme) theme.scheme.clone();
        for (Style token : theme.scheme.getStyles()) {
            if (token != null && token.foreground != null) {
                token.foreground = ThemeColors.readable(token.foreground,
                        token.background != null ? token.background : background);
            }
        }
        Color selection = ThemeColors.themeColor("TextArea.selectionBackground", ThemeColors.accent());
        Color text = ThemeColors.foreground();
        for (int step = 1; step <= 20 && ThemeColors.contrastRatio(selection, background) < 1.5; step++) {
            selection = ThemeColors.blend(selection, text, 0.95f);
        }
        theme.selectionBG = selection;
        theme.useSelectionFG = true;
        theme.selectionFG = ThemeColors.readable(
                ThemeColors.themeColor("TextArea.selectionForeground", text), selection);
    }

    private static void applyCodeTheme(RSyntaxTextArea area, Theme enhanced) {
        // Theme.apply changes the font (mutating the installed token styles)
        // then installs its own scheme by reference. Isolate both snapshots.
        area.setSyntaxScheme((SyntaxScheme) area.getSyntaxScheme().clone());
        enhanced.apply(area);
        enhanced.scheme = (SyntaxScheme) enhanced.scheme.clone();
        area.setForeground(ThemeColors.foreground());
    }

    private static Theme codeTheme(RSyntaxTextArea area, Appearance style) {
        String file = style.dark() ? "dark" : "default";
        try (var stream = Theme.class.getResourceAsStream("/org/fife/ui/rsyntaxtextarea/themes/" + file + ".xml")) {
            if (stream != null) return Theme.load(stream, style.codeFont());
        } catch (java.io.IOException ignored) {
            // Older hosts may only supply the currently loaded syntax scheme.
        }
        return new Theme(area);
    }

    private void assertionPanel(JPanel panel) {
        // Apply to, Field to Test and Pattern Matching Rules must fit beside
        // docked chat. Reuse the original radio groups and their listeners.
        if (panel.getComponentCount() == 0) return;
        if (panel.getParent() instanceof ScopePanel && panel.getComponent(0) instanceof Box box) {
            unbox(panel, box);
        } else if (panel.getComponent(0) instanceof JRadioButton) {
            var original = panel.getLayout();
            panel.setLayout(WrapLayout.forViewport());
            var resize = new ComponentAdapter() {
                @Override public void componentResized(ComponentEvent event) {
                    panel.revalidate();
                }
            };
            panel.addComponentListener(resize);
            remember(panel, () -> {
                panel.removeComponentListener(resize);
                panel.setLayout(original);
            });
        } else if (panel.getParent() instanceof AssertionGui
                && panel.getLayout() instanceof FlowLayout && panel.getComponent(0) instanceof JScrollPane) {
            // The native failure message requests 80 columns, even when empty.
            layout(panel, new MigLayout("insets 0, fillx", "[0:0:,grow,fill]"));
        }
    }

    private void assertionPatterns(JTable table, TextAreaCellRenderer renderer, TextAreaTableCellEditor editor) {
        // JMeter creates a new syntax pane at native zoom on every paint. Reuse a
        // wrapping renderer and keep the native multiline editor and table model.
        var cell = new JTextArea();
        TextComponentUI.uninstallUndo(cell);
        cell.setLineWrap(true);
        cell.setBorder(BorderFactory.createEmptyBorder(SPACE_1, SPACE_2, SPACE_1, SPACE_2));
        cell.setFont(style.codeFont());
        var input = editor.getComponent();
        input.setFont(cell.getFont());
        int height = Math.max(style.rowHeight(), cell.getPreferredSize().height + table.getRowMargin());
        table.setRowHeight(height);
        table.setDefaultRenderer(String.class, (source, value, selected, focus, row, column) -> {
            cell.setText(value == null ? "" : value.toString());
            cell.setBackground(selected ? source.getSelectionBackground() : source.getBackground());
            cell.setForeground(selected ? source.getSelectionForeground() : source.getForeground());
            cell.setSize(source.getCellRect(row, column, false).width, height);
            int required = Math.max(height, cell.getPreferredSize().height + source.getRowMargin());
            if (source.getRowHeight(row) != required) source.setRowHeight(row, required);
            return cell;
        });
        remember(table, () -> {
            table.setDefaultRenderer(String.class, renderer);
            // This table can be created for the first time while Enhanced UI is on.
            // Let the native renderer size each row again with the restored font.
            table.setRowHeight(new TextAreaCellRenderer().getPreferredHeight());
            input.setFont(UIManager.getFont("TextArea.font"));
        });
    }

    private void search(SearchTreePanel search) {
        if (search.getComponentCount() == 0 || !(search.getComponent(0) instanceof JPanel row)
                || !(row.getLayout() instanceof FlowLayout) || row.getComponentCount() != 6) return;
        for (Component child : row.getComponents()) {
            if (child instanceof JComponent control) {
                Font old = control.getFont();
                remember(control, () -> control.setFont(old));
                control.setFont(style.font());
            }
        }
        wrapControls(row, 1, 2, 4);
    }

    private void fileControls(FilePanel files) {
        if (files.getComponentCount() != 1 || !(files.getComponent(0) instanceof Box box)) return;
        // At the narrowest width, keep Successes and Configure together.
        wrapControls(unbox(files, box), 1, 3, 5);
    }

    private JPanel unbox(JPanel panel, Box box) {
        // JMeter's Box cannot change layout. Temporarily move its native
        // controls, keeping their listeners, models and original order.
        Component[] children = box.getComponents();
        var row = new JPanel();
        for (Component child : children) {
            if (!(child instanceof Box.Filler)) row.add(child);
        }
        panel.remove(box);
        panel.add(row, BorderLayout.CENTER);
        remember(panel, () -> {
            panel.remove(row);
            box.removeAll();
            for (Component child : children) box.add(child);
            panel.add(box, BorderLayout.CENTER);
        });
        return row;
    }

    private void wrapControls(JComponent row, int fieldIndex, int secondLine, int thirdLine) {
        if (row.getComponentCount() <= secondLine || !(row.getComponent(fieldIndex) instanceof JTextField field)) return;
        var original = row.getLayout();
        var layout = new MigLayout("fillx, nogrid, insets 0, gap " + SPACE_1);
        row.setLayout(layout);
        int required = style.scale(100);
        int options = 0;
        for (int i = 0; i < row.getComponentCount(); i++) {
            Component child = row.getComponent(i);
            layout.addLayoutComponent(child, child == field ? "growx, pushx, w 32:80:" : null);
            int width = child.getPreferredSize().width + SPACE_1;
            if (child != field) required += width;
            if (i >= secondLine) options += width;
        }
        int fullWidth = required;
        int optionsWidth = options;
        var listener = new ComponentAdapter() {
            private int lines = 1;

            @Override public void componentResized(ComponentEvent event) {
                int width = row.getWidth();
                int needed = width >= fullWidth ? 1 : 2;
                boolean canWrapOptions = thirdLine > secondLine && thirdLine < row.getComponentCount();
                if (canWrapOptions && width < optionsWidth) needed = 3;
                if (lines == needed) return;
                lines = needed;
                layout.setComponentConstraints(row.getComponent(secondLine), lines >= 2 ? "newline" : null);
                if (canWrapOptions) {
                    layout.setComponentConstraints(row.getComponent(thirdLine), lines == 3 ? "newline" : null);
                }
                row.revalidate();
                if (!(row instanceof JToolBar)
                        && SwingUtilities.getAncestorOfClass(JSplitPane.class, row) instanceof JSplitPane strip) {
                    strip.setDividerLocation(-1);
                }
            }
        };
        row.addComponentListener(listener);
        if (row.getWidth() > 0) listener.componentResized(null);
        remember(row, () -> {
            row.removeComponentListener(listener);
            row.setLayout(original);
        });
    }

    private void fitResults(ViewResultsFullVisualizer results) {
        // The main JMeter viewport sizes editors to their preferred width. Nested
        // response scroll panes otherwise contribute the width of the entire body.
        Dimension original = results.isPreferredSizeSet() ? results.getPreferredSize() : null;
        remember(results, () -> results.setPreferredSize(original));
        results.setPreferredSize(new Dimension(MIN_RESULTS_WIDTH,
                style.scale(PROMPT_DIALOG_MIN_HEIGHT + DIALOG_HEADER_HEIGHT)));
        // Recompute the two fixed-height strips on a scale change.
        if (results.getComponentCount() > 0 && results.getComponent(0) instanceof JSplitPane title
                && title.getBottomComponent() instanceof JSplitPane search) {
            fitStrip(title);
            fitStrip(search);
            if (search.getBottomComponent() instanceof JSplitPane details
                    && details.getOrientation() == JSplitPane.HORIZONTAL_SPLIT) {
                stackNarrowResults(details);
            }
        }
    }

    // Give the native sample tree and detail tabs the full width when the
    // sessions sidebar leaves too little room for a side-by-side layout.
    private void stackNarrowResults(JSplitPane details) {
        var listener = new ComponentAdapter() {
            private int horizontalLocation;

            @Override public void componentResized(ComponentEvent event) {
                if (details.getWidth() <= 0) return;
                boolean stack = details.getWidth() < style.scale(SIDE_BY_SIDE_WIDTH);
                if (stack == (details.getOrientation() == JSplitPane.VERTICAL_SPLIT)) return;
                if (stack) {
                    horizontalLocation = details.getDividerLocation();
                    details.setOrientation(JSplitPane.VERTICAL_SPLIT);
                    details.setDividerLocation(Math.min(details.getHeight() / 3, style.rowHeight() * 5));
                } else {
                    restore();
                }
            }

            void restore() {
                if (details.getOrientation() == JSplitPane.VERTICAL_SPLIT) {
                    details.setOrientation(JSplitPane.HORIZONTAL_SPLIT);
                    details.setDividerLocation(horizontalLocation);
                }
            }
        };
        details.addComponentListener(listener);
        listener.componentResized(null);
        remember(details, () -> {
            details.removeComponentListener(listener);
            listener.restore();
        });
    }

    private void fitFindBar(JTextField field) {
        int columns = field.getColumns();
        remember(field, () -> field.setColumns(columns));
        field.setColumns(10);
        if (field.getParent() instanceof JToolBar toolbar && toolbar.getComponentCount() == 4) {
            wrapControls(toolbar, 0, 2, -1);
        }
        // RequestViewRaw nests an 80-column syntax editor and a search bar in
        // another scroll pane. Let the inner editor handle long lines.
        Container parent = field.getParent().getParent();
        if (parent instanceof JPanel panel && panel.getParent() instanceof JViewport) {
            Dimension old = panel.isPreferredSizeSet() ? panel.getPreferredSize() : null;
            remember(panel, () -> panel.setPreferredSize(old));
            panel.setPreferredSize(new Dimension(0, style.rowHeight() * 2));
        }
    }

    private void resultText(JEditorPane text) {
        Font old = text.getFont();
        Font editor = style.codeFont();
        text.setFont(editor);
        // JMeter can queue a kerning update from the previous UI font or refresh
        // the delegate when docking chat. Keep kerning-only font changes intact.
        PropertyChangeListener fonts = event -> {
            if (event.getNewValue() instanceof Font font && (!font.getFamily().equals(editor.getFamily())
                    || font.getSize2D() != editor.getSize2D())) {
                SwingUtilities.invokeLater(() -> {
                    if (active && text.getFont() == font) text.setFont(editor);
                });
            }
        };
        text.addPropertyChangeListener("font", fonts);
        Runnable restoreFont = () -> {
            text.removePropertyChangeListener("font", fonts);
            text.setFont(old);
        };
        if (!(text.getDocument() instanceof StyledDocument doc) || doc.getStyle("ClientError") == null) {
            remember(text, restoreFont);
            return;
        }
        // SamplerResultTab uses fixed RGB blue for HTTP 4xx, even on dark surfaces.
        var error = doc.getStyle("ClientError");
        Color classic = StyleConstants.getForeground(error);
        Color enhanced = ThemeColors.error();
        statusColor(doc, classic, enhanced);
        remember(text, () -> {
            restoreFont.run();
            statusColor(doc, enhanced, classic);
        });
    }

    private static void statusColor(StyledDocument doc, Color from, Color to) {
        StyleConstants.setForeground(doc.getStyle("ClientError"), to);
        var attributes = new SimpleAttributeSet();
        StyleConstants.setForeground(attributes, to);
        // Swing copies attributes on insertion. Update the selected sample too.
        for (int offset = 0; offset < doc.getLength();) {
            var run = doc.getCharacterElement(offset);
            int end = Math.min(run.getEndOffset(), doc.getLength());
            if (from.equals(StyleConstants.getForeground(run.getAttributes()))) {
                doc.setCharacterAttributes(offset, end - offset, attributes, false);
            }
            offset = end;
        }
    }

    private void fitStrip(JSplitPane split) {
        int old = split.getDividerLocation();
        remember(split, () -> split.setDividerLocation(old));
        split.setDividerLocation(-1);
    }

    private void tabs(JTabbedPane tabs) {
        int previous = tabs.getTabLayoutPolicy();
        remember(tabs, () -> tabs.setTabLayoutPolicy(previous));
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        // JMeter constructs response and request panels before the first sample, then
        // attaches them lazily. Reconcile detached tabs even after returning to classic.
        if (tabs.getClientProperty(TabRefresh.class) == null) {
            var listener = new TabRefresh();
            tabs.addContainerListener(listener);
            tabs.putClientProperty(TabRefresh.class, listener);
        }
    }

    private static final class TabRefresh extends ContainerAdapter {
        @Override public void componentAdded(ContainerEvent event) {
            if (!(event.getChild() instanceof JPanel panel)) return;
            // FlatLightLaf and FlatDarkLaf use the same panel delegate class.
            // A detached Response data tab can still have the previous palette.
            if (panel.getUI() != null && (!panel.getUI().getClass().getName().equals(UIManager.get("PanelUI"))
                    || !panel.getBackground().equals(UIManager.getColor("Panel.background")))) {
                SwingUtilities.updateComponentTreeUI(panel);
            }
        }
    }

    private void resultTree(JTree tree) {
        var renderer = tree.getCellRenderer();
        if (renderer == null) return;
        if (SwingUtilities.getAncestorOfClass(JScrollPane.class, tree) instanceof JScrollPane pane) {
            var original = pane.getBorder();
            remember(pane, () -> pane.setBorder(original));
            pane.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, ThemeColors.separator()));
        }
        remember(tree, () -> tree.setCellRenderer(renderer));
        tree.setCellRenderer((t, value, selected, expanded, leaf, row, focus) -> {
            var cell = renderer.getTreeCellRendererComponent(t, value, selected, expanded, leaf, row, focus);
            if (cell instanceof JLabel label && value instanceof DefaultMutableTreeNode node) {
                Object result = node.getUserObject();
                boolean failure = result instanceof SampleResult sample && !sample.isSuccessful()
                        || result instanceof AssertionResult assertion && (assertion.isError() || assertion.isFailure());
                label.setIcon(icons.get(failure ? "xcircle" : "checkcircle"));
                // Swing caches row widths before selection. Keep the same font
                // metrics and use the native selection fill to show focus.
                label.setFont(tree.getFont());
                if (failure) label.setForeground(ThemeColors.error());
            }
            return cell;
        });
    }
}
