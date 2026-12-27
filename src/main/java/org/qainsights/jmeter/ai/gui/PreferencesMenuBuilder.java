package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;

import javax.swing.ButtonGroup;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JRadioButtonMenuItem;

import org.qainsights.jmeter.ai.agent.AgentReviewMode;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.UserPropertiesWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.qainsights.jmeter.ai.gui.ds.DsToast;

/**
 * Builds the live "Preferences" submenu inside {@link SessionMenuButton},
 * surfacing common boolean toggles that previously required editing
 * {@code user.properties} by hand.
 */
final class PreferencesMenuBuilder {

    private static final Logger log = LoggerFactory.getLogger(PreferencesMenuBuilder.class);

    static final String STREAMING_KEY = "jmeter.ai.streaming.enabled";
    static final String SESSION_RESTORE_KEY = "jmeter.ai.session.restore";
    static final String RESPONSE_CHIME_KEY = "jmeter.ai.response.chime";

    private PreferencesMenuBuilder() {
    }

    static JMenu build(Component dialogParent) {
        return build(dialogParent, UserPropertiesWriter.resolve());
    }

    static JMenu build(Component dialogParent, Path propertiesPath) {
        return build(dialogParent, dialogParent, propertiesPath);
    }

    /**
     * {@code owner} is the chat panel the preferences act on; {@code dialogParent} is where a failed-save
     * notice shows, which differs when the items back another window such as the Settings dialog.
     */
    static JMenu build(Component owner, Component dialogParent, Path propertiesPath) {
        JMenu menu = new JMenu("Preferences");
        menu.add(toggle(dialogParent, propertiesPath,
                "Stream responses", SettingsIcon.STREAM,
                STREAMING_KEY, true,
                TelemetryFeature.PREF_STREAMING_ON, TelemetryFeature.PREF_STREAMING_OFF,
                "Show tokens as they arrive (disable behind proxies that buffer SSE streams)"));
        menu.add(defaultAgentMode(dialogParent, propertiesPath));
        menu.add(toggle(dialogParent, propertiesPath,
                "Restore last chat on open", SettingsIcon.RESTORE,
                SESSION_RESTORE_KEY, false,
                TelemetryFeature.PREF_SESSION_RESTORE_ON, TelemetryFeature.PREF_SESSION_RESTORE_OFF,
                "Automatically restore your previous chat when JMeter opens"));
        menu.add(toggle(dialogParent, propertiesPath,
                "Response chime", SettingsIcon.CHIME,
                RESPONSE_CHIME_KEY, false,
                TelemetryFeature.PREF_RESPONSE_CHIME_ON, TelemetryFeature.PREF_RESPONSE_CHIME_OFF,
                "Play a subtle chime when a response finishes"));
        JCheckBoxMenuItem nextStep = toggle(dialogParent, propertiesPath,
                "Suggest next message", SettingsIcon.SUGGEST,
                org.qainsights.jmeter.ai.service.prompts.NextStep.ENABLED_KEY, true,
                TelemetryFeature.PREF_NEXT_STEP_ON, TelemetryFeature.PREF_NEXT_STEP_OFF,
                "After a reply, offer a likely next message in the chat input (press Tab to use it)");
        nextStep.addActionListener(event -> {
            if (!nextStep.isSelected() && owner instanceof AiChatPanel panel) {
                panel.clearNextStepSuggestion();
            }
        });
        menu.add(nextStep);
        menu.add(toggle(dialogParent, propertiesPath,
                "Reduce motion", SettingsIcon.MOTION,
                MotionPreference.REDUCE_MOTION_KEY, false,
                TelemetryFeature.PREF_REDUCE_MOTION_ON, TelemetryFeature.PREF_REDUCE_MOTION_OFF,
                "Replace rotating borders and tree glow animations with static indicators"));
        menu.add(messageDelivery(owner, dialogParent, propertiesPath));
        return menu;
    }

    private static JMenu messageDelivery(Component owner, Component dialogParent, Path propertiesPath) {
        JMenu menu = new JMenu("Message delivery");
        menu.setIcon(SettingsIcon.SEND);
        menu.setToolTipText("What happens to a message you send while a response is still running");
        ButtonGroup group = new ButtonGroup();
        for (MessageDelivery mode : MessageDelivery.values()) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(mode.label);
            item.setActionCommand(mode.value);
            group.add(item);
            menu.add(item);
            item.setSelected(mode == MessageDelivery.configured());
            item.addActionListener(event -> {
                MessageDelivery previous = MessageDelivery.configured();
                try {
                    LinkedHashMap<String, String> settings = new LinkedHashMap<>();
                    settings.put(MessageDelivery.KEY, mode.value);
                    UserPropertiesWriter.apply(propertiesPath, settings);
                    if (owner instanceof AiChatPanel panel) {
                        panel.refreshDeliveryPreference();
                    }
                } catch (IOException error) {
                    org.apache.jmeter.util.JMeterUtils.setProperty(MessageDelivery.KEY, previous.value);
                    group.getElements().asIterator().forEachRemaining(button -> {
                        if (previous.value.equals(button.getActionCommand())) {
                            button.setSelected(true);
                        }
                    });
                    log.warn("Could not update preference {}", MessageDelivery.KEY, error);
                    DsToast.error(dialogParent,
                            "Could not save preference to user.properties:\n" + error.getMessage());
                }
            });
        }
        return menu;
    }

    private static JMenu defaultAgentMode(Component dialogParent, Path propertiesPath) {
        JMenu menu = new JMenu("Default agent mode");
        menu.setIcon(SettingsIcon.AGENT);
        menu.setToolTipText("How agent edits to the test plan are applied in new chats");
        ButtonGroup group = new ButtonGroup();
        for (AgentReviewMode mode : AgentReviewMode.values()) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(mode.label());
            item.setActionCommand(mode.value());
            item.setToolTipText(mode.description());
            group.add(item);
            menu.add(item);
            item.setSelected(mode == AgentReviewMode.configured());
            item.addActionListener(e -> {
                AgentReviewMode previous = AgentReviewMode.configured();
                LinkedHashMap<String, String> settings = new LinkedHashMap<>();
                settings.put(AgentReviewMode.KEY, mode.value());
                try {
                    UserPropertiesWriter.apply(propertiesPath, settings);
                    if (mode != previous) {
                        Telemetry.record(switch (mode) {
                            case REVIEW -> TelemetryFeature.REVIEW_MODE_DEFAULT_REVIEW;
                            case AUTO_EDITS -> TelemetryFeature.REVIEW_MODE_DEFAULT_AUTO_EDITS;
                            case FULL_AUTO -> TelemetryFeature.REVIEW_MODE_DEFAULT_FULL_AUTO;
                        });
                    }
                } catch (IOException ex) {
                    group.getElements().asIterator().forEachRemaining(button -> {
                        if (previous.value().equals(button.getActionCommand())) {
                            button.setSelected(true);
                        }
                    });
                    log.warn("Could not update preference {}", AgentReviewMode.KEY, ex);
                    DsToast.error(dialogParent,
                            "Could not save preference to user.properties:\n" + ex.getMessage());
                }
            });
        }
        return menu;
    }

    private static JCheckBoxMenuItem toggle(
            Component dialogParent, Path propertiesPath,
            String label, SettingsIcon icon, String propertyKey, boolean defaultValue,
            TelemetryFeature enabledCounter, TelemetryFeature disabledCounter, String tooltip) {
        boolean current = Boolean.parseBoolean(
                AiConfig.getProperty(propertyKey, Boolean.toString(defaultValue)));
        JCheckBoxMenuItem item = new JCheckBoxMenuItem(label, icon, current);
        item.setToolTipText(tooltip);
        item.addActionListener(e -> {
            boolean enabled = item.isSelected();
            LinkedHashMap<String, String> settings = new LinkedHashMap<>();
            settings.put(propertyKey, Boolean.toString(enabled));
            try {
                UserPropertiesWriter.apply(propertiesPath, settings);
                Telemetry.record(enabled ? enabledCounter : disabledCounter);
            } catch (IOException ex) {
                item.setSelected(!enabled);
                log.warn("Could not update preference {}", propertyKey, ex);
                DsToast.error(dialogParent,
                        "Could not save preference to user.properties:\n" + ex.getMessage());
            }
        });
        return item;
    }
}
