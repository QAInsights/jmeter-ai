package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.nio.file.Path;
import java.util.List;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/**
 * Extra Privacy section rows: the free built-in model, remote welcome cards and share
 * attribution. Telemetry itself stays as the menu-driven toggle row.
 */
final class PrivacySettings {

    static final String STARTER_ENABLED_KEY = "jmeter.ai.starter.enabled";
    static final String WELCOME_REMOTE_KEY = "jmeter.ai.welcome.remote.enabled";
    static final String SHARE_ATTRIBUTION_KEY = "jmeter.ai.share.attribution.enabled";

    private PrivacySettings() {
    }

    static List<SettingsDialog.Setting> extraRows(Component dialog, Path propertiesPath) {
        return extraRows(dialog, propertiesPath, null);
    }

    static List<SettingsDialog.Setting> extraRows(Component dialog, Path propertiesPath, Runnable afterStarterChange) {
        return List.of(
                new SettingsDialog.Setting(SettingsDialog.Section.PRIVACY, "Feather Wand Free",
                        "The built-in free model. Your prompts go to the Feather Wand service.",
                        "starter free model provider",
                        SettingsControls.toggle(dialog, propertiesPath, STARTER_ENABLED_KEY, true,
                                TelemetryFeature.PREF_STARTER_ON, TelemetryFeature.PREF_STARTER_OFF,
                                afterStarterChange)),
                new SettingsDialog.Setting(SettingsDialog.Section.PRIVACY, "Remote welcome cards",
                        "Fetch the welcome cards shown on a new chat from the Feather Wand service.",
                        "welcome cards remote news updates fetch",
                        SettingsControls.toggle(dialog, propertiesPath, WELCOME_REMOTE_KEY, true,
                                TelemetryFeature.PREF_WELCOME_REMOTE_ON,
                                TelemetryFeature.PREF_WELCOME_REMOTE_OFF, null)),
                new SettingsDialog.Setting(SettingsDialog.Section.PRIVACY, "Share attribution",
                        "Mention Feather Wand in exported reports and shared results.",
                        "share attribution credit exported report watermark",
                        SettingsControls.toggle(dialog, propertiesPath, SHARE_ATTRIBUTION_KEY, true,
                                TelemetryFeature.PREF_SHARE_ATTRIBUTION_ON,
                                TelemetryFeature.PREF_SHARE_ATTRIBUTION_OFF, null)));
    }
}
