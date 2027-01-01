package org.qainsights.jmeter.ai.gui;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The feature sections added to Settings all contribute rows with sentence-style descriptions. */
class SettingsSectionsTest {

    @TempDir
    Path tempDir;

    @Test
    void should_coverEveryFeatureSection_when_rowsAreBuilt() throws Exception {
        Path props = tempDir.resolve("user.properties");
        Files.writeString(props, "");
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties(props.toString());
        }

        List<SettingsDialog.Setting> rows = new ArrayList<>();
        rows.addAll(PetSettings.rows(null, props));
        rows.addAll(AgentSettings.extraRows(null, props));
        rows.addAll(ChatSettings.extraRows(null, props));
        rows.addAll(PrivacySettings.extraRows(null, props));
        rows.addAll(RecordingSettings.rows(null, props));
        rows.addAll(CorrelationSettings.rows(null, props));
        rows.addAll(CliTerminalSettings.rows(null, props));
        rows.addAll(ChaosSettings.rows(null, props));
        rows.addAll(McpServerSettings.rows(null, props));

        Set<SettingsDialog.Section> covered = rows.stream()
                .map(SettingsDialog.Setting::section)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(SettingsDialog.Section.class)));
        assertTrue(covered.containsAll(List.of(
                        SettingsDialog.Section.INTERFACE,
                        SettingsDialog.Section.AGENT,
                        SettingsDialog.Section.CHAT,
                        SettingsDialog.Section.PRIVACY,
                        SettingsDialog.Section.RECORDING,
                        SettingsDialog.Section.CORRELATION,
                        SettingsDialog.Section.CLI_TERMINAL,
                        SettingsDialog.Section.CHAOS,
                        SettingsDialog.Section.MCP_SERVER)),
                "rows missing for sections: "
                        + EnumSet.allOf(SettingsDialog.Section.class).stream()
                        .filter(s -> !covered.contains(s)).toList());
        rows.forEach(row -> assertTrue(
                row.description().isEmpty() || row.description().endsWith("."),
                row.title() + " descriptions end with a period"));
    }
}
