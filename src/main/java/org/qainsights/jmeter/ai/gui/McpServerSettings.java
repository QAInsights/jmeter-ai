package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.FlowLayout;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import javax.swing.JLabel;
import javax.swing.JPanel;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.mcpserver.FeatherWandMcpServer;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/** Settings rows for the embedded MCP server: run control, auto-start, port and client setup. */
final class McpServerSettings {

    private McpServerSettings() {
    }

    static List<SettingsDialog.Setting> rows(Component dialog, Path propertiesPath) {
        JLabel status = new JLabel();
        status.setFont(UiTokens.caption(status.getFont()));
        DsButton toggle = new DsButton("", DsButton.Kind.OUTLINED).compact();
        Runnable refresh = () -> {
            boolean running = FeatherWandMcpServer.isRunning();
            status.setText(running ? "\u25CF Running at " + FeatherWandMcpServer.url() : "\u25CF Stopped");
            status.setForeground(running ? ThemeColors.success() : ThemeColors.secondaryText());
            toggle.setText(running ? "Stop server" : "Start server");
        };
        toggle.addActionListener(event -> {
            try {
                if (FeatherWandMcpServer.isRunning()) {
                    FeatherWandMcpServer.stop();
                } else {
                    FeatherWandMcpServer.startManually();
                }
            } catch (IOException | RuntimeException ex) {
                DsToast.error(dialog, "The MCP server could not "
                        + (FeatherWandMcpServer.isRunning() ? "stop cleanly" : "start on "
                                + FeatherWandMcpServer.url()) + ".\n" + ex.getMessage());
            }
            refresh.run();
        });
        refresh.run();
        JPanel serverControl = new JPanel(new FlowLayout(FlowLayout.LEADING, UiTokens.SPACE_2, 0));
        serverControl.setOpaque(false);
        serverControl.add(status);
        serverControl.add(toggle);

        PlaceholderTextField port = SettingsControls.intField(dialog, propertiesPath,
                FeatherWandMcpServer.PORT_KEY, String.valueOf(FeatherWandMcpServer.DEFAULT_PORT), 1, 65535,
                () -> {
                    // The port is bound at startup; restart a running server so the edit applies now.
                    if (FeatherWandMcpServer.isRunning()) {
                        try {
                            FeatherWandMcpServer.stop();
                            FeatherWandMcpServer.startManually();
                        } catch (IOException | RuntimeException ex) {
                            DsToast.error(dialog, "The MCP server could not restart on the new port.\n"
                                    + ex.getMessage());
                        }
                    }
                    refresh.run();
                });
        port.setColumns(6);
        port.getAccessibleContext().setAccessibleName("MCP server port");

        return List.of(
                new SettingsDialog.Setting(SettingsDialog.Section.MCP_SERVER, "MCP Server",
                        "Let Claude Code, Cursor, VS Code, Windsurf or Codex read, edit and run the open test plan.",
                        "mcp server start stop running url token client ide", serverControl),
                new SettingsDialog.Setting(SettingsDialog.Section.MCP_SERVER, "Start with JMeter",
                        "The server starts as soon as JMeter opens.",
                        "auto start launch boot enabled",
                        SettingsControls.toggle(dialog, propertiesPath, FeatherWandMcpServer.ENABLED_KEY, false,
                                TelemetryFeature.PREF_MCP_AUTOSTART_ON, TelemetryFeature.PREF_MCP_AUTOSTART_OFF,
                                null)),
                new SettingsDialog.Setting(SettingsDialog.Section.MCP_SERVER, "Port",
                        "A running server restarts on the new port.",
                        "port number network listen 7397", new DsField(port)),
                new SettingsDialog.Setting(SettingsDialog.Section.MCP_SERVER, "Client setup",
                        "Copy the connection details for your AI client, including the token.",
                        "claude code cursor vscode windsurf codex config setup copy token",
                        SettingsDialog.button("Client setup…", () -> McpServerMenuItem.showDialogFor(dialog))));
    }
}
