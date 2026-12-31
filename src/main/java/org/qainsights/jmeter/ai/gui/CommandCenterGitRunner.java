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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import org.apache.jmeter.gui.GuiPackage;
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
    private static final AtomicBoolean CLEAN_PLAN_TRACKING_REGISTERED = new AtomicBoolean();
    private static volatile CleanTestPlanBaseline cleanTestPlanBaseline;

    private record CleanTestPlanBaseline(
            String path,
            long lastModified,
            long length,
            HashTree tree) { }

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

    private record TestPlanSnapshot(HashTree tree, boolean matchesFile) { }

    private enum ReloadOutcome {
        RELOADED(""),
        PLAN_UNAVAILABLE("Reload skipped because the open Test Plan is unavailable or no longer matches the file path. The file on disk may differ from the open plan."),
        UNSAVED_EDITS("Reload skipped to preserve unsaved Test Plan changes. The file on disk may differ from the open plan."),
        SNAPSHOT_FAILED("Reload skipped because the pre-command Test Plan snapshot could not be captured. The file on disk may differ from the open plan."),
        TEST_RUNNING("Reload skipped because a test is running. The file on disk may differ from the open plan."),
        LOAD_FAILED("The updated Test Plan file could not be loaded. The file on disk may differ from the open plan.");

        final String warning;

        ReloadOutcome(String warning) {
            this.warning = warning;
        }
    }

    /** Executes a {@code git ...} command asynchronously and displays output in a Feather Wand dialog. */
    static void runAsync(Component owner, String rawCommand) {
        runAsync(owner, rawCommand, null);
    }

    /** Executes a {@code git ...} command asynchronously, notifying {@code onComplete} with the result. */
    static void runAsync(Component owner, String rawCommand, Consumer<CommandResult> onComplete) {
        if (rawCommand == null || rawCommand.isBlank()) {
            return;
        }
        String command = rawCommand.strip();
        String activePlanBefore = currentTestPlanFile();
        HashTree planTreeBefore = shouldReloadTestPlan(command)
                ? captureTestPlanSnapshot()
                : null;
        File capturedStartDir = resolveStartDirectory();
        recordHistory(command);
        EXECUTOR.submit(() -> {
            TestPlanSnapshot planBefore = planTreeBefore == null
                    ? null
                    : new TestPlanSnapshot(
                            planTreeBefore,
                            testPlanUnmodifiedSinceLoad(activePlanBefore, planTreeBefore));
            CommandResult result = execute(command, capturedStartDir);
            if (onComplete != null) {
                try {
                    onComplete.accept(result);
                } catch (RuntimeException e) {
                    log.debug("Git completion callback failed", e);
                }
            }
            if (result.success() && shouldReloadTestPlan(command)) {
                reloadTestPlanThenShowResult(activePlanBefore, planBefore, owner, command, result);
            } else {
                SwingUtilities.invokeLater(() -> showResultDialog(owner, command, result));
            }
        });
    }

    /** Tracks JMeter's post-load/save plan state so GUI writeback defaults are not mistaken for edits. */
    static void registerCleanPlanTracking() {
        if (!CLEAN_PLAN_TRACKING_REGISTERED.compareAndSet(false, true)) {
            return;
        }
        try {
            GuiPackage gui = GuiPackage.getInstance();
            if (gui == null) {
                CLEAN_PLAN_TRACKING_REGISTERED.set(false);
                return;
            }
            gui.addTestPlanListener(new org.apache.jmeter.gui.TestPlanListener() {
                @Override
                public void beforeTestPlanCleared() {
                    cleanTestPlanBaseline = null;
                }

                @Override
                public void afterTestPlanCleared() {
                    if (gui.getTestPlanFile() == null) {
                        cleanTestPlanBaseline = null;
                    }
                }

                @Override
                public void testPlanLoaded() {
                    // Startup sets the file name before inserting the loaded tree; SUB_TREE_LOADED
                    // is the reliable completion signal and is handled below.
                }
            });
            org.apache.jmeter.gui.action.ActionRouter router = org.apache.jmeter.gui.action.ActionRouter.getInstance();
            router.addPreActionListener(
                    org.apache.jmeter.gui.action.Save.class,
                    event -> {
                        if (org.apache.jmeter.gui.action.ActionNames.SAVE.equals(event.getActionCommand())
                                || org.apache.jmeter.gui.action.ActionNames.SAVE_ALL_AS
                                        .equals(event.getActionCommand())) {
                            cleanTestPlanBaseline = null;
                        }
                    });
            router.addPostActionListener(
                    org.apache.jmeter.gui.action.CheckDirty.class,
                    event -> {
                        if (org.apache.jmeter.gui.action.ActionNames.SUB_TREE_SAVED.equals(event.getActionCommand())) {
                            captureSavedTestPlanBaseline(GuiPackage.getInstance());
                        } else if (org.apache.jmeter.gui.action.ActionNames.SUB_TREE_LOADED
                                .equals(event.getActionCommand())) {
                            cleanTestPlanBaseline = null;
                            String loadedPlanPath = currentScriptPath();
                            // Loading queues an EDIT for the Test Plan before this event and a second
                            // EDIT for the first child after it. The nested invokeLater therefore runs
                            // after both selection writebacks instead of between them.
                            SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(
                                    () -> captureCleanTestPlanBaseline(
                                            GuiPackage.getInstance(), loadedPlanPath)));
                        }
                    });
        } catch (RuntimeException e) {
            CLEAN_PLAN_TRACKING_REGISTERED.set(false);
            log.debug("Could not register clean test plan tracking", e);
        }
    }

    private static void captureSavedTestPlanBaseline(GuiPackage gui) {
        if (gui == null || gui.getTreeModel() == null) {
            cleanTestPlanBaseline = null;
            return;
        }
        String path = gui.getTestPlanFile();
        if (path == null || path.isBlank()) {
            cleanTestPlanBaseline = null;
            return;
        }
        CleanTestPlanBaseline captured = new CleanTestPlanBaseline(
                path, -1L, -1L, snapshotTestPlanTree(gui));
        cleanTestPlanBaseline = captured;
        SwingUtilities.invokeLater(() -> {
            // The save action closes its output stream before this queued task runs. Keep the tree
            // captured at the save event so queued post-save edits cannot become part of the baseline.
            if (cleanTestPlanBaseline != captured) {
                return;
            }
            File file = new File(path);
            if (file.isFile()) {
                cleanTestPlanBaseline = new CleanTestPlanBaseline(
                        path, file.lastModified(), file.length(), captured.tree());
            }
        });
    }

    private static void captureCleanTestPlanBaseline(GuiPackage gui) {
        String path = gui == null ? null : gui.getTestPlanFile();
        captureCleanTestPlanBaseline(gui, path);
    }

    private static void captureCleanTestPlanBaseline(GuiPackage gui, String loadedPlanPath) {
        if (gui == null || gui.getTreeModel() == null) {
            cleanTestPlanBaseline = null;
            return;
        }
        String path = gui.getTestPlanFile();
        if (path == null || path.isBlank() || loadedPlanPath == null || !loadedPlanPath.equals(path)) {
            cleanTestPlanBaseline = null;
            return;
        }
        File file = new File(path);
        cleanTestPlanBaseline = new CleanTestPlanBaseline(
                path,
                file.isFile() ? file.lastModified() : -1L,
                file.isFile() ? file.length() : -1L,
                snapshotTestPlanTree(gui));
    }

    private static String currentScriptPath() {
        try {
            String scriptName = FileServer.getFileServer().getScriptName();
            if (scriptName == null || scriptName.isBlank()) {
                return null;
            }
            return new File(FileServer.getFileServer().getBaseDir(), scriptName).getAbsolutePath();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean testPlanUnmodifiedSinceLoad(String planPath, HashTree currentTree) {
        CleanTestPlanBaseline baseline = cleanTestPlanBaseline;
        if (baseline != null && baseline.path().equals(planPath) && baselineFileUnchanged(baseline)) {
            return testPlanTreesEquivalent(baseline.tree(), currentTree);
        }
        return testPlanMatchesFile(planPath, currentTree);
    }

    private static boolean baselineFileUnchanged(CleanTestPlanBaseline baseline) {
        File file = new File(baseline.path());
        return file.isFile()
                && file.lastModified() == baseline.lastModified()
                && file.length() == baseline.length();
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

    private static HashTree captureTestPlanSnapshot() {
        try {
            GuiPackage gui = GuiPackage.getInstance();
            if (gui == null || gui.getTreeModel() == null) {
                return null;
            }
            // Use the full refresh so a flush cannot leave the shared editor marked as already
            // saved when the Git command later fails or the reload is skipped.
            gui.updateCurrentGui();
            return snapshotTree(gui.getTreeModel().getTestPlan());
        } catch (Exception e) {
            log.debug("Could not capture pre-Git test plan state", e);
            return null;
        }
    }

    private static HashTree snapshotTestPlanTree(GuiPackage gui) {
        return snapshotTree(gui.getTreeModel().getTestPlan());
    }

    private static HashTree snapshotTree(HashTree source) {
        ListedHashTree copy = new ListedHashTree();
        if (source == null) {
            return copy;
        }
        for (Object key : source.getArray()) {
            TestElement element = testElementForTreeKey(key);
            Object snapshotKey = element != null ? (TestElement) element.clone() : key;
            copy.add(snapshotKey, snapshotTree(source.get(key)));
        }
        return copy;
    }

    private static boolean testPlanMatchesFile(String planPath, HashTree currentTree) {
        try {
            if (planPath == null || planPath.isBlank() || currentTree == null) {
                return false;
            }
            File file = new File(planPath);
            if (!file.isFile()) {
                return false;
            }
            HashTree diskTree = SaveService.loadTree(file);
            return testPlanTreesEquivalent(currentTree, diskTree);
        } catch (Exception e) {
            log.debug("Could not compare pre-Git test plan with its file", e);
            return false;
        }
    }

    static boolean testPlanTreesEquivalent(HashTree left, HashTree right) {
        if (left == null || right == null) {
            return false;
        }
        Object[] leftKeys = left.getArray();
        Object[] rightKeys = right.getArray();
        if (leftKeys.length != rightKeys.length) {
            return false;
        }
        for (int i = 0; i < leftKeys.length; i++) {
            TestElement leftElement = testElementForTreeKey(leftKeys[i]);
            TestElement rightElement = testElementForTreeKey(rightKeys[i]);
            if (!equalsIgnoringEnabledRepresentation(leftElement, rightElement)
                    || !testPlanTreesEquivalent(left.get(leftKeys[i]), right.get(rightKeys[i]))) {
                return false;
            }
        }
        return true;
    }


    private static TestElement testElementForTreeKey(Object key) {
        if (key instanceof JMeterTreeNode node) {
            return node.getTestElement();
        }
        return key instanceof TestElement element ? element : null;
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
        normalizeElementRepresentationRecursively(normalizedBaseline);
        normalizeElementRepresentationRecursively(normalizedCurrent);
        return normalizedBaseline.equals(normalizedCurrent);
    }

    private static void normalizeElementRepresentationRecursively(TestElement element) {
        normalizeElementRepresentationRecursively(element, false);
    }

    private static void normalizeElementRepresentationRecursively(TestElement element, boolean nestedPropertyElement) {
        if (nestedPropertyElement && element instanceof org.apache.jmeter.config.Arguments) {
            // Nested Arguments are implementation details rather than visible tree nodes. JMeter's
            // TestPlan merge can keep the default panel name instead of the file's elementProp name.
            element.removeProperty(TestElement.NAME);
        }
        org.apache.jmeter.testelement.property.JMeterProperty enabled =
                element.getPropertyOrNull(TestElement.ENABLED);
        Object value = enabled == null ? null : enabled.getObjectValue();
        if (Boolean.TRUE.equals(value) || value instanceof String text && "true".equalsIgnoreCase(text)) {
            element.removeProperty(TestElement.ENABLED);
        } else if (value instanceof String text && "false".equalsIgnoreCase(text)) {
            element.setProperty(new org.apache.jmeter.testelement.property.BooleanProperty(
                    TestElement.ENABLED, false));
        }
        element.propertyIterator().forEachRemaining(
                property -> normalizePropertyValue(property.getObjectValue()));
    }

    private static void normalizePropertyValue(Object value) {
        if (value instanceof TestElement element) {
            normalizeElementRepresentationRecursively(element, true);
        } else if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                if (item instanceof org.apache.jmeter.testelement.property.JMeterProperty property) {
                    normalizePropertyValue(property.getObjectValue());
                } else {
                    normalizePropertyValue(item);
                }
            }
        }
    }

    private static void reloadTestPlanThenShowResult(String expectedPlanPath, TestPlanSnapshot planBefore,
            Component owner, String command, CommandResult result) {
        if (expectedPlanPath == null || expectedPlanPath.isBlank()) {
            SwingUtilities.invokeLater(() -> showResultDialog(owner, command, result));
            return;
        }
        SwingUtilities.invokeLater(() -> {
            ReloadOutcome outcome = attemptReloadTestPlan(expectedPlanPath, planBefore);
            showResultDialog(owner, command, result, outcome);
        });
    }

    private static ReloadOutcome attemptReloadTestPlan(String expectedPlanPath, TestPlanSnapshot planBefore) {
        try {
            GuiPackage gui = GuiPackage.getInstance();
            if (gui == null) {
                return ReloadOutcome.PLAN_UNAVAILABLE;
            }
            String currentPath = gui.getTestPlanFile();
            if (!expectedPlanPath.equals(currentPath)) {
                return ReloadOutcome.PLAN_UNAVAILABLE;
            }
            File file = new File(currentPath);
            if (!file.isFile()) {
                return ReloadOutcome.PLAN_UNAVAILABLE;
            }
            // Compare the complete structure and element properties rather than JMeter's
            // node-identity-only dirty baseline: deletions/reordering must block replacement,
            // while enabled=true writeback representation remains benign.
            gui.updateCurrentGui();
            HashTree currentTree = snapshotTestPlanTree(gui);
            if (planBefore == null) {
                return ReloadOutcome.SNAPSHOT_FAILED;
            }
            if (!planBefore.matchesFile() || !testPlanTreesEquivalent(planBefore.tree(), currentTree)) {
                log.info("Skipping test plan auto-reload after Git command because unsaved edits exist");
                return ReloadOutcome.UNSAVED_EDITS;
            }
            try {
                String base = FileServer.getFileServer().getBaseDir();
                FileServer.getFileServer().setBasedir(base);
            } catch (IllegalStateException running) {
                return ReloadOutcome.TEST_RUNNING;
            }
            HashTree loaded = SaveService.loadTree(file);
            if (loaded == null) {
                return ReloadOutcome.LOAD_FAILED;
            }
            gui.clearTestPlan();
            gui.addSubTree(loaded);
            // Keep JMeter's native save/close dirty baseline in sync with the replacement tree;
            // programmatic replacement otherwise makes an untouched reloaded plan look edited.
            org.apache.jmeter.gui.action.ActionRouter.getInstance().doActionNow(
                    new java.awt.event.ActionEvent(
                            gui.getMainFrame() != null ? gui.getMainFrame() : new Object(),
                            java.awt.event.ActionEvent.ACTION_PERFORMED,
                            org.apache.jmeter.gui.action.ActionNames.ADD_ALL));
            gui.setTestPlanFile(file.getAbsolutePath());
            gui.setDirty(false);
            captureCleanTestPlanBaseline(gui);
            if (gui.getTreeListener() != null) {
                JTree tree = gui.getTreeListener().getJTree();
                if (tree != null && tree.getRowCount() > 0) {
                    // Match JMeter's normal load behavior: the hidden model root is not the
                    // visible Test Plan row, so expand row zero rather than the model root.
                    tree.expandRow(0);
                }
            }
            return ReloadOutcome.RELOADED;
        } catch (Exception e) {
            log.debug("Could not auto-reload test plan after Git command", e);
            return ReloadOutcome.LOAD_FAILED;
        }
    }

    private static void showResultDialog(Component owner, String command, CommandResult result) {
        showResultDialog(owner, command, result, null);
    }

    private static void showResultDialog(Component owner, String command, CommandResult result,
            ReloadOutcome reloadOutcome) {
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
        JPanel heading = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        heading.setOpaque(false);
        heading.add(status, BorderLayout.NORTH);
        if (reloadOutcome != null && reloadOutcome != ReloadOutcome.RELOADED) {
            JLabel reloadWarning = new JLabel(
                    "<html><body style='width: 460px'>" + reloadOutcome.warning + "</body></html>");
            reloadWarning.setFont(UiTokens.caption(reloadWarning.getFont()));
            reloadWarning.setForeground(ThemeColors.warning());
            heading.add(reloadWarning, BorderLayout.SOUTH);
        }
        body.add(heading, BorderLayout.NORTH);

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
