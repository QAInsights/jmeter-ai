package org.qainsights.jmeter.ai.gui.ds;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import javax.swing.BorderFactory;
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
        if (GraphicsEnvironment.isHeadless()) {
            return false;
        }

        Window owner = parent == null
                ? null
                : parent instanceof Window window ? window : SwingUtilities.getWindowAncestor(parent);
        String resolvedMessage = message == null ? "" : message;
        DsDialog dialog = new DsDialog(owner, title, null, null, true, false);
        dialog.getAccessibleContext().setAccessibleDescription(resolvedMessage);

        JPanel content = new JPanel(new BorderLayout(0, UiTokens.SPACE_4));
        content.setOpaque(false);
        content.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_3, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));

        JLabel body = new JLabel("<html><body width=\"" + UiTokens.CONFIRMATION_MESSAGE_MAX_WIDTH + "\">"
                + html(resolvedMessage) + "</body></html>");
        body.setFont(UiTokens.body(UIManager.getFont("Label.font")));
        body.setForeground(ThemeColors.foreground());
        body.setVerticalAlignment(SwingConstants.TOP);
        body.getAccessibleContext().setAccessibleName(resolvedMessage);
        content.add(body, BorderLayout.CENTER);

        DsButton cancel = new DsButton(cancelLabel, DsButton.Kind.OUTLINED).compact();
        cancel.getAccessibleContext().setAccessibleName(cancelLabel);
        DsButton confirm = new DsButton(
                confirmLabel, destructive ? DsButton.Kind.DANGER : DsButton.Kind.PRIMARY).compact();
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

    private static String html(String text) {
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .replace("\n", "<br>");
    }
}
