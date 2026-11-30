package org.qainsights.jmeter.ai.gui.composer;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.Icon;
import javax.swing.JComponent;
import org.qainsights.jmeter.ai.gui.BrandLogo;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

/**
 * Compact inline pill embedded in the composer document. Sizing deliberately
 * tracks the composer font instead of using card-like chrome: the token is a
 * piece of text with metadata, not a separate panel inside the sentence.
 */
public class TokenPill extends JComponent {

    private static final int ICON_SIZE = 12;
    private static final int ICON_GAP = 4;
    private static final int HORIZONTAL_PADDING = 6;
    private static final int MIN_HEIGHT = 22;

    private final ComposerToken token;

    public TokenPill(ComposerToken token, Font composerFont) {
        this.token = token;
        setFocusable(false);
        setOpaque(false);
        setToolTipText(token.tooltip());
        setFont(pillFont(composerFont));
    }

    public ComposerToken token() {
        return token;
    }

    public static Font pillFont(Font composerFont) {
        Font base = composerFont == null ? new Font(Font.DIALOG, Font.PLAIN, 13) : composerFont;
        return base.deriveFont(Font.PLAIN, Math.max(10f, base.getSize2D() - 1f));
    }

    @Override
    public void setFont(Font font) {
        super.setFont(font);
        revalidate();
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        FontMetrics metrics = getFontMetrics(getFont());
        int width = HORIZONTAL_PADDING + ICON_SIZE + ICON_GAP
                + metrics.stringWidth(token.label()) + HORIZONTAL_PADDING;
        int height = Math.max(MIN_HEIGHT, metrics.getHeight() + 4);
        return new Dimension(width, height);
    }

    @Override
    public Dimension getMaximumSize() {
        return getPreferredSize();
    }

    @Override
    public int getBaseline(int width, int height) {
        FontMetrics metrics = getFontMetrics(getFont());
        return Math.max(0, (height - metrics.getHeight()) / 2) + metrics.getAscent();
    }

    @Override
    public BaselineResizeBehavior getBaselineResizeBehavior() {
        return BaselineResizeBehavior.CONSTANT_ASCENT;
    }

    private void paintIconGlyph(Graphics2D g2, int x, int y, Color foreground) {
        String icon = token.iconText();
        Icon vectorIcon = switch (icon) {
            case "GH" -> BrandLogo.icon("github", ICON_SIZE, foreground);
            case "GL" -> BrandLogo.icon("gitlab", ICON_SIZE, foreground);
            default -> null;
        };
        if (vectorIcon != null) {
            vectorIcon.paintIcon(this, g2, x, y);
            return;
        }
        g2.setColor(foreground);
        Font iconFont = getFont().deriveFont(Font.BOLD, 8.5f);
        g2.setFont(iconFont);
        FontMetrics metrics = g2.getFontMetrics();
        int textX = x + (ICON_SIZE - metrics.stringWidth(icon)) / 2;
        int textY = y + (ICON_SIZE - metrics.getHeight()) / 2 + metrics.getAscent();
        g2.drawString(icon, textX, textY);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g2 = (Graphics2D) graphics.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            int width = getWidth();
            int height = getHeight();
            Color fill = ThemeColors.accentSoft();
            Color border = ThemeColors.separator();
            Color foreground = ThemeColors.accent();

            g2.setColor(fill);
            g2.fillRoundRect(0, 0, width - 1, height - 1, height, height);
            g2.setColor(border);
            g2.drawRoundRect(0, 0, width - 1, height - 1, height, height);

            int centerY = height / 2;
            int iconX = HORIZONTAL_PADDING;
            int iconY = centerY - ICON_SIZE / 2;
            g2.setColor(ThemeColors.elevatedSurface());
            g2.fillRoundRect(iconX, iconY, ICON_SIZE, ICON_SIZE, 6, 6);
            g2.setColor(border);
            g2.drawRoundRect(iconX, iconY, ICON_SIZE, ICON_SIZE, 6, 6);
            Color glyphColor = switch (token.iconText()) {
                case "GH" -> ThemeColors.foreground();
                case "GL" -> new Color(0xE2, 0x43, 0x29);
                default -> foreground;
            };
            paintIconGlyph(g2, iconX, iconY, glyphColor);

            Font labelFont = getFont();
            g2.setFont(labelFont);
            g2.setColor(foreground);
            FontMetrics labelMetrics = g2.getFontMetrics();
            int labelX = iconX + ICON_SIZE + ICON_GAP;
            int labelY = centerY - labelMetrics.getHeight() / 2 + labelMetrics.getAscent();
            g2.drawString(token.label(), labelX, labelY);
        } finally {
            g2.dispose();
        }
    }
}
