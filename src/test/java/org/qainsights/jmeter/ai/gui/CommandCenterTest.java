package org.qainsights.jmeter.ai.gui;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class CommandCenterTest {

    @TempDir
    Path tempDir;

    private CommandCenterStats previousSharedStats;

    @BeforeEach
    void isolateSharedStats() {
        previousSharedStats = CommandCenterStats.setSharedForTest(
                CommandCenterStats.load(tempDir.resolve("shared-stats")));
    }

    @AfterEach
    void cleanupProps() {
        CommandCenterStats.setSharedForTest(previousSharedStats);
        CommandPalette.clearRecent();
        if (JMeterUtils.getJMeterProperties() != null) {
            JMeterUtils.getJMeterProperties().remove(CommandCenterConfig.ENABLED_KEY);
            JMeterUtils.getJMeterProperties().remove(CommandCenterConfig.STYLE_KEY);
            JMeterUtils.getJMeterProperties().remove(CommandCenterConfig.OPEN_MODE_KEY);
            JMeterUtils.getJMeterProperties().remove(CommandCenterConfig.WIDTH_KEY);
            JMeterUtils.getJMeterProperties().remove(CommandCenterConfig.SHORTCUT_KEY);
            JMeterUtils.getJMeterProperties().remove(CommandCenterConfig.ALIASES_KEY);
            JMeterUtils.getJMeterProperties().remove(CommandCenterConfig.TOOLBAR_KEY);
            JMeterUtils.getJMeterProperties().remove("superkey.dialog.style");
        }
    }

    @Test
    void defaultsToEnabledBlankLauncherAndFloatingShadowStyle() {
        assertTrue(CommandCenterConfig.isEnabled());
        assertTrue(CommandCenterConfig.isToolbarButtonEnabled());
        assertEquals(CommandCenterConfig.OpenMode.BLANK, CommandCenterConfig.openMode());
        assertEquals(CommandCenterConfig.DialogStyle.FLOATING_SHADOW, CommandCenterConfig.dialogStyle());
        assertEquals(CommandCenterConfig.SuperKeyWidth.DEFAULT, CommandCenterConfig.superKeyWidth());
        assertFalse(CommandCenterConfig.isStandaloneSuperKeyPresent());
    }

    @Test
    void widthPropertyParsesThreeSizesAndFallsBackToDefault() {
        assertEquals(CommandCenterConfig.SuperKeyWidth.COMPACT,
                CommandCenterConfig.SuperKeyWidth.fromProperty("compact"));
        assertEquals(CommandCenterConfig.SuperKeyWidth.DEFAULT,
                CommandCenterConfig.SuperKeyWidth.fromProperty("default"));
        assertEquals(CommandCenterConfig.SuperKeyWidth.WIDE,
                CommandCenterConfig.SuperKeyWidth.fromProperty("  WIDE "));
        assertEquals(CommandCenterConfig.SuperKeyWidth.DEFAULT,
                CommandCenterConfig.SuperKeyWidth.fromProperty(null));
        assertEquals(CommandCenterConfig.SuperKeyWidth.DEFAULT,
                CommandCenterConfig.SuperKeyWidth.fromProperty(""));
        assertEquals(CommandCenterConfig.SuperKeyWidth.DEFAULT,
                CommandCenterConfig.SuperKeyWidth.fromProperty("huge"));
        assertEquals(CommandCenterConfig.SuperKeyWidth.DEFAULT,
                CommandCenterConfig.SuperKeyWidth.fromProperty("600"));
        for (CommandCenterConfig.SuperKeyWidth size : CommandCenterConfig.SuperKeyWidth.values()) {
            assertEquals(size, CommandCenterConfig.SuperKeyWidth.fromProperty(size.value));
        }
    }

    @Test
    void changedWidthAppliesTheNextTimeSuperKeyOpens() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        if (JMeterUtils.getJMeterProperties() == null) {
            Path props = tempDir.resolve("width.properties");
            Files.writeString(props, "");
            JMeterUtils.loadJMeterProperties(props.toString());
        }
        List<CommandPalette.Command> none = List.of();
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            float zoom = org.qainsights.jmeter.ai.gui.theme.UiTokens.zoom();
            for (CommandCenterConfig.SuperKeyWidth size : CommandCenterConfig.SuperKeyWidth.values()) {
                JMeterUtils.setProperty(CommandCenterConfig.WIDTH_KEY, size.value);
                CommandPalette palette = new CommandPalette(null, none, true,
                        CommandCenterConfig.DialogStyle.SHARP,
                        CommandCenterConfig.OpenMode.BLANK, false, null);
                assertEquals(CommandPalette.paletteWidth(size, zoom, 0, 0), palette.getPreferredSize().width);
                palette.dispose();
            }
            // The plain palette ignores the Super Key width.
            CommandPalette plain = new CommandPalette(null, none);
            assertEquals(CommandPalette.paletteWidth(null, zoom, 0, 0), plain.getPreferredSize().width);
            plain.dispose();
        });
    }

    @Test
    void parsesCustomShortcutsWithOsSmartSwapAndFormatsKeycaps() {
        KeyStroke macCtrlK = CommandCenterConfig.parseShortcut("ctrl+k", true);
        assertNotNull(macCtrlK);
        assertEquals(KeyEvent.VK_K, macCtrlK.getKeyCode());
        assertEquals(InputEvent.META_DOWN_MASK, macCtrlK.getModifiers() & InputEvent.META_DOWN_MASK);
        assertEquals("\u2318K", CommandCenterConfig.formatShortcut(macCtrlK, true));

        KeyStroke winCmdShiftP = CommandCenterConfig.parseShortcut("cmd+shift+p", false);
        assertNotNull(winCmdShiftP);
        assertEquals(KeyEvent.VK_P, winCmdShiftP.getKeyCode());
        assertEquals("Ctrl+Shift+P", CommandCenterConfig.formatShortcut(winCmdShiftP, false));
        assertEquals("ctrl+shift+p", CommandCenterConfig.toPropertyString(winCmdShiftP));

        KeyStroke comma = CommandCenterConfig.parseShortcut("ctrl+,", false);
        assertNotNull(comma);
        assertEquals(KeyEvent.VK_COMMA, comma.getKeyCode());
        assertEquals("ctrl+,", CommandCenterConfig.toPropertyString(comma));
    }

    @Test
    void parsesAliasesAndMergesWithDefaults() {
        Map<String, String> map = new LinkedHashMap<>();
        CommandCenterConfig.parseAliasesInto("myhttp, http request; db, jdbc request", map);
        assertEquals("http request", map.get("myhttp"));
        assertEquals("jdbc request", map.get("db"));

        Map<String, String> defaults = CommandCenterConfig.loadAliases();
        assertEquals("thread group", defaults.get("tg"));
        assertEquals("view results tree", defaults.get("vrt"));
    }

    @Test
    void filtersByPrefixAndAliasesInUnifiedPalette() {
        CommandPalette.Command tg = CommandPalette.Command.element(
                "Thread Group", "Thread Group", "org.apache.jmeter.threads.gui.ThreadGroupGui",
                "Thread Group ThreadGroupGui tg", SettingsIcon.RUN, count -> { });
        CommandPalette.Command start = CommandPalette.Command.jmeterAction(
                "Start", "Ctrl+R", "start", SettingsIcon.RUN, () -> { });
        CommandPalette.Command node = CommandPalette.Command.planNode(
                "Login Sampler", "In Plan", "HTTPSamplerProxy", SettingsIcon.SEARCH, () -> { });
        CommandPalette.Command atFix = CommandPalette.Command.featherWand(
                "@fix — Run and fix", "", "Feather Wand", "@fix", SettingsIcon.SUGGEST, () -> { });

        List<CommandPalette.Command> all = List.of(tg, start, node, atFix);

        assertEquals(List.of(tg), CommandPalette.filter(all, "+"));
        assertEquals(List.of(tg), CommandPalette.filter(all, "tg"));
        assertEquals(List.of(start, atFix), CommandPalette.filter(all, ">"));
        assertEquals(List.of(node, atFix), CommandPalette.filter(all, "@"));
        assertEquals(List.of(node), CommandPalette.filter(all, "@login"));
    }

    @Test
    void injectorWalksUpTreeToFindValidParent() {
        JMeterTreeNode root = new JMeterTreeNode();
        JMeterTreeNode threadGroup = new JMeterTreeNode();
        JMeterTreeNode sampler = new JMeterTreeNode();
        JMeterTreeNode assertion = new JMeterTreeNode();
        root.add(threadGroup);
        threadGroup.add(sampler);
        sampler.add(assertion);

        TestElement newSampler = mock(TestElement.class);
        JMeterTreeNode found = CommandCenterInjector.findValidParent(
                assertion, newSampler, (candidate, el) -> candidate == threadGroup);
        assertSame(threadGroup, found);

        JMeterTreeNode none = CommandCenterInjector.findValidParent(
                assertion, newSampler, (candidate, el) -> false);
        assertNull(none);
    }

    @Test
    void gitRunnerTokenizesQuotedCommandsAndSuggestsPresets() {
        assertTrue(CommandCenterGitRunner.isGitQuery("git"));
        assertTrue(CommandCenterGitRunner.isGitQuery("git status"));
        assertFalse(CommandCenterGitRunner.isGitQuery("gitignore"));

        assertEquals(List.of("git", "commit", "-m", "Add login test"),
                CommandCenterGitRunner.tokenize("git commit -m \"Add login test\""));
        assertEquals(List.of("git", "commit", "-m", "Fix \"login\" bug"),
                CommandCenterGitRunner.tokenize("git commit -m \"Fix \\\"login\\\" bug\""));
        assertEquals(List.of("git", "commit", "--allow-empty", "-m", ""),
                CommandCenterGitRunner.tokenize("git commit --allow-empty -m \"\""));
        assertTrue(CommandCenterGitRunner.shouldReloadTestPlan("git switch main"));
        assertTrue(CommandCenterGitRunner.shouldReloadTestPlan("git checkout feature/load"));
        assertFalse(CommandCenterGitRunner.shouldReloadTestPlan("git status"));

        List<CommandCenterGitRunner.GitSuggestion> presets = CommandCenterGitRunner.suggestionsFor("git jmeter");
        assertTrue(presets.stream().anyMatch(s -> s.command().equals("git jmeter-init")));
        assertTrue(presets.stream().anyMatch(s -> s.command().equals("git jmeter-snapshot")));
    }

    @Test
    void gradientBorderAlphaFadesCleanly() {
        assertEquals(1f, CommandCenterBorder.computeAlpha(0));
        assertEquals(1f, CommandCenterBorder.computeAlpha(CommandCenterBorder.ANIM_DURATION_MS));
        float mid = CommandCenterBorder.computeAlpha(
                CommandCenterBorder.ANIM_DURATION_MS + CommandCenterBorder.ANIM_FADE_MS / 2);
        assertTrue(mid > 0f && mid < 1f);
        assertEquals(-1f, CommandCenterBorder.computeAlpha(
                CommandCenterBorder.ANIM_DURATION_MS + CommandCenterBorder.ANIM_FADE_MS + 10));
    }

    @Test
    void settingsRowAndConfigureDialogPersistAllPreferences() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        Path props = tempDir.resolve("user.properties");
        Files.writeString(props, "");
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties(props.toString());
        }

        SettingsDialog.Setting row = SettingsDialog.commandCenter(null, props);
        assertEquals("Super Key", row.title());
        assertTrue(row.matches("superkey"));
        assertTrue(row.matches("recent"));

        JPanel controls = (JPanel) row.control();
        JCheckBox checkbox = findFirst(controls, JCheckBox.class);
        javax.swing.JButton configureBtn = findFirst(controls, javax.swing.JButton.class);
        assertNotNull(checkbox);
        assertNotNull(configureBtn);
        assertTrue(checkbox.isSelected());
        assertTrue(configureBtn.isEnabled());

        javax.swing.SwingUtilities.invokeAndWait(() -> {
            CommandCenterSettingsDialog dialog = new CommandCenterSettingsDialog(null, props);
            assertCommandCenterSettingsRowsFit(dialog);
            dialog.openModeCombo().setSelectedItem(CommandCenterConfig.OpenMode.RECENT);
            dialog.styleCombo().setSelectedItem(CommandCenterConfig.DialogStyle.PILL);
            assertEquals(CommandCenterConfig.SuperKeyWidth.DEFAULT, dialog.widthCombo().getSelectedItem());
            dialog.widthCombo().setSelectedItem(CommandCenterConfig.SuperKeyWidth.WIDE);
            dialog.toolbarBox().setSelected(false);
            dialog.aliasesField().setText("api,http request");
            dialog.triggerSaveForTest();
        });

        String saved = Files.readString(props);
        assertTrue(saved.contains("jmeter.ai.commandcenter.open_mode=recent"));
        assertTrue(saved.contains("jmeter.ai.commandcenter.style=pill"));
        assertTrue(saved.contains("jmeter.ai.commandcenter.width=wide"));
        assertEquals(CommandCenterConfig.SuperKeyWidth.WIDE, CommandCenterConfig.superKeyWidth());
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            CommandCenterSettingsDialog reopened = new CommandCenterSettingsDialog(null, props);
            assertEquals(CommandCenterConfig.SuperKeyWidth.WIDE, reopened.widthCombo().getSelectedItem());
            reopened.dispose();
        });
        assertTrue(saved.contains("jmeter.ai.commandcenter.toolbar=false"));
        assertTrue(saved.contains("jmeter.ai.commandcenter.aliases=api,http request"));

        checkbox.doClick();
        assertFalse(checkbox.isSelected());
        assertFalse(configureBtn.isEnabled());
        assertTrue(Files.readString(props).contains("jmeter.ai.commandcenter.enabled=false"));
    }

    @Test
    void openModesSupportBlankRecentAndExpanded() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        CommandPalette.Command tg = CommandPalette.Command.element(
                "Thread Group", "Thread Group", "org.apache.jmeter.threads.gui.ThreadGroupGui",
                "tg", SettingsIcon.RUN, c -> { });
        CommandPalette.Command start = CommandPalette.Command.jmeterAction(
                "Start", "Ctrl+R", "start", SettingsIcon.RUN, () -> { });
        List<CommandPalette.Command> all = List.of(tg, start);

        javax.swing.SwingUtilities.invokeAndWait(() -> {
            CommandPalette blank = new CommandPalette(null, all, true,
                    CommandCenterConfig.DialogStyle.FLOATING_SHADOW,
                    CommandCenterConfig.OpenMode.BLANK, false, null);
            assertTrue(blank.visibleCommands().isEmpty());
            blank.searchField().setText("tg");
            assertEquals(List.of(tg), blank.visibleCommands());
            blank.dispose();

            CommandPalette.recordRecent("Thread Group");
            CommandPalette recent = new CommandPalette(null, all, true,
                    CommandCenterConfig.DialogStyle.FLOATING_SHADOW,
                    CommandCenterConfig.OpenMode.RECENT, false, null);
            assertEquals(List.of(tg), recent.visibleCommands());
            recent.dispose();

            CommandPalette expanded = new CommandPalette(null, all, true,
                    CommandCenterConfig.DialogStyle.FLOATING_SHADOW,
                    CommandCenterConfig.OpenMode.EXPANDED, false, null);
            assertEquals(2, expanded.visibleCommands().size());
            expanded.dispose();
        });
    }


    @Test
    void recordedShortcutKeyTokensRoundTripThroughParser() {
        int[] keyCodes = {
                KeyEvent.VK_NUMPAD1,
                KeyEvent.VK_ADD,
                KeyEvent.VK_PRINTSCREEN,
                KeyEvent.VK_OPEN_BRACKET,
                KeyEvent.VK_P
        };
        for (int keyCode : keyCodes) {
            KeyStroke stroke = KeyStroke.getKeyStroke(keyCode, InputEvent.CTRL_DOWN_MASK);
            String serialized = CommandCenterConfig.toPropertyString(stroke);
            KeyStroke parsed = CommandCenterConfig.parseShortcutExact(serialized);
            assertNotNull(parsed, serialized + " should parse");
            assertEquals(keyCode, parsed.getKeyCode(), serialized);
            assertEquals(InputEvent.CTRL_DOWN_MASK,
                    parsed.getModifiers() & InputEvent.CTRL_DOWN_MASK, serialized);
        }
    }

    @Test
    void exactShortcutParsingPreservesRecordedPhysicalModifiers() {
        KeyStroke parsed = CommandCenterConfig.parseShortcutExact("ctrl+p");
        assertNotNull(parsed);
        assertEquals(KeyEvent.VK_P, parsed.getKeyCode());
        assertEquals(InputEvent.CTRL_DOWN_MASK, parsed.getModifiers() & InputEvent.CTRL_DOWN_MASK);
        assertEquals(0, parsed.getModifiers() & InputEvent.META_DOWN_MASK);

        KeyStroke legacyPortable = CommandCenterConfig.parseShortcut("ctrl+p", true);
        assertNotNull(legacyPortable);
        assertEquals(InputEvent.META_DOWN_MASK,
                legacyPortable.getModifiers() & InputEvent.META_DOWN_MASK,
                "Only legacy portable values use the macOS ctrl/cmd smart swap");
    }

    @Test
    void configuredShortcutPrefixSeparatesRecordedKeysFromPortableValues() {
        KeyStroke recorded = CommandCenterConfig.configuredShortcut("exact:ctrl+p", true);
        assertNotNull(recorded);
        assertEquals(InputEvent.CTRL_DOWN_MASK,
                recorded.getModifiers() & InputEvent.CTRL_DOWN_MASK,
                "Recorded values must preserve physical Control on macOS");
        assertEquals(0, recorded.getModifiers() & InputEvent.META_DOWN_MASK);

        KeyStroke portable = CommandCenterConfig.configuredShortcut("ctrl+p", true);
        assertNotNull(portable);
        assertEquals(InputEvent.META_DOWN_MASK,
                portable.getModifiers() & InputEvent.META_DOWN_MASK,
                "Plain hand-written ctrl values keep the portable Command mapping on macOS");
    }

    @Test
    void exactBuiltInAliasOutranksTitlePrefixSiblings() {
        CommandPalette.Command auth = CommandPalette.Command.element(
                "HTTP Authorization Manager", "Config", "org.apache.jmeter.protocol.http.gui.AuthPanel",
                "Config AuthPanel", SettingsIcon.RUN, c -> { });
        CommandPalette.Command graphQl = CommandPalette.Command.element(
                "GraphQL HTTP Request", "Sampler", "org.apache.jmeter.protocol.http.control.gui.GraphQLHTTPSamplerGui",
                "Sampler GraphQLHTTPSamplerGui http", SettingsIcon.RUN, c -> { });
        CommandPalette.Command request = CommandPalette.Command.element(
                "HTTP Request", "Sampler", "org.apache.jmeter.protocol.http.control.gui.HttpTestSampleGui",
                "http Sampler HttpTestSampleGui", SettingsIcon.RUN, c -> { }, List.of("http"));

        List<CommandPalette.Command> ranked = CommandPalette.filter(List.of(auth, graphQl, request), "http");
        assertEquals(request, ranked.get(0), "The built-in http alias should select HTTP Request first");
    }

    @Test
    void partialMultiWordAliasDoesNotStealExactBuiltInAlias() {
        CommandPalette.Command auth = CommandPalette.Command.element(
                "HTTP Authorization Manager", "Config", "org.apache.jmeter.protocol.http.gui.AuthPanel",
                "proxy http Config AuthPanel", SettingsIcon.RUN, c -> { }, List.of("proxy http"));
        CommandPalette.Command request = CommandPalette.Command.element(
                "HTTP Request", "Sampler", "org.apache.jmeter.protocol.http.control.gui.HttpTestSampleGui",
                "http Sampler HttpTestSampleGui", SettingsIcon.RUN, c -> { }, List.of("http"));

        List<CommandPalette.Command> ranked = CommandPalette.filter(List.of(auth, request), "http");
        assertEquals(request, ranked.get(0),
                "Only a complete configured alias may receive primary-alias ranking");
    }

    @Test
    void categoryLabelsDoNotOutrankTitlePrefixElementMatches() {
        CommandPalette.Command setup = CommandPalette.Command.element(
                "setUp Thread Group", "Thread Group", "org.apache.jmeter.threads.gui.ThreadGroupGui",
                "thread group threadgroupgui", SettingsIcon.RUN, c -> { });
        CommandPalette.Command threadGroup = CommandPalette.Command.element(
                "Thread Group", "Thread Group", "org.apache.jmeter.threads.gui.ThreadGroupGui",
                "tg thread group threadgroupgui", SettingsIcon.RUN, c -> { }, List.of("tg"));

        List<CommandPalette.Command> ranked = CommandPalette.filter(List.of(setup, threadGroup), "thread");
        assertEquals(threadGroup, ranked.get(0),
                "A category label must not outrank the exact element's title-prefix match");
    }

    @Test
    void configuredAliasStartingWithCategoryKeepsPrimaryRanking() {
        CommandPalette.Command assertionResults = CommandPalette.Command.element(
                "Assertion Results", "Assertion", "org.apache.jmeter.visualizers.AssertionResultsVisualizer",
                "assertion assertionresultsvisualizer", SettingsIcon.RUN, c -> { });
        CommandPalette.Command beanShellAssertion = CommandPalette.Command.element(
                "BeanShell Assertion", "Assertion", "org.apache.jmeter.assertions.gui.BeanShellAssertionGui",
                "assertion assertion beanshellassertiongui", SettingsIcon.RUN, c -> { }, List.of("assertion"));

        List<CommandPalette.Command> ranked = CommandPalette.filter(
                List.of(assertionResults, beanShellAssertion), "assertion");
        assertEquals(beanShellAssertion, ranked.get(0),
                "A configured exact-target alias must win even when it starts with the category name");
    }

    @Test
    void basketInsertionRemainsAvailableWithoutAResultSelection() {
        CommandPalette.Command element = CommandPalette.Command.element(
                "Thread Group", "Thread Group", "org.apache.jmeter.threads.gui.ThreadGroupGui",
                "tg thread group", SettingsIcon.RUN, c -> { });
        CommandPalette.Command action = CommandPalette.Command.jmeterAction(
                "Expand", "", "expand", SettingsIcon.RUN, () -> { });

        assertTrue(CommandPalette.shouldInsertBasket(true, 1, null),
                "Enter must still insert a nonempty basket when Blank mode has no selected result");
        assertTrue(CommandPalette.shouldInsertBasket(true, 1, element));
        assertFalse(CommandPalette.shouldInsertBasket(true, 1, action),
                "A selected non-element row must run its own action instead");
    }

    @Test
    void nonElementSelectionRunsActionInsteadOfInsertingBasket() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        java.util.concurrent.atomic.AtomicBoolean ran = new java.util.concurrent.atomic.AtomicBoolean();
        CommandPalette.Command element = CommandPalette.Command.element(
                "HTTP Request", "Sampler", "org.apache.jmeter.protocol.http.control.gui.HttpTestSampleGui",
                "http", SettingsIcon.RUN, c -> { });
        CommandPalette.Command action = CommandPalette.Command.jmeterAction(
                "Start", "Ctrl+R", "start", SettingsIcon.RUN, () -> ran.set(true));
        java.lang.reflect.Field basketField = CommandPalette.class.getDeclaredField("selectedBasket");
        basketField.setAccessible(true);
        java.lang.reflect.Method runSelected = CommandPalette.class.getDeclaredMethod("runSelected");
        runSelected.setAccessible(true);

        javax.swing.SwingUtilities.invokeAndWait(() -> {
            CommandPalette palette = new CommandPalette(null, List.of(element, action), true,
                    CommandCenterConfig.DialogStyle.FLOATING_SHADOW,
                    CommandCenterConfig.OpenMode.EXPANDED, false, null);
            try {
                @SuppressWarnings("unchecked")
                java.util.Set<CommandPalette.Command> basket =
                        (java.util.Set<CommandPalette.Command>) basketField.get(palette);
                basket.add(element);
                javax.swing.JList<?> list = findFirst(palette, javax.swing.JList.class);
                assertNotNull(list);
                list.setSelectedIndex(1);
                runSelected.invoke(palette);
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            } finally {
                palette.dispose();
            }
        });
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
        assertTrue(ran.get(), "Clicking a non-element row must run that row even when the basket is nonempty");
    }

    @Test
    void recentCommandsResolveByKindIdentityBeforeTitle() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        CommandPalette.Command element = CommandPalette.Command.element(
                "HTTP Request", "Sampler", "org.apache.jmeter.protocol.http.control.gui.HttpTestSampleGui",
                "http", SettingsIcon.RUN, c -> { });
        CommandPalette.Command planNode = CommandPalette.Command.planNode(
                "HTTP Request", "In Plan", "HTTPSamplerProxy", SettingsIcon.SEARCH, () -> { }, "node-a");
        CommandPalette.Command duplicatePlanNode = CommandPalette.Command.planNode(
                "HTTP Request", "In Plan", "HTTPSamplerProxy", SettingsIcon.SEARCH, () -> { }, "node-b");
        List<CommandPalette.Command> all = List.of(element, planNode, duplicatePlanNode);

        javax.swing.SwingUtilities.invokeAndWait(() -> {
            CommandPalette.recordRecent(duplicatePlanNode);
            CommandPalette recent = new CommandPalette(null, all, true,
                    CommandCenterConfig.DialogStyle.FLOATING_SHADOW,
                    CommandCenterConfig.OpenMode.RECENT, false, null);
            try {
                assertEquals(List.of(duplicatePlanNode), recent.visibleCommands(),
                        "A recent plan-node navigation must keep its unique node identity");
            } finally {
                recent.dispose();
            }
        });
    }

    @Test
    void humanizesActionNamesCleanly() {
        assertEquals("Start", JMeterCatalogProvider.humanizeActionCommand("start"));
        assertEquals("Clear All", JMeterCatalogProvider.humanizeActionCommand("action.clear_all"));
        assertEquals("Zoom In", JMeterCatalogProvider.humanizeActionCommand("zoom_in"));
    }

    @Test
    void disabledMenuActionIsNotReAddedReflectively() {
        javax.swing.JMenuBar bar = new javax.swing.JMenuBar();
        javax.swing.JMenu run = new javax.swing.JMenu("Run");
        javax.swing.JMenuItem start = new javax.swing.JMenuItem("Start");
        start.setActionCommand(org.apache.jmeter.gui.action.ActionNames.ACTION_START);
        start.setEnabled(false);
        javax.swing.JMenuItem stop = new javax.swing.JMenuItem("Stop");
        stop.setActionCommand(org.apache.jmeter.gui.action.ActionNames.ACTION_STOP);
        stop.setEnabled(true);
        run.add(start);
        run.add(stop);
        bar.add(run);

        List<JMeterCatalogProvider.ActionEntry> actions = JMeterCatalogProvider.discoverActions(bar);
        assertFalse(actions.stream().anyMatch(
                a -> org.apache.jmeter.gui.action.ActionNames.ACTION_START.equals(a.actionCommand())),
                "Disabled Start menu item must not be re-added by reflective discovery");
        assertTrue(actions.stream().anyMatch(
                a -> org.apache.jmeter.gui.action.ActionNames.ACTION_STOP.equals(a.actionCommand())));
    }

    @Test
    void recentFilesAndRemoteHostsPreserveDistinctMenuItems() {
        javax.swing.JMenuBar bar = new javax.swing.JMenuBar();
        javax.swing.JMenu file = new javax.swing.JMenu("File");
        javax.swing.JMenu recent = new javax.swing.JMenu("Open Recent");
        javax.swing.JMenuItem planA = new javax.swing.JMenuItem("plan-a.jmx");
        planA.setName("0");
        planA.setActionCommand("open_recent");
        javax.swing.JMenuItem planB = new javax.swing.JMenuItem("plan-b.jmx");
        planB.setName("1");
        planB.setActionCommand("open_recent");
        recent.add(planA);
        recent.add(planB);
        file.add(recent);
        bar.add(file);

        List<JMeterCatalogProvider.ActionEntry> actions = JMeterCatalogProvider.discoverActions(bar);
        List<JMeterCatalogProvider.ActionEntry> recents = actions.stream()
                .filter(a -> "open_recent".equals(a.actionCommand()))
                .toList();
        assertEquals(2, recents.size());
        assertSame(planA, recents.get(0).menuItem());
        assertSame(planB, recents.get(1).menuItem());
        assertEquals("Open Recent: plan-a.jmx", recents.get(0).title());
        assertEquals("Open Recent: plan-b.jmx", recents.get(1).title());
    }

    @Test
    void gitSuggestionResolutionRunsConcreteCommandAndDetectsTemplates() {
        CommandPalette.Command concrete = CommandPalette.Command.git(
                "git jmeter-snapshot — Commit snapshot", "git jmeter-snapshot", SettingsIcon.SERVER, () -> { });
        CommandPalette.Command template = CommandPalette.Command.git(
                "git switch <branch> — Switch branch", "git switch <branch>", SettingsIcon.SERVER, () -> { });

        assertEquals("git jmeter-snapshot", CommandPalette.resolveGitCommand("git jmeter", concrete));
        assertNull(CommandPalette.resolveGitCommand("git switch", template));
        assertEquals("git status -s", CommandPalette.resolveGitCommand("git status -s", concrete, false));
        assertEquals("git jmeter-snapshot", CommandPalette.resolveGitCommand("git status -s", concrete, true));
        assertNull(CommandPalette.resolveGitCommand("git switch <branch>", template, false),
                "Re-submitting an unedited template must keep it for editing instead of executing placeholders");
        assertTrue(CommandPalette.isGitTemplate("git commit -m \"message\""));
        assertTrue(CommandPalette.isGitTemplate("git branch \"<name>\""));
        assertFalse(CommandPalette.isGitTemplate("git commit -m \"Fix a < b\""));
        assertFalse(CommandPalette.isGitTemplate("git commit -m \"a < b > c\""));
        assertFalse(CommandPalette.isGitTemplate("git log --grep '<init>'"));
        assertEquals("git commit -m \"Fix a < b\"",
                CommandPalette.resolveGitCommand("git commit -m \"Fix a < b\"", null, false));
        assertEquals("git log --grep '<init>'",
                CommandPalette.resolveGitCommand("git log --grep '<init>'", null, false));
    }

    @Test
    void planNodeIdentitySurvivesTreePositionChanges() {
        javax.swing.tree.DefaultMutableTreeNode root = new javax.swing.tree.DefaultMutableTreeNode("root");
        org.apache.jmeter.testelement.TestPlan plan = new org.apache.jmeter.testelement.TestPlan();
        org.apache.jmeter.threads.ThreadGroup firstGroup = new org.apache.jmeter.threads.ThreadGroup();
        org.apache.jmeter.threads.ThreadGroup secondGroup = new org.apache.jmeter.threads.ThreadGroup();
        JMeterTreeNode planNode = new JMeterTreeNode(plan, null);
        JMeterTreeNode first = new JMeterTreeNode(firstGroup, null);
        JMeterTreeNode second = new JMeterTreeNode(secondGroup, null);
        root.add(planNode);
        planNode.add(first);
        planNode.add(second);

        String identity = JMeterCatalogProvider.planNodeIdentity(first);
        planNode.remove(first);
        planNode.insert(first, 1);

        assertEquals(identity, JMeterCatalogProvider.planNodeIdentity(first),
                "The same live plan node must keep its identity after a keyboard move/reorder");
        assertNotEquals(identity, JMeterCatalogProvider.planNodeIdentity(second),
                "Separate same-type plan nodes must keep distinct identities");
    }

    @Test
    void enabledTrueRepresentationDoesNotCountAsAGitReloadEdit() {
        org.apache.jmeter.threads.ThreadGroup explicit = new org.apache.jmeter.threads.ThreadGroup();
        org.apache.jmeter.threads.ThreadGroup implicit = new org.apache.jmeter.threads.ThreadGroup();
        explicit.setProperty(new org.apache.jmeter.testelement.property.BooleanProperty(
                org.apache.jmeter.testelement.TestElement.ENABLED, true));

        assertFalse(explicit.equals(implicit));
        assertTrue(CommandCenterGitRunner.equalsIgnoringEnabledRepresentation(explicit, implicit));
        assertTrue(CommandCenterGitRunner.equalsIgnoringEnabledRepresentation(implicit, explicit));

        org.apache.jmeter.threads.ThreadGroup stringTrue = new org.apache.jmeter.threads.ThreadGroup();
        stringTrue.setProperty(new org.apache.jmeter.testelement.property.StringProperty(
                org.apache.jmeter.testelement.TestElement.ENABLED, "true"));
        assertTrue(CommandCenterGitRunner.equalsIgnoringEnabledRepresentation(stringTrue, implicit),
                "JMeter files can represent enabled=true as a string property");

        org.apache.jmeter.testelement.TestPlan planWithStringEnabledVariables = new org.apache.jmeter.testelement.TestPlan();
        org.apache.jmeter.testelement.TestPlan plainPlan = new org.apache.jmeter.testelement.TestPlan();
        plainPlan.getArguments();
        Object nestedVariables = planWithStringEnabledVariables.getArguments();
        ((org.apache.jmeter.testelement.TestElement) nestedVariables).setProperty(
                new org.apache.jmeter.testelement.property.StringProperty(
                        org.apache.jmeter.testelement.TestElement.ENABLED, "true"));
        assertFalse(planWithStringEnabledVariables.equals(plainPlan));
        assertTrue(CommandCenterGitRunner.equalsIgnoringEnabledRepresentation(
                planWithStringEnabledVariables, plainPlan),
                "Nested user-defined variable elements need the same enabled=true normalization");

        org.apache.jmeter.testelement.TestPlan mergedNamePlan = new org.apache.jmeter.testelement.TestPlan();
        org.apache.jmeter.testelement.TestPlan fileNamePlan = new org.apache.jmeter.testelement.TestPlan();
        org.apache.jmeter.config.Arguments mergedArguments = new org.apache.jmeter.config.Arguments();
        org.apache.jmeter.config.Arguments fileArguments = new org.apache.jmeter.config.Arguments();
        mergedArguments.setName("User Defined Variables");
        fileArguments.setName("Argument List");
        mergedNamePlan.setUserDefinedVariables(mergedArguments);
        fileNamePlan.setUserDefinedVariables(fileArguments);
        assertFalse(mergedNamePlan.equals(fileNamePlan));
        assertTrue(CommandCenterGitRunner.equalsIgnoringEnabledRepresentation(mergedNamePlan, fileNamePlan),
                "Nested Arguments labels changed by JMeter's TestPlan merge are not user edits");

        org.apache.jmeter.threads.ThreadGroup booleanDisabled = new org.apache.jmeter.threads.ThreadGroup();
        org.apache.jmeter.threads.ThreadGroup stringDisabled = new org.apache.jmeter.threads.ThreadGroup();
        booleanDisabled.setProperty(new org.apache.jmeter.testelement.property.BooleanProperty(
                org.apache.jmeter.testelement.TestElement.ENABLED, false));
        stringDisabled.setProperty(new org.apache.jmeter.testelement.property.StringProperty(
                org.apache.jmeter.testelement.TestElement.ENABLED, "false"));
        assertFalse(booleanDisabled.equals(stringDisabled));
        assertTrue(CommandCenterGitRunner.equalsIgnoringEnabledRepresentation(booleanDisabled, stringDisabled),
                "Disabled state must compare by value rather than XML/string representation");

        org.apache.jmeter.config.Arguments visibleVariablesA = new org.apache.jmeter.config.Arguments();
        org.apache.jmeter.config.Arguments visibleVariablesB = new org.apache.jmeter.config.Arguments();
        visibleVariablesA.setName("User Variables A");
        visibleVariablesB.setName("User Variables B");
        assertFalse(CommandCenterGitRunner.equalsIgnoringEnabledRepresentation(visibleVariablesA, visibleVariablesB),
                "A visible User Defined Variables node rename is a real edit");

        org.apache.jmeter.threads.ThreadGroup disabled = new org.apache.jmeter.threads.ThreadGroup();
        disabled.setProperty(new org.apache.jmeter.testelement.property.BooleanProperty(
                org.apache.jmeter.testelement.TestElement.ENABLED, false));
        assertFalse(CommandCenterGitRunner.equalsIgnoringEnabledRepresentation(disabled, implicit),
                "A real enabled-state change must still count as an edit");
    }

    @Test
    void gitReloadTreeComparisonDetectsStructureEdits() {
        org.apache.jmeter.testelement.TestPlan rootA = new org.apache.jmeter.testelement.TestPlan();
        org.apache.jmeter.testelement.TestPlan rootB = new org.apache.jmeter.testelement.TestPlan();
        org.apache.jmeter.threads.ThreadGroup firstA = new org.apache.jmeter.threads.ThreadGroup();
        org.apache.jmeter.threads.ThreadGroup firstB = new org.apache.jmeter.threads.ThreadGroup();
        org.apache.jmeter.threads.ThreadGroup secondA = new org.apache.jmeter.threads.ThreadGroup();
        org.apache.jmeter.threads.ThreadGroup secondB = new org.apache.jmeter.threads.ThreadGroup();
        firstA.setName("first");
        firstB.setName("first");
        secondA.setName("second");
        secondB.setName("second");

        org.apache.jorphan.collections.ListedHashTree original = new org.apache.jorphan.collections.ListedHashTree();
        original.add(rootA);
        original.add(rootA, firstA);
        original.add(rootA, secondA);
        org.apache.jorphan.collections.ListedHashTree same = new org.apache.jorphan.collections.ListedHashTree();
        same.add(rootB);
        same.add(rootB, firstB);
        same.add(rootB, secondB);
        assertTrue(CommandCenterGitRunner.testPlanTreesEquivalent(original, same));

        org.apache.jorphan.collections.ListedHashTree reordered = new org.apache.jorphan.collections.ListedHashTree();
        reordered.add(rootB);
        reordered.add(rootB, secondB);
        reordered.add(rootB, firstB);
        assertFalse(CommandCenterGitRunner.testPlanTreesEquivalent(original, reordered),
                "Keyboard moves must count as unsaved structure edits");

        org.apache.jorphan.collections.ListedHashTree deleted = new org.apache.jorphan.collections.ListedHashTree();
        deleted.add(rootB);
        deleted.add(rootB, firstB);
        assertFalse(CommandCenterGitRunner.testPlanTreesEquivalent(original, deleted),
                "Deleted nodes must count as unsaved structure edits");
    }

    @Test
    void gitProcessTimesOutCleanlyWithoutBlocking() throws Exception {
        Path sleeper = tempDir.resolve("Sleeper.java");
        Files.writeString(sleeper, """
                public class Sleeper {
                    public static void main(String[] args) throws Exception {
                        Thread.sleep(5000);
                    }
                }
                """);
        String javaExecutable = System.getProperty("os.name", "").toLowerCase().contains("win")
                ? "java.exe"
                : "java";
        String javaBin = Path.of(System.getProperty("java.home"), "bin", javaExecutable).toString();
        CommandCenterGitRunner.CommandResult res = CommandCenterGitRunner.runProcess(
                tempDir.toFile(), List.of(javaBin, sleeper.toString()), 1);
        assertFalse(res.success());
        assertTrue(res.output().contains("timed out"));
    }

    @Test
    void searchMenuItemSyncsLiveEnableToggle() throws Exception {
        javax.swing.JMenuItem item = new javax.swing.JMenuItem("Super Key");
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            CommandCenterController.registerSearchMenuItem(item);
            CommandCenterController.syncSearchMenuItem(false);
        });
        assertFalse(item.isVisible());
        assertFalse(item.isEnabled());
        assertNull(item.getAccelerator());

        javax.swing.SwingUtilities.invokeAndWait(() -> CommandCenterController.syncSearchMenuItem(true));
        assertTrue(item.isVisible());
        assertTrue(item.isEnabled());
        assertNotNull(item.getAccelerator());
    }

    @Test
    void resultsListSetsFixedCellWidthAndHeightForFastTyping() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        List<CommandPalette.Command> many = new java.util.ArrayList<>(1000);
        for (int i = 0; i < 1000; i++) {
            many.add(CommandPalette.Command.element(
                    "HTTP Request Sampler " + i + " — Very Long Title To Exercise Ellipsis And Highlighting",
                    "Sampler",
                    "org.apache.jmeter.protocol.http.control.gui.HttpTestSampleGui",
                    "http",
                    SettingsIcon.RUN,
                    c -> { }));
        }
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            CommandPalette palette = new CommandPalette(null, many, true,
                    CommandCenterConfig.DialogStyle.FLOATING_SHADOW,
                    CommandCenterConfig.OpenMode.EXPANDED, false, null);
            try {
                javax.swing.JList<?> list = findFirst(palette, javax.swing.JList.class);
                assertNotNull(list);
                assertTrue(list.getFixedCellHeight() > 0, "Expected fixed cell height");
                assertTrue(list.getFixedCellWidth() > 0,
                        "Expected fixed cell width so Swing does not measure every match on each keystroke");
                assertTrue(list.getScrollableTracksViewportWidth(),
                        "List must stretch to viewport width even with fixed cell width");

                // Exercise typing 1-char query that matches all 1,000 items with HTML highlighting
                long startNs = System.nanoTime();
                palette.searchField().setText("h");
                palette.validate();
                long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
                assertEquals(1000, palette.visibleCommands().size());
                assertTrue(elapsedMs < 500, "Typing 'h' across 1,000 matches took " + elapsedMs + " ms");
            } finally {
                palette.dispose();
            }
        });
    }

    @Test
    void spinnerIsWideEnoughAndControlledByKeyboardShortcuts() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        CommandPalette.Command http = CommandPalette.Command.element(
                "HTTP Request", "Sampler", "org.apache.jmeter.protocol.http.control.gui.HttpTestSampleGui",
                "http", SettingsIcon.RUN, c -> { });
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            CommandPalette palette = new CommandPalette(null, List.of(http), true,
                    CommandCenterConfig.DialogStyle.FLOATING_SHADOW,
                    CommandCenterConfig.OpenMode.EXPANDED, false, null);
            try {
                javax.swing.JSpinner spinner = palette.countSpinner();
                assertTrue(spinner.isVisible());
                assertTrue(spinner.getPreferredSize().width >= 76,
                        "Spinner must be wide enough for 1..100 digits + buttons");
                assertEquals(1, spinner.getValue());

                javax.swing.JTextField search = palette.searchField();
                // Ctrl+Up / Ctrl+Down adjust copies directly from the search field
                fireKey(search, java.awt.event.InputEvent.CTRL_DOWN_MASK, java.awt.event.KeyEvent.VK_UP,
                        java.awt.event.KeyEvent.CHAR_UNDEFINED);
                assertEquals(2, spinner.getValue());

                // Ctrl+= increments and Ctrl+- decrements
                fireKey(search, java.awt.event.InputEvent.CTRL_DOWN_MASK, java.awt.event.KeyEvent.VK_EQUALS, '=');
                assertEquals(3, spinner.getValue());

                fireKey(search, java.awt.event.InputEvent.CTRL_DOWN_MASK, java.awt.event.KeyEvent.VK_MINUS, '-');
                assertEquals(2, spinner.getValue());

                fireKey(search, java.awt.event.InputEvent.CTRL_DOWN_MASK, java.awt.event.KeyEvent.VK_DOWN,
                        java.awt.event.KeyEvent.CHAR_UNDEFINED);
                assertEquals(1, spinner.getValue());

                // Alt+Up / Alt+Down (Option+Up/Down on macOS) adjust copies directly from search
                fireKey(search, java.awt.event.InputEvent.ALT_DOWN_MASK, java.awt.event.KeyEvent.VK_UP,
                        java.awt.event.KeyEvent.CHAR_UNDEFINED);
                assertEquals(2, spinner.getValue());

                fireKey(search, java.awt.event.InputEvent.ALT_DOWN_MASK, java.awt.event.KeyEvent.VK_DOWN,
                        java.awt.event.KeyEvent.CHAR_UNDEFINED);
                assertEquals(1, spinner.getValue());

                // Spinner editor Up/Down keys also adjust copies when focused
                javax.swing.JSpinner.DefaultEditor editor =
                        (javax.swing.JSpinner.DefaultEditor) spinner.getEditor();
                fireKey(editor.getTextField(), 0, java.awt.event.KeyEvent.VK_UP,
                        java.awt.event.KeyEvent.CHAR_UNDEFINED);
                assertEquals(2, spinner.getValue());
                fireKey(editor.getTextField(), 0, java.awt.event.KeyEvent.VK_DOWN,
                        java.awt.event.KeyEvent.CHAR_UNDEFINED);
                assertEquals(1, spinner.getValue());

                // A typed-but-uncommitted count is committed before keyboard adjustment.
                editor.getTextField().setText("5");
                fireKey(editor.getTextField(), 0, java.awt.event.KeyEvent.VK_UP,
                        java.awt.event.KeyEvent.CHAR_UNDEFINED);
                assertEquals(6, spinner.getValue());
                editor.getTextField().setText("1");
                spinner.setValue(1);

                // InputMap bindings exist on search for Alt/Ctrl/Meta+Up/Down and Shift+Tab
                javax.swing.InputMap im = search.getInputMap(javax.swing.JComponent.WHEN_FOCUSED);
                assertEquals("superkey.qty.inc", im.get(javax.swing.KeyStroke.getKeyStroke(
                        java.awt.event.KeyEvent.VK_UP, java.awt.event.InputEvent.ALT_DOWN_MASK)));
                assertEquals("superkey.qty.dec", im.get(javax.swing.KeyStroke.getKeyStroke(
                        java.awt.event.KeyEvent.VK_DOWN, java.awt.event.InputEvent.ALT_DOWN_MASK)));
                assertEquals("superkey.qty.focus", im.get(javax.swing.KeyStroke.getKeyStroke(
                        java.awt.event.KeyEvent.VK_TAB, java.awt.event.InputEvent.SHIFT_DOWN_MASK)));

                // Lower bound clamped at 1
                fireKey(search, java.awt.event.InputEvent.CTRL_DOWN_MASK, java.awt.event.KeyEvent.VK_DOWN,
                        java.awt.event.KeyEvent.CHAR_UNDEFINED);
                assertEquals(1, spinner.getValue());
            } finally {
                palette.dispose();
            }
        });
    }

    private static void fireKey(java.awt.Component target, int modifiers, int keyCode, char keyChar) {
        java.awt.event.KeyEvent event = new java.awt.event.KeyEvent(
                target, java.awt.event.KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                modifiers, keyCode, keyChar);
        for (java.awt.event.KeyListener listener : target.getKeyListeners()) {
            listener.keyPressed(event);
        }
    }

    @Test
    void elementCommandsMemoizeByAliases() {
        JMeterCatalogProvider.resetCache();
        assertNull(JMeterCatalogProvider.cachedElementAliasesForTest());
        Map<String, String> aliasesA = Map.of("api", "http request");
        Map<String, String> aliasesB = Map.of("db", "jdbc request");
        List<CommandPalette.Command> first = JMeterCatalogProvider.elementCommands(aliasesA);
        assertEquals(aliasesA, JMeterCatalogProvider.cachedElementAliasesForTest());
        List<CommandPalette.Command> second = JMeterCatalogProvider.elementCommands(Map.of("api", "http request"));
        assertSame(first, second, "Identical aliases should reuse memoized element commands");
        JMeterCatalogProvider.elementCommands(aliasesB);
        assertEquals(aliasesB, JMeterCatalogProvider.cachedElementAliasesForTest(),
                "Changed aliases should invalidate and refresh memoized element commands");
    }

    @Test
    void statsTrackTimeSavedSpeedupPersistenceAndCrossInstanceMerge() {
        Path statsDir = tempDir.resolve("stats-home");
        CommandCenterStats stats = CommandCenterStats.load(statsDir);
        assertEquals("", stats.snapshot().footerBadgeText());

        // Slow action (3s baseline, 15s actual -> 0.2x): must not be described as "faster"
        CommandCenterStats slowStats = CommandCenterStats.load(tempDir.resolve("slow-stats"));
        slowStats.record(CommandCenterStats.Category.ACTIONS, 1, 15_000L);
        assertTrue(slowStats.snapshot().speedupFactor() < 1.0);
        assertFalse(slowStats.snapshot().shareableSummary().contains("faster"),
                "Speedup <= 1x must not be labeled 'faster'");
        assertEquals("0.2\u00D7", CommandCenterStats.formatSpeedupPhrase(0.2));
        assertEquals("1.0\u00D7", CommandCenterStats.formatSpeedupPhrase(1.0));
        assertEquals("2.5\u00D7 faster", CommandCenterStats.formatSpeedupPhrase(2.5));

        // Single element (baseline 4500ms, actual 1000ms -> saved 3500ms, 3 clicks)
        stats.record(CommandCenterStats.Category.ELEMENTS, 1, 1000L);
        assertEquals("", stats.snapshot().footerBadgeText(), "Badge stays hidden under 5s saved");

        // Batch of 4 elements (baseline 18000ms, actual 2000ms -> saved 16000ms, 12 clicks)
        stats.record(CommandCenterStats.Category.ELEMENTS, 4, 2000L);
        // Idle palette left open for 5 minutes is clamped to MAX_ACTUAL_MS (15000ms) -> 0ms saved, never negative
        stats.record(CommandCenterStats.Category.ACTIONS, 1, 300_000L);
        // Git command (baseline 8000ms, actual 50ms clamped to 250ms -> saved 7750ms)
        stats.record(CommandCenterStats.Category.GIT, 1, 50L);

        CommandCenterStats.Snapshot snap = stats.snapshot();
        assertEquals(4, snap.totalRuns());
        assertEquals(7, snap.totalUnits());
        assertEquals(3500L + 16000L + 0L + 7750L, snap.totalSavedMs());
        assertEquals(3 + 12 + 2 + 3, snap.totalClicksSaved());
        assertTrue(snap.speedupFactor() > 1.0);
        assertFalse(snap.footerBadgeText().isEmpty());
        assertTrue(snap.shareableSummary().contains("faster"));
        assertTrue(snap.shareableSummary().contains("Feather Wand Super Key"));

        // Reload from JSON on disk and verify persistence
        CommandCenterStats reloaded = CommandCenterStats.load(statsDir);
        assertEquals(snap.totalRuns(), reloaded.snapshot().totalRuns());
        assertEquals(snap.totalSavedMs(), reloaded.snapshot().totalSavedMs());
        assertEquals(0, reloaded.snapshot().sessionRuns(), "Session counters start fresh on reload");

        // Two separate instances sharing the same stats file must merge deltas instead of overwriting
        Path sharedDir = tempDir.resolve("two-instances");
        CommandCenterStats instanceA = CommandCenterStats.load(sharedDir);
        CommandCenterStats instanceB = CommandCenterStats.load(sharedDir);
        instanceA.record(CommandCenterStats.Category.ELEMENTS, 1, 1000L);
        instanceB.record(CommandCenterStats.Category.GIT, 1, 1000L);
        CommandCenterStats merged = CommandCenterStats.load(sharedDir);
        assertEquals(2, merged.snapshot().totalRuns(), "Second instance must preserve first instance's record");
        assertEquals(3500L + 7000L, merged.snapshot().totalSavedMs());

        // Reset in instanceA followed by a new record in instanceB must not resurrect old pre-reset totals
        instanceA.reset();
        instanceB.record(CommandCenterStats.Category.ACTIONS, 1, 1000L);
        CommandCenterStats afterResetAndRecord = CommandCenterStats.load(sharedDir);
        assertEquals(1, afterResetAndRecord.snapshot().totalRuns());
        assertEquals(2000L, afterResetAndRecord.snapshot().totalSavedMs());

        // Verify reset clears both memory and disk
        reloaded.reset();
        assertEquals(0, reloaded.snapshot().totalRuns());
        assertEquals(0, CommandCenterStats.load(statsDir).snapshot().totalRuns());
    }

    @Test
    void statsReadOrWriteFailureDoesNotEraseHistoryOrDropPendingChanges() throws Exception {
        // 1. Transient I/O read failure must not erase saved history and must keep pending deltas queued
        Path unreadableDir = tempDir.resolve("unreadable-stats");
        CommandCenterStats stats = CommandCenterStats.load(unreadableDir);
        stats.record(CommandCenterStats.Category.ELEMENTS, 2, 1000L);
        Path statsFile = unreadableDir.resolve("superkey-stats.json");
        String validBackup = Files.readString(statsFile);

        // Simulate transient I/O read failure (replace file with a directory so read throws IOException)
        Files.delete(statsFile);
        Files.createDirectories(statsFile);
        stats.record(CommandCenterStats.Category.GIT, 1, 1000L);
        assertTrue(Files.isDirectory(statsFile),
                "A transient I/O read failure must not replace the existing path");

        // Once the file is readable again, the next save flushes both the queued and new deltas onto saved history
        Files.delete(statsFile);
        Files.writeString(statsFile, validBackup);
        stats.record(CommandCenterStats.Category.ACTIONS, 1, 1000L);
        CommandCenterStats recovered = CommandCenterStats.load(unreadableDir);
        assertEquals(3, recovered.snapshot().totalRuns(),
                "Recovered file must preserve original history plus both pending and new actions");
        assertEquals(4, recovered.snapshot().totalUnits());

        // 2. Malformed JSON is backed up and future saves recover instead of staying permanently wedged
        Path corruptDir = tempDir.resolve("corrupt-stats");
        Files.createDirectories(corruptDir);
        Path corruptFile = corruptDir.resolve("superkey-stats.json");
        Files.writeString(corruptFile, "{not valid json");
        CommandCenterStats corruptStats = CommandCenterStats.load(corruptDir);
        corruptStats.record(CommandCenterStats.Category.GIT, 1, 1000L);
        Path backupFile = corruptDir.resolve("superkey-stats.json.corrupt");
        assertTrue(Files.exists(backupFile), "Malformed stats file should be backed up before recovery");
        assertEquals("{not valid json", Files.readString(backupFile));
        CommandCenterStats reloadedAfterCorrupt = CommandCenterStats.load(corruptDir);
        assertEquals(1, reloadedAfterCorrupt.snapshot().totalRuns(),
                "New runs must persist after quarantining a malformed stats file");

        // 3. A failed reset stays pending and is not reverted by a subsequent record()
        Path blockedDir = tempDir.resolve("blocked-reset");
        CommandCenterStats resetStats = CommandCenterStats.load(blockedDir);
        resetStats.record(CommandCenterStats.Category.ELEMENTS, 2, 1000L);
        Path blockedFile = blockedDir.resolve("superkey-stats.json");
        String preResetJson = Files.readString(blockedFile);

        // Replace stats file with a non-empty directory so atomic move fails with IOException
        Files.delete(blockedFile);
        Files.createDirectories(blockedFile);
        Files.writeString(blockedFile.resolve("blocker"), "x");
        resetStats.reset();

        // Restore the pre-reset file and record one new action: the pending reset must still win
        Files.delete(blockedFile.resolve("blocker"));
        Files.delete(blockedFile);
        Files.writeString(blockedFile, preResetJson);
        resetStats.record(CommandCenterStats.Category.ACTIONS, 1, 1000L);
        CommandCenterStats afterRecoveredReset = CommandCenterStats.load(blockedDir);
        assertEquals(1, afterRecoveredReset.snapshot().totalRuns(),
                "Pending reset must not resurrect pre-reset totals on the next successful save");
        assertEquals(2000L, afterRecoveredReset.snapshot().totalSavedMs());
    }

    @Test
    void statsDialogConstructsAndPacksCleanly() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        Path statsDir = tempDir.resolve("dialog-stats");
        CommandCenterStats stats = CommandCenterStats.load(statsDir);
        stats.record(CommandCenterStats.Category.ELEMENTS, 2, 1000L);

        javax.swing.SwingUtilities.invokeAndWait(() -> {
            CommandCenterStatsDialog dialog = new CommandCenterStatsDialog(null, stats, null);
            try {
                assertTrue(dialog.getWidth() >= 480);
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void elementStatsRecordActualInsertedCountOnly() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        CommandCenterStats stats = CommandCenterStats.shared();
        assertEquals(0, stats.snapshot().totalRuns());

        CommandPalette.Command failedElement = CommandPalette.Command.elementWithCount(
                "HTTP Request", "Sampler", "org.apache.jmeter.protocol.http.control.gui.HttpTestSampleGui",
                "http", SettingsIcon.RUN, count -> 0, List.of());
        CommandPalette.Command partialElement = CommandPalette.Command.elementWithCount(
                "Thread Group", "Threads", "org.apache.jmeter.threads.gui.ThreadGroupGui",
                "tg", SettingsIcon.RUN, count -> Math.min(2, count), List.of());

        java.lang.reflect.Method runSelected = CommandPalette.class.getDeclaredMethod("runSelected");
        runSelected.setAccessible(true);

        javax.swing.SwingUtilities.invokeAndWait(() -> {
            CommandPalette palette = new CommandPalette(null, List.of(failedElement, partialElement), true,
                    CommandCenterConfig.DialogStyle.FLOATING_SHADOW,
                    CommandCenterConfig.OpenMode.EXPANDED, false, null);
            try {
                javax.swing.JList<?> list = findFirst(palette, javax.swing.JList.class);
                assertNotNull(list);
                list.setSelectedIndex(0);
                runSelected.invoke(palette);
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            } finally {
                palette.dispose();
            }
        });
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
        assertEquals(0, stats.snapshot().totalRuns(), "Rejected element insertion must not record stats");

        javax.swing.SwingUtilities.invokeAndWait(() -> {
            CommandPalette palette = new CommandPalette(null, List.of(failedElement, partialElement), true,
                    CommandCenterConfig.DialogStyle.FLOATING_SHADOW,
                    CommandCenterConfig.OpenMode.EXPANDED, false, null);
            try {
                palette.countSpinner().setValue(5);
                javax.swing.JList<?> list = findFirst(palette, javax.swing.JList.class);
                assertNotNull(list);
                list.setSelectedIndex(1);
                runSelected.invoke(palette);
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            } finally {
                palette.dispose();
            }
        });
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
        assertEquals(1, stats.snapshot().totalRuns());
        assertEquals(2, stats.snapshot().totalUnits(), "Only actually inserted elements should be credited");
    }

    @Test
    void statsPillIsReachableByKeyboardFromElementSelection() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        CommandCenterStats.shared().record(CommandCenterStats.Category.ELEMENTS, 3, 1000L);
        assertFalse(CommandCenterStats.shared().snapshot().footerBadgeText().isEmpty());

        CommandPalette.Command http = CommandPalette.Command.element(
                "HTTP Request", "Sampler", "org.apache.jmeter.protocol.http.control.gui.HttpTestSampleGui",
                "http", SettingsIcon.RUN, c -> { });

        javax.swing.SwingUtilities.invokeAndWait(() -> {
            CommandPalette palette = new CommandPalette(null, List.of(http), true,
                    CommandCenterConfig.DialogStyle.FLOATING_SHADOW,
                    CommandCenterConfig.OpenMode.EXPANDED, false, null);
            try {
                assertNotNull(palette.statsPill(), "Stats pill should be present when >=5s saved");
                assertTrue(palette.statsPill().isFocusable());
                palette.setVisible(true);

                // Shift+Tab from search -> quantity editor
                palette.searchField().dispatchEvent(new KeyEvent(
                        palette.searchField(), KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                        InputEvent.SHIFT_DOWN_MASK, KeyEvent.VK_TAB, KeyEvent.CHAR_UNDEFINED));

                // Shift+Tab from quantity editor -> statsPill
                javax.swing.JFormattedTextField qtyField =
                        ((javax.swing.JSpinner.DefaultEditor) palette.countSpinner().getEditor()).getTextField();
                KeyEvent toPill = new KeyEvent(
                        qtyField, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                        InputEvent.SHIFT_DOWN_MASK, KeyEvent.VK_TAB, KeyEvent.CHAR_UNDEFINED);
                qtyField.dispatchEvent(toPill);
                assertTrue(toPill.isConsumed(), "Shift+Tab from quantity editor should advance to stats pill");

                // Tab from statsPill -> returns to search
                KeyEvent backToSearch = new KeyEvent(
                        palette.statsPill(), KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                        0, KeyEvent.VK_TAB, KeyEvent.CHAR_UNDEFINED);
                palette.statsPill().dispatchEvent(backToSearch);
                assertTrue(backToSearch.isConsumed(), "Tab from stats pill should return to search");
            } finally {
                palette.dispose();
            }
        });
    }

    private static void assertCommandCenterSettingsRowsFit(CommandCenterSettingsDialog dialog) {
        dialog.validate();
        javax.swing.JPanel form = findGridBagForm(dialog.getContentPane());
        assertNotNull(form, "Customize dialog form should use the bounded row layout");
        int rows = 0;
        for (java.awt.Component component : form.getComponents()) {
            if (!(component instanceof javax.swing.JPanel)) {
                continue;
            }
            rows++;
            assertEquals(component.getPreferredSize().height, component.getHeight(),
                    "Customize rows must not be vertically compressed");
        }
        assertEquals(6, rows, "Customize dialog should lay out all six preference rows");
        assertTrue(dialog.getHeight() >= dialog.getPreferredSize().height,
                "Dialog height should include the wrapped row heights");
    }

    private static javax.swing.JPanel findGridBagForm(java.awt.Container root) {
        for (java.awt.Component comp : root.getComponents()) {
            if (comp instanceof javax.swing.JPanel panel
                    && panel.getLayout() instanceof java.awt.GridBagLayout) {
                return panel;
            }
            if (comp instanceof java.awt.Container nested) {
                javax.swing.JPanel found = findGridBagForm(nested);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static <T> T findFirst(java.awt.Container root, Class<T> type) {
        for (java.awt.Component comp : root.getComponents()) {
            if (type.isInstance(comp)) {
                return type.cast(comp);
            }
            if (comp instanceof java.awt.Container nested) {
                T found = findFirst(nested, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
