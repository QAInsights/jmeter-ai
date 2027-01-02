package org.qainsights.jmeter.ai.gui;

import java.awt.Dimension;
import java.awt.Rectangle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;

import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;

import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.claudecode.ClaudeCodeCliProvider;
import org.qainsights.jmeter.ai.codex.CodexCliProvider;
import org.qainsights.jmeter.ai.service.ProviderSetupOption;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Wave6SettingsUiTest {

    @TempDir
    Path tempDir;

    @Test
    void settingsDialogSizeScalesAndClampsToUsableBounds() {
        Dimension scaled = SettingsDialog.sizeFor(1.5f, new Rectangle(0, 0, 1_600, 1_100));
        assertEquals(new Dimension(1_170, 840), scaled);
        assertEquals(new Dimension(1_170, 840), SettingsDialog.sizeFor(1.5f, null));
        assertEquals(new Dimension(700, 800),
                SettingsDialog.sizeFor(1.5f, new Rectangle(0, 0, 700, 800)));
    }

    @Test
    void gatewaySectionSupportsOpenAiAndAnthropicOnly() {
        assertTrue(GatewayEndpointSection.supports(ProviderSetupOption.OPENAI));
        assertTrue(GatewayEndpointSection.supports(ProviderSetupOption.ANTHROPIC));
        assertFalse(GatewayEndpointSection.supports(ProviderSetupOption.GEMINI));
        assertFalse(GatewayEndpointSection.supports(ProviderSetupOption.OLLAMA));
    }

    private static void removeJMeterProp(String key) {
        if (JMeterUtils.getJMeterProperties() != null) {
            JMeterUtils.getJMeterProperties().remove(key);
        }
    }

    private static String useUserProperties(Path props) {
        java.util.Properties liveProperties = JMeterUtils.getJMeterProperties();
        String original = liveProperties.getProperty("user.properties");
        liveProperties.setProperty("user.properties", props.toString());
        return original;
    }

    private static void restoreUserProperties(String original) {
        java.util.Properties liveProperties = JMeterUtils.getJMeterProperties();
        if (original == null) {
            liveProperties.remove("user.properties");
        } else {
            liveProperties.setProperty("user.properties", original);
        }
    }

    @Test
    void gatewaySectionCollapsedByDefaultWhenUnconfigured() {
        removeJMeterProp("openai.base.url");
        removeJMeterProp("openai.extra.headers");
        removeJMeterProp("openai.models");

        GatewayEndpointSection section = new GatewayEndpointSection(ProviderSetupOption.OPENAI, () -> { });
        assertFalse(section.isExpanded());
        assertFalse(section.hasGatewayCredentials());

        LinkedHashMap<String, String> settings = new LinkedHashMap<>();
        section.collectSettings(settings);
        assertTrue(settings.isEmpty());
    }

    @Test
    void cliSubscriptionPaneCollectsCodexAndClaudeCodeSettings() {
        assertTrue(CliSubscriptionSetupPane.supports(ProviderSetupOption.CODEX));
        assertTrue(CliSubscriptionSetupPane.supports(ProviderSetupOption.CLAUDE_CODE));
        assertFalse(CliSubscriptionSetupPane.supports(ProviderSetupOption.OPENCODE));

        CliSubscriptionSetupPane codexPane = new CliSubscriptionSetupPane(ProviderSetupOption.CODEX);
        LinkedHashMap<String, String> codexSettings = new LinkedHashMap<>();
        codexPane.collectSettings(codexSettings);
        assertEquals("true", codexSettings.get(CodexCliProvider.ENABLED_KEY));

        CliSubscriptionSetupPane claudePane = new CliSubscriptionSetupPane(ProviderSetupOption.CLAUDE_CODE);
        LinkedHashMap<String, String> claudeSettings = new LinkedHashMap<>();
        claudePane.collectSettings(claudeSettings);
        assertEquals("true", claudeSettings.get(ClaudeCodeCliProvider.ENABLED_KEY));
    }

    @Test
    void preferencesSubmenuPersistsToggleToPropertiesFile() throws Exception {
        Path props = tempDir.resolve("user.properties");
        Files.writeString(props, "");
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties(props.toString());
        }
        removeJMeterProp(PreferencesMenuBuilder.RESPONSE_CHIME_KEY);
        removeJMeterProp(MotionPreference.REDUCE_MOTION_KEY);

        JMenu menu = PreferencesMenuBuilder.build(null, props);
        assertEquals(9, menu.getItemCount());

        JCheckBoxMenuItem chime = (JCheckBoxMenuItem) menu.getItem(4);
        assertEquals("Response chime", chime.getText());
        assertFalse(chime.isSelected());

        chime.doClick();
        assertTrue(chime.isSelected());
        assertTrue(Files.readString(props).contains("jmeter.ai.response.chime=true"));

        JCheckBoxMenuItem reduceMotion = (JCheckBoxMenuItem) menu.getItem(7);
        assertEquals("Reduce motion", reduceMotion.getText());
        assertFalse(reduceMotion.isSelected());

        reduceMotion.doClick();
        assertTrue(reduceMotion.isSelected());
        assertTrue(Files.readString(props).contains("jmeter.ai.ui.reduce_motion=true"));
        assertTrue(MotionPreference.isReduceMotionEnabled());
        removeJMeterProp(MotionPreference.REDUCE_MOTION_KEY);
    }

    @Test
    void messageDeliveryDefaultsToQueueAndPersistsWait() throws Exception {
        Path props = tempDir.resolve("user.properties");
        Files.writeString(props, "");
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties(props.toString());
        }
        removeJMeterProp(MessageDelivery.KEY);
        try {
            JMenu delivery = (JMenu) PreferencesMenuBuilder.build(null, props).getItem(8);
            assertEquals("Message delivery", delivery.getText());
            assertTrue(delivery.getItem(0).isSelected());
            delivery.getItem(1).doClick(0);
            assertEquals(MessageDelivery.WAIT, MessageDelivery.configured());
            assertTrue(Files.readString(props).contains("jmeter.ai.message.delivery=wait"));
            assertEquals("Send immediately", delivery.getItem(2).getText());
            delivery.getItem(2).doClick(0);
            assertEquals(MessageDelivery.IMMEDIATE, MessageDelivery.configured());
            assertTrue(Files.readString(props).contains("jmeter.ai.message.delivery=immediate"));
        } finally {
            removeJMeterProp(MessageDelivery.KEY);
        }
    }

    @Test
    void settingsDialogSavesThroughTheSameItemsAndFiltersBySearch() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        Path props = tempDir.resolve("user.properties");
        Files.writeString(props, "");
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties(props.toString());
        }
        removeJMeterProp(PreferencesMenuBuilder.RESPONSE_CHIME_KEY);
        removeJMeterProp(MessageDelivery.KEY);
        String originalUserProperties = useUserProperties(props);
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                java.util.List<SettingsDialog.Setting> settings =
                        SettingsDialog.fromMenu(PreferencesMenuBuilder.build(null, props), null);
                assertEquals(java.util.List.of("Stream responses", "Default agent mode", "Suggest next message",
                                "Restore last chat on open", "Response chime", "Chime sound",
                                "Open Feather Wand in", "Reduce motion",
                                "Message delivery"),
                        settings.stream().map(SettingsDialog.Setting::title).toList());
                settings.forEach(setting -> assertTrue(setting.description().endsWith("."), setting.title()));

                javax.swing.JCheckBox chime = (javax.swing.JCheckBox) settings.get(4).control();
                assertFalse(chime.isSelected());
                chime.doClick(0);
                assertTrue(chime.isSelected());

                @SuppressWarnings("unchecked")
                javax.swing.JComboBox<javax.swing.JMenuItem> delivery = (javax.swing.JComboBox<javax.swing.JMenuItem>)
                        ((org.qainsights.jmeter.ai.gui.ds.DsField) settings.get(8).control()).control();
                assertEquals("Queue messages", delivery.getItemAt(delivery.getSelectedIndex()).getText());
                delivery.setSelectedIndex(1);
                assertEquals(MessageDelivery.WAIT, MessageDelivery.configured());

                java.awt.Component[] noticeParent = new java.awt.Component[1];
                SettingsDialog dialog = new SettingsDialog(null, parent -> {
                    noticeParent[0] = parent;
                    return settings;
                });
                try {
                    assertSame(dialog, noticeParent[0], "save notices must show on the dialog, not behind it");
                    dialog.sectionList().setSelectedValue(SettingsDialog.Section.CHAT, false);
                    dialog.setSize(560, 320);
                    dialog.validate();
                    java.awt.Container row = chime.getParent().getParent();
                    var words = (java.awt.Container) row.getComponent(0);
                    var description = (javax.swing.JTextArea) words.getComponent(1);
                    javax.swing.SwingUtilities.updateComponentTreeUI(row);
                    assertTrue(description.getBorder() instanceof javax.swing.border.EmptyBorder);
                    assertFalse(description.isOpaque());
                    dialog.validate();
                    javax.swing.JViewport viewport = (javax.swing.JViewport)
                            javax.swing.SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, row);
                    assertEquals(viewport.getWidth(), viewport.getView().getWidth(),
                            "rows must not grow wider than the viewport");
                    assertTrue(javax.swing.SwingUtilities.convertRectangle(chime.getParent(), chime.getBounds(),
                            viewport).getMaxX() <= viewport.getWidth(), "the control stays inside the viewport");
                    assertEquals(6, dialog.visibleTitles().size());
                    dialog.searchField().setText("chime");
                    assertEquals(java.util.List.of("Response chime", "Chime sound"), dialog.visibleTitles());
                    dialog.searchField().setText("ramp-up");
                    assertEquals(java.util.List.of("Chime sound"), dialog.visibleTitles());
                    dialog.searchField().setText("send immediately");
                    assertEquals(java.util.List.of("Message delivery"), dialog.visibleTitles());
                    dialog.searchField().setText("no such setting");
                    assertTrue(dialog.visibleTitles().isEmpty());
                    assertTrue(dialog.isEmptyStateVisible());
                } finally {
                    dialog.dispose();
                }
            });
            String saved = Files.readString(props);
            assertTrue(saved.contains("jmeter.ai.response.chime=true"));
            assertTrue(saved.contains("jmeter.ai.message.delivery=wait"));
        } finally {
            restoreUserProperties(originalUserProperties);
            removeJMeterProp(PreferencesMenuBuilder.RESPONSE_CHIME_KEY);
            removeJMeterProp(MessageDelivery.KEY);
        }
    }

    @Test
    void sectionsShowOneAtATimeAndSearchLooksAcrossThem() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        Path props = tempDir.resolve("user.properties");
        Files.writeString(props, "");
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties(props.toString());
        }
        String originalUserProperties = useUserProperties(props);
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                JCheckBoxMenuItem telemetry = new JCheckBoxMenuItem("Send anonymous usage telemetry", true);
                telemetry.setToolTipText("Daily usage counts only.");
                java.util.List<SettingsDialog.Setting> settings = new java.util.ArrayList<>(
                        SettingsDialog.fromMenu(PreferencesMenuBuilder.build(null, props), telemetry));
                settings.addAll(SettingsDialog.spendLimits(null, props));
                SettingsDialog dialog = new SettingsDialog(null, settings);
                try {
                    var sections = dialog.sectionList();
                    long expected = settings.stream().map(SettingsDialog.Setting::section).distinct().count();
                    assertEquals(expected, sections.getModel().getSize());
                    assertEquals(SettingsDialog.Section.INTERFACE, sections.getSelectedValue());
                    assertEquals(java.util.List.of("Open Feather Wand in", "Reduce motion"), dialog.visibleTitles());
                    assertTrue(dialog.getHeight() <= 700 * org.qainsights.jmeter.ai.gui.theme.UiTokens.zoom(),
                            "the dialog grows only as far as its text needs");
                    for (int i = 0; i < sections.getModel().getSize(); i++) {
                        SettingsDialog.Section section = sections.getModel().getElementAt(i);
                        sections.setSelectedValue(section, false);
                        dialog.validate();
                        assertFalse(dialog.needsScrolling(), section + " fits without a scroll bar");
                    }
                    assertEquals(java.util.List.of("Send anonymous usage telemetry"), dialog.visibleTitles());

                    dialog.searchField().setText("per day");
                    assertEquals(java.util.List.of("Per day"), dialog.visibleTitles());
                    assertTrue(sections.isSelectionEmpty(), "no section is current while searching");
                    dialog.searchField().setText("");
                    assertEquals(SettingsDialog.Section.PRIVACY, sections.getSelectedValue());

                    dialog.searchField().setText(" chime");
                    dialog.searchField().select(1, 6);
                    dialog.searchField().replaceSelection("");
                    assertEquals(SettingsDialog.Section.PRIVACY, sections.getSelectedValue());
                    assertEquals(java.util.List.of("Send anonymous usage telemetry"), dialog.visibleTitles());

                    dialog.searchField().setText("chime");
                    sections.setSelectedValue(SettingsDialog.Section.SPEND, false);
                    assertEquals("", dialog.searchField().getText(), "choosing a section ends the search");
                    assertEquals(java.util.List.of("Per conversation", "Per day", "Per month"), dialog.visibleTitles());
                } finally {
                    dialog.dispose();
                }
            });
        } finally {
            restoreUserProperties(originalUserProperties);
        }
    }

    @Test
    void keepsTheDialogInsideTheUsableScreenArea() {
        java.awt.Rectangle usable = new java.awt.Rectangle(0, 0, 1600, 960);

        assertEquals(new java.awt.Point(100, 260), SettingsDialog.locationWithin(
                new java.awt.Rectangle(100, 300, 520, 700), usable));
        assertEquals(new java.awt.Point(0, 0), SettingsDialog.locationWithin(
                new java.awt.Rectangle(-40, -10, 520, 620), usable));
        assertEquals(new java.awt.Point(100, 100), SettingsDialog.locationWithin(
                new java.awt.Rectangle(100, 100, 520, 620), usable));
    }
}
