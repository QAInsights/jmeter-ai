package org.qainsights.jmeter.ai.gui;

import org.qainsights.jmeter.ai.agent.AgentReviewMode;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsConfirm;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsMnemonics;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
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
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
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

    static final class McpServerDialog extends DsDialog {

        private final DsPill status = new DsPill("Stopped").withStatusDot(true);
        private final JButton toggle = new QuietButton("Start server", QuietButton.Kind.PRIMARY);
        private final DsCheckBox autoStart = new DsCheckBox("Start automatically when JMeter launches");
        private final JTabbedPane clients = new JTabbedPane();
        private final JLabel note = new JLabel();
        private boolean syncingAutoStart;

        McpServerDialog(Window owner) {
            super(owner, "Feather Wand MCP Server",
                    "Let Claude Code, Grok Build, VS Code, Devin or ChatGPT read, edit and run the plan open in JMeter.",
                    null, false, true);

            JPanel root = new JPanel(new BorderLayout(UiTokens.SPACE_3, UiTokens.SPACE_3));
            root.setOpaque(false);
            root.setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4));

            JPanel statusRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            statusRow.setOpaque(false);
            statusRow.add(status);
            root.add(statusRow, BorderLayout.NORTH);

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

            bodyPanel().add(root, BorderLayout.CENTER);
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
            centerOnOwnerWhenOpened();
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
            status.setText(running ? "Running at " + url : "Stopped");
            status.setTone(running ? DsPill.Tone.SUCCESS : DsPill.Tone.NEUTRAL);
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
            String focused = focusedClientControl();
            clients.removeAll();
            addClient("Claude Code", "anthropic", "Run in a terminal:", McpClientSetup.CLAUDE_CODE_GUIDE,
                    McpClientSetup::claudeCode, url, token, tokenError);
            addClient("Grok Build", "grok", "Add to ~/.cursor/mcp.json (Grok Build still uses this folder):",
                    McpClientSetup.GROK_BUILD_GUIDE, McpClientSetup::grokBuild, url, token, tokenError);
            addClient("VS Code", "vscode", "Add to ~/.copilot/mcp-config.json (Copilot in VS Code reads this file):",
                    McpClientSetup.VS_CODE_GUIDE, McpClientSetup::vsCode, url, token, tokenError);
            addClient("Devin", "devin", "Add to " + McpClientSetup.devinFile(System.getProperty("os.name")) + ":",
                    McpClientSetup.DEVIN_GUIDE, McpClientSetup::devin, url, token, tokenError);
            addClient("ChatGPT", "openai", "Add to ~/.codex/config.toml (ChatGPT shares this file with Codex):",
                    McpClientSetup.CHATGPT_GUIDE, McpClientSetup::chatGpt, url, token, tokenError);
            clients.setSelectedIndex(Math.min(selected, clients.getTabCount() - 1));
            DsMnemonics.install(getRootPane());
            restoreClientFocus(focused);
        }

        /** The accessible name of the focused control in the open tab, or null when focus is elsewhere. */
        private String focusedClientControl() {
            Component owner = getMostRecentFocusOwner();
            return owner != null && owner != clients && SwingUtilities.isDescendingFrom(owner, clients)
                    ? owner.getAccessibleContext().getAccessibleName() : null;
        }

        /** The tabs are rebuilt when the window comes back, for example from a guide in the browser. */
        private void restoreClientFocus(String accessibleName) {
            if (accessibleName == null || !(clients.getSelectedComponent() instanceof Container tab)) {
                return;
            }
            Component control = findByAccessibleName(tab, accessibleName);
            if (control != null) {
                // Swing picks a new focus owner of its own while the tabs are rebuilt, so ask after that.
                SwingUtilities.invokeLater(control::requestFocusInWindow);
            }
        }

        private static Component findByAccessibleName(Container parent, String accessibleName) {
            for (Component child : parent.getComponents()) {
                if (child.isFocusable() && child.getAccessibleContext() != null
                        && accessibleName.equals(child.getAccessibleContext().getAccessibleName())) {
                    return child;
                }
                Component nested = child instanceof Container container
                        ? findByAccessibleName(container, accessibleName) : null;
                if (nested != null) {
                    return nested;
                }
            }
            return null;
        }

        private void addClient(String name, String logo, String hint, String guideUrl,
                BiFunction<String, String, String> setup, String url, String token, String tokenError) {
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
            code.setFont(UiTokens.mono(code.getFont()));
            code.setBackground(ThemeColors.codeBackground());
            code.setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2));
            panel.add(DsScrollPane.style(new JScrollPane(code)), BorderLayout.CENTER);

            JButton copy = createCopyButton(() -> {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(full), null);
                Telemetry.record(TelemetryFeature.MCP_SETUP_COPY);
            });
            copy.setToolTipText("Copies the setup with the full token");
            copy.setEnabled(full != null);
            JPanel row = new JPanel(new BorderLayout());
            row.setOpaque(false);
            row.add(copy, BorderLayout.EAST);
            row.add(createGuideButton(name, guideUrl), BorderLayout.WEST);
            panel.add(row, BorderLayout.SOUTH);
            // A logo is drawn in its own color or the text color, never the accent: most owners forbid recoloring.
            Icon mark = BrandLogo.icon(logo, UiTokens.SPACE_4);
            clients.addTab(name, mark == null ? null : new ZoomIcon(mark), panel);
        }

        /** Opens the client's own MCP page, for anyone who wants to look the setup up. */
        private JButton createGuideButton(String client, String url) {
            JButton guide = new QuietButton(client + " MCP guide");
            guide.setIcon(new ZoomIcon(SettingsIcon.EXTERNAL.at(UiTokens.MESSAGE_ACTION_ICON_SIZE)));
            guide.setHorizontalTextPosition(SwingConstants.LEADING);
            guide.setToolTipText("Opens " + url);
            guide.getAccessibleContext().setAccessibleDescription("Opens " + url + " in your browser");
            guide.addActionListener(e -> {
                if (!MarkdownLinkSupport.openUrl(url)) {
                    DsToast.warning(this, "Could not open a browser. The guide is at " + url);
                }
            });
            return guide;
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
