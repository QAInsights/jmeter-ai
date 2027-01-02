package org.qainsights.jmeter.ai.gui.composer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Font;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javax.accessibility.AccessibleContext;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JFrame;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.text.DefaultStyledDocument;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.intellisense.ElementMention;
import org.qainsights.jmeter.ai.utils.Constants;

class RichComposerPaneTest {

    @Test
    void pastedGitHubLinkBecomesOneTokenAndSerializesBackToUrl() throws Exception {
        onEdt(() -> {
            String url = "https://github.com/QAInsights/jmeter-ai/issues/286";
            RichComposerPane pane = new RichComposerPane(4, 20);

            pane.setText("Compare " + url + " with ours");
            assertEquals(1, pane.tokenCount());
            assertEquals("jmeter-ai #286", pane.tokens().get(0).label());
            assertFalse(pane.getText().contains(url));
            assertEquals("Compare " + url + " with ours", pane.serializedText());
        });
    }

    @Test
    void pastedGitLabLinkPreservesTrailingSentencePunctuation() throws Exception {
        onEdt(() -> {
            String url = "https://gitlab.com/performance/platform-tests/-/merge_requests/42";
            RichComposerPane pane = new RichComposerPane(4, 20);

            pane.setText("Review " + url + ".");
            assertEquals(1, pane.tokenCount());
            assertEquals("platform-tests !42", pane.tokens().get(0).label());
            assertEquals("Review " + url + ".", pane.serializedText());
            assertTrue(pane.getText().endsWith("."));
        });
    }

    @Test
    void elementMentionBecomesOneTokenAndSerializesStructuredContext() throws Exception {
        onEdt(() -> {
            RichComposerPane pane = new RichComposerPane(4, 20);
            pane.setText("Increase throughput for @lo");
            pane.setCaretPosition(pane.getDocument().getLength());

            pane.insertElementMention(
                    new ElementMention("Login API", "HTTP Request", "Test Plan / Smoke Thread Group"),
                    pane.getCaretPosition());

            assertEquals(1, pane.tokenCount());
            assertEquals("Login API", pane.tokens().get(0).label());
            assertEquals(
                    "Increase throughput for @[Login API | HTTP Request | Test Plan / Smoke Thread Group] ",
                    pane.serializedText());
            assertEquals("Increase throughput for @Login API ", pane.displayText());
        });
    }

    @Test
    void deletingOneObjectCharacterRemovesTheWholeLinkToken() throws Exception {
        onEdt(() -> {
            String url = "https://github.com/QAInsights/jmeter-ai";
            RichComposerPane pane = new RichComposerPane(4, 20);
            pane.setText(url);
            int objectIndex = pane.getText().indexOf('\uFFFC');
            assertTrue(objectIndex >= 0, "embedded token should occupy one object character");
            pane.getDocument().remove(objectIndex, 1);

            assertEquals(0, pane.tokenCount());
            assertEquals("", pane.serializedText());
        });
    }

    @Test
    void mentionPillWrapsWithPreviousWordButSerializesPlainSpaces() throws Exception {
        onEdt(() -> {
            RichComposerPane pane = new RichComposerPane(4, 20);
            pane.setText("compare for @lo");
            pane.setCaretPosition(pane.getDocument().getLength());

            pane.insertElementMention(
                    new ElementMention("Login API", "HTTP Request", "Test Plan"),
                    pane.getCaretPosition());

            int objectIndex = pane.getText().lastIndexOf('\uFFFC');
            assertEquals('\u00A0', pane.getText().charAt(objectIndex - 1));
            assertEquals(
                    "compare for @[Login API | HTTP Request | Test Plan] ",
                    pane.serializedText());
            assertEquals("compare for @Login API ", pane.displayText());
        });
    }


    @Test
    void narrowLayoutKeepsMentionOnSameLineAsPreviousWord() throws Exception {
        onEdt(() -> {
            RichComposerPane pane = new RichComposerPane(4, 20);
            pane.setFont(new Font(Font.DIALOG, Font.PLAIN, 14));
            pane.setText("Compare https://github.com/QAInsights/jmeter-ai/issues/286 and "
                    + "https://gitlab.com/performance/platform-tests/-/merge_requests/42 for @lo");
            pane.setCaretPosition(pane.getDocument().getLength());
            pane.insertElementMention(
                    new ElementMention("Login API", "HTTP Request", "Test Plan"),
                    pane.getCaretPosition());

            pane.setSize(400, 200);
            pane.validate();
            pane.getUI().getRootView(pane).setSize(400, 200);
            int forIndex = pane.getText().indexOf("for");
            int objectIndex = pane.getText().lastIndexOf('\uFFFC');
            Rectangle2D forBounds = pane.modelToView2D(forIndex);
            Rectangle2D pillBounds = pane.modelToView2D(objectIndex);

            assertEquals(forBounds.getY(), pillBounds.getY(), 0.1);
        });
    }

    @Test
    void acceptingSuggestionBeforeAPillDoesNotConsumeThatPill() throws Exception {
        onEdt(() -> {
            RichComposerPane pane = new RichComposerPane(4, 20);
            pane.setText("target @lo");
            pane.setCaretPosition(pane.getDocument().getLength());
            pane.insertElementMention(
                    new ElementMention("Login API", "HTTP Request", "Test Plan"),
                    pane.getCaretPosition());

            int objectIndex = pane.getText().lastIndexOf('\uFFFC');
            int glueSpaceIndex = objectIndex - 1;
            pane.getDocument().insertString(glueSpaceIndex, " @an", null);
            int caret = glueSpaceIndex + " @an".length();
            pane.replaceActiveToken(caret, "@analyze", true);

            assertEquals(1, pane.tokenCount());
            assertEquals("Login API", pane.tokens().get(0).label());
            assertTrue(pane.serializedText().contains("@[Login API | HTTP Request | Test Plan]"));
        });
    }

    @Test
    void pastedNonBreakingSpacesWithoutPillsArePreserved() throws Exception {
        onEdt(() -> {
            RichComposerPane pane = new RichComposerPane(4, 20);
            String pasted = "alpha\u00A0beta";

            pane.setText(pasted);

            assertEquals(pasted, pane.serializedText());
            assertEquals(pasted, pane.displayText());
        });
    }

    @Test
    void longContentPreferredHeightExceedsViewportHeightSoScrollPaneCanScroll() throws Exception {
        onEdt(() -> {
            RichComposerPane pane = new RichComposerPane(4, 20);
            int emptyHeight = pane.getPreferredSize().height;

            pane.setText("one\ntwo\nthree\nfour\nfive\nsix\nseven\neight");

            assertTrue(pane.getPreferredSize().height > emptyHeight);
        });
    }

    @Test
    void compactComposerStartsSmallAndCanGrowBeforeScrolling() throws Exception {
        onEdt(() -> {
            RichComposerPane compact = new RichComposerPane(1, 6, 20);
            RichComposerPane fixed = new RichComposerPane(4, 20);
            int emptyHeight = compact.getPreferredSize().height;

            assertTrue(emptyHeight < fixed.getPreferredSize().height);
            assertTrue(compact.preferredViewportHeight() > emptyHeight);

            compact.setText("one\ntwo\nthree\nfour\nfive");
            assertTrue(compact.getPreferredSize().height > emptyHeight);
        });
    }

    @Test
    void contentGrowthNotifiesComposerResizeListener() throws Exception {
        onEdt(() -> {
            RichComposerPane pane = new RichComposerPane(1, 6, 20);
            java.util.concurrent.atomic.AtomicInteger notifications = new java.util.concurrent.atomic.AtomicInteger();
            pane.setContentResizeListener(notifications::incrementAndGet);

            pane.replaceSelection("one\ntwo");

            assertTrue(notifications.get() > 0);
        });
    }

    @Test
    void exactTypedElementAutoTokenizesAfterWhitespace() throws Exception {
        RichComposerPane pane = new RichComposerPane(4, 20);
        ElementMention mention = new ElementMention("Login API", "HTTP Request", "Test Plan");
        onEdt(() -> {
            pane.setExactMentionResolver(typed -> typed.equals("Login API")
                    ? java.util.Optional.of(mention)
                    : java.util.Optional.empty());
            pane.setText("Check @Login API");
            pane.setCaretPosition(pane.getDocument().getLength());
            pane.replaceSelection(" ");
        });

        onEdt(() -> {
            assertEquals(1, pane.tokenCount());
            assertEquals("Check @[Login API | HTTP Request | Test Plan] ", pane.serializedText());
        });
    }

    @Test
    void undoingAnAutomaticMentionRestoresIntactDraftWithoutRetokenizingIt() throws Exception {
        RichComposerPane pane = new RichComposerPane(4, 20);
        ElementMention mention = new ElementMention("Login API", "HTTP Request", "Test Plan");
        onEdt(() -> {
            pane.setExactMentionResolver(name -> name.equals(mention.name())
                    ? Optional.of(mention) : Optional.empty());
            pane.setText("Check @Login API");
            pane.setCaretPosition(pane.getDocument().getLength());
            pane.replaceSelection(" ");
        });
        onEdt(() -> {
            assertEquals(1, pane.tokenCount());
            historyAction(pane, Constants.UNDO_KEY_STROKE).actionPerformed(null);
            assertEquals(0, pane.tokenCount());
            assertEquals("Check @Login API ", pane.serializedText());
        });
        onEdt(() -> {
            assertEquals(0, pane.tokenCount());
            historyAction(pane, Constants.REDO_KEY_STROKE).actionPerformed(null);
            assertEquals("Check @[Login API | HTTP Request | Test Plan] ", pane.serializedText());
            assertEquals(1, pane.tokenCount());
        });
    }

    @Test
    void replacingTheDocumentDropsOldHistoryAndRespectsDisabledPlanActions() throws Exception {
        onEdt(() -> {
            RichComposerPane pane = new RichComposerPane(4, 20);
            Action disabled = new AbstractAction() {
                @Override
                public void actionPerformed(java.awt.event.ActionEvent event) {
                    throw new AssertionError("Disabled plan action ran");
                }
            };
            disabled.setEnabled(false);
            pane.setUndoRedoFallbacks(disabled, disabled);
            pane.setText("old draft");
            assertTrue(historyAction(pane, Constants.UNDO_KEY_STROKE).isEnabled());

            pane.setDocument(new DefaultStyledDocument());
            assertFalse(historyAction(pane, Constants.UNDO_KEY_STROKE).isEnabled());
            assertFalse(historyAction(pane, Constants.REDO_KEY_STROKE).isEnabled());
            pane.replaceSelection("new draft");
            assertTrue(historyAction(pane, Constants.UNDO_KEY_STROKE).isEnabled());
            historyAction(pane, Constants.UNDO_KEY_STROKE).actionPerformed(null);
            assertEquals("", pane.serializedText());
        });
    }

    private static Action historyAction(RichComposerPane pane, KeyStroke key) {
        return pane.getActionMap().get(pane.getInputMap().get(key));
    }

    private static void onEdt(ThrowingRunnable runnable) throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                runnable.run();
            } catch (Throwable t) {
                failure.set(t);
            }
        });
        if (failure.get() instanceof AssertionError assertionError) {
            throw assertionError;
        }
        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    @Test
    void tabOrRightArrowTurnsTheSuggestionIntoEditableTextWithoutInsertingATab() {
        for (int key : new int[] {java.awt.event.KeyEvent.VK_TAB, java.awt.event.KeyEvent.VK_RIGHT}) {
            RichComposerPane pane = new RichComposerPane(3, 6, 20);
            pane.setSuggestion(" Run it with 5 users ");
            press(pane, key);
            pane.processKeyEvent(new java.awt.event.KeyEvent(pane, java.awt.event.KeyEvent.KEY_TYPED, 0, 0,
                    java.awt.event.KeyEvent.VK_UNDEFINED, '\t'));
            assertEquals("Run it with 5 users", pane.getText());
            assertEquals(pane.getDocument().getLength(), pane.getCaretPosition());
            assertEquals("", pane.getSuggestion());
        }
    }

    @Test
    void screenReadersHearWhatTheChatIsDoing() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            RichComposerPane pane = new RichComposerPane(3, 6, 20);
            pane.setSuggestion("Run it");
            JFrame frame = new JFrame();
            try {
                frame.add(pane);
                frame.pack();
                frame.setVisible(true);
                String offer = "Suggested message: Run it. Press Tab to use it.";
                assertEquals(offer, pane.getAccessibleContext().getAccessibleDescription());
                List<Object> heard = new ArrayList<>();
                pane.getAccessibleContext().addPropertyChangeListener(event -> {
                    if (AccessibleContext.ACCESSIBLE_DESCRIPTION_PROPERTY.equals(event.getPropertyName())) {
                        heard.add(event.getNewValue());
                    }
                });

                pane.setStatus("Feather Wand has finished.");
                pane.setStatus("Feather Wand has finished.");
                pane.setSuggestion(null);
                pane.setStatus(null);

                assertEquals(List.of("Feather Wand has finished. " + offer, "Feather Wand has finished.", ""), heard);
            } finally {
                frame.dispose();
            }
        });
    }

    @Test
    void consumedShiftSpaceDoesNotLeaveASpaceAfterTheReply() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            RichComposerPane pane = new RichComposerPane(3, 6, 20);
            pane.setText("Draft");
            pane.addKeyListener(new java.awt.event.KeyAdapter() {
                @Override
                public void keyPressed(java.awt.event.KeyEvent event) {
                    event.consume();
                    pane.setText("Draft\nNo.");
                }
            });
            pane.processKeyEvent(new java.awt.event.KeyEvent(pane, java.awt.event.KeyEvent.KEY_PRESSED, 0,
                    java.awt.event.KeyEvent.SHIFT_DOWN_MASK, java.awt.event.KeyEvent.VK_SPACE, ' '));
            pane.processKeyEvent(new java.awt.event.KeyEvent(pane, java.awt.event.KeyEvent.KEY_TYPED, 0,
                    java.awt.event.KeyEvent.SHIFT_DOWN_MASK, java.awt.event.KeyEvent.VK_UNDEFINED, ' '));
            assertEquals("Draft\nNo.", pane.getText());
            pane.setCaretPosition(pane.getDocument().getLength());
            pane.processKeyEvent(new java.awt.event.KeyEvent(pane, java.awt.event.KeyEvent.KEY_TYPED, 0, 0,
                    java.awt.event.KeyEvent.VK_UNDEFINED, ' '));
            assertEquals("Draft\nNo. ", pane.getText());
        });
    }

    @Test
    void suggestionIsIgnoredOnceTextIsTypedAndEscapeDismissesIt() {
        RichComposerPane pane = new RichComposerPane(3, 6, 20);
        pane.setSuggestion("Run it");
        pane.setText("my own");
        pane.setCaretPosition(0);
        press(pane, java.awt.event.KeyEvent.VK_RIGHT);
        assertEquals("my own", pane.getText());
        assertEquals("", pane.getSuggestion(), "typing or loading other text drops the suggestion for good");
        pane.setText("");
        assertEquals("", pane.getSuggestion());

        pane.setSuggestion("Run it");
        press(pane, java.awt.event.KeyEvent.VK_ESCAPE);
        assertEquals("", pane.getSuggestion());
        assertEquals("", pane.getText());

        pane.setSuggestion("Run it");
        pane.setEnabled(false);
        press(pane, java.awt.event.KeyEvent.VK_TAB);
        assertEquals("", pane.getText());
    }

    @Test
    void longSuggestionWrapsToTheRowsAvailableAndEndsWithAnEllipsis() {
        RichComposerPane pane = new RichComposerPane(3, 6, 20);
        java.awt.FontMetrics metrics = pane.getFontMetrics(pane.getFont());
        int width = metrics.stringWidth("Run the plan with five");
        java.util.List<String> lines = RichComposerPane.wrap(
                "Run the plan with five users and then show me every failed sample with its response body",
                metrics, width, width - 40, 3);
        assertEquals(3, lines.size());
        assertTrue(lines.get(2).endsWith("\u2026"));
        lines.forEach(line -> assertTrue(metrics.stringWidth(line) <= width, line));
        assertEquals(java.util.List.of("Run it"), RichComposerPane.wrap("Run it", metrics, width, width - 40, 3));
    }

    private static void press(RichComposerPane pane, int key) {
        pane.processKeyEvent(new java.awt.event.KeyEvent(pane, java.awt.event.KeyEvent.KEY_PRESSED, 0, 0, key,
                java.awt.event.KeyEvent.CHAR_UNDEFINED));
    }
}
