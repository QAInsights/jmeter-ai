package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;

import org.qainsights.jmeter.ai.gui.ds.DsConfirm;
import org.qainsights.jmeter.ai.gui.ds.DsDescription;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.service.skills.Skill;
import org.qainsights.jmeter.ai.service.skills.SkillFrontmatter;
import org.qainsights.jmeter.ai.service.skills.SkillLibrary;

/**
 * Modal editor for creating, editing, or duplicating a user-owned Agent Skill
 * ({@code SKILL.md} plus optional {@code references/} files). Nothing is
 * written to disk until Save succeeds.
 */
public final class SkillEditDialog extends DsDialog {

    private final SkillLibrary library;
    private boolean editingExisting;
    private final String originalName;

    private final JTextField nameField;
    private final JTextField descriptionField;
    private final JTextArea bodyArea;
    private final DefaultListModel<String> refModel = new DefaultListModel<>();
    private final JList<String> refList = new JList<>(refModel);
    private final JButton editRefButton = new QuietButton("Edit…");
    private final JButton deleteRefButton = new QuietButton("Delete");
    private final JLabel errorLabel;

    /** Staged reference edits (relativePath -> content), written on Save. */
    private final Map<String, String> stagedRefs = new LinkedHashMap<>();
    /** Reference files removed during this editing session, deleted on Save. */
    private final Set<String> deletedRefs = new LinkedHashSet<>();

    private boolean saved;

    private SkillEditDialog(Window owner, SkillLibrary library, String title, String subtitle,
                            String initialName, String initialDescription, String initialBody,
                            boolean editingExisting, String originalName,
                            Map<String, String> initialRefs, Set<String> existingRefNames) {
        super(owner, title, subtitle, null, true, true);
        this.library = library;
        this.editingExisting = editingExisting;
        this.originalName = originalName;
        if (initialRefs != null) {
            stagedRefs.putAll(initialRefs);
        }

        JPanel form = new JPanel(new BorderLayout(UiTokens.SPACE_3, UiTokens.SPACE_3));
        form.setOpaque(false);
        form.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4));

        JPanel meta = new JPanel(new GridBagLayout());
        meta.setOpaque(false);
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(0, 0, UiTokens.SPACE_2, UiTokens.SPACE_2);
        gbc.anchor = GridBagConstraints.WEST;

        gbc.gridx = 0;
        gbc.gridy = 0;
        meta.add(new JLabel("Name"), gbc);
        nameField = new JTextField(initialName, 32);
        nameField.setEditable(!editingExisting);
        nameField.getAccessibleContext().setAccessibleName("Skill name");
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(0, 0, UiTokens.SPACE_2, 0);
        meta.add(new DsField(nameField), gbc);

        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.weightx = 0;
        gbc.fill = GridBagConstraints.NONE;
        gbc.insets = new Insets(0, 0, 0, UiTokens.SPACE_2);
        meta.add(new JLabel("Description"), gbc);
        descriptionField = new JTextField(initialDescription, 32);
        descriptionField.getAccessibleContext().setAccessibleName("Skill description");
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(0, 0, 0, 0);
        meta.add(new DsField(descriptionField), gbc);

        JPanel top = new JPanel(new BorderLayout(0, UiTokens.SPACE_2));
        top.setOpaque(false);
        top.add(new DsDescription(editingExisting
                ? "Lowercase letters, digits, and hyphens. Saved as SKILL.md."
                : "Use lowercase letters, digits, and hyphens (e.g. my-jmeter-skill)."), BorderLayout.NORTH);
        top.add(meta, BorderLayout.CENTER);
        form.add(top, BorderLayout.NORTH);

        bodyArea = new JTextArea(initialBody, 11, 44);
        bodyArea.setLineWrap(true);
        bodyArea.setWrapStyleWord(true);
        bodyArea.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2));
        bodyArea.getAccessibleContext().setAccessibleName("Skill instructions");
        JScrollPane bodyScroll = DsScrollPane.style(new JScrollPane(bodyArea));
        JPanel bodyPanel = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        bodyPanel.setOpaque(false);
        bodyPanel.add(new JLabel("Instructions (Markdown)"), BorderLayout.NORTH);
        bodyPanel.add(bodyScroll, BorderLayout.CENTER);
        form.add(bodyPanel, BorderLayout.CENTER);

        JPanel refsAndButtons = new JPanel(new BorderLayout(0, UiTokens.SPACE_3));
        refsAndButtons.setOpaque(false);
        refsAndButtons.add(buildReferencesPanel(existingRefNames), BorderLayout.CENTER);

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
        save.addActionListener(e -> onSave());
        cancel.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
        buttons.setOpaque(false);
        buttons.add(cancel);
        buttons.add(save);
        south.add(buttons, BorderLayout.EAST);
        refsAndButtons.add(south, BorderLayout.SOUTH);

        form.add(refsAndButtons, BorderLayout.SOUTH);
        bodyPanel().add(form, BorderLayout.CENTER);
        setMinimumSize(new Dimension(
                UiTokens.PROMPT_DIALOG_MIN_WIDTH, UiTokens.PROMPT_DIALOG_MIN_HEIGHT + 90));
        pack();
        setLocationRelativeTo(owner);
        getRootPane().setDefaultButton(save);
    }

    /** Creates a new user skill prefilled with the starter template. */
    public static SkillEditDialog forNew(Window owner, SkillLibrary library) {
        return new SkillEditDialog(owner, library, "New skill",
                "Creates a folder under " + library.dir(),
                suggestNewName(library), SkillLibrary.STARTER_DESCRIPTION,
                SkillLibrary.STARTER_TEMPLATE, false, null, Map.of(), Set.of());
    }

    /** Opens an existing user skill for editing. */
    public static SkillEditDialog forEdit(Window owner, SkillLibrary library, Skill skill) {
        return new SkillEditDialog(owner, library, "Edit skill",
                "Stored at " + library.dir().resolve(skill.name()),
                skill.name(), skill.description(), skill.body(),
                true, skill.name(), Map.of(), new LinkedHashSet<>(skill.referenceFiles()));
    }

    /** Duplicates a built-in (or user) skill into a new editable user skill. */
    public static SkillEditDialog forDuplicate(Window owner, SkillLibrary library, Skill source) {
        String copyName = suggestCopyName(library, source.name());
        Map<String, String> copiedRefs = new LinkedHashMap<>();
        for (String ref : source.referenceFiles()) {
            Optional<String> content = library.readReferenceForEditor(source.name(), ref);
            content.ifPresent(text -> copiedRefs.put(ref, text));
        }
        return new SkillEditDialog(owner, library, "Duplicate skill",
                "Creates an editable copy under " + library.dir(),
                copyName, source.description(), source.body(),
                false, null, copiedRefs, copiedRefs.keySet());
    }

    /** True when the skill was saved before the dialog closed. */
    boolean wasSaved() {
        return saved;
    }

    /** Validates inputs before persisting the skill. */
    static String validate(SkillLibrary library, String name, String description, String body,
                           boolean editingExisting) {
        String trimmedName = name == null ? "" : name.trim();
        if (!SkillFrontmatter.isValidName(trimmedName)) {
            return "Skill name must use lowercase letters, digits, and hyphens (1–64 chars).";
        }
        if (!editingExisting) {
            if (library.isBuiltinName(trimmedName)) {
                return "That name is reserved by a built-in skill. Choose a different name.";
            }
            if (library.find(trimmedName).isPresent()) {
                return "A custom skill with that name already exists. Choose a different name.";
            }
        }
        if (description == null || description.isBlank()) {
            return "Description is required so the agent knows when to load this skill.";
        }
        if (body == null || body.isBlank()) {
            return "Instructions are required.";
        }
        return null;
    }

    static String suggestNewName(SkillLibrary library) {
        String candidate = SkillLibrary.STARTER_NAME;
        int counter = 2;
        while (library.find(candidate).isPresent() || library.isBuiltinName(candidate)) {
            candidate = trimToMax(SkillLibrary.STARTER_NAME, "-" + counter);
            counter++;
        }
        return candidate;
    }

    static String suggestCopyName(SkillLibrary library, String baseName) {
        String candidate = trimToMax(baseName, "-custom");
        int counter = 2;
        while (library.find(candidate).isPresent() || library.isBuiltinName(candidate)) {
            candidate = trimToMax(baseName, "-custom-" + counter);
            counter++;
        }
        return candidate;
    }

    private static String trimToMax(String base, String suffix) {
        int maxBase = Math.max(1, 64 - suffix.length());
        String head = base.length() > maxBase ? base.substring(0, maxBase) : base;
        while (head.endsWith("-") && head.length() > 1) {
            head = head.substring(0, head.length() - 1);
        }
        return head + suffix;
    }

    private JPanel buildReferencesPanel(Set<String> initialRefNames) {
        for (String name : initialRefNames) {
            refModel.addElement(name);
        }
        refList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        refList.setVisibleRowCount(3);
        refList.getAccessibleContext().setAccessibleName("Reference files");
        refList.addListSelectionListener(e -> updateRefButtons());

        JScrollPane refScroll = DsScrollPane.style(new JScrollPane(refList));
        refScroll.setPreferredSize(new Dimension(240, 70));

        JButton addRef = new QuietButton("Add…");
        addRef.addActionListener(e -> editReference(null));
        editRefButton.addActionListener(e -> {
            String selected = refList.getSelectedValue();
            if (selected != null) {
                editReference(selected);
            }
        });
        deleteRefButton.addActionListener(e -> {
            String selected = refList.getSelectedValue();
            if (selected == null) {
                return;
            }
            if (DsConfirm.ask(this, "Delete reference",
                    "Remove reference file \"" + selected + "\" when you save?",
                    "Remove", "Cancel", true)) {
                stagedRefs.remove(selected);
                deletedRefs.add(selected);
                refModel.removeElement(selected);
                updateRefButtons();
            }
        });
        updateRefButtons();

        JPanel refButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
        refButtons.setOpaque(false);
        refButtons.add(addRef);
        refButtons.add(editRefButton);
        refButtons.add(deleteRefButton);

        JPanel panel = new JPanel(new BorderLayout(UiTokens.SPACE_2, UiTokens.SPACE_1));
        panel.setOpaque(false);
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        JLabel label = new JLabel("References (optional, read via read_skill_file)");
        header.add(label, BorderLayout.WEST);
        header.add(refButtons, BorderLayout.EAST);
        panel.add(header, BorderLayout.NORTH);
        panel.add(refScroll, BorderLayout.CENTER);
        return panel;
    }

    private void updateRefButtons() {
        boolean hasSelection = refList.getSelectedValue() != null;
        editRefButton.setEnabled(hasSelection);
        deleteRefButton.setEnabled(hasSelection);
    }

    private void editReference(String existingPath) {
        String initialContent = "";
        if (existingPath != null) {
            if (stagedRefs.containsKey(existingPath)) {
                initialContent = stagedRefs.get(existingPath);
            } else if (editingExisting && originalName != null) {
                initialContent = library.readReferenceForEditor(originalName, existingPath).orElse("");
            }
        }
        ReferenceEditDialog dialog = new ReferenceEditDialog(this, existingPath, initialContent);
        dialog.setVisible(true);
        if (!dialog.wasSaved()) {
            return;
        }
        String newPath = dialog.referencePath();
        stagedRefs.put(newPath, dialog.referenceContent());
        deletedRefs.remove(newPath);
        if (existingPath != null && !existingPath.equals(newPath)) {
            stagedRefs.remove(existingPath);
            deletedRefs.add(existingPath);
            refModel.removeElement(existingPath);
        }
        if (!refModel.contains(newPath)) {
            refModel.addElement(newPath);
        }
        refList.setSelectedValue(newPath, true);
        updateRefButtons();
    }

    private void onSave() {
        String name = nameField.getText().trim();
        String description = descriptionField.getText().trim();
        String body = bodyArea.getText();
        String validationError = validate(library, name, description, body, editingExisting);
        if (validationError != null) {
            errorLabel.setText(validationError);
            return;
        }
        if (!library.saveUserSkill(name, description, body)) {
            errorLabel.setText("Could not save skill — check the log and try again.");
            return;
        }
        editingExisting = true;
        nameField.setEditable(false);
        saved = true;

        java.util.Iterator<String> deleteIt = deletedRefs.iterator();
        while (deleteIt.hasNext()) {
            String removed = deleteIt.next();
            if (!library.deleteReference(name, removed)) {
                errorLabel.setText("Saved skill, but failed to delete reference '" + removed + "'.");
                return;
            }
            deleteIt.remove();
        }
        java.util.Iterator<Map.Entry<String, String>> stageIt = stagedRefs.entrySet().iterator();
        while (stageIt.hasNext()) {
            Map.Entry<String, String> entry = stageIt.next();
            if (!library.saveReference(name, entry.getKey(), entry.getValue())) {
                errorLabel.setText("Saved skill, but failed to write reference '" + entry.getKey() + "'.");
                return;
            }
            stageIt.remove();
        }
        dispose();
    }

    private static final class ReferenceEditDialog extends DsDialog {
        private final JTextField pathField;
        private final JTextArea contentArea;
        private final JLabel errorLabel;
        private boolean saved;
        private String normalizedPath;

        ReferenceEditDialog(Window owner, String existingPath, String initialContent) {
            super(owner, existingPath == null ? "Add reference file" : "Edit reference file",
                    "Stored inside the skill's references/ folder.", null, true, true);
            JPanel form = new JPanel(new BorderLayout(UiTokens.SPACE_2, UiTokens.SPACE_2));
            form.setOpaque(false);
            form.setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4));

            JPanel pathRow = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
            pathRow.setOpaque(false);
            pathRow.add(new JLabel("Filename"), BorderLayout.WEST);
            pathField = new JTextField(existingPath == null ? "notes.md" : existingPath, 28);
            pathField.getAccessibleContext().setAccessibleName("Reference filename");
            pathRow.add(new DsField(pathField), BorderLayout.CENTER);
            form.add(pathRow, BorderLayout.NORTH);

            contentArea = new JTextArea(initialContent, 10, 40);
            contentArea.setLineWrap(true);
            contentArea.setWrapStyleWord(true);
            contentArea.setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2));
            contentArea.getAccessibleContext().setAccessibleName("Reference content");
            form.add(DsScrollPane.style(new JScrollPane(contentArea)), BorderLayout.CENTER);

            errorLabel = new JLabel(" ") {
                @Override public void updateUI() {
                    super.updateUI();
                    setForeground(ThemeColors.error());
                    setFont(UiTokens.caption(UIManager.getFont("Label.font")));
                }
            };
            JButton ok = new QuietButton("OK", QuietButton.Kind.PRIMARY);
            JButton cancel = new QuietButton("Cancel");
            ok.addActionListener(e -> {
                String norm = SkillLibrary.normalizeReferencePath(pathField.getText());
                if (norm == null) {
                    errorLabel.setText("Enter a valid relative filename (no .. or leading /).");
                    return;
                }
                normalizedPath = norm;
                saved = true;
                dispose();
            });
            cancel.addActionListener(e -> dispose());

            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
            buttons.setOpaque(false);
            buttons.add(cancel);
            buttons.add(ok);
            JPanel south = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
            south.setOpaque(false);
            south.add(errorLabel, BorderLayout.CENTER);
            south.add(buttons, BorderLayout.EAST);
            form.add(south, BorderLayout.SOUTH);

            bodyPanel().add(form, BorderLayout.CENTER);
            setMinimumSize(new Dimension(420, 320));
            pack();
            setLocationRelativeTo(owner);
            getRootPane().setDefaultButton(ok);
        }

        boolean wasSaved() {
            return saved;
        }

        String referencePath() {
            return normalizedPath;
        }

        String referenceContent() {
            return contentArea.getText();
        }
    }
}
