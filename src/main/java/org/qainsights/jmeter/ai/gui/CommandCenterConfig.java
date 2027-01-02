package org.qainsights.jmeter.ai.gui;

import java.awt.Toolkit;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import javax.swing.KeyStroke;
import org.apache.jmeter.util.JMeterUtils;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Configuration and preferences for the unified Feather Wand Command Center (Super Key).
 * <p>
 * Enabled by default ({@value #ENABLED_KEY}) and configurable live from Settings or
 * {@code user.properties}, with backward-compatible fallback to legacy {@code superkey.*} properties.
 */
final class CommandCenterConfig {

    private static final Logger log = LoggerFactory.getLogger(CommandCenterConfig.class);

    static final String ENABLED_KEY = "jmeter.ai.commandcenter.enabled";
    static final String STYLE_KEY = "jmeter.ai.commandcenter.style";
    static final String OPEN_MODE_KEY = "jmeter.ai.commandcenter.open_mode";
    static final String WIDTH_KEY = "jmeter.ai.commandcenter.width";
    static final String SHORTCUT_KEY = "jmeter.ai.commandcenter.shortcut";
    static final String EXACT_SHORTCUT_PREFIX = "exact:";
    static final String ALIASES_KEY = "jmeter.ai.commandcenter.aliases";
    static final String TOOLBAR_KEY = "jmeter.ai.commandcenter.toolbar";

    private static final String LEGACY_STYLE_KEY = "superkey.dialog.style";
    private static final String LEGACY_SHORTCUT_KEY = "jmeter.superkey.custom.shortcut";
    private static final String LEGACY_CUSTOM_KEY = "jmeter.superkey.custom";
    private static final String LEGACY_SHORTCUTS_KEY = "jmeter.superkey.shortcuts";
    private static final String STANDALONE_SUPERKEY_CLASS =
            "io.github.naveenkumar.jmeter.superkey.SuperKeyMenuCreator";

    /** Initial view state when the unified Command Center opens. */
    enum OpenMode {
        BLANK("blank", "Blank (launcher only)"),
        RECENT("recent", "Recent searches"),
        EXPANDED("expanded", "Expanded (all commands)");

        final String value;
        final String label;

        OpenMode(String value, String label) {
            this.value = value;
            this.label = label;
        }

        static OpenMode fromProperty(String raw) {
            if (raw == null || raw.isBlank()) {
                return BLANK;
            }
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "recent" -> RECENT;
                case "expanded" -> EXPANDED;
                case "blank" -> BLANK;
                default -> BLANK;
            };
        }

        static OpenMode configured() {
            return fromProperty(AiConfig.getProperty(OPEN_MODE_KEY, ""));
        }
    }

    /** Visual presentation style for the Command Center dialog (ported from SuperKey Pro). */
    enum DialogStyle {
        FLOATING_SHADOW("floating_shadow", "Floating (shadow)"),
        PILL("pill", "Pill (Spotlight)"),
        SHARP("sharp", "Sharp (classic)");

        final String value;
        final String label;

        DialogStyle(String value, String label) {
            this.value = value;
            this.label = label;
        }

        static DialogStyle fromProperty(String raw) {
            if (raw == null || raw.isBlank()) {
                return FLOATING_SHADOW;
            }
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "sharp" -> SHARP;
                case "pill" -> PILL;
                case "floating_shadow", "floating", "default" -> FLOATING_SHADOW;
                default -> FLOATING_SHADOW;
            };
        }

        static DialogStyle configured() {
            String value = AiConfig.getProperty(STYLE_KEY, "");
            if (value == null || value.isBlank()) {
                value = AiConfig.getProperty(LEGACY_STYLE_KEY, "");
            }
            return fromProperty(value);
        }
    }

    /**
     * How wide Super Key opens at 100% zoom. Each size grows with zoom up to 150% of its base, so
     * the three stay distinct at every zoom. This is not the plain palette used when Super Key is off.
     */
    enum SuperKeyWidth {
        COMPACT("compact", "Compact (440 px)", 440),
        DEFAULT("default", "Default (600 px)", 600),
        WIDE("wide", "Wide (720 px)", 720);

        static final float MAX_ZOOM = 1.5f;

        final String value;
        final String label;
        final int basePixels;

        SuperKeyWidth(String value, String label, int basePixels) {
            this.value = value;
            this.label = label;
            this.basePixels = basePixels;
        }

        int maxPixels() {
            return Math.round(basePixels * MAX_ZOOM);
        }

        static SuperKeyWidth fromProperty(String raw) {
            if (raw == null || raw.isBlank()) {
                return DEFAULT;
            }
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "compact" -> COMPACT;
                case "wide" -> WIDE;
                default -> DEFAULT;
            };
        }

        static SuperKeyWidth configured() {
            return fromProperty(AiConfig.getProperty(WIDTH_KEY, ""));
        }
    }

    private static final Map<String, String> DEFAULT_ALIASES = buildDefaultAliases();

    private CommandCenterConfig() {
    }

    static boolean isEnabled() {
        return Boolean.parseBoolean(AiConfig.getProperty(ENABLED_KEY, "true"));
    }

    static boolean isToolbarButtonEnabled() {
        return Boolean.parseBoolean(AiConfig.getProperty(TOOLBAR_KEY, "true"));
    }

    static DialogStyle dialogStyle() {
        return DialogStyle.configured();
    }

    static OpenMode openMode() {
        return OpenMode.configured();
    }

    static SuperKeyWidth superKeyWidth() {
        return SuperKeyWidth.configured();
    }

    /** Serializes a KeyStroke to portable property syntax (e.g. {@code ctrl+shift+k}). */
    static String toPropertyString(KeyStroke stroke) {
        if (stroke == null) {
            return "";
        }
        int mod = stroke.getModifiers();
        StringBuilder sb = new StringBuilder();
        if ((mod & (InputEvent.CTRL_DOWN_MASK | InputEvent.CTRL_MASK)) != 0) sb.append("ctrl+");
        if ((mod & (InputEvent.META_DOWN_MASK | InputEvent.META_MASK)) != 0) sb.append("cmd+");
        if ((mod & (InputEvent.ALT_DOWN_MASK | InputEvent.ALT_MASK)) != 0) sb.append("alt+");
        if ((mod & (InputEvent.SHIFT_DOWN_MASK | InputEvent.SHIFT_MASK)) != 0) sb.append("shift+");
        sb.append(keyToken(stroke.getKeyCode()));
        return sb.toString();
    }

    /**
     * Serializes the key in the same VK_* token vocabulary accepted by
     * {@link KeyStroke#getKeyStroke(String)}. {@link KeyEvent#getKeyText(int)} is display text
     * ("NumPad-1", "Print Screen") and does not round-trip through the parser.
     */
    private static String keyToken(int keyCode) {
        if (keyCode == KeyEvent.VK_COMMA) {
            return ",";
        }
        for (Field field : KeyEvent.class.getFields()) {
            if (!field.getName().startsWith("VK_") || field.getType() != int.class) {
                continue;
            }
            try {
                if (field.getInt(null) == keyCode) {
                    return field.getName().substring(3).toLowerCase(Locale.ROOT);
                }
            } catch (IllegalAccessException ignored) {
                // Fall through to display-text normalization.
            }
        }
        return KeyEvent.getKeyText(keyCode).toLowerCase(Locale.ROOT)
                .replace("numpad-", "numpad")
                .replace("numpad ", "")
                .replace(" ", "")
                .replace("-", "");
    }

    /** True when the standalone SuperKey plugin JAR is also loaded on the classpath. */
    static boolean isStandaloneSuperKeyPresent() {
        try {
            Class.forName(STANDALONE_SUPERKEY_CLASS, false, CommandCenterConfig.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    /** Returns the configured global shortcut, falling back to Ctrl+K / ⌘K. */
    static KeyStroke globalShortcut() {
        boolean isMac = FeatherWandToolbar.isMac();
        String configured = AiConfig.getProperty(SHORTCUT_KEY, "");
        if (configured != null && !configured.isBlank()) {
            KeyStroke configuredStroke = configuredShortcut(configured, isMac);
            if (configuredStroke != null) {
                return configuredStroke;
            }
            return defaultShortcut(isMac);
        }
        return standaloneShortcut();
    }

    /** The shortcut of the separate Super Key plugin. Feather Wand starts from it until one is recorded here. */
    static KeyStroke standaloneShortcut() {
        boolean isMac = FeatherWandToolbar.isMac();
        String legacy = AiConfig.getProperty(LEGACY_SHORTCUT_KEY, "");
        if ((legacy == null || legacy.isBlank())) {
            String legacyCustom = AiConfig.getProperty(LEGACY_CUSTOM_KEY, "");
            if (legacyCustom != null && !legacyCustom.isBlank() && !legacyCustom.contains(",")) {
                legacy = legacyCustom;
            }
        }
        KeyStroke parsed = parseShortcut(legacy, isMac);
        if (parsed != null) {
            return parsed;
        }
        return defaultShortcut(isMac);
    }

    /**
     * Recorded shortcuts carry an exact prefix because they mean the physical keys pressed.
     * Plain hand-written values remain portable: ctrl means Command on macOS and vice versa.
     */
    static KeyStroke configuredShortcut(String configured, boolean isMac) {
        if (configured == null || configured.isBlank()) {
            return null;
        }
        String trimmed = configured.strip();
        if (trimmed.toLowerCase(Locale.ROOT).startsWith(EXACT_SHORTCUT_PREFIX)) {
            return parseShortcutExact(trimmed.substring(EXACT_SHORTCUT_PREFIX.length()));
        }
        return parseShortcut(trimmed, isMac);
    }

    static KeyStroke defaultShortcut(boolean isMac) {
        int mask = isMac ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK;
        return KeyStroke.getKeyStroke(KeyEvent.VK_K, mask);
    }

    /**
     * Parses a legacy portable shortcut like {@code ctrl+k}, {@code cmd+shift+k}, or {@code ctrl+,}
     * with OS-aware smart-swapping between {@code cmd} and {@code ctrl}.
     */
    static KeyStroke parseShortcut(String raw, boolean isMac) {
        String normalized = normalizeShortcut(raw);
        if (normalized == null) {
            return null;
        }
        if (isMac) {
            normalized = normalized
                    .replace("control", "meta")
                    .replace("ctrl", "meta")
                    .replace("cmd", "meta");
        } else {
            normalized = normalized
                    .replace("cmd", "ctrl")
                    .replace("meta", "ctrl");
        }
        return parseNormalizedShortcut(raw, normalized);
    }

    /** Parses a shortcut recorded on this machine without legacy cross-platform modifier swapping. */
    static KeyStroke parseShortcutExact(String raw) {
        String normalized = normalizeShortcut(raw);
        if (normalized == null) {
            return null;
        }
        normalized = normalized
                .replace("control", "ctrl")
                .replace("cmd", "meta");
        return parseNormalizedShortcut(raw, normalized);
    }

    private static String normalizeShortcut(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.trim().toLowerCase(Locale.ROOT)
                .replace("+", " ")
                .replace(",", " COMMA")
                .replaceAll("\\s+", " ");
    }

    private static KeyStroke parseNormalizedShortcut(String raw, String normalized) {
        // KeyStroke.getKeyStroke requires uppercase key tokens (e.g. "ctrl K", "meta shift P").
        String[] parts = normalized.split(" ");
        StringBuilder spec = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            String token = parts[i];
            if (token.isEmpty()) {
                continue;
            }
            if (spec.length() > 0) {
                spec.append(' ');
            }
            if (i == parts.length - 1) {
                spec.append(token.toUpperCase(Locale.ROOT));
            } else {
                spec.append(token);
            }
        }
        KeyStroke stroke = KeyStroke.getKeyStroke(spec.toString());
        if (stroke == null) {
            log.warn("Could not parse Command Center shortcut '{}'; using default", raw);
        }
        return stroke;
    }

    /** Formats a KeyStroke for keycap pills and tooltips (e.g. {@code ⌘K} or {@code Ctrl+K}). */
    static String formatShortcut(KeyStroke stroke, boolean isMac) {
        if (stroke == null) {
            return isMac ? "\u2318K" : "Ctrl+K";
        }
        int mod = stroke.getModifiers();
        String key = KeyEvent.getKeyText(stroke.getKeyCode());
        if (isMac) {
            StringBuilder sb = new StringBuilder();
            if ((mod & InputEvent.CTRL_DOWN_MASK) != 0 || (mod & InputEvent.CTRL_MASK) != 0) sb.append('\u2303');
            if ((mod & InputEvent.ALT_DOWN_MASK) != 0 || (mod & InputEvent.ALT_MASK) != 0) sb.append('\u2325');
            if ((mod & InputEvent.SHIFT_DOWN_MASK) != 0 || (mod & InputEvent.SHIFT_MASK) != 0) sb.append('\u21E7');
            if ((mod & InputEvent.META_DOWN_MASK) != 0 || (mod & InputEvent.META_MASK) != 0) sb.append('\u2318');
            sb.append(key);
            return sb.toString();
        }
        StringBuilder sb = new StringBuilder();
        if ((mod & InputEvent.CTRL_DOWN_MASK) != 0 || (mod & InputEvent.CTRL_MASK) != 0) sb.append("Ctrl+");
        if ((mod & InputEvent.ALT_DOWN_MASK) != 0 || (mod & InputEvent.ALT_MASK) != 0) sb.append("Alt+");
        if ((mod & InputEvent.SHIFT_DOWN_MASK) != 0 || (mod & InputEvent.SHIFT_MASK) != 0) sb.append("Shift+");
        if ((mod & InputEvent.META_DOWN_MASK) != 0 || (mod & InputEvent.META_MASK) != 0) sb.append("Meta+");
        sb.append(key);
        return sb.toString();
    }

    static String shortcutHint() {
        boolean isMac = FeatherWandToolbar.isMac();
        return formatShortcut(globalShortcut(), isMac);
    }

    /**
     * Loads search aliases combining built-in JMeter shorthands with user-configured pairs
     * from {@code jmeter.ai.commandcenter.aliases} and legacy {@code jmeter.superkey.*} properties.
     */
    static Map<String, String> loadAliases() {
        Map<String, String> aliases = new LinkedHashMap<>(DEFAULT_ALIASES);
        parseAliasesInto(AiConfig.getProperty(LEGACY_SHORTCUTS_KEY, ""), aliases);
        String legacyCustom = AiConfig.getProperty(LEGACY_CUSTOM_KEY, "");
        if (legacyCustom != null && legacyCustom.contains(",")) {
            parseAliasesInto(legacyCustom, aliases);
        }
        Properties jmeterProps = JMeterUtils.getJMeterProperties();
        if (jmeterProps != null) {
            for (Map.Entry<Object, Object> entry : jmeterProps.entrySet()) {
                String k = String.valueOf(entry.getKey()).trim();
                if (k.startsWith("jmeter.superkey.shortcut")) {
                    parseAliasesInto(String.valueOf(entry.getValue()), aliases);
                }
            }
        }
        parseAliasesInto(AiConfig.getProperty(ALIASES_KEY, ""), aliases);
        return aliases;
    }

    static void parseAliasesInto(String raw, Map<String, String> target) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        for (String pair : raw.split(";")) {
            String[] parts = pair.split(",", 2);
            if (parts.length == 2) {
                String alias = parts[0].trim().toLowerCase(Locale.ROOT);
                String expansion = parts[1].trim().toLowerCase(Locale.ROOT);
                if (!alias.isEmpty() && !expansion.isEmpty()) {
                    target.put(alias, expansion);
                }
            }
        }
    }

    private static Map<String, String> buildDefaultAliases() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("tg", "thread group");
        map.put("http", "http request");
        map.put("csv", "csv data set config");
        map.put("vrt", "view results tree");
        map.put("agg", "aggregate report");
        map.put("sr", "summary report");
        map.put("ra", "response assertion");
        map.put("json", "json extractor");
        map.put("jpath", "json path assertion");
        map.put("regex", "regular expression extractor");
        map.put("jsr", "jsr223");
        map.put("hdr", "http header manager");
        map.put("cookie", "http cookie manager");
        map.put("cache", "http cache manager");
        map.put("tx", "transaction controller");
        map.put("ct", "constant timer");
        map.put("urt", "uniform random timer");
        map.put("udv", "user defined variables");
        map.put("debug", "debug sampler");
        return Map.copyOf(map);
    }

    /** Returns the live runtime property, distinguishing an absent value from an empty one. */
    static String runtimeProperty(String key) {
        java.util.Properties props = JMeterUtils.getJMeterProperties();
        return props != null && props.containsKey(key) ? props.getProperty(key) : null;
    }

    /** Restores a live runtime property after a failed persistence write. */
    static void restoreRuntimeProperty(String key, String previousValue) {
        java.util.Properties props = JMeterUtils.getJMeterProperties();
        if (props == null) {
            return;
        }
        if (previousValue == null) {
            props.remove(key);
        } else {
            JMeterUtils.setProperty(key, previousValue);
        }
    }

    /** Convenience mask matching current OS menu shortcut key. */
    static int menuShortcutMask() {
        try {
            return Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        } catch (RuntimeException e) {
            return FeatherWandToolbar.isMac() ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK;
        }
    }
}
