package org.qainsights.jmeter.ai.gui;

import org.qainsights.jmeter.ai.agent.AgentReviewMode;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsConfirm;
import org.qainsights.jmeter.ai.gui.ds.DsMnemonics;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.mcpserver.FeatherWandMcpServer;
import org.qainsights.jmeter.ai.mcpserver.McpClientSetup;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.UserPropertiesWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.function.BiFunction;

/** Run menu entry that opens the MCP server panel: status, start/stop and client setup. */
public class McpServerMenuItem extends JMenuItem {

    private static final Logger log = LoggerFactory.getLogger(McpServerMenuItem.class);
    private static McpServerDialog sharedDialog;

    public McpServerMenuItem() {
        super("Feather Wand MCP Server");
        addActionListener(e -> showDialog());
    }

    private void showDialog() {
        showDialogFor(this);
    }

    /** Saves the auto-start flag, keeping it for this session when the file cannot be written. */
    static boolean saveAutoStartPreference(boolean enabled, Path userPropertiesPath) {
        return McpServerDialog.saveAutoStartPreference(enabled, userPropertiesPath);
    }

    static void showDialogFor(Component anchor) {
        if (sharedDialog == null || !sharedDialog.isDisplayable()) {
            org.apache.jmeter.gui.GuiPackage gui = org.apache.jmeter.gui.GuiPackage.getInstance();
            Window owner = gui != null && gui.getMainFrame() != null
                    ? gui.getMainFrame()
                    : anchor instanceof Window window ? window
                    : anchor != null ? SwingUtilities.getWindowAncestor(anchor) : null;
            sharedDialog = new McpServerDialog(owner);
        } else {
            sharedDialog.refresh();
        }
        sharedDialog.setVisible(true);
        sharedDialog.toFront();
    }

    static final class McpServerDialog extends JDialog {

        private final JLabel status = new JLabel();
        private final JButton toggle = new QuietButton("Start server", QuietButton.Kind.PRIMARY);
        private final DsCheckBox autoStart = new DsCheckBox("Start automatically when JMeter launches");
        private final JTabbedPane clients = new JTabbedPane();
        private final JLabel note = new JLabel();
        private boolean syncingAutoStart;

        McpServerDialog(Window owner) {
            super(owner, "Feather Wand MCP Server", ModalityType.MODELESS);

            JPanel root = new JPanel(new BorderLayout(UiTokens.SPACE_3, UiTokens.SPACE_3));
            root.setBackground(ThemeColors.surface());
            root.setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4));

            JPanel heading = new JPanel();
            heading.setLayout(new BoxLayout(heading, BoxLayout.Y_AXIS));
            heading.setOpaque(false);
            JLabel title = new JLabel("Feather Wand MCP Server");
            title.setFont(UiTokens.title(title.getFont()));
            JLabel subtitle = new JLabel(
                    "Let Claude Code, Grok Build, VS Code, Devin or Codex read, edit and run the plan open in JMeter.");
            subtitle.setFont(UiTokens.caption(subtitle.getFont()));
            subtitle.setForeground(ThemeColors.secondaryText());
            status.setFont(UiTokens.label(status.getFont()));
            for (JLabel label : new JLabel[] {title, subtitle, status}) {
                label.setAlignmentX(Component.LEFT_ALIGNMENT);
            }
            heading.add(title);
            heading.add(Box.createVerticalStrut(UiTokens.SPACE_1));
            heading.add(subtitle);
            heading.add(Box.createVerticalStrut(UiTokens.SPACE_3));
            heading.add(status);
            root.add(heading, BorderLayout.NORTH);

            root.add(clients, BorderLayout.CENTER);

            autoStart.setFont(UiTokens.body(autoStart.getFont()));
            autoStart.setToolTipText("Saves " + FeatherWandMcpServer.ENABLED_KEY
                    + " in user.properties so external AI tools can connect as soon as JMeter opens.");
            autoStart.addActionListener(e -> onAutoStartToggled());

            note.setFont(UiTokens.caption(note.getFont()));
            note.setForeground(ThemeColors.secondaryText());

            JPanel info = new JPanel(new BorderLayout(0, UiTokens.SPACE_2));
            info.setOpaque(false);
            info.add(autoStart, BorderLayout.NORTH);
            info.add(note, BorderLayout.CENTER);

            JButton newToken = new QuietButton("New token");
            newToken.setToolTipText("Replace the token. Clients set up with the old one stop working.");
            newToken.addActionListener(e -> onNewToken());
            JButton close = new QuietButton("Close");
            close.addActionListener(e -> dispose());
            toggle.addActionListener(e -> onToggle());

            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
            buttons.setOpaque(false);
            buttons.add(newToken);
            buttons.add(close);
            buttons.add(toggle);

            JPanel south = new JPanel(new BorderLayout(0, UiTokens.SPACE_3));
            south.setOpaque(false);
            south.add(info, BorderLayout.NORTH);
            south.add(buttons, BorderLayout.SOUTH);
            root.add(south, BorderLayout.SOUTH);

            setContentPane(root);
            getRootPane().registerKeyboardAction(
                    e -> dispose(),
                    javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0),
                    javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW);
            Runnable stateListener = this::refresh;
            FeatherWandMcpServer.addStateListener(stateListener);
            addWindowListener(new java.awt.event.WindowAdapter() {
                @Override
                public void windowActivated(java.awt.event.WindowEvent event) {
                    refresh();
                }

                @Override
                public void windowClosed(java.awt.event.WindowEvent event) {
                    FeatherWandMcpServer.removeStateListener(stateListener);
                }
            });
            refresh();
            setMinimumSize(new Dimension(620, 440));
            pack();
            setLocationRelativeTo(owner);
            DsMnemonics.install(getRootPane());
        }

        private void onToggle() {
            if (FeatherWandMcpServer.isRunning()) {
                try {
                    FeatherWandMcpServer.stop();
                } catch (RuntimeException e) {
                    DsToast.error(this, "The MCP server could not stop cleanly.\n" + e.getMessage());
                }
            } else {
                try {
                    FeatherWandMcpServer.startManually();
                } catch (IOException | RuntimeException e) {
                    DsToast.error(this, "The MCP server could not start on "
                            + FeatherWandMcpServer.url() + ".\n" + e.getMessage()
                            + "\n\nIf another program uses the port, set " + FeatherWandMcpServer.PORT_KEY
                            + " in user.properties and click Start server again.");
                }
            }
            refresh();
        }

        private void onAutoStartToggled() {
            if (syncingAutoStart) {
                return;
            }
            if (!saveAutoStartPreference(autoStart.isSelected(), UserPropertiesWriter.resolve())) {
                DsToast.warning(this,
                        "Auto-start preference applies to this session but could not be saved to user.properties.");
            }
        }

        static boolean isAutoStartEnabled() {
            return Boolean.parseBoolean(AiConfig.getProperty(FeatherWandMcpServer.ENABLED_KEY, "false"));
        }

        static boolean saveAutoStartPreference(boolean enabled, Path userPropertiesPath) {
            LinkedHashMap<String, String> values = new LinkedHashMap<>();
            values.put(FeatherWandMcpServer.ENABLED_KEY, String.valueOf(enabled));
            try {
                UserPropertiesWriter.apply(userPropertiesPath, values);
                return true;
            } catch (IOException e) {
                UserPropertiesWriter.applyInMemory(values);
                log.warn("Could not persist MCP auto-start preference to {}", userPropertiesPath, e);
                return false;
            }
        }

        private void onNewToken() {
            if (!DsConfirm.ask(this, "Replace token",
                    "Replace the token? Clients set up with the current one will need the new setup.",
                    "Replace token", "Cancel", true)) {
                return;
            }
            try {
                FeatherWandMcpServer.regenerateToken();
            } catch (IOException | RuntimeException e) {
                DsToast.error(this, "Could not write a new token: " + e.getMessage());
            }
            refresh();
        }

        void refresh() {
            boolean running = FeatherWandMcpServer.isRunning();
            String url = FeatherWandMcpServer.url();
            status.setText(running ? "\u25CF  Running at " + url : "\u25CF  Stopped");
            status.setForeground(running ? ThemeColors.success() : ThemeColors.secondaryText());
            toggle.setText(running ? "Stop server" : "Start server");
            note.setText("<html>Only this computer can connect, and every request needs the token. "
                    + (FeatherWandMcpServer.confirmsDestructive()
                            ? "Delete, move, open and correlation edits still ask you in JMeter first."
                            : "Delete, move, open and correlation edits run without asking, because "
                                    + AgentReviewMode.KEY + "=full-auto.")
                    + "</html>");

            syncingAutoStart = true;
            try {
                autoStart.setSelected(isAutoStartEnabled());
            } finally {
                syncingAutoStart = false;
            }

            String token;
            String tokenError = null;
            try {
                token = FeatherWandMcpServer.token();
            } catch (IOException e) {
                token = null;
                tokenError = "The token in ~/.jmeter-ai/mcp-token could not be read or written: " + e.getMessage();
            }
            int selected = Math.max(0, clients.getSelectedIndex());
            clients.removeAll();
            addClient("Claude Code", "Run in a terminal:", McpClientSetup::claudeCode, url, token, tokenError);
            addClient("Grok Build", "Add to ~/.cursor/mcp.json:", McpClientSetup::grokBuild, url, token, tokenError);
            addClient("VS Code", "Add to .vscode/mcp.json:", McpClientSetup::vsCode, url, token, tokenError);
            addClient("Devin", "Add to " + McpClientSetup.devinFile(System.getProperty("os.name")) + ":",
                    McpClientSetup::devin, url, token, tokenError);
            addClient("Codex", "Add to ~/.codex/config.toml:", McpClientSetup::codex, url, token, tokenError);
            clients.setSelectedIndex(Math.min(selected, clients.getTabCount() - 1));
            DsMnemonics.install(getRootPane());
        }

        private void addClient(String name, String hint, BiFunction<String, String, String> setup,
                String url, String token, String tokenError) {
            String full = token == null ? null : setup.apply(url, token);
            String masked = token == null ? tokenError : setup.apply(url, mask(token));

            JPanel panel = new JPanel(new BorderLayout(0, UiTokens.SPACE_2));
            panel.setOpaque(false);
            panel.setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_3, UiTokens.SPACE_3, UiTokens.SPACE_3, UiTokens.SPACE_3));
            JLabel hintLabel = new JLabel(hint);
            hintLabel.setFont(UiTokens.caption(hintLabel.getFont()));
            hintLabel.setForeground(ThemeColors.secondaryText());
            panel.add(hintLabel, BorderLayout.NORTH);

            JTextArea code = new JTextArea(masked);
            code.setEditable(false);
            code.getAccessibleContext().setAccessibleName(name + " setup");
            code.setLineWrap(true);
            code.setFont(new Font(Font.MONOSPACED, Font.PLAIN, code.getFont().getSize()));
            code.setBackground(ThemeColors.codeBackground());
            code.setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2));
            JScrollPane scroll = new JScrollPane(code);
            scroll.setBorder(BorderFactory.createLineBorder(ThemeColors.separator(), 1, true));
            panel.add(scroll, BorderLayout.CENTER);

            JButton copy = createCopyButton(() -> {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(full), null);
                Telemetry.record(TelemetryFeature.MCP_SETUP_COPY);
            });
            copy.setToolTipText("Copies the setup with the full token");
            copy.setEnabled(full != null);
            JPanel row = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
            row.setOpaque(false);
            row.add(copy);
            panel.add(row, BorderLayout.SOUTH);
            clients.addTab(name, panel);
        }

        static JButton createCopyButton(Runnable copySetup) {
            JButton copy = new QuietButton("Copy setup", QuietButton.Kind.OUTLINED);
            Timer reset = new Timer(1500, e -> copy.setText("Copy setup"));
            reset.setRepeats(false);
            copy.addActionListener(e -> {
                copySetup.run();
                copy.setText("Copied");
                reset.restart();
            });
            return copy;
        }

        static String mask(String token) {
            return token.length() <= 6 ? "******" : token.substring(0, 6) + "******";
        }
    }
}
