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
        assertTrue(bar.goodButton().isSelected());
        assertTrue(bar.goodButton().getAccessibleContext().getAccessibleName().contains("selected"));
        assertTrue(bar.isActionsVisible(), "rated message keeps feedback indicator visible");

        bar.badButton().doClick();
        assertEquals(MessageActionsBar.Rating.BAD, bar.rating());
        assertFalse(bar.goodButton().isSelected());
        assertTrue(bar.badButton().isSelected());

        bar.badButton().doClick();
        assertEquals(MessageActionsBar.Rating.NONE, bar.rating(), "second click clears rating");
        assertFalse(bar.badButton().isSelected());
        assertEquals("Bad response", bar.badButton().getAccessibleContext().getAccessibleName());
        assertFalse(bar.isActionsVisible(), "clearing rating returns bar to quiet rest state");
    }

    @Test
    void stopTimersClearsActiveCopyConfirmation() {
        MessageActionsBar bar = new MessageActionsBar(
                MessageCard.Role.ASSISTANT, () -> "reply", () -> "reply", () -> "reply");
        javax.swing.JButton copy = (javax.swing.JButton) bar.getComponent(0);
        copy.doClick();
        assertTrue(bar.isActionsVisible());
        assertEquals("Copied", copy.getToolTipText());
        assertEquals("Copied message", copy.getAccessibleContext().getAccessibleName());

        bar.stopTimers();
        assertEquals("Copy this message", copy.getToolTipText());
        assertEquals("Copy message", copy.getAccessibleContext().getAccessibleName());
        assertFalse(bar.isActionsVisible());
    }

    @Test
    void userBarHasNoThumbButtons() {
        MessageActionsBar bar = new MessageActionsBar(
                MessageCard.Role.USER, () -> "hi", () -> "hi", () -> "hi");

        assertNull(bar.goodButton());
        assertNull(bar.badButton());
        assertFalse(bar.isActionsVisible());
    }

    @Test
    void idleActionsMeetContrastInDarkDarculaPalette() {
        Object oldBg = javax.swing.UIManager.put("Panel.background", new java.awt.Color(0x2B, 0x2B, 0x2B));
        Object oldFg = javax.swing.UIManager.put("Label.foreground", new java.awt.Color(0xBB, 0xBB, 0xBB));
        Object oldDisabled = javax.swing.UIManager.put("Label.disabledForeground", new java.awt.Color(0x55, 0x55, 0x55));
        try {
            MessageActionsBar bar = new MessageActionsBar(
                    MessageCard.Role.ASSISTANT, () -> "reply", () -> "reply", () -> "reply");
            bar.applyTheme();
            java.awt.Color canvas = org.qainsights.jmeter.ai.gui.theme.ThemeColors.canvas();
            javax.swing.JButton copy = (javax.swing.JButton) bar.getComponent(0);
            assertTrue(org.qainsights.jmeter.ai.gui.theme.ThemeColors.contrastRatio(
                    copy.getForeground(), canvas) >= 4.5);
        } finally {
            javax.swing.UIManager.put("Panel.background", oldBg);
            javax.swing.UIManager.put("Label.foreground", oldFg);
            javax.swing.UIManager.put("Label.disabledForeground", oldDisabled);
        }
    }
}
