package org.qainsights.jmeter.ai.service.session;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SessionTitleGeneratorTest {

    @Test
    void derivesCleanTitleFromFirstUserPrompt() {
        assertEquals("Build a checkout load test",
                SessionTitleGenerator.fromPrompt("  Build a checkout\n\tload   test  "));
    }

    @Test
    void stripsAttachmentMarkersAndMarkdownPrefixes() {
        assertEquals("Analyze slow checkout API",
                SessionTitleGenerator.fromPrompt("# Analyze slow checkout API [file:a1]"));
        assertEquals("Fix correlation error",
                SessionTitleGenerator.fromPrompt("- \"Fix correlation error\""));
    }

    @Test
    void truncatesLongPromptsAtWordBoundary() {
        String longPrompt = "Create a distributed JMeter test plan with ramp-up stages and assertions for checkout";
        String title = SessionTitleGenerator.fromPrompt(longPrompt);
        assertTrue(title.endsWith("\u2026"));
        assertTrue(title.length() <= SessionTitleGenerator.MAX_TITLE_LENGTH + 1);
        assertFalse(title.endsWith(" \u2026"));
    }

    @Test
    void fallsBackToAttachmentNameWhenPromptOnlyHasMarker() {
        ConversationSession session = new ConversationSession("s1", 100L, "",
                List.of(new ConversationSession.Turn("user", "[file:f1]", 1L)),
                List.of(new ConversationSession.AttachmentSnapshot("f1", "checkout-results.jtl", "smart", "x")));
        assertEquals("checkout-results.jtl", SessionTitleGenerator.fromSession(session));
    }

    @Test
    void fallsBackToDefaultTitleWhenEmpty() {
        assertEquals(SessionTitleGenerator.DEFAULT_TITLE, SessionTitleGenerator.fromSession(null));
        ConversationSession empty = new ConversationSession("s1", 100L, "", List.of(), List.of());
        assertEquals(SessionTitleGenerator.DEFAULT_TITLE, SessionTitleGenerator.fromSession(empty));
    }
}
