package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Window;
import java.nio.file.Path;
import java.util.List;
import org.apache.jmeter.gui.GuiPackage;
import org.qainsights.jmeter.ai.correlation.CorrelationConfig;
import org.qainsights.jmeter.ai.correlation.CorrelationReviewDialog;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/** Settings rows for Correlation Studio: detection thresholds, the lists editor and the window. */
final class CorrelationSettings {

    private CorrelationSettings() {
    }

    static List<SettingsDialog.Setting> rows(Component dialog, Path propertiesPath) {
        PlaceholderTextField minLength = SettingsControls.intField(dialog, propertiesPath,
                CorrelationConfig.MIN_VALUE_LENGTH_KEY, CorrelationConfig.DEFAULT_MIN_VALUE_LENGTH, 1, 64, null);
        minLength.setColumns(5);
        minLength.getAccessibleContext().setAccessibleName("Minimum correlated value length");

        PlaceholderTextField minEntropy = SettingsControls.decimalField(dialog, propertiesPath,
                CorrelationConfig.MIN_ENTROPY_KEY, CorrelationConfig.DEFAULT_MIN_ENTROPY, 0, 8, null);
        minEntropy.setColumns(5);
        minEntropy.getAccessibleContext().setAccessibleName("Minimum entropy");

        return List.of(
                new SettingsDialog.Setting(SettingsDialog.Section.CORRELATION, "Built-in patterns",
                        "Detect UUIDs, JWTs and long hex tokens in addition to your own patterns.",
                        "uuid jwt hex regex builtin detection",
                        SettingsControls.toggle(dialog, propertiesPath, CorrelationConfig.BUILTIN_PATTERNS_KEY,
                                true, TelemetryFeature.PREF_CORRELATION_BUILTIN_ON,
                                TelemetryFeature.PREF_CORRELATION_BUILTIN_OFF, null)),
                new SettingsDialog.Setting(SettingsDialog.Section.CORRELATION, "Minimum value length",
                        "Shorter values are never correlated.",
                        "threshold length characters", new DsField(minLength)),
                new SettingsDialog.Setting(SettingsDialog.Section.CORRELATION, "Minimum entropy",
                        "Lower values catch simpler ids; higher values only random-looking tokens.",
                        "entropy randomness shannon threshold", new DsField(minEntropy)),
                new SettingsDialog.Setting(SettingsDialog.Section.CORRELATION, "Token and pattern lists",
                        "Known tokens, values to ignore and custom regexes.",
                        "known tokens exclude values custom regex editor lists",
                        SettingsDialog.button("Edit…", () -> new CorrelationListsDialog(ownerWindow(dialog),
                                propertiesPath).setVisible(true))),
                new SettingsDialog.Setting(SettingsDialog.Section.CORRELATION, "Correlation Studio window",
                        "Detect dynamic tokens and apply extractors across samplers.",
                        "open correlation studio extractor sampler dynamic token",
                        SettingsDialog.navigationButton("Open…", dialog, () -> {
                            GuiPackage gui = GuiPackage.getInstance();
                            new CorrelationReviewDialog(gui == null ? null : gui.getMainFrame())
                                    .setVisible(true);
                        })));
    }

    private static Window ownerWindow(Component dialog) {
        return dialog instanceof Window window ? window : javax.swing.SwingUtilities.getWindowAncestor(dialog);
    }
}
