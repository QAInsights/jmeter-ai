package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import javax.swing.JCheckBoxMenuItem;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryConfig;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.utils.UserPropertiesWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Opens the one Settings dialog, optionally pre-selected at a section, so feature windows and the
 * command palette can deep-link into it. Rows are rebuilt for every new dialog, because a Swing
 * control cannot live in two windows at once.
 */
public final class SettingsLauncher {

    private static final Logger log = LoggerFactory.getLogger(SettingsLauncher.class);

    private static SettingsDialog current;
    /** The chat panel, if any, that the open dialog was built for. */
    private static Component currentParent;

    private SettingsLauncher() {
    }

    /** Opens Settings with no chat-panel context; rows that need the chat are left out. */
    public static void open(Window owner, SettingsDialog.Section section) {
        open(owner, null, section);
    }

    /**
     * Opens Settings. {@code dialogParent} is the chat panel when there is one, so its rows can act
     * on it; {@code section} pre-selects a section, or null for the first.
     */
    public static void open(Window owner, Component dialogParent, SettingsDialog.Section section) {
        if (current != null && current.isShowing() && currentParent == dialogParent) {
            current.toFront();
            if (section != null) {
                current.selectSection(section);
            }
            return;
        }
        if (current != null) {
            SettingsDialog previous = current;
            current = null;
            currentParent = null;
            previous.dispose();
        }
        Component parent = dialogParent;
        SettingsDialog opened = new SettingsDialog(owner, dialog -> rows(parent, dialog));
        opened.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent event) {
                if (current == opened) {
                    current = null;
                    currentParent = null;
                }
            }
        });
        current = opened;
        currentParent = dialogParent;
        if (section != null) {
            opened.selectSection(section);
        }
        opened.setVisible(true);
    }

    /** Runs {@code action} when the open Settings dialog closes. */
    static void whenClosed(Runnable action) {
        SettingsDialog dialog = current;
        if (dialog == null || action == null) {
            return;
        }
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent event) {
                action.run();
            }
        });
    }

    /** The full row set; {@code dialog} hosts save-failure notices. */
    private static List<SettingsDialog.Setting> rows(Component dialogParent, Component dialog) {
        Path propertiesPath = UserPropertiesWriter.resolve();
        List<SettingsDialog.Setting> rows = new ArrayList<>(SettingsDialog.fromMenu(
                PreferencesMenuBuilder.build(dialogParent, dialog, propertiesPath),
                telemetryToggleItem(dialog)));

        int topIndex = 0;
        var desktop = org.qainsights.jmeter.ai.gui.desktop.EnhancedUi.current();
        if (desktop != null) {
            rows.add(topIndex++, new SettingsDialog.Setting(SettingsDialog.Section.INTERFACE, "Enhanced UI",
                    "Refresh JMeter’s workspace, editors and menus.",
                    "appearance theme font zoom dark light accent density", desktop.controls()));
        }
        rows.add(topIndex, SettingsDialog.commandCenter(dialog, propertiesPath));
        rows.addAll(PetSettings.rows(dialog, propertiesPath));
        rows.add(HeaderShortcutSettings.setting(dialog, dialogParent, propertiesPath));

        if (dialogParent instanceof AiChatPanel chat) {
            rows.add(SettingsDialog.quickReplies(() -> chat.editQuickReplies((Window) dialog)));
        }
        rows.add(SettingsDialog.customInstructions(
                () -> new AgentsMdEditDialog((Window) dialog).setVisible(true)));
        rows.add(SettingsDialog.skills(() -> {
            org.qainsights.jmeter.ai.service.skills.SkillLibrary lib = dialogParent instanceof AiChatPanel chat
                    ? chat.skillLibrary()
                    : org.qainsights.jmeter.ai.service.skills.SkillLibrary.load();
            new SkillsDialog((Window) dialog, lib).setVisible(true);
        }));
        rows.addAll(AgentSettings.extraRows(dialog, propertiesPath));
        rows.addAll(ChatSettings.extraRows(dialog, propertiesPath));

        rows.addAll(CorrelationSettings.rows(dialog, propertiesPath));
        rows.addAll(CliTerminalSettings.rows(dialog, propertiesPath));
        rows.addAll(RecordingSettings.rows(dialog, propertiesPath));
        rows.addAll(ChaosSettings.rows(dialog, propertiesPath));
        rows.addAll(McpServerSettings.rows(dialog, propertiesPath));

        rows.addAll(SettingsDialog.spendLimits(dialog, propertiesPath));
        rows.addAll(PrivacySettings.extraRows(dialog, propertiesPath,
                dialogParent instanceof AiChatPanel chat ? chat::reloadProviders : null));
        return rows;
    }

    /** The telemetry toggle, shared by the Settings rows and the palette command list. */
    static JCheckBoxMenuItem telemetryToggleItem(Component noticeParent) {
        TelemetryConfig config = new TelemetryConfig();
        boolean environmentOptOut = config.isEnvironmentOptOut();
        JCheckBoxMenuItem item = new JCheckBoxMenuItem(
                "Send anonymous usage telemetry", SettingsIcon.PRIVACY, config.isEnabled());
        item.setEnabled(!environmentOptOut);
        item.setToolTipText(environmentOptOut
                ? "Disabled by DO_NOT_TRACK or FEATHER_WAND_TELEMETRY."
                : "Daily usage counts only. Never prompts, API keys or test plans.");
        item.addActionListener(e -> applyTelemetryPreference(item.isSelected(), noticeParent));
        return item;
    }

    private static void applyTelemetryPreference(boolean enabled, Component noticeParent) {
        if (!enabled) {
            Telemetry.setEnabled(false);
        }
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        values.put(TelemetryConfig.ENABLED_PROPERTY, String.valueOf(enabled));
        boolean saved = true;
        try {
            UserPropertiesWriter.apply(UserPropertiesWriter.resolve(), values);
        } catch (IOException ex) {
            UserPropertiesWriter.applyInMemory(values);
            log.warn("Could not persist telemetry preference to user.properties", ex);
            saved = false;
        }
        if (enabled) {
            Telemetry.setEnabled(true);
        }
        if (!saved) {
            DsToast.warning(noticeParent,
                    "The telemetry preference applies to this session but could not be saved to user.properties.");
        }
    }
}
