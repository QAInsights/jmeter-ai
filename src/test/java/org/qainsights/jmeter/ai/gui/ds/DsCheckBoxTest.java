package org.qainsights.jmeter.ai.gui.ds;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.concurrent.atomic.AtomicInteger;
import javax.accessibility.AccessibleRole;
import javax.swing.Icon;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicCheckBoxUI;
import org.apache.jorphan.gui.JMeterUIDefaults;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DsCheckBoxTest {

    @Test
    void installsOurBasicUiAndKeepsItAfterTreeUpdate() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DsCheckBox checkBox = new DsCheckBox("Ready");
            assertOwnBasicUi(checkBox);

            SwingUtilities.updateComponentTreeUI(checkBox);

            assertOwnBasicUi(checkBox);
        });
    }

    @Test
    void iconSizeTracksJMeterZoom() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DsCheckBox checkBox = new DsCheckBox();
            Icon icon = checkBox.getIcon();
            assertSame(icon, checkBox.getSelectedIcon());
            assertSame(icon, checkBox.getDisabledIcon());
            assertSame(icon, checkBox.getDisabledSelectedIcon());
            int expectedSize = Math.round(UiTokens.CHECKBOX_SIZE * JMeterUIDefaults.INSTANCE.getScale());

            assertEquals(expectedSize, icon.getIconWidth());
            assertEquals(expectedSize, icon.getIconHeight());
        });
    }

    @Test
    void clickTogglesSelectionAndFiresAction() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DsCheckBox checkBox = new DsCheckBox("Ready");
            AtomicInteger actions = new AtomicInteger();
            checkBox.addActionListener(event -> actions.incrementAndGet());

            checkBox.doClick(0);

            assertTrue(checkBox.isSelected());
            assertEquals(1, actions.get());
        });
    }

    @Test
    void preservesMnemonicAndAccessibleRole() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DsCheckBox checkBox = new DsCheckBox("Ready");
            checkBox.setMnemonic('R');

            assertEquals(KeyEvent.VK_R, checkBox.getMnemonic());
            assertEquals(AccessibleRole.CHECK_BOX, checkBox.getAccessibleContext().getAccessibleRole());
        });
    }

    @Test
    void paintsAccentFillOnlyWhenSelected() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DsCheckBox checkBox = new DsCheckBox();
            Icon icon = checkBox.getIcon();
            BufferedImage selected = paintIcon(checkBox, icon, true);
            Color accent = ThemeColors.accent();

            assertTrue(containsColor(selected, accent, 8));

            BufferedImage unselected = paintIcon(checkBox, icon, false);
            int centerX = 2 + icon.getIconWidth() / 2;
            int centerY = 2 + icon.getIconHeight() / 2;
            assertFalse(near(new Color(unselected.getRGB(centerX, centerY), true), accent, 8));
        });
    }

    @Test
    void uncheckedBorderHasAtLeastThreeToOneContrastAgainstCanvas() throws Exception {
        SwingUtilities.invokeAndWait(() -> assertTrue(
                ThemeColors.contrastRatio(DsCheckBox.uncheckedBorder(), ThemeColors.canvas()) >= 3.0));
    }

    private static void assertOwnBasicUi(DsCheckBox checkBox) {
        assertTrue(checkBox.getUI() instanceof BasicCheckBoxUI);
        assertEquals(DsCheckBox.class.getName() + "$DsCheckBoxUI", checkBox.getUI().getClass().getName());
    }

    private static BufferedImage paintIcon(DsCheckBox checkBox, Icon icon, boolean selected) {
        checkBox.setSelected(selected);
        int width = icon.getIconWidth();
        int height = icon.getIconHeight();
        BufferedImage image = new BufferedImage(width + 4, height + 4, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            icon.paintIcon(checkBox, graphics, 2, 2);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static boolean containsColor(BufferedImage image, Color expected, int tolerance) {
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (near(new Color(image.getRGB(x, y), true), expected, tolerance)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean near(Color actual, Color expected, int tolerance) {
        return actual.getAlpha() > 0
                && Math.abs(actual.getRed() - expected.getRed()) <= tolerance
                && Math.abs(actual.getGreen() - expected.getGreen()) <= tolerance
                && Math.abs(actual.getBlue() - expected.getBlue()) <= tolerance;
    }
}
