package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsDescription;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.UserPropertiesWriter;

/**
 * Configuration dialog for the unified Command Center (Super Key): open mode (Blank / Recent /
 * Expanded), dialog style, width, custom global shortcut recorder, toolbar button toggle, and aliases.
 */
final class CommandCenterSettingsDialog extends DsDialog {

    private final Path propertiesPath;
    private final FieldComboBox<CommandCenterConfig.OpenMode> openModeCombo;
    private final FieldComboBox<CommandCenterConfig.DialogStyle> styleCombo;
    private final FieldComboBox<CommandCenterConfig.SuperKeyWidth> widthCombo;
    private final JTextField shortcutField;
    private final JCheckBox toolbarBox;
    private final JTextField aliasesField;
    private String capturedShortcutProp;

    CommandCenterSettingsDialog(Window owner, Path propertiesPath) {
        super(owner, "Super Key", "Customize launcher behavior, shortcut, design, width, and aliases",
                SettingsIcon.SEARCH, false, false);
        this.propertiesPath = propertiesPath;
        this.capturedShortcutProp = AiConfig.getProperty(CommandCenterConfig.SHORTCUT_KEY, "").trim();

        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);

        // 1. On open mode
        openModeCombo = new FieldComboBox<>(CommandCenterConfig.OpenMode.values(), m -> m.label);
        openModeCombo.setSelectedItem(CommandCenterConfig.openMode());
        openModeCombo.getAccessibleContext().setAccessibleName("On open");
        addFormRow(form, fieldRow("On open",
                "Open as a blank launcher, with recent items, or fully expanded.",
                new DsField(openModeCombo)));

        // 2. Design style (Floating, Pill, Sharp)
        styleCombo = new FieldComboBox<>(CommandCenterConfig.DialogStyle.values(), s -> s.label);
        styleCombo.setSelectedItem(CommandCenterConfig.dialogStyle());
        styleCombo.getAccessibleContext().setAccessibleName("Design");
        addFormRow(form, fieldRow("Design",
                "Visual style for Super Key (Floating, Pill, or Sharp).",
                new DsField(styleCombo)));

        // 3. Width (Compact, Default, Wide)
        widthCombo = new FieldComboBox<>(CommandCenterConfig.SuperKeyWidth.values(), w -> w.label);
        widthCombo.setSelectedItem(CommandCenterConfig.superKeyWidth());
        widthCombo.getAccessibleContext().setAccessibleName("Width");
        addFormRow(form, fieldRow("Width",
                "How wide Super Key opens. It shrinks to fit a narrower JMeter window.",
                new DsField(widthCombo)));

        // 4. Global shortcut recorder
        boolean isMac = FeatherWandToolbar.isMac();
        shortcutField = new JTextField(10);
        shortcutField.setEditable(false);
        shortcutField.setFont(UiTokens.mono(shortcutField.getFont()));
        shortcutField.setText(CommandCenterConfig.formatShortcut(CommandCenterConfig.globalShortcut(), isMac));
        shortcutField.setToolTipText("Click and press any modifier + key combination (for example Ctrl+K or Alt+Space)");
        shortcutField.getAccessibleContext().setAccessibleName("Global shortcut");
        shortcutField.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                int code = e.getKeyCode();
                if (code == KeyEvent.VK_CONTROL || code == KeyEvent.VK_SHIFT
                        || code == KeyEvent.VK_ALT || code == KeyEvent.VK_META
                        || code == KeyEvent.VK_ESCAPE || code == KeyEvent.VK_TAB) {
                    return;
                }
                int mods = e.getModifiersEx() & (InputEvent.CTRL_DOWN_MASK | InputEvent.META_DOWN_MASK
                        | InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);
                if (mods == 0) {
                    return;
                }
                KeyStroke stroke = KeyStroke.getKeyStroke(code, mods);
                PanelShortcut taken = PanelShortcut.using(stroke);
                if (taken != null) {
                    e.consume();
                    DsToast.error(CommandCenterSettingsDialog.this, taken.keyText() + " is already "
                            + taken.label() + " in Feather Wand. Choose another key.");
                } else if (stroke != null) {
                    capturedShortcutProp = CommandCenterConfig.EXACT_SHORTCUT_PREFIX
                            + CommandCenterConfig.toPropertyString(stroke);
                    shortcutField.setText(CommandCenterConfig.formatShortcut(stroke, isMac));
                    e.consume();
                }
            }
        });
        DsButton resetShortcut = new DsButton("Reset", DsButton.Kind.OUTLINED).compact();
        resetShortcut.addActionListener(e -> {
            capturedShortcutProp = CommandCenterConfig.toPropertyString(
                    CommandCenterConfig.defaultShortcut(isMac));
            shortcutField.setText(CommandCenterConfig.formatShortcut(
                    CommandCenterConfig.defaultShortcut(isMac), isMac));
        });
        JPanel shortcutRow = new JPanel(new FlowLayout(FlowLayout.TRAILING, UiTokens.SPACE_2, 0));
        shortcutRow.setOpaque(false);
        shortcutRow.add(new DsField(shortcutField));
        shortcutRow.add(resetShortcut);
        addFormRow(form, fieldRow("Global shortcut",
                "Click the box and press a key combination to customize the shortcut.",
                shortcutRow));

        // 5. Toolbar button toggle
        toolbarBox = new DsCheckBox();
        toolbarBox.setSelected(CommandCenterConfig.isToolbarButtonEnabled());
        toolbarBox.getAccessibleContext().setAccessibleName("Show toolbar button");
        addFormRow(form, fieldRow("Toolbar button",
                "Show the quick-launch search icon on JMeter's main toolbar.",
                toolbarBox));

        // 6. Custom aliases
        aliasesField = new JTextField(16);
        aliasesField.setText(AiConfig.getProperty(CommandCenterConfig.ALIASES_KEY, "").trim());
        aliasesField.setToolTipText("Semicolon-separated alias,target pairs (e.g. tg,thread group;api,http request)");
        aliasesField.getAccessibleContext().setAccessibleName("Custom search aliases");
        addFormRow(form, fieldRow("Custom aliases",
                "Semicolon-separated alias,target pairs merged with built-in shorthands (tg, http, csv, vrt…).",
                new DsField(aliasesField)));
        GridBagConstraints glueConstraints = new GridBagConstraints();
        glueConstraints.gridx = 0;
        glueConstraints.gridy = form.getComponentCount();
        glueConstraints.weighty = 1;
        glueConstraints.fill = GridBagConstraints.BOTH;
        form.add(Box.createVerticalGlue(), glueConstraints);

        DsButton cancel = new DsButton("Cancel", DsButton.Kind.OUTLINED).compact();
        cancel.addActionListener(e -> dispose());
        DsButton save = new DsButton("Save", DsButton.Kind.PRIMARY).compact();
        save.addActionListener(e -> saveAndClose());

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        footer.setOpaque(false);
        footer.add(cancel);
        footer.add(save);

        JPanel content = new JPanel(new BorderLayout(0, UiTokens.SPACE_3));
        content.setOpaque(false);
        content.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));
        content.add(statsSummaryStrip(), BorderLayout.NORTH);
        content.add(form, BorderLayout.CENTER);
        content.add(footer, BorderLayout.SOUTH);

        bodyPanel().add(content, BorderLayout.CENTER);
        getRootPane().setDefaultButton(save);
        setMinimumSize(new Dimension(440, 340));
        pack();
        int maxW = Math.round(520 * UiTokens.zoom());
        // Wrapped descriptions only know their required height after the real width is allocated.
        // Repack against the width-capped size so all rows fit instead of being compressed away.
        for (int pass = 0; pass < 3; pass++) {
            validate();
            Dimension preferred = getPreferredSize();
            int width = Math.min(maxW, Math.max(440, preferred.width));
            int height = Math.max(340, preferred.height);
            if (getWidth() == width && getHeight() == height) {
                break;
            }
            setSize(width, height);
        }
        centerOnOwnerWhenOpened();
    }

    private static void addFormRow(JPanel form, JComponent row) {
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = 0;
        constraints.gridy = form.getComponentCount();
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.anchor = GridBagConstraints.NORTH;
        form.add(row, constraints);
    }

    private JComponent statsSummaryStrip() {
        org.qainsights.jmeter.ai.gui.ds.DsCard card = new org.qainsights.jmeter.ai.gui.ds.DsCard(
                org.qainsights.jmeter.ai.gui.ds.DsCard.Variant.SUBTLE);
        JLabel summaryLabel = new JLabel();
        summaryLabel.setFont(UiTokens.body(summaryLabel.getFont()));
        summaryLabel.setForeground(ThemeColors.foreground());

        Runnable refreshLabel = () -> {
            CommandCenterStats.Snapshot snap = CommandCenterStats.shared().snapshot();
            if (snap.totalRuns() <= 0) {
                summaryLabel.setText("Time saved: 0s \u00B7 Run actions with Super Key to track speedup");
            } else {
                summaryLabel.setText(String.format(java.util.Locale.US,
                        "%s saved \u00B7 %s \u00B7 %d actions",
                        CommandCenterStats.formatDuration(snap.totalSavedMs()),
                        CommandCenterStats.formatSpeedupPhrase(snap.speedupFactor()),
                        snap.totalRuns()));
            }
        };
        refreshLabel.run();

        DsButton viewStats = new DsButton("View stats\u2026", DsButton.Kind.OUTLINED).compact();
        viewStats.addActionListener(e ->
                new CommandCenterStatsDialog(this, CommandCenterStats.shared(), refreshLabel).setVisible(true));

        JPanel strip = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        strip.setOpaque(false);
        strip.add(summaryLabel, BorderLayout.CENTER);
        strip.add(viewStats, BorderLayout.EAST);
        card.body().add(strip, BorderLayout.CENTER);
        return card;
    }

    private static JComponent fieldRow(String titleText, String descText, JComponent control) {
        JLabel title = new JLabel(titleText);
        title.setFont(UiTokens.button(title.getFont()));
        title.setForeground(ThemeColors.foreground());

        JPanel words = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        words.setOpaque(false);
        words.add(title, BorderLayout.NORTH);
        DsDescription description = new DsDescription(descText);
        // Long one-line JTextArea preferences otherwise make the dialog pack very wide; the width cap
        // then leaves too little height for the wrapped rows. A bounded column count keeps pack honest.
        description.setColumns(24);
        words.add(description, BorderLayout.CENTER);

        JPanel right = new JPanel(new BorderLayout());
        right.setOpaque(false);
        right.add(control, BorderLayout.NORTH);

        JPanel row = new JPanel(new BorderLayout(UiTokens.SPACE_3, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(UiTokens.SPACE_3, 0, UiTokens.SPACE_3, 0)));
        row.add(words, BorderLayout.CENTER);
        row.add(right, BorderLayout.EAST);
        return row;
    }

    private void saveAndClose() {
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        if (openModeCombo.getSelectedItem() instanceof CommandCenterConfig.OpenMode mode) {
            values.put(CommandCenterConfig.OPEN_MODE_KEY, mode.value);
        }
        if (styleCombo.getSelectedItem() instanceof CommandCenterConfig.DialogStyle style) {
            values.put(CommandCenterConfig.STYLE_KEY, style.value);
        }
        if (widthCombo.getSelectedItem() instanceof CommandCenterConfig.SuperKeyWidth width) {
            values.put(CommandCenterConfig.WIDTH_KEY, width.value);
        }
        values.put(CommandCenterConfig.SHORTCUT_KEY, capturedShortcutProp);
        values.put(CommandCenterConfig.TOOLBAR_KEY, Boolean.toString(toolbarBox.isSelected()));
        values.put(CommandCenterConfig.ALIASES_KEY, aliasesField.getText().trim());

        LinkedHashMap<String, String> previousRuntime = new LinkedHashMap<>();
        for (String key : values.keySet()) {
            previousRuntime.put(key, CommandCenterConfig.runtimeProperty(key));
        }

        try {
            UserPropertiesWriter.apply(propertiesPath, values);
            CommandCenterController controller = CommandCenterController.current();
            if (controller != null) {
                controller.reloadBindings();
            } else {
                CommandCenterController.syncSearchMenuItem(CommandCenterConfig.isEnabled());
            }
            dispose();
        } catch (IOException ex) {
            previousRuntime.forEach(CommandCenterConfig::restoreRuntimeProperty);
            DsToast.error(this, "Could not save Super Key preferences to user.properties:\n" + ex.getMessage());
        }
    }

    FieldComboBox<CommandCenterConfig.OpenMode> openModeCombo() {
        return openModeCombo;
    }

    FieldComboBox<CommandCenterConfig.DialogStyle> styleCombo() {
        return styleCombo;
    }

    FieldComboBox<CommandCenterConfig.SuperKeyWidth> widthCombo() {
        return widthCombo;
    }

    JTextField shortcutField() {
        return shortcutField;
    }

    JCheckBox toolbarBox() {
        return toolbarBox;
    }

    JTextField aliasesField() {
        return aliasesField;
    }

    void triggerSaveForTest() {
        saveAndClose();
    }
}
