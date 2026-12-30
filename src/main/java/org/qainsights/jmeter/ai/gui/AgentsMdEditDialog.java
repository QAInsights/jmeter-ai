package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Window;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.UIManager;

import org.qainsights.jmeter.ai.gui.ds.DsDescription;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.service.prompts.AgentsMd;

/**
 * Modal editor for the user's global AGENTS.md instructions. The file on disk
 * is the source of truth: the dialog loads it on open and writes it back on
 * Save, so the same content can be edited in any text editor. An empty body
 * clears the instructions (the file is removed). When the file is missing or
 * empty the editor prefills a starter template, and Reset to template restores
 * it at any time; neither reaches disk or the prompt until Save. When the
 * file exists but cannot be read, Save stays disabled and the file is left
 * unchanged.
 */
public final class AgentsMdEditDialog extends DsDialog {

    private final JTextArea bodyArea;
    private final JLabel errorLabel;
    private final boolean loadFailed;
    private boolean saved;

    public AgentsMdEditDialog(Window owner) {
        super(owner, "Custom instructions", "The agent follows this file on every run: " + AgentsMd.path(),
                null, true, true);

        JPanel form = new JPanel(new BorderLayout(UiTokens.SPACE_3, UiTokens.SPACE_3));
        form.setOpaque(false);
        form.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4));

        AgentsMd.EditorLoad loaded = AgentsMd.loadForEditor();
        loadFailed = loaded.failed();
        boolean starter = !loadFailed && loaded.content().isBlank();
        String description = loadFailed
                ? "The file could not be read, so it was left unchanged."
                : starter
                        ? "Starter template: edit and save, or clear everything to disable."
                        : "Leave empty to clear.";
        form.add(new DsDescription(description), BorderLayout.NORTH);

        bodyArea = new JTextArea(starter ? AgentsMd.STARTER_TEMPLATE : loaded.content(), 10, 40);
        bodyArea.setLineWrap(true);
        bodyArea.setWrapStyleWord(true);
        bodyArea.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2));
        bodyArea.getAccessibleContext().setAccessibleName("Custom instructions");
        JScrollPane bodyScroll = DsScrollPane.style(new JScrollPane(bodyArea));
        form.add(bodyScroll, BorderLayout.CENTER);

        errorLabel = new JLabel(" ") {
            @Override public void updateUI() {
                super.updateUI();
                setForeground(ThemeColors.error());
                setFont(UiTokens.caption(UIManager.getFont("Label.font")));
            }
        };
        JPanel south = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        south.setOpaque(false);
        south.add(errorLabel, BorderLayout.CENTER);
        JButton save = new QuietButton("Save", QuietButton.Kind.PRIMARY);
        JButton cancel = new QuietButton("Cancel");
        JButton reset = new QuietButton("Reset to template");
        reset.setToolTipText("Refill the starter template. Nothing changes on disk until you save.");
        save.addActionListener(e -> onSave());
        cancel.addActionListener(e -> dispose());
        reset.addActionListener(e -> bodyArea.setText(AgentsMd.STARTER_TEMPLATE));
        if (loadFailed) {
            errorLabel.setText("Could not read AGENTS.md. Save is disabled so the file stays unchanged.");
            bodyArea.setEnabled(false);
            save.setEnabled(false);
            reset.setEnabled(false);
        }
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
        buttons.setOpaque(false);
        buttons.add(reset);
        buttons.add(cancel);
        buttons.add(save);
        south.add(buttons, BorderLayout.EAST);
        form.add(south, BorderLayout.SOUTH);

        bodyPanel().add(form, BorderLayout.CENTER);
        setMinimumSize(new java.awt.Dimension(
                UiTokens.PROMPT_DIALOG_MIN_WIDTH, UiTokens.PROMPT_DIALOG_MIN_HEIGHT));
        pack();
        setLocationRelativeTo(owner);
        getRootPane().setDefaultButton(save);
    }

    /** True when instructions were saved before the dialog closed. */
    boolean wasSaved() {
        return saved;
    }

    private void onSave() {
        if (loadFailed) {
            errorLabel.setText("Could not read AGENTS.md. Save is disabled so the file stays unchanged.");
            return;
        }
        if (!AgentsMd.save(bodyArea.getText())) {
            errorLabel.setText("Could not save AGENTS.md - check the log and try again.");
            return;
        }
        saved = true;
        dispose();
    }
}