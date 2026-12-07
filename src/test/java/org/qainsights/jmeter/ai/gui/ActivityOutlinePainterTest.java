package org.qainsights.jmeter.ai.gui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Unit tests for {@link ActivityOutlinePainter}. */
class ActivityOutlinePainterTest {

    private static BufferedImage whiteImage(int size) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, size, size);
        g.dispose();
        return image;
    }

    private static boolean anyNonWhitePixel(BufferedImage image) {
        int white = Color.WHITE.getRGB();
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (image.getRGB(x, y) != white) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    void paint_withPositiveAlpha_drawsSomething() {
        BufferedImage image = whiteImage(50);
        Graphics2D g2d = image.createGraphics();

        ActivityOutlinePainter.paint(g2d, 50, 50, 3.0f, 12, 2, 1f);
        g2d.dispose();

        assertTrue(anyNonWhitePixel(image));
    }

    @Test
    void paint_withZeroAlpha_drawsNothing() {
        BufferedImage image = whiteImage(50);
        Graphics2D g2d = image.createGraphics();

        ActivityOutlinePainter.paint(g2d, 50, 50, 3.0f, 12, 2, 0f);
        g2d.dispose();

        assertFalse(anyNonWhitePixel(image));
    }

    @Test
    void paint_withNegativeAlpha_drawsNothing() {
        BufferedImage image = whiteImage(50);
        Graphics2D g2d = image.createGraphics();

        ActivityOutlinePainter.paint(g2d, 50, 50, 3.0f, 12, 2, -1f);
        g2d.dispose();

        assertFalse(anyNonWhitePixel(image));
    }

    @Test
    void paint_withZeroSize_doesNotThrow() {
        BufferedImage image = whiteImage(1);
        Graphics2D g2d = image.createGraphics();

        assertDoesNotThrow(() -> ActivityOutlinePainter.paint(g2d, 0, 0, 3.0f, 12, 2, 1f));
        g2d.dispose();
    }

    @Test
    void paint_usesTheActiveThemeColor() {
        BufferedImage image = whiteImage(50);
        Graphics2D g2d = image.createGraphics();
        ActivityOutlinePainter.paint(g2d, 50, 50, 2f, 12, 2, 1f);
        g2d.dispose();

        assertEquals(org.qainsights.jmeter.ai.gui.theme.ThemeColors.info().getRGB(), image.getRGB(25, 2));
    }

    @Test
    void paint_withPartialAlpha_stillDrawsSomething() {
        BufferedImage image = whiteImage(50);
        Graphics2D g2d = image.createGraphics();

        ActivityOutlinePainter.paint(g2d, 50, 50, 3.0f, 12, 2, 0.5f);
        g2d.dispose();

        assertTrue(anyNonWhitePixel(image));
    }

    @Test
    void paint_leavesComposite_restoredAfterPartialAlphaPaint() {
        BufferedImage image = whiteImage(50);
        Graphics2D g2d = image.createGraphics();
        java.awt.Composite original = g2d.getComposite();

        ActivityOutlinePainter.paint(g2d, 50, 50, 3.0f, 12, 2, 0.5f);

        assertEquals(original, g2d.getComposite());
        g2d.dispose();
    }
}
