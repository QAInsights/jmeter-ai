package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;
import javax.swing.text.StyleContext;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

record Appearance(boolean dark, Color accent, String family, int size, String editorFamily, int editorSize,
                  int zoom, boolean compact, boolean methods, boolean guides, boolean lastRun,
                  boolean lastRunAggregate, WorkspaceTheme lightTheme, WorkspaceTheme darkTheme) {
    static final String PREFIX = "jmeter.ai.ui.enhanced";
    static final int MIN_ZOOM = 80;
    static final int MAX_ZOOM = 130;
    static final int ZOOM_STEP = 10;
    static final int MAX_EDITOR_SIZE = 22;
    static final List<String> INTERFACE_FONTS = List.of("Inter", "Source Sans 3", "Google Sans", "Geist");
    static final List<String> EDITOR_FONTS = List.of("IBM Plex Mono", "JetBrains Mono", "Geist Mono");

    static Appearance defaults(boolean dark) {
        return new Appearance(dark, ThemeColors.ACCENT_PRESETS.get(0), INTERFACE_FONTS.get(0), 14, EDITOR_FONTS.get(0), 15,
                100, true, true, true, true, false, WorkspaceTheme.FEATHER_WAND_LIGHT, WorkspaceTheme.FEATHER_WAND_DARK);
    }

    /** Each mode keeps its own theme, so the mode button switches between the two choices. */
    WorkspaceTheme theme() {
        return dark ? darkTheme : lightTheme;
    }

    static Appearance read(Function<String, String> properties, boolean dark) {
        Appearance base = defaults(dark);
        Function<String, String> get = key -> properties.apply(PREFIX + "." + key);
        String hex = get.apply("accent");
        Color color = hex != null && hex.matches("#[0-9a-fA-F]{6}") ? Color.decode(hex) : base.accent;
        return new Appearance(flag(get, "dark", dark), color,
                family(get.apply("font"), INTERFACE_FONTS), number(get, "size", base.size, 12, 18),
                family(get.apply("editor_font"), EDITOR_FONTS), number(get, "editor_size", base.editorSize, 11, MAX_EDITOR_SIZE),
                number(get, "zoom", 100, MIN_ZOOM, MAX_ZOOM), flag(get, "compact", true),
                flag(get, "methods", true), flag(get, "guides", true), flag(get, "last_run", true),
                flag(get, "last_run.aggregate", false),
                WorkspaceTheme.find(get.apply("theme.light"), false), WorkspaceTheme.find(get.apply("theme.dark"), true));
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
                lastRun, lastRunAggregate, lightTheme, darkTheme);
    }

    Appearance zoomed(int delta) {
        int next = delta == 0 ? 100 : Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom + delta));
        return new Appearance(dark, accent, family, size, editorFamily, editorSize, next, compact, methods, guides,
                lastRun, lastRunAggregate, lightTheme, darkTheme);
    }

    Appearance withLastRunAggregate(boolean aggregate) {
        return new Appearance(dark, accent, family, size, editorFamily, editorSize, zoom, compact, methods, guides,
                lastRun, aggregate, lightTheme, darkTheme);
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
        values.put(PREFIX + ".theme.light", lightTheme.id);
        values.put(PREFIX + ".theme.dark", darkTheme.id);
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
        return Fonts.CONTEXT.getFont(Fonts.family(name), Font.PLAIN, scale(points));
    }

    /**
     * The family name a bundled interface font is registered under. The bundled copies carry their
     * own names so that a copy of the same family installed on the machine (often Regular only)
     * cannot replace them, and take away the bundled Bold. Settings and the font picker keep the
     * public names. Source Sans 3 is renamed without "Source", which Adobe reserves under the OFL.
     */
    static String bundledFamily(String name) {
        return switch (name) {
            case "Inter", "Geist", "Google Sans" -> "FeatherWand " + name;
            case "Source Sans 3" -> "FeatherWand Sans";
            default -> name;
        };
    }

    // Register only on first use. Swing's StyleContext provides composite font
    // fallback for localized menus and test plans that mix writing systems.
    //
    // Each interface family also ships a real Bold face. Java cannot pick a weight from a variable
    // font and has no bold for a Regular-only family, so without it every bold label is smeared
    // from Regular: heavier strokes with Regular spacing, which makes letters crowd together.
    private static final class Fonts {
        static final StyleContext CONTEXT = new StyleContext();
        static final java.util.Set<String> AVAILABLE;

        static {
            var environment = GraphicsEnvironment.getLocalGraphicsEnvironment();
            for (String family : Stream.concat(INTERFACE_FONTS.stream(), EDITOR_FONTS.stream()).toList()) {
                for (String face : List.of("", "-Bold")) {
                    register(environment, "/org/qainsights/jmeter/ai/fonts/" + family.replace(" ", "") + face + ".ttf");
                }
            }
            AVAILABLE = java.util.Set.of(environment.getAvailableFontFamilyNames(java.util.Locale.ROOT));
        }

        /** The bundled family, or the public name when the bundled file could not be registered. */
        static String family(String name) {
            String bundled = bundledFamily(name);
            return AVAILABLE.contains(bundled) ? bundled : name;
        }

        private static void register(GraphicsEnvironment environment, String path) {
            try (var stream = Appearance.class.getResourceAsStream(path)) {
                if (stream != null) environment.registerFont(Font.createFont(Font.TRUETYPE_FONT, stream));
            } catch (IOException | java.awt.FontFormatException ignored) {
                // Fonts.family then falls back to an installed copy or the platform default.
            }
        }
    }
}
