package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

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
 * ({@code SKILL.md} plus optional {@code references/} files). Follows H3 design
 * tokens and keeps edits staged until Save succeeds.
 */
public final class SkillEditDialog extends DsDialog {

    private final SkillLibrary library;
    private boolean editingExisting;
    private String originalName;

    private final JTextField nameField;
    private final JTextField descriptionField;
    private final JTextArea bodyArea;
    private final DefaultListModel<String> refModel = new DefaultListModel<>();
    private final JList<String> refList = new JList<>(refModel) {
        @Override public void updateUI() {
            super.updateUI();
            Font base = UIManager.getFont("Label.font");
            if (base != null) {
                setFont(UiTokens.body(base));
            }
            setForeground(ThemeColors.foreground());
            setBackground(ThemeColors.surface());
        }
    };
    private final JButton editRefButton = new QuietButton("Edit\u2026");
    private final JButton deleteRefButton = new QuietButton("Delete");
    private final JLabel errorLabel;

    /** Reference filenames known to currently exist on disk for this skill. */
    private final Set<String> persistedRefs = new LinkedHashSet<>();
    /** Staged reference edits (relativePath -> content), written on Save. */
    private final Map<String, String> stagedRefs = new LinkedHashMap<>();
    /** Pending renames of persisted references (newPath -> oldPersistedPath). */
    private final Map<String, String> pendingRenames = new LinkedHashMap<>();
    /** Persisted reference files removed during this editing session. */
    private final Set<String> deletedRefs = new LinkedHashSet<>();

    private boolean saved;

    private SkillEditDialog(Window owner, SkillLibrary library, String title, String subtitle,
                            String initialName, String initialDescription, String initialBody,
                            boolean editingExisting, String originalName,
                            Map<String, String> initialStagedRefs, Set<String> initialPersistedRefs) {
        super(owner, title, subtitle, null, true, true);
        this.library = library;
        this.editingExisting = editingExisting;
        this.originalName = originalName;
        if (initialPersistedRefs != null) {
            persistedRefs.addAll(initialPersistedRefs);
        }
        if (initialStagedRefs != null) {
            stagedRefs.putAll(initialStagedRefs);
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
        meta.add(sectionLabel("Name"), gbc);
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
        meta.add(sectionLabel("Description"), gbc);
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
        bodyPanel.add(sectionLabel("Instructions (Markdown)"), BorderLayout.NORTH);
        bodyPanel.add(bodyScroll, BorderLayout.CENTER);
        form.add(bodyPanel, BorderLayout.CENTER);

        Set<String> visibleRefs = new LinkedHashSet<>(persistedRefs);
        visibleRefs.addAll(stagedRefs.keySet());

        JPanel refsAndButtons = new JPanel(new BorderLayout(0, UiTokens.SPACE_3));
        refsAndButtons.setOpaque(false);
        refsAndButtons.add(buildReferencesPanel(visibleRefs), BorderLayout.CENTER);

        errorLabel = errorLabel();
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
        setMinimumSize(scaled(UiTokens.PROMPT_DIALOG_MIN_WIDTH, UiTokens.SKILL_EDIT_DIALOG_MIN_HEIGHT));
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
                false, null, copiedRefs, Set.of());
    }

    /** True when the skill was saved before the dialog closed. */
    boolean wasSaved() {
        return saved;
    }

    /** Validates inputs (including on-disk draft collisions and serialized size) before persisting. */
    static String validate(SkillLibrary library, String name, String description, String body,
                           boolean editingExisting) {
        String trimmedName = name == null ? "" : name.trim();
        if (!SkillFrontmatter.isValidName(trimmedName)) {
            return "Skill name must use lowercase letters, digits, and hyphens (1\u201364 chars).";
        }
        if (!editingExisting) {
            if (library.isBuiltinName(trimmedName)) {
                return "That name is reserved by a built-in skill. Choose a different name.";
            }
            if (library.skillExistsOnDisk(trimmedName)) {
                return "A skill file already exists at " + library.skillFilePath(trimmedName)
                        + ". Choose a different name.";
            }
            if (library.find(trimmedName).isPresent()) {
                return "A custom skill with that name already exists. Choose a different name.";
            }
        }
        Optional<String> serializedError = SkillLibrary.validateSerialized(trimmedName, description, body);
        if (serializedError.isPresent()) {
            return serializedError.get();
        }
        if (body == null || body.isBlank()) {
            return "Instructions are required.";
        }
        return null;
    }

    static String suggestNewName(SkillLibrary library) {
        String candidate = SkillLibrary.STARTER_NAME;
        int counter = 2;
        while (nameTaken(library, candidate)) {
            candidate = trimToMax(SkillLibrary.STARTER_NAME, "-" + counter);
            counter++;
        }
        return candidate;
    }

    static String suggestCopyName(SkillLibrary library, String baseName) {
        String candidate = trimToMax(baseName, "-custom");
        int counter = 2;
        while (nameTaken(library, candidate)) {
            candidate = trimToMax(baseName, "-custom-" + counter);
            counter++;
        }
        return candidate;
    }

    private static boolean nameTaken(SkillLibrary library, String candidate) {
        return library.find(candidate).isPresent()
                || library.isBuiltinName(candidate)
                || library.skillExistsOnDisk(candidate);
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
        refScroll.setPreferredSize(scaled(UiTokens.SKILL_REF_LIST_WIDTH, UiTokens.SKILL_REF_LIST_HEIGHT));

        JButton addRef = new QuietButton("Add\u2026");
        addRef.addActionListener(e -> editReference(null));
        editRefButton.addActionListener(e -> {
            String selected = refList.getSelectedValue();
            if (selected != null) {
                editReference(selected);
            }
        });
        deleteRefButton.addActionListener(e -> deleteSelectedReference());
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
        header.add(sectionLabel("References (optional, read via read_skill_file)"), BorderLayout.WEST);
        header.add(refButtons, BorderLayout.EAST);
        panel.add(header, BorderLayout.NORTH);
        panel.add(refScroll, BorderLayout.CENTER);
        return panel;
    }

    private void deleteSelectedReference() {
        String selected = refList.getSelectedValue();
        if (selected == null) {
            return;
        }
        if (!DsConfirm.ask(this, "Delete reference",
                "Remove reference file \"" + selected + "\" when you save?",
                "Remove", "Cancel", true)) {
            return;
        }
        applyReferenceDelete(selected);
    }

    /** Removes a reference from staged state; queues disk delete only if it exists on disk. */
    void applyReferenceDelete(String selected) {
        stagedRefs.remove(selected);
        String renamedFrom = pendingRenames.remove(selected);
        if (renamedFrom != null && persistedRefs.contains(renamedFrom)) {
            deletedRefs.add(renamedFrom);
        } else if (persistedRefs.contains(selected)) {
            deletedRefs.add(selected);
        }
        refModel.removeElement(selected);
        updateRefButtons();
    }

    private void updateRefButtons() {
        boolean hasSelection = refList.getSelectedValue() != null;
        editRefButton.setEnabled(hasSelection);
        deleteRefButton.setEnabled(hasSelection);
    }

    private String suggestRefFilename() {
        String candidate = "notes.md";
        int counter = 2;
        while (refModel.contains(candidate) || persistedRefs.contains(candidate)) {
            candidate = "notes-" + counter + ".md";
            counter++;
        }
        return candidate;
    }

    private boolean collidesWithOtherReference(String existingPath, String candidate) {
        if (candidate.equals(existingPath)) {
            return false;
        }
        if (refModel.contains(candidate)) {
            return true;
        }
        return persistedRefs.contains(candidate) && !deletedRefs.contains(candidate);
    }

    /**
     * Loads a reference's initial text for editing. Distinguishes a successful
     * empty read ({@code Optional.of("")}) from a failed read
     * ({@code Optional.empty()}), setting an inline error on failure so the
     * editor cannot overwrite unreadable content. Package-private for tests.
     */
    Optional<String> loadReferenceForEdit(String existingPath) {
        if (existingPath == null) {
            return Optional.of("");
        }
        if (stagedRefs.containsKey(existingPath)) {
            return Optional.of(stagedRefs.get(existingPath));
        }
        String sourceRef = pendingRenames.getOrDefault(existingPath, existingPath);
        if (editingExisting && originalName != null && persistedRefs.contains(sourceRef)) {
            Optional<String> loaded = library.readReferenceForEditor(originalName, sourceRef);
            if (loaded.isEmpty()) {
                errorLabel.setText("Could not read reference '" + sourceRef + "' \u2014 left unchanged.");
                return Optional.empty();
            }
            return loaded;
        }
        return Optional.of("");
    }

    private void editReference(String existingPath) {
        Optional<String> initialOpt = loadReferenceForEdit(existingPath);
        if (initialOpt.isEmpty()) {
            return;
        }
        String defaultName = existingPath == null ? suggestRefFilename() : existingPath;
        ReferenceEditDialog dialog = new ReferenceEditDialog(this, existingPath == null, defaultName,
                initialOpt.get(), candidate -> collidesWithOtherReference(existingPath, candidate));
        dialog.setVisible(true);
        if (!dialog.wasSaved()) {
            return;
        }
        applyReferenceEdit(existingPath, dialog.referencePath(), dialog.referenceContent());
    }

    /** Applies an add, edit, or rename to staged reference state. Package-private for tests. */
    void applyReferenceEdit(String existingPath, String newPath, String content) {
        if (existingPath == null || existingPath.equals(newPath)) {
            if (existingPath == null) {
                String overwrittenRenameSource = pendingRenames.remove(newPath);
                if (overwrittenRenameSource != null && persistedRefs.contains(overwrittenRenameSource)
                        && !overwrittenRenameSource.equals(newPath)) {
                    deletedRefs.add(overwrittenRenameSource);
                }
            }
            stagedRefs.put(newPath, content);
            deletedRefs.remove(newPath);
        } else {
            // If overwriting another target reference via rename, settle its rename source too.
            String overwrittenRenameSource = pendingRenames.remove(newPath);
            if (overwrittenRenameSource != null && persistedRefs.contains(overwrittenRenameSource)
                    && !overwrittenRenameSource.equals(newPath)) {
                deletedRefs.add(overwrittenRenameSource);
            }
            String originalSource = pendingRenames.remove(existingPath);
            if (originalSource == null && persistedRefs.contains(existingPath)) {
                originalSource = existingPath;
            }
            stagedRefs.remove(existingPath);
            stagedRefs.put(newPath, content);
            deletedRefs.remove(newPath);
            if (originalSource != null) {
                if (originalSource.equals(newPath)) {
                    deletedRefs.remove(originalSource);
                } else {
                    pendingRenames.put(newPath, originalSource);
                }
            }
            refModel.removeElement(existingPath);
        }
        if (!refModel.contains(newPath)) {
            refModel.addElement(newPath);
        }
        refList.setSelectedValue(newPath, true);
        updateRefButtons();
    }

    /** Commits skill and staged reference changes. Package-private for tests. */
    void onSave() {
        String name = nameField.getText().trim();
        String description = descriptionField.getText().trim();
        String body = bodyArea.getText();
        String validationError = validate(library, name, description, body, editingExisting);
        if (validationError != null) {
            errorLabel.setText(validationError);
            return;
        }
        boolean persisted = editingExisting
                ? library.saveUserSkill(name, description, body)
                : library.createUserSkill(name, description, body);
        if (!persisted) {
            errorLabel.setText("Could not save skill \u2014 check the log and try again.");
            return;
        }
        editingExisting = true;
        originalName = name;
        nameField.setEditable(false);
        saved = true;

        // Commit writes/renames before standalone deletes so a failed rename never loses its source.
        Iterator<Map.Entry<String, String>> stageIt = stagedRefs.entrySet().iterator();
        while (stageIt.hasNext()) {
            Map.Entry<String, String> entry = stageIt.next();
            String path = entry.getKey();
            String content = entry.getValue();
            String renameFrom = pendingRenames.get(path);
            if (renameFrom != null) {
                if (!library.renameReference(name, renameFrom, path, content)) {
                    errorLabel.setText("Saved skill, but failed to rename reference '"
                            + renameFrom + "' to '" + path + "'.");
                    return;
                }
                persistedRefs.remove(renameFrom);
                persistedRefs.add(path);
                pendingRenames.remove(path);
            } else {
                if (!library.saveReference(name, path, content)) {
                    errorLabel.setText("Saved skill, but failed to write reference '" + path + "'.");
                    return;
                }
                persistedRefs.add(path);
            }
            stageIt.remove();
        }

        Iterator<String> deleteIt = deletedRefs.iterator();
        while (deleteIt.hasNext()) {
            String removed = deleteIt.next();
            if (!persistedRefs.contains(removed)) {
                deleteIt.remove();
                continue;
            }
            if (!library.deleteReference(name, removed)) {
                errorLabel.setText("Saved skill, but failed to delete reference '" + removed + "'.");
                return;
            }
            persistedRefs.remove(removed);
            deleteIt.remove();
        }
        dispose();
    }

    String errorText() {
        return errorLabel.getText();
    }

    private static Dimension scaled(int width, int height) {
        float zoom = UiTokens.zoom();
        return new Dimension(Math.round(width * zoom), Math.round(height * zoom));
    }

    private static JLabel sectionLabel(String text) {
        return new JLabel(text) {
            @Override public void updateUI() {
                super.updateUI();
                Font base = UIManager.getFont("Label.font");
                if (base != null) {
                    setFont(UiTokens.label(base));
                }
                setForeground(ThemeColors.foreground());
            }
        };
    }

    private static JLabel errorLabel() {
        return new JLabel(" ") {
            @Override public void updateUI() {
                super.updateUI();
                setForeground(ThemeColors.error());
                Font base = UIManager.getFont("Label.font");
                if (base != null) {
                    setFont(UiTokens.caption(base));
                }
            }
        };
    }

    private static final class ReferenceEditDialog extends DsDialog {
        private final JTextField pathField;
        private final JTextArea contentArea;
        private final JLabel errorLabel;
        private boolean saved;
        private String normalizedPath;

        ReferenceEditDialog(Window owner, boolean adding, String initialPath, String initialContent,
                            Predicate<String> collisionCheck) {
            super(owner, adding ? "Add reference file" : "Edit reference file",
                    "Stored inside the skill's references/ folder.", null, true, true);
            JPanel form = new JPanel(new BorderLayout(UiTokens.SPACE_2, UiTokens.SPACE_2));
            form.setOpaque(false);
            form.setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4));

            JPanel pathRow = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
            pathRow.setOpaque(false);
            pathRow.add(sectionLabel("Filename"), BorderLayout.WEST);
            pathField = new JTextField(initialPath, 28);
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

            errorLabel = errorLabel();
            JButton ok = new QuietButton("OK", QuietButton.Kind.PRIMARY);
            JButton cancel = new QuietButton("Cancel");
            ok.addActionListener(e -> {
                String norm = SkillLibrary.normalizeRelativeReferencePath(pathField.getText());
                if (norm == null) {
                    errorLabel.setText("Enter a valid relative filename (max "
                            + SkillLibrary.MAX_REFERENCE_DEPTH + " folder levels, no .. or leading /).");
                    return;
                }
                if (collisionCheck != null && collisionCheck.test(norm)) {
                    if (!DsConfirm.ask(this, "Replace reference",
                            "Reference \"" + norm + "\" already exists. Replace it?",
                            "Replace", "Cancel", true)) {
                        return;
                    }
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
            setMinimumSize(scaled(UiTokens.SKILL_REF_DIALOG_MIN_WIDTH, UiTokens.SKILL_REF_DIALOG_MIN_HEIGHT));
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
