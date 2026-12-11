package org.qainsights.jmeter.ai.extract;

import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Preview of the checked extractors; the user picks one, names the variable and clicks Add. */
final class ExtractThisDialog extends DsDialog {

    static final Pattern VARIABLE = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    /** What the user chose. */
    static final class Choice {
        final ExtractorSuggestion suggestion;
        final String variableName;
        final boolean replaceLaterUses;

        Choice(ExtractorSuggestion suggestion, String variableName, boolean replaceLaterUses) {
            this.suggestion = suggestion;
            this.variableName = variableName;
            this.replaceLaterUses = replaceLaterUses;
        }
    }

    private Choice choice;

    private ExtractThisDialog(Window owner, String value, String samplerName,
            List<ExtractorSuggestion> suggestions, List<String> laterUseNames) {
        super(owner,
                "Extract " + quote(abbreviate(value, 48)) + " from " + quote(samplerName),
                "Each option below was run against the real response and returns exactly this value.",
                null,
                true,
                false);
        JPanel content = new JPanel(new BorderLayout(0, UiTokens.SPACE_3));
        content.setOpaque(false);
        content.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));

        JTextField variable = new JTextField(suggestions.get(0).variableName(), 22);
        JCheckBox replace = new DsCheckBox();
        boolean[] edited = {false};
        boolean[] updatingProgrammatically = {false};

        ButtonGroup group = new ButtonGroup();
        List<JRadioButton> radios = new ArrayList<>();
        JPanel options = new JPanel();
        options.setOpaque(false);
        options.setLayout(new BoxLayout(options, BoxLayout.Y_AXIS));
        for (ExtractorSuggestion s : suggestions) {
            JRadioButton radio = new JRadioButton("<html><b>" + html(s.type().label()) + "</b>&nbsp;&nbsp;<code>"
                    + html(abbreviate(s.describe(), 90)) + "</code></html>");
            radio.setOpaque(false);
            radio.addActionListener(e -> {
                if (!edited[0]) {
                    updatingProgrammatically[0] = true;
                    try {
                        variable.setText(s.variableName());
                    } finally {
                        updatingProgrammatically[0] = false;
                    }
                }
            });
            JLabel check = new JLabel("Returns " + quote(abbreviate(value, 40)));
            check.setFont(UiTokens.caption(check.getFont()));
            check.setForeground(ThemeColors.success());
            check.setBorder(BorderFactory.createEmptyBorder(0, 26, 6, 0));
            group.add(radio);
            radios.add(radio);
            options.add(column(radio, check));
        }
        radios.get(0).setSelected(true);
        content.add(options, BorderLayout.CENTER);

        JPanel form = new JPanel();
        form.setOpaque(false);
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        JPanel nameRow = new JPanel(new FlowLayout(FlowLayout.LEFT, UiTokens.SPACE_2, 0));
        nameRow.setOpaque(false);
        JLabel varLabel = new JLabel("Variable name");
        varLabel.setFont(UiTokens.label(varLabel.getFont()));
        nameRow.add(varLabel);
        nameRow.add(new DsField(variable));
        JLabel error = new JLabel(" ");
        error.setFont(UiTokens.caption(error.getFont()));
        error.setForeground(ThemeColors.error());
        form.add(nameRow);
        form.add(error);
        if (!laterUseNames.isEmpty()) {
            Runnable relabel = () -> replace.setText("Also use ${" + variable.getText().trim() + "} in "
                    + laterUseNames.size() + (laterUseNames.size() == 1 ? " later element" : " later elements")
                    + " that hard-code this value: " + abbreviate(String.join(", ", laterUseNames), 70));
            relabel.run();
            variable.getDocument().addDocumentListener(new DocumentListener() {
                public void insertUpdate(DocumentEvent e) { relabel.run(); }
                public void removeUpdate(DocumentEvent e) { relabel.run(); }
                public void changedUpdate(DocumentEvent e) { relabel.run(); }
            });
            replace.setOpaque(false);
            replace.setToolTipText(String.join(", ", laterUseNames));
            form.add(replace);
        }
        variable.getDocument().addDocumentListener(new DocumentListener() {
            private void markEdited() {
                if (!updatingProgrammatically[0]) {
                    edited[0] = true;
                }
            }
            public void insertUpdate(DocumentEvent e) { markEdited(); }
            public void removeUpdate(DocumentEvent e) { markEdited(); }
            public void changedUpdate(DocumentEvent e) { markEdited(); }
        });

        JButton add = new DsButton("Add under " + abbreviate(samplerName, 30), DsButton.Kind.PRIMARY);
        JButton cancel = new DsButton("Cancel", DsButton.Kind.GHOST);
        add.addActionListener(e -> {
            String name = variable.getText().trim();
            if (!VARIABLE.matcher(name).matches()) {
                error.setText("Use letters, digits and _ only, starting with a letter or _.");
                return;
            }
            ExtractorSuggestion picked = suggestions.get(0);
            for (int i = 0; i < radios.size(); i++) {
                if (radios.get(i).isSelected()) {
                    picked = suggestions.get(i);
                }
            }
            choice = new Choice(picked, name, replace.isSelected());
            dispose();
        });
        cancel.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        buttons.setOpaque(false);
        buttons.add(cancel);
        buttons.add(add);
        JPanel south = new JPanel(new BorderLayout(0, UiTokens.SPACE_2));
        south.setOpaque(false);
        south.add(form, BorderLayout.CENTER);
        south.add(buttons, BorderLayout.SOUTH);
        content.add(south, BorderLayout.SOUTH);

        bodyPanel().add(content, BorderLayout.CENTER);
        getRootPane().setDefaultButton(add);
        pack();
        setLocationRelativeTo(owner);
    }

    static Choice show(Component parent, String value, String samplerName,
            List<ExtractorSuggestion> suggestions, List<String> laterUseNames) {
        Window owner = parent == null ? null : javax.swing.SwingUtilities.getWindowAncestor(parent);
        ExtractThisDialog d = new ExtractThisDialog(owner, value, samplerName, suggestions, laterUseNames);
        d.setVisible(true);
        return d.choice;
    }

    private static JPanel column(Component... parts) {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        for (Component c : parts) {
            ((javax.swing.JComponent) c).setAlignmentX(Component.LEFT_ALIGNMENT);
            p.add(c);
        }
        p.add(Box.createVerticalStrut(2));
        return p;
    }

    static String abbreviate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }

    private static String quote(String s) {
        return "\u201C" + s + "\u201D";
    }

    private static String html(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
