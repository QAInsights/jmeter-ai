package org.qainsights.jmeter.ai.gui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import javax.swing.Icon;
import javax.swing.UIManager;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
            assertTrue(rendersColor(first, new Color(0xF5F5F5)));
            assertTrue(rendersColor(button.getIcon(), new Color(0x252525)));
            assertFalse(rendersColor(button.getIcon(), new Color(0xF5F5F5)));
        } finally {
            UIManager.put("Label.foreground", original);
        }
    }

    private static boolean rendersColor(Icon icon, Color color) {
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            icon.paintIcon(null, graphics, 0, 0);
        } finally {
            graphics.dispose();
        }
        int rgb = color.getRGB() & 0x00FFFFFF;
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int pixel = image.getRGB(x, y);
                if ((pixel >>> 24) > 0 && (pixel & 0x00FFFFFF) == rgb) {
                    return true;
                }
            }
        }
        return false;
    }
}
