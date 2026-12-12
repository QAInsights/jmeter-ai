package org.qainsights.jmeter.ai.record;

import java.awt.*;
import java.net.URI;
import javax.swing.*;
import org.apache.jmeter.gui.GuiPackage;
import org.qainsights.jmeter.ai.gui.FieldComboBox;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Modal dialog to configure a new recording session.
 */
public final class RecordingConfigDialog extends DsDialog {

    private final JTextArea promptArea = new JTextArea(4, 30);
    private final JTextField baseUriField = new JTextField(30);
    private final JComboBox<String> browserCombo = new FieldComboBox<>(
            new String[]{"chromium", "firefox"}, java.util.function.Function.identity());
    private final DsCheckBox discardChangesCheck = new DsCheckBox("Unsaved changes detected. Discard and replace current test plan?", false);
    private final JLabel validationMessage = new JLabel();

    private SessionConfig resultConfig;
    private boolean confirmed = false;

    public RecordingConfigDialog(Frame owner) {
        super(owner,
                "Configure Record Mode",
                "Capture a browser journey into JMeter HTTP samplers",
                null,
                true,
                false);
        initComponents();
    }

    private void initComponents() {
        JPanel root = new JPanel(new BorderLayout(0, UiTokens.SPACE_2));
        root.setOpaque(false);
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setOpaque(false);
        panel.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_2, UiTokens.SPACE_4));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(UiTokens.SPACE_1, UiTokens.SPACE_1, UiTokens.SPACE_1, UiTokens.SPACE_1);

        setupFields(panel, gbc);
        installValidationListeners();

        root.add(panel, BorderLayout.CENTER);
        validationMessage.setFont(UiTokens.body(validationMessage.getFont()));
        validationMessage.setForeground(ThemeColors.error());
        validationMessage.setBorder(BorderFactory.createEmptyBorder(
                0, UiTokens.SPACE_4, UiTokens.SPACE_2, UiTokens.SPACE_4));
        validationMessage.setVisible(false);
        validationMessage.getAccessibleContext().setAccessibleName("");

        JPanel footer = new JPanel(new BorderLayout(0, UiTokens.SPACE_2));
        footer.setOpaque(false);
        footer.add(validationMessage, BorderLayout.NORTH);
        footer.add(createButtonsPanel(), BorderLayout.SOUTH);
        root.add(footer, BorderLayout.SOUTH);
        bodyPanel().add(root, BorderLayout.CENTER);
        pack();
        setLocationRelativeTo(getParent());
    }

    private void installValidationListeners() {
        javax.swing.event.DocumentListener clearOnEdit = new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent event) {
                clearValidationMessage();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent event) {
                clearValidationMessage();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent event) {
                clearValidationMessage();
            }
        };
        promptArea.getDocument().addDocumentListener(clearOnEdit);
        baseUriField.getDocument().addDocumentListener(clearOnEdit);
        discardChangesCheck.addActionListener(event -> clearValidationMessage());
    }

    private void setupFields(JPanel panel, GridBagConstraints gbc) {
        gbc.gridx = 0; gbc.gridy = 0;
        JLabel promptLabel = new JLabel("User intent / prompt");
        promptLabel.setFont(UiTokens.label(promptLabel.getFont()));
        panel.add(promptLabel, gbc);
        gbc.gridx = 1;
        promptArea.setLineWrap(true);
        promptArea.setWrapStyleWord(true);
        panel.add(DsScrollPane.style(new JScrollPane(promptArea)), gbc);

        gbc.gridx = 0; gbc.gridy = 1;
        JLabel uriLabel = new JLabel("Base URI");
        uriLabel.setFont(UiTokens.label(uriLabel.getFont()));
        panel.add(uriLabel, gbc);
        gbc.gridx = 1;
        baseUriField.setText("https://");
        panel.add(new DsField(baseUriField), gbc);

        gbc.gridx = 0; gbc.gridy = 2;
        JLabel browserLabel = new JLabel("Browser");
        browserLabel.setFont(UiTokens.label(browserLabel.getFont()));
        panel.add(browserLabel, gbc);
        gbc.gridx = 1;
        panel.add(new DsField(browserCombo), gbc);

        if (GuiPackage.getInstance() != null && GuiPackage.getInstance().isDirty()) {
            gbc.gridx = 0; gbc.gridy = 3; gbc.gridwidth = 2;
            discardChangesCheck.setOpaque(false);
            panel.add(discardChangesCheck, gbc);
        }
    }

    private JPanel createButtonsPanel() {
        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, UiTokens.SPACE_3));
        btnPanel.setOpaque(false);
        btnPanel.setBorder(BorderFactory.createEmptyBorder(0, UiTokens.SPACE_4, 0, UiTokens.SPACE_4));
        JButton cancel = new DsButton("Cancel", DsButton.Kind.GHOST);
        cancel.addActionListener(e -> dispose());
        JButton start = new DsButton("Start Session", DsButton.Kind.PRIMARY);
        start.addActionListener(e -> validateAndConfirm());
        btnPanel.add(cancel);
        btnPanel.add(start);
        getRootPane().setDefaultButton(start);
        return btnPanel;
    }

    private void validateAndConfirm() {
        String prompt = promptArea.getText().trim();
        String baseUri = baseUriField.getText().trim();
        if (prompt.isEmpty() || baseUri.isEmpty()) {
            showValidationMessage("Enter a prompt and a base URI.", prompt.isEmpty() ? promptArea : baseUriField);
            return;
        }
        try {
            URI uri = new URI(baseUri);
            if (!uri.isAbsolute()
                    || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null) {
                throw new Exception("Invalid host or scheme");
            }
        } catch (Exception e) {
            showValidationMessage("Base URI must be an absolute http:// or https:// URL.", baseUriField);
            return;
        }

        if (GuiPackage.getInstance() != null && GuiPackage.getInstance().isDirty() && !discardChangesCheck.isSelected()) {
            showValidationMessage(
                    "Save the test plan first, or tick the box to discard unsaved changes.",
                    discardChangesCheck);
            return;
        }

        clearValidationMessage();
        resultConfig = new SessionConfig(prompt, baseUri, (String) browserCombo.getSelectedItem());
        confirmed = true;
        dispose();
    }

    private void showValidationMessage(String message, Component focusTarget) {
        boolean wasVisible = validationMessage.isVisible();
        validationMessage.setText(message);
        validationMessage.setVisible(true);
        validationMessage.getAccessibleContext().setAccessibleName(message);
        if (!wasVisible) {
            pack();
        }
        bodyPanel().revalidate();
        bodyPanel().repaint();
        focusTarget.requestFocusInWindow();
    }

    private void clearValidationMessage() {
        if (validationMessage.getText().isEmpty()) {
            return;
        }
        validationMessage.setText("");
        validationMessage.setVisible(false);
        validationMessage.getAccessibleContext().setAccessibleName("");
        bodyPanel().revalidate();
        bodyPanel().repaint();
    }

    String validationMessageText() {
        return validationMessage.getText();
    }

    public boolean isConfirmed() {
        return confirmed;
    }

    public SessionConfig getResultConfig() {
        return resultConfig;
    }
}
