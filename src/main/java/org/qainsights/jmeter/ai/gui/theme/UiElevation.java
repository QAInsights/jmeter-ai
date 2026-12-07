package org.qainsights.jmeter.ai.gui.theme;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;

/**
 * Shared surface elevation levels for cards, dialogs, and floating popups.
 * <p>
 * Colors are resolved dynamically through {@link ThemeColors} on every call so
 * live Darcula/Light look-and-feel switches take effect immediately.
 */
public enum UiElevation {
    /** Flat surface sitting directly on the canvas with no border. */
    FLAT,
    /** Calm card surface with a 1px theme-aware hairline separator border. */
    CARD,
    /** Raised surface for dialogs and primary containers with a stronger border. */
    ELEVATED,
    /** Floating popup or context menu surface. */
    POPUP;

    public Color background() {
        return switch (this) {
            case FLAT -> ThemeColors.canvas();
            case CARD -> ThemeColors.surface();
            case ELEVATED -> ThemeColors.elevatedSurface();
            case POPUP -> ThemeColors.popupBackground();
        };
    }

    public Color border() {
        return switch (this) {
            case FLAT -> null;
            case CARD -> ThemeColors.separator();
            case ELEVATED, POPUP -> ThemeColors.border();
        };
    }

    /**
     * Paints a HiDPI-safe rounded surface using fractional {@code 0.5f} stroke
     * insets so 1px borders never clip on the right or bottom edge at 125%/150%
     * display scaling.
     */
    public void paintSurface(Graphics2D graphics, int width, int height, int radius) {
        paintSurface(graphics, width, height, radius, background(), border());
    }

    public static void paintSurface(
            Graphics2D graphics,
            int width,
            int height,
            int radius,
            Color fill,
            Color stroke) {
        if (graphics == null || width <= 0 || height <= 0) {
            return;
        }
        Graphics2D g2 = (Graphics2D) graphics.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            float arc = Math.min(radius, Math.min(width, height));
            if (fill != null) {
                g2.setColor(fill);
                g2.fill(new RoundRectangle2D.Float(0.5f, 0.5f, Math.max(0f, width - 1f),
                        Math.max(0f, height - 1f), arc, arc));
            }
            if (stroke != null) {
                g2.setColor(stroke);
                g2.setStroke(new BasicStroke(1f));
                g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, Math.max(0f, width - 1f),
                        Math.max(0f, height - 1f), arc, arc));
            }
        } finally {
            g2.dispose();
        }
    }
}
