package org.qainsights.jmeter.ai.gui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.Rectangle;
import java.util.Objects;
import java.util.function.Function;

import javax.swing.BorderFactory;
import javax.swing.ComboBoxEditor;
import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.ListCellRenderer;
import javax.swing.JTextField;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.plaf.basic.BasicComboBoxUI;
import javax.swing.plaf.basic.BasicComboPopup;
import javax.swing.plaf.basic.ComboPopup;

import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

public class FieldComboBox<T> extends JComboBox<T> {

    private final Function<T, String> labeler;
    private final Function<T, Icon> icons;

    public FieldComboBox(T[] items, Function<T, String> labeler) {
        this(items, labeler, item -> null);
    }

    /** With an icon before each label. */
    public FieldComboBox(T[] items, Function<T, String> labeler, Function<T, Icon> icons) {
        super(items);
        this.labeler = Objects.requireNonNull(labeler);
        this.icons = Objects.requireNonNull(icons);
        updateUI();
    }

    public FieldComboBox(Function<T, String> labeler) {
        super();
        this.labeler = Objects.requireNonNull(labeler);
        this.icons = item -> null;
        updateUI();
    }

    @Override
    public void updateUI() {
        setUI(new FieldComboUI());
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder());
        setFont(UiTokens.body(UIManager.getFont("Label.font")));
        if (labeler != null) {
            setRenderer(new FieldComboRenderer<>(labeler, icons, this));
        }
        styleEditor();
    }

    @Override
    public void setEditable(boolean editable) {
        super.setEditable(editable);
        styleEditor();
    }

    @Override
    public void setEditor(ComboBoxEditor editor) {
        super.setEditor(editor);
        styleEditor();
    }

    private void styleEditor() {
        if (getEditor() != null && getEditor().getEditorComponent() instanceof JTextField editorField) {
            editorField.setBorder(BorderFactory.createEmptyBorder());
            editorField.setOpaque(false);
            editorField.setFont(getFont());
            editorField.setForeground(ThemeColors.foreground());
            editorField.setCaretColor(ThemeColors.foreground());
        }
    }
}

final class FieldComboUI extends BasicComboBoxUI {

    private static final int POPUP_GAP = UiTokens.SPACE_1;

    @Override
    protected JButton createArrowButton() {
        JButton button = new JButton();
        Font font = comboBox == null ? UIManager.getFont("Label.font") : comboBox.getFont();
        int iconSize = Math.max(10, Math.round((font == null ? 12f : font.getSize2D()) * 0.75f));
        button.setIcon(ChevronIcons.down(iconSize));
        button.setFocusable(false);
        button.setContentAreaFilled(false);
        button.setBorderPainted(false);
        button.setOpaque(false);
        button.setBorder(BorderFactory.createEmptyBorder());
        button.setMargin(new Insets(0, 0, 0, 0));
        button.setPreferredSize(new Dimension(iconSize + UiTokens.SPACE_2, UiTokens.CONTROL_HEIGHT));
        return button;
    }

    @Override
    protected ComboPopup createPopup() {
        return new FieldComboPopup(comboBox);
    }

    @Override
    public void paintCurrentValueBackground(Graphics graphics, Rectangle bounds, boolean hasFocus) {
    }

    @Override
    public void paintCurrentValue(Graphics graphics, Rectangle bounds, boolean hasFocus) {
        ListCellRenderer<Object> renderer = comboBox.getRenderer();
        Component value = renderer.getListCellRendererComponent(
                listBox, comboBox.getSelectedItem(), -1, false, false);
        if (value instanceof JComponent component) {
            component.setOpaque(false);
            component.setBackground(new Color(0, 0, 0, 0));
            component.setForeground(comboBox.isEnabled()
                    ? ThemeColors.foreground() : ThemeColors.secondaryText());
            component.setFont(comboBox.getFont());
            component.setBorder(BorderFactory.createEmptyBorder());
        }
        currentValuePane.paintComponent(graphics, value, comboBox,
                bounds.x, bounds.y, bounds.width, bounds.height, false);
    }

    static Rectangle popupBoundsFor(JComboBox<?> combo, int x, int y, int width, int height) {
        if (combo.getParent() instanceof FieldShell || combo.getParent() instanceof DsField) {
            Component shell = combo.getParent();
            return new Rectangle(-combo.getX(), shell.getHeight() - combo.getY() + POPUP_GAP,
                    shell.getWidth(), height);
        }
        return new Rectangle(x, y, width, height);
    }

    /** Width the popup needs to show its longest option in full, borders included. */
    static int popupWidthFor(JComboBox<?> combo, Insets insets) {
        return cellSizeFor(combo).width + insets.left + insets.right;
    }

    static Border popupBorder() {
        return BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemeColors.separator()),
                BorderFactory.createEmptyBorder(UiTokens.SPACE_1, UiTokens.SPACE_1,
                        UiTokens.SPACE_1, UiTokens.SPACE_1));
    }

    static int fixedCellHeightFor(JComboBox<?> combo) {
        return Math.max(1, cellSizeFor(combo).height);
    }

    private static Dimension cellSizeFor(JComboBox<?> combo) {
        ListCellRenderer<?> renderer = combo.getRenderer();
        if (renderer == null) {
            renderer = new DefaultListCellRenderer();
        }
        int width = 0;
        int height = 0;
        JList<?> probeList = new JList<>();
        probeList.setFont(combo.getFont());
        for (int index = 0; index < combo.getItemCount(); index++) {
            Object value = combo.getItemAt(index);
            @SuppressWarnings({"rawtypes", "unchecked"})
            Component cell = ((ListCellRenderer) renderer).getListCellRendererComponent(
                    probeList, value, index, false, false);
            if (cell instanceof JComponent component) {
                component.setFont(combo.getFont());
            }
            Dimension preferred = cell.getPreferredSize();
            width = Math.max(width, preferred.width);
            height = Math.max(height, preferred.height);
        }
        return new Dimension(width, height);
    }

    static int popupHeightFor(int itemCount, int maximumRowCount, int cellHeight, Insets insets) {
        int rows = Math.min(Math.max(0, itemCount), Math.max(0, maximumRowCount));
        return rows * cellHeight + insets.top + insets.bottom;
    }

    static final class FieldComboPopup extends BasicComboPopup {

        @SuppressWarnings({"rawtypes", "unchecked"})
        FieldComboPopup(JComboBox<?> comboBox) {
            super((JComboBox) comboBox);
            Color background = ThemeColors.elevatedSurface();
            setBackground(background);
            setBorder(popupBorder());
            list.setBackground(background);
            list.setForeground(ThemeColors.foreground());
            list.setSelectionBackground(ThemeColors.selectedBackground());
            list.setSelectionForeground(ThemeColors.foreground());
            list.setBorder(null);
            scroller.setBorder(null);
            scroller.setViewportBorder(null);
            scroller.setBackground(background);
            scroller.getViewport().setBackground(background);
        }

        @Override
        protected Rectangle computePopupBounds(int x, int y, int width, int height) {
            int cellHeight = fixedCellHeightFor(comboBox);
            list.setFixedCellHeight(cellHeight);
            Insets insets = getInsets();
            int popupHeight = popupHeightFor(comboBox.getItemCount(),
                    comboBox.getMaximumRowCount(), cellHeight, insets);
            Rectangle requested = popupBoundsFor(comboBox, x, y, width, height);
            int popupWidth = Math.max(requested.width, popupWidthFor(comboBox, insets));
            int popupX = requested.x;
            java.awt.Window window = javax.swing.SwingUtilities.getWindowAncestor(comboBox);
            if (popupWidth > requested.width && window != null) {
                // Grow leftwards when growing rightwards would leave the window, as for right-aligned fields.
                int right = javax.swing.SwingUtilities.convertPoint(comboBox, requested.x + popupWidth, 0, window).x;
                popupX -= Math.min(popupWidth - requested.width, Math.max(0, right - window.getWidth()));
            }
            return super.computePopupBounds(
                    popupX, requested.y,
                    Math.max(0, popupWidth - insets.left - insets.right),
                    Math.max(0, popupHeight - insets.top - insets.bottom));
        }
    }
}

final class FieldComboRenderer<T> extends DefaultListCellRenderer {

    private final Function<T, String> labeler;
    private final Function<T, Icon> icons;
    private final JComboBox<?> comboBox;
    private final Border rowPadding = BorderFactory.createEmptyBorder(
            UiTokens.SPACE_2, UiTokens.SPACE_3, UiTokens.SPACE_2, UiTokens.SPACE_3);

    FieldComboRenderer(Function<T, String> labeler, Function<T, Icon> icons, JComboBox<?> comboBox) {
        this.labeler = labeler;
        this.icons = icons;
        this.comboBox = comboBox;
    }

    @Override
    public Component getListCellRendererComponent(
            JList<?> list, Object value, int index, boolean selected, boolean cellHasFocus) {
        super.getListCellRendererComponent(
                list == null ? new JList<>() : list, value, index, selected, cellHasFocus);
        @SuppressWarnings("unchecked")
        T typedValue = (T) value;
        setText(value == null ? "" : Objects.toString(labeler.apply(typedValue), ""));
        setIcon(value == null ? null : icons.apply(typedValue));
        setFont(list == null ? comboBox.getFont() : list.getFont());
        setBorder(index < 0 ? BorderFactory.createEmptyBorder() : rowPadding);
        setOpaque(index >= 0);
        if (index < 0) {
            setBackground(new Color(0, 0, 0, 0));
            setForeground(list == null || list.isEnabled()
                    ? ThemeColors.foreground() : ThemeColors.secondaryText());
        } else {
            setBackground(selected ? ThemeColors.selectedBackground() : ThemeColors.elevatedSurface());
            setForeground(ThemeColors.foreground());
        }
        return this;
    }
}
