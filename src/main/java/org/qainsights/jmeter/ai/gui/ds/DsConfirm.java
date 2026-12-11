package org.qainsights.jmeter.ai.gui.ds;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** A modal, accessible confirmation for decisions that change or discard user data. */
public final class DsConfirm {

    private DsConfirm() {
    }

    public static boolean ask(
            Component parent,
            String title,
            String message,
            String confirmLabel,
            String cancelLabel,
            boolean destructive) {
        String resolvedMessage = message == null ? "" : message;
        JLabel body = wrappedMessage(resolvedMessage);
        body.getAccessibleContext().setAccessibleName(resolvedMessage);
        return ask(parent, title, body, confirmLabel, cancelLabel, destructive);
    }

    public static boolean ask(
            Component parent,
            String title,
            JComponent body,
            String confirmLabel,
            String cancelLabel,
            boolean destructive) {
        if (GraphicsEnvironment.isHeadless()) {
            return false;
        }

        Window owner = parent == null
                ? null
                : parent instanceof Window window ? window : SwingUtilities.getWindowAncestor(parent);
        DsDialog dialog = new DsDialog(owner, title, null, null, true, false);
        JComponent resolvedBody = body == null ? wrappedMessage("") : body;
        if (resolvedBody.getAccessibleContext() != null) {
            String description = resolvedBody.getAccessibleContext().getAccessibleDescription();
            if (description == null || description.isBlank()) {
                description = resolvedBody.getAccessibleContext().getAccessibleName();
            }
            if (description != null && !description.isBlank()) {
                dialog.getAccessibleContext().setAccessibleDescription(description);
            }
        }

        JPanel content = new JPanel(new BorderLayout(0, UiTokens.SPACE_4));
        content.setOpaque(false);
        content.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_3, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));
        content.add(resolvedBody, BorderLayout.CENTER);

        DsButton cancel = new DsButton(cancelLabel, DsButton.Kind.OUTLINED);
        cancel.getAccessibleContext().setAccessibleName(cancelLabel);
        DsButton confirm = new DsButton(
                confirmLabel, destructive ? DsButton.Kind.DANGER : DsButton.Kind.PRIMARY);
        confirm.getAccessibleContext().setAccessibleName(confirmLabel);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        footer.setOpaque(false);
        footer.add(cancel);
        footer.add(confirm);
        content.add(footer, BorderLayout.SOUTH);
        dialog.bodyPanel().add(content, BorderLayout.CENTER);

        boolean[] confirmed = {false};
        cancel.addActionListener(event -> dialog.dispose());
        confirm.addActionListener(event -> {
            confirmed[0] = true;
            dialog.dispose();
        });

        DsButton defaultButton = destructive ? cancel : confirm;
        DsButton initialFocus = destructive ? cancel : confirm;
        dialog.getRootPane().setDefaultButton(defaultButton);
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        SwingUtilities.invokeLater(initialFocus::requestFocusInWindow);
        dialog.setVisible(true);
        return confirmed[0];
    }

    static JLabel wrappedMessage(String message) {
        String resolvedMessage = message == null ? "" : message;
        JLabel body = new JLabel("<html><body width=\"" + UiTokens.CONFIRMATION_MESSAGE_MAX_WIDTH + "\">"
                + html(resolvedMessage) + "</body></html>");
        body.setFont(UiTokens.body(UIManager.getFont("Label.font")));
        body.setForeground(ThemeColors.foreground());
        body.setVerticalAlignment(SwingConstants.TOP);
        body.getAccessibleContext().setAccessibleName(resolvedMessage);
        return body;
    }

    static String html(String text) {
        String escapedAndNormalized = text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\r\n", "\n")
                .replace('\r', '\n');
        StringBuilder html = new StringBuilder(escapedAndNormalized.length());
        boolean atLineStart = true;
        boolean previousWasSpace = false;
        for (int i = 0; i < escapedAndNormalized.length(); i++) {
            char character = escapedAndNormalized.charAt(i);
            if (character == '\n') {
                html.append("<br>");
                atLineStart = true;
                previousWasSpace = false;
            } else if (character == '\t') {
                html.append("&nbsp;&nbsp;&nbsp;&nbsp;");
                atLineStart = false;
                previousWasSpace = true;
            } else if (character == ' ') {
                html.append(atLineStart || previousWasSpace ? "&nbsp;" : " ");
                atLineStart = false;
                previousWasSpace = true;
            } else {
                html.append(character);
                atLineStart = false;
                previousWasSpace = false;
            }
        }
        return html.toString();
    }
}
