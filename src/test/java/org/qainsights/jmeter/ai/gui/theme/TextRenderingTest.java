package org.qainsights.jmeter.ai.gui.theme;

import java.awt.Color;
import java.awt.Font;
import java.awt.RenderingHints;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.util.BitSet;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
        TextLayout layout = TextRendering.layout(text, FONT, Color.BLACK,
                emphasis, FONT.deriveFont(Font.BOLD), Color.BLUE);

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
    void widthMatchesThePaintedLayout() {
        String text = "HTTP Cookie Manager";
        TextLayout layout = TextRendering.layout(text, FONT, Color.BLACK);
        assertEquals((int) Math.ceil(layout.getAdvance()), TextRendering.width(text, FONT));
        assertNull(TextRendering.layout("", FONT, Color.BLACK));
        assertEquals(0, TextRendering.width("", FONT));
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
                "layouts track every font, so a pre-tracked font measures the same");
    }

    @Test
    void layoutsAreTrackedButSwingPaintedStylesAreNot() {
        String text = "HTTP Request Defaults";
        TextLayout plain = new TextLayout(text, FONT, TextRendering.fontRenderContext());
        assertTrue(TextRendering.layout(text, FONT, Color.BLACK).getAdvance() > plain.getAdvance(),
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
}
