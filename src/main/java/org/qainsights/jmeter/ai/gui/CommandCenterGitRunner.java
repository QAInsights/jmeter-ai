package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.save.SaveService;
import org.apache.jmeter.services.FileServer;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.ListedHashTree;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * SuperKey Pro Git integration for the unified Command Center.
 * <p>
 * Supports typing {@code git ...} commands directly in the Command Center (including JMeter presets
 * {@code git jmeter-init}, {@code git jmeter-snapshot}, and {@code git jmeter-tag-baseline}),
 * command history navigation, silent {@code .jmx} reload after branch switches, and Design System
 * result dialogs without bundling JGit.
 */
final class CommandCenterGitRunner {

    private static final Logger log = LoggerFactory.getLogger(CommandCenterGitRunner.class);
    private static final int MAX_HISTORY = 25;
    private static final int TIMEOUT_SECONDS = 30;
    private static final Deque<String> HISTORY = new ArrayDeque<>();
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FeatherWand-CommandCenter-Git");
        t.setDaemon(true);
        return t;
    });

    record GitSuggestion(String command, String description) {
        String displayText() {
            return command + " — " + description;
        }
    }

    private CommandCenterGitRunner() {
    }

    static boolean isGitQuery(String text) {
        if (text == null) {
            return false;
        }
        String lower = text.strip().toLowerCase(Locale.ROOT);
        return lower.equals("git") || lower.startsWith("git ");
    }

    static List<GitSuggestion> suggestionsFor(String rawQuery) {
        String trimmed = rawQuery == null ? "" : rawQuery.strip();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        String sub = lower.startsWith("git ") ? lower.substring(4).strip() : "";

        List<GitSuggestion> pool;
        if (sub.startsWith("branch")) {
            pool = List.of(
                    new GitSuggestion("git branch", "List all branches"),
                    new GitSuggestion("git branch -a", "List local and remote branches"),
                    new GitSuggestion("git branch <name>", "Create a new branch"),
                    new GitSuggestion("git branch -d <name>", "Delete merged branch"));
        } else if (sub.startsWith("checkout") || sub.startsWith("switch")) {
            pool = List.of(
                    new GitSuggestion("git switch <branch>", "Switch branch and reload test plan"),
                    new GitSuggestion("git checkout -b <name>", "Create and switch to new branch"),
                    new GitSuggestion("git checkout <branch>", "Switch to branch"));
        } else if (sub.startsWith("stash")) {
            pool = List.of(
                    new GitSuggestion("git stash", "Stash current changes"),
                    new GitSuggestion("git stash list", "List all stashes"),
                    new GitSuggestion("git stash pop", "Apply and drop latest stash"),
                    new GitSuggestion("git stash apply", "Apply latest stash without dropping"));
        } else if (sub.startsWith("tag")) {
            pool = List.of(
                    new GitSuggestion("git tag", "List all tags"),
                    new GitSuggestion("git tag -a <name> -m \"msg\"", "Create annotated tag"),
                    new GitSuggestion("git jmeter-tag-baseline", "Tag current commit as JMeter baseline"));
        } else if (sub.startsWith("commit")) {
            pool = List.of(
                    new GitSuggestion("git commit -m \"message\"", "Commit staged changes"),
                    new GitSuggestion("git commit -am \"message\"", "Stage modified files and commit"),
                    new GitSuggestion("git jmeter-snapshot", "Stage and commit a timestamped JMX snapshot"));
        } else if (sub.startsWith("jmeter")) {
            pool = List.of(
                    new GitSuggestion("git jmeter-init", "Initialize repo with a JMeter .gitignore"),
                    new GitSuggestion("git jmeter-snapshot", "Stage all and commit a timestamped JMX snapshot"),
                    new GitSuggestion("git jmeter-tag-baseline", "Tag HEAD with a timestamped JMeter baseline"));
        } else {
            pool = List.of(
                    new GitSuggestion("git status", "Show working tree status"),
                    new GitSuggestion("git diff", "Show unstaged changes"),
                    new GitSuggestion("git log -n 10 --oneline", "View recent commit history"),
                    new GitSuggestion("git add .", "Stage all changes"),
                    new GitSuggestion("git commit -m \"message\"", "Create a commit"),
                    new GitSuggestion("git branch", "List branches"),
                    new GitSuggestion("git switch <branch>", "Switch branch and reload plan"),
                    new GitSuggestion("git pull", "Pull from remote"),
                    new GitSuggestion("git push", "Push to remote"),
                    new GitSuggestion("git stash", "Stash changes"),
                    new GitSuggestion("git jmeter-init", "Initialize repo with JMeter .gitignore"),
                    new GitSuggestion("git jmeter-snapshot", "Commit a timestamped JMeter plan snapshot"),
                    new GitSuggestion("git jmeter-tag-baseline", "Tag current commit as JMeter baseline"));
        }

        if (sub.isEmpty()) {
            return pool;
        }
        List<GitSuggestion> filtered = new ArrayList<>();
        for (GitSuggestion s : pool) {
            if (s.command().toLowerCase(Locale.ROOT).contains(sub)
                    || s.description().toLowerCase(Locale.ROOT).contains(sub)) {
                filtered.add(s);
            }
        }
        return filtered.isEmpty() ? List.of(new GitSuggestion(trimmed, "Run Git command")) : filtered;
    }

    static synchronized void recordHistory(String command) {
        if (command == null || command.isBlank()) {
            return;
        }
        String clean = command.strip();
        HISTORY.remove(clean);
        HISTORY.addFirst(clean);
        while (HISTORY.size() > MAX_HISTORY) {
            HISTORY.removeLast();
        }
    }

    static synchronized List<String> history() {
        return new ArrayList<>(HISTORY);
    }

    /** Tokenizes a shell-style command line preserving quoted, escaped, and empty quoted arguments. */
    static List<String> tokenize(String commandLine) {
        List<String> tokens = new ArrayList<>();
        if (commandLine == null || commandLine.isBlank()) {
            return tokens;
        }
        StringBuilder current = new StringBuilder();
        char quote = 0;
        boolean hasToken = false;
        for (int i = 0; i < commandLine.length(); i++) {
            char ch = commandLine.charAt(i);
            if (quote != 0) {
                if (ch == '\\' && quote == '"' && i + 1 < commandLine.length()) {
                    char next = commandLine.charAt(i + 1);
                    if (next == '"' || next == '\\') {
                        current.append(next);
                        i++;
                        continue;
                    }
                }
                if (ch == quote) {
                    quote = 0;
                } else {
                    current.append(ch);
                }
            } else if (ch == '\\' && i + 1 < commandLine.length()) {
                char next = commandLine.charAt(i + 1);
                if (next == '"' || next == '\'' || next == '\\' || Character.isWhitespace(next)) {
                    current.append(next);
                    hasToken = true;
                    i++;
                } else {
                    current.append(ch);
                    hasToken = true;
                }
            } else if (ch == '"' || ch == '\'') {
                quote = ch;
                hasToken = true;
            } else if (Character.isWhitespace(ch)) {
                if (hasToken) {
                    tokens.add(current.toString());
                    current.setLength(0);
                    hasToken = false;
                }
            } else {
                current.append(ch);
                hasToken = true;
            }
        }
        if (hasToken) {
            tokens.add(current.toString());
        }
        return tokens;
    }

    /** Finds the nearest Git repository root starting from the open test plan directory or working dir. */
    static File detectRepositoryRoot(File startDir) {
        File dir = startDir != null ? startDir : resolveStartDirectory();
        while (dir != null) {
            if (new File(dir, ".git").exists()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return null;
    }

    private static File resolveStartDirectory() {
        try {
            GuiPackage gui = GuiPackage.getInstance();
            if (gui != null && gui.getTestPlanFile() != null && !gui.getTestPlanFile().isBlank()) {
                File parent = new File(gui.getTestPlanFile()).getParentFile();
                if (parent != null && parent.isDirectory()) {
                    return parent;
                }
            }
        } catch (RuntimeException e) {
            log.debug("Could not resolve test plan directory for Git", e);
        }
        return new File(System.getProperty("user.dir", "."));
    }

    private record TestPlanRootState(TestElement element, boolean matchesFile) { }

    /** Executes a {@code git ...} command asynchronously and displays output in a Feather Wand dialog. */
    static void runAsync(Component owner, String rawCommand) {
        if (rawCommand == null || rawCommand.isBlank()) {
            return;
        }
        String command = rawCommand.strip();
        String activePlanBefore = currentTestPlanFile();
        TestElement planRootElementBefore = shouldReloadTestPlan(command)
                ? captureTestPlanRootElement()
                : null;
        File capturedStartDir = resolveStartDirectory();
        recordHistory(command);
        EXECUTOR.submit(() -> {
            TestPlanRootState planRootBefore = planRootElementBefore == null
                    ? null
                    : new TestPlanRootState(
                            planRootElementBefore,
                            testPlanRootMatchesFile(activePlanBefore, planRootElementBefore));
            CommandResult result = execute(command, capturedStartDir);
            if (result.success() && shouldReloadTestPlan(command)) {
                reloadTestPlanSilently(activePlanBefore, planRootBefore);
            }
            SwingUtilities.invokeLater(() -> showResultDialog(owner, command, result));
        });
    }

    private static String currentTestPlanFile() {
        try {
            GuiPackage gui = GuiPackage.getInstance();
            return gui == null ? null : gui.getTestPlanFile();
        } catch (RuntimeException e) {
            return null;
        }
    }

    record CommandResult(boolean success, String output) { }

    static CommandResult execute(String commandLine) {
        return execute(commandLine, resolveStartDirectory());
    }

    static CommandResult execute(String commandLine, File suppliedStartDir) {
        List<String> tokens = tokenize(commandLine);
        if (tokens.isEmpty() || !"git".equalsIgnoreCase(tokens.get(0))) {
            return new CommandResult(false, "Command must start with 'git'.");
        }
        tokens.set(0, "git");
        if (tokens.size() == 1) {
            return new CommandResult(false, "Specify a Git subcommand (for example: git status).");
        }

        String sub = tokens.get(1).toLowerCase(Locale.ROOT);
        File startDir = suppliedStartDir != null ? suppliedStartDir : resolveStartDirectory();

        if ("jmeter-init".equals(sub)) {
            return runJMeterInit(startDir);
        }
        if ("jmeter-snapshot".equals(sub)) {
            File repo = detectRepositoryRoot(startDir);
            if (repo == null) {
                return new CommandResult(false, "No Git repository found. Run 'git jmeter-init' first.");
            }
            CommandResult add = runProcess(repo, List.of("git", "add", "."));
            if (!add.success()) {
                return add;
            }
            String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            return runProcess(repo, List.of("git", "commit", "-m", "JMeter snapshot " + stamp));
        }
        if ("jmeter-tag-baseline".equals(sub)) {
            File repo = detectRepositoryRoot(startDir);
            if (repo == null) {
                return new CommandResult(false, "No Git repository found.");
            }
            String tag = "jmeter-baseline-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
            return runProcess(repo, List.of("git", "tag", "-a", tag, "-m", "JMeter baseline " + tag));
        }

        boolean creating = "init".equals(sub) || "clone".equals(sub);
        File workDir = creating ? startDir : detectRepositoryRoot(startDir);
        if (workDir == null) {
            return new CommandResult(false,
                    "No Git repository found in the open test plan directory or its parents.");
        }
        return runProcess(workDir, tokens);
    }

    private static CommandResult runJMeterInit(File dir) {
        CommandResult init = runProcess(dir, List.of("git", "init"));
        if (!init.success()) {
            return init;
        }
        try {
            Path ignore = dir.toPath().resolve(".gitignore");
            if (!Files.exists(ignore)) {
                Files.writeString(ignore,
                        "# Apache JMeter artifacts\n*.jtl\n*.log\nbackups/\nreport/\n*.csv\n",
                        StandardCharsets.UTF_8);
            }
            return new CommandResult(true, init.output() + "\nCreated JMeter .gitignore in " + dir.getAbsolutePath());
        } catch (Exception e) {
            return new CommandResult(true, init.output() + "\n(Could not write .gitignore: " + e.getMessage() + ")");
        }
    }

    static CommandResult runProcess(File workDir, List<String> args) {
        return runProcess(workDir, args, TIMEOUT_SECONDS);
    }

    static CommandResult runProcess(File workDir, List<String> args, long timeoutSeconds) {
        Process process = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(args);
            pb.directory(workDir);
            pb.redirectErrorStream(true);
            java.util.Map<String, String> env = pb.environment();
            env.remove("GIT_DIR");
            env.remove("GIT_WORK_TREE");
            env.remove("GIT_INDEX_FILE");
            env.remove("GIT_OBJECT_DIRECTORY");
            env.put("GIT_TERMINAL_PROMPT", "0");
            process = pb.start();
            // Close stdin immediately so non-interactive git commands never block waiting for input.
            try {
                process.getOutputStream().close();
            } catch (Exception ignored) {
            }

            Process started = process;
            StringBuilder out = new StringBuilder();
            Thread drainer = new Thread(() -> {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(started.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        synchronized (out) {
                            if (out.length() > 0) {
                                out.append('\n');
                            }
                            out.append(line);
                        }
                    }
                } catch (Exception ignored) {
                }
            }, "FeatherWand-Git-Output");
            drainer.setDaemon(true);
            drainer.start();

            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                destroyProcessTree(process);
                drainer.join(1000);
                return new CommandResult(false, "Git command timed out after " + timeoutSeconds + "s.");
            }
            drainer.join(2000);
            int code = process.exitValue();
            String text;
            synchronized (out) {
                text = out.toString().strip();
            }
            if (text.isEmpty()) {
                text = code == 0 ? "Done (no output)." : "Git exited with code " + code + ".";
            }
            return new CommandResult(code == 0, text);
        } catch (InterruptedException e) {
            destroyProcessTree(process);
            Thread.currentThread().interrupt();
            return new CommandResult(false, "Git command was interrupted.");
        } catch (Exception e) {
            return new CommandResult(false, "Could not run git: " + e.getMessage());
        }
    }

    private static void destroyProcessTree(Process process) {
        if (process == null) {
            return;
        }
        try {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
        } catch (Exception ignored) {
        }
        process.destroyForcibly();
    }

    static boolean shouldReloadTestPlan(String commandLine) {
        List<String> tokens = tokenize(commandLine);
        if (tokens.size() < 2) {
            return false;
        }
        String sub = tokens.get(1).toLowerCase(Locale.ROOT);
        return "checkout".equals(sub) || "switch".equals(sub) || "pull".equals(sub)
                || "merge".equals(sub) || "restore".equals(sub) || "reset".equals(sub);
    }

    private static TestElement captureTestPlanRootElement() {
        try {
            GuiPackage gui = GuiPackage.getInstance();
            if (gui == null) {
                return null;
            }
            gui.updateCurrentNode();
            JMeterTreeNode root = testPlanRootNode(gui);
            return root == null ? null : (TestElement) root.getTestElement().clone();
        } catch (Exception e) {
            log.debug("Could not capture pre-Git test plan root state", e);
            return null;
        }
    }

    private static boolean testPlanRootMatchesFile(String planPath, TestElement rootElement) {
        try {
            if (planPath == null || planPath.isBlank() || rootElement == null) {
                return false;
            }
            File file = new File(planPath);
            if (!file.isFile()) {
                return false;
            }
            HashTree diskTree = SaveService.loadTree(file);
            Object diskRoot = diskTree != null && diskTree.getArray().length > 0
                    ? diskTree.getArray()[0]
                    : null;
            TestElement diskElement = testElementForTreeKey(diskRoot);
            return diskElement != null && diskElement.equals(rootElement);
        } catch (Exception e) {
            log.debug("Could not compare pre-Git test plan root with its file", e);
            return false;
        }
    }

    private static TestElement testElementForTreeKey(Object key) {
        if (key instanceof JMeterTreeNode node) {
            return node.getTestElement();
        }
        return key instanceof TestElement element ? element : null;
    }

    private static JMeterTreeNode testPlanRootNode(GuiPackage gui) {
        JMeterTreeModel model = gui.getTreeModel();
        if (model == null || model.getTestPlan() == null || model.getTestPlan().getArray().length == 0) {
            return null;
        }
        Object root = model.getTestPlan().getArray()[0];
        return root instanceof JMeterTreeNode node ? node : null;
    }

    /**
     * JMeter's loaded-tree dirty baseline omits the replacement TestPlan root node. Seed only that
     * root when it matched the pre-Git file and stayed unchanged while Git ran; child nodes keep
     * their original baselines, so real unsaved edits still block replacement.
     */
    private static void seedCleanTestPlanRootBaseline(GuiPackage gui, TestPlanRootState before) {
        if (before == null || !before.matchesFile()) {
            return;
        }
        JMeterTreeNode root = testPlanRootNode(gui);
        if (root == null || !before.element().equals(root.getTestElement())) {
            return;
        }
        ListedHashTree rootOnly = new ListedHashTree(root);
        org.apache.jmeter.gui.action.ActionRouter.getInstance().doActionNow(
                new java.awt.event.ActionEvent(
                        rootOnly,
                        java.awt.event.ActionEvent.ACTION_PERFORMED,
                        org.apache.jmeter.gui.action.ActionNames.SUB_TREE_LOADED));
    }

    /**
     * JMeter writeback can remove an explicit {@code TestElement.enabled=true} property even though
     * the element is still enabled. Treat that representation-only difference as clean, while every
     * missing node or real property/value difference remains a user edit that blocks replacement.
     */
    private static boolean hasOnlyBenignDirtyDifferences(GuiPackage gui) {
        try {
            org.apache.jmeter.gui.action.Command command = org.apache.jmeter.gui.action.ActionRouter.getInstance()
                    .getAction(org.apache.jmeter.gui.action.ActionNames.CHECK_DIRTY,
                            "org.apache.jmeter.gui.action.CheckDirty");
            if (command == null) {
                return false;
            }
            java.lang.reflect.Field field = command.getClass().getDeclaredField("previousGuiItems");
            field.setAccessible(true);
            java.util.Map<?, ?> baseline = (java.util.Map<?, ?>) field.get(command);
            boolean[] onlyBenign = {true};
            gui.getTreeModel().getTestPlan().traverse(new org.apache.jorphan.collections.HashTreeTraverser() {
                @Override
                public void addNode(Object node, HashTree subTree) {
                    if (!onlyBenign[0] || !(node instanceof JMeterTreeNode treeNode)) {
                        return;
                    }
                    Object saved = baseline.get(treeNode);
                    if (!(saved instanceof TestElement savedElement)
                            || !equalsIgnoringEnabledRepresentation(savedElement, treeNode.getTestElement())) {
                        onlyBenign[0] = false;
                    }
                }

                @Override
                public void subtractNode() {
                }

                @Override
                public void processPath() {
                }
            });
            return onlyBenign[0];
        } catch (Exception e) {
            log.debug("Could not inspect dirty baseline differences", e);
            return false;
        }
    }

    static boolean equalsIgnoringEnabledRepresentation(TestElement baseline, TestElement current) {
        if (baseline == null || current == null) {
            return false;
        }
        if (baseline.equals(current)) {
            return true;
        }
        TestElement normalizedBaseline = (TestElement) baseline.clone();
        TestElement normalizedCurrent = (TestElement) current.clone();
        removeEnabledTrue(normalizedBaseline);
        removeEnabledTrue(normalizedCurrent);
        return normalizedBaseline.equals(normalizedCurrent);
    }

    private static void removeEnabledTrue(TestElement element) {
        org.apache.jmeter.testelement.property.JMeterProperty enabled =
                element.getPropertyOrNull(TestElement.ENABLED);
        if (enabled != null && Boolean.TRUE.equals(enabled.getObjectValue())) {
            element.removeProperty(TestElement.ENABLED);
        }
    }

    private static void reloadTestPlanSilently(String expectedPlanPath, TestPlanRootState planRootBefore) {
        if (expectedPlanPath == null || expectedPlanPath.isBlank()) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            try {
                GuiPackage gui = GuiPackage.getInstance();
                if (gui == null) {
                    return;
                }
                String currentPath = gui.getTestPlanFile();
                if (!expectedPlanPath.equals(currentPath)) {
                    return;
                }
                File file = new File(currentPath);
                if (!file.isFile()) {
                    return;
                }
                // Flush active editor and run JMeter's real CHECK_DIRTY comparison on the EDT
                // before deciding whether the plan is clean enough to replace safely.
                gui.updateCurrentNode();
                seedCleanTestPlanRootBaseline(gui, planRootBefore);
                org.apache.jmeter.gui.action.ActionRouter.getInstance().doActionNow(
                        new java.awt.event.ActionEvent(
                                gui.getMainFrame() != null ? gui.getMainFrame() : new Object(),
                                java.awt.event.ActionEvent.ACTION_PERFORMED,
                                org.apache.jmeter.gui.action.ActionNames.CHECK_DIRTY));
                if (gui.isDirty() && !hasOnlyBenignDirtyDifferences(gui)) {
                    log.info("Skipping test plan auto-reload after Git command because unsaved edits exist");
                    return;
                }
                try {
                    String base = FileServer.getFileServer().getBaseDir();
                    FileServer.getFileServer().setBasedir(base);
                } catch (IllegalStateException running) {
                    return;
                }
                HashTree loaded = SaveService.loadTree(file);
                if (loaded == null) {
                    return;
                }
                gui.clearTestPlan();
                gui.addSubTree(loaded);
                // Keep JMeter's CheckDirty baseline in sync with the replacement tree. Without
                // this snapshot, the next pre-reload dirty check sees every replacement node as new
                // and incorrectly blocks later branch/pull reloads as if the user had edited the plan.
                org.apache.jmeter.gui.action.ActionRouter.getInstance().doActionNow(
                        new java.awt.event.ActionEvent(
                                gui.getMainFrame() != null ? gui.getMainFrame() : new Object(),
                                java.awt.event.ActionEvent.ACTION_PERFORMED,
                                org.apache.jmeter.gui.action.ActionNames.ADD_ALL));
                gui.setTestPlanFile(file.getAbsolutePath());
                gui.setDirty(false);
                if (gui.getTreeListener() != null) {
                    JTree tree = gui.getTreeListener().getJTree();
                    if (tree != null && tree.getRowCount() > 0) {
                        // Match JMeter's normal load behavior: the hidden model root is not the
                        // visible Test Plan row, so expand row zero rather than the model root.
                        tree.expandRow(0);
                    }
                }
            } catch (Exception e) {
                log.debug("Could not auto-reload test plan after Git command", e);
            }
        });
    }

    private static void showResultDialog(Component owner, String command, CommandResult result) {
        Window window = owner instanceof Window w ? w
                : (owner != null ? SwingUtilities.getWindowAncestor(owner) : null);
        if (window == null && GuiPackage.getInstance() != null) {
            window = GuiPackage.getInstance().getMainFrame();
        }
        DsDialog dialog = new DsDialog(
                window,
                result.success() ? "Git output" : "Git error",
                command,
                null,
                false,
                false);
        JPanel body = new JPanel(new BorderLayout(0, UiTokens.SPACE_3));
        body.setOpaque(false);
        body.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));

        JLabel status = new JLabel(result.success() ? "Succeeded" : "Failed");
        status.setFont(UiTokens.label(status.getFont()));
        status.setForeground(result.success() ? ThemeColors.success() : ThemeColors.error());
        body.add(status, BorderLayout.NORTH);

        JTextArea area = new JTextArea(result.output());
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(UiTokens.mono(area.getFont()));
        area.setBackground(ThemeColors.surface());
        area.setForeground(ThemeColors.foreground());
        area.setCaretPosition(0);
        JScrollPane scroll = DsScrollPane.style(new JScrollPane(area), false);
        scroll.setPreferredSize(new Dimension(500, 220));
        body.add(scroll, BorderLayout.CENTER);

        DsButton close = new DsButton("Close", DsButton.Kind.PRIMARY).compact();
        close.addActionListener(e -> dialog.dispose());
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        footer.setOpaque(false);
        footer.add(close);
        body.add(footer, BorderLayout.SOUTH);

        dialog.bodyPanel().add(body, BorderLayout.CENTER);
        dialog.getRootPane().setDefaultButton(close);
        dialog.pack();
        dialog.setLocationRelativeTo(window);
        dialog.setVisible(true);
    }
}
