package org.qainsights.jmeter.ai.agent;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentReviewModeTest {
    @Test
    void migratesLegacyOptOutOnlyWhenNewKeyIsAbsent() {
        assertEquals(AgentReviewMode.REVIEW, AgentReviewMode.resolve(null, null));
        assertEquals(AgentReviewMode.REVIEW, AgentReviewMode.resolve(null, "true"));
        assertEquals(AgentReviewMode.FULL_AUTO, AgentReviewMode.resolve(null, "false"));
        assertEquals(AgentReviewMode.REVIEW, AgentReviewMode.resolve("review", "false"));
        assertEquals(AgentReviewMode.REVIEW, AgentReviewMode.resolve("invalid", "false"));
    }

    @Test
    void onlyFullAutoDisablesTheLegacyConfirmationGate() {
        assertTrue(AgentReviewMode.resolve("review", null).confirmsDestructive());
        assertTrue(AgentReviewMode.resolve("auto-edits", null).confirmsDestructive());
        assertFalse(AgentReviewMode.resolve("full-auto", "true").confirmsDestructive());
    }
}
