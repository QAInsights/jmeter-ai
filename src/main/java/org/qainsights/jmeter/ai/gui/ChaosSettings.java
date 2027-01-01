package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import org.qainsights.jmeter.ai.chaos.ChaosMesh;
import org.qainsights.jmeter.ai.chaos.ChaosPolicy;
import org.qainsights.jmeter.ai.chaos.ChaosRequest;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsConfirm;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/** Settings rows for Chaos Test: enablement, allowed namespaces, production guard and kubectl. */
final class ChaosSettings {

    private ChaosSettings() {
    }

    /** Same shape and 63-character limit as {@code ChaosTarget}. */
    private static final java.util.regex.Pattern NAMESPACE =
            java.util.regex.Pattern.compile("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?");

    static List<SettingsDialog.Setting> rows(Component dialog, Path propertiesPath) {
        PlaceholderTextField namespaces = SettingsControls.textField(dialog, propertiesPath,
                ChaosPolicy.NAMESPACES_KEY, "", ChaosSettings::validateNamespaces, null);
        namespaces.setPlaceholder("staging, qa");
        namespaces.setColumns(14);
        namespaces.getAccessibleContext().setAccessibleName("Allowed chaos namespaces");

        PlaceholderTextField kubectl = SettingsControls.textField(dialog, propertiesPath,
                ChaosMesh.KUBECTL_KEY, "", ChaosSettings::validateKubectl, null);
        kubectl.setPlaceholder("kubectl on your PATH");
        kubectl.setColumns(14);
        kubectl.getAccessibleContext().setAccessibleName("kubectl executable path");

        return List.of(
                new SettingsDialog.Setting(SettingsDialog.Section.CHAOS, "Enable chaos testing",
                        "Break part of a running app on purpose and check the SLA holds.",
                        "chaos fault injection kubernetes pods breaking point",
                        SettingsControls.toggle(dialog, propertiesPath, ChaosPolicy.ENABLED_KEY, false,
                                TelemetryFeature.PREF_CHAOS_ON, TelemetryFeature.PREF_CHAOS_OFF, null)),
                new SettingsDialog.Setting(SettingsDialog.Section.CHAOS, "Allowed namespaces",
                        "Faults are only injected in these comma-separated namespaces.",
                        "namespaces staging qa allowed list kubernetes", new DsField(namespaces)),
                new SettingsDialog.Setting(SettingsDialog.Section.CHAOS, "Allow production targets",
                        "Permit faults in namespaces or cluster contexts that look live, such as prod or production.",
                        "production prod live dangerous risk confirm cluster context",
                        productionToggle(dialog, propertiesPath)),
                new SettingsDialog.Setting(SettingsDialog.Section.CHAOS, "kubectl executable",
                        "Full path to kubectl. Leave empty to use the one on your PATH.",
                        "kubectl path executable binary chaos mesh", new DsField(kubectl)),
                new SettingsDialog.Setting(SettingsDialog.Section.CHAOS, "Chaos Test window",
                        "Set up, review, run and read the verdict. Opens instead of Settings.",
                        "open chaos test window run verdict sla",
                        SettingsDialog.navigationButton("Open…", dialog,
                                () -> ChaosTestDialog.open(ChaosRequest.parse("")))));
    }

    /** Production needs a second look: enabling it asks for a destructive confirmation first. */
    private static DsCheckBox productionToggle(Component dialog, Path propertiesPath) {
        DsCheckBox box = new DsCheckBox();
        box.getAccessibleContext().setAccessibleName("Allow production targets");
        box.setSelected(SettingsControls.readBoolean(ChaosPolicy.ALLOW_PRODUCTION_KEY, false));
        box.addActionListener(event -> {
            boolean enabling = box.isSelected();
            if (enabling && !DsConfirm.ask(dialog, "Allow production targets",
                    "Chaos faults may then be injected into namespaces or cluster contexts whose names look "
                            + "live, such as prod or production. Users of those systems can feel the impact.",
                    "Allow production", "Cancel", true)) {
                box.setSelected(false);
                return;
            }
            if (SettingsControls.save(dialog, propertiesPath, ChaosPolicy.ALLOW_PRODUCTION_KEY,
                    Boolean.toString(enabling))) {
                Telemetry.record(enabling
                        ? TelemetryFeature.PREF_CHAOS_PRODUCTION_ON
                        : TelemetryFeature.PREF_CHAOS_PRODUCTION_OFF);
            } else {
                box.setSelected(!enabling);
            }
        });
        return box;
    }

    private static String validateNamespaces(String value) {
        if (value.isEmpty()) {
            return null;
        }
        for (String entry : value.split(",")) {
            String name = entry.trim();
            if (name.isEmpty() || !NAMESPACE.matcher(name).matches()) {
                return "Namespaces are comma-separated lowercase letters, digits and dashes, such as "
                        + "staging, qa.";
            }
        }
        return null;
    }

    private static String validateKubectl(String value) {
        if (value.isEmpty()) {
            return null;
        }
        try {
            Path path = Path.of(value);
            if (Files.isRegularFile(path) && Files.isExecutable(path)) {
                return null;
            }
        } catch (InvalidPathException | SecurityException ignored) {
        }
        return "That path is not an executable file. Leave it empty to use kubectl from your PATH.";
    }
}
