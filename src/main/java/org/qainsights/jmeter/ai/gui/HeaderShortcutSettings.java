package org.qainsights.jmeter.ai.gui;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.qainsights.jmeter.ai.gui.desktop.EnhancedUi;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsDescription;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** Settings editor for the configurable menu-bar shortcuts. */
final class HeaderShortcutSettings {

    private HeaderShortcutSettings() {
    }

    static SettingsDialog.Setting setting(Component dialog, Path propertiesPath) {
        Editor editor = new Editor(dialog, propertiesPath);
        JPanel spacer = new JPanel();
        spacer.setOpaque(false);
        spacer.setPreferredSize(new Dimension(0, 0));
        spacer.putClientProperty(SettingsDialog.NO_CONTROL, Boolean.TRUE);
        // The section note already explains the purpose, so the row has no description of its own.
        return new SettingsDialog.Setting(
                SettingsDialog.Section.HEADER_SHORTCUTS,
                "Header preview",
                "",
                "icons toolbar menu bar header shortcuts order reorder cli terminal mcp server chaos "
                        + "testing workload designer enhanced ui light dark theme mode appearance palette settings",
                spacer,
                editor);
    }

    /** The editable list. Kept as a footer so the row can use the full Settings width. */
    static final class Editor extends JPanel {
        private final Component dialog;
        private final Path propertiesPath;
        private final Map<HeaderShortcut, ShortcutRow> rows = new EnumMap<>(HeaderShortcut.class);
        private final HeaderShortcutPreview preview = new HeaderShortcutPreview();
        private final HeaderShortcutDragList rowList =
                new HeaderShortcutDragList(this::previewOrder, this::dropOrder);
        private HeaderShortcut.State state = HeaderShortcut.load();

        Editor(Component dialog, Path propertiesPath) {
            this.dialog = dialog;
            this.propertiesPath = propertiesPath;
            setOpaque(false);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            setAlignmentX(Component.LEFT_ALIGNMENT);

            add(Box.createVerticalStrut(UiTokens.SPACE_2));
            preview.setAlignmentX(Component.LEFT_ALIGNMENT);
            add(preview);

            JLabel listTitle = new JLabel("Order and visibility");
            listTitle.setFont(UiTokens.label(UIManager.getFont("Label.font")));
            listTitle.setForeground(ThemeColors.foreground());
            DsButton resetButton = new DsButton("Reset to defaults", DsButton.Kind.OUTLINED).compact();
            resetButton.setToolTipText("Restore the default shortcut order and show all tools");
            resetButton.addActionListener(event -> reset());
            JPanel listHeading = new JPanel(new BorderLayout(UiTokens.SPACE_3, 0));
            listHeading.setOpaque(false);
            listHeading.setAlignmentX(Component.LEFT_ALIGNMENT);
            listHeading.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_4, 0, 0, 0));
            listHeading.add(listTitle, BorderLayout.WEST);
            listHeading.add(resetButton, BorderLayout.EAST);
            add(listHeading);

            JLabel help = new JLabel("Drag rows or use the arrows. Esc cancels a drag.");
            help.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
            help.setForeground(ThemeColors.secondaryText());
            help.setAlignmentX(Component.LEFT_ALIGNMENT);
            help.setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_1, 0, UiTokens.SPACE_2, 0));
            add(help);

            rowList.setAlignmentX(Component.LEFT_ALIGNMENT);
            for (HeaderShortcut shortcut : HeaderShortcut.values()) {
                rows.put(shortcut, new ShortcutRow(this, shortcut));
            }
            add(rowList);
            refreshRows();
        }

        HeaderShortcut.State state() {
            return state;
        }

        int rowCount() {
            return rowList.getComponentCount();
        }

        JComponent row(int index) {
            return (JComponent) rowList.getComponent(index);
        }

        Icon rowIcon(HeaderShortcut shortcut) {
            ShortcutRow row = rows.get(shortcut);
            return row == null ? null : row.icon.getIcon();
        }

        HeaderShortcutDragList dragList() {
            return rowList;
        }

        void setVisible(HeaderShortcut shortcut, boolean visible) {
            apply(state.withVisibility(shortcut, visible));
        }

        void move(HeaderShortcut shortcut, int targetIndex) {
            int from = state.order().indexOf(shortcut);
            apply(state.move(from, targetIndex));
        }

        void reset() {
            apply(HeaderShortcut.State.defaults());
        }

        private void previewOrder(List<HeaderShortcut> order) {
            preview.refresh(state.withOrder(order));
        }

        private void dropOrder(List<HeaderShortcut> order) {
            apply(state.withOrder(order));
        }

        private void apply(HeaderShortcut.State next) {
            if (next.equals(state)) {
                return;
            }
            if (HeaderShortcut.save(dialog, propertiesPath, next)) {
                state = next;
                refreshRows();
                var enhanced = EnhancedUi.current();
                if (enhanced != null) {
                    enhanced.refreshShortcuts();
                }
            } else {
                refreshRows();
            }
        }

        private void refreshRows() {
            List<ShortcutRow> ordered = state.order().stream().map(rows::get).toList();
            for (int index = 0; index < ordered.size(); index++) {
                ordered.get(index).refresh(state, index, ordered.size());
            }
            rowList.arrange(ordered);
            preview.refresh(state);
        }

        @Override public void updateUI() {
            super.updateUI();
            if (rows != null) {
                for (ShortcutRow row : rows.values()) {
                    row.refreshTheme();
                }
            }
        }
    }

    /** Six dots, the usual sign that a row can be picked up. */
    private record GripIcon(boolean active) implements Icon {
        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(active ? ThemeColors.accent() : ThemeColors.secondaryText());
                float unit = getIconWidth() / 10f;
                for (int column = 0; column < 2; column++) {
                    for (int line = 0; line < 3; line++) {
                        g.fill(new java.awt.geom.Ellipse2D.Float(
                                x + (1.5f + column * 4.5f) * unit, y + (1f + line * 5f) * unit,
                                2.6f * unit, 2.6f * unit));
                    }
                }
            } finally {
                g.dispose();
            }
        }

        @Override public int getIconWidth() {
            return Math.round(10 * UiTokens.zoom());
        }

        @Override public int getIconHeight() {
            return Math.round(15 * UiTokens.zoom());
        }
    }

    private static final class ShortcutRow extends JPanel implements HeaderShortcutDragList.Row {
        private final Editor editor;
        private final HeaderShortcut shortcut;
        private final JLabel grip = new JLabel();
        private final JLabel icon = new JLabel();
        private final JLabel title = new JLabel();
        private final DsDescription description = new DsDescription("");
        private final DsButton up = new DsButton("", DsButton.Kind.GHOST);
        private final DsButton down = new DsButton("", DsButton.Kind.GHOST);
        private final DsCheckBox visible = new DsCheckBox();
        private boolean hovered;
        private String placeholder;

        ShortcutRow(Editor editor, HeaderShortcut shortcut) {
            super();
            this.editor = editor;
            this.shortcut = shortcut;
            setLayout(new BorderLayout(UiTokens.SPACE_2, 0));
            setOpaque(false);
            setAlignmentX(Component.LEFT_ALIGNMENT);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));

            JPanel leading = new JPanel();
            leading.setOpaque(false);
            leading.setLayout(new BoxLayout(leading, BoxLayout.X_AXIS));
            grip.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, UiTokens.SPACE_2));
            grip.setAlignmentY(Component.CENTER_ALIGNMENT);
            leading.add(grip);

            icon.setOpaque(true);
            icon.setHorizontalAlignment(SwingConstants.CENTER);
            icon.setAlignmentY(Component.CENTER_ALIGNMENT);
            icon.setPreferredSize(new Dimension(34, 34));
            icon.setMinimumSize(new Dimension(34, 34));
            icon.setMaximumSize(new Dimension(34, 34));
            leading.add(icon);
            leading.add(Box.createHorizontalStrut(UiTokens.SPACE_2));
            add(leading, BorderLayout.WEST);

            JPanel words = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
            words.setOpaque(false);
            words.add(title, BorderLayout.NORTH);
            words.add(description, BorderLayout.CENTER);
            add(words, BorderLayout.CENTER);

            JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
            controls.setOpaque(false);
            // Children inherit the row's move cursor, which would promise a drag the controls do not do.
            controls.setCursor(Cursor.getDefaultCursor());
            visible.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            configureOrderButton(up, true);
            configureOrderButton(down, false);
            controls.add(up);
            controls.add(down);
            controls.add(Box.createHorizontalStrut(UiTokens.SPACE_2));
            visible.setOpaque(false);
            visible.getAccessibleContext().setAccessibleName("Show " + shortcut.title() + " in the header");
            visible.addActionListener(event -> editor.setVisible(shortcut, visible.isSelected()));
            controls.add(visible);
            add(controls, BorderLayout.EAST);

            installDrag(this, leading, grip, icon, words, title, description);
            installHover(controls, up, down, visible);
            refreshTheme();
        }

        @Override public HeaderShortcut shortcut() {
            return shortcut;
        }

        @Override public void setPlaceholder(String label) {
            placeholder = label;
            if (label == null) {
                hovered = false;
                grip.setIcon(new GripIcon(false));
            }
            repaint();
        }

        /** Every part of the row except its buttons picks the row up. */
        private void installDrag(JComponent... handles) {
            MouseAdapter drag = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent event) {
                    if (SwingUtilities.isLeftMouseButton(event)) {
                        editor.rowList.press(ShortcutRow.this, inList(event));
                    }
                }

                @Override public void mouseDragged(MouseEvent event) {
                    editor.rowList.drag(inList(event));
                }

                @Override public void mouseReleased(MouseEvent event) {
                    if (SwingUtilities.isLeftMouseButton(event)) {
                        editor.rowList.release();
                    }
                }

                private Point inList(MouseEvent event) {
                    return SwingUtilities.convertPoint(event.getComponent(), event.getPoint(), editor.rowList);
                }
            };
            for (JComponent handle : handles) {
                handle.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                handle.setAutoscrolls(true);
                handle.addMouseListener(drag);
                handle.addMouseMotionListener(drag);
            }
            installHover(handles);
        }

        private void installHover(JComponent... parts) {
            MouseAdapter hover = new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent event) {
                    setHovered(true);
                }

                @Override public void mouseExited(MouseEvent event) {
                    setHovered(contains(SwingUtilities.convertPoint(
                            event.getComponent(), event.getPoint(), ShortcutRow.this)));
                }
            };
            for (JComponent part : parts) {
                part.addMouseListener(hover);
            }
        }

        private void setHovered(boolean hovered) {
            if (this.hovered != hovered && !editor.rowList.isDragging()) {
                this.hovered = hovered;
                grip.setIcon(new GripIcon(hovered));
                repaint();
            }
        }

        private void configureOrderButton(DsButton button, boolean upDirection) {
            button.iconOnly(24);
            button.setIcon(upDirection ? ActionIcons.chevronUp(14) : ActionIcons.chevronDown(14));
            String action = upDirection ? "Move " + shortcut.title() + " up"
                    : "Move " + shortcut.title() + " down";
            button.setToolTipText(action);
            button.getAccessibleContext().setAccessibleName(action);
            button.addActionListener(event -> editor.move(shortcut,
                    editor.state.order().indexOf(shortcut) + (upDirection ? -1 : 1)));
        }

        void refresh(HeaderShortcut.State state, int index, int count) {
            visible.setSelected(state.isVisible(shortcut));
            up.setEnabled(index > 0);
            down.setEnabled(index < count - 1);
            refreshTheme();
        }

        void refreshTheme() {
            grip.setIcon(new GripIcon(hovered));
            icon.setIcon(shortcut.icon(HeaderShortcut.ICON_SIZE));
            icon.setBackground(ThemeColors.subtleSurface());
            title.setText(shortcut.title());
            title.setFont(UiTokens.label(UIManager.getFont("Label.font")));
            title.setForeground(ThemeColors.foreground());
            description.setText(shortcut.description());
            description.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
            description.setForeground(ThemeColors.secondaryText());
            // A drag over the text must move the row, not select characters.
            description.setHighlighter(null);
            up.setIcon(ActionIcons.chevronUp(14));
            down.setIcon(ActionIcons.chevronDown(14));
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeColors.separator()),
                    BorderFactory.createEmptyBorder(
                            UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2)));
        }

        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int arc = UiTokens.RADIUS_SMALL * 2;
                if (placeholder != null) {
                    g.setColor(ThemeColors.accentSoft());
                    g.fillRoundRect(1, 2, getWidth() - 3, getHeight() - 5, arc, arc);
                    g.setColor(ThemeColors.accent());
                    g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                            1f, new float[] {6f, 5f}, 0f));
                    g.drawRoundRect(1, 2, getWidth() - 3, getHeight() - 5, arc, arc);
                    g.setFont(UiTokens.label(UIManager.getFont("Label.font")));
                    g.setColor(ThemeColors.readable(ThemeColors.accent(), ThemeColors.accentSoft()));
                    FontMetrics metrics = g.getFontMetrics();
                    g.drawString(placeholder, (getWidth() - metrics.stringWidth(placeholder)) / 2,
                            (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent());
                } else if (hovered) {
                    g.setColor(ThemeColors.hoverBackground());
                    g.fillRoundRect(0, 0, getWidth(), getHeight() - 1, arc, arc);
                }
            } finally {
                g.dispose();
            }
        }

        @Override protected void paintBorder(Graphics graphics) {
            if (placeholder == null) {
                super.paintBorder(graphics);
            }
        }

        @Override protected void paintChildren(Graphics graphics) {
            if (placeholder == null) {
                super.paintChildren(graphics);
            }
        }

        @Override public void updateUI() {
            super.updateUI();
            if (shortcut != null) {
                refreshTheme();
            }
        }
    }
}
