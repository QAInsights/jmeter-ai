package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.nio.file.Path;
import java.util.List;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.record.RecordingWorkflowService;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/**
 * Settings rows for Record Mode (browser recording). The chat panel reads the enable flag when it
 * is constructed, so the section note tells the user a restart is needed for that one.
 */
final class RecordingSettings {

    static final String ENABLED_KEY = "jmeter.ai.record.enabled";
    static final String RETENTION_DAYS_KEY = "jmeter.ai.record.retention.days";
    static final String DEFAULT_RETENTION_DAYS = "7";

    private RecordingSettings() {
    }

    static List<SettingsDialog.Setting> rows(Component dialog, Path propertiesPath) {
        PlaceholderTextField retention = SettingsControls.intField(dialog, propertiesPath,
                RETENTION_DAYS_KEY, DEFAULT_RETENTION_DAYS, 1, 365, null);
        retention.setColumns(5);
        retention.getAccessibleContext().setAccessibleName("Days to keep recordings");

        PlaceholderTextField iterations = SettingsControls.intField(dialog, propertiesPath,
                RecordingWorkflowService.MAX_ITERATIONS_KEY,
                String.valueOf(RecordingWorkflowService.DEFAULT_MAX_ITERATIONS), 10, 5000, null);
        iterations.setColumns(5);
        iterations.getAccessibleContext().setAccessibleName("Maximum recording iterations");

        return List.of(
                new SettingsDialog.Setting(SettingsDialog.Section.RECORDING, "Record Mode",
                        "Record browser journeys and turn them into test plans.",
                        "record browser capture journey playwright session",
                        SettingsControls.toggle(dialog, propertiesPath, ENABLED_KEY, false,
                                TelemetryFeature.PREF_RECORDING_ON, TelemetryFeature.PREF_RECORDING_OFF,
                                null)),
                new SettingsDialog.Setting(SettingsDialog.Section.RECORDING, "Days to keep recordings",
                        "Recording folders older than this are deleted when a new session starts.",
                        "retention cleanup artifacts delete", new DsField(retention)),
                new SettingsDialog.Setting(SettingsDialog.Section.RECORDING, "Maximum iterations",
                        "Upper bound on agent steps while turning a recording into a plan.",
                        "iterations steps agent budget", new DsField(iterations)));
    }
}
