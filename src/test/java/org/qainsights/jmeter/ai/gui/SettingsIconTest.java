package org.qainsights.jmeter.ai.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JToggleButton;
import javax.swing.UIManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.claudecode.ClaudeCodeMenuItem;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

class SettingsIconTest {
    private static final Color BLUE = new Color(0x1A73E8);
    private static final Color GREEN = new Color(0x0F7B0F);
    /** The tools that can share one menu, toolbar or header. */
    private static final List<SettingsIcon> TOOLS = List.of(
            SettingsIcon.SUPER_KEY, SettingsIcon.RECORD, SettingsIcon.CORRELATION, SettingsIcon.PARAMETERIZE, SettingsIcon.CHAOS, SettingsIcon.TERMINAL, SettingsIcon.SERVER,
            SettingsIcon.ENHANCED_UI, SettingsIcon.APPEARANCE, SettingsIcon.LIGHT_MODE, SettingsIcon.DARK_MODE,
            SettingsIcon.SETTINGS, SettingsIcon.STATS, SettingsIcon.FIRST_RUN, SettingsIcon.HELP);

    private final Set<String> changed = new HashSet<>();

    @BeforeEach
    void light() {
        put("Panel.background", Color.WHITE);
        put("TextPane.background", Color.WHITE);
        put("Label.foreground", Color.BLACK);
        put("FeatherWand.accent", BLUE);
    }

    @AfterEach
    void restore() {
        // Null brings back the look and feel's own value. Putting that value back would pin it for later tests.
        changed.forEach(key -> UIManager.put(key, null));
    }

    private void put(String key, Object value) {
        changed.add(key);
        UIManager.put(key, value);
    }

    @Test
    void everyIconFillsItsGridWithoutBeingCutOff() {
        for (SettingsIcon icon : SettingsIcon.values()) {
            BufferedImage image = new BufferedImage(160, 160, BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = image.createGraphics();
            icon.at(80).paintIcon(new JLabel(), graphics, 40, 40);
            graphics.dispose();
            int left = 160;
            int top = 160;
            int right = -1;
            int bottom = -1;
            for (int y = 0; y < 160; y++) {
                for (int x = 0; x < 160; x++) {
                    if ((image.getRGB(x, y) >>> 24) > 32) {
                        left = Math.min(left, x);
                        top = Math.min(top, y);
                        right = Math.max(right, x);
                        bottom = Math.max(bottom, y);
                    }
                }
            }
            assertTrue(left >= 39 && top >= 39 && right <= 120 && bottom <= 120,
                    icon + " paints outside its box: " + left + "," + top + " to " + right + "," + bottom);
            assertTrue(Math.max(right - left, bottom - top) >= 40, icon + " is too small for its box");
        }
    }

    @Test
    void oneIconFollowsThemeAndAccentWithoutReloading() {
        Icon icon = SettingsIcon.CORRELATION.at(40);
        assertTrue(contains(render(icon, new JLabel()), BLUE));
        put("FeatherWand.accent", GREEN);
        BufferedImage green = render(icon, new JLabel());
        assertTrue(contains(green, GREEN));
        assertFalse(contains(green, BLUE));

        put("Panel.background", new Color(0x2B2B2B));
        put("TextPane.background", new Color(0x2B2B2B));
        put("Label.foreground", Color.WHITE);
        assertTrue(difference(green, render(icon, new JLabel())) > 50, "the structure follows the theme");
    }

    @Test
    void aFaintAccentIsStrengthenedToStayVisible() {
        put("FeatherWand.accent", new Color(0xF4F6FF));
        assertFalse(contains(render(SettingsIcon.CHAOS.at(40), new JLabel()), new Color(0xF4F6FF)));
    }

    @Test
    void familiarToolsKeepTheirOwnPicturesInTheHeader() {
        for (int size : new int[] {16, 22, 32}) {
            assertEquals(0, difference(render(BrandLogo.toolIcon("load", size), new JLabel()),
                    render(WorkloadDesignerMenuItem.getLoadIcon(size), new JLabel())));
            assertEquals(0, difference(render(BrandLogo.toolIcon("terminal", size), new JLabel()),
                    render(ClaudeCodeMenuItem.getClaudeCodeIcon(size), new JLabel())));
        }
        BufferedImage before = render(HeaderShortcut.WORKLOAD.icon(20), new JLabel());
        put("FeatherWand.accent", GREEN);
        assertEquals(0, difference(before, render(HeaderShortcut.WORKLOAD.icon(20), new JLabel())));
    }

    @Test
    void disabledIconsDropTheAccent() {
        JButton button = new JButton();
        button.setEnabled(false);
        assertFalse(contains(render(SettingsIcon.TERMINAL.at(40), button), BLUE));
        BufferedImage off = render(SettingsIcon.ENHANCED_UI.at(40), button);
        button.setSelected(true);
        assertEquals(0, difference(off, render(SettingsIcon.ENHANCED_UI.at(40), button)));
    }

    @Test
    void selectedTogglesTurnFullyAccent() {
        JToggleButton button = new JToggleButton();
        button.setSelected(true);
        BufferedImage on = render(SettingsIcon.ENHANCED_UI.at(40), button);
        assertTrue(contains(on, ThemeColors.accentSoft()));
        assertEquals(0, difference(on, render(SettingsIcon.ENHANCED_UI.on(40), new JLabel())));
    }

    @Test
    void highlightedMenuItemsKeepTheirDetailOffAMatchingBackground() {
        put("MenuItem.selectionBackground", BLUE);
        put("MenuItem.selectionForeground", Color.WHITE);
        JMenuItem item = new JMenuItem();
        assertTrue(contains(render(SettingsIcon.CHAOS.at(40), item), BLUE));
        item.setArmed(true);
        BufferedImage image = render(SettingsIcon.CHAOS.at(40), item);
        assertFalse(contains(image, BLUE), "a blue bolt would vanish on the blue highlight");
        assertTrue(contains(image, Color.WHITE));
    }

    @Test
    void toolsLookDifferentAtMenuSize() {
        for (int i = 0; i < TOOLS.size(); i++) {
            for (int j = i + 1; j < TOOLS.size(); j++) {
                int different = difference(render(TOOLS.get(i).at(16), new JLabel()),
                        render(TOOLS.get(j).at(16), new JLabel()));
                assertTrue(different >= 30, TOOLS.get(i) + " and " + TOOLS.get(j) + " differ in only "
                        + different + " of 256 pixels");
            }
        }
    }

    @Test
    void enhancedUiFillReachesItsWholeCorner() {
        BufferedImage on = render(SettingsIcon.ENHANCED_UI.on(40), new JLabel());
        for (int[] point : new int[][] {{24, 7}, {34, 17}, {12, 20}}) {
            assertEquals(255, new Color(on.getRGB(point[0], point[1]), true).getAlpha(), point[0] + "," + point[1]);
        }
    }

    private static BufferedImage render(Icon icon, Component component) {
        BufferedImage image = new BufferedImage(icon.getIconWidth(), icon.getIconHeight(),
                BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            icon.paintIcon(component, graphics, 0, 0);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static boolean contains(BufferedImage image, Color color) {
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (image.getRGB(x, y) == color.getRGB()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Pixels whose color or opacity differs clearly. */
    private static int difference(BufferedImage a, BufferedImage b) {
        int count = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                Color left = new Color(a.getRGB(x, y), true);
                Color right = new Color(b.getRGB(x, y), true);
                int distance = Math.abs(left.getAlpha() - right.getAlpha())
                        + Math.abs(left.getRed() - right.getRed()) + Math.abs(left.getGreen() - right.getGreen())
                        + Math.abs(left.getBlue() - right.getBlue());
                if (distance > 96) {
                    count++;
                }
            }
        }
        return count;
    }
}
