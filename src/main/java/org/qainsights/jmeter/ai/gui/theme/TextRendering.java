package org.qainsights.jmeter.ai.gui.theme;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.font.FontRenderContext;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.text.AttributedString;
import java.util.BitSet;
import java.util.Map;

/**
 * Lays out and paints text that the plugin draws itself.
 *
 * <p>Text that is measured with one {@link FontRenderContext} and painted with another lands in the
 * wrong place: a run measured at one width is drawn at another, so the next run starts too early
 * (spaces vanish) or too late (gaps open). Everything here lays a line out once, as a single
 * {@link TextLayout}, and paints that same layout, so measuring and painting always agree.
 *
 * <p>The layout uses fractional metrics so glyph positions do not change with display scaling
 * (Windows 100%, 125% and 150%, macOS Retina), and the desktop's own text antialiasing (ClearType
 * LCD on Windows, grayscale on macOS), so painted text matches the rest of the Swing UI.
 */
public final class TextRendering {

    private TextRendering() {
    }

    /** The desktop's text antialiasing, or plain antialiasing when the desktop does not say. */
    public static Object desktopTextAntialiasing() {
        Object aa = desktopHints().get(RenderingHints.KEY_TEXT_ANTIALIASING);
        if (aa == null || aa == RenderingHints.VALUE_TEXT_ANTIALIAS_DEFAULT) {
            return RenderingHints.VALUE_TEXT_ANTIALIAS_ON;
        }
        return aa;
    }

    /** The context every self-painted line is laid out in, for measuring and painting alike. */
    public static FontRenderContext fontRenderContext() {
        return new FontRenderContext(null, desktopTextAntialiasing(),
                RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    }

    /** Sets the hints that match {@link #fontRenderContext()} on a graphics context. */
    public static void applyTextHints(Graphics2D g2) {
        Map<?, ?> hints = desktopHints();
        if (!hints.isEmpty()) {
            g2.addRenderingHints(hints);
        }
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, desktopTextAntialiasing());
        g2.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    }

    /**
     * Letter spacing for text laid out here, as a fraction of the point size (0.02 = 2% of an em,
     * about 0.3 px at 14 pt). The bundled interface fonts are spaced tight; at UI sizes their letters
     * crowd. Measured on "HTTP Request Defaults" in Geist at 14 pt: 152 px with Swing's default
     * metrics, 148 px with pair kerning, 157 px with this tracking (Inter: 153, 154 and 160 px).
     *
     * <p>Only text painted through this class is tracked, because it is laid out with fractional
     * metrics. Swing's own labels and text fields place glyphs on whole pixels, so the same tracking
     * there rounds unevenly (one gap in "Sampler" opens by a pixel, the rest do not).
     */
    public static final float UI_TRACKING = 0.02f;

    /** Adds {@link #UI_TRACKING} letter spacing to a font. */
    public static Font tracked(Font font) {
        if (font == null) {
            return null;
        }
        Object tracking = font.getAttributes().get(TextAttribute.TRACKING);
        if (tracking instanceof Number number && number.floatValue() == UI_TRACKING) {
            return font;
        }
        return font.deriveFont(Map.of(TextAttribute.TRACKING, UI_TRACKING));
    }

    /** One line in one font and color. Returns {@code null} for empty text. */
    public static TextLayout layout(String text, Font font, Color color) {
        return layout(text, font, color, null, font, color);
    }

    /**
     * One line where the characters set in {@code emphasis} use {@code emphasisFont} and
     * {@code emphasisColor}. Returns {@code null} for empty text.
     */
    public static TextLayout layout(String text, Font font, Color color,
                                    BitSet emphasis, Font emphasisFont, Color emphasisColor) {
        if (text == null || text.isEmpty() || font == null) {
            return null;
        }
        // A FONT attribute overrides every other font attribute, so the tracking goes on the fonts.
        font = tracked(font);
        emphasisFont = tracked(emphasisFont != null ? emphasisFont : font);
        AttributedString styled = new AttributedString(text);
        styled.addAttribute(TextAttribute.FONT, font);
        if (color != null) {
            styled.addAttribute(TextAttribute.FOREGROUND, color);
        }
        if (emphasis != null && !emphasis.isEmpty()) {
            int len = text.length();
            for (int i = emphasis.nextSetBit(0); i >= 0 && i < len; ) {
                int end = Math.min(len, emphasis.nextClearBit(i));
                styled.addAttribute(TextAttribute.FONT, emphasisFont, i, end);
                if (emphasisColor != null) {
                    styled.addAttribute(TextAttribute.FOREGROUND, emphasisColor, i, end);
                }
                i = emphasis.nextSetBit(end);
            }
        }
        return new TextLayout(styled.getIterator(), fontRenderContext());
    }

    /** Width of one plain line in {@link #fontRenderContext()}, rounded up to whole pixels. */
    public static int width(String text, Font font) {
        TextLayout layout = layout(text, font, null);
        return layout == null ? 0 : (int) Math.ceil(layout.getAdvance());
    }

    private static Map<?, ?> desktopHints() {
        try {
            Object hints = Toolkit.getDefaultToolkit().getDesktopProperty("awt.font.desktophints");
            return hints instanceof Map<?, ?> map ? map : Map.of();
        } catch (RuntimeException | java.awt.AWTError e) {
            // Headless or partly initialised toolkits: fall back to plain antialiasing.
            return Map.of();
        }
    }
}
