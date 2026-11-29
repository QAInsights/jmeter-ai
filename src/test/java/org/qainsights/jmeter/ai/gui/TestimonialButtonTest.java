package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class TestimonialButtonTest {

    @Test
    void usesCompactFeedbackSvg() {
        TestimonialButton button = new TestimonialButton();

        assertEquals("", button.getText());
        assertNotNull(button.getIcon());
        assertEquals(16, button.getIcon().getIconWidth());
        assertEquals(16, button.getIcon().getIconHeight());
        assertEquals(UiTokens.HEADER_CONTROL_HEIGHT, button.getPreferredSize().width);
        assertEquals(UiTokens.HEADER_CONTROL_HEIGHT, button.getPreferredSize().height);
        assertEquals("Share a testimonial", button.getToolTipText());
        assertEquals("Share a testimonial",
                button.getAccessibleContext().getAccessibleName());
    }
}
