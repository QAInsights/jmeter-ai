package org.qainsights.jmeter.ai.claudecode;

import com.jediterm.pty.PtyProcessTtyConnector;
import com.jediterm.terminal.TtyConnector;
import com.jediterm.terminal.ui.JediTermWidget;
import com.pty4j.PtyProcess;
import com.pty4j.PtyProcessBuilder;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.save.SaveService;
import org.apache.jorphan.collections.HashTree;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.terminal.DisabledTtyConnector;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.Timer;
import java.awt.*;
import java.io.File;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A JPanel that embeds a full terminal emulator (JediTerm) running Claude Code.
 * <p>
 * Uses JediTerm + pty4j for a rich terminal experience with:
 * <ul>
 * <li>Full ANSI/xterm color support</li>
 * <li>Interactive permission prompts</li>
 * <li>Cursor control, scrollback, and copy/paste</li>
 * <li>Native PTY on Windows, macOS, and Linux</li>
 * </ul>
 */
public class ClaudeCodePanel extends JPanel {
    private static final Logger log = LoggerFactory.getLogger(ClaudeCodePanel.class);

    private JediTermWidget terminalWidget;
    private JLabel statusLabel;
    private PtyProcess ptyProcess;
    private final AtomicReference<PtyProcess> contextWriteProcess = new AtomicReference<>();
    private volatile String testPlanFilePath;
    private Timer fileWatchTimer;
    private long lastKnownModified;
    private JMeterActionBridge actionBridge;
    private File claudeMdFile;
    private boolean claudeMdCreatedBySession;


    private JComboBox<AiCliAdapter> cliComboBox;
    private List<AiCliAdapter> availableClis;
    private AiCliAdapter selectedCli;

    public ClaudeCodePanel() {
        setLayout(new BorderLayout());
        setBackground(ThemeColors.canvas());
        setPreferredSize(new Dimension(600, 600));
        setMinimumSize(new Dimension(400, 300));

        availableClis = detectAvailableClis();
        if (!availableClis.isEmpty()) {
            selectedCli = availableClis.get(0);
        }

        // Header panel
        add(createHeaderPanel(), BorderLayout.NORTH);

        if (availableClis.isEmpty()) {
            JLabel noCliLabel = new JLabel(
                    "<html><center>No AI CLIs were detected on your PATH.<br>"
                            + "Install Claude Code, OpenAI Codex, OpenCode, Copilot, Antigravity, or Grok CLI "
                            + "and ensure it is on your PATH.</center></html>",
                    SwingConstants.CENTER);
            noCliLabel.setForeground(ThemeColors.foreground());
            noCliLabel.setFont(UiTokens.body(noCliLabel.getFont()));
            add(noCliLabel, BorderLayout.CENTER);

            if (statusLabel != null) {
                statusLabel.setText("● Not Found");
                statusLabel.setForeground(ThemeColors.error());
            }
        } else {
            // Terminal widget
            terminalWidget = createTerminalWidget();
            add(terminalWidget.getComponent(), BorderLayout.CENTER);

            // Start Claude Code in the terminal
            startClaudeCode();
        }
    }

    public void focusTerminal() {
        if (terminalWidget != null) {
            SwingUtilities.invokeLater(() -> terminalWidget.getComponent().requestFocusInWindow());
        }
    }

    private List<AiCliAdapter> detectAvailableClis() {
        List<AiCliAdapter> available = new ArrayList<>();

        // Each adapter is evaluated through CliDetector, which logs the reason
        // (disabled by config / not on PATH / detected) so users can tell the
        // three failure modes apart instead of seeing a generic "not detected".
        CliDetector.evaluate(new ClaudeCodeCliAdapter(), log).ifPresent(available::add);
        CliDetector.evaluate(new OpenAiCodexCliAdapter(), log).ifPresent(available::add);
        CliDetector.evaluate(new OpenCodeCliAdapter(), log).ifPresent(available::add);
        CliDetector.evaluate(new CopilotCliAdapter(), log).ifPresent(available::add);
        CliDetector.evaluate(new AntigravityCliAdapter(), log).ifPresent(available::add);
        CliDetector.evaluate(new GrokCliAdapter(), log).ifPresent(available::add);

        return available;
    }

    /**
     * Creates the JediTerm terminal widget with a dark-themed settings provider.
     */
    private JediTermWidget createTerminalWidget() {
        DarkTerminalSettingsProvider settings = new DarkTerminalSettingsProvider();
        JediTermWidget widget = new JediTermWidget(settings);
        return widget;
    }

    /**
     * Creates the header panel with title and control buttons.
     */
    private JPanel createHeaderPanel() {
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(ThemeColors.surface());
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(8, 12, 8, 12)));

        // Left: title + status
        JPanel leftPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        leftPanel.setOpaque(false);

        JLabel terminalLogo = new JLabel(ClaudeCodeMenuItem.getClaudeCodeIcon(32));
        terminalLogo.setToolTipText("Feather Wand AI CLI Terminal");
        terminalLogo.getAccessibleContext().setAccessibleName("Feather Wand AI CLI Terminal");
        leftPanel.add(terminalLogo);

        if (availableClis == null || availableClis.isEmpty()) {
            JLabel titleLabel = new JLabel("AI CLI Terminal");
            titleLabel.setFont(UiTokens.heading(titleLabel.getFont()));
            titleLabel.setForeground(ThemeColors.foreground());
            leftPanel.add(titleLabel);
        } else {
            cliComboBox = new JComboBox<>(availableClis.toArray(new AiCliAdapter[0]));
            if (selectedCli != null) {
                cliComboBox.setSelectedItem(selectedCli);
            }
            cliComboBox.setFont(UiTokens.heading(cliComboBox.getFont()));
            cliComboBox.addActionListener(e -> {
                AiCliAdapter newSelected = (AiCliAdapter) cliComboBox.getSelectedItem();
                if (newSelected != null && !newSelected.equals(selectedCli)) {
                    selectedCli = newSelected;
                    restartClaudeCode();
                }
            });
            leftPanel.add(cliComboBox);
        }

        statusLabel = new JLabel("\u25CF Starting...");
        statusLabel.setFont(UiTokens.caption(statusLabel.getFont()));
        statusLabel.setForeground(ThemeColors.warning());
        leftPanel.add(statusLabel);

        header.add(leftPanel, BorderLayout.WEST);

        // Right: control buttons
        JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        buttonPanel.setOpaque(false);

        JButton reloadBtn = createHeaderButton("\u21BB Reload", "Reload test plan from disk");
        reloadBtn.addActionListener(e -> reloadTestPlan());
        buttonPanel.add(reloadBtn);

        JButton refreshBtn = createHeaderButton("\u21BB Context", "Send test plan context to AI CLI");
        refreshBtn.addActionListener(e -> sendTestPlanContext());
        buttonPanel.add(refreshBtn);

        JButton restartBtn = createHeaderButton("\u25B6 Restart", "Restart AI CLI");
        restartBtn.addActionListener(e -> restartClaudeCode());
        buttonPanel.add(restartBtn);

        JButton stopBtn = createHeaderButton("\u25A0 Stop", "Stop AI CLI");
        stopBtn.addActionListener(e -> stopClaudeCode());
        buttonPanel.add(stopBtn);

        header.add(buttonPanel, BorderLayout.EAST);

        return header;
    }

    /**
     * Creates a styled header button.
     */
    private JButton createHeaderButton(String text, String tooltip) {
        JButton button = new JButton(text);
        button.setToolTipText(tooltip);
        button.setFont(UiTokens.caption(button.getFont()));
        button.setBackground(ThemeColors.elevatedSurface());
        button.setForeground(ThemeColors.foreground());
        button.setFocusPainted(false);
        button.setContentAreaFilled(false);
        button.setOpaque(true);
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemeColors.separator(), 1, true),
                BorderFactory.createEmptyBorder(3, 8, 3, 8)));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return button;
    }

    /**
     * Starts Claude Code in the JediTerm terminal via a PTY process.
     */
    private void startClaudeCode() {
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                try {
                    String claudeBinary = selectedCli != null ? selectedCli.getBinaryPath() : null;
                    if (claudeBinary != null && !claudeBinary.isEmpty()) {

                        log.info("Starting CLI via PTY from: {}", claudeBinary);

                        // Get test plan file path from JMeter
                        testPlanFilePath = null;
                        String testPlanDir = null;
                        try {
                            GuiPackage guiPackage = GuiPackage.getInstance();
                            if (guiPackage != null) {
                                String filePath = guiPackage.getTestPlanFile();
                                testPlanFilePath = filePath;
                                if (testPlanFilePath != null && !testPlanFilePath.isEmpty()) {
                                    File testPlanFile = new File(testPlanFilePath);
                                    if (testPlanFile.exists()) {
                                        testPlanDir = testPlanFile.getParent();
                                        log.info("Test plan file: {}", testPlanFilePath);
                                        log.info("Working directory: {}", testPlanDir);
                                    }
                                }
                            }
                        } catch (Exception e) {
                            log.warn("Could not get test plan file path from JMeter", e);
                        }

                        // Build the system prompt with test plan context
                        String testPlanContext = TestPlanSerializer.serializeTestPlan();
                        String systemPrompt = buildSystemPrompt(testPlanContext, testPlanFilePath);

                        // Write system prompt as CLAUDE.md only when no existing CLAUDE.md
                        // is present, so user/repo instructions are never overwritten or deleted.
                        claudeMdCreatedBySession = false;
                        if (testPlanDir != null) {
                            File candidate = new File(testPlanDir, "CLAUDE.md");
                            try {
                                Files.write(candidate.toPath(),
                                        systemPrompt.getBytes(StandardCharsets.UTF_8),
                                        StandardOpenOption.CREATE_NEW);
                                claudeMdFile = candidate;
                                claudeMdCreatedBySession = true;
                                log.info("Wrote session CLAUDE.md to: {}", claudeMdFile.getAbsolutePath());
                            } catch (FileAlreadyExistsException exists) {
                                claudeMdFile = null;
                                log.info("Preserving existing CLAUDE.md at: {}", candidate.getAbsolutePath());
                            } catch (Exception e) {
                                log.warn("Could not write CLAUDE.md", e);
                                claudeMdFile = null;
                            }
                        }

                        // Build command with arguments (each adapter provides its own flags)
                        List<String> command = selectedCli != null
                                ? selectedCli.buildCommand(testPlanDir)
                                : new ArrayList<>(Arrays.asList(claudeBinary));

                        // Set up environment
                        Map<String, String> env = new HashMap<>(System.getenv());
                        env.put("TERM", "xterm-256color");
                        env.put("LANG", "en_US.UTF-8");
                        env.put("LC_ALL", "en_US.UTF-8");
                        env.put("PYTHONIOENCODING", "utf-8"); // Just in case

                        // Pass JMETER_HOME so Claude Code can run JMeter CLI for non-GUI mode
                        String jmeterHome = org.apache.jmeter.util.JMeterUtils.getJMeterHome();
                        if (jmeterHome != null && !jmeterHome.isEmpty()) {
                            env.put("JMETER_HOME", jmeterHome);
                        }

                        // Create PTY process
                        PtyProcessBuilder processBuilder = new PtyProcessBuilder(command.toArray(new String[0]))
                                .setEnvironment(env)
                                .setConsole(false)
                                .setInitialColumns(120)
                                .setInitialRows(40);

                        // Set working directory to the test plan's directory
                        if (testPlanDir != null) {
                            processBuilder.setDirectory(testPlanDir);
                        }

                        ptyProcess = processBuilder.start();
                        Telemetry.record(cliFeature(selectedCli));

                        // Create TTY connector
                        TtyConnector connector = new PtyProcessTtyConnector(
                                ptyProcess, StandardCharsets.UTF_8);

                        // Connect to the terminal widget
                        SwingUtilities.invokeLater(() -> {
                            terminalWidget.setTtyConnector(connector);
                            terminalWidget.start();

                            statusLabel.setText("\u25CF Running");
                            statusLabel.setToolTipText(null);
                            statusLabel.setForeground(ThemeColors.success());
                            terminalWidget.getComponent().requestFocusInWindow();
                        });

                        // Start file watcher to detect .jmx modifications
                        startFileWatcher();

                        // Start action bridge so Claude Code can trigger JMeter actions
                        if (testPlanDir != null) {
                            actionBridge = new JMeterActionBridge(new File(testPlanDir));
                            actionBridge.setReloadCallback(() -> reloadTestPlan());
                            actionBridge.startWatching();
                        }

                        // Monitor process exit
                        int exitCode = ptyProcess.waitFor();
                        log.info("Claude Code exited with code: {}", exitCode);

                        SwingUtilities.invokeLater(() -> {
                            statusLabel.setText("\u25CF Exited (" + exitCode + ")");
                            statusLabel.setForeground(ThemeColors.error());
                        });
                    } else {
                        String enableKey = selectedCli != null && !selectedCli.enablementProperty().isEmpty()
                                ? selectedCli.enablementProperty()
                                : "jmeter.ai.terminal.<cli>.enabled";
                        log.info("CLI binary not available. Enable the CLI in user.properties "
                                + "({}=true) and ensure it is on PATH.", enableKey);
                        SwingUtilities.invokeLater(() -> {
                            terminalWidget.setTtyConnector(new DisabledTtyConnector());
                            terminalWidget.start();
                            statusLabel.setText("\u25CF Disabled");
                            statusLabel.setToolTipText(
                                    "CLI unavailable. Set " + enableKey + "=true "
                                            + "in user.properties (or jmeter.properties), install the CLI on PATH, and restart JMeter.");
                            statusLabel.setForeground(ThemeColors.error());
                        });
                    }

                } catch (Exception e) {
                    log.error("Failed to start Claude Code via PTY", e);
                    SwingUtilities.invokeLater(() -> {
                        statusLabel.setText("\u25CF Error");
                        statusLabel.setForeground(ThemeColors.error());
                    });
                }
                return null;
            }
        }.execute();
    }

    private static TelemetryFeature cliFeature(AiCliAdapter adapter) {
        if (adapter instanceof ClaudeCodeCliAdapter) {
            return TelemetryFeature.CLI_CLAUDECODE;
        }
        if (adapter instanceof OpenAiCodexCliAdapter) {
            return TelemetryFeature.CLI_CODEX;
        }
        if (adapter instanceof OpenCodeCliAdapter) {
            return TelemetryFeature.CLI_OPENCODE;
        }
        if (adapter instanceof CopilotCliAdapter) {
            return TelemetryFeature.CLI_COPILOT;
        }
        if (adapter instanceof AntigravityCliAdapter) {
            return TelemetryFeature.CLI_ANTIGRAVITY;
        }
        if (adapter instanceof GrokCliAdapter) {
            return TelemetryFeature.CLI_GROK;
        }
        return TelemetryFeature.CLI_OTHER;
    }

    /**
     * Sends the current test plan context to Claude Code by typing it into the
     * terminal.
     */
    private void sendTestPlanContext() {
        PtyProcess process = ptyProcess;
        if (process == null || !process.isAlive()) {
            return;
        }
        PtyProcess pending = contextWriteProcess.get();
        if (pending == process || !contextWriteProcess.compareAndSet(pending, process)) {
            log.info("Test plan context send already in progress; skipping");
            return;
        }
        try {
            String context = TestPlanSerializer.serializeTestPlan();
            String message = "Here is the updated JMeter test plan context:\n" + context + "\n";
            byte[] messageBytes = message.getBytes(StandardCharsets.UTF_8);
            Thread contextWriter = new Thread(() -> {
                try {
                    OutputStream outputStream = process.getOutputStream();
                    outputStream.write(messageBytes);
                    outputStream.flush();
                } catch (Exception e) {
                    log.error("Failed to send context to Claude Code", e);
                } finally {
                    contextWriteProcess.compareAndSet(process, null);
                }
            }, "feather-wand-cli-context");
            contextWriter.setDaemon(true);
            contextWriter.start();
        } catch (Exception e) {
            contextWriteProcess.compareAndSet(process, null);
            log.error("Failed to send context to Claude Code", e);
        }
    }

    /**
     * Restarts Claude Code.
     */
    private void restartClaudeCode() {
        stopClaudeCode();
        // Small delay to let the old process die
        Timer timer = new Timer(500, e -> {
            // Recreate the terminal widget
            remove(terminalWidget.getComponent());
            terminalWidget = createTerminalWidget();
            add(terminalWidget.getComponent(), BorderLayout.CENTER);
            revalidate();
            repaint();
            startClaudeCode();
        });
        timer.setRepeats(false);
        timer.start();
    }

    /**
     * Builds the system prompt with test plan context.
     */
    private String buildSystemPrompt(String testPlanContext, String testPlanFilePath) {
        StringBuilder sb = new StringBuilder();

        sb.append(getDefaultPromptFromProperties()).append("\n");

        if (testPlanFilePath != null && !testPlanFilePath.isEmpty()) {
            sb.append("IMPORTANT: The JMeter test plan file is located at: ").append(testPlanFilePath).append("\n");
        }

        // Running JMeter tests instructions
        String testPlanDir = "";
        if (testPlanFilePath != null && !testPlanFilePath.isEmpty()) {
            File f = new File(testPlanFilePath);
            testPlanDir = f.getParent();
        }

        sb.append("## Running JMeter Tests\n\n");
        sb.append("### GUI Mode (default - use when user says \"run\", \"start\", \"execute the test\"):\n");
        sb.append("To start the test in GUI mode, create a file with the content \"start\":\n");
        sb.append("  echo \"start\" > ").append(testPlanDir).append("/.jmeter-claude-action\n");
        sb.append("To stop a running test:\n");
        sb.append("  echo \"stop\" > ").append(testPlanDir).append("/.jmeter-claude-action\n");
        sb.append("To gracefully shut down a running test:\n");
        sb.append("  echo \"shutdown\" > ").append(testPlanDir).append("/.jmeter-claude-action\n\n");

        sb.append("### Refreshing the JMeter GUI after editing the .jmx file:\n");
        sb.append("IMPORTANT: After ANY modification to the .jmx file (adding, editing, or deleting elements), ");
        sb.append("you MUST trigger a reload so changes appear in the JMeter GUI:\n");
        sb.append("  echo \"reload\" > ").append(testPlanDir).append("/.jmeter-claude-action\n\n");

        String jmeterHome = null;
        try {
            jmeterHome = org.apache.jmeter.util.JMeterUtils.getJMeterHome();
        } catch (Exception ignored) {
        }

        sb.append("### Non-GUI / CLI Mode (use when user explicitly says \"non-gui\", \"CLI mode\", \"headless\"):\n");
        sb.append("Run JMeter from the command line:\n");
        if (jmeterHome != null && !jmeterHome.isEmpty()) {
            sb.append("  ").append(jmeterHome).append("/bin/jmeter -n -t ")
                    .append(testPlanFilePath != null ? testPlanFilePath : "<testplan.jmx>")
                    .append(" -l results.jtl -e -o report/\n");
        } else {
            sb.append("  $JMETER_HOME/bin/jmeter -n -t ")
                    .append(testPlanFilePath != null ? testPlanFilePath : "<testplan.jmx>")
                    .append(" -l results.jtl -e -o report/\n");
        }
        sb.append("\n");

        sb.append("Current Test Plan Structure:\n\n");
        sb.append(testPlanContext);
        return sb.toString();
    }

    private String getDefaultPromptFromProperties() {
        String getPromptFromProperty = AiConfig.getProperty("jmeter.ai.terminal.claudecode.prompt", "");
        if (getPromptFromProperty != null && !getPromptFromProperty.isEmpty()) {
            log.info("The (stripped for brevity) prompt is {}",
                    getPromptFromProperty.substring(0, Math.min(25, getPromptFromProperty.length())));
            return getPromptFromProperty;
        }

        return """
                You are an AI assistant integrated into Apache JMeter via the FeatherWand plugin.
                You have access to the current JMeter test plan structure.
                Help the user with performance testing tasks including:
                Analyzing and optimizing JMeter test plans
                - Creating new test elements (Thread Groups, Samplers, Assertions, etc.)
                - Debugging test plan issues
                - Performance testing best practices
                - JMeter scripting and configuration
                - Write, debug, and test Java code
                - Write, debug, and test Groovy script
                """;
    }

    /**
     * Stops the Claude Code process.
     */
    public void stopClaudeCode() {
        stopFileWatcher();
        cleanupClaudeMd();
        if (actionBridge != null) {
            actionBridge.stopWatching();
            actionBridge = null;
        }
        contextWriteProcess.set(null);
        if (ptyProcess != null && ptyProcess.isAlive()) {
            ptyProcess.destroyForcibly();
            SwingUtilities.invokeLater(() -> {
                statusLabel.setText("\u25CF Stopped");
                statusLabel.setForeground(ThemeColors.error());
            });
        }
    }

    /**
     * Deletes the CLAUDE.md file created for this session (never a pre-existing user file).
     */
    private void cleanupClaudeMd() {
        if (claudeMdCreatedBySession && claudeMdFile != null) {
            if (claudeMdFile.exists()) {
                claudeMdFile.delete();
                log.info("Cleaned up session CLAUDE.md: {}", claudeMdFile.getAbsolutePath());
            }
        }
        claudeMdFile = null;
        claudeMdCreatedBySession = false;
    }

    /**
     * Reloads the current test plan from disk silently without any dialogs.
     * Preserves the expanded/collapsed state of the tree view.
     */
    private void reloadTestPlan() {
        try {
            GuiPackage guiPackage = GuiPackage.getInstance();
            if (guiPackage == null) {
                return;
            }
            String filePath = guiPackage.getTestPlanFile();
            if (filePath == null || filePath.isEmpty()) {
                return;
            }
            File file = new File(filePath);
            if (!file.exists()) {
                return;
            }

            log.info("Silently reloading test plan from: {}", filePath);

            if (TestPlanReloader.isFileServerBusy()) {
                log.info("Skipping auto-reload because a test is actively running (FileServer has open files).");
                return;
            }

            // Load the tree from the file
            HashTree tree = SaveService.loadTree(file);

            // Replace the tree in JMeter's GUI
            SwingUtilities.invokeLater(() -> {
                try {
                    javax.swing.JTree jTree = guiPackage.getTreeListener().getJTree();
                    TestPlanReloader.applyReloadedTree(guiPackage, jTree, tree, filePath);
                } catch (Exception e) {
                    log.error("Failed to update tree after reload", e);
                }
            });

        } catch (Exception e) {
            log.error("Failed to reload test plan", e);
        }
    }

    /**
     * Starts a timer that watches the .jmx file for modifications.
     * When Claude Code edits the file, it automatically reloads it in JMeter.
     */
    private void startFileWatcher() {
        if (testPlanFilePath == null || testPlanFilePath.isEmpty()) {
            return;
        }
        File file = new File(testPlanFilePath);
        if (!file.exists()) {
            return;
        }
        lastKnownModified = file.lastModified();

        // Poll every 2 seconds
        fileWatchTimer = new Timer(2000, e -> {
            File f = new File(testPlanFilePath);
            if (f.exists()) {
                long currentModified = f.lastModified();
                if (currentModified > lastKnownModified) {
                    lastKnownModified = currentModified;

                    // Suppress auto-reload when a test was recently started via the
                    // action bridge. JMeter may save the .jmx on test start, and
                    // reloading after the test ends would clear View Results Tree.
                    if (actionBridge != null && actionBridge.isRecentlyStarted()) {
                        log.info("Auto-reload suppressed: test recently triggered via action bridge ({})",
                                testPlanFilePath);
                        return;
                    }

                    log.info("Test plan file modified, auto-reloading: {}", testPlanFilePath);
                    reloadTestPlan();
                }
            }
        });
        fileWatchTimer.start();
        log.info("File watcher started for: {}", testPlanFilePath);
    }

    /**
     * Stops the file watcher timer.
     */
    private void stopFileWatcher() {
        if (fileWatchTimer != null) {
            fileWatchTimer.stop();
            fileWatchTimer = null;
        }
    }

    /**
     * Cleans up resources.
     */
    public void dispose() {
        stopClaudeCode();
        if (terminalWidget != null) {
            terminalWidget.close();
        }
    }
}
