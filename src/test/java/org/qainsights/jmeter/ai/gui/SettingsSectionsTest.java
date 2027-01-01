package org.qainsights.jmeter.ai.gui;

import java.nio.file.Files;
import java.nio.file.Path;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertFalse;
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
        rows.add(HeaderShortcutSettings.setting(null, null, props));
        rows.addAll(SettingsDialog.spendLimits(null, props));

        Set<SettingsDialog.Section> covered = rows.stream()
                .map(SettingsDialog.Setting::section)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(SettingsDialog.Section.class)));
        Set<SettingsDialog.Section> expected = EnumSet.allOf(SettingsDialog.Section.class);
        assertTrue(covered.containsAll(expected),
                "rows missing for sections: "
                        + expected.stream().filter(s -> !covered.contains(s)).toList());
        rows.forEach(row -> assertTrue(
                row.description().isEmpty() || row.description().endsWith("."),
                row.title() + " descriptions end with a period"));
    }

    @Test
    void should_notClipRow_when_controlStacksBelowDescription() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        Path props = tempDir.resolve("user.properties");
        Files.writeString(props, "");
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties(props.toString());
        }
        java.util.Properties liveProperties = JMeterUtils.getJMeterProperties();
        String originalUserProperties = liveProperties == null ? null : liveProperties.getProperty("user.properties");
        if (liveProperties != null) {
            liveProperties.setProperty("user.properties", props.toString());
        }
        try {
            AtomicReference<SettingsDialog> ref = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                // Long title plus a wide control force the control from EAST to SOUTH on first layout.
                SettingsDialog.Setting setting = new SettingsDialog.Setting(
                        SettingsDialog.Section.INTERFACE,
                        "A deliberately long row title that also needs plenty of horizontal room",
                        "A description that wraps.", "",
                        new JLabel("a deliberately wide control that cannot sit beside the title"));
                SettingsDialog dialog = new SettingsDialog(null, List.of(setting));
                ref.set(dialog);
                dialog.validate();
            });
            SwingUtilities.invokeAndWait(() -> {
                SettingsDialog dialog = ref.get();
                dialog.validate(); // run the queued local + shared reflow
                List<Component> rows = new ArrayList<>();
                collectRows(dialog, rows);
                assertFalse(rows.isEmpty(), "the dialog built its row");
                for (Component row : rows) {
                    if (row.isVisible()) {
                        assertTrue(row.getHeight() >= row.getPreferredSize().height,
                                "stacked row clips: allocated " + row.getHeight()
                                        + " < preferred " + row.getPreferredSize().height);
                    }
                }
                dialog.dispose();
            });
        } finally {
            if (liveProperties != null) {
                if (originalUserProperties == null) {
                    liveProperties.remove("user.properties");
                } else {
                    liveProperties.setProperty("user.properties", originalUserProperties);
                }
            }
        }
    }

    private static void collectRows(Component component, List<Component> out) {
        if (component.getClass().getSimpleName().equals("Row")) {
            out.add(component);
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                collectRows(child, out);
            }
        }
    }
}
