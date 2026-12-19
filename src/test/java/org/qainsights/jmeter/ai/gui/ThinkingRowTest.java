package org.qainsights.jmeter.ai.gui;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.EnumSet;
import javax.swing.JLabel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThinkingRowTest {

    @Test
    void eachCycleShowsEveryLoaderOnceWithoutRepeatingAcrossCycles() {
        var rotation = new ThinkingIcon.Rotation();
        var styles = EnumSet.allOf(ThinkingIcon.Style.class);
        ThinkingIcon.Style previous = null;
        for (int cycle = 0; cycle < 20; cycle++) {
            var seen = EnumSet.noneOf(ThinkingIcon.Style.class);
            for (int i = 0; i < styles.size(); i++) {
                var next = rotation.next();
                assertNotEquals(previous, next);
                seen.add(next);
                previous = next;
            }
            assertEquals(styles, seen);
        }
    }

    @Test
    void everyBundledAnimationRendersAndLoopsAtTwoSeconds() {
        for (ThinkingIcon.Style style : ThinkingIcon.Style.values()) {
            ThinkingIcon icon = new ThinkingIcon(style);
            int[] first = render(icon);
            assertTrue(Arrays.stream(first).anyMatch(pixel -> (pixel >>> 24) > 0), style.name());
            icon.setElapsedMillis(500);
            assertFalse(Arrays.equals(first, render(icon)), style.name());
            icon.setElapsedMillis(2000);
            assertArrayEquals(first, render(icon), style.name());
        }
    }

    private static int[] render(ThinkingIcon icon) {
        int size = icon.getIconWidth();
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            icon.paintIcon(null, graphics, 0, 0);
        } finally {
            graphics.dispose();
        }
        return image.getRGB(0, 0, size, size, null, 0, size);
    }

    @Test
    void rowShowsThinkingLabelAndSupportsThemeAndDisposal() {
        ThinkingRow row = new ThinkingRow(ThinkingIcon.Style.LOAD_WAVE);
        try {
            assertEquals(1, row.getComponentCount());
            JLabel label = (JLabel) row.getComponent(0);
            assertTrue(label.getText().startsWith("Feather Wand is thinking"));
            var chosen = label.getIcon();
            int originalSize = chosen.getIconWidth();
            assertDoesNotThrow(row::applyTheme);
            row.applyFont(label.getFont().deriveFont(24f));
            assertSame(chosen, label.getIcon());
            assertTrue(chosen.getIconWidth() > originalSize);
        } finally {
            row.dispose();
        }
    }
}
