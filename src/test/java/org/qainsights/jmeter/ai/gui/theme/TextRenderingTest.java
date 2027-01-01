package org.qainsights.jmeter.ai.gui.theme;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextRenderingTest {

    private static final Font FONT = new Font(Font.SANS_SERIF, Font.PLAIN, 14);

    @Test
    void layoutUsesFractionalMetricsSoPositionsDoNotDependOnDisplayScaling() {
        assertEquals(RenderingHints.VALUE_FRACTIONALMETRICS_ON,
                TextRendering.fontRenderContext().getFractionalMetricsHint());
        assertTrue(TextRendering.fontRenderContext().getTransform().isIdentity());
    }

    @Test
    void emphasisedRunsKeepEverySpaceInTheLine() {
        String text = "GraphQL HTTP Request";
        BitSet emphasis = new BitSet();
        emphasis.set(8, 12); // "HTTP"
        emphasis.set(13); // "R", as the palette highlights "http r" (the space stays plain)
        TextLayout layout = TextRendering.line(text, FONT, Color.BLACK,
                emphasis, FONT.deriveFont(Font.BOLD), Color.BLUE).layout();

        for (int space : new int[] {7, 12}) {
            double width = layout.getLogicalHighlightShape(space, space + 1).getBounds2D().getWidth();
            assertTrue(width > 1.0, "space at " + space + " should keep its width, was " + width);
        }
        // The plain tail starts exactly where the emphasised run ends: no gap, no overlap.
        double runEnd = layout.getLogicalHighlightShape(0, 14).getBounds2D().getMaxX();
        double tailStart = layout.getLogicalHighlightShape(14, 15).getBounds2D().getMinX();
        assertEquals(runEnd, tailStart, 0.01);
    }

    @Test
    void recoloringAloneNeverChangesTheWidth() {
        String text = "Thread Group \u0644\u0627\u0644\u0627 HTTP Request";
        BitSet matched = new BitSet();
        matched.set(3, 9);
        matched.set(14, 15);
        float plain = TextRendering.line(text, FONT, Color.BLACK).advance();
        float recolored = TextRendering.line(text, FONT, Color.BLACK, matched, FONT, Color.RED).advance();
        assertEquals(plain, recolored, 0.001f);
    }

    @Test
    void widthMatchesThePaintedLine() {
        String text = "HTTP Cookie Manager";
        TextRendering.Line line = TextRendering.line(text, FONT, Color.BLACK);
        assertEquals((int) Math.ceil(line.advance()), TextRendering.width(text, FONT));
        assertNull(TextRendering.line("", FONT, Color.BLACK));
        assertEquals(0, TextRendering.width("", FONT));

        // No ink lands past the measured width, at 100% and 150% display scaling.
        for (double scale : new double[] {1.0, 1.5}) {
            BufferedImage image = render(line, scale, 200, Color.BLACK);
            int lastInk = -1;
            for (int x = 0; x < image.getWidth(); x++) {
                for (int y = 0; y < image.getHeight(); y++) {
                    if ((image.getRGB(x, y) & 0xff) < 250) {
                        lastInk = x;
                    }
                }
            }
            assertTrue(lastInk >= 0);
            assertTrue(lastInk <= Math.ceil((LEFT + line.advance()) * scale) + 1,
                    "ink at " + lastInk + " past the measured edge at scale " + scale);
        }
    }

    @Test
    void identicalLettersAreEvenlySpacedAtEveryDisplayScale() throws Exception {
        Font inter;
        try (InputStream in = TextRenderingTest.class.getResourceAsStream(
                "/org/qainsights/jmeter/ai/fonts/Inter.ttf")) {
            inter = Font.createFont(Font.TRUETYPE_FONT, in).deriveFont(14f);
        }
        for (String text : new String[] {"iiiiiiiiiiiiiiii", "nnnnnnnnnnnn", "llllllllllllllll"}) {
            TextRendering.Line line = TextRendering.line(text, inter, Color.BLACK);
            assertTrue(line.paintsOutlines());
            for (double scale : new double[] {1.0, 1.25, 1.5, 2.0}) {
                double[] centers = inkCenters(render(line, scale, 240, Color.BLACK));
                assertEquals(text.length(), centers.length, text + " at " + scale);
                double min = Double.MAX_VALUE;
                double max = 0;
                for (int i = 1; i < centers.length; i++) {
                    double gap = centers[i] - centers[i - 1];
                    min = Math.min(min, gap);
                    max = Math.max(max, gap);
                }
                // Glyph images snapped to whole pixels differ by a full pixel (3 and 4 px at 100%).
                assertTrue(max - min < 0.4,
                        text + " at " + scale + "x: gaps from " + min + " to " + max + " px");
            }
        }
    }

    @Test
    void linesWithoutOutlinesFallBackToGlyphImages() throws Exception {
        assertTrue(TextRendering.line("HTTP Request", FONT, Color.BLACK).paintsOutlines());
        Font inter;
        try (InputStream in = TextRenderingTest.class.getResourceAsStream(
                "/org/qainsights/jmeter/ai/fonts/Inter.ttf")) {
            inter = Font.createFont(Font.TRUETYPE_FONT, in).deriveFont(14f);
        }
        // A bundled physical font has no glyph for this character, so there is no outline to fill.
        assertFalse(TextRendering.hasOutlines(inter, "Plan \u6F22"));
        assertTrue(TextRendering.hasOutlines(inter, "Plan A"));
        assertFalse(TextRendering.line("Plan \u6F22", inter, Color.BLACK).paintsOutlines());
        assertTrue(TextRendering.line("Plan A", inter, Color.BLACK).paintsOutlines());
    }

    @Test
    void mixedDirectionMatchesKeepTheirSeparatePieces() {
        String text = "abc \u05D0\u05D1\u05D2 xyz";
        TextRendering.Line line = TextRendering.line(text, FONT, Color.BLACK);
        // "bc " and the first Hebrew letter are one logical range but two places on screen.
        List<java.awt.geom.Rectangle2D> boxes = line.visualBoxes(1, 5);
        assertEquals(2, boxes.size(), boxes.toString());
        for (java.awt.geom.Rectangle2D unmatched : line.visualBoxes(5, 7)) {
            for (java.awt.geom.Rectangle2D box : boxes) {
                assertFalse(box.getMaxX() - 0.01 > unmatched.getX() && box.getX() < unmatched.getMaxX() - 0.01,
                        "match box " + box + " covers unmatched letters at " + unmatched);
            }
        }
    }

    @Test
    void emphasisColorStaysOnItsOwnLetters() {
        String text = "IIII IIII";
        BitSet emphasis = new BitSet();
        emphasis.set(5, 9);
        TextRendering.Line line = TextRendering.line(text, FONT, Color.BLACK, emphasis, FONT, Color.RED);
        BufferedImage image = render(line, 1.0, 120, null);
        double split = LEFT + line.layout().getLogicalHighlightShape(0, 5).getBounds2D().getMaxX();
        int redLeft = 0;
        int blackRight = 0;
        int redRight = 0;
        int blackLeft = 0;
        for (int x = 0; x < image.getWidth(); x++) {
            for (int y = 0; y < image.getHeight(); y++) {
                int rgb = image.getRGB(x, y);
                int r = (rgb >> 16) & 0xff;
                int g = (rgb >> 8) & 0xff;
                boolean red = r > 150 && g < 120;
                boolean black = r < 120 && g < 120;
                if (red && x < split) {
                    redLeft++;
                }
                if (red && x > split) {
                    redRight++;
                }
                if (black && x > split) {
                    blackRight++;
                }
                if (black && x < split) {
                    blackLeft++;
                }
            }
        }
        assertEquals(0, redLeft, "accent color leaked into plain letters");
        assertEquals(0, blackRight, "plain color leaked into emphasised letters");
        assertTrue(redRight > 0, "emphasised letters are painted in the accent color");
        assertTrue(blackLeft > 0, "plain letters are painted in the plain color");
    }

    @Test
    void trackedAddsTheUiLetterSpacingOnce() {
        Font tracked = TextRendering.tracked(FONT);
        assertEquals(TextRendering.UI_TRACKING, tracked.getAttributes().get(TextAttribute.TRACKING));
        assertSame(tracked, TextRendering.tracked(tracked));
        assertEquals(FONT.getSize2D(), tracked.getSize2D());
        assertNull(TextRendering.tracked(null));
        String text = "HTTP Request Defaults";
        assertEquals(TextRendering.width(text, FONT), TextRendering.width(text, tracked),
                "lines track every font, so a pre-tracked font measures the same");
    }

    @Test
    void linesAreTrackedButSwingPaintedStylesAreNot() {
        String text = "HTTP Request Defaults";
        TextLayout plain = new TextLayout(text, FONT, TextRendering.fontRenderContext());
        assertTrue(TextRendering.line(text, FONT, Color.BLACK).advance() > plain.getAdvance(),
                "self-painted lines get the UI letter spacing");
        for (Font font : new Font[] {UiTokens.title(FONT), UiTokens.heading(FONT), UiTokens.body(FONT),
                UiTokens.label(FONT), UiTokens.button(FONT), UiTokens.compactButton(FONT), UiTokens.caption(FONT)}) {
            // Swing places glyphs on whole pixels, where tracking rounds into uneven gaps, and pair
            // kerning moves the caret off the painted letters in text fields.
            assertNull(font.getAttributes().get(TextAttribute.TRACKING), font.toString());
            Object kerning = font.getAttributes().get(TextAttribute.KERNING);
            assertTrue(kerning == null || Integer.valueOf(0).equals(kerning), font.toString());
        }
    }

    private static final float LEFT = 4.3f;

    private static BufferedImage render(TextRendering.Line line, double scale, int width, Color background) {
        BufferedImage image = new BufferedImage((int) Math.ceil(width * scale), (int) Math.ceil(28 * scale),
                BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(background == null ? Color.WHITE : background == Color.BLACK ? Color.WHITE : background);
            g.fillRect(0, 0, image.getWidth(), image.getHeight());
            g.scale(scale, scale);
            line.draw(g, LEFT, 20f);
        } finally {
            g.dispose();
        }
        return image;
    }

    /** Horizontal ink centroid of each glyph (white background, dark text). */
    private static double[] inkCenters(BufferedImage image) {
        double[] column = new double[image.getWidth()];
        for (int x = 0; x < image.getWidth(); x++) {
            for (int y = 0; y < image.getHeight(); y++) {
                column[x] += 255 - (image.getRGB(x, y) & 0xff);
            }
        }
        List<Double> centers = new ArrayList<>();
        int x = 0;
        while (x < column.length) {
            while (x < column.length && column[x] < 1) {
                x++;
            }
            if (x >= column.length) {
                break;
            }
            double mass = 0;
            double moment = 0;
            while (x < column.length && column[x] >= 1) {
                mass += column[x];
                moment += column[x] * x;
                x++;
            }
            centers.add(moment / mass);
        }
        return centers.stream().mapToDouble(Double::doubleValue).toArray();
    }
}
