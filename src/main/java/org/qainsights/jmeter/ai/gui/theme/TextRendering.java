package org.qainsights.jmeter.ai.gui.theme;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Toolkit;
import java.awt.font.FontRenderContext;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.text.AttributedString;
import java.util.BitSet;
import java.util.Map;
import javax.swing.JComponent;

/**
 * Lays out and paints text that the plugin draws itself.
 *
 * <p>Text that is measured with one {@link FontRenderContext} and painted with another lands in the
 * wrong place: a run measured at one width is drawn at another, so the next run starts too early
 * (spaces vanish) or too late (gaps open). Everything here lays a line out once, as a single
 * {@link TextLayout}, and paints that same layout ({@link Line}), so measuring and painting agree.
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
     * Gives the graphics the text antialiasing that Swing uses for this component's text. Swing sets it only
     * while it draws the words, and measures where the mnemonic underline goes without it. Where the two give
     * letters different widths, as on Windows, the underline slides away from its letter.
     */
    public static void matchTextHints(JComponent component, Graphics graphics) {
        Object antialiasing = component.getClientProperty(RenderingHints.KEY_TEXT_ANTIALIASING);
        if (antialiasing != null && graphics instanceof Graphics2D g2) {
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, antialiasing);
        }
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
    public static Line line(String text, Font font, Color color) {
        return line(text, font, color, null, font, color);
    }

    /**
     * One line where the characters set in {@code emphasis} use {@code emphasisFont} and
     * {@code emphasisColor}. Returns {@code null} for empty text.
     *
     * <p>Only a different font splits the line into runs. A different color alone is painted by
     * clipping, so the line's width never depends on which characters are emphasised.
     */
    public static Line line(String text, Font font, Color color,
                            BitSet emphasis, Font emphasisFont, Color emphasisColor) {
        if (text == null || text.isEmpty() || font == null) {
            return null;
        }
        // A FONT attribute overrides every other font attribute, so the tracking goes on the fonts.
        Font base = tracked(font);
        Font strong = tracked(emphasisFont != null ? emphasisFont : font);
        BitSet ranges = new BitSet();
        if (emphasis != null) {
            ranges.or(emphasis);
            ranges.clear(text.length(), Math.max(text.length(), ranges.length()));
        }
        AttributedString styled = new AttributedString(text);
        styled.addAttribute(TextAttribute.FONT, base);
        if (!strong.equals(base)) {
            for (int i = ranges.nextSetBit(0); i >= 0; ) {
                int end = ranges.nextClearBit(i);
                styled.addAttribute(TextAttribute.FONT, strong, i, end);
                i = ranges.nextSetBit(end);
            }
        }
        TextLayout layout = new TextLayout(styled.getIterator(), fontRenderContext());
        boolean outlines = hasOutlines(base, text) && (strong.equals(base) || hasOutlines(strong, text));
        return new Line(layout, color, ranges, emphasisColor != null ? emphasisColor : color, outlines);
    }

    /** Width of one plain line in {@link #fontRenderContext()}, rounded up to whole pixels. */
    public static int width(String text, Font font) {
        Line line = line(text, font, null);
        return line == null ? 0 : (int) Math.ceil(line.advance());
    }

    /**
     * Whether every visible glyph of {@code text} in {@code font} has an outline to fill. Colour
     * emoji and other bitmap glyphs have an empty outline and a non-zero advance; such lines are
     * drawn as glyph images instead. Characters the font cannot show at all are treated the same.
     */
    static boolean hasOutlines(Font font, String text) {
        if (font.canDisplayUpTo(text) >= 0) {
            return false;
        }
        java.awt.font.GlyphVector glyphs = font.createGlyphVector(fontRenderContext(), text);
        for (int i = 0; i < glyphs.getNumGlyphs(); i++) {
            java.awt.font.GlyphMetrics metrics = glyphs.getGlyphMetrics(i);
            int index = glyphs.getGlyphCharIndex(i);
            int codePoint = index >= 0 && index < text.length() ? text.codePointAt(index) : 'x';
            // Spaces and invisible format characters (joiners, variation selectors) have no ink.
            if (metrics.isWhitespace() || metrics.getAdvance() == 0f || Character.isWhitespace(codePoint)
                    || Character.isSpaceChar(codePoint) || Character.getType(codePoint) == Character.FORMAT) {
                continue;
            }
            if (glyphs.getGlyphOutline(i).getBounds2D().isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /**
     * A laid-out line. Measure it with {@link #advance()} and paint it with {@link #draw}; both come
     * from the same {@link TextLayout}.
     *
     * <p>It paints by filling the glyph outlines at their exact fractional positions. Java2D's glyph
     * images snap to whole device pixels (measured on Linux with grayscale antialiasing: gaps of 3
     * or 4 px between identical letters at 100%, 5 or 6 px at 150%), so letter spacing came out
     * uneven. Filled outlines keep every gap within a fraction of a pixel.
     */
    public static final class Line {
        private final TextLayout layout;
        private final Color color;
        private final BitSet emphasis;
        private final Color emphasisColor;
        private final boolean outlines;

        private Line(TextLayout layout, Color color, BitSet emphasis, Color emphasisColor, boolean outlines) {
            this.layout = layout;
            this.color = color;
            this.emphasis = emphasis;
            this.emphasisColor = emphasisColor;
            this.outlines = outlines;
        }

        public TextLayout layout() {
            return layout;
        }

        public float advance() {
            return layout.getAdvance();
        }

        /**
         * The on-screen boxes, in line coordinates, of the characters in {@code start} to
         * {@code end}. A logical range can map to several separate visual pieces in mixed
         * left-to-right and right-to-left text, so each character is measured on its own and
         * touching pieces are merged.
         */
        public java.util.List<java.awt.geom.Rectangle2D> visualBoxes(int start, int end) {
            BitSet range = new BitSet();
            range.set(Math.max(0, start), Math.min(end, layout.getCharacterCount()));
            return visualBoxes(range);
        }

        private java.util.List<java.awt.geom.Rectangle2D> visualBoxes(BitSet characters) {
            java.util.List<java.awt.geom.Rectangle2D> pieces = new java.util.ArrayList<>();
            for (int k = characters.nextSetBit(0); k >= 0 && k < layout.getCharacterCount();
                    k = characters.nextSetBit(k + 1)) {
                pieces.add(layout.getLogicalHighlightShape(k, k + 1).getBounds2D());
            }
            pieces.sort(java.util.Comparator.comparingDouble(java.awt.geom.Rectangle2D::getX));
            java.util.List<java.awt.geom.Rectangle2D> merged = new java.util.ArrayList<>();
            for (java.awt.geom.Rectangle2D piece : pieces) {
                java.awt.geom.Rectangle2D last = merged.isEmpty() ? null : merged.get(merged.size() - 1);
                if (last != null && piece.getX() <= last.getMaxX() + 0.01) {
                    last.add(piece);
                } else {
                    merged.add((java.awt.geom.Rectangle2D) piece.clone());
                }
            }
            return merged;
        }

        /** Whether {@link #draw} fills outlines (false for bitmap glyphs such as colour emoji). */
        public boolean paintsOutlines() {
            return outlines;
        }

        /** Paints the line with its left edge at {@code x} and its baseline at {@code baseline}. */
        public void draw(Graphics2D graphics, float x, float baseline) {
            Graphics2D g2 = (Graphics2D) graphics.create();
            try {
                g2.translate(x, baseline);
                Shape glyphs = null;
                if (outlines) {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                    g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                    glyphs = layout.getOutline(null);
                } else {
                    applyTextHints(g2);
                }
                if (emphasis.isEmpty() || java.util.Objects.equals(color, emphasisColor)) {
                    paint(g2, glyphs, color);
                    return;
                }
                java.awt.geom.Area strong = new java.awt.geom.Area();
                for (java.awt.geom.Rectangle2D box : visualBoxes(emphasis)) {
                    strong.add(new java.awt.geom.Area(new java.awt.geom.Rectangle2D.Double(
                            box.getX(), -10_000, box.getWidth(), 20_000)));
                }
                java.awt.geom.Area plain = new java.awt.geom.Area(new java.awt.geom.Rectangle2D.Double(
                        -10_000, -10_000, 20_000 + layout.getAdvance(), 20_000));
                plain.subtract(strong);
                Shape clip = g2.getClip();
                g2.clip(plain);
                paint(g2, glyphs, color);
                g2.setClip(clip);
                g2.clip(strong);
                paint(g2, glyphs, emphasisColor);
            } finally {
                g2.dispose();
            }
        }

        private void paint(Graphics2D g2, Shape glyphs, Color paint) {
            if (paint != null) {
                g2.setColor(paint);
            }
            if (glyphs != null) {
                g2.fill(glyphs);
            } else {
                layout.draw(g2, 0f, 0f);
            }
        }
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
