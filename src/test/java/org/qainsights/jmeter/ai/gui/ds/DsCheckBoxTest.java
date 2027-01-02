package org.qainsights.jmeter.ai.gui.ds;

import com.formdev.flatlaf.util.Graphics2DProxy;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.accessibility.AccessibleRole;
import javax.swing.AbstractButton;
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

    /** On Windows, letters have other widths without text smoothing, which moved the underline off its letter. */
    @Test
    void underlineIsMeasuredWithTheSmoothingThatDrawsTheText() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            BufferedImage image = new BufferedImage(400, 40, BufferedImage.TYPE_INT_RGB);
            List<Object> measuredWith = new ArrayList<>();
            for (AbstractButton button : List.of(new DsCheckBox("Start when JMeter launches"),
                    new DsButton("Start when JMeter launches"))) {
                button.setMnemonic('J');
                button.putClientProperty(RenderingHints.KEY_TEXT_ANTIALIASING,
                        RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
                button.setSize(button.getPreferredSize());
                measuredWith.clear();
                button.paint(new RecordingGraphics(image.createGraphics(), measuredWith));
                // The last measurement before the line is drawn is the one that places it.
                assertFalse(measuredWith.isEmpty());
                assertEquals(RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB, measuredWith.get(measuredWith.size() - 1),
                        button.getClass().getSimpleName());
            }
        });
    }

    private static final class RecordingGraphics extends Graphics2DProxy {
        private final Graphics2D target;
        private final List<Object> measuredWith;

        private RecordingGraphics(Graphics2D target, List<Object> measuredWith) {
            super(target);
            this.target = target;
            this.measuredWith = measuredWith;
        }

        @Override
        public Graphics create() {
            return new RecordingGraphics((Graphics2D) target.create(), measuredWith);
        }

        @Override
        public Graphics create(int x, int y, int width, int height) {
            return new RecordingGraphics((Graphics2D) target.create(x, y, width, height), measuredWith);
        }

        @Override
        public FontMetrics getFontMetrics() {
            measuredWith.add(target.getRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING));
            return target.getFontMetrics();
        }

        @Override
        public FontMetrics getFontMetrics(Font font) {
            measuredWith.add(target.getRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING));
            return target.getFontMetrics(font);
        }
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
