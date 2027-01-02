package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import javax.swing.Icon;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.utils.AiConfig;

/**
 * Optional tools that can appear in the main window's top-right menu bar. The persisted order is the
 * left-to-right order shown in Settings; hidden tools remain in that order so
 * turning one back on does not move it somewhere unexpected.
 */
public enum HeaderShortcut {
    CLI("cli", "AI CLI Terminal", "Show or hide the AI CLI terminal.", size -> BrandLogo.toolIcon("terminal", size)),
    MCP("mcp", "MCP Server", "View MCP server status and available tools.", SettingsIcon.SERVER::at),
    CHAOS("chaos", "Chaos Test", "Create and run a chaos test.", SettingsIcon.CHAOS::at),
    WORKLOAD("workload", "Workload Designer", "Design and preview a workload.",
            size -> BrandLogo.toolIcon("load", size)),
    ENHANCED_UI("enhanced", "Enhanced UI", "Turn JMeter's enhanced workspace on or off.", SettingsIcon.ENHANCED_UI::at),
    THEME("theme", "Light/Dark mode", "Switch light/dark mode, turning on Enhanced UI if needed.",
            SettingsIcon.DARK_MODE::at),
    APPEARANCE("appearance", "Appearance", "Customize themes, fonts, and zoom.", SettingsIcon.APPEARANCE::at),
    SETTINGS("settings", "Settings", "Open Feather Wand preferences.", SettingsIcon.SETTINGS::at);

    static final String ORDER_KEY = "jmeter.ai.ui.header.shortcuts.order";
    static final String HIDDEN_KEY = "jmeter.ai.ui.header.shortcuts.hidden";
    static final int ICON_SIZE = 18;
    static final List<HeaderShortcut> DEFAULT_ORDER = List.of(values());
    /** A new install shows these. The Feather Wand menu holds every tool. */
    static final Set<HeaderShortcut> DEFAULT_VISIBLE = Set.of(WORKLOAD, THEME, SETTINGS);
    /** Saved when nothing is hidden, so a full header is not mistaken for one never set up. */
    private static final String NONE_HIDDEN = "none";

    private final String id;
    private final String title;
    private final String description;
    private final IntFunction<Icon> icon;

    HeaderShortcut(String id, String title, String description, IntFunction<Icon> icon) {
        this.id = id;
        this.title = title;
        this.description = description;
        this.icon = icon;
    }

    String id() {
        return id;
    }

    String title() {
        return title;
    }

    String description() {
        return description;
    }

    /** The icon reflects the action the button performs right now. */
    Icon icon(int size) {
        int pixels = Math.round(size * UiTokens.zoom());
        if (this == THEME && darkMode()) {
            return SettingsIcon.LIGHT_MODE.at(pixels);
        }
        return this == ENHANCED_UI && enhancedUiEnabled()
                ? SettingsIcon.ENHANCED_UI.on(pixels) : icon.apply(Math.max(1, pixels));
    }

    String tooltip() {
        if (this == ENHANCED_UI) {
            return enhancedUiEnabled() ? "Turn off Enhanced UI" : "Turn on Enhanced UI";
        }
        if (this == THEME) {
            if (!enhancedUiEnabled()) {
                return darkMode() ? "Turn on Enhanced UI and switch to light mode"
                        : "Turn on Enhanced UI and switch to dark mode";
            }
            return darkMode() ? "Switch to light mode" : "Switch to dark mode";
        }
        return switch (this) {
            case CLI -> "Toggle AI CLI Terminal";
            case MCP -> "Open MCP Server";
            case CHAOS -> "Open Chaos Test";
            case WORKLOAD -> "Open Workload Designer";
            case APPEARANCE -> enhancedUiEnabled()
                    ? "Open Appearance" : "Turn on Enhanced UI to customize appearance";
            case SETTINGS -> "Open Settings";
            default -> title;
        };
    }

    private static boolean enhancedUiEnabled() {
        var ui = org.qainsights.jmeter.ai.gui.desktop.EnhancedUi.current();
        return ui != null && ui.isEnabled();
    }

    private static boolean darkMode() {
        var ui = org.qainsights.jmeter.ai.gui.desktop.EnhancedUi.current();
        return ui != null ? ui.isDark() : ThemeColors.isDark();
    }

    /** One immutable snapshot of the user's header layout. */
    record State(List<HeaderShortcut> order, Set<HeaderShortcut> hidden) {
        State {
            order = List.copyOf(order);
            hidden = hidden.isEmpty() ? Set.of() : Set.copyOf(hidden);
        }

        static State defaults() {
            return new State(DEFAULT_ORDER, DEFAULT_ORDER.stream()
                    .filter(shortcut -> !DEFAULT_VISIBLE.contains(shortcut)).collect(Collectors.toSet()));
        }

        List<HeaderShortcut> visible() {
            return order.stream().filter(shortcut -> !hidden.contains(shortcut)).toList();
        }

        boolean isVisible(HeaderShortcut shortcut) {
            return !hidden.contains(shortcut);
        }

        State withVisibility(HeaderShortcut shortcut, boolean visible) {
            EnumSet<HeaderShortcut> next = hidden.isEmpty()
                    ? EnumSet.noneOf(HeaderShortcut.class) : EnumSet.copyOf(hidden);
            if (visible) {
                next.remove(shortcut);
            } else {
                next.add(shortcut);
            }
            return new State(order, next);
        }

        State move(int from, int to) {
            if (from < 0 || from >= order.size() || to < 0 || to >= order.size() || from == to) {
                return this;
            }
            List<HeaderShortcut> next = new ArrayList<>(order);
            next.add(to, next.remove(from));
            return new State(next, hidden);
        }

        State withOrder(List<HeaderShortcut> nextOrder) {
            return new State(nextOrder, hidden);
        }

        String orderValue() {
            return order.stream().map(HeaderShortcut::id).collect(Collectors.joining(","));
        }

        String hiddenValue() {
            return hidden.isEmpty() ? NONE_HIDDEN : order.stream().filter(hidden::contains)
                    .map(HeaderShortcut::id).collect(Collectors.joining(","));
        }
    }

    static State load() {
        return parse(AiConfig.getProperty(ORDER_KEY, ""), AiConfig.getProperty(HIDDEN_KEY, ""));
    }

    /** Unknown and duplicate ids are ignored; new shortcuts are appended in their default order. */
    static State parse(String orderValue, String hiddenValue) {
        if ((orderValue == null || orderValue.isBlank()) && (hiddenValue == null || hiddenValue.isBlank())) {
            return State.defaults();
        }
        LinkedHashSet<HeaderShortcut> order = new LinkedHashSet<>();
        if (orderValue != null) {
            for (String token : orderValue.split(",")) {
                byName(token).ifPresent(order::add);
            }
        }
        order.addAll(DEFAULT_ORDER);
        EnumSet<HeaderShortcut> hidden = EnumSet.noneOf(HeaderShortcut.class);
        if (hiddenValue != null) {
            for (String token : hiddenValue.split(",")) {
                byName(token).ifPresent(hidden::add);
            }
        }
        return new State(List.copyOf(order), hidden);
    }

    static boolean save(Component noticeParent, Path propertiesPath, State state) {
        java.util.LinkedHashMap<String, String> values = new java.util.LinkedHashMap<>();
        values.put(ORDER_KEY, state.orderValue());
        values.put(HIDDEN_KEY, state.hiddenValue());
        return SettingsControls.save(noticeParent, propertiesPath, values);
    }

    private static java.util.Optional<HeaderShortcut> byName(String value) {
        if (value == null) {
            return java.util.Optional.empty();
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        for (HeaderShortcut shortcut : values()) {
            if (shortcut.id.equals(normalized)) {
                return java.util.Optional.of(shortcut);
            }
        }
        return java.util.Optional.empty();
    }
}
