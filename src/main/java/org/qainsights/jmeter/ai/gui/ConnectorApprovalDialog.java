package org.qainsights.jmeter.ai.gui;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.util.Map;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.qainsights.jmeter.ai.connect.ConnectorApproval;
import org.qainsights.jmeter.ai.connect.ConnectorConfig;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** Asks the user before a connector tool that changes data runs: allow once, always allow, or refuse. */
public final class ConnectorApprovalDialog implements ConnectorApproval {

    static final int MAX_ARGUMENT_CHARS = 4000;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Supplier<Component> parent;

    public ConnectorApprovalDialog(Supplier<Component> parent) {
        this.parent = parent;
    }

    @Override
    public Decision ask(ConnectorConfig connector, String toolName, Map<String, Object> arguments) {
        if (GraphicsEnvironment.isHeadless()) {
            return Decision.DENY;
        }
        Decision[] decision = {Decision.DENY};
        Runnable show = () -> decision[0] = show(connector, toolName, arguments);
        try {
            if (SwingUtilities.isEventDispatchThread()) {
                show.run();
            } else {
                SwingUtilities.invokeAndWait(show);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.lang.reflect.InvocationTargetException e) {
            return Decision.DENY;
        }
        return decision[0];
    }

    private Decision show(ConnectorConfig connector, String toolName, Map<String, Object> arguments) {
        Component anchor = parent == null ? null : parent.get();
        Window owner = anchor == null ? null
                : anchor instanceof Window window ? window : SwingUtilities.getWindowAncestor(anchor);
        DsDialog dialog = new DsDialog(owner, "Allow " + connector.name() + " to make a change?", null, null,
                true, false);

        JLabel message = LabelUtils.plain("The agent wants to run " + toolName + " on " + connector.name()
                + " with these values:");
        message.setFont(UiTokens.body(UIManager.getFont("Label.font")));
        message.setForeground(ThemeColors.foreground());

        JTextArea values = new JTextArea(argumentText(arguments));
        values.setEditable(false);
        values.setLineWrap(true);
        values.setWrapStyleWord(true);
        values.setFont(UiTokens.mono(UIManager.getFont("Label.font")));
        values.setForeground(ThemeColors.foreground());
        values.setBackground(ThemeColors.codeBackground());
        values.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2));
        values.getAccessibleContext().setAccessibleName("Values sent to " + connector.name());
        JScrollPane scroll = DsScrollPane.style(new JScrollPane(values), true);
        scroll.setPreferredSize(new Dimension(UiTokens.CONFIRMATION_MESSAGE_MAX_WIDTH,
                UiTokens.CONTROL_HEIGHT * 5));

        DsButton deny = new DsButton("Don't allow", DsButton.Kind.OUTLINED);
        DsButton once = new DsButton("Allow once", DsButton.Kind.TONAL);
        DsButton always = new DsButton("Always allow this tool", DsButton.Kind.PRIMARY);
        Decision[] decision = {Decision.DENY};
        deny.addActionListener(event -> dialog.dispose());
        once.addActionListener(event -> {
            decision[0] = Decision.ALLOW_ONCE;
            dialog.dispose();
        });
        always.addActionListener(event -> {
            decision[0] = Decision.ALWAYS_ALLOW;
            dialog.dispose();
        });
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        footer.setOpaque(false);
        footer.add(deny);
        footer.add(once);
        footer.add(always);

        JPanel content = new JPanel(new BorderLayout(0, UiTokens.SPACE_3));
        content.setOpaque(false);
        content.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_3, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));
        content.add(message, BorderLayout.NORTH);
        content.add(scroll, BorderLayout.CENTER);
        content.add(footer, BorderLayout.SOUTH);
        dialog.bodyPanel().add(content, BorderLayout.CENTER);
        dialog.getRootPane().setDefaultButton(deny);
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        SwingUtilities.invokeLater(deny::requestFocusInWindow);
        dialog.setVisible(true);
        return decision[0];
    }

    static String argumentText(Map<String, Object> arguments) {
        String text;
        try {
            text = MAPPER.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(arguments == null ? Map.of() : arguments);
        } catch (Exception e) {
            text = String.valueOf(arguments);
        }
        return text.length() <= MAX_ARGUMENT_CHARS ? text
                : text.substring(0, MAX_ARGUMENT_CHARS) + "\n... " + (text.length() - MAX_ARGUMENT_CHARS)
                        + " more characters";
    }
}
