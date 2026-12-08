package org.qainsights.jmeter.ai.service.session;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SessionTitleGeneratorTest {

    @Test
    void derivesCleanTitleFromFirstUserTurn() {
        List<ConversationSession.Turn> turns = List.of(
                new ConversationSession.Turn("assistant", "Welcome!", 1L),
                new ConversationSession.Turn("user", "  Build a checkout\n\tload   test  ", 2L),
                new ConversationSession.Turn("user", "Second follow-up prompt", 3L));
        assertEquals("Build a checkout load test", SessionTitleGenerator.fromTurns(turns));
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
        assertEquals("Create a distributed JMeter test plan with\u2026",
                SessionTitleGenerator.fromPrompt(longPrompt));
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
