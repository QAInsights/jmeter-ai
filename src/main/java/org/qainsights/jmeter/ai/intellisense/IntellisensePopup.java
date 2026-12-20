package org.qainsights.jmeter.ai.intellisense;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.List;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Popup panel for displaying intellisense suggestions below the input box.
 */
public class IntellisensePopup {
    static final String DEFAULT_FOOTER_HINT = "↑↓ navigate · Enter insert/run · Tab insert · Esc close";
    static final String PROMPT_FOOTER_HINT = "↑↓ navigate · Enter/Tab insert · F2 edit · Del delete · Esc close";
    private static final int MAX_VISIBLE_ROWS = 7;
    private static final float FOOTER_FONT_SIZE = 10.5f;

    private final JPopupMenu popupMenu;
    protected final JList<String> suggestionList; // Changed to protected for testing
    protected final JScrollPane scrollPane;
    private final JLabel footerLabel;
    private final SuggestionCellRenderer renderer;

    /**
     * Supplies the one-line description shown under a suggestion. Defaults to
     * command descriptions; prompt mode swaps in prompt previews. Held as a
     * field (not captured by the renderer) so mode switches take effect on the
     * next repaint without rebuilding the renderer.
     */
    private java.util.function.Function<String, String> descriptionLookup =
            CommandIntellisenseProvider::getDescription;
    private java.util.function.BiFunction<String, Integer, String> indexedDescriptionLookup;

    public IntellisensePopup() {
        popupMenu = new JPopupMenu();
        suggestionList = new JList<>();
        suggestionList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        suggestionList.setFocusable(false);
        suggestionList.setFixedCellHeight(UiTokens.SUGGESTION_ROW_HEIGHT);
        renderer = new SuggestionCellRenderer(() -> descriptionLookup);
        renderer.setIndexedDescriptionLookupSupplier(() -> indexedDescriptionLookup);
        suggestionList.setCellRenderer(renderer);
        scrollPane = new JScrollPane(suggestionList);
        scrollPane.setBorder(null);
        popupMenu.add(scrollPane);

        footerLabel = new JLabel();
        footerLabel.setFont(footerLabel.getFont().deriveFont(Font.PLAIN, FOOTER_FONT_SIZE));
        popupMenu.add(footerLabel);
        setFooterHint(DEFAULT_FOOTER_HINT);
        applyTheme();
    }

    /** Updates the compact keyboard hint footer shown under the suggestion list. */
    public void setFooterHint(String hint) {
        String text = hint == null || hint.isBlank() ? DEFAULT_FOOTER_HINT : hint;
        footerLabel.setText(text);
        footerLabel.setToolTipText(text);
    }

    /** Overrides how descriptions under suggestions are resolved (e.g. prompt previews). */
    public void setDescriptionLookup(java.util.function.Function<String, String> lookup) {
        this.descriptionLookup = lookup != null ? lookup : CommandIntellisenseProvider::getDescription;
    }

    /** Overrides descriptions with access to each row's index in the current suggestion list. */
    public void setIndexedDescriptionLookup(
            java.util.function.BiFunction<String, Integer, String> lookup) {
        this.indexedDescriptionLookup = lookup;
        suggestionList.repaint();
    }

    void setBuiltInCommandMode(boolean enabled, int commandCount) {
        renderer.setBuiltInCommandMode(enabled, commandCount);
        suggestionList.repaint();
    }

    /**
     * Shows the popup docked above the anchor, stretched to the anchor's
     * width - same placement rule as the model picker. The input box sits at
     * the bottom of the chat panel, so opening upward keeps the suggestions
     * on screen and off the text being typed.
     */
    public void showAbove(Component parent, int x, int y, List<String> suggestions) {
        applyTheme();
        prepare(suggestions);
        positionAbove(parent, x, y);
        parent.requestFocusInWindow();
    }

    void applyZoom(Font font, float scale) {
        renderer.descriptionFontSize = Math.max(1, Math.round(9 * scale));
        suggestionList.setFont(font);
        suggestionList.setFixedCellHeight(Math.max(1, Math.round(UiTokens.SUGGESTION_ROW_HEIGHT * scale)));
        footerLabel.setFont(font.deriveFont(Font.PLAIN, FOOTER_FONT_SIZE * scale));
        suggestionList.repaint();
    }

    void resizeAbove(Component parent, Point dock) {
        positionAbove(parent, dock.x, dock.y);
        if (suggestionList.getSelectedIndex() >= 0) {
            suggestionList.ensureIndexIsVisible(suggestionList.getSelectedIndex());
        }
    }

    private void positionAbove(Component parent, int x, int y) {
        Dimension size = sizePopup(parent.getWidth());
        popupMenu.show(parent, x, aboveY(y, size.height));
    }

    void applyTheme() {
        suggestionList.setSelectionBackground(
                org.qainsights.jmeter.ai.gui.theme.ThemeColors.selectedBackground());
        suggestionList.setSelectionForeground(
                org.qainsights.jmeter.ai.gui.theme.ThemeColors.foreground());
        suggestionList.setBackground(
                org.qainsights.jmeter.ai.gui.theme.ThemeColors.elevatedSurface());
        popupMenu.setBackground(
                org.qainsights.jmeter.ai.gui.theme.ThemeColors.elevatedSurface());
        popupMenu.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(
                        org.qainsights.jmeter.ai.gui.theme.ThemeColors.separator()),
                BorderFactory.createEmptyBorder(4, 4, 4, 4)));
        footerLabel.setForeground(org.qainsights.jmeter.ai.gui.theme.ThemeColors.secondaryText());
        footerLabel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0,
                        org.qainsights.jmeter.ai.gui.theme.ThemeColors.separator()),
                BorderFactory.createEmptyBorder(4, 10, 2, 10)));
        popupMenu.repaint();
    }

    Dimension sizePopup(int width) {
        popupMenu.setPreferredSize(null);
        Insets border = popupMenu.getInsets();
        int contentWidth = width > 0 ? Math.max(1, width - border.left - border.right) : 0;
        String hint = footerLabel.getToolTipText();
        footerLabel.setText(hint);
        if (contentWidth > 0 && footerLabel.getPreferredSize().width > contentWidth) {
            int split = hint.indexOf(" · ", hint.length() / 3);
            if (split > 0) {
                footerLabel.setText("<html>" + SuggestionCellRenderer.escapeHtml(hint.substring(0, split))
                        + "<br>" + SuggestionCellRenderer.escapeHtml(hint.substring(split + 3)) + "</html>");
            }
        }
        sizeScrollPane(contentWidth);
        Dimension size = popupMenu.getPreferredSize();
        if (width > 0) {
            size.width = width;
        }
        popupMenu.setPopupSize(size);
        return size;
    }

    /**
     * Applies the dock width while measuring height from the current visible
     * row count. Clearing the explicit size first prevents a previous five-row
     * popup from freezing later one-row popups at the old height.
     */
    Dimension sizeScrollPane(int width) {
        scrollPane.setPreferredSize(null);
        Dimension natural = scrollPane.getPreferredSize();
        if (width <= 0) {
            return natural;
        }
        int height = natural.height;
        Insets insets = scrollPane.getInsets();
        int viewportWidth = width - insets.left - insets.right;
        if (suggestionList.getModel().getSize() > suggestionList.getVisibleRowCount()) {
            viewportWidth -= scrollPane.getVerticalScrollBar().getPreferredSize().width;
        }
        if (suggestionList.getPreferredSize().width > Math.max(0, viewportWidth)) {
            height += scrollPane.getHorizontalScrollBar().getPreferredSize().height;
        }
        Dimension sized = new Dimension(width, height);
        scrollPane.setPreferredSize(sized);
        return sized;
    }

    private void prepare(List<String> suggestions) {
        suggestionList.setListData(suggestions.toArray(new String[0]));
        suggestionList.setSelectedIndex(0);
        suggestionList.setVisibleRowCount(Math.min(MAX_VISIBLE_ROWS, suggestions.size()));
    }

    /**
     * Y for an upward-opening popup: the anchor minus its height. This is
     * negative when the anchor is the input's top edge - legal for
     * {@code JPopupMenu.show}, which auto-adjusts to keep the popup on
     * screen. Clamping here would pin the popup's top to the anchor and
     * make it extend downward over the input instead.
     */
    static int aboveY(int anchorY, int popupHeight) {
        return anchorY - popupHeight;
    }

    public void hide() {
        popupMenu.setVisible(false);
    }

    public boolean isVisible() {
        return popupMenu.isVisible();
    }

    public void addSuggestionClickListener(MouseListener listener) {
        suggestionList.addMouseListener(listener);
    }

    public void addSuggestionKeyListener(KeyListener listener) {
        suggestionList.addKeyListener(listener);
    }

    public String getSelectedValue() {
        return suggestionList.getSelectedValue();
    }

    public void setSelectedIndex(int index) {
        suggestionList.setSelectedIndex(index);
        // keep the selection in view when arrowing past the visible rows
        suggestionList.ensureIndexIsVisible(index);
    }

    public int getSuggestionCount() {
        return suggestionList.getModel().getSize();
    }
    
    /**
     * Gets the currently selected index in the suggestion list.
     *
     * @return The selected index, or 0 if nothing is selected
     */
    public int getSelectedIndex() {
        return suggestionList.getSelectedIndex();
    }

    /**
     * Two-line suggestion cell: the command in bold on top, its one-line
     * description in de-emphasized text below. Suggestions without a known
     * description render as a single line.
     */
    static class SuggestionCellRenderer extends DefaultListCellRenderer {
        private final java.util.function.Supplier<java.util.function.Function<String, String>> descriptionLookup;
        private int descriptionFontSize = 9;
        private boolean builtInCommandMode = true;
        private int builtInCommandCount = Integer.MAX_VALUE;
        private java.util.function.Supplier<java.util.function.BiFunction<String, Integer, String>>
                indexedDescriptionLookupSupplier = () -> null;

        SuggestionCellRenderer() {
            this(() -> CommandIntellisenseProvider::getDescription);
        }

        SuggestionCellRenderer(
                java.util.function.Supplier<java.util.function.Function<String, String>> descriptionLookup) {
            this.descriptionLookup = descriptionLookup;
        }

        void setIndexedDescriptionLookupSupplier(
                java.util.function.Supplier<java.util.function.BiFunction<String, Integer, String>> supplier) {
            this.indexedDescriptionLookupSupplier = supplier != null ? supplier : () -> null;
        }

        void setBuiltInCommandMode(boolean enabled, int commandCount) {
            builtInCommandMode = enabled;
            builtInCommandCount = enabled ? Math.max(0, commandCount) : 0;
        }

        @Override
        public Component getListCellRendererComponent(
                JList<?> list, Object value, int index,
                boolean isSelected, boolean cellHasFocus) {
            String command = value == null ? "" : value.toString();
            java.util.function.BiFunction<String, Integer, String> indexedLookup =
                    indexedDescriptionLookupSupplier.get();
            String description = indexedLookup != null
                    ? indexedLookup.apply(command, index)
                    : descriptionLookup.get().apply(command);
            if (description == null) {
                description = "";
            }

            JLabel label = (JLabel) super.getListCellRendererComponent(
                    list, "", index, isSelected, cellHasFocus);

            Color primary = org.qainsights.jmeter.ai.gui.theme.ThemeColors.foreground();
            String primaryCss = "rgb(" + primary.getRed() + "," + primary.getGreen() + "," + primary.getBlue() + ")";
            boolean builtInCommand = builtInCommandMode && index >= 0 && index < builtInCommandCount;
            CommandIntellisenseProvider.Category category = builtInCommand
                    ? CommandIntellisenseProvider.categoryOf(command) : null;
            String iconName = builtInCommand ? CommandIntellisenseProvider.iconNameFor(command) : null;
            if (iconName != null) {
                label.setIcon(org.qainsights.jmeter.ai.gui.BrandLogo.actionIcon(
                        iconName, 14, org.qainsights.jmeter.ai.gui.theme.ThemeColors.foreground()));
                label.setIconTextGap(8);
            } else {
                label.setIcon(null);
            }
            boolean startsNewGroup = builtInCommand && category != null && index > 0
                    && index - 1 < builtInCommandCount
                    && list != null && list.getModel() != null
                    && index - 1 < list.getModel().getSize()
                    && CommandIntellisenseProvider.categoryOf(
                            String.valueOf(list.getModel().getElementAt(index - 1))) != category;
            javax.swing.border.Border innerPadding;
            if (description.isEmpty()) {
                // Swing renders any label text starting with "<html" as HTML,
                // so a user-saved prompt name must not reach setText raw.
                label.setText(isHtml(command)
                        ? "<html><span style='color:" + primaryCss + "'>" + escapeHtml(command) + "</span></html>"
                        : command);
                innerPadding = BorderFactory.createEmptyBorder(6, 12, 6, 12);
            } else {
                Color secondary = org.qainsights.jmeter.ai.gui.theme.ThemeColors.secondaryText();
                String secondaryCss = "rgb(" + secondary.getRed() + ","
                        + secondary.getGreen() + "," + secondary.getBlue() + ")";
                String badge = category == null ? ""
                        : " <span style='color:" + secondaryCss + ";font-size:" + descriptionFontSize + "px;'>· "
                        + category.label() + "</span>";
                label.setText("<html><b><span style='color:" + primaryCss + "'>" + escapeHtml(command)
                        + "</span></b>" + badge + "<br>"
                        + "<span style='color:" + secondaryCss
                        + ";font-size:" + descriptionFontSize + "px;'>" + escapeHtml(description) + "</span></html>");
                innerPadding = BorderFactory.createEmptyBorder(5, 12, 5, 12);
            }
            label.setBorder(startsNewGroup
                    ? BorderFactory.createCompoundBorder(
                            BorderFactory.createMatteBorder(1, 0, 0, 0,
                                    org.qainsights.jmeter.ai.gui.theme.ThemeColors.separator()),
                            innerPadding)
                    : innerPadding);
            label.setOpaque(true);
            label.setForeground(org.qainsights.jmeter.ai.gui.theme.ThemeColors.foreground());
            label.setBackground(isSelected
                    ? org.qainsights.jmeter.ai.gui.theme.ThemeColors.selectedBackground()
                    : org.qainsights.jmeter.ai.gui.theme.ThemeColors.elevatedSurface());
            return label;
        }

        /** True when Swing would interpret the text as HTML rather than plain text. */
        private static boolean isHtml(String text) {
            return text.regionMatches(true, 0, "<html", 0, 5);
        }

        /** Escapes user-controlled text for safe injection into a Swing HTML cell. */
        static String escapeHtml(String text) {
            StringBuilder sb = new StringBuilder(text.length());
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                switch (c) {
                    case '&' -> sb.append("&amp;");
                    case '<' -> sb.append("&lt;");
                    case '>' -> sb.append("&gt;");
                    case '"' -> sb.append("&quot;");
                    case '\'' -> sb.append("&#39;");
                    default -> sb.append(c);
                }
            }
            return sb.toString();
        }
    }
}
