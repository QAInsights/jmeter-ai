package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.Color;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

import static org.junit.jupiter.api.Assertions.*;

class AppearanceTest {
    @Test
    void everyBundledFamilyLoadsAndSurvivesRestoringPreferences() {
        var properties = Appearance.defaults(false).properties(true);
        for (String family : Appearance.INTERFACE_FONTS) {
            properties.put(Appearance.PREFIX + ".font", family);
            assertEquals(Appearance.bundledFamily(family), Appearance.read(properties::get, false).font().getFamily());
        }
        for (String family : Appearance.EDITOR_FONTS) {
            properties.put(Appearance.PREFIX + ".editor_font", family);
            assertEquals(family, Appearance.read(properties::get, false).codeFont().getFamily());
        }
    }

    @Test
    void everyInterfaceFamilyHasARealBoldFace() {
        var properties = Appearance.defaults(false).properties(true);
        for (String family : Appearance.INTERFACE_FONTS) {
            properties.put(Appearance.PREFIX + ".font", family);
            java.awt.Font bold = Appearance.read(properties::get, false).font().deriveFont(java.awt.Font.BOLD);
            // A synthesized bold keeps the Regular face's name; a real one is its own face. The
            // bundled names cannot collide with a copy installed on the machine.
            String bundled = Appearance.bundledFamily(family);
            assertTrue(bundled.startsWith("FeatherWand "), bundled);
            assertFalse(bundled.contains("Source"), "Adobe reserves the name Source under the OFL");
            assertEquals(bundled + " Bold", bold.getFontName(java.util.Locale.ROOT),
                    family + " should resolve bold to its bundled Bold face");
            assertEquals(bundled, bold.getFamily(java.util.Locale.ROOT));
            // The chat's Markdown styles pick fonts by family name through Swing's StyleContext.
            assertEquals(bundled + " Bold", javax.swing.text.StyleContext.getDefaultStyleContext()
                    .getFont(bundled, java.awt.Font.BOLD, 14).getFontName(java.util.Locale.ROOT));
        }
    }

    @Test
    void modeChangePersistsAndRetainsTheOtherPreferences() {
        var light = new Appearance(false, ThemeColors.ACCENT_PRESETS.get(2), "Google Sans", 15, "Geist Mono", 16,
                120, false, false, true, false, true, WorkspaceTheme.AURA_LIGHT, WorkspaceTheme.NORD);
        var properties = light.toggleMode().properties(true);
        assertEquals("true", properties.get(Appearance.PREFIX));
        var restored = Appearance.read(properties::get, false);
        assertTrue(restored.dark());
        assertEquals(light, restored.toggleMode());
    }

    @Test
    void disablingKeepsOverridesForTheNextSession() {
        var value = new Appearance(true, new Color(0x008272), "Source Sans 3", 13, "JetBrains Mono", 17,
                120, false, false, true, false, true, WorkspaceTheme.AURA_LIGHT, WorkspaceTheme.NORD);
        var properties = value.properties(false);
        assertEquals("false", properties.get(Appearance.PREFIX));
        assertEquals(value, Appearance.read(properties::get, false));
        assertEquals(16, value.font().getSize());
        assertEquals(20, value.codeFont().getSize());
        assertEquals(Appearance.bundledFamily(value.family()), value.font().getFamily());
        assertEquals(value.editorFamily(), value.codeFont().getFamily());
        assertEquals(value, value.zoomed(0).zoomed(20));
    }

    @Test
    void limitsInvalidPropertiesAndRepeatedZoomSteps() {
        var properties = Appearance.defaults(false).properties(true);
        properties.put(Appearance.PREFIX + ".size", "unknown");
        properties.put(Appearance.PREFIX + ".editor_font", "");
        properties.put(Appearance.PREFIX + ".zoom", "-100");
        properties.put(Appearance.PREFIX + ".accent", "#nothex");
        var value = Appearance.read(properties::get, true);
        assertEquals("IBM Plex Mono", value.codeFont().getFamily());
        assertEquals("FeatherWand Inter", value.font().getFamily());
        assertEquals(Appearance.MIN_ZOOM, value.zoomed(-10).zoom());
        assertEquals(Appearance.MAX_ZOOM, value.zoomed(100).zoom());
        assertEquals(Appearance.defaults(false), value.zoomed(0));
    }

    @Test
    void eachModeRemembersItsOwnTheme() {
        var properties = Appearance.defaults(false).properties(true);
        properties.put(Appearance.PREFIX + ".theme.light", "solarized-light");
        properties.put(Appearance.PREFIX + ".theme.dark", "dracula");
        var light = Appearance.read(properties::get, false);
        assertEquals(WorkspaceTheme.SOLARIZED_LIGHT, light.theme());
        assertEquals(WorkspaceTheme.DRACULA, light.toggleMode().theme());
        assertEquals(light, light.toggleMode().toggleMode());
    }

    @Test
    void unknownOrWrongModeThemesFallBackToFeatherWand() {
        var properties = Appearance.defaults(true).properties(true);
        properties.put(Appearance.PREFIX + ".theme.light", "dracula");
        properties.put(Appearance.PREFIX + ".theme.dark", "missing");
        var value = Appearance.read(properties::get, true);
        assertEquals(WorkspaceTheme.FEATHER_WAND_LIGHT, value.lightTheme());
        assertEquals(WorkspaceTheme.FEATHER_WAND_DARK, value.darkTheme());
    }
}
