package org.qainsights.jmeter.ai.gui;

import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.utils.UserPropertiesWriter;

import java.awt.Dimension;
import java.awt.Rectangle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PanelPlacementTest {
    @TempDir
    Path temp;

    @Test
    void defaultsToDockedAndIgnoresInvalidBounds() {
        assertEquals(new PanelPlacement(false, null), PanelPlacement.read(key -> null));
        for (String bounds : List.of("a,2,500,600", "0,0,500,-1", "0,0,500", "0,0,500,600,")) {
            assertEquals(new PanelPlacement(true, null),
                    PanelPlacement.read(key -> key.equals(PanelPlacement.FLOATING) ? "true" : bounds));
        }
    }

    @Test
    void writesAndRestoresFloatingAndDockedStateWithTheSameBounds() throws Exception {
        Path path = temp.resolve("user.properties");
        Rectangle saved = new Rectangle(-980, 52, 520, 620);
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties("src/test/resources/org/apache/jmeter/jmeter.properties");
        }
        Properties runtime = JMeterUtils.getJMeterProperties();
        String previousFloating = runtime.getProperty(PanelPlacement.FLOATING);
        String previousBounds = runtime.getProperty(PanelPlacement.BOUNDS);
        try {
            for (boolean floating : List.of(true, false)) {
                PanelPlacement state = new PanelPlacement(floating, saved);
                UserPropertiesWriter.apply(path, state.properties());
                Properties properties = new Properties();
                try (var input = Files.newInputStream(path)) {
                    properties.load(input);
                }
                assertEquals(state, PanelPlacement.read(properties::getProperty));
            }
        } finally {
            restore(runtime, PanelPlacement.FLOATING, previousFloating);
            restore(runtime, PanelPlacement.BOUNDS, previousBounds);
        }
    }

    private static void restore(Properties properties, String key, String value) {
        if (value == null) {
            properties.remove(key);
        } else {
            properties.setProperty(key, value);
        }
    }

    @Test
    void preservesVisibleSecondaryBoundsAndRecentersAfterMonitorIsRemoved() {
        Rectangle primary = new Rectangle(0, 24, 1440, 876);
        Rectangle second = new Rectangle(-1280, 0, 1280, 800);
        Rectangle saved = new Rectangle(-1200, 50, 500, 600);
        Rectangle fallback = new Rectangle(900, 80, 500, 600);
        assertEquals(saved, PanelPlacement.visibleBounds(saved, fallback, List.of(primary, second)));
        assertEquals(new Rectangle(470, 162, 500, 600),
                PanelPlacement.visibleBounds(saved, fallback, List.of(primary)));
        assertEquals(fallback, PanelPlacement.visibleBounds(null, fallback, List.of(primary)));
    }

    @Test
    void fitsOversizedWindowAndUsesTheScreenWithTheMostOverlap() {
        Rectangle primary = new Rectangle(0, 24, 800, 576);
        Rectangle second = new Rectangle(800, 40, 900, 720);
        assertEquals(new Rectangle(800, 40, 900, 720), PanelPlacement.visibleBounds(
                new Rectangle(730, 0, 1000, 1000), primary, List.of(primary, second)));
    }

    @Test
    void widensSavedBoundsToFitTheHeaderWithoutMovingOffScreen() {
        Rectangle screen = new Rectangle(0, 0, 850, 650);
        Rectangle saved = new Rectangle(500, 50, 350, 550);
        assertEquals(new Rectangle(370, 50, 480, 550),
                PanelPlacement.visibleBounds(saved, screen, List.of(screen), 480));
    }

    @Test
    void leavesRoomToDragTheWindowOnAHighScaleDisplay() {
        Rectangle screen = new Rectangle(10, 0, 853, 619);
        assertEquals(new Rectangle(331, 20, 512, 579),
                PanelPlacement.initialBounds(new Dimension(512, 654), screen));
    }
}
