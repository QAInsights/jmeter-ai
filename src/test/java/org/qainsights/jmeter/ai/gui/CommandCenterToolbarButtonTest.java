package org.qainsights.jmeter.ai.gui;

import java.awt.image.BufferedImage;
import javax.swing.JButton;
import javax.swing.UIManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

import static org.junit.jupiter.api.Assertions.*;

class CommandCenterToolbarButtonTest {
    private final Object original = UIManager.getDefaults().get("Label.foreground");

    @AfterEach
    void restore() {
        UIManager.put("Label.foreground", original);
    }

    @Test
    void iconFollowsTheThemeAfterALiveSwitch() {
        UIManager.put("Label.foreground", java.awt.Color.WHITE);
        var button = new CommandCenterController.ToolbarButton();
        assertEquals(0xFFFFFF, inkOf(button));
        UIManager.put("Label.foreground", java.awt.Color.BLACK);
        button.updateUI();
        assertEquals(ThemeColors.foreground().getRGB() & 0xFFFFFF, inkOf(button));
    }

    /** Color of the most opaque pixel in the icon. */
    private static int inkOf(JButton button) {
        var icon = button.getIcon();
        var image = new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        icon.paintIcon(button, graphics, 0, 0);
        graphics.dispose();
        int best = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int pixel = image.getRGB(x, y);
                if ((pixel >>> 24) > (best >>> 24)) best = pixel;
            }
        }
        return best & 0xFFFFFF;
    }
}
