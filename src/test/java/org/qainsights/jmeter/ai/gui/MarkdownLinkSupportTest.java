package org.qainsights.jmeter.ai.gui;

import javax.swing.JTextPane;
import javax.swing.text.Element;
import javax.swing.text.StyledDocument;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarkdownLinkSupportTest {

    @Test
    void markdownRendererPreservesLinkUrlAttribute() throws Exception {
        JTextPane pane = new JTextPane();
        StyledDocument doc = pane.getStyledDocument();
        new MarkdownRenderer().process(doc, "Read [JMeter docs](https://jmeter.apache.org/) now.");

        String text = doc.getText(0, doc.getLength());
        int linkStart = text.indexOf("JMeter docs");
        assertTrue(linkStart >= 0, "Link label should be rendered");
        Element linkEl = doc.getCharacterElement(linkStart);
        assertEquals("https://jmeter.apache.org/",
                linkEl.getAttributes().getAttribute(MarkdownRenderer.LINK_URL_ATTRIBUTE));

        Element plainEl = doc.getCharacterElement(0);
        assertNull(plainEl.getAttributes().getAttribute(MarkdownRenderer.LINK_URL_ATTRIBUTE));
    }

    @Test
    void markdownRendererMakesBareAndBacktickedUrlsClickable() throws Exception {
        JTextPane pane = new JTextPane();
        StyledDocument doc = pane.getStyledDocument();
        new MarkdownRenderer().process(doc,
                "Visit https://example.com/ now or `https://jmeter.ai/`.");

        String text = doc.getText(0, doc.getLength());
        int bareStart = text.indexOf("https://example.com/");
        assertTrue(bareStart >= 0);
        assertEquals("https://example.com/",
                doc.getCharacterElement(bareStart).getAttributes().getAttribute(MarkdownRenderer.LINK_URL_ATTRIBUTE));

        int codeStart = text.indexOf("https://jmeter.ai/");
        assertTrue(codeStart >= 0);
        assertEquals("https://jmeter.ai/",
                doc.getCharacterElement(codeStart).getAttributes().getAttribute(MarkdownRenderer.LINK_URL_ATTRIBUTE));
    }

    @Test
    void webUrlValidationAllowsOnlyHttpAndHttps() {
        assertTrue(MarkdownLinkSupport.isWebUrl("https://jmeter.ai"));
        assertTrue(MarkdownLinkSupport.isWebUrl("http://localhost:8080"));
        assertFalse(MarkdownLinkSupport.isWebUrl("javascript:alert(1)"));
        assertFalse(MarkdownLinkSupport.isWebUrl("file:///etc/passwd"));
        assertFalse(MarkdownLinkSupport.isWebUrl(null));
    }

    @Test
    void supportsAgentMatchesCommandDispatcherForOllamaAndBedrock() {
        assertFalse(AiChatPanel.supportsAgent("ollama:llama3.1"));
        assertFalse(AiChatPanel.supportsAgent("bedrock:anthropic.claude-3"));
        assertFalse(AiChatPanel.supportsAgent(null));
        assertTrue(AiChatPanel.supportsAgent("openai:gpt-4o"));
        assertTrue(AiChatPanel.supportsAgent("claude-sonnet-4-6"));
    }
}
