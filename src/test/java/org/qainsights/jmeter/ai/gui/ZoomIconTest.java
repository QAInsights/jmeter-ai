package org.qainsights.jmeter.ai.gui;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.Map;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import javax.swing.UIManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ZoomIconTest {
    private static final String RESOURCES = "/org/qainsights/jmeter/ai/";

    private Object zoom;

    @BeforeEach
    void fullSize() {
        zoom = UIManager.get("FeatherWand.zoom");
        UIManager.put("FeatherWand.zoom", 100);
    }

    @AfterEach
    void restore() {
        UIManager.put("FeatherWand.zoom", zoom);
    }

    @Test
    void headerIconsFollowALiveZoomChange() {
        for (Map.Entry<String, Icon> entry : Map.<String, Icon>of(
                "new conversation", SettingsIcon.NEW_CHAT.at(16),
                "sidebar", SettingsIcon.SIDEBAR.at(16),
                "pop out", SettingsIcon.POP_OUT.at(16),
                "agent view", ActionIcons.agentView(16),
                "peek plan", ActionIcons.peekPlan(16),
                "record", ActionIcons.recordIcon(),
                "super key", SettingsIcon.SUPER_KEY.at(22),
                "terminal", BrandLogo.toolIcon("terminal", 32),
                "logo", BrandLogo.headerMark()).entrySet()) {
            Icon icon = new ZoomIcon(entry.getValue());
            int size = entry.getValue().getIconWidth();
            UIManager.put("FeatherWand.zoom", 100);
            assertEquals(size, icon.getIconWidth(), entry.getKey());
            UIManager.put("FeatherWand.zoom", 150);
            assertEquals(size * 3 / 2, icon.getIconWidth(), entry.getKey());
            assertEquals(size * 3 / 2, icon.getIconHeight(), entry.getKey());
            assertFalse(rightEdgeIsEmpty(icon), entry.getKey() + " fills its larger box");
        }
    }

    @Test
    void picturesAreUntouchedAtFullSize() {
        assertArrayEquals(pixels(original("featherwand-32x32.png"), 1),
                pixels(new ZoomIcon(BrandLogo.headerMark()), 1), "logo");
        assertArrayEquals(pixels(original("featherwand-record-16x16.png"), 1),
                pixels(new ZoomIcon(ActionIcons.recordIcon()), 1), "record");
        assertArrayEquals(pixels(original("featherwand-terminal-32x32.png"), 1),
                pixels(new ZoomIcon(BrandLogo.toolIcon("terminal", 32)), 1), "terminal");
        assertArrayEquals(pixels(original("featherwand-load-32x32.png"), 1),
                pixels(new ZoomIcon(BrandLogo.toolIcon("load", 32)), 1), "workload");
        assertArrayEquals(pixels(ActionIcons.agentView(16), 1),
                pixels(new ZoomIcon(ActionIcons.agentView(16)), 1), "agent view");
    }

    @Test
    void logoUsesTheLargerPictureOnHiDpiScreensAndWhenZoomed() {
        int[] upscaled = pixels(original("featherwand-32x32.png"), 2);
        assertFalse(Arrays.equals(upscaled, pixels(new ZoomIcon(BrandLogo.headerMark()), 2)), "200% display");

        UIManager.put("FeatherWand.zoom", 150);
        assertArrayEquals(pixels(original("featherwand-48x48.png"), 1),
                pixels(new ZoomIcon(BrandLogo.headerMark()), 1), "150% zoom shows the 48 px picture as is");
    }

    private static Icon original(String name) {
        return new ImageIcon(ZoomIconTest.class.getResource(RESOURCES + name));
    }

    private static boolean rightEdgeIsEmpty(Icon icon) {
        int width = icon.getIconWidth();
        int[] pixels = pixels(icon, 1);
        for (int y = 0; y < icon.getIconHeight(); y++) {
            for (int x = width * 3 / 4; x < width; x++) {
                if (pixels[y * width + x] >>> 24 != 0) {
                    return false;
                }
            }
        }
        return true;
    }

    private static int[] pixels(Icon icon, int displayScale) {
        int width = icon.getIconWidth() * displayScale;
        int height = icon.getIconHeight() * displayScale;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        graphics.scale(displayScale, displayScale);
        icon.paintIcon(new JLabel(), graphics, 0, 0);
        graphics.dispose();
        return image.getRGB(0, 0, width, height, null, 0, width);
    }
}
