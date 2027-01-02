package org.qainsights.jmeter.ai.gui;

import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.stream.Collectors;
import javax.swing.Icon;
import javax.swing.JPanel;
import javax.swing.ToolTipManager;
import javax.swing.UIManager;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * A miniature of JMeter's menu bar with the enabled shortcuts on the right. It is painted rather
 * than laid out so the menu labels give way to the icons instead of colliding with them.
 */
final class HeaderShortcutPreview extends JPanel {
    private static final String[] MENUS = {"File", "Edit", "Search", "Run", "Options", "Help"};
    private static final int HEIGHT = 40;

    private List<HeaderShortcut> shortcuts = List.of();

    HeaderShortcutPreview() {
        setOpaque(false);
        ToolTipManager.sharedInstance().registerComponent(this);
    }

    void refresh(HeaderShortcut.State state) {
        shortcuts = state.visible();
        getAccessibleContext().setAccessibleName("Menu bar preview");
        getAccessibleContext().setAccessibleDescription(shortcuts.isEmpty()
                ? "No shortcuts enabled"
                : shortcuts.stream().map(HeaderShortcut::title).collect(Collectors.joining(", ")));
        repaint();
    }

    @Override public Dimension getPreferredSize() {
        return new Dimension(0, Math.round(HEIGHT * UiTokens.zoom()));
    }

    @Override public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    @Override public String getToolTipText(MouseEvent event) {
        int[] positions = iconPositions();
        for (int index = 0; index < positions.length; index++) {
            int width = shortcuts.get(index).icon(HeaderShortcut.ICON_SIZE).getIconWidth();
            if (event.getX() >= positions[index] && event.getX() < positions[index] + width) {
                return shortcuts.get(index).title();
            }
        }
        return null;
    }

    /** Right-aligned x of each icon; the spacing tightens before any icon would be cut off. */
    private int[] iconPositions() {
        int count = shortcuts.size();
        int[] positions = new int[count];
        if (count == 0) {
            return positions;
        }
        int iconWidth = shortcuts.get(0).icon(HeaderShortcut.ICON_SIZE).getIconWidth();
        int spare = getWidth() - 2 * UiTokens.SPACE_3 - count * iconWidth;
        int gap = count == 1 ? 0
                : Math.max(2, Math.min(UiTokens.SPACE_2, spare / (count - 1)));
        int x = getWidth() - UiTokens.SPACE_3 - count * iconWidth - (count - 1) * gap;
        for (int index = 0; index < count; index++) {
            positions[index] = x + index * (iconWidth + gap);
        }
        return positions;
    }

    @Override protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
            int arc = UiTokens.RADIUS_SMALL * 2;
            g.setColor(ThemeColors.elevatedSurface());
            g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            g.setColor(ThemeColors.separator());
            g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);

            int[] positions = iconPositions();
            paintMenus(g, positions.length == 0 ? getWidth() - UiTokens.SPACE_3 : positions[0] - UiTokens.SPACE_4);
            for (int index = 0; index < positions.length; index++) {
                Icon icon = shortcuts.get(index).icon(HeaderShortcut.ICON_SIZE);
                icon.paintIcon(this, g, positions[index], (getHeight() - icon.getIconHeight()) / 2);
            }
        } finally {
            g.dispose();
        }
    }

    /** Draws as many menu labels as fit before {@code limit}, then an ellipsis. */
    private void paintMenus(Graphics2D g, int limit) {
        Font font = UiTokens.caption(UIManager.getFont("Label.font"));
        g.setFont(font);
        g.setColor(ThemeColors.secondaryText());
        FontMetrics metrics = g.getFontMetrics();
        int baseline = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
        int x = UiTokens.SPACE_3;
        int ellipsis = metrics.stringWidth("\u2026");
        for (int index = 0; index < MENUS.length; index++) {
            int width = metrics.stringWidth(MENUS[index]);
            int reserve = index == MENUS.length - 1 ? 0 : ellipsis + UiTokens.SPACE_3;
            if (x + width + reserve > limit) {
                if (index > 0 && x + ellipsis <= limit) {
                    g.drawString("\u2026", x, baseline);
                }
                return;
            }
            g.drawString(MENUS[index], x, baseline);
            x += width + UiTokens.SPACE_3;
        }
    }
}
