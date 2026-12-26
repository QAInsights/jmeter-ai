package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.Color;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AppearanceTest {
    @Test
    void disablingKeepsOverridesForTheNextSession() {
        var value = new Appearance(true, new Color(0x008272), "Source Sans 3", 13, "JetBrains Mono", 17,
                120, false, false, true, false);
        var properties = value.properties(false);
        assertEquals("false", properties.get(Appearance.PREFIX));
        assertEquals(value, Appearance.read(properties::get, false));
        assertEquals(16, value.font().getSize());
        assertEquals(20, value.codeFont().getSize());
        assertEquals(value.family(), value.font().getFamily());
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
        assertEquals("Inter", value.font().getFamily());
        assertEquals(Appearance.MIN_ZOOM, value.zoomed(-10).zoom());
        assertEquals(Appearance.MAX_ZOOM, value.zoomed(100).zoom());
        assertEquals(Appearance.defaults(false), value.zoomed(0));
    }
}
