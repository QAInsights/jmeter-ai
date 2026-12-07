package org.qainsights.jmeter.ai.record;

import org.junit.jupiter.api.Test;

import javax.swing.JComponent;
import javax.swing.JToggleButton;

import static org.junit.jupiter.api.Assertions.*;

class DisabledRecordChipTest {

    @Test
    void create_isEnabledDiscoveryToggleWithRedDotIconAndTooltip() {
        JComponent chip = DisabledRecordChip.create();
        assertInstanceOf(JToggleButton.class, chip);
        JToggleButton button = (JToggleButton) chip;
        assertEquals("Record", button.getText());
        assertTrue(button.isEnabled(), "Record discovery button should have normal contrast, not look disabled");
        assertFalse(button.isSelected());
        assertNotNull(button.getIcon(), "Record button should show a red dot icon");
        assertEquals(8, button.getIcon().getIconWidth());
        assertEquals(8, button.getIcon().getIconHeight());
        assertTrue(button.getPreferredSize().width
                >= org.qainsights.jmeter.ai.gui.theme.UiTokens.HEADER_TEXT_BUTTON_WIDTH);
        assertEquals(org.qainsights.jmeter.ai.gui.theme.UiTokens.HEADER_CONTROL_HEIGHT,
                button.getPreferredSize().height);
        assertEquals(DisabledRecordChip.TOOLTIP, button.getToolTipText());
        assertEquals("Open setup for recording browser flows into a JMeter test plan.", button.getToolTipText());
    }

    @Test
    void preferredWidthExpandsToFitLargeFont() {
        JToggleButton button = (JToggleButton) DisabledRecordChip.create();
        button.setFont(button.getFont().deriveFont(30f));

        int textWidthWithInsets = button.getFontMetrics(button.getFont()).stringWidth(button.getText())
                + button.getInsets().left + button.getInsets().right;
        assertTrue(button.getPreferredSize().width
                > org.qainsights.jmeter.ai.gui.theme.UiTokens.HEADER_TEXT_BUTTON_WIDTH);
        assertTrue(button.getPreferredSize().width >= textWidthWithInsets);
        assertEquals(org.qainsights.jmeter.ai.gui.theme.UiTokens.HEADER_CONTROL_HEIGHT,
                button.getPreferredSize().height);
    }

    @Test
    void create_returnsFreshInstances() {
        assertNotSame(DisabledRecordChip.create(), DisabledRecordChip.create());
    }
}
