package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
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
import org.qainsights.jmeter.ai.telemetry.Telemetry;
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
        if (dialog instanceof Window window) {
            FeatherWandMcpServer.addStateListener(refresh);
            window.addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosed(WindowEvent event) {
                    FeatherWandMcpServer.removeStateListener(refresh);
                }
            });
        }
        refresh.run();
        JPanel serverControl = new JPanel(new FlowLayout(FlowLayout.LEADING, UiTokens.SPACE_2, 0));
        serverControl.setOpaque(false);
        serverControl.add(status);
        serverControl.add(toggle);

        String defaultPort = String.valueOf(FeatherWandMcpServer.DEFAULT_PORT);
        String[] goodPort = {SettingsControls.read(FeatherWandMcpServer.PORT_KEY, defaultPort)};
        PlaceholderTextField[] portField = new PlaceholderTextField[1];
        PlaceholderTextField port = SettingsControls.intField(dialog, propertiesPath,
                FeatherWandMcpServer.PORT_KEY, defaultPort, 1, 65535,
                () -> {
                    String saved = SettingsControls.read(FeatherWandMcpServer.PORT_KEY, defaultPort);
                    if (!FeatherWandMcpServer.isRunning()) {
                        goodPort[0] = saved;
                        refresh.run();
                        return;
                    }
                    try {
                        FeatherWandMcpServer.stop();
                        FeatherWandMcpServer.startManually();
                        goodPort[0] = saved;
                    } catch (IOException | RuntimeException ex) {
                        boolean restored = SettingsControls.save(dialog, propertiesPath,
                                FeatherWandMcpServer.PORT_KEY, goodPort[0]);
                        boolean backUp = false;
                        String recovery = restored ? null : "the previous port could not be restored";
                        if (restored) {
                            portField[0].setText(goodPort[0]);
                            try {
                                FeatherWandMcpServer.startManually();
                                backUp = true;
                            } catch (IOException | RuntimeException restart) {
                                recovery = "restarting on the previous port failed: " + restart.getMessage();
                            }
                        }
                        if (backUp) {
                            DsToast.error(dialog, "The MCP server could not restart on the new port, so it "
                                    + "stayed at " + FeatherWandMcpServer.url() + ".\n" + ex.getMessage());
                        } else {
                            DsToast.error(dialog, "The MCP server is stopped: it could not restart on the new "
                                    + "port and " + recovery + ".\n" + ex.getMessage());
                        }
                    }
                    refresh.run();
                });
        portField[0] = port;
        port.setColumns(6);
        port.getAccessibleContext().setAccessibleName("MCP server port");

        return List.of(
                new SettingsDialog.Setting(SettingsDialog.Section.MCP_SERVER, "MCP Server",
                        "Let Claude Code, Grok Build, VS Code, Devin or ChatGPT read, edit and run the open test plan.",
                        "mcp server start stop running url token client ide", serverControl),
                new SettingsDialog.Setting(SettingsDialog.Section.MCP_SERVER, "Start with JMeter",
                        "The server starts as soon as JMeter opens.",
                        "auto start launch boot enabled",
                        autoStartBox(dialog, propertiesPath)),
                new SettingsDialog.Setting(SettingsDialog.Section.MCP_SERVER, "Port",
                        "A running server restarts on the new port.",
                        "port number network listen 7397", new DsField(port)),
                new SettingsDialog.Setting(SettingsDialog.Section.MCP_SERVER, "Client setup",
                        "Copy the connection details for your AI client, including the token.",
                        "claude code grok build cursor vscode github copilot devin windsurf chatgpt codex config setup copy token",
                        SettingsDialog.button("Client setup…", () -> McpServerMenuItem.showDialogFor(dialog))));
    }

    /**
     * Same failure behavior as the client-setup dialog: a failed write still applies for this session.
     */
    private static org.qainsights.jmeter.ai.gui.ds.DsCheckBox autoStartBox(Component dialog, Path propertiesPath) {
        org.qainsights.jmeter.ai.gui.ds.DsCheckBox box = new org.qainsights.jmeter.ai.gui.ds.DsCheckBox();
        box.getAccessibleContext().setAccessibleName("Start with JMeter");
        box.setSelected(SettingsControls.readBoolean(FeatherWandMcpServer.ENABLED_KEY, false));
        if (dialog instanceof Window window) {
            window.addWindowListener(new WindowAdapter() {
                @Override
                public void windowActivated(WindowEvent event) {
                    box.setSelected(SettingsControls.readBoolean(FeatherWandMcpServer.ENABLED_KEY, false));
                }
            });
        }
        box.addActionListener(event -> {
            boolean enabled = box.isSelected();
            if (McpServerMenuItem.saveAutoStartPreference(enabled, propertiesPath)) {
                Telemetry.record(enabled
                        ? TelemetryFeature.PREF_MCP_AUTOSTART_ON
                        : TelemetryFeature.PREF_MCP_AUTOSTART_OFF);
            } else {
                DsToast.warning(dialog,
                        "Auto-start applies to this session but could not be saved to user.properties.");
            }
        });
        return box;
    }
}
