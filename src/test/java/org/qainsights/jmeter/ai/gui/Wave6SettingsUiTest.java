package org.qainsights.jmeter.ai.gui;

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
import static org.junit.jupiter.api.Assertions.assertTrue;

class Wave6SettingsUiTest {

    @TempDir
    Path tempDir;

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
        assertEquals(6, menu.getItemCount());

        JCheckBoxMenuItem chime = (JCheckBoxMenuItem) menu.getItem(3);
        assertEquals("Response chime", chime.getText());
        assertFalse(chime.isSelected());

        chime.doClick();
        assertTrue(chime.isSelected());
        assertTrue(Files.readString(props).contains("jmeter.ai.response.chime=true"));

        JCheckBoxMenuItem reduceMotion = (JCheckBoxMenuItem) menu.getItem(4);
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
            JMenu delivery = (JMenu) PreferencesMenuBuilder.build(null, props).getItem(5);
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
}
