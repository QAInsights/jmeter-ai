package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.nio.file.Path;
import java.util.List;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/** Extra Chat section rows. */
final class ChatSettings {

    static final String PLAN_OUTLINE_KEY = "jmeter.ai.chat.plan_outline";

    private ChatSettings() {
    }

    static List<SettingsDialog.Setting> extraRows(Component dialog, Path propertiesPath) {
        return List.of(
                new SettingsDialog.Setting(SettingsDialog.Section.CHAT, "Include plan outline",
                        "Attach a live outline of the open test plan to the first message of a chat.",
                        "plan outline context attach tree structure",
                        SettingsControls.toggle(dialog, propertiesPath, PLAN_OUTLINE_KEY, true,
                                TelemetryFeature.PREF_PLAN_OUTLINE_ON, TelemetryFeature.PREF_PLAN_OUTLINE_OFF,
                                null)));
    }
}
