package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.UIManager;

import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsConfirm;
import org.qainsights.jmeter.ai.gui.ds.DsDescription;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.service.skills.Skill;
import org.qainsights.jmeter.ai.service.skills.SkillLibrary;
import org.qainsights.jmeter.ai.utils.Constants;

/**
 * Modal Settings manager for built-in and user-owned Agent Mode skills
 * ({@code SKILL.md}). Supports enabling/disabling, creating, editing,
 * duplicating built-ins, deleting user skills, opening the skills folder, and
 * opening the online skills directory in a browser.
 */
public final class SkillsDialog extends DsDialog {

    private final SkillLibrary library;
    private final JPanel listPanel = new ScrollableListPanel();

    private static final class ScrollableListPanel extends JPanel implements javax.swing.Scrollable {
        @Override public void updateUI() {
            super.updateUI();
            setBackground(ThemeColors.surface());
        }

        @Override public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override public int getScrollableUnitIncrement(java.awt.Rectangle r, int o, int d) {
            return UiTokens.SPACE_6;
        }

        @Override public int getScrollableBlockIncrement(java.awt.Rectangle r, int o, int d) {
            return r.height;
        }

        @Override public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }
    private final List<SkillRow> rows = new ArrayList<>();
    private final JButton editOrDuplicateButton = new QuietButton("Edit…");
    private final JButton deleteButton = new QuietButton("Delete");
    private final JLabel errorLabel;

    private String selectedName;

    public SkillsDialog(Window owner, SkillLibrary library) {
        super(owner, "Skills", "On-demand playbooks under " + library.dir(), null, true, true);
        this.library = library;

        JPanel content = new JPanel(new BorderLayout(UiTokens.SPACE_3, UiTokens.SPACE_3));
        content.setOpaque(false);
        content.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4));

        content.add(new DsDescription(
                "Enabled skills appear as a compact catalog in Agent Mode and load only when relevant."),
                BorderLayout.NORTH);

        listPanel.setLayout(new BoxLayout(listPanel, BoxLayout.Y_AXIS));
        listPanel.setOpaque(true);
        listPanel.setBackground(ThemeColors.surface());
        JScrollPane scroll = DsScrollPane.style(new JScrollPane(listPanel));
        scroll.setHorizontalScrollBarPolicy(javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setPreferredSize(scaled(UiTokens.SKILLS_LIST_WIDTH, UiTokens.SKILLS_LIST_HEIGHT));
        content.add(scroll, BorderLayout.CENTER);

        errorLabel = new JLabel(" ") {
            @Override public void updateUI() {
                super.updateUI();
                setForeground(ThemeColors.error());
                java.awt.Font base = UIManager.getFont("Label.font");
                if (base != null) {
                    setFont(UiTokens.caption(base));
                }
            }
        };

        JButton openFolder = new QuietButton("Open folder");
        openFolder.addActionListener(e -> onOpenFolder());

        JButton newSkill = new QuietButton("New skill", QuietButton.Kind.PRIMARY);
        newSkill.addActionListener(e -> onNew());
        editOrDuplicateButton.addActionListener(e -> onEditOrDuplicate());
        deleteButton.addActionListener(e -> onDelete());
        JButton close = new QuietButton("Close");
        close.addActionListener(e -> dispose());

        JPanel leftActions = new JPanel(new FlowLayout(FlowLayout.LEFT, UiTokens.SPACE_1, 0));
        leftActions.setOpaque(false);
        leftActions.add(openFolder);

        JPanel rightActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
        rightActions.setOpaque(false);
        rightActions.add(newSkill);
        rightActions.add(editOrDuplicateButton);
        rightActions.add(deleteButton);
        rightActions.add(close);

        JPanel actionRow = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        actionRow.setOpaque(false);
        actionRow.add(leftActions, BorderLayout.WEST);
        actionRow.add(rightActions, BorderLayout.EAST);

        JPanel south = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        south.setOpaque(false);
        JPanel linkRow = new JPanel(new FlowLayout(FlowLayout.LEFT, UiTokens.SPACE_1, 0));
        linkRow.setOpaque(false);
        linkRow.add(new DirectoryLink());
        south.add(linkRow, BorderLayout.NORTH);
        south.add(errorLabel, BorderLayout.CENTER);
        south.add(actionRow, BorderLayout.SOUTH);
        content.add(south, BorderLayout.SOUTH);

        bodyPanel().add(content, BorderLayout.CENTER);
        rebuildList();
        setMinimumSize(scaled(UiTokens.SKILLS_DIALOG_MIN_WIDTH, UiTokens.SKILLS_DIALOG_MIN_HEIGHT));
        pack();
        setLocationRelativeTo(owner);
        getRootPane().setDefaultButton(close);
    }

    private static Dimension scaled(int width, int height) {
        float zoom = UiTokens.zoom();
        return new Dimension(Math.round(width * zoom), Math.round(height * zoom));
    }

    /** Currently selected skill, or null. Package-private for tests. */
    Skill selectedSkill() {
        return selectedName == null ? null : library.find(selectedName).orElse(null);
    }

    /** Reloads skill rows from the library. */
    void rebuildList() {
        library.reload();
        listPanel.removeAll();
        rows.clear();
        List<Skill> skills = library.all();
        if (skills.isEmpty()) {
            JLabel empty = new JLabel("No skills found. Click New skill to create one.");
            empty.setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_4));
            listPanel.add(empty);
            selectedName = null;
        } else {
            boolean keepSelection = selectedName != null
                    && skills.stream().anyMatch(s -> s.name().equals(selectedName));
            if (!keepSelection) {
                selectedName = skills.get(0).name();
            }
            for (Skill skill : skills) {
                SkillRow row = new SkillRow(skill);
                rows.add(row);
                listPanel.add(row);
            }
            listPanel.add(Box.createVerticalGlue());
        }
        updateRowSelection();
        listPanel.revalidate();
        listPanel.repaint();
    }

    private void updateRowSelection() {
        for (SkillRow row : rows) {
            row.setSelected(row.skill.name().equals(selectedName));
        }
        Skill selected = selectedSkill();
        if (selected == null) {
            editOrDuplicateButton.setText("Edit\u2026");
            editOrDuplicateButton.setEnabled(false);
            deleteButton.setEnabled(false);
        } else if (selected.builtin()) {
            editOrDuplicateButton.setText("Duplicate\u2026");
            editOrDuplicateButton.setEnabled(true);
            deleteButton.setEnabled(false);
        } else {
            editOrDuplicateButton.setText("Edit\u2026");
            editOrDuplicateButton.setEnabled(true);
            deleteButton.setEnabled(true);
        }
    }

    private void onNew() {
        SkillEditDialog dialog = SkillEditDialog.forNew(this, library);
        dialog.setVisible(true);
        if (dialog.wasSaved()) {
            errorLabel.setText(" ");
            rebuildList();
        }
    }

    private void onEditOrDuplicate() {
        Skill selected = selectedSkill();
        if (selected == null) {
            return;
        }
        SkillEditDialog dialog = selected.builtin()
                ? SkillEditDialog.forDuplicate(this, library, selected)
                : SkillEditDialog.forEdit(this, library, selected);
        dialog.setVisible(true);
        if (dialog.wasSaved()) {
            errorLabel.setText(" ");
            rebuildList();
        }
    }

    private void onDelete() {
        Skill selected = selectedSkill();
        if (selected == null || selected.builtin()) {
            return;
        }
        if (DsConfirm.ask(this, "Delete skill",
                "Delete skill \"" + selected.name() + "\" and its folder on disk?",
                "Delete", "Cancel", true)) {
            if (!library.deleteUserSkill(selected.name())) {
                errorLabel.setText("Could not delete skill — check the log and try again.");
                return;
            }
            errorLabel.setText(" ");
            selectedName = null;
            rebuildList();
        }
    }

    private void onOpenFolder() {
        try {
            Files.createDirectories(library.dir());
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                DsToast.info(this, "Folder: " + library.dir());
                return;
            }
            Desktop.getDesktop().open(library.dir().toFile());
        } catch (IOException | RuntimeException e) {
            errorLabel.setText("Could not open folder: " + library.dir());
        }
    }

    /** Text link to the online directory of skills to copy or download. */
    private final class DirectoryLink extends QuietButton {
        DirectoryLink() {
            super("Browse more skills on jmeter.ai");
            bodyFont();
            setForeground(ThemeColors.accentText());
            setIcon(new ZoomIcon(ActionIcons.externalLink(UiTokens.SPACE_3)));
            setHorizontalTextPosition(SwingConstants.LEADING);
            setIconTextGap(UiTokens.SPACE_2);
            setToolTipText(Constants.SKILLS_DIRECTORY_LINK);
            getAccessibleContext().setAccessibleName(getText() + " (opens in your browser)");
            // Enter would otherwise press the default button, Close, in look and feels where it ignores focus.
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0, false), "pressed");
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0, true), "released");
            addActionListener(e -> AiChatPanel.openLink(
                    SkillsDialog.this, Constants.SKILLS_DIRECTORY_LINK, "skills directory"));
        }

        @Override public void updateUI() {
            super.updateUI();
            setForeground(ThemeColors.accentText());
        }
    }

    private final class SkillRow extends JPanel {
        final Skill skill;
        final DsCheckBox toggle;
        private final JLabel nameLabel;
        private final JLabel originLabel;
        private final JLabel refsLabel;
        private final JLabel descLabel;
        private boolean selected;

        SkillRow(Skill skill) {
            this.skill = skill;
            setLayout(new BorderLayout(UiTokens.SPACE_2, 0));
            setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_2, UiTokens.SPACE_3, UiTokens.SPACE_2, UiTokens.SPACE_3));
            setAlignmentX(LEFT_ALIGNMENT);

            toggle = new DsCheckBox("", skill.enabled());
            toggle.setOpaque(false);
            toggle.getAccessibleContext().setAccessibleName("Enable skill " + skill.name());
            toggle.addFocusListener(new java.awt.event.FocusAdapter() {
                @Override public void focusGained(java.awt.event.FocusEvent e) {
                    selectedName = skill.name();
                    updateRowSelection();
                }
            });
            toggle.addActionListener(e -> {
                if (!library.setEnabled(skill.name(), toggle.isSelected())) {
                    toggle.setSelected(!toggle.isSelected());
                    errorLabel.setText("Could not save skill state.");
                } else {
                    errorLabel.setText(" ");
                }
            });
            add(toggle, BorderLayout.WEST);

            JPanel text = new JPanel();
            text.setOpaque(false);
            text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));

            JPanel titleLine = new JPanel();
            titleLine.setOpaque(false);
            titleLine.setLayout(new BoxLayout(titleLine, BoxLayout.X_AXIS));
            titleLine.setAlignmentX(LEFT_ALIGNMENT);
            nameLabel = new JLabel(skill.name());
            titleLine.add(nameLabel);
            titleLine.add(Box.createHorizontalStrut(UiTokens.SPACE_2));
            originLabel = new JLabel(skill.builtin() ? "Built-in" : "Custom");
            titleLine.add(originLabel);
            if (!skill.referenceFiles().isEmpty()) {
                titleLine.add(Box.createHorizontalStrut(UiTokens.SPACE_2));
                refsLabel = new JLabel(skill.referenceFiles().size()
                        + (skill.referenceFiles().size() == 1 ? " reference" : " references"));
                titleLine.add(refsLabel);
            } else {
                refsLabel = null;
            }
            titleLine.add(Box.createHorizontalGlue());
            text.add(titleLine);
            text.add(Box.createVerticalStrut(UiTokens.SPACE_1 / 2));

            descLabel = new JLabel(skill.preview());
            descLabel.setToolTipText(skill.preview());
            descLabel.setAlignmentX(LEFT_ALIGNMENT);
            text.add(descLabel);
            add(text, BorderLayout.CENTER);

            MouseAdapter selectHandler = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    selectedName = skill.name();
                    updateRowSelection();
                    if (e.getClickCount() == 2) {
                        onEditOrDuplicate();
                    }
                }
            };
            addMouseListener(selectHandler);
            text.addMouseListener(selectHandler);
            titleLine.addMouseListener(selectHandler);
            nameLabel.addMouseListener(selectHandler);
            descLabel.addMouseListener(selectHandler);
            applyColors();
        }

        @Override public Dimension getMaximumSize() {
            Dimension pref = getPreferredSize();
            return new Dimension(Integer.MAX_VALUE, pref.height);
        }

        void setSelected(boolean selected) {
            this.selected = selected;
            applyColors();
        }

        private void applyColors() {
            java.awt.Color bg = selected ? ThemeColors.selectedBackground() : ThemeColors.surface();
            setOpaque(selected);
            setBackground(bg);
            if (nameLabel != null) {
                java.awt.Font baseFont = UIManager.getFont("Label.font");
                if (baseFont == null) {
                    baseFont = nameLabel.getFont();
                }
                nameLabel.setForeground(ThemeColors.foreground());
                if (baseFont != null) {
                    nameLabel.setFont(UiTokens.label(baseFont));
                }
                java.awt.Font caption = baseFont == null ? null : UiTokens.caption(baseFont);
                originLabel.setForeground(ThemeColors.secondaryText(bg));
                if (caption != null) {
                    originLabel.setFont(caption);
                }
                if (refsLabel != null) {
                    refsLabel.setForeground(ThemeColors.secondaryText(bg));
                    if (caption != null) {
                        refsLabel.setFont(caption);
                    }
                }
                descLabel.setForeground(ThemeColors.secondaryText(bg));
                if (caption != null) {
                    descLabel.setFont(caption);
                }
            }
            repaint();
        }

        @Override public void updateUI() {
            super.updateUI();
            applyColors();
        }
    }
}
