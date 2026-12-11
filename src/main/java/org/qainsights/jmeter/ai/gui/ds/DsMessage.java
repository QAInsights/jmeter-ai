package org.qainsights.jmeter.ai.gui.ds;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** A modal design-system message for information that needs no decision. */
public final class DsMessage {

    private DsMessage() {
    }

    public static void show(Component parent, String title, Object message) {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }

        String text = message == null ? "" : String.valueOf(message);
        JComponent body = message instanceof JComponent component
                ? component
                : DsConfirm.wrappedMessage(text);
        Window owner = parent == null
                ? null
                : parent instanceof Window window ? window : SwingUtilities.getWindowAncestor(parent);
        DsDialog dialog = new DsDialog(owner, title, null, null, true, false);
        if (body.getAccessibleContext() != null) {
            String description = body.getAccessibleContext().getAccessibleDescription();
            if (description == null || description.isBlank()) {
                description = body.getAccessibleContext().getAccessibleName();
            }
            if (description != null && !description.isBlank()) {
                dialog.getAccessibleContext().setAccessibleDescription(description);
            }
        }

        JPanel content = new JPanel(new BorderLayout(0, UiTokens.SPACE_4));
        content.setOpaque(false);
        content.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_3, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));
        content.add(body, BorderLayout.CENTER);

        DsButton close = new DsButton("Close", DsButton.Kind.PRIMARY);
        close.getAccessibleContext().setAccessibleName("Close");
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        footer.setOpaque(false);
        footer.add(close);
        content.add(footer, BorderLayout.SOUTH);
        dialog.bodyPanel().add(content, BorderLayout.CENTER);
        close.addActionListener(event -> dialog.dispose());
        dialog.getRootPane().setDefaultButton(close);
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        SwingUtilities.invokeLater(close::requestFocusInWindow);
        dialog.setVisible(true);
    }
}
