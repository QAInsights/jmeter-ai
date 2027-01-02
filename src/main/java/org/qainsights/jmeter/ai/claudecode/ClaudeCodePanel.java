package org.qainsights.jmeter.ai.claudecode;

import com.jediterm.pty.PtyProcessTtyConnector;
import com.jediterm.terminal.TtyConnector;
import com.jediterm.terminal.ui.JediTermWidget;
import com.pty4j.PtyProcess;
import com.pty4j.PtyProcessBuilder;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.action.ActionNames;
import org.apache.jmeter.gui.action.ActionRouter;
import org.apache.jmeter.save.SaveService;
import org.apache.jorphan.collections.HashTree;
import org.qainsights.jmeter.ai.gui.BrandLogo;
import org.qainsights.jmeter.ai.gui.FieldComboBox;
import org.qainsights.jmeter.ai.gui.SettingsIcon;
import org.qainsights.jmeter.ai.gui.ZoomIcon;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsConfirm;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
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
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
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

    private static final String INSTALL_GUIDE_URL =
            "https://github.com/QAInsights/jmeter-ai/blob/main/docs/configuration.md#ai-cli-terminal";

    private JediTermWidget terminalWidget;
    private DsPill status;
    private volatile PtyProcess ptyProcess;
    private final AtomicReference<PtyProcess> contextWriteProcess = new AtomicReference<>();
    private final Object sessionLock = new Object();
    private volatile long sessionGeneration;
    /** Bumped when a detection result must be ignored, including after Stop. */
    private long detectionGeneration;
    /** True while the CLI picker is being rebuilt, so that does not restart the session. */
    private boolean suppressCliSelection;
    /** Restart was requested while detection must first choose an enabled CLI. */
    private boolean startAfterDetection;
    private boolean shuttingDown;
    private Timer fileWatchTimer;
    private volatile JMeterActionBridge actionBridge;
    private SessionPromptFile sessionPrompt;


    private JComboBox<AiCliAdapter> cliComboBox;
    private List<AiCliAdapter> availableClis;
    private AiCliAdapter selectedCli;

    public ClaudeCodePanel() {
        setLayout(new BorderLayout());
        setBackground(ThemeColors.canvas());
        setPreferredSize(new Dimension(600, 600));
        setMinimumSize(new Dimension(400, 300));

        // Detection spawns one process per CLI, so it must not run on the EDT.
        availableClis = List.of();
        add(createHeaderPanel(), BorderLayout.NORTH);

        JLabel detecting = new JLabel("Detecting AI CLIs…", SwingConstants.CENTER);
        detecting.setForeground(ThemeColors.secondaryText());
        detecting.setFont(UiTokens.body(detecting.getFont()));
        add(detecting, BorderLayout.CENTER);

        detectAsync();
    }

    /**
     * Re-detects CLIs in the background and updates the picker. A running session is left alone:
     * newly enabled CLIs appear in the picker, and a disabled CLI keeps running until it is stopped.
     * When the panel had no CLI at all and one is now available, the terminal is built and started.
     */
    public void refreshAvailableClis() {
        detectAsync();
    }

    private void detectAsync() {
        long generation = ++detectionGeneration;
        new SwingWorker<List<AiCliAdapter>, Void>() {
            @Override
            protected List<AiCliAdapter> doInBackground() {
                return detectAvailableClis();
            }

            @Override
            protected void done() {
                if (generation != detectionGeneration) {
                    return;
                }
                try {
                    applyDetectedClis(get());
                } catch (Exception ex) {
                    if (generation == detectionGeneration) {
                        log.warn("CLI detection failed", ex);
                        if (terminalWidget == null) {
                            if (availableClis.isEmpty()) {
                                rebuildBody();
                            }
                            setStatus("Check failed", DsPill.Tone.ERROR);
                        }
                    }
                }
            }
        }.execute();
    }

    private void applyDetectedClis(List<AiCliAdapter> detected) {
        availableClis = detected;
        if (selectedCli == null) {
            selectedCli = detected.stream()
                    .filter(AiCliAdapter::isEnabled)
                    .findFirst()
                    .orElse(null);
        }
        boolean restartAfterDetection = startAfterDetection;
        startAfterDetection = false;
        // A terminal already exists: a late or overlapping detection must only refresh the
        // picker. Rebuilding a live terminal would start a second PTY and leave the first one
        // running; restartAfterDetection means Stop already ended that session.
        if (terminalWidget != null) {
            if (restartAfterDetection) {
                closeTerminalWidget();
                rebuildBody();
                return;
            }
            refreshPicker(detected);
            revalidate();
            repaint();
            return;
        }
        rebuildBody();
    }

    /**
     * Replaces the picker contents without firing a selection change. The running CLI stays
     * selected even when it was just disabled, until the user stops that session.
     */
    private void refreshPicker(List<AiCliAdapter> detected) {
        if (cliComboBox == null) {
            return;
        }
        AiCliAdapter current = selectedCli != null ? selectedCli : (AiCliAdapter) cliComboBox.getSelectedItem();
        suppressCliSelection = true;
        try {
            cliComboBox.removeAllItems();
            boolean found = false;
            for (AiCliAdapter adapter : detected) {
                cliComboBox.addItem(adapter);
                if (current != null && adapter.getName().equals(current.getName())) {
                    found = true;
                }
            }
            if (current != null && !found) {
                cliComboBox.addItem(current);
            }
            if (current != null) {
                for (int i = 0; i < cliComboBox.getItemCount(); i++) {
                    if (cliComboBox.getItemAt(i).getName().equals(current.getName())) {
                        cliComboBox.setSelectedIndex(i);
                        break;
                    }
                }
            }
        } finally {
            suppressCliSelection = false;
        }
    }

    /** Rebuilds header and body from the detected CLIs, starting a session when one is available. */
    private void rebuildBody() {
        removeAll();
        cliComboBox = null;
        add(createHeaderPanel(), BorderLayout.NORTH);

        if (availableClis.isEmpty()) {
            JLabel noCliLabel = new JLabel(
                    "<html><center>No AI CLI was found on your PATH.<br>"
                            + "Install Claude Code, OpenAI Codex, OpenCode,<br>"
                            + "Copilot, Antigravity or Grok CLI, then check again.<br>"
                            + "If it still isn't found, restart JMeter to pick up<br>"
                            + "the new PATH.</center></html>",
                    SwingConstants.CENTER);
            noCliLabel.setForeground(ThemeColors.foreground());
            noCliLabel.setFont(UiTokens.body(noCliLabel.getFont()));
            add(noCliBody(noCliLabel), BorderLayout.CENTER);

            setStatus("Not found", DsPill.Tone.ERROR);
        } else {
            // Terminal widget
            terminalWidget = createTerminalWidget();
            add(terminalWidget.getComponent(), BorderLayout.CENTER);

            // Start Claude Code in the terminal
            startClaudeCode();
        }
        revalidate();
        repaint();
    }

    private void setStatus(String text, DsPill.Tone tone) {
        if (status != null) {
            status.setText(text);
            status.setTone(tone);
            status.setToolTipText(null);
        }
    }

    /** What to do next when there is no CLI to run. */
    private JPanel noCliBody(JLabel message) {
        JButton guide = new DsButton("Install guide", DsButton.Kind.PRIMARY);
        guide.setToolTipText("Opens the list of supported CLIs and their install pages");
        guide.addActionListener(e -> openInstallGuide());
        JButton again = new DsButton("Check again", DsButton.Kind.OUTLINED);
        again.setToolTipText("Looks for installed CLIs again");
        again.addActionListener(e -> {
            setStatus("Checking", DsPill.Tone.WARNING);
            refreshAvailableClis();
        });
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.CENTER, UiTokens.SPACE_2, 0));
        actions.setOpaque(false);
        actions.add(guide);
        actions.add(again);
        JPanel stack = new JPanel(new BorderLayout(0, UiTokens.SPACE_3));
        stack.setOpaque(false);
        stack.add(message, BorderLayout.CENTER);
        stack.add(actions, BorderLayout.SOUTH);
        JPanel centered = new JPanel(new java.awt.GridBagLayout());
        centered.setOpaque(false);
        centered.add(stack);
        return centered;
    }

    private void openInstallGuide() {
        try {
            java.awt.Desktop.getDesktop().browse(java.net.URI.create(INSTALL_GUIDE_URL));
        } catch (IOException | RuntimeException e) {
            log.warn("Could not open the CLI install guide", e);
            DsToast.warning(this, "Could not open a browser. The guide is at " + INSTALL_GUIDE_URL);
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
        // Left: title + status
        JPanel leftPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        leftPanel.setOpaque(false);

        JLabel terminalLogo = new JLabel(new ZoomIcon(BrandLogo.toolIcon("terminal", 32)));
        terminalLogo.setToolTipText("Feather Wand AI CLI Terminal");
        terminalLogo.getAccessibleContext().setAccessibleName("Feather Wand AI CLI Terminal");
        leftPanel.add(terminalLogo);

        if (availableClis == null || availableClis.isEmpty()) {
            JLabel titleLabel = new JLabel("AI CLI Terminal");
            titleLabel.setFont(UiTokens.heading(titleLabel.getFont()));
            titleLabel.setForeground(ThemeColors.foreground());
            leftPanel.add(titleLabel);
        } else {
            cliComboBox = new FieldComboBox<>(
                    availableClis.toArray(new AiCliAdapter[0]), AiCliAdapter::getName);
            if (selectedCli != null) {
                cliComboBox.setSelectedItem(selectedCli);
            }
            cliComboBox.addActionListener(e -> {
                if (suppressCliSelection) {
                    return;
                }
                AiCliAdapter newSelected = (AiCliAdapter) cliComboBox.getSelectedItem();
                if (newSelected != null && !sameCli(newSelected, selectedCli)) {
                    selectedCli = newSelected;
                    restartClaudeCode();
                }
            });
            cliComboBox.getAccessibleContext().setAccessibleName("CLI");
            leftPanel.add(new DsField(cliComboBox));
        }

        status = new DsPill("Starting", DsPill.Tone.WARNING).withStatusDot(true);
        leftPanel.add(status);

        // Right: control buttons
        JPanel buttonPanel = new JPanel(new GridLayout(1, 0, 4, 0));
        buttonPanel.setOpaque(false);

        JButton reloadBtn = createHeaderButton("Reload", SettingsIcon.RELOAD, "Reload test plan from disk");
        reloadBtn.addActionListener(e -> reloadTestPlan(openPlanFile(), true));
        buttonPanel.add(reloadBtn);

        String cliName = selectedCli != null ? selectedCli.getName() : "AI CLI";
        JButton refreshBtn = createHeaderButton("Context", SettingsIcon.SEND, "Send test plan context to " + cliName);
        refreshBtn.addActionListener(e -> sendTestPlanContext());
        buttonPanel.add(refreshBtn);

        JButton restartBtn = createHeaderButton("Restart", SettingsIcon.RUN, "Restart " + cliName);
        restartBtn.addActionListener(e -> restartClaudeCode());
        buttonPanel.add(restartBtn);

        JButton stopBtn = createHeaderButton("Stop", SettingsIcon.STOP, "Stop " + cliName);
        stopBtn.addActionListener(e -> stopClaudeCode());
        buttonPanel.add(stopBtn);

        if (cliComboBox != null) {
            cliComboBox.addActionListener(e -> {
                AiCliAdapter selected = (AiCliAdapter) cliComboBox.getSelectedItem();
                String active = selected != null ? selected.getName() : "AI CLI";
                refreshBtn.setToolTipText("Send test plan context to " + active);
                restartBtn.setToolTipText("Restart " + active);
                stopBtn.setToolTipText("Stop " + active);
            });
        }

        return layoutHeader(leftPanel, buttonPanel);
    }

    static JPanel layoutHeader(JPanel identity, JPanel actions) {
        int horizontalGap = UiTokens.SPACE_2;
        int verticalGap = UiTokens.SPACE_1;
        JPanel header = new JPanel(new BorderLayout(horizontalGap, verticalGap)) {
            private boolean stackActions(int width) {
                Insets insets = getInsets();
                return width > 0 && width - insets.left - insets.right
                        < identity.getPreferredSize().width + horizontalGap + actions.getPreferredSize().width;
            }

            @Override
            public Dimension getPreferredSize() {
                Insets insets = getInsets();
                Dimension left = identity.getPreferredSize();
                Dimension right = actions.getPreferredSize();
                Container parent = getParent();
                int width = getWidth();
                if (parent != null) {
                    Insets parentInsets = parent.getInsets();
                    width = parent.getWidth() - parentInsets.left - parentInsets.right;
                }
                if (stackActions(width)) {
                    return new Dimension(Math.max(left.width, right.width) + insets.left + insets.right,
                            left.height + verticalGap + right.height + insets.top + insets.bottom);
                }
                return new Dimension(left.width + horizontalGap + right.width + insets.left + insets.right,
                        Math.max(left.height, right.height) + insets.top + insets.bottom);
            }

            @Override
            public void doLayout() {
                BorderLayout layout = (BorderLayout) getLayout();
                String position = stackActions(getWidth()) ? BorderLayout.SOUTH : BorderLayout.EAST;
                if (layout.getLayoutComponent(position) != actions) {
                    layout.removeLayoutComponent(actions);
                    layout.addLayoutComponent(actions, position);
                }
                super.doLayout();
            }
        };
        header.setBackground(ThemeColors.surface());
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(8, 12, 8, 12)));
        header.add(identity, BorderLayout.CENTER);
        header.add(actions, BorderLayout.EAST);
        return header;
    }

    /**
     * Creates a styled header button using the shared design system.
     */
    private JButton createHeaderButton(String text, SettingsIcon icon, String tooltip) {
        JButton button = new DsButton(text, DsButton.Kind.OUTLINED).compact();
        button.setIcon(new ZoomIcon(icon.at(UiTokens.MESSAGE_ACTION_ICON_SIZE)));
        button.setToolTipText(tooltip);
        return button;
    }

    private static boolean sameCli(AiCliAdapter left, AiCliAdapter right) {
        if (left == right) {
            return true;
        }
        return left != null && right != null && left.getName().equals(right.getName());
    }

    /**
     * Starts Claude Code in the JediTerm terminal via a PTY process.
     */
    private void startClaudeCode() {
        final long generation;
        synchronized (sessionLock) {
            if (shuttingDown) {
                return;
            }
            generation = ++sessionGeneration;
        }
        AiCliAdapter adapter = selectedCli;
        JediTermWidget widget = terminalWidget;
        File planFile = openPlanFile();
        String planPath = planFile == null ? null : planFile.getPath();
        File planDirectory = planFile != null && planFile.isFile() ? planFile.getParentFile() : null;
        String workingDirectory = planDirectory == null ? null : planDirectory.getPath();
        String prompt = adapter == null ? null
                : buildSystemPrompt(adapter, TestPlanSerializer.serializeTestPlan(), planPath);
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                try {
                    String claudeBinary = adapter != null ? adapter.getBinaryPath() : null;
                    if (claudeBinary != null && !claudeBinary.isEmpty()) {

                        log.info("Starting CLI via PTY from: {}", claudeBinary);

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

                        PtyProcess process;
                        synchronized (sessionLock) {
                            if (generation != sessionGeneration) {
                                return null;
                            }
                            List<String> command = buildSessionCommand(adapter, planDirectory, prompt);
                            PtyProcessBuilder processBuilder = new PtyProcessBuilder(command.toArray(new String[0]))
                                    .setEnvironment(env)
                                    .setConsole(false)
                                    .setInitialColumns(120)
                                    .setInitialRows(40);
                            if (workingDirectory != null) {
                                processBuilder.setDirectory(workingDirectory);
                            }
                            process = processBuilder.start();
                            ptyProcess = process;
                            if (planDirectory != null) {
                                startFileWatcher(planFile, generation);
                                actionBridge = new JMeterActionBridge(planDirectory);
                                actionBridge.setReloadCallback(() -> {
                                    if (generation == sessionGeneration) {
                                        reloadTestPlan(planFile, false);
                                    }
                                });
                                actionBridge.startWatching();
                            }
                        }
                        Telemetry.record(cliFeature(adapter));

                        // Create TTY connector
                        TtyConnector connector = new PtyProcessTtyConnector(
                                process, StandardCharsets.UTF_8);

                        // Connect to the terminal widget
                        updateSessionUi(generation, () -> {
                            widget.setTtyConnector(connector);
                            widget.start();

                            setStatus("Running", DsPill.Tone.SUCCESS);
                            widget.getComponent().requestFocusInWindow();
                        });

                        // Monitor process exit
                        int exitCode = process.waitFor();
                        log.info("Claude Code exited with code: {}", exitCode);

                        updateSessionUi(generation, () -> {
                            setStatus("Exited (" + exitCode + ")", exitCode == 0 ? DsPill.Tone.NEUTRAL : DsPill.Tone.ERROR);
                        });
                    } else {
                        String enableKey = adapter != null && !adapter.enablementProperty().isEmpty()
                                ? adapter.enablementProperty()
                                : "jmeter.ai.terminal.<cli>.enabled";
                        log.info("CLI binary not available. Enable the CLI in user.properties "
                                + "({}=true) and ensure it is on PATH.", enableKey);
                        updateSessionUi(generation, () -> {
                            widget.setTtyConnector(new DisabledTtyConnector());
                            widget.start();
                            setStatus("Disabled", DsPill.Tone.ERROR);
                            status.setToolTipText(
                                    "CLI unavailable. Set " + enableKey + "=true "
                                            + "in user.properties (or jmeter.properties), install the CLI on PATH, and restart JMeter.");
                        });
                    }

                } catch (Exception e) {
                    log.error("Failed to start Claude Code via PTY", e);
                    synchronized (sessionLock) {
                        if (generation == sessionGeneration) {
                            cleanupSession();
                        }
                    }
                    updateSessionUi(generation, () -> {
                        setStatus("Error", DsPill.Tone.ERROR);
                    });
                }
                return null;
            }
        }.execute();
    }

    private List<String> buildSessionCommand(AiCliAdapter adapter, File directory, String prompt)
            throws IOException {
        String workingDirectory = directory == null ? null : directory.getPath();
        if (adapter instanceof ClaudeCodeCliAdapter claude) {
            sessionPrompt = SessionPromptFile.createPrivate(prompt);
            return claude.buildCommand(workingDirectory, sessionPrompt.path());
        }
        if (directory != null) {
            try {
                sessionPrompt = SessionPromptFile.createProjectFallback(directory.toPath(), prompt);
            } catch (FileAlreadyExistsException exists) {
                log.info("Preserving existing CLAUDE.md in {}", directory);
            } catch (IOException ex) {
                log.warn("Could not write session CLAUDE.md", ex);
            }
        }
        return adapter.buildCommand(workingDirectory);
    }

    private void updateSessionUi(long generation, Runnable action) {
        SwingUtilities.invokeLater(() -> {
            if (generation == sessionGeneration) {
                action.run();
            }
        });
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
        if (terminalWidget == null) {
            // Stop may have interrupted the first detection before a terminal existed;
            // redetect instead of trying to recreate a widget that was never built.
            detectAsync();
            return;
        }
        if (selectedCli == null || !selectedCli.isEnabled()) {
            // Stop invalidates any in-flight detection. Detect again so Restart cannot carry a
            // disabled adapter into the new terminal or leave an enabled CLI unselected.
            startAfterDetection = true;
            detectAsync();
            return;
        }
        long generation = sessionGeneration;
        // Small delay to let the old process die
        Timer timer = new Timer(500, e -> {
            if (generation != sessionGeneration || terminalWidget == null) {
                return;
            }
            // Recreate the terminal widget
            closeTerminalWidget();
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
    private String buildSystemPrompt(AiCliAdapter adapter, String testPlanContext, String testPlanFilePath) {
        StringBuilder sb = new StringBuilder();

        sb.append(defaultPromptFor(adapter)).append("\n");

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

    /**
     * The starter prompt for {@code adapter}. Each CLI reads its own
     * {@code jmeter.ai.terminal.<cli>.prompt} key (derived from its enablement key); when unset,
     * the built-in Feather Wand prompt is used, as before.
     */
    private static String defaultPromptFor(AiCliAdapter adapter) {
        String enableKey = adapter.enablementProperty();
        String promptKey = enableKey.endsWith(".enabled")
                ? enableKey.substring(0, enableKey.length() - ".enabled".length()) + ".prompt"
                : "";
        String prompt = promptKey.isEmpty() ? "" : AiConfig.getProperty(promptKey, "");
        if (prompt != null && !prompt.isEmpty()) {
            log.info("The (stripped for brevity) prompt is {}",
                    prompt.substring(0, Math.min(25, prompt.length())));
            return prompt;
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
        detectionGeneration++;
        startAfterDetection = false;
        synchronized (sessionLock) {
            long generation = ++sessionGeneration;
            cleanupSession();
            clearUnavailableSelection();
            updateSessionUi(generation, () -> {
                if (terminalWidget == null) {
                    showStoppedBeforeDetection();
                }
                setStatus("Stopped", DsPill.Tone.NEUTRAL);
            });
        }
    }

    /** A stopped CLI that is no longer enabled must not be restarted by the stale picker entry. */
    private void clearUnavailableSelection() {
        if (selectedCli == null) {
            return;
        }
        boolean stillAvailable = selectedCli.isEnabled() && availableClis.stream()
                .anyMatch(cli -> sameCli(cli, selectedCli));
        if (stillAvailable) {
            return;
        }
        selectedCli = availableClis.stream()
                .filter(AiCliAdapter::isEnabled)
                .findFirst()
                .orElse(null);
        refreshPicker(availableClis);
    }

    /** Releases a terminal that is being replaced; the session process is already stopped. */
    private void closeTerminalWidget() {
        if (terminalWidget == null) {
            return;
        }
        terminalWidget.close();
        remove(terminalWidget.getComponent());
        terminalWidget = null;
    }

    /** Replaces the initial detecting placeholder once Stop means no result will be applied. */
    private void showStoppedBeforeDetection() {
        Component center = ((BorderLayout) getLayout()).getLayoutComponent(BorderLayout.CENTER);
        if (center != null) {
            remove(center);
        }
        JLabel stopped = new JLabel("Stopped. Restart detects available AI CLIs.", SwingConstants.CENTER);
        stopped.setForeground(ThemeColors.secondaryText());
        stopped.setFont(UiTokens.body(stopped.getFont()));
        add(stopped, BorderLayout.CENTER);
        revalidate();
        repaint();
    }

    void stopForShutdown() {
        detectionGeneration++;
        synchronized (sessionLock) {
            shuttingDown = true;
            sessionGeneration++;
            cleanupSession();
        }
    }

    private void cleanupSession() {
        stopFileWatcher();
        if (actionBridge != null) {
            actionBridge.stopWatching();
            actionBridge = null;
        }
        contextWriteProcess.set(null);
        PtyProcess process = ptyProcess;
        ptyProcess = null;
        try {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        } finally {
            if (sessionPrompt != null) {
                try {
                    sessionPrompt.cleanup();
                } catch (IOException ex) {
                    log.warn("Could not clean up session prompt", ex);
                }
                sessionPrompt = null;
            }
        }
    }

    private static File openPlanFile() {
        GuiPackage gui = GuiPackage.getInstance();
        String path = gui == null ? null : gui.getTestPlanFile();
        return path == null || path.isBlank() ? null : new File(path).getAbsoluteFile();
    }

    private void reloadTestPlan(File expected, boolean manual) {
        try {
            GuiPackage guiPackage = GuiPackage.getInstance();
            File current = openPlanFile();
            if (guiPackage == null || !TestPlanReloader.samePlan(expected, current)) {
                return;
            }

            if (TestPlanReloader.isFileServerBusy()) {
                log.info("Skipping auto-reload because a test is actively running (FileServer has open files).");
                return;
            }
            ActionRouter.getInstance().doActionNow(new ActionEvent(this, ActionEvent.ACTION_PERFORMED,
                    ActionNames.CHECK_DIRTY));
            if (guiPackage.isDirty()) {
                if (!manual) {
                    log.info("Skipping auto-reload because the current test plan has unsaved edits.");
                    return;
                }
                if (!DsConfirm.ask(this, "Reload test plan", "Discard unsaved changes and reload from disk?",
                        "Discard and reload", "Cancel", true)
                        || !TestPlanReloader.samePlan(expected, openPlanFile())
                        || TestPlanReloader.isFileServerBusy()) {
                    return;
                }
            }

            HashTree tree = SaveService.loadTree(current);
            JTree jTree = guiPackage.getTreeListener().getJTree();
            TestPlanReloader.applyReloadedTree(guiPackage, jTree, tree, guiPackage.getTestPlanFile());
            ActionRouter.getInstance().doActionNow(new ActionEvent(this, ActionEvent.ACTION_PERFORMED,
                    ActionNames.ADD_ALL));
            ActionRouter.getInstance().doActionNow(new ActionEvent(this, ActionEvent.ACTION_PERFORMED,
                    ActionNames.CHECK_DIRTY));
        } catch (Exception e) {
            log.error("Failed to reload test plan", e);
        }
    }

    /**
     * Starts a timer that watches the .jmx file for modifications.
     * When Claude Code edits the file, it automatically reloads it in JMeter.
     */
    private void startFileWatcher(File file, long generation) {
        fileWatchTimer = new Timer(2000, new ActionListener() {
            private long lastKnownModified = file.lastModified();

            @Override
            public void actionPerformed(ActionEvent event) {
                long currentModified = file.lastModified();
                if (generation != sessionGeneration || currentModified <= lastKnownModified) {
                    return;
                }
                lastKnownModified = currentModified;
                JMeterActionBridge bridge = actionBridge;
                if (bridge == null || !bridge.isRecentlyStarted()) {
                    reloadTestPlan(file, false);
                }
            }
        });
        fileWatchTimer.start();
        log.info("File watcher started for: {}", file);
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
