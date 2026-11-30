package org.qainsights.jmeter.ai.gui.composer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.intellisense.ElementMention;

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
}
