package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.Test;

import javax.swing.JPanel;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Font;
import java.awt.geom.Rectangle2D;
import javax.swing.text.DefaultStyledDocument;
import javax.swing.text.Element;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end tests for table and `<br>` handling in {@link MarkdownRenderer}:
 * a markdown table renders as a grid (not literal pipes) and HTML breaks
 * become newlines.
 */
class MarkdownRendererTableTest {

    @Test
    void enhancedChatUsesWorkspaceBodyAndEditorFonts() throws Exception {
        Font body = new Font(Font.SANS_SERIF, Font.PLAIN, 17);
        Font editor = new Font(Font.MONOSPACED, Font.PLAIN, 19);
        Object previousBody = UIManager.put("FeatherWand.interfaceFont", body);
        Object previousEditor = UIManager.put("FeatherWand.editorFont", editor);
        try {
            StyledDocument doc = render("Send `GET`");
            var prose = doc.getCharacterElement(0).getAttributes();
            var code = doc.getCharacterElement(5).getAttributes();
            assertEquals(body.getFamily(), StyleConstants.getFontFamily(prose));
            assertEquals(body.getSize(), StyleConstants.getFontSize(prose));
            assertEquals(editor.getFamily(), StyleConstants.getFontFamily(code));
            assertEquals(editor.getSize(), StyleConstants.getFontSize(code));
        } finally {
            UIManager.put("FeatherWand.interfaceFont", previousBody);
            UIManager.put("FeatherWand.editorFont", previousEditor);
        }
    }

    @Test
    void keepsInlineCodeWithinEmphasisAndLeavesUnmatchedStarsLiteral() throws Exception {
        StyledDocument doc = render("*before `code` after*\n\n2 ** 3\n\n  -   item");
        String rendered = doc.getText(0, doc.getLength());
        assertTrue(rendered.contains("before code after\n"), rendered);
        assertTrue(rendered.contains("2 ** 3"), rendered);
        assertTrue(rendered.contains("\u00A0\u00A0\u2022\u00A0item"), rendered);
        assertTrue(StyleConstants.isItalic(doc.getCharacterElement(rendered.indexOf("after")).getAttributes()));
    }

    private static StyledDocument render(String markdown) throws Exception {
        StyledDocument doc = new DefaultStyledDocument();
        new MarkdownRenderer().process(doc, markdown);
        return doc;
    }

    private static int gridCount(StyledDocument doc) {
        int count = 0;
        for (int offset = 0; offset < doc.getLength(); offset++) {
            Element leaf = doc.getCharacterElement(offset);
            java.awt.Component component = StyleConstants.getComponent(leaf.getAttributes());
            if (component instanceof javax.swing.JScrollPane scrollPane) {
                component = scrollPane.getViewport().getView();
            }
            if (component instanceof JPanel && ((JPanel) component).getLayout() instanceof java.awt.GridLayout) {
                count++;
            }
        }
        return count;
    }

    @Test
    void keepsASpaceWhereBoldMeetsRegularText() throws Exception {
        StyledDocument doc = render("**The server accepted every rating.** Each got response code **201 Created**. A 201.");
        String text = doc.getText(0, doc.getLength());
        assertTrue(text.contains("rating. Each"), text);
        assertTrue(text.contains("code 201"), text);
        assertTrue(text.contains("Created. A"), text);
        assertTrue(text.contains("accepted every"), text);
        assertFalse(text.contains("accepted\u00A0every"), text);
    }

    @Test
    void keepsASpaceAroundItalicAndCode() throws Exception {
        StyledDocument doc = render("before *italic* after and `code` next");
        String text = doc.getText(0, doc.getLength());
        assertTrue(text.contains("before italic after and code next"), text);
    }

    @Test
    void styledBoundarySpacesAdvanceTheLayout() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                assertSpaceHasWidth("**rating.** Each");  // leading space in the plain run
                assertSpaceHasWidth("**rating. **Each");  // trailing space in the bold run
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        });
    }

    private static void assertSpaceHasWidth(String markdown) throws Exception {
        JTextPane pane = new JTextPane();
        pane.setSize(400, 100);
        new MarkdownRenderer().process(pane.getStyledDocument(), markdown);
        String text = pane.getStyledDocument().getText(0, pane.getStyledDocument().getLength());
        int space = text.indexOf(" Each");
        assertTrue(space >= 0, text);
        Rectangle2D before = pane.modelToView2D(space);
        Rectangle2D after = pane.modelToView2D(space + 1);
        assertTrue(after.getX() > before.getX(),
                markdown + " gives its boundary space no width: " + before + " -> " + after);
    }

    @Test
    void markdownTableRendersAsGrid() throws Exception {
        StyledDocument doc = render("Intro line\n"
                + "| Level | Logger | Impact |\n"
                + "| --- | --- | --- |\n"
                + "| ERROR | GoogleAiService | models won't load |\n"
                + "| WARN | Plugin | missing from plan |\n"
                + "Trailing line");

        assertEquals(1, gridCount(doc));
        String text = doc.getText(0, doc.getLength());
        assertFalse(text.contains("| Level |"), "pipes must not leak into the rendered text");
        assertTrue(text.contains("Intro line"));
        assertTrue(text.contains("Trailing line"));
    }

    @Test
    void nonTablePipesAreLeftAlone() throws Exception {
        StyledDocument doc = render("use a | b like this\nnext line");
        assertEquals(0, gridCount(doc));
        assertTrue(doc.getText(0, doc.getLength()).contains("use a | b like this"));
    }

    @Test
    void htmlBreaksBecomeNewlines() throws Exception {
        StyledDocument doc = render("first<br>second<br/>third<br />fourth");
        String text = doc.getText(0, doc.getLength());
        assertFalse(text.contains("<br"));
        assertTrue(text.contains("first\nsecond"));
    }

    @Test
    void tableAtDocumentEnd() throws Exception {
        StyledDocument doc = render("| a | b |\n|---|---|\n| 1 | 2 |");
        assertEquals(1, gridCount(doc));
    }

    @Test
    void htmlBreakInsideInlineCodeSurvives() throws Exception {
        StyledDocument doc = render("use `<br>` for breaks<br>next line");
        String text = doc.getText(0, doc.getLength());
        assertTrue(text.contains("<br>"), "the inline-code <br> must stay literal");
        assertTrue(text.contains("\nnext line"), "the prose <br> must become a newline");
    }

    @Test
    void replaceHtmlBreaksOutsideCodeRules() {
        assertEquals("a\nb", MarkdownRenderer.replaceHtmlBreaksOutsideCode("a<br>b"));
        assertEquals("x `<br/>` y", MarkdownRenderer.replaceHtmlBreaksOutsideCode("x `<br/>` y"));
        assertEquals("`code` \n after", MarkdownRenderer.replaceHtmlBreaksOutsideCode("`code` <br> after"));
    }
}
