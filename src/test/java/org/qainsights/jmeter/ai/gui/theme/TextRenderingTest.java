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
    void kernedTurnsOnPairKerningOnce() {
        Font kerned = TextRendering.kerned(FONT);
        assertEquals(TextAttribute.KERNING_ON, kerned.getAttributes().get(TextAttribute.KERNING));
        assertSame(kerned, TextRendering.kerned(kerned));
        assertEquals(FONT.getSize2D(), kerned.getSize2D());
        assertNull(TextRendering.kerned(null));
    }

    @Test
    void headingsKernButBodyTextDoesNot() {
        assertEquals(TextAttribute.KERNING_ON, UiTokens.heading(FONT).getAttributes().get(TextAttribute.KERNING));
        // Swing text fields place the caret from unkerned widths, so body text stays unkerned.
        Object bodyKerning = UiTokens.body(FONT).getAttributes().get(TextAttribute.KERNING);
        assertTrue(bodyKerning == null || Integer.valueOf(0).equals(bodyKerning));
    }
}
