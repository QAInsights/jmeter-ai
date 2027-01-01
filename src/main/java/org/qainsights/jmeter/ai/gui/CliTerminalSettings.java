package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.FlowLayout;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import org.qainsights.jmeter.ai.claudecode.AiCliAdapter;
import org.qainsights.jmeter.ai.claudecode.AntigravityCliAdapter;
import org.qainsights.jmeter.ai.claudecode.ClaudeCodeCliAdapter;
import org.qainsights.jmeter.ai.claudecode.ClaudeCodeMenuItem;
import org.qainsights.jmeter.ai.claudecode.CopilotCliAdapter;
import org.qainsights.jmeter.ai.claudecode.GrokCliAdapter;
import org.qainsights.jmeter.ai.claudecode.OpenAiCodexCliAdapter;
import org.qainsights.jmeter.ai.claudecode.OpenCodeCliAdapter;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Settings rows for the embedded AI CLI terminal: one enable toggle per CLI with live detection
 * status, the terminal font, and the panel itself. Detection runs in the background because it
 * spawns one lookup process per CLI.
 */
final class CliTerminalSettings {

    private static final Logger log = LoggerFactory.getLogger(CliTerminalSettings.class);

    static final String FONT_FAMILY_KEY = "jmeter.ai.terminal.font.family";
    static final String FONT_SIZE_KEY = "jmeter.ai.terminal.font.size";
    static final String CJK_FALLBACK_KEY = "jmeter.ai.terminal.font.cjk.fallback";

    private record CliSpec(AiCliAdapter adapter, boolean defaultEnabled,
                           TelemetryFeature onCounter, TelemetryFeature offCounter) {
    }

    private static final List<CliSpec> CLIS = List.of(
            new CliSpec(new ClaudeCodeCliAdapter(), true,
                    TelemetryFeature.PREF_CLI_CLAUDECODE_ON, TelemetryFeature.PREF_CLI_CLAUDECODE_OFF),
            new CliSpec(new OpenAiCodexCliAdapter(), false,
                    TelemetryFeature.PREF_CLI_CODEX_ON, TelemetryFeature.PREF_CLI_CODEX_OFF),
            new CliSpec(new OpenCodeCliAdapter(), false,
                    TelemetryFeature.PREF_CLI_OPENCODE_ON, TelemetryFeature.PREF_CLI_OPENCODE_OFF),
            new CliSpec(new CopilotCliAdapter(), false,
                    TelemetryFeature.PREF_CLI_COPILOT_ON, TelemetryFeature.PREF_CLI_COPILOT_OFF),
            new CliSpec(new AntigravityCliAdapter(), false,
                    TelemetryFeature.PREF_CLI_ANTIGRAVITY_ON, TelemetryFeature.PREF_CLI_ANTIGRAVITY_OFF),
            new CliSpec(new GrokCliAdapter(), false,
                    TelemetryFeature.PREF_CLI_GROK_ON, TelemetryFeature.PREF_CLI_GROK_OFF));

    private CliTerminalSettings() {
    }

    static List<SettingsDialog.Setting> rows(Component dialog, Path propertiesPath) {
        List<SettingsDialog.Setting> rows = new ArrayList<>();
        LinkedHashMap<CliSpec, JLabel> statusLabels = new LinkedHashMap<>();

        for (CliSpec spec : CLIS) {
            JLabel status = new JLabel("Checking…");
            status.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
            status.setForeground(ThemeColors.secondaryText());
            statusLabels.put(spec, status);

            DsCheckBox toggle = SettingsControls.toggle(dialog, propertiesPath,
                    spec.adapter().enablementProperty(), spec.defaultEnabled(),
                    spec.onCounter(), spec.offCounter(), ClaudeCodeMenuItem::refreshOpenPanel);
            toggle.getAccessibleContext().setAccessibleName(spec.adapter().getName());

            JPanel control = new JPanel(new FlowLayout(FlowLayout.TRAILING, UiTokens.SPACE_2, 0));
            control.setOpaque(false);
            control.add(status);
            control.add(toggle);
            rows.add(new SettingsDialog.Setting(SettingsDialog.Section.CLI_TERMINAL, spec.adapter().getName(),
                    "Runs as a tab in the terminal panel.",
                    "cli command line enable disable detected found",
                    control));
        }
        detectInto(statusLabels);

        PlaceholderTextField family = SettingsControls.textField(dialog, propertiesPath,
                FONT_FAMILY_KEY, "");
        family.setColumns(12);
        family.setPlaceholder("Auto-detect");
        family.getAccessibleContext().setAccessibleName("Terminal font family");

        PlaceholderTextField size = SettingsControls.decimalField(dialog, propertiesPath,
                FONT_SIZE_KEY, "16.0", 6, 48, null);
        size.setColumns(5);
        size.getAccessibleContext().setAccessibleName("Terminal font size");

        rows.add(new SettingsDialog.Setting(SettingsDialog.Section.CLI_TERMINAL, "Font family",
                "Monospaced font for the terminal, for example Consolas or Noto Sans Mono CJK SC.",
                "terminal font consolas monospace typeface", new DsField(family)));
        rows.add(new SettingsDialog.Setting(SettingsDialog.Section.CLI_TERMINAL, "Font size",
                "Terminal font size in points.",
                "terminal font size points", new DsField(size)));
        rows.add(new SettingsDialog.Setting(SettingsDialog.Section.CLI_TERMINAL, "CJK font fallback",
                "Pick a CJK-capable font when the configured one cannot display CJK characters.",
                "cjk chinese japanese korean font glyphs fallback",
                SettingsControls.toggle(dialog, propertiesPath, CJK_FALLBACK_KEY, cjkFallbackShownByDefault(),
                        TelemetryFeature.PREF_CJK_FALLBACK_ON, TelemetryFeature.PREF_CJK_FALLBACK_OFF, null)));
        rows.add(new SettingsDialog.Setting(SettingsDialog.Section.CLI_TERMINAL, "Terminal panel",
                "Run AI CLIs against the open test plan. Opens instead of Settings.",
                "open terminal panel claude code copilot codex opencode grok antigravity",
                SettingsDialog.navigationButton("Open…", dialog, ClaudeCodeMenuItem::openOrFocusTerminal)));
        return rows;
    }

    /**
     * Matches {@code DarkTerminalSettingsProvider}: with no explicit fallback property, fallback
     * is on only when the user has not chosen a font family.
     */
    static boolean cjkFallbackShownByDefault() {
        String family = org.qainsights.jmeter.ai.utils.AiConfig.getProperty(FONT_FAMILY_KEY, "");
        if (family == null || family.isBlank()) {
            family = org.qainsights.jmeter.ai.utils.AiConfig.getProperty("jmeter.ai.terminal.font", "");
        }
        return family == null || family.isBlank();
    }

    /** Fills each status label once background detection finishes. */
    private static void detectInto(LinkedHashMap<CliSpec, JLabel> statusLabels) {
        new SwingWorker<List<Boolean>, Void>() {
            @Override
            protected List<Boolean> doInBackground() {
                List<Boolean> found = new ArrayList<>();
                for (CliSpec spec : statusLabels.keySet()) {
                    found.add(spec.adapter().detect());
                }
                return found;
            }

            @Override
            protected void done() {
                try {
                    List<Boolean> found = get();
                    int index = 0;
                    for (JLabel label : statusLabels.values()) {
                        boolean detected = found.get(index++);
                        label.setText(detected ? "Found" : "Not found");
                        label.setForeground(detected
                                ? ThemeColors.success() : ThemeColors.secondaryText());
                    }
                } catch (Exception ex) {
                    log.debug("CLI detection for settings rows failed", ex);
                    statusLabels.values().forEach(label -> label.setText(""));
                }
            }
        }.execute();
    }
}
