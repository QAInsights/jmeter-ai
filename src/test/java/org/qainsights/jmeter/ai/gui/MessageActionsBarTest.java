package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MessageActionsBarTest {

    @Test
    void hiddenAtRestAndRevealedOnHoverOrFeedback() {
        MessageActionsBar bar = new MessageActionsBar(
                MessageCard.Role.ASSISTANT, () -> "reply", () -> "reply", () -> "reply");

        assertFalse(bar.isActionsVisible(), "actions stay quiet at rest");

        bar.setHovered(true);
        assertTrue(bar.isActionsVisible());

        bar.setHovered(false);
        assertFalse(bar.isActionsVisible());

        bar.goodButton().doClick();
        assertEquals(MessageActionsBar.Rating.GOOD, bar.rating());
        assertTrue(bar.isActionsVisible(), "rated message keeps feedback indicator visible");

        bar.badButton().doClick();
        assertEquals(MessageActionsBar.Rating.BAD, bar.rating());

        bar.badButton().doClick();
        assertEquals(MessageActionsBar.Rating.NONE, bar.rating(), "second click clears rating");
        assertFalse(bar.isActionsVisible(), "clearing rating returns bar to quiet rest state");
    }

    @Test
    void userBarHasNoThumbButtons() {
        MessageActionsBar bar = new MessageActionsBar(
                MessageCard.Role.USER, () -> "hi", () -> "hi", () -> "hi");

        assertNull(bar.goodButton());
        assertNull(bar.badButton());
        assertFalse(bar.isActionsVisible());
    }
}
