package org.qainsights.jmeter.ai.gui.desktop;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.intellijthemes.FlatArcDarkIJTheme;
import com.formdev.flatlaf.intellijthemes.FlatDraculaIJTheme;
import com.formdev.flatlaf.intellijthemes.FlatGradiantoDeepOceanIJTheme;
import com.formdev.flatlaf.intellijthemes.FlatGrayIJTheme;
import com.formdev.flatlaf.intellijthemes.FlatGruvboxDarkHardIJTheme;
import com.formdev.flatlaf.intellijthemes.FlatMonokaiProIJTheme;
import com.formdev.flatlaf.intellijthemes.FlatNordIJTheme;
import com.formdev.flatlaf.intellijthemes.FlatOneDarkIJTheme;
import com.formdev.flatlaf.intellijthemes.FlatSolarizedDarkIJTheme;
import com.formdev.flatlaf.intellijthemes.FlatSolarizedLightIJTheme;
import com.formdev.flatlaf.intellijthemes.materialthemeuilite.FlatGitHubIJTheme;
import com.formdev.flatlaf.intellijthemes.materialthemeuilite.FlatMaterialDeepOceanIJTheme;
import com.formdev.flatlaf.intellijthemes.materialthemeuilite.FlatMaterialOceanicIJTheme;
import com.formdev.flatlaf.intellijthemes.materialthemeuilite.FlatMaterialPalenightIJTheme;
import com.formdev.flatlaf.intellijthemes.materialthemeuilite.FlatMoonlightIJTheme;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * An Enhanced UI color theme. The Feather Wand entries take the user's accent;
 * JMeter Studio themes bring their own. IDs match JMeter Studio and are saved in user.properties.
 */
enum WorkspaceTheme {
    FEATHER_WAND_LIGHT("feather-wand", "Feather Wand", false, FlatLightLaf::new,
            palette("#ffffff", "#182032", "#fbfcff", "#c9d2e0", "#f4f6fb")),
    FEATHER_WAND_DARK("feather-wand", "Feather Wand", true, FlatDarkLaf::new,
            palette("#1b1f28", "#e8eaf2", "#151921", "#424b5d", "#141820")),
    AURA_LIGHT("aura-light", "Aura Light", false, FlatLightLaf::new,
            palette("#f8f6fc", "#1e1530", "#ffffff", "#d0c8e0", "#f8f6fc", "#7c3aed")),
    CATPPUCCIN_LATTE("latte", "Catppuccin Latte", false, FlatLightLaf::new,
            palette("#eff1f5", "#4c4f69", "#eff1f5", "#bcc0cc", "#eff1f5", "#1e66f5")),
    CLAUDE_CODE_LIGHT("claude-code-light", "Claude Code Light", false, FlatLightLaf::new,
            palette("#f5f3ee", "#2c2c2a", "#ffffff", "#d3d1c7", "#f5f3ee", "#b5603a")),
    FROST_LIGHT("frost-light", "Frost Light", false, FlatLightLaf::new,
            palette("#c8dff0", "#0a1e34", "#f0f8ff", "#7cb9df", "#c8dff0", "#0284c7")),
    GITHUB_LIGHT("github-light", "GitHub Light", false, FlatGitHubIJTheme::new),
    GRAY("gray", "Gray", false, FlatGrayIJTheme::new),
    SOLARIZED_LIGHT("solarized-light", "Solarized Light", false, FlatSolarizedLightIJTheme::new),
    ARC_DARK("arc-dark", "Arc Dark", true, FlatArcDarkIJTheme::new),
    AURA_DARK("aura-dark", "Aura Dark", true, FlatDarkLaf::new,
            palette("#1a1625", "#e8e0f0", "#231d35", "#3d3555", "#1a1625", "#7c3aed")),
    CATPPUCCIN_FRAPPE("frappe", "Catppuccin Frapp\u00e9", true, FlatDarkLaf::new,
            palette("#303446", "#c6d0f5", "#414559", "#51576d", "#303446", "#8caaee")),
    CATPPUCCIN_MACCHIATO("macchiato", "Catppuccin Macchiato", true, FlatDarkLaf::new,
            palette("#24273a", "#cad3f5", "#363a4f", "#494d64", "#24273a", "#8aadf4")),
    CATPPUCCIN_MOCHA("mocha", "Catppuccin Mocha", true, FlatDarkLaf::new,
            palette("#1e1e2e", "#cdd6f4", "#313244", "#45475a", "#1e1e2e", "#89b4fa")),
    CLAUDE_CODE_DARK("claude-code-dark", "Claude Code Dark", true, FlatDarkLaf::new,
            palette("#1a1a1a", "#e8e8e6", "#2e2e2c", "#383836", "#1a1a1a", "#cc785c")),
    DRACULA("dracula", "Dracula", true, FlatDraculaIJTheme::new),
    FROST_DARK("frost-dark", "Frost Dark", true, FlatDarkLaf::new,
            palette("#0a1628", "#e8f4fd", "#1e3a5f", "#2a4f7a", "#0a1628", "#38bdf8")),
    GRADIANTO_DEEP_OCEAN("gradianto-deep-ocean", "Gradianto Deep Ocean", true, FlatGradiantoDeepOceanIJTheme::new),
    GRUVBOX_DARK("gruvbox", "Gruvbox Dark", true, FlatGruvboxDarkHardIJTheme::new),
    MATERIAL_DEEP_OCEAN("deep-ocean", "Material Deep Ocean", true, FlatMaterialDeepOceanIJTheme::new),
    MATERIAL_OCEANIC("oceanic", "Material Oceanic", true, FlatMaterialOceanicIJTheme::new),
    MATERIAL_PALENIGHT("palenight", "Material Palenight", true, FlatMaterialPalenightIJTheme::new),
    MONOKAI_PRO("monokai-pro", "Monokai Pro", true, FlatMonokaiProIJTheme::new),
    MOONLIGHT("moonlight", "Moonlight", true, FlatMoonlightIJTheme::new),
    NORD("nord", "Nord", true, FlatNordIJTheme::new),
    ONE_DARK("one-dark", "One Dark", true, FlatOneDarkIJTheme::new),
    SOLARIZED_DARK("solarized-dark", "Solarized Dark", true, FlatSolarizedDarkIJTheme::new),
    SYNTHWAVE_84("synthwave", "Synthwave '84", true, FlatDarkLaf::new,
            palette("#262335", "#ffffff", "#34294f", "#463465", "#262335", "#ff7edb")),
    TOKYO_NIGHT("tokyo-night", "Tokyo Night", true, FlatDarkLaf::new,
            palette("#1a1b26", "#c0caf5", "#24283b", "#414868", "#1a1b26", "#7aa2f7"));

    final String id;
    final boolean dark;
    private final String label;
    private final Supplier<FlatLaf> base;
    private final Map<String, String> palette;

    WorkspaceTheme(String id, String label, boolean dark, Supplier<FlatLaf> base) {
        this(id, label, dark, base, Map.of());
    }

    WorkspaceTheme(String id, String label, boolean dark, Supplier<FlatLaf> base, Map<String, String> palette) {
        this.id = id;
        this.label = label;
        this.dark = dark;
        this.base = base;
        this.palette = palette;
    }

    static WorkspaceTheme standard(boolean dark) {
        return dark ? FEATHER_WAND_DARK : FEATHER_WAND_LIGHT;
    }

    static List<WorkspaceTheme> choices(boolean dark) {
        return Stream.of(values()).filter(theme -> theme.dark == dark).toList();
    }

    static WorkspaceTheme find(String id, boolean dark) {
        return choices(dark).stream().filter(theme -> theme.id.equals(id)).findFirst().orElse(standard(dark));
    }

    boolean takesAccent() {
        return this == standard(dark);
    }

    FlatLaf createLaf() {
        FlatLaf laf = base.get();
        if (!palette.isEmpty()) laf.setExtraDefaults(palette);
        return laf;
    }

    // Base colors for Swing delegates. Feather Wand's semantic roles derive from these surfaces.
    private static Map<String, String> palette(String background, String foreground, String component,
                                               String border, String tree) {
        return Map.of("@background", background,
                "@foreground", foreground,
                "@componentBackground", component,
                "@menuBackground", "@background",
                "Component.borderColor", border,
                "Tree.background", tree,
                "TabbedPane.selectedBackground", "@background",
                "TabbedPane.tabSelectionHeight", "2");
    }

    private static Map<String, String> palette(String background, String foreground, String component,
                                               String border, String tree, String accent) {
        var colors = new HashMap<>(palette(background, foreground, component, border, tree));
        colors.put("@accentColor", accent);
        return colors;
    }

    @Override public String toString() {
        return label;
    }
}
