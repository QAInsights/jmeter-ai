package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;

import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JOptionPane;

import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.UserPropertiesWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Builds the live "Preferences" submenu inside {@link SessionMenuButton},
 * surfacing common boolean toggles that previously required editing
 * {@code user.properties} by hand.
 */
final class PreferencesMenuBuilder {

    private static final Logger log = LoggerFactory.getLogger(PreferencesMenuBuilder.class);

    static final String STREAMING_KEY = "jmeter.ai.streaming.enabled";
    static final String CONFIRM_DESTRUCTIVE_KEY = "jmeter.ai.agent.confirm.destructive";
    static final String SESSION_RESTORE_KEY = "jmeter.ai.session.restore";
    static final String RESPONSE_CHIME_KEY = "jmeter.ai.response.chime";

    private PreferencesMenuBuilder() {
    }

    static JMenu build(Component dialogParent) {
        return build(dialogParent, UserPropertiesWriter.resolve());
    }

    static JMenu build(Component dialogParent, Path propertiesPath) {
        JMenu menu = new JMenu("Preferences");
        menu.add(toggle(dialogParent, propertiesPath,
                "Stream responses",
                STREAMING_KEY, true,
                "Show tokens as they arrive (disable behind proxies that buffer SSE streams)"));
        menu.add(toggle(dialogParent, propertiesPath,
                "Confirm destructive agent actions",
                CONFIRM_DESTRUCTIVE_KEY, true,
                "Ask before Agent Mode deletes, moves, opens plans, or applies correlations"));
        menu.add(toggle(dialogParent, propertiesPath,
                "Restore last chat on open",
                SESSION_RESTORE_KEY, false,
                "Automatically restore your previous chat when JMeter opens"));
        menu.add(toggle(dialogParent, propertiesPath,
                "Response chime",
                RESPONSE_CHIME_KEY, false,
                "Play a subtle chime when a response finishes"));
        menu.add(toggle(dialogParent, propertiesPath,
                "Reduce motion",
                MotionPreference.REDUCE_MOTION_KEY, false,
                "Replace rotating borders and tree glow animations with static indicators"));
        return menu;
    }

    private static JCheckBoxMenuItem toggle(
            Component dialogParent, Path propertiesPath,
            String label, String propertyKey, boolean defaultValue, String tooltip) {
        boolean current = Boolean.parseBoolean(
                AiConfig.getProperty(propertyKey, Boolean.toString(defaultValue)));
        JCheckBoxMenuItem item = new JCheckBoxMenuItem(label, current);
        item.setToolTipText(tooltip);
        item.addActionListener(e -> {
            boolean enabled = item.isSelected();
            LinkedHashMap<String, String> settings = new LinkedHashMap<>();
            settings.put(propertyKey, Boolean.toString(enabled));
            try {
                UserPropertiesWriter.apply(propertiesPath, settings);
            } catch (IOException ex) {
                item.setSelected(!enabled);
                log.warn("Could not update preference {}", propertyKey, ex);
                JOptionPane.showMessageDialog(dialogParent,
                        "Could not save preference to user.properties:\n" + ex.getMessage(),
                        "Preferences", JOptionPane.ERROR_MESSAGE);
            }
        });
        return item;
    }
}
