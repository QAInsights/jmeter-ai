package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.util.LinkedHashMap;
import java.util.Objects;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.service.ProviderSetupOption;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.GatewayConfig;

/**
 * Collapsible corporate gateway / custom endpoint configuration section shown
 * inside OpenAI and Anthropic panes of {@link ProviderSetupDialog}.
 */
final class GatewayEndpointSection extends JPanel {

    private final ProviderSetupOption option;
    private final String baseUrlKey;
    private final String headersKey;
    private final String modelsKey;
    private final String defaultBaseUrl;
    private final QuietButton toggleButton;
    private final JPanel body;
    private final PlaceholderTextField baseUrlField;
    private final PlaceholderTextField headersField;
    private final PlaceholderTextField modelsField;
    private boolean expanded;

    GatewayEndpointSection(ProviderSetupOption option, Runnable onChange) {
        this.option = option;
        boolean openAi = option == ProviderSetupOption.OPENAI;
        this.baseUrlKey = openAi ? "openai.base.url" : "anthropic.base.url";
        this.headersKey = openAi ? "openai.extra.headers" : "anthropic.extra.headers";
        this.modelsKey = openAi ? "openai.models" : "anthropic.models";
        this.defaultBaseUrl = openAi ? GatewayConfig.OPENAI_DEFAULT_BASE_URL : GatewayConfig.ANTHROPIC_DEFAULT_BASE_URL;

        setOpaque(false);
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setAlignmentX(Component.LEFT_ALIGNMENT);

        String savedBaseUrl = AiConfig.getProperty(baseUrlKey, "");
        String savedHeaders = AiConfig.getProperty(headersKey, "");
        String savedModels = AiConfig.getProperty(modelsKey, "");
        expanded = !savedBaseUrl.isBlank() || !savedHeaders.isBlank() || !savedModels.isBlank();

        toggleButton = new QuietButton(toggleLabel(expanded), QuietButton.Kind.GHOST).compact();
        toggleButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        toggleButton.setForeground(ThemeColors.secondaryText());
        toggleButton.addActionListener(e -> setExpanded(!expanded));
        add(toggleButton);

        body = new JPanel();
        body.setOpaque(false);
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 2, 0, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(UiTokens.SPACE_2, UiTokens.SPACE_3, UiTokens.SPACE_1, 0)));

        baseUrlField = field(savedBaseUrl, defaultBaseUrl + " (LiteLLM, Azure APIM, Kong)", onChange);
        headersField = field(savedHeaders, "Header-Name=value; Another-Header=value", onChange);
        modelsField = field(savedModels, "Optional comma-separated model IDs", onChange);

        body.add(labeledRow("Base URL", baseUrlField));
        body.add(Box.createVerticalStrut(UiTokens.SPACE_2));
        body.add(labeledRow("Extra headers", headersField));
        body.add(Box.createVerticalStrut(UiTokens.SPACE_2));
        body.add(labeledRow("Custom models", modelsField));

        body.setVisible(expanded);
        add(body);
        updateMaxHeight();
    }

    static boolean supports(ProviderSetupOption option) {
        return option == ProviderSetupOption.OPENAI || option == ProviderSetupOption.ANTHROPIC;
    }

    boolean isExpanded() {
        return expanded;
    }

    void setExpanded(boolean expanded) {
        this.expanded = expanded;
        toggleButton.setText(toggleLabel(expanded));
        body.setVisible(expanded);
        updateMaxHeight();
        revalidate();
        if (getParent() != null) {
            getParent().revalidate();
            getParent().repaint();
        }
    }

    String baseUrl() {
        return baseUrlField.getText().trim();
    }

    String extraHeaders() {
        return headersField.getText().trim();
    }

    String customModels() {
        return modelsField.getText().trim();
    }

    boolean hasOverrides() {
        return !baseUrl().isBlank()
                || !extraHeaders().isBlank()
                || !AiConfig.getProperty(baseUrlKey, "").isBlank()
                || !AiConfig.getProperty(headersKey, "").isBlank();
    }

    boolean hasGatewayCredentials() {
        String url = baseUrl();
        return !url.isBlank()
                && !url.equalsIgnoreCase(defaultBaseUrl)
                && !GatewayConfig.parseHeaders(extraHeaders()).isEmpty();
    }

    void collectSettings(LinkedHashMap<String, String> settings) {
        putIfChanged(settings, baseUrlKey, baseUrl());
        putIfChanged(settings, headersKey, extraHeaders());
        putIfChanged(settings, modelsKey, customModels());
    }

    private static void putIfChanged(LinkedHashMap<String, String> settings, String key, String value) {
        String existing = AiConfig.getProperty(key, "");
        if (!Objects.equals(value, existing) && (!value.isEmpty() || !existing.isEmpty())) {
            settings.put(key, value);
        }
    }

    private static String toggleLabel(boolean expanded) {
        return (expanded ? "\u25BE " : "\u25B8 ") + "Custom endpoint / Gateway";
    }

    private static PlaceholderTextField field(String initial, String placeholder, Runnable onChange) {
        PlaceholderTextField tf = new PlaceholderTextField();
        tf.setText(initial == null ? "" : initial);
        tf.setPlaceholder(placeholder);
        tf.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemeColors.separator(), 1, true),
                BorderFactory.createEmptyBorder(UiTokens.SPACE_1, UiTokens.SPACE_2,
                        UiTokens.SPACE_1, UiTokens.SPACE_2)));
        tf.setMaximumSize(new Dimension(Integer.MAX_VALUE, UiTokens.CONTROL_HEIGHT));
        if (onChange != null) {
            tf.getDocument().addDocumentListener(new DocumentListener() {
                @Override public void insertUpdate(DocumentEvent e) { onChange.run(); }
                @Override public void removeUpdate(DocumentEvent e) { onChange.run(); }
                @Override public void changedUpdate(DocumentEvent e) { onChange.run(); }
            });
        }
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

    private void updateMaxHeight() {
        setMaximumSize(new Dimension(Integer.MAX_VALUE, getPreferredSize().height));
    }
}
