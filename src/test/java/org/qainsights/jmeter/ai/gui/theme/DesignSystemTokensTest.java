package org.qainsights.jmeter.ai.gui.theme;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import javax.swing.UIManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.qainsights.jmeter.ai.utils.AiConfig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DesignSystemTokensTest {

    private final Color originalPanelBg = UIManager.getColor("Panel.background");
    private final Color originalTextPaneBg = UIManager.getColor("TextPane.background");
    private final Color originalLabelFg = UIManager.getColor("Label.foreground");

    @AfterEach
    void restore() {
        UIManager.put("Panel.background", originalPanelBg);
        UIManager.put("TextPane.background", originalTextPaneBg);
        UIManager.put("Label.foreground", originalLabelFg);
    }

    @Test
    void semanticSoftAndChromeTokensAdaptBetweenDarkAndLight() {
        UIManager.put("Panel.background", new Color(0x2B, 0x2B, 0x2B));
        UIManager.put("TextPane.background", new Color(0x2B, 0x2B, 0x2B));
        UIManager.put("Label.foreground", new Color(0xE6, 0xE8, 0xEB));
        assertTrue(ThemeColors.isDark());

        Color darkErrorSoft = ThemeColors.errorSoft();
        Color darkSuccessSoft = ThemeColors.successSoft();
        Color darkWarningSoft = ThemeColors.warningSoft();
        Color darkInfoSoft = ThemeColors.infoSoft();
        Color darkDangerHover = ThemeColors.dangerHover();
        Color darkPopup = ThemeColors.popupBackground();
        Color darkChrome = ThemeColors.dialogChromeBackground();
        assertEquals(ThemeColors.error(), ThemeColors.danger());
        assertNotNull(darkDangerHover);
        assertNotNull(ThemeColors.pillBackground());

        assertTrue(ThemeColors.contrastRatio(ThemeColors.error(), darkErrorSoft) >= 4.5);
        assertTrue(ThemeColors.contrastRatio(ThemeColors.danger(), darkDangerHover) >= 4.5);
        assertTrue(ThemeColors.contrastRatio(ThemeColors.success(), darkSuccessSoft) >= 4.5);
        assertTrue(ThemeColors.contrastRatio(ThemeColors.warning(), darkWarningSoft) >= 4.5);
        assertTrue(ThemeColors.contrastRatio(ThemeColors.info(), darkInfoSoft) >= 4.5);

        UIManager.put("Panel.background", Color.WHITE);
        UIManager.put("TextPane.background", Color.WHITE);
        UIManager.put("Label.foreground", Color.BLACK);
        assertFalse(ThemeColors.isDark());

        assertNotEquals(darkErrorSoft, ThemeColors.errorSoft());
        assertNotEquals(darkSuccessSoft, ThemeColors.successSoft());
        assertNotEquals(darkWarningSoft, ThemeColors.warningSoft());
        assertNotEquals(darkInfoSoft, ThemeColors.infoSoft());
        assertNotEquals(darkPopup, ThemeColors.popupBackground());
        assertNotEquals(darkChrome, ThemeColors.dialogChromeBackground());

        assertTrue(ThemeColors.contrastRatio(ThemeColors.error(), ThemeColors.errorSoft()) >= 4.5);
        assertTrue(ThemeColors.contrastRatio(ThemeColors.danger(), ThemeColors.dangerHover()) >= 4.5);
        assertTrue(ThemeColors.contrastRatio(ThemeColors.success(), ThemeColors.successSoft()) >= 4.5);
        assertTrue(ThemeColors.contrastRatio(ThemeColors.warning(), ThemeColors.warningSoft()) >= 4.5);
        assertTrue(ThemeColors.contrastRatio(ThemeColors.info(), ThemeColors.infoSoft()) >= 4.5);
    }

    @Test
    void monoFontScalesWithZoomAndRespectsMinimumFloor() {
        Font standard = new Font(Font.SANS_SERIF, Font.PLAIN, 13);
        Font zoomed = new Font(Font.SANS_SERIF, Font.PLAIN, 20);
        Font tiny = new Font(Font.SANS_SERIF, Font.PLAIN, 9);

        Font monoStandard = UiTokens.mono(standard);
        Font monoZoomed = UiTokens.mono(zoomed);
        Font monoTiny = UiTokens.mono(tiny);

        assertEquals(12f, monoStandard.getSize2D(), 0.01f);
        assertEquals(19f, monoZoomed.getSize2D(), 0.01f);
        assertEquals(10f, monoTiny.getSize2D(), 0.01f);
        assertTrue(monoZoomed.getSize2D() > monoStandard.getSize2D());
    }

    @Test
    void elevationLevelsProvideConsistentColorsAndPaintCleanly() {
        assertNull(UiElevation.FLAT.border());
        assertNotNull(UiElevation.CARD.border());
        assertNotNull(UiElevation.ELEVATED.border());
        assertNotNull(UiElevation.POPUP.border());

        BufferedImage image = new BufferedImage(120, 48, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = image.createGraphics();
        try {
            for (UiElevation elevation : UiElevation.values()) {
                elevation.paintSurface(g2, 120, 48, UiTokens.RADIUS_MEDIUM);
            }
        } finally {
            g2.dispose();
        }
    }

    @Test
    void motionTokensRespectReduceMotionPreference() {
        try (MockedStatic<AiConfig> config = Mockito.mockStatic(AiConfig.class)) {
            config.when(() -> AiConfig.getProperty(MotionTokens.REDUCE_MOTION_KEY, "false"))
                    .thenReturn("false");
            assertFalse(MotionTokens.isReduceMotionEnabled());
            assertEquals(150, MotionTokens.duration(MotionTokens.TRANSITION_MILLIS));

            config.when(() -> AiConfig.getProperty(MotionTokens.REDUCE_MOTION_KEY, "false"))
                    .thenReturn("true");
            assertTrue(MotionTokens.isReduceMotionEnabled());
            assertEquals(0, MotionTokens.duration(MotionTokens.TRANSITION_MILLIS));
        }
    }
}
