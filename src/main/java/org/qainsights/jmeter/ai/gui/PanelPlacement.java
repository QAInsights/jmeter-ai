package org.qainsights.jmeter.ai.gui;

import org.qainsights.jmeter.ai.gui.theme.UiTokens;

import java.awt.Dimension;
import java.awt.Rectangle;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Function;

record PanelPlacement(boolean floating, Rectangle bounds) {
    static final String FLOATING = "jmeter.ai.panel.floating";
    static final String BOUNDS = "jmeter.ai.panel.floating.bounds";

    static PanelPlacement read(Function<String, String> properties) {
        return new PanelPlacement(Boolean.parseBoolean(properties.apply(FLOATING)),
                readBounds(properties.apply(BOUNDS)));
    }

    private static Rectangle readBounds(String value) {
        String[] fields = value == null ? new String[0] : value.split(",", -1);
        if (fields.length == 4) {
            try {
                Rectangle bounds = new Rectangle(Integer.parseInt(fields[0].trim()),
                        Integer.parseInt(fields[1].trim()), Integer.parseInt(fields[2].trim()),
                        Integer.parseInt(fields[3].trim()));
                if (bounds.width > 0 && bounds.height > 0) {
                    return bounds;
                }
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    LinkedHashMap<String, String> properties() {
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        values.put(FLOATING, Boolean.toString(floating));
        if (bounds != null) {
            values.put(BOUNDS, bounds.x + "," + bounds.y + "," + bounds.width + "," + bounds.height);
        }
        return values;
    }

    static Rectangle initialBounds(Dimension preferred, Rectangle screen) {
        int margin = UiTokens.SPACE_5;
        int width = Math.min(preferred.width, Math.max(1, screen.width - 2 * margin));
        int height = Math.min(preferred.height, Math.max(1, screen.height - 2 * margin));
        int rightGap = Math.min(margin, (screen.width - width) / 2);
        return new Rectangle(screen.x + screen.width - width - rightGap,
                screen.y + (screen.height - height) / 2, width, height);
    }

    static Rectangle visibleBounds(Rectangle saved, Rectangle fallback, List<Rectangle> screens) {
        return visibleBounds(saved, fallback, screens, 1);
    }

    static Rectangle visibleBounds(Rectangle saved, Rectangle fallback, List<Rectangle> screens, int minimumWidth) {
        Rectangle desired = saved == null ? fallback : saved;
        Rectangle screen = screens.get(0);
        long largest = 0;
        for (Rectangle candidate : screens) {
            Rectangle overlap = desired.intersection(candidate);
            if (!overlap.isEmpty()) {
                long area = (long) overlap.width * overlap.height;
                if (area > largest) {
                    largest = area;
                    screen = candidate;
                }
            }
        }
        int width = Math.max(minimumWidth, Math.min(desired.width, screen.width));
        int height = Math.min(desired.height, screen.height);
        int x = largest == 0 ? screen.x + Math.max(0, (screen.width - width) / 2)
                : Math.max(screen.x, Math.min(desired.x, screen.x + screen.width - width));
        int y = largest == 0 ? screen.y + (screen.height - height) / 2
                : Math.max(screen.y, Math.min(desired.y, screen.y + screen.height - height));
        return new Rectangle(x, y, width, height);
    }
}
