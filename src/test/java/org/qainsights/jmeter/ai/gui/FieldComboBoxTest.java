package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.function.Function;

import javax.swing.JList;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;

import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FieldComboBoxTest {

    @Test
    void keepsItsFieldUiAndBodyFontAfterUpdateUi() {
        FieldComboBox<String> combo = new FieldComboBox<>(
                new String[]{"one", "two"}, value -> "Label " + value);

        combo.updateUI();

        assertInstanceOf(FieldComboUI.class, combo.getUI());
        assertFalse(combo.isOpaque());
        assertEquals(UiTokens.body(javax.swing.UIManager.getFont("Label.font")), combo.getFont());
    }

    @Test
    void editableEditorUsesFieldStylesAfterUiRefreshAndKeepsCustomText() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            FieldComboBox<String> combo = new FieldComboBox<>(
                    new String[] {"llama3.1", "qwen2.5"}, Function.identity());
            combo.setEditable(true);

            assertEditableEditor(combo);
            SwingUtilities.updateComponentTreeUI(combo);
            JTextField editor = assertEditableEditor(combo);
            editor.setText("custom-model");

            assertEquals("custom-model", combo.getEditor().getItem());
        });
    }

    @Test
    void rendererUsesLabelsPaddingAndSelectedSurface() {
        FieldComboBox<String> combo = new FieldComboBox<>(
                new String[]{"one", "two"}, value -> "Label " + value);
        JList<String> list = new JList<>();
        JLabel selected = (JLabel) combo.getRenderer()
                .getListCellRendererComponent(list, "one", 0, true, false);
        java.awt.Color selectedBackground = selected.getBackground();
        java.awt.Insets selectedInsets = selected.getInsets();
        JLabel closed = (JLabel) combo.getRenderer()
                .getListCellRendererComponent(list, "one", -1, false, false);

        assertEquals("Label one", selected.getText());
        assertEquals(ThemeColors.selectedBackground(), selectedBackground);
        assertTrue(selectedInsets.top >= UiTokens.SPACE_2);
        assertTrue(selectedInsets.left >= UiTokens.SPACE_3);
        assertTrue(ThemeColors.contrastRatio(
                ThemeColors.foreground(), ThemeColors.selectedBackground()) >= 4.5);
        JLabel empty = (JLabel) new FieldComboBox<String>(value -> value)
                .getRenderer().getListCellRendererComponent(list, null, -1, false, false);
        assertEquals("", empty.getText());
        assertFalse(closed.isOpaque());
        assertEquals(0, closed.getInsets().left);
    }

    @Test
    void rendererUsesThePopupListsCurrentFont() {
        FieldComboBox<String> combo = new FieldComboBox<>(
                new String[]{"one"}, value -> value);
        JList<String> list = new JList<>();
        Font zoomedFont = combo.getFont().deriveFont(combo.getFont().getSize2D() * 2);
        list.setFont(zoomedFont);

        JLabel rendered = (JLabel) combo.getRenderer()
                .getListCellRendererComponent(list, "one", 0, false, false);
        assertEquals(zoomedFont, rendered.getFont());

        JLabel withoutList = (JLabel) combo.getRenderer()
                .getListCellRendererComponent(null, "one", 0, false, false);

        assertEquals(combo.getFont(), withoutList.getFont());
    }

    @Test
    void alignsPopupWithItsFieldShell() {
        FieldComboBox<String> combo = new FieldComboBox<>(
                new String[]{"one"}, value -> value);
        FieldShell shell = new FieldShell(combo);
        shell.setSize(300, 40);
        combo.setBounds(8, 0, 284, 32);

        java.awt.Rectangle popup = FieldComboUI.popupBoundsFor(combo, 0, 32, 284, 120);

        assertEquals(-combo.getX(), popup.x);
        assertEquals(shell.getHeight() + UiTokens.SPACE_1, popup.y);
        assertEquals(shell.getWidth(), popup.width);
    }

    @Test
    void alignsPopupWithItsDsField() {
        FieldComboBox<String> combo = new FieldComboBox<>(
                new String[]{"one"}, value -> value);
        org.qainsights.jmeter.ai.gui.ds.DsField field = new org.qainsights.jmeter.ai.gui.ds.DsField(combo);
        field.setSize(300, 40);
        combo.setBounds(8, 0, 284, 32);

        java.awt.Rectangle popup = FieldComboUI.popupBoundsFor(combo, 0, 32, 284, 120);

        assertEquals(-combo.getX(), popup.x);
        assertEquals(field.getHeight() + UiTokens.SPACE_1, popup.y);
        assertEquals(field.getWidth(), popup.width);
    }

    @Test
    void popupIsWideEnoughForTheLongestOption() {
        FieldComboBox<String> combo = new FieldComboBox<>(
                new String[]{"Queue messages", "Wait for the current response to finish"}, value -> value);
        java.awt.Insets insets = new java.awt.Insets(4, 4, 4, 4);
        javax.swing.JList<String> list = new javax.swing.JList<>();
        list.setFont(combo.getFont());
        @SuppressWarnings("unchecked")
        java.awt.Component longest = ((javax.swing.ListCellRenderer<Object>) combo.getRenderer())
                .getListCellRendererComponent(list, combo.getItemAt(1), 1, false, false);

        assertTrue(FieldComboUI.popupWidthFor(combo, insets)
                >= longest.getPreferredSize().width + insets.left + insets.right);
    }

    @Test
    void popupHeightFitsVisibleRowsAndPopupInsets() {
        FieldComboBox<String> combo = new FieldComboBox<>(
                new String[]{"one", "two", "three", "four"}, value -> value);
        int cellHeight = FieldComboUI.fixedCellHeightFor(combo);
        java.awt.Insets insets = FieldComboUI.popupBorder().getBorderInsets(null);

        int popupHeight = FieldComboUI.popupHeightFor(
                combo.getItemCount(), combo.getMaximumRowCount(), cellHeight, insets);

        assertEquals(4 * cellHeight + insets.top + insets.bottom, popupHeight);

        combo.setFont(combo.getFont().deriveFont(combo.getFont().getSize2D() * 1.5f));
        assertTrue(FieldComboUI.fixedCellHeightFor(combo) > cellHeight);
    }

    @Test
    void popupHeightUsesOneProbeListWithTheComboFont() {
        FieldComboBox<String> combo = new FieldComboBox<>(new String[]{"one", "two"}, value -> value);
        JList<?>[] probe = new JList<?>[1];
        combo.setRenderer((list, value, index, selected, focus) -> {
            assertEquals(combo.getFont(), list.getFont());
            if (probe[0] == null) {
                probe[0] = list;
            } else {
                assertTrue(probe[0] == list);
            }
            return new JLabel(value);
        });

        assertTrue(FieldComboUI.fixedCellHeightFor(combo) > 0);
    }

    @Test
    void popupPreferredSizeIncludesInsetsOnceForListsBelowAndAboveMaximumRows() {
        assertPopupPreferredSize(3, 5);
        assertPopupPreferredSize(8, 5);
    }

    private static void assertPopupPreferredSize(int itemCount, int maximumRowCount) {
        String[] items = new String[itemCount];
        for (int index = 0; index < itemCount; index++) {
            items[index] = "item " + index;
        }
        FieldComboBox<String> combo = new FieldComboBox<>(items, value -> value);
        combo.setMaximumRowCount(maximumRowCount);
        FieldShell shell = new FieldShell(combo);
        shell.setSize(300, 40);
        combo.setBounds(8, 0, 284, 32);
        FieldComboUI.FieldComboPopup popup = new FieldComboUI.FieldComboPopup(combo);
        java.awt.Insets insets = popup.getInsets();
        int cellHeight = FieldComboUI.fixedCellHeightFor(combo);

        java.awt.Rectangle bounds = popup.computePopupBounds(
                0, combo.getHeight(), combo.getWidth(), 120);
        popup.getComponent(0).setPreferredSize(bounds.getSize());
        java.awt.Dimension popupSize = popup.getPreferredSize();

        assertEquals(shell.getWidth(), popupSize.width);
        assertEquals(Math.min(itemCount, maximumRowCount) * cellHeight + insets.top + insets.bottom,
                popupSize.height);
    }

    private static JTextField assertEditableEditor(FieldComboBox<String> combo) {
        JTextField editor = assertInstanceOf(
                JTextField.class, combo.getEditor().getEditorComponent());
        assertInstanceOf(EmptyBorder.class, editor.getBorder());
        assertFalse(editor.isOpaque());
        assertEquals(combo.getFont(), editor.getFont());
        assertEquals(ThemeColors.foreground(), editor.getForeground());
        assertEquals(ThemeColors.foreground(), editor.getCaretColor());
        return editor;
    }

    @Test
    void showsAnIconAndLeavesTheFieldOutlineWhole() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            FieldComboBox<QuickReply.Symbol> combo = new FieldComboBox<>(QuickReply.Symbol.values(),
                    symbol -> symbol.title, symbol -> symbol.icon(16));
            JLabel shown = (JLabel) combo.getRenderer().getListCellRendererComponent(
                    null, QuickReply.Symbol.values()[0], -1, false, false);
            assertEquals(QuickReply.Symbol.values()[0].title, shown.getText());
            assertNotNull(shown.getIcon());

            int[] with = outline(new DsField(combo));
            int[] without = outline(new DsField(new JTextField()));
            assertArrayEquals(without, with, "the dropdown paints nothing over the outline");
        });
    }

    /** The top row, left column and bottom rows of a field, where its outline runs. */
    private static int[] outline(DsField field) {
        field.setSize(160, 40);
        field.doLayout();
        for (Component child : field.getComponents()) {
            child.doLayout();
        }
        BufferedImage image = new BufferedImage(160, 40, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        field.paint(graphics);
        graphics.dispose();
        int[] pixels = new int[3 * 160];
        image.getRGB(0, 0, 160, 1, pixels, 0, 160);
        image.getRGB(0, 38, 160, 2, pixels, 160, 160);
        return pixels;
    }
}
