package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.util.LinkedHashMap;
import java.util.Objects;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;

import org.qainsights.jmeter.ai.claudecode.ClaudeCodeCliProvider;
import org.qainsights.jmeter.ai.codex.CodexCliProvider;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.service.ProviderSetupOption;
import org.qainsights.jmeter.ai.utils.AiConfig;

/**
 * Setup pane for locally installed subscription CLI providers ({@code Codex} and
 * {@code Claude Code}) inside {@link ProviderSetupDialog}.
 */
final class CliSubscriptionSetupPane extends JPanel {

    private final String enabledKey;
    private final String executableKey;
    private final String modelsKey;
    private final JCheckBox enabledBox;
    private final PlaceholderTextField executableField;
    private final PlaceholderTextField modelsField;

    CliSubscriptionSetupPane(ProviderSetupOption option) {
        boolean codex = option == ProviderSetupOption.CODEX;
        this.enabledKey = codex ? CodexCliProvider.ENABLED_KEY : ClaudeCodeCliProvider.ENABLED_KEY;
        this.executableKey = codex ? CodexCliProvider.EXECUTABLE_KEY : ClaudeCodeCliProvider.EXECUTABLE_KEY;
        this.modelsKey = codex ? CodexCliProvider.MODELS_KEY : ClaudeCodeCliProvider.MODELS_KEY;

        setOpaque(false);
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));

        add(buildHeading(option));
        add(Box.createVerticalStrut(UiTokens.SPACE_4));

        boolean currentlyEnabled = Boolean.parseBoolean(AiConfig.getProperty(enabledKey, "false"));
        enabledBox = new DsCheckBox("Enable " + option.displayName() + " in Feather Wand", true);
        enabledBox.setForeground(ThemeColors.foreground());
        enabledBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        if (currentlyEnabled) {
            enabledBox.setToolTipText("Uncheck and Save to hide this CLI from the model picker");
        }
        add(enabledBox);
        add(Box.createVerticalStrut(UiTokens.SPACE_3));

        executableField = field(AiConfig.getProperty(executableKey, ""),
                codex ? "Auto-detect 'codex' from PATH" : "Auto-detect 'claude' from PATH");
        add(labeledRow("CLI executable (optional)", executableField));
        add(Box.createVerticalStrut(UiTokens.SPACE_2));

        modelsField = field(AiConfig.getProperty(modelsKey, ""),
                "Optional comma-separated model IDs");
        add(labeledRow("Custom models (optional)", modelsField));
        add(Box.createVerticalStrut(UiTokens.SPACE_3));

        String installHint = codex
                ? "Requires the Codex CLI ('npm install -g @openai/codex') signed in via 'codex login'."
                : "Requires the Claude Code CLI ('npm install -g @anthropic-ai/claude-code') signed in via 'claude auth login'.";
        JTextArea hint = new JTextArea(installHint);
        hint.setEditable(false);
        hint.setFocusable(false);
        hint.setOpaque(false);
        hint.setLineWrap(true);
        hint.setWrapStyleWord(true);
        hint.setFont(UiTokens.caption(hint.getFont()));
        hint.setForeground(ThemeColors.secondaryText());
        hint.setAlignmentX(Component.LEFT_ALIGNMENT);
        hint.setMaximumSize(new Dimension(Integer.MAX_VALUE, hint.getPreferredSize().height + UiTokens.SPACE_2));
        add(hint);
    }

    static boolean supports(ProviderSetupOption option) {
        return option == ProviderSetupOption.CODEX || option == ProviderSetupOption.CLAUDE_CODE;
    }

    boolean isEnableSelected() {
        return enabledBox.isSelected();
    }

    void collectSettings(LinkedHashMap<String, String> settings) {
        settings.put(enabledKey, Boolean.toString(enabledBox.isSelected()));
        putIfChanged(settings, executableKey, executableField.getText().trim());
        putIfChanged(settings, modelsKey, modelsField.getText().trim());
    }

    private static void putIfChanged(LinkedHashMap<String, String> settings, String key, String value) {
        String existing = AiConfig.getProperty(key, "");
        if (!Objects.equals(value, existing) && (!value.isEmpty() || !existing.isEmpty())) {
            settings.put(key, value);
        }
    }

    private static JPanel buildHeading(ProviderSetupOption option) {
        JPanel heading = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        heading.setOpaque(false);
        JLabel name = new JLabel(option.displayName());
        name.setFont(UiTokens.heading(name.getFont()));
        name.setForeground(ThemeColors.foreground());
        JLabel desc = new JLabel(option.description());
        desc.setForeground(ThemeColors.secondaryText());
        desc.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_1, 0, 0, 0));
        JPanel copy = new JPanel();
        copy.setOpaque(false);
        copy.setLayout(new BoxLayout(copy, BoxLayout.Y_AXIS));
        name.setAlignmentX(Component.LEFT_ALIGNMENT);
        desc.setAlignmentX(Component.LEFT_ALIGNMENT);
        copy.add(name);
        copy.add(desc);
        heading.add(new JLabel(BrandLogo.tile(BrandLogo.logoFor(option), 36, 24)), BorderLayout.WEST);
        heading.add(copy, BorderLayout.CENTER);
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        heading.setMaximumSize(new Dimension(Integer.MAX_VALUE, heading.getPreferredSize().height));
        return heading;
    }

    private static PlaceholderTextField field(String initial, String placeholder) {
        PlaceholderTextField tf = new PlaceholderTextField();
        tf.setText(initial == null ? "" : initial);
        tf.setPlaceholder(placeholder);
        tf.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemeColors.separator(), 1, true),
                BorderFactory.createEmptyBorder(UiTokens.SPACE_1, UiTokens.SPACE_2,
                        UiTokens.SPACE_1, UiTokens.SPACE_2)));
        tf.setMaximumSize(new Dimension(Integer.MAX_VALUE, UiTokens.CONTROL_HEIGHT));
        return tf;
    }

    private static JPanel labeledRow(String labelText, PlaceholderTextField input) {
        JPanel row = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel label = new JLabel(labelText);
        label.setFont(UiTokens.caption(label.getFont()));
        label.setForeground(ThemeColors.secondaryText());
        label.setLabelFor(input);
        row.add(label, BorderLayout.NORTH);
        row.add(input, BorderLayout.CENTER);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
        return row;
    }
}
