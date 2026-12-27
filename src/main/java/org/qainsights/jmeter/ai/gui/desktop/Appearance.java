package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;
import javax.swing.text.StyleContext;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

record Appearance(boolean dark, Color accent, String family, int size, String editorFamily, int editorSize,
                  int zoom, boolean compact, boolean methods, boolean guides, boolean lastRun,
                  boolean lastRunAggregate) {
    static final String PREFIX = "jmeter.ai.ui.enhanced";
    static final int MIN_ZOOM = 80;
    static final int MAX_ZOOM = 130;
    static final int ZOOM_STEP = 10;
    static final List<String> INTERFACE_FONTS = List.of("Inter", "Source Sans 3", "Google Sans", "Geist");
    static final List<String> EDITOR_FONTS = List.of("IBM Plex Mono", "JetBrains Mono", "Geist Mono");

    static Appearance defaults(boolean dark) {
        return new Appearance(dark, ThemeColors.ACCENT_PRESETS.get(0), INTERFACE_FONTS.get(0), 14, EDITOR_FONTS.get(0), 15,
                100, true, true, true, true, false);
    }

    // Base colors for Swing delegates. Feather Wand's semantic roles derive from these surfaces.
    Map<String, String> palette() {
        return Map.of("@background", dark ? "#1b1f28" : "#ffffff",
                "@foreground", dark ? "#e8eaf2" : "#182032",
                "@componentBackground", dark ? "#151921" : "#fbfcff",
                "@menuBackground", "@background",
                "Component.borderColor", dark ? "#424b5d" : "#c9d2e0",
                "Tree.background", dark ? "#141820" : "#f4f6fb",
                "TabbedPane.selectedBackground", "@background",
                "TabbedPane.tabSelectionHeight", "2");
    }

    static Appearance read(Function<String, String> properties, boolean dark) {
        Appearance base = defaults(dark);
        Function<String, String> get = key -> properties.apply(PREFIX + "." + key);
        String hex = get.apply("accent");
        Color color = hex != null && hex.matches("#[0-9a-fA-F]{6}") ? Color.decode(hex) : base.accent;
        return new Appearance(flag(get, "dark", dark), color,
                family(get.apply("font"), INTERFACE_FONTS), number(get, "size", base.size, 12, 18),
                family(get.apply("editor_font"), EDITOR_FONTS), number(get, "editor_size", base.editorSize, 11, 22),
                number(get, "zoom", 100, MIN_ZOOM, MAX_ZOOM), flag(get, "compact", true),
                flag(get, "methods", true), flag(get, "guides", true), flag(get, "last_run", true),
                flag(get, "last_run.aggregate", false));
    }

    private static boolean flag(Function<String, String> get, String key, boolean fallback) {
        String value = get.apply(key);
        return value == null ? fallback : Boolean.parseBoolean(value);
    }

    private static String family(String value, List<String> choices) {
        return value != null && choices.contains(value) ? value : choices.get(0);
    }

    private static int number(Function<String, String> get, String key, int fallback, int min, int max) {
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(get.apply(key))));
        } catch (NumberFormatException invalid) {
            return fallback;
        }
    }

    Appearance toggleMode() {
        return new Appearance(!dark, accent, family, size, editorFamily, editorSize, zoom, compact, methods, guides,
                lastRun, lastRunAggregate);
    }

    Appearance zoomed(int delta) {
        int next = delta == 0 ? 100 : Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom + delta));
        return new Appearance(dark, accent, family, size, editorFamily, editorSize, next, compact, methods, guides,
                lastRun, lastRunAggregate);
    }

    Appearance withLastRunAggregate(boolean aggregate) {
        return new Appearance(dark, accent, family, size, editorFamily, editorSize, zoom, compact, methods, guides,
                lastRun, aggregate);
    }

    LinkedHashMap<String, String> properties(boolean enabled) {
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        values.put(PREFIX, Boolean.toString(enabled));
        values.put(PREFIX + ".dark", Boolean.toString(dark));
        values.put(PREFIX + ".accent", String.format("#%06X", accent.getRGB() & 0xffffff));
        values.put(PREFIX + ".font", family);
        values.put(PREFIX + ".size", Integer.toString(size));
        values.put(PREFIX + ".editor_font", editorFamily);
        values.put(PREFIX + ".editor_size", Integer.toString(editorSize));
        values.put(PREFIX + ".zoom", Integer.toString(zoom));
        values.put(PREFIX + ".compact", Boolean.toString(compact));
        values.put(PREFIX + ".methods", Boolean.toString(methods));
        values.put(PREFIX + ".guides", Boolean.toString(guides));
        values.put(PREFIX + ".last_run", Boolean.toString(lastRun));
        values.put(PREFIX + ".last_run.aggregate", Boolean.toString(lastRunAggregate));
        return values;
    }

    int scale(int pixels) {
        return Math.round(pixels * zoom / 100f);
    }

    int rowHeight() {
        return scale((compact ? UiTokens.COMPACT_CONTROL_HEIGHT : UiTokens.CONTROL_HEIGHT) + Math.max(0, size - 14));
    }

    Font font() {
        return font(family, size);
    }

    Font codeFont() {
        return font(editorFamily, editorSize);
    }

    private Font font(String name, int points) {
        return Fonts.CONTEXT.getFont(name, Font.PLAIN, scale(points));
    }

    // Register only on first use. Swing's StyleContext provides composite font
    // fallback for localized menus and test plans that mix writing systems.
    private static final class Fonts {
        static final StyleContext CONTEXT = new StyleContext();

        static {
            var environment = GraphicsEnvironment.getLocalGraphicsEnvironment();
            for (String family : Stream.concat(INTERFACE_FONTS.stream(), EDITOR_FONTS.stream()).toList()) {
                String path = "/org/qainsights/jmeter/ai/fonts/" + family.replace(" ", "") + ".ttf";
                try (var stream = Appearance.class.getResourceAsStream(path)) {
                    if (stream != null) environment.registerFont(Font.createFont(Font.TRUETYPE_FONT, stream));
                } catch (IOException | java.awt.FontFormatException ignored) {
                    // Swing falls back to the installed family or the platform default.
                }
            }
        }
    }
}
