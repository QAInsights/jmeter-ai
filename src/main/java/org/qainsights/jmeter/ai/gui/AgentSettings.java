package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.nio.file.Path;
import java.util.List;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.fix.FixRequest;
import org.qainsights.jmeter.ai.gui.ds.DsField;

/** Extra Agent section rows: iteration budget and the Make it pass (@fix) limits. */
final class AgentSettings {

    private AgentSettings() {
    }

    static List<SettingsDialog.Setting> extraRows(Component dialog, Path propertiesPath) {
        PlaceholderTextField iterations = SettingsControls.intField(dialog, propertiesPath,
                JMeterAgent.MAX_ITERATIONS_KEY, String.valueOf(JMeterAgent.DEFAULT_MAX_ITERATIONS),
                10, 5000, null);
        iterations.setColumns(5);
        iterations.getAccessibleContext().setAccessibleName("Maximum agent iterations");

        PlaceholderTextField rounds = SettingsControls.intField(dialog, propertiesPath,
                FixRequest.MAX_ROUNDS_KEY, "5", 1, 10, null);
        rounds.setColumns(5);
        rounds.getAccessibleContext().setAccessibleName("Maximum fix rounds");

        PlaceholderTextField timeout = SettingsControls.intField(dialog, propertiesPath,
                FixRequest.TIMEOUT_SECONDS_KEY, "120", 10, 900, null);
        timeout.setColumns(5);
        timeout.getAccessibleContext().setAccessibleName("Fix check timeout in seconds");

        return List.of(
                new SettingsDialog.Setting(SettingsDialog.Section.AGENT, "Maximum iterations",
                        "Upper bound on tool-call steps in one Agent run.",
                        "iterations steps budget tools", new DsField(iterations)),
                new SettingsDialog.Setting(SettingsDialog.Section.AGENT, "Make it pass: rounds",
                        "How many fix-and-check cycles @fix runs before giving up.",
                        "fix make it pass rounds repair loop", new DsField(rounds)),
                new SettingsDialog.Setting(SettingsDialog.Section.AGENT, "Make it pass: check timeout",
                        "Seconds a check run may take before it counts as failed.",
                        "fix timeout seconds check run", new DsField(timeout)),
                new SettingsDialog.Setting(SettingsDialog.Section.AGENT, "Make it pass: multi-user check",
                        "Also verify the fix with a multi-user run before reporting success.",
                        "fix concurrency multi user check verify",
                        SettingsControls.toggle(dialog, propertiesPath, FixRequest.CONCURRENCY_CHECK_KEY,
                                true, null, null, null)));
    }
}
