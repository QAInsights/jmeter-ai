package org.qainsights.jmeter.ai.gui;

import java.awt.Color;
import javax.swing.Icon;
import javax.swing.UIManager;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;

class WhatsNewButtonTest {

    @Test
    void usesCompactChangelogSvg() {
        WhatsNewButton button = new WhatsNewButton();

        assertEquals("", button.getText());
        assertNotNull(button.getIcon());
        assertEquals(16, button.getIcon().getIconWidth());
        assertEquals(16, button.getIcon().getIconHeight());
        assertEquals(UiTokens.HEADER_CONTROL_HEIGHT, button.getPreferredSize().width);
        assertEquals(UiTokens.HEADER_CONTROL_HEIGHT, button.getPreferredSize().height);
        assertEquals("What's new in Feather Wand", button.getToolTipText());
        assertEquals("What's new in Feather Wand",
                button.getAccessibleContext().getAccessibleName());
    }

    @Test
    void applyThemeReloadsChangelogIconForChangedForeground() {
        Object original = UIManager.get("Label.foreground");
        try {
            UIManager.put("Label.foreground", new Color(0xF5F5F5));
            WhatsNewButton button = new WhatsNewButton();
            Icon first = button.getIcon();

            UIManager.put("Label.foreground", new Color(0x252525));
            button.applyTheme();

            assertNotNull(button.getIcon());
            assertNotSame(first, button.getIcon());
        } finally {
            UIManager.put("Label.foreground", original);
        }
    }
}
