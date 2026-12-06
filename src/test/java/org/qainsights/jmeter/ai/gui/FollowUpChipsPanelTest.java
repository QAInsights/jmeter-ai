package org.qainsights.jmeter.ai.gui;

import java.awt.Font;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FollowUpChipsPanelTest {

    @Test
    void suggestsContextRelevantChipsCappedAtThree() {
        List<FollowUpChipsPanel.Suggestion> loginChips =
                FollowUpChipsPanel.suggestFor("Added HTTP login sampler with CSRF token extraction.");
        assertEquals(3, loginChips.size());
        assertEquals("Parameterize login", loginChips.get(0).label());

        List<FollowUpChipsPanel.Suggestion> errorChips =
                FollowUpChipsPanel.suggestFor("Sampler failed with HTTP 500 error.");
        assertEquals(3, errorChips.size());
        assertEquals("Make it pass", errorChips.get(0).label());
    }

    @Test
    void transcriptShowsFollowUpsAfterReplyAndClearsOnNextUserTurn() {
        TranscriptView view = new TranscriptView(new Font(Font.DIALOG, Font.PLAIN, 13));
        AtomicReference<FollowUpChipsPanel.Suggestion> picked = new AtomicReference<>();
        view.setFollowUpHandler(picked::set);

        view.addAssistantMessage("Created an HTTP Request sampler under Thread Group.");
        assertNotNull(view.followUpChipsPanel());
        assertEquals(3, view.followUpChipsPanel().chipButtons().size());

        view.followUpChipsPanel().chipButtons().get(0).doClick();
        assertNotNull(picked.get());
        assertFalse(picked.get().prompt().isBlank());

        view.addUserMessage("Next question");
        assertNull(view.followUpChipsPanel());
    }
}
