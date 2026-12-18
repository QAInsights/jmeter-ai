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

        List<FollowUpChipsPanel.Suggestion> nonErrorNumbers =
                FollowUpChipsPanel.suggestFor("Configured 5000 ms duration for 1404 users on port 8403.");
        assertFalse(nonErrorNumbers.stream().anyMatch(s -> "Diagnose errors".equals(s.label())),
                "substrings of larger numbers must not trigger error follow-ups");

        List<FollowUpChipsPanel.Suggestion> exactStatusCode =
                FollowUpChipsPanel.suggestFor("Endpoint returned 404 Not Found.");
        assertTrue(exactStatusCode.stream().anyMatch(s -> "Diagnose errors".equals(s.label())));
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

    @Test
    void abandonedStreamDoesNotShowFollowUpChipsAndNarrowParentExpandsHeight() {
        TranscriptView view = new TranscriptView(new Font(Font.DIALOG, Font.PLAIN, 13));
        view.setFollowUpHandler(ignored -> { });
        view.appendStreamToken("Partial answer");
        view.abandonStream(true);
        assertNull(view.followUpChipsPanel());

        FollowUpChipsPanel chips = new FollowUpChipsPanel(
                FollowUpChipsPanel.suggestFor("Added HTTP sampler"),
                new Font(Font.DIALOG, Font.PLAIN, 13), ignored -> { });
        javax.swing.JPanel host = new javax.swing.JPanel();
        host.add(chips);
        host.setSize(600, 200);
        int wideHeight = chips.getMaximumSize().height;
        host.setSize(180, 200);
        int narrowHeight = chips.getMaximumSize().height;
        assertTrue(narrowHeight > wideHeight, "narrow container should wrap chips into taller height");
    }

    @Test
    void modelSuggestionsComeFirstAndTheMostLikelyOneGoesToTheChatInput() {
        List<FollowUpChipsPanel.Suggestion> chips = FollowUpChipsPanel.suggestFor("Added a sampler.",
                List.of("Add a response assertion for status 200 on the login request"));
        assertEquals(3, chips.size());
        assertEquals("Add a response assertion for status 200\u2026", chips.get(0).label());
        assertEquals("Add a response assertion for status 200 on the login request", chips.get(0).prompt());

        TranscriptView view = new TranscriptView(new Font(Font.DIALOG, Font.PLAIN, 13));
        view.setFollowUpHandler(suggestion -> { });
        AtomicReference<String> offered = new AtomicReference<>("unset");
        view.setNextStepSink(offered::set);

        view.setNextSteps(List.of("Run it with 5 users", "Save the plan"));
        view.addAssistantMessage("Added a sampler.");
        assertEquals("Run it with 5 users", offered.get());
        assertEquals("Save the plan", view.followUpChipsPanel().chipButtons().get(0).getText());

        view.addAssistantMessage("A reply with no suggestion.");
        assertNull(offered.get(), "an earlier suggestion does not outlive its reply");

        view.setNextSteps(List.of("Run it"));
        view.addAssistantMessage("Done.");
        view.addUserMessage("something else");
        assertNull(offered.get());
    }
}
