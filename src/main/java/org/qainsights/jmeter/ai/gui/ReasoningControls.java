package org.qainsights.jmeter.ai.gui;

import java.awt.FlowLayout;
import java.util.List;
import java.util.Locale;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JSeparator;

import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.service.reasoning.ReasoningCapabilities;
import org.qainsights.jmeter.ai.service.reasoning.ReasoningSettings;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.utils.AiConfig;

/** One thinking menu for the current model's optional toggle and effort choices. */
class ReasoningControls extends JPanel {

    private final ReasoningSettings settings;
    private final JCheckBoxMenuItem thinkingToggle;
    private final JComboBox<String> effortCombo;
    private final QuietButton effortButton;
    private final JSeparator divider = ComposerRow.divider(UiTokens.SPACE_3);
    private boolean compact;

    /** Guards against listener feedback while repopulating the combo. */
    private boolean updating;

    ReasoningControls(ReasoningSettings settings) {
        super(new FlowLayout(FlowLayout.LEFT, UiTokens.SPACE_1, 0));
        setOpaque(false);
        this.settings = settings;

        thinkingToggle = new JCheckBoxMenuItem("Thinking");
        thinkingToggle.setToolTipText("Let the model think step by step before answering");
        thinkingToggle.setSelected(settings.isThinkingEnabled());
        thinkingToggle.addActionListener(e -> {
            if (!updating) {
                Telemetry.record(TelemetryFeature.REASONING_SET);
                settings.userSetThinkingEnabled(thinkingToggle.isSelected());
                syncEffortButtonLabel();
            }
        });
        effortCombo = new JComboBox<>();
        effortCombo.setVisible(false);
        effortCombo.addActionListener(e -> {
            if (!updating) {
                Object selected = effortCombo.getSelectedItem();
                if (selected != null) {
                    Telemetry.record(TelemetryFeature.REASONING_SET);
                    settings.userSetEffort((String) selected);
                    syncEffortButtonLabel();
                }
            }
        });

        add(divider);
        effortButton = new ComposerMenuButton("");
        effortButton.setToolTipText("Reasoning effort: controls how deeply the model thinks");
        effortButton.getAccessibleContext().setAccessibleName("Reasoning effort");
        effortButton.addActionListener(e -> showEffortMenu());
        effortButton.setVisible(false);
        add(effortButton);
        applyTheme();

        setVisible(false);
    }

    void updateForModel(String prefixedModel) {
        boolean canToggle = ReasoningCapabilities.supportsThinkingToggle(prefixedModel);
        List<String> levels = ReasoningCapabilities.effortLevels(prefixedModel);

        updating = true;
        try {
            thinkingToggle.setVisible(canToggle);
            thinkingToggle.setSelected(effectiveToggleState(prefixedModel));

            effortCombo.removeAllItems();
            for (String level : levels) {
                effortCombo.addItem(level);
            }
            boolean hasLevels = !levels.isEmpty();
            effortCombo.setVisible(hasLevels);
            effortButton.setVisible(canToggle || hasLevels);
            if (hasLevels) {
                effortCombo.setSelectedItem(pickDefaultLevel(levels, prefixedModel));
                Object selected = effortCombo.getSelectedItem();
                if (selected != null) {
                    settings.setEffort((String) selected);
                }
            }
            syncEffortButtonLabel();
            setVisible(canToggle || hasLevels);
        } finally {
            updating = false;
        }
        revalidate();
        repaint();
    }

    private void showEffortMenu() {
        effortMenu().show(effortButton, 0, effortButton.getHeight());
    }

    JPopupMenu effortMenu() {
        JPopupMenu menu = new JPopupMenu();
        if (thinkingToggle.isVisible()) {
            menu.add(thinkingToggle);
            if (effortCombo.getItemCount() > 0) {
                menu.addSeparator();
            }
        }
        ButtonGroup group = new ButtonGroup();
        boolean toggleable = thinkingToggle.isVisible();
        Object current = toggleable && !thinkingToggle.isSelected() ? "none" : effortCombo.getSelectedItem();
        for (int i = 0; i < effortCombo.getItemCount(); i++) {
            String level = effortCombo.getItemAt(i);
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(level, level.equals(current));
            item.addActionListener(e -> {
                boolean off = toggleable && "none".equals(level);
                if (toggleable && thinkingToggle.isSelected() == off) {
                    thinkingToggle.doClick(0);
                }
                // Keep the last usable level for when Thinking is turned back on.
                if (!off) {
                    effortCombo.setSelectedItem(level);
                }
            });
            group.add(item);
            menu.add(item);
        }
        return org.qainsights.jmeter.ai.gui.ds.DsPopup.styleMenu(menu);
    }

    private void syncEffortButtonLabel() {
        Object selected = effortCombo.getSelectedItem();
        String level = selected == null ? "On" : selected.toString();
        if (thinkingToggle.isVisible() && !thinkingToggle.isSelected()) {
            level = "Off";
        }
        String label = Character.toUpperCase(level.charAt(0)) + level.substring(1);
        effortButton.setText(compact ? label : "Thinking " + label);
        effortButton.getAccessibleContext().setAccessibleName("Thinking " + label);
    }

    void setCompact(boolean compact) {
        if (this.compact != compact) {
            this.compact = compact;
            divider.setVisible(!compact);
            syncEffortButtonLabel();
        }
    }

    private boolean effectiveToggleState(String prefixedModel) {
        if (!settings.isThinkingToggled()
                && prefixedModel != null && prefixedModel.startsWith("ollama:")) {
            return "enabled".equalsIgnoreCase(
                    AiConfig.getProperty("ollama.thinking.mode", "DISABLED").trim());
        }
        return settings.isThinkingEnabled();
    }

    private String pickDefaultLevel(List<String> levels, String prefixedModel) {
        String current = effectiveEffort(prefixedModel);
        if (levels.contains(current) && !"none".equals(current)) {
            return current;
        }
        if (levels.contains(ReasoningSettings.DEFAULT_EFFORT)) {
            return ReasoningSettings.DEFAULT_EFFORT;
        }
        return levels.get(levels.size() - 1);
    }

    private String effectiveEffort(String prefixedModel) {
        if (!settings.isEffortTouched()
                && prefixedModel != null && prefixedModel.startsWith("ollama:")) {
            String level = AiConfig.getProperty("ollama.thinking.level", "medium");
            return level == null ? ReasoningSettings.DEFAULT_EFFORT
                    : level.trim().toLowerCase(Locale.ROOT);
        }
        return settings.getEffort();
    }

    void applyTheme() {
        effortButton.setIcon(BrandLogo.actionIcon("brain", UiTokens.COMPOSER_MENU_ICON, ThemeColors.secondaryText()));
        effortButton.setForeground(ThemeColors.secondaryText());
        effortButton.repaint();
        repaint();
    }

    /** The thinking checkbox (for tests). */
    JCheckBoxMenuItem getThinkingToggle() {
        return thinkingToggle;
    }

    /** The backing effort combo (for tests). */
    JComboBox<String> getEffortCombo() {
        return effortCombo;
    }

    /** The visible effort pill button (for tests). */
    QuietButton getEffortButton() {
        return effortButton;
    }
}
