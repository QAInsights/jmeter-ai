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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class CommandCenterTest {

    @TempDir
    Path tempDir;

    @AfterEach
    void cleanupProps() {
        if (JMeterUtils.getJMeterProperties() != null) {
            JMeterUtils.getJMeterProperties().remove(CommandCenterConfig.ENABLED_KEY);
            JMeterUtils.getJMeterProperties().remove(CommandCenterConfig.STYLE_KEY);
            JMeterUtils.getJMeterProperties().remove(CommandCenterConfig.SHORTCUT_KEY);
            JMeterUtils.getJMeterProperties().remove(CommandCenterConfig.ALIASES_KEY);
            JMeterUtils.getJMeterProperties().remove("superkey.dialog.style");
        }
    }

    @Test
    void defaultsToEnabledAndFloatingShadowStyle() {
        assertTrue(CommandCenterConfig.isEnabled());
        assertTrue(CommandCenterConfig.isToolbarButtonEnabled());
        assertEquals(CommandCenterConfig.DialogStyle.FLOATING_SHADOW, CommandCenterConfig.dialogStyle());
        assertFalse(CommandCenterConfig.isStandaloneSuperKeyPresent());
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

        KeyStroke comma = CommandCenterConfig.parseShortcut("ctrl+,", false);
        assertNotNull(comma);
        assertEquals(KeyEvent.VK_COMMA, comma.getKeyCode());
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
    void settingsRowPersistsEnableToggleAndStyleChoice() throws Exception {
        Path props = tempDir.resolve("user.properties");
        Files.writeString(props, "");
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties(props.toString());
        }

        SettingsDialog.Setting row = SettingsDialog.commandCenter(null, props);
        assertEquals("Command center (Super Key)", row.title());
        assertTrue(row.matches("superkey"));
        assertTrue(row.matches("pill"));

        JPanel controls = (JPanel) row.control();
        JCheckBox checkbox = findFirst(controls, JCheckBox.class);
        JComboBox<?> combo = findFirst(controls, JComboBox.class);
        assertNotNull(checkbox);
        assertNotNull(combo);
        assertTrue(checkbox.isSelected());

        combo.setSelectedItem(CommandCenterConfig.DialogStyle.PILL);
        assertTrue(Files.readString(props).contains("jmeter.ai.commandcenter.style=pill"));

        checkbox.doClick();
        assertFalse(checkbox.isSelected());
        assertFalse(combo.isEnabled());
        assertTrue(Files.readString(props).contains("jmeter.ai.commandcenter.enabled=false"));
    }

    @Test
    void humanizesActionNamesCleanly() {
        assertEquals("Start", JMeterCatalogProvider.humanizeActionCommand("start"));
        assertEquals("Clear All", JMeterCatalogProvider.humanizeActionCommand("action.clear_all"));
        assertEquals("Zoom In", JMeterCatalogProvider.humanizeActionCommand("zoom_in"));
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
