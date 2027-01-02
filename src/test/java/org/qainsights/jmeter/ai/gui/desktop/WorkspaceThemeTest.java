package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.Color;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import javax.swing.JButton;
import javax.swing.JRootPane;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.Style;
import org.fife.ui.rsyntaxtextarea.Theme;
import org.fife.ui.rsyntaxtextarea.Token;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.InvocationInterceptor;
import org.junit.jupiter.api.extension.ReflectiveInvocationContext;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

@ExtendWith(WorkspaceThemeTest.OnEventThread.class)
class WorkspaceThemeTest {
    /** FlatLaf caches button colors on first use, so another test's button must not paint between theme and styling. */
    static class OnEventThread implements InvocationInterceptor {
        @Override public void interceptTestMethod(Invocation<Void> test, ReflectiveInvocationContext<Method> context,
                ExtensionContext extension) throws Throwable {
            run(test);
        }

        @Override public void interceptTestTemplateMethod(Invocation<Void> test,
                ReflectiveInvocationContext<Method> context, ExtensionContext extension) throws Throwable {
            run(test);
        }

        private static void run(Invocation<Void> test) throws Throwable {
            Throwable[] failure = new Throwable[1];
            SwingUtilities.invokeAndWait(() -> {
                try {
                    test.proceed();
                } catch (Throwable error) {
                    failure[0] = error;
                }
            });
            if (failure[0] != null) throw failure[0];
        }
    }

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
        if (!theme.takesAccent()) {
            readableStates(false, theme.id);
            readableStates(true, theme.id);
            // DsButton paints its own fill, so its label must keep its own color in every state.
            assertNull(UIManager.getColor("Button.hoverForeground"));
        }
        readable("Label.disabledForeground", "Panel.background", theme.takesAccent() ? 2 : 3);
        readable("Component.borderColor", "Panel.background", 1.5);
        for (String surface : new String[]{"Panel.background", "TextPane.background", "Tree.background"}) {
            readable("FeatherWand.accent", surface, 4.5);
        }
    }

    @ParameterizedTest
    @EnumSource(WorkspaceTheme.class)
    void textColorsAreReadableOnEverySurface(WorkspaceTheme theme) throws Exception {
        for (Color preset : theme.takesAccent() ? ThemeColors.ACCENT_PRESETS : List.of(ThemeColors.ACCENT_PRESETS.get(0))) {
            apply(theme, preset);
            Map<String, Color> surfaces = Map.of("canvas", ThemeColors.canvas(), "surface", ThemeColors.surface(),
                    "elevated", ThemeColors.elevatedSurface(), "subtle", ThemeColors.subtleSurface(),
                    "hover", ThemeColors.hoverBackground(), "panel", UIManager.getColor("Panel.background"));
            Map<String, Color> texts = Map.of("accent", ThemeColors.accentText(), "secondary", ThemeColors.secondaryText(),
                    "success", ThemeColors.success(), "warning", ThemeColors.warning(), "error", ThemeColors.error(),
                    "info", ThemeColors.info());
            texts.forEach((name, text) -> surfaces.forEach((place, surface) ->
                    assertReadable(text, surface, name + " text on " + place)));
            Map<DsPill.Tone, Color> pills = Map.of(DsPill.Tone.NEUTRAL, ThemeColors.pillBackground(),
                    DsPill.Tone.ACCENT, ThemeColors.accentSoft(), DsPill.Tone.SUCCESS, ThemeColors.successSoft(),
                    DsPill.Tone.WARNING, ThemeColors.warningSoft(), DsPill.Tone.ERROR, ThemeColors.errorSoft());
            pills.forEach((tone, fill) -> assertReadable(new DsPill("Status", tone).getForeground(), fill, tone + " pill"));
            Color danger = new DsButton("Delete", DsButton.Kind.DANGER).getForeground();
            assertReadable(danger, ThemeColors.errorSoft(), "danger button");
            assertReadable(danger, ThemeColors.dangerHover(), "danger button under the mouse");
            Color tonal = new DsButton("Run", DsButton.Kind.TONAL).getForeground();
            assertReadable(tonal, ThemeColors.accentSoft(), "tonal button");
            assertReadable(tonal, ThemeColors.accentHover(), "tonal button under the mouse");
            assertReadable(tonal, ThemeColors.blend(ThemeColors.foreground(), ThemeColors.accentSoft(), 0.10f),
                    "pressed tonal button");
            assertReadable(danger, ThemeColors.blend(ThemeColors.foreground(), ThemeColors.errorSoft(), 0.10f),
                    "pressed danger button");
            pills.forEach((tone, fill) -> {
                DsPill pill = new DsPill("Status", tone).onClick(() -> { });
                press(pill, java.awt.event.MouseEvent.MOUSE_PRESSED);
                assertReadable(pill.getForeground(), ThemeColors.blend(ThemeColors.foreground(), fill, 0.12f),
                        "pressed " + tone + " pill");
                Color resting = new DsPill("Status", tone).getForeground();
                press(pill, java.awt.event.MouseEvent.MOUSE_RELEASED);
                assertEquals(resting, pill.getForeground(), tone + " pill after the press");
            });
        }
    }

    private static void press(DsPill pill, int event) {
        pill.dispatchEvent(new java.awt.event.MouseEvent(pill, event, 0, 0, 2, 2, 1, false, 1));
    }

    private static void assertReadable(Color text, Color background, String what) {
        double ratio = ThemeColors.contrastRatio(text, background);
        assertTrue(ratio >= 4.5, what + " is " + ratio);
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

    @ParameterizedTest
    @EnumSource(WorkspaceTheme.class)
    void scrollThumbIsEasyToSeeAndGrowsStronger(WorkspaceTheme theme) throws Exception {
        for (Color accent : ThemeColors.ACCENT_PRESETS) {
            apply(theme, accent);
            for (Color surface : new Color[]{ThemeColors.canvas(), ThemeColors.surface()}) {
                double rest = ThemeColors.contrastRatio(ThemeColors.scrollThumb(false, false), surface);
                double hover = ThemeColors.contrastRatio(ThemeColors.scrollThumb(true, false), surface);
                double drag = ThemeColors.contrastRatio(ThemeColors.scrollThumb(true, true), surface);
                assertTrue(rest >= 1.8 && hover >= 2.9 && drag >= 4.5 && rest < hover && hover < drag,
                        theme.id + " is " + rest + ", " + hover + ", " + drag);
            }
        }
    }

    @Test
    void listsEveryStudioThemeOnceInItsMode() {
        assertEquals(8, WorkspaceTheme.choices(false).size());
        assertEquals(21, WorkspaceTheme.choices(true).size());
        for (boolean dark : new boolean[]{false, true}) {
            var ids = new HashSet<String>();
            WorkspaceTheme.choices(dark).forEach(theme -> assertTrue(ids.add(theme.id), theme.id));
            assertTrue(WorkspaceTheme.choices(dark).get(0).takesAccent());
        }
    }

    @Test
    void editorFontSampleTakesTheNewThemeColorsAndKeepsItsSize() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        var light = Appearance.defaults(false);
        apply(light.theme(), light.accent());
        var sample = new CodeSample();
        var code = (RSyntaxTextArea) sample.getComponent(0);
        sample.preview(light);
        var size = sample.getPreferredSize();
        Color background = code.getBackground();
        Color keyword = code.getSyntaxScheme().getStyle(Token.RESERVED_WORD).foreground;

        var dark = light.toggleMode();
        apply(dark.theme(), dark.accent());
        SwingUtilities.updateComponentTreeUI(sample);
        sample.preview(dark);
        assertEquals(ThemeColors.codeBackground(), code.getBackground());
        assertNotEquals(background, code.getBackground());
        assertNotEquals(keyword, code.getSyntaxScheme().getStyle(Token.RESERVED_WORD).foreground);
        assertEquals(size, sample.getPreferredSize());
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

    private static void readableStates(boolean isDefault, String name) {
        var button = new JButton("     ");
        var root = new JRootPane();
        root.getContentPane().add(button);
        if (isDefault) root.setDefaultButton(button);
        button.setSize(120, 40);
        for (String state : new String[]{"normal", "hover", "pressed"}) {
            button.getModel().setRollover(!state.equals("normal"));
            button.getModel().setArmed(state.equals("pressed"));
            button.getModel().setPressed(state.equals("pressed"));
            var image = new BufferedImage(120, 40, BufferedImage.TYPE_INT_RGB);
            var graphics = image.createGraphics();
            button.paint(graphics);
            graphics.dispose();
            Color text = UIManager.getColor(isDefault ? "Button.default.foreground" : "Button.foreground");
            // Gradient fills run from top to bottom. Check the middle, behind the label.
            double contrast = ThemeColors.contrastRatio(text, new Color(image.getRGB(60, 20)));
            assertTrue(contrast >= 4.4, name + " " + state + " default=" + isDefault + " is " + contrast);
        }
    }

    private static void readable(String foreground, String background, double minimum) {
        Color text = UIManager.getColor(foreground);
        Color fill = UIManager.getColor(background);
        double contrast = ThemeColors.contrastRatio(text, fill);
        assertTrue(contrast >= minimum, foreground + " on " + background + " is " + contrast);
    }
}
