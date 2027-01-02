package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.KeyboardFocusManager;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.service.attach.AttachmentMarkerParser;
import org.qainsights.jmeter.ai.service.skills.SkillLibrary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SelectionQuoteLayerTest {

    private final List<String> quoted = new ArrayList<>();
    private final AtomicBoolean composerEnabled = new AtomicBoolean(true);
    private TranscriptView transcript;
    private TranscriptScrollContainer container;

    @Test
    void quoteAppendixPrefixesEveryLineAndKeepsTheDraft() {
        assertEquals("> one\n\n", SelectionQuoteLayer.quoteAppendix("", "one"));
        assertEquals("> one\n>\n>   two\n\n", SelectionQuoteLayer.quoteAppendix("", "\r\n\none\r\n\r\n  two  \n\n"));
        assertEquals("\n\n> one\n\n", SelectionQuoteLayer.quoteAppendix("Draft", "one"));
        assertEquals("\n> one\n\n", SelectionQuoteLayer.quoteAppendix("Draft\n", "one"));
        assertEquals("> two\n\n", SelectionQuoteLayer.quoteAppendix("> one\n\n", "two"));
    }

    @Test
    void quoteAppendixSurvivesThousandsOfLeadingBlankLines() {
        assertEquals("> word\n\n", SelectionQuoteLayer.quoteAppendix("", " \n".repeat(20_000) + "word"));
    }

    @Test
    void quotedTextCannotAttachFilesOrInvokeSkills() {
        String quote = SelectionQuoteLayer.quoteAppendix("",
                "see [file:f1], @skill:oauth2 and @@skill:jwt");

        assertEquals("> see (file:f1), skill:oauth2 and skill:jwt\n\n", quote);
        assertFalse(AttachmentMarkerParser.hasMarkers(quote));
        assertTrue(SkillLibrary.extractExplicitMentions(quote).isEmpty());
    }

    @Test
    void anOfferedButtonLeavesWhenTheComposerStopsTakingText() throws Exception {
        mountChat("Check the assertions.");
        select(body(), "assertions");
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(button().isVisible());

            composerEnabled.set(false);
            container.quoteLayer().availabilityChanged();

            assertFalse(button().isVisible());
        });
        unmount();
    }

    @Test
    void theShortcutQuotesTheSelectionWithoutTheMouse() throws Exception {
        mountChat("Lower the think time.");
        JTextPane body = body();
        SwingUtilities.invokeAndWait(() -> {
            body.select(10, 20);
            KeyEvent press = press(body, SelectionQuoteLayer.QUOTE_KEY);

            assertEquals(List.of("think time"), quoted);
            assertTrue(press.isConsumed());
            assertEquals(body.getSelectionStart(), body.getSelectionEnd());
        });
        unmount();
    }

    @Test
    void theShortcutDoesNothingWhileTheComposerCannotTakeText() throws Exception {
        mountChat("Lower the think time.");
        JTextPane body = body();
        composerEnabled.set(false);
        SwingUtilities.invokeAndWait(() -> {
            body.select(10, 20);

            assertFalse(press(body, SelectionQuoteLayer.QUOTE_KEY).isConsumed());
            assertTrue(quoted.isEmpty());
        });
        unmount();
    }

    @Test
    void selectingMessageTextOffersAButtonThatQuotesIt() throws Exception {
        mountChat("Raise the ramp-up period before adding threads.");
        JTextPane body = body();
        select(body, "ramp-up period");
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(button().isVisible());
            assertEquals(SelectionQuoteLayer.LABEL, button().getText());

            button().doClick(0);

            assertEquals(List.of("ramp-up period"), quoted);
            assertFalse(button().isVisible());
            assertEquals(body.getSelectionStart(), body.getSelectionEnd());
        });
        unmount();
    }

    @Test
    void theButtonLeavesWhenTheSelectionDoesOrTheMessageIsCleared() throws Exception {
        mountChat("Add a constant throughput timer.");
        JTextPane body = body();
        select(body, "constant");
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(button().isVisible());
            body.setCaretPosition(0);
            assertFalse(button().isVisible());
        });
        select(body, "timer");
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(button().isVisible());
            transcript.clearTranscript();
            assertFalse(button().isVisible());
        });
        unmount();
    }

    @Test
    void noButtonWhileTheComposerCannotTakeTextOrForEditableFields() throws Exception {
        mountChat("Check the assertions.");
        composerEnabled.set(false);
        select(body(), "assertions");
        SwingUtilities.invokeAndWait(() -> assertFalse(button().isVisible()));

        composerEnabled.set(true);
        JTextField field = new JTextField("typed answer");
        SwingUtilities.invokeAndWait(() -> transcript.add(field, 0));
        select(field, "typed");
        SwingUtilities.invokeAndWait(() -> assertFalse(button().isVisible()));
        unmount();
    }

    @Test
    void selectionsAcrossCodeBlocksAndTablesIncludeTheirText() throws Exception {
        mountChat("Before\n\n```groovy\nlog.info(\"hi\")\n```\n\n| Metric | p95 |\n| --- | --- |\n| Login | 420 |\n\nAfter");
        JTextPane body = body();
        SwingUtilities.invokeAndWait(() -> {
            body.selectAll();
            String text = SelectionQuoteLayer.selectedText(body);

            assertTrue(text.startsWith("Before"), text);
            assertTrue(text.contains("log.info(\"hi\")"), text);
            assertTrue(text.contains("Metric | p95\nLogin | 420"), text);
            assertTrue(text.endsWith("After"), text);
            assertFalse(text.contains("Copy"), text);
        });
        unmount();
    }

    private static KeyEvent press(Component target, KeyStroke key) {
        KeyEvent event = new KeyEvent(target, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                key.getModifiers(), key.getKeyCode(), KeyEvent.CHAR_UNDEFINED);
        KeyboardFocusManager.getCurrentKeyboardFocusManager().redispatchEvent(target, event);
        return event;
    }

    private void mountChat(String reply) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            transcript = new TranscriptView(new Font(Font.DIALOG, Font.PLAIN, 14));
            transcript.addAssistantMessage(reply);
            container = new TranscriptScrollContainer(new JScrollPane(transcript));
            container.quoteLayer().setHandler(quoted::add, composerEnabled::get);
            container.setSize(500, 400);
            container.addNotify();
            layoutTree(container);
        });
    }

    private void unmount() throws Exception {
        SwingUtilities.invokeAndWait(container::removeNotify);
    }

    private static void layoutTree(Component component) {
        if (component instanceof Container parent) {
            parent.doLayout();
            for (Component child : parent.getComponents()) {
                layoutTree(child);
            }
        }
    }

    private JTextPane body() {
        MessageCard card = transcript.getCard(0);
        return (JTextPane) ((BorderLayout) card.getLayout()).getLayoutComponent(BorderLayout.CENTER);
    }

    private QuietButton button() {
        return container.quoteLayer().button();
    }

    /** Selects the word and releases the mouse over it, then lets the queued offer run. */
    private void select(JTextComponent component, String word) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            int start = component.getText().replace("\r", "").indexOf(word);
            component.select(start, start + word.length());
            component.dispatchEvent(new MouseEvent(component, MouseEvent.MOUSE_RELEASED,
                    System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, 5, 5, 5, 5, 1, false,
                    MouseEvent.BUTTON1));
        });
        SwingUtilities.invokeAndWait(() -> { });
    }
}
