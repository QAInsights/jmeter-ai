package org.qainsights.jmeter.ai.gui.ds;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.qainsights.jmeter.ai.gui.FieldComboBox;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** Modal design-system prompts for text or a choice from a fixed list. */
public final class DsPrompt {

    private DsPrompt() {
    }

    public static String text(Component parent, String title, String label, String initial) {
        if (GraphicsEnvironment.isHeadless()) {
            return null;
        }

        Window owner = windowAncestor(parent);
        DsDialog dialog = new DsDialog(owner, title, null, null, true, false);
        JTextField input = new JTextField(initial == null ? "" : initial, 32);
        JLabel promptLabel = DsConfirm.wrappedMessage(label);
        promptLabel.setLabelFor(input);
        input.getAccessibleContext().setAccessibleName(label);
        DsField field = new DsField(input);
        JPanel form = form(promptLabel, field);

        DsButton cancel = new DsButton("Cancel", DsButton.Kind.OUTLINED);
        cancel.getAccessibleContext().setAccessibleName("Cancel");
        DsButton ok = new DsButton("OK", DsButton.Kind.PRIMARY);
        ok.getAccessibleContext().setAccessibleName("OK");
        JPanel footer = footer(cancel, ok);
        JPanel content = content(form, footer);
        dialog.bodyPanel().add(content, BorderLayout.CENTER);
        String[] result = {null};
        cancel.addActionListener(event -> dialog.dispose());
        ok.addActionListener(event -> {
            result[0] = input.getText();
            dialog.dispose();
        });
        input.addActionListener(event -> ok.doClick());
        dialog.getRootPane().setDefaultButton(ok);
        dialog.getAccessibleContext().setAccessibleDescription(label == null ? "" : label);
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        SwingUtilities.invokeLater(input::requestFocusInWindow);
        dialog.setVisible(true);
        return result[0];
    }

    public static int choice(Component parent, String title, String message, String[] options, int initialIndex) {
        if (GraphicsEnvironment.isHeadless()) {
            return -1;
        }

        Window owner = windowAncestor(parent);
        DsDialog dialog = new DsDialog(owner, title, null, null, true, false);
        String[] resolvedOptions = options == null ? new String[0] : options;
        FieldComboBox<String> combo = new FieldComboBox<>(resolvedOptions, Function.identity());
        JLabel promptLabel = DsConfirm.wrappedMessage(message);
        promptLabel.setLabelFor(combo);
        combo.getAccessibleContext().setAccessibleName(message == null ? "" : message);
        if (initialIndex >= 0 && initialIndex < combo.getItemCount()) {
            combo.setSelectedIndex(initialIndex);
        } else {
            combo.setSelectedIndex(-1);
        }
        DsField field = new DsField(combo);
        JPanel form = form(promptLabel, field);

        DsButton cancel = new DsButton("Cancel", DsButton.Kind.OUTLINED);
        cancel.getAccessibleContext().setAccessibleName("Cancel");
        DsButton ok = new DsButton("OK", DsButton.Kind.PRIMARY);
        ok.getAccessibleContext().setAccessibleName("OK");
        JPanel content = content(form, footer(cancel, ok));
        dialog.bodyPanel().add(content, BorderLayout.CENTER);
        int[] result = {-1};
        cancel.addActionListener(event -> dialog.dispose());
        ok.addActionListener(event -> {
            result[0] = combo.getSelectedIndex();
            dialog.dispose();
        });
        dialog.getRootPane().setDefaultButton(ok);
        dialog.getAccessibleContext().setAccessibleDescription(message == null ? "" : message);
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        SwingUtilities.invokeLater(combo::requestFocusInWindow);
        dialog.setVisible(true);
        return result[0];
    }

    private static Window windowAncestor(Component parent) {
        return parent == null ? null : parent instanceof Window window
                ? window : SwingUtilities.getWindowAncestor(parent);
    }

    private static JPanel form(JComponent label, JComponent field) {
        JPanel form = new JPanel(new BorderLayout(0, UiTokens.SPACE_3));
        form.setOpaque(false);
        form.add(label, BorderLayout.NORTH);
        form.add(field, BorderLayout.CENTER);
        return form;
    }

    private static JPanel footer(DsButton cancel, DsButton confirm) {
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        footer.setOpaque(false);
        footer.add(cancel);
        footer.add(confirm);
        return footer;
    }

    private static JPanel content(JComponent form, JComponent footer) {
        JPanel content = new JPanel(new BorderLayout(0, UiTokens.SPACE_4));
        content.setOpaque(false);
        content.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_3, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));
        content.add(form, BorderLayout.CENTER);
        content.add(footer, BorderLayout.SOUTH);
        return content;
    }
}
