package org.qainsights.jmeter.ai.gui.ds;

import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JRootPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DsButtonTest {

    @Test
    void defaultButtonsKeepTheirDesignSystemForegrounds() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (DsButton.Kind kind : DsButton.Kind.values()) {
                DsButton button = new DsButton("Action", kind);
                var foreground = button.getForeground();
                JRootPane rootPane = new JRootPane();
                rootPane.getContentPane().add(button);

                rootPane.setDefaultButton(button);

                assertSame(button, rootPane.getDefaultButton());
                assertFalse(button.isDefaultButton());
                assertEquals(foreground, button.getForeground());
            }
        });
    }

    @Test
    void enterStillActivatesTheRootPaneDefaultButton() throws Exception {
        CountDownLatch activated = new CountDownLatch(1);
        SwingUtilities.invokeAndWait(() -> {
            JRootPane rootPane = new JRootPane();
            DsButton button = new DsButton("Confirm", DsButton.Kind.OUTLINED);
            rootPane.getContentPane().add(button);
            button.addActionListener(event -> activated.countDown());
            rootPane.setDefaultButton(button);

            KeyStroke enter = KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0);
            Object binding = rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(enter);
            assertNotNull(binding);
            Action action = rootPane.getActionMap().get(binding);
            assertNotNull(action);
            action.actionPerformed(new ActionEvent(rootPane, ActionEvent.ACTION_PERFORMED, "enter"));
        });

        assertTrue(activated.await(2, TimeUnit.SECONDS));
    }
}
