package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.Color;
import java.util.HashSet;
import java.util.Map;
import javax.swing.LookAndFeel;
import javax.swing.UIManager;
import org.fife.ui.rsyntaxtextarea.Style;
import org.fife.ui.rsyntaxtextarea.Theme;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

import static org.junit.jupiter.api.Assertions.*;

class WorkspaceThemeTest {
    private LookAndFeel original;

    @BeforeEach
    void rememberLookAndFeel() {
        original = UIManager.getLookAndFeel();
    }

    @AfterEach
    void restoreLookAndFeel() throws Exception {
        UIManager.setLookAndFeel(original);
    }

    @ParameterizedTest
    @EnumSource(WorkspaceTheme.class)
    void themeMatchesItsModeAndKeepsTextReadable(WorkspaceTheme theme) throws Exception {
        apply(theme, ThemeColors.ACCENT_PRESETS.get(0));
        assertEquals(theme.dark, ThemeColors.isDark());
        for (String prefix : new String[]{"Label", "Tree", "Table", "TableHeader", "List", "MenuBar", "Menu", "MenuItem",
                "Button", "CheckBox", "ComboBox", "TextField", "TextArea", "TabbedPane", "ToolTip"}) {
            readable(prefix + ".foreground", prefix + ".background", 4.5);
        }
        for (String prefix : new String[]{"Tree", "Table", "List", "Menu", "MenuItem", "TextField", "ComboBox"}) {
            readable(prefix + ".selectionForeground", prefix + ".selectionBackground", 4.5);
        }
        for (String prefix : theme.takesAccent() ? new String[0] : new String[]{"Button.", "Button.default."}) {
            boolean gradient = UIManager.getColor(prefix + "startBackground") != null;
            readable(prefix + "foreground", prefix + (gradient ? "startBackground" : "background"), 4.5);
            for (String state : new String[]{"focused", "hover", "pressed"}) {
                if (UIManager.getColor(prefix + state + "Background") == null) continue;
                boolean own = UIManager.getColor(prefix + state + "Foreground") != null;
                readable(prefix + (own ? state + "Foreground" : "foreground"), prefix + state + "Background", 4.5);
            }
        }
        readable("Label.disabledForeground", "Panel.background", theme.takesAccent() ? 2 : 3);
        readable("Component.borderColor", "Panel.background", 1.5);
        for (String surface : new String[]{"Panel.background", "TextPane.background", "Tree.background"}) {
            readable("FeatherWand.accent", surface, 4.5);
        }
    }

    @ParameterizedTest
    @EnumSource(WorkspaceTheme.class)
    void codeStaysReadableInEveryTheme(WorkspaceTheme theme) throws Exception {
        apply(theme, ThemeColors.ACCENT_PRESETS.get(0));
        String file = "/org/fife/ui/rsyntaxtextarea/themes/" + (theme.dark ? "dark" : "default") + ".xml";
        try (var stream = Theme.class.getResourceAsStream(file)) {
            Theme code = Theme.load(stream);
            code.bgColor = ThemeColors.codeBackground();
            NativeEditors.readableCode(code);
            for (Style token : code.scheme.getStyles()) {
                if (token == null || token.foreground == null) continue;
                Color fill = token.background != null ? token.background : code.bgColor;
                assertTrue(ThemeColors.contrastRatio(token.foreground, fill) >= 4.5, token.toString());
            }
            assertTrue(ThemeColors.contrastRatio(code.selectionBG, code.bgColor) >= 1.5, "selection is visible");
            assertTrue(ThemeColors.contrastRatio(code.selectionFG, code.selectionBG) >= 4.5, "selected text");
        }
    }

    @ParameterizedTest
    @EnumSource(WorkspaceTheme.class)
    void onlyTheFeatherWandThemeUsesTheChosenAccent(WorkspaceTheme theme) throws Exception {
        apply(theme, new Color(0x485DD6));
        Color first = UIManager.getColor("FeatherWand.accent");
        apply(theme, new Color(0xB3261E));
        assertEquals(theme.takesAccent(), !first.equals(UIManager.getColor("FeatherWand.accent")));
    }

    @Test
    void listsEveryStudioThemeOnceInItsMode() {
        assertEquals(5, WorkspaceTheme.choices(false).size());
        assertEquals(15, WorkspaceTheme.choices(true).size());
        for (boolean dark : new boolean[]{false, true}) {
            var ids = new HashSet<String>();
            WorkspaceTheme.choices(dark).forEach(theme -> assertTrue(ids.add(theme.id), theme.id));
            assertTrue(WorkspaceTheme.choices(dark).get(0).takesAccent());
        }
    }

    private static void apply(WorkspaceTheme theme, Color accent) throws Exception {
        var properties = Appearance.defaults(theme.dark).properties(true);
        properties.putAll(Map.of(Appearance.PREFIX + ".theme." + (theme.dark ? "dark" : "light"), theme.id,
                Appearance.PREFIX + ".accent", String.format("#%06X", accent.getRGB() & 0xffffff)));
        UIManager.setLookAndFeel(theme.createLaf());
        // Colors other tests left in the user defaults would hide the look and feel.
        for (Object key : UIManager.getLookAndFeelDefaults().keySet().toArray()) {
            UIManager.put(key, null);
        }
        Workspace.styleDefaults(Appearance.read(properties::get, theme.dark));
    }

    private static void readable(String foreground, String background, double minimum) {
        Color text = UIManager.getColor(foreground);
        Color fill = UIManager.getColor(background);
        double contrast = ThemeColors.contrastRatio(text, fill);
        assertTrue(contrast >= minimum, foreground + " on " + background + " is " + contrast);
    }
}
