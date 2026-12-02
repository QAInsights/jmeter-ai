package org.qainsights.jmeter.ai.gui;

import java.awt.Insets;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DonateButtonTest {

    @Test
    void usesIconOnlyNativeChromeWithCoffeeSvg() {
        DonateButton button = new DonateButton();
        assertEquals("", button.getText());
        assertNotNull(button.getIcon());
        assertEquals(16, button.getIcon().getIconWidth());
        assertEquals(16, button.getIcon().getIconHeight());
        assertEquals(new Insets(0, 0, 0, 0), button.getMargin());
        assertEquals(UiTokens.HEADER_CONTROL_HEIGHT, button.getPreferredSize().width);
        assertEquals(UiTokens.HEADER_CONTROL_HEIGHT, button.getPreferredSize().height);
        assertTrue(button.isContentAreaFilled());
        assertTrue(button.isBorderPainted());
        assertTrue(button.getToolTipText().contains("Support this project"));
        assertEquals("Donate to support Feather Wand",
                button.getAccessibleContext().getAccessibleName());
    }

    @Test
    void preferredSizeStaysSquareWithLargeFont() {
        DonateButton button = new DonateButton();
        button.setFont(button.getFont().deriveFont(30f));

        assertEquals(UiTokens.HEADER_CONTROL_HEIGHT, button.getPreferredSize().width);
        assertEquals(UiTokens.HEADER_CONTROL_HEIGHT, button.getPreferredSize().height);
    }

    @Test
    void animationFollowsComponentLifecycle() {
        DonateButton button = new DonateButton();
        assertFalse(button.isAnimationRunning());

        button.addNotify();
        try {
            assertFalse(button.isAnimationRunning(), "Donate button should stay calm when not hovered");
        } finally {
            button.removeNotify();
        }
        assertFalse(button.isAnimationRunning());
    }

    @Test
    void hoverAnimationStopsOnExitHideAndRemoval() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DonateButton button = new DonateButton();
            hover(button, MouseEvent.MOUSE_ENTERED);
            assertFalse(button.isAnimationRunning());

            JPanel parent = new JPanel();
            parent.add(button);
            parent.addNotify();
            try {
                hover(button, MouseEvent.MOUSE_ENTERED);
                assertTrue(button.isAnimationRunning());
                hover(button, MouseEvent.MOUSE_EXITED);
                assertFalse(button.isAnimationRunning());

                hover(button, MouseEvent.MOUSE_ENTERED);
                parent.setVisible(false);
                assertFalse(button.isAnimationRunning());
                hover(button, MouseEvent.MOUSE_ENTERED);
                assertFalse(button.isAnimationRunning());

                parent.setVisible(true);
                hover(button, MouseEvent.MOUSE_ENTERED);
                assertTrue(button.isAnimationRunning());
                parent.remove(button);
                assertFalse(button.isAnimationRunning());
            } finally {
                parent.removeNotify();
            }
        });
    }

    private static void hover(DonateButton button, int type) {
        var event = new MouseEvent(button, type, 0, 0, 0, 0, 0, 0, 0, false, MouseEvent.NOBUTTON);
        for (var listener : button.getMouseListeners()) {
            if (type == MouseEvent.MOUSE_ENTERED) {
                listener.mouseEntered(event);
            } else {
                listener.mouseExited(event);
            }
        }
    }

    @Test
    void animationAdvancesAndPaintsWithSharedGradient() {
        DonateButton button = new DonateButton();
        button.setSize(100, 28);
        int before = button.rotationAngle();
        button.advanceAnimation();
        assertEquals((before + 2) % 360, button.rotationAngle());

        BufferedImage image = new BufferedImage(100, 28, BufferedImage.TYPE_INT_ARGB);
        assertDoesNotThrow(() -> button.paint(image.getGraphics()));
        assertTrue(hasVisiblePixels(image));
    }

    private static boolean hasVisiblePixels(BufferedImage image) {
        for (int x = 0; x < image.getWidth(); x++) {
            for (int y = 0; y < image.getHeight(); y++) {
                if ((image.getRGB(x, y) >>> 24) != 0) {
                    return true;
                }
            }
        }
        return false;
    }
}
