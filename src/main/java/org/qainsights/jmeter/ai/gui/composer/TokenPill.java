package org.qainsights.jmeter.ai.gui.composer;

import java.awt.Color;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.util.Locale;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JToolTip;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import org.qainsights.jmeter.ai.gui.BrandLogo;
import org.qainsights.jmeter.ai.gui.theme.TextRendering;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

/**
 * Compact inline pill embedded in the composer document. Sizing deliberately
 * tracks the composer font instead of using card-like chrome: the token is a
 * piece of text with metadata, not a separate panel inside the sentence.
 */
public class TokenPill extends JComponent {

    private static final int ICON_SIZE = 13;
    private static final int ICON_GAP = 5;
    private static final int LEADING_PADDING = 7;
    private static final int TRAILING_PADDING = 8;
    private static final int MIN_HEIGHT = 22;
    private static final Color GITLAB_ORANGE = new Color(0xE2, 0x43, 0x29);

    private final ComposerToken token;
    private final Consumer<ComposerToken> onClick;
    private boolean hovering;

    public TokenPill(ComposerToken token, Font composerFont) {
        this(token, composerFont, null);
    }

    public TokenPill(ComposerToken token, Font composerFont, Consumer<ComposerToken> onClick) {
        this.token = token;
        this.onClick = onClick;
        setFocusable(false);
        setOpaque(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setToolTipText(token.tooltip());
        ToolTipManager.sharedInstance().registerComponent(this);
        setFont(pillFont(composerFont));
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                hovering = true;
                repaintWithComposerSurface();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hovering = false;
                repaintWithComposerSurface();
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 1
                        && TokenPill.this.onClick != null) {
                    TokenPill.this.onClick.accept(TokenPill.this.token);
                }
            }
        });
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

    private void repaintWithComposerSurface() {
        repaint();
        Container parent = getParent();
        if (parent != null) {
            parent.repaint();
            Container opaqueAncestor = firstOpaqueAncestor(parent);
            if (opaqueAncestor != null && opaqueAncestor != parent) {
                opaqueAncestor.repaint();
            }
        }
    }

    private static Container firstOpaqueAncestor(Container component) {
        Container current = component;
        while (current != null) {
            if (current instanceof JComponent jc && jc.isOpaque()) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }

    /**
     * The composer surface is intentionally non-opaque for rounded corners, so
     * repaint after every tooltip teardown, including timeout dismissal while
     * the pointer remains over the pill. The opaque styling also keeps tooltip
     * details readable instead of compositing over draft text.
     */
    @Override
    public JToolTip createToolTip() {
        JToolTip tip = new JToolTip() {
            @Override
            public void removeNotify() {
                super.removeNotify();
                SwingUtilities.invokeLater(TokenPill.this::repaintWithComposerSurface);
            }
        };
        tip.setComponent(this);
        tip.setOpaque(true);
        tip.setBackground(ThemeColors.elevatedSurface());
        tip.setForeground(ThemeColors.foreground());
        tip.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemeColors.separator()),
                BorderFactory.createEmptyBorder(7, 9, 7, 9)));
        return tip;
    }

    @Override
    public Dimension getPreferredSize() {
        FontMetrics metrics = getFontMetrics(getFont());
        // Measure the label the same way it is painted, so the pill neither clips nor pads it.
        int width = LEADING_PADDING + ICON_SIZE + ICON_GAP
                + TextRendering.width(token.label(), getFont()) + TRAILING_PADDING;
        int height = Math.max(MIN_HEIGHT, metrics.getHeight() + 4);
        return new Dimension(width, height);
    }

    @Override
    public Dimension getMaximumSize() {
        return getPreferredSize();
    }

    @Override
    public float getAlignmentY() {
        Dimension size = getPreferredSize();
        if (size.height <= 0) {
            return 0.5f;
        }
        return (float) getBaseline(size.width, size.height) / (float) size.height;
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

    @Override
    public String getToolTipText() {
        return formatRichTooltip(token.tooltip());
    }

    static String formatRichTooltip(String rawTooltip) {
        if (rawTooltip == null || rawTooltip.isBlank()) {
            return null;
        }
        String[] lines = rawTooltip.split("\\R");
        if (lines.length == 1) {
            return rawTooltip;
        }
        Color muted = ThemeColors.secondaryText();
        String mutedHex = String.format(Locale.ROOT, "#%02x%02x%02x",
                muted.getRed(), muted.getGreen(), muted.getBlue());
        StringBuilder html = new StringBuilder("<html><b>")
                .append(escapeHtml(lines[0]))
                .append("</b>");
        for (int i = 1; i < lines.length; i++) {
            html.append("<br>");
            if (i == lines.length - 1) {
                html.append("<span style='color:").append(mutedHex).append("'>")
                        .append(escapeHtml(lines[i]))
                        .append("</span>");
            } else {
                html.append(escapeHtml(lines[i]));
            }
        }
        return html.append("</html>").toString();
    }

    private static String escapeHtml(String text) {
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    private void paintIconGlyph(Graphics2D g2, int x, int y, Color foreground) {
        String icon = token.iconText();
        Icon vectorIcon = switch (icon) {
            case "GH" -> BrandLogo.icon("github", ICON_SIZE, foreground);
            case "GL" -> BrandLogo.icon("gitlab", ICON_SIZE, foreground);
            default -> BrandLogo.actionIcon(icon, ICON_SIZE, foreground);
        };
        if (vectorIcon != null) {
            vectorIcon.paintIcon(this, g2, x, y);
            return;
        }
        String fallback = token.kind() == ComposerToken.Kind.ELEMENT ? "@" : icon;
        g2.setColor(foreground);
        Font iconFont = getFont().deriveFont(Font.BOLD, 8.5f);
        g2.setFont(iconFont);
        FontMetrics metrics = g2.getFontMetrics();
        int textX = x + (ICON_SIZE - metrics.stringWidth(fallback)) / 2;
        int textY = y + (ICON_SIZE - metrics.getHeight()) / 2 + metrics.getAscent();
        g2.drawString(fallback, textX, textY);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g2 = (Graphics2D) graphics.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            // Desktop text antialiasing (ClearType on Windows) with fractional metrics, matching getPreferredSize.
            TextRendering.applyTextHints(g2);

            int width = getWidth();
            int height = getHeight();
            boolean element = token.kind() == ComposerToken.Kind.ELEMENT;
            Color fill = element ? ThemeColors.accentSoft() : ThemeColors.subtleSurface();
            if (hovering) {
                fill = element ? ThemeColors.accentHover() : ThemeColors.hoverBackground();
            }
            Color border = ThemeColors.separator();
            Color foreground = element ? ThemeColors.accentText(fill) : ThemeColors.foreground();

            RoundRectangle2D.Float pill = new RoundRectangle2D.Float(
                    0.5f, 0.5f, width - 1f, height - 1f, height - 1f, height - 1f);
            g2.setColor(fill);
            g2.fill(pill);
            g2.setColor(border);
            g2.draw(pill);

            int centerY = height / 2;
            int iconX = LEADING_PADDING;
            int iconY = centerY - ICON_SIZE / 2;
            Color glyphColor = switch (token.iconText()) {
                case "GH" -> foreground;
                case "GL" -> GITLAB_ORANGE;
                default -> foreground;
            };
            paintIconGlyph(g2, iconX, iconY, glyphColor);

            Font labelFont = getFont();
            g2.setFont(labelFont);
            g2.setColor(foreground);
            int labelX = iconX + ICON_SIZE + ICON_GAP;
            int labelY = getBaseline(width, height);
            TextRendering.Line label = TextRendering.line(token.label(), labelFont, foreground);
            if (label != null) {
                label.draw(g2, labelX, labelY);
            }
        } finally {
            g2.dispose();
        }
    }
}
