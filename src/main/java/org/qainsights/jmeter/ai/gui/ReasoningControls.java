package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Insets;
import java.util.List;
import java.util.Locale;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.Icon;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.SwingConstants;

import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.service.reasoning.ReasoningCapabilities;
import org.qainsights.jmeter.ai.service.reasoning.ReasoningSettings;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.utils.AiConfig;

/**
 * Thinking/effort controls next to the model selector: a "Thinking" toggle
 * (for toggleable models) plus a quiet pill button ("Thinking: max" or
 * "Effort: medium") backed by a hidden {@link JComboBox} model.
 */
class ReasoningControls extends JPanel {

    private final ReasoningSettings settings;
    private final JCheckBox thinkingToggle;
    private final JComboBox<String> effortCombo;
    private final QuietButton effortButton;
    private final Component toggleGap;

    /** Guards against listener feedback while repopulating the combo. */
    private boolean updating;

    ReasoningControls(ReasoningSettings settings) {
        setLayout(new BoxLayout(this, BoxLayout.X_AXIS));
        setOpaque(false);
        this.settings = settings;

        thinkingToggle = new DsCheckBox("Thinking");
        thinkingToggle.setMargin(new Insets(0, 1, 0, 1));
        thinkingToggle.setAlignmentY(Component.CENTER_ALIGNMENT);
        thinkingToggle.setFont(UiTokens.caption(thinkingToggle.getFont()));
        thinkingToggle.setForeground(ThemeColors.foreground());
        thinkingToggle.setToolTipText("Let the model think step by step before answering");
        thinkingToggle.setSelected(settings.isThinkingEnabled());
        thinkingToggle.addActionListener(e -> {
            if (!updating) {
                Telemetry.record(TelemetryFeature.REASONING_SET);
                settings.userSetThinkingEnabled(thinkingToggle.isSelected());
                syncEffortEnabled();
            }
        });
        add(thinkingToggle);
        toggleGap = Box.createHorizontalStrut(UiTokens.REASONING_CONTROL_GAP);
        add(toggleGap);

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

        effortButton = new QuietButton("Thinking: medium", QuietButton.Kind.OUTLINED) {
            @Override
            public Dimension getPreferredSize() {
                Dimension size = super.getPreferredSize();
                // JMeter can change the button font while the same model stays selected.
                size.width = Math.max(size.width, widestEffortWidth(this));
                return size;
            }

            @Override
            public Dimension getMaximumSize() {
                // BoxLayout otherwise caps the button at the current label's natural width.
                return getPreferredSize();
            }
        }.compact();
        effortButton.setIcon(ChevronIcons.down(9));
        effortButton.setHorizontalTextPosition(SwingConstants.LEFT);
        effortButton.setIconTextGap(UiTokens.SPACE_1);
        effortButton.setAlignmentY(Component.CENTER_ALIGNMENT);
        effortButton.setToolTipText("Reasoning effort — controls how deeply the model thinks");
        effortButton.getAccessibleContext().setAccessibleName("Reasoning effort");
        effortButton.addActionListener(e -> showEffortMenu());
        effortButton.setVisible(false);
        add(effortButton);

        setVisible(false);
    }

    void updateForModel(String prefixedModel) {
        boolean canToggle = ReasoningCapabilities.supportsThinkingToggle(prefixedModel);
        List<String> levels = ReasoningCapabilities.effortLevels(prefixedModel);

        updating = true;
        try {
            thinkingToggle.setVisible(canToggle);
            thinkingToggle.setSelected(effectiveToggleState(prefixedModel));
            toggleGap.setVisible(canToggle && !levels.isEmpty());

            effortCombo.removeAllItems();
            for (String level : levels) {
                effortCombo.addItem(level);
            }
            boolean hasLevels = !levels.isEmpty();
            effortCombo.setVisible(hasLevels);
            effortButton.setVisible(hasLevels);
            if (hasLevels) {
                effortCombo.setSelectedItem(pickDefaultLevel(levels, prefixedModel));
                Object selected = effortCombo.getSelectedItem();
                if (selected != null) {
                    settings.setEffort((String) selected);
                }
            }
            syncEffortButtonLabel();
            setVisible(canToggle || hasLevels);
            syncEffortEnabled();
        } finally {
            updating = false;
        }
        revalidate();
        repaint();
    }

    private void showEffortMenu() {
        if (!effortButton.isEnabled() || effortCombo.getItemCount() == 0) {
            return;
        }
        JPopupMenu menu = new JPopupMenu();
        ButtonGroup group = new ButtonGroup();
        Object current = effortCombo.getSelectedItem();
        for (int i = 0; i < effortCombo.getItemCount(); i++) {
            String level = effortCombo.getItemAt(i);
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(level, level.equals(current));
            item.addActionListener(e -> effortCombo.setSelectedItem(level));
            group.add(item);
            menu.add(item);
        }
        org.qainsights.jmeter.ai.gui.ds.DsPopup.styleMenu(menu);
        menu.show(effortButton, 0, effortButton.getHeight());
    }

    private void syncEffortButtonLabel() {
        Object selected = effortCombo.getSelectedItem();
        String value = selected == null ? ReasoningSettings.DEFAULT_EFFORT : selected.toString();
        effortButton.setText(effortLabel(value));
        effortButton.getAccessibleContext().setAccessibleName(effortButton.getText());
    }

    private String effortLabel(String level) {
        return (thinkingToggle.isVisible() ? "Effort: " : "Thinking: ") + level;
    }

    private int widestEffortWidth(QuietButton button) {
        FontMetrics metrics = button.getFontMetrics(button.getFont());
        int textWidth = 0;
        for (int i = 0; i < effortCombo.getItemCount(); i++) {
            textWidth = Math.max(textWidth, metrics.stringWidth(effortLabel(effortCombo.getItemAt(i))));
        }
        Icon icon = button.getIcon();
        Insets insets = button.getInsets();
        int iconWidth = icon == null ? 0 : icon.getIconWidth() + button.getIconTextGap();
        return Math.max(UiTokens.EFFORT_MIN_WIDTH,
                textWidth + iconWidth + insets.left + insets.right);
    }

    private void syncEffortEnabled() {
        boolean enabled = !thinkingToggle.isVisible() || thinkingToggle.isSelected();
        effortCombo.setEnabled(enabled);
        effortButton.setEnabled(enabled);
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
        thinkingToggle.setForeground(ThemeColors.foreground());
        effortButton.repaint();
        repaint();
    }

    /** The thinking checkbox (for tests). */
    JCheckBox getThinkingToggle() {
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
