package org.qainsights.jmeter.ai.claudecode;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ClaudeCodePanelTest {

    @Test
    void stacksActionsAtNarrowWidthsAndReturnsThemToTheHeaderRowWhenWidened() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JPanel identity = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
            identity.add(new JComboBox<>(new String[]{"Claude Code"}));
            JLabel status = new JLabel("● Running");
            status.setFont(status.getFont().deriveFont(24f));
            identity.add(status);
            JPanel actions = new JPanel(new GridLayout(1, 0, 4, 0));
            JButton reload = new JButton("Reload");
            actions.add(reload);
            actions.add(new JButton("Context"));
            actions.add(new JButton("Restart"));
            actions.add(new JButton("Stop"));
            JPanel header = ClaudeCodePanel.layoutHeader(identity, actions);
            int wideWidth = header.getPreferredSize().width;
            JPanel terminal = new JPanel(new BorderLayout());
            terminal.add(header, BorderLayout.NORTH);

            layout(terminal, header, identity, actions, wideWidth);
            int wideHeight = header.getHeight();
            assertTrue(identity.getX() + identity.getWidth() <= actions.getX());

            layout(terminal, header, identity, actions, wideWidth - 1);
            assertTrue(header.getHeight() > wideHeight);
            assertTrue(identity.getY() + identity.getHeight() <= actions.getY());
            assertTrue(identity.contains(status.getX(), status.getY()));
            assertTrue(actions.contains(reload.getX() + reload.getWidth() - 1, reload.getY()));

            layout(terminal, header, identity, actions, wideWidth);
            assertEquals(wideHeight, header.getHeight());
            assertTrue(identity.getX() + identity.getWidth() <= actions.getX());
        });
    }

    private static void layout(JPanel terminal, JPanel header, JPanel identity, JPanel actions, int width) {
        terminal.setSize(width, 400);
        terminal.doLayout();
        header.doLayout();
        identity.doLayout();
        actions.doLayout();
    }
}
