package org.qainsights.jmeter.ai.gui.composer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.event.MouseEvent;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.intellisense.ElementMention;

class TokenPillTest {

    @Test
    void alignmentYMatchesTextBaselineInsteadOfCenter() {
        ComposerToken token = LinkTokenFactory.tokenFor(
                "https://github.com/QAInsights/jmeter-ai/issues/286");
        TokenPill pill = new TokenPill(token, new Font(Font.DIALOG, Font.PLAIN, 13));

        Dimension size = pill.getPreferredSize();
        float expected = (float) pill.getBaseline(size.width, size.height) / (float) size.height;

        assertEquals(expected, pill.getAlignmentY(), 0.001f);
        assertTrue(pill.getAlignmentY() > 0.6f, "pill should align to text baseline, not vertical center");
    }

    @Test
    void linkTooltipDisplaysStructuredDetailsAndEscapesHtml() {
        ComposerToken token = ComposerToken.link(
                "https://github.com/QAInsights/jmeter-ai/pull/286?q=<b>x</b>",
                "jmeter-ai #286",
                "GitHub",
                "GitHub Pull Request · QAInsights/jmeter-ai #286\n"
                        + "https://github.com/QAInsights/jmeter-ai/pull/286?q=<b>x</b>\n"
                        + "Click to open in browser");
        TokenPill pill = new TokenPill(token, new Font(Font.DIALOG, Font.PLAIN, 13));

        String tooltip = pill.getToolTipText();
        assertNotNull(tooltip);
        assertTrue(tooltip.startsWith("<html><b>GitHub Pull Request"));
        assertTrue(tooltip.contains("&lt;b&gt;x&lt;/b&gt;"));
        assertTrue(tooltip.contains("Click to open in browser"));
        assertEquals(Cursor.HAND_CURSOR, pill.getCursor().getType());
    }

    @Test
    void customTooltipIsAssociatedWithSourcePill() {
        ComposerToken token = LinkTokenFactory.tokenFor(
                "https://github.com/QAInsights/jmeter-ai/issues/286");
        TokenPill pill = new TokenPill(token, new Font(Font.DIALOG, Font.PLAIN, 13));

        javax.swing.JToolTip tooltip = pill.createToolTip();

        assertEquals(pill, tooltip.getComponent());
        assertTrue(tooltip.isOpaque(), "tooltip details must not composite over draft text");
    }

    @Test
    void leftClickInvokesCallbackAndRightClickDoesNot() {
        ElementMention mention = new ElementMention("Login API", "HTTP Request", "Test Plan");
        ComposerToken token = ComposerToken.element(mention);
        AtomicReference<ComposerToken> clicked = new AtomicReference<>();
        TokenPill pill = new TokenPill(token, new Font(Font.DIALOG, Font.PLAIN, 13), clicked::set);

        pill.dispatchEvent(new MouseEvent(
                pill, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(),
                0, 5, 5, 1, false, MouseEvent.BUTTON3));
        assertNull(clicked.get());

        pill.dispatchEvent(new MouseEvent(
                pill, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(),
                0, 5, 5, 1, false, MouseEvent.BUTTON1));
        assertEquals(token, clicked.get());
        assertEquals(mention, clicked.get().element());
    }
}
