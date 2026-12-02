package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.composer.RichComposerPane;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ComposerViewportTest {

    @Test
    void dragsResizeOnlyTheViewportAndPreserveTheDraft() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            RichComposerPane input = new RichComposerPane(1, 6, 20);
            ComposerViewport composer = new ComposerViewport(input, () -> 800);
            BorderLayout layout = (BorderLayout) composer.getLayout();
            JScrollPane scroll = (JScrollPane) layout.getLayoutComponent(BorderLayout.CENTER);
            JComponent grip = (JComponent) ((JPanel) layout.getLayoutComponent(BorderLayout.NORTH)).getComponent(0);
            int emptyHeight = scroll.getPreferredSize().height;
            String draft = "Draft\nWith\nMore\nLines";
            input.setText(draft);
            int automaticHeight = scroll.getPreferredSize().height;
            assertTrue(automaticHeight > emptyHeight);

            drag(grip, 300, 200);
            assertEquals(automaticHeight + 100, scroll.getPreferredSize().height);
            drag(grip, 200, 700);
            assertEquals(input.preferredMinimumHeight(), scroll.getPreferredSize().height);
            assertEquals(draft, input.serializedText());
        });
    }

    @Test
    void keyboardResizesAndShortPanelsClampAnExistingHeight() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            RichComposerPane input = new RichComposerPane(1, 6, 20);
            AtomicInteger heightBudget = new AtomicInteger(412);
            ComposerViewport composer = new ComposerViewport(input, heightBudget::get);
            BorderLayout layout = (BorderLayout) composer.getLayout();
            JScrollPane scroll = (JScrollPane) layout.getLayoutComponent(BorderLayout.CENTER);
            JComponent grip = (JComponent) ((JPanel) layout.getLayoutComponent(BorderLayout.NORTH)).getComponent(0);
            assertTrue(grip.isFocusable());
            int automaticHeight = scroll.getPreferredSize().height;

            drag(grip, 600, 100);
            assertEquals(400, scroll.getPreferredSize().height);
            press(grip, KeyEvent.VK_DOWN);
            int height = scroll.getPreferredSize().height;
            assertTrue(height < 400);
            press(grip, KeyEvent.VK_UP);
            assertEquals(400, scroll.getPreferredSize().height);

            heightBudget.set(187);
            assertEquals(175, scroll.getPreferredSize().height);
            heightBudget.set(412);
            assertEquals(400, scroll.getPreferredSize().height);
            press(grip, KeyEvent.VK_HOME);
            assertEquals(automaticHeight, scroll.getPreferredSize().height);
        });
    }

    private static void drag(JComponent grip, int start, int finish) {
        grip.dispatchEvent(mouse(grip, MouseEvent.MOUSE_PRESSED, start, MouseEvent.BUTTON1));
        grip.dispatchEvent(mouse(grip, MouseEvent.MOUSE_DRAGGED, finish, MouseEvent.NOBUTTON));
        grip.dispatchEvent(mouse(grip, MouseEvent.MOUSE_RELEASED, finish, MouseEvent.BUTTON1));
    }

    private static MouseEvent mouse(JComponent grip, int id, int screenY, int button) {
        return new MouseEvent(grip, id, 0L, 0, 10, 5, 100, screenY, 1, false, button);
    }

    private static void press(JComponent grip, int key) {
        KeyStroke stroke = KeyStroke.getKeyStroke(key, 0);
        Object action = grip.getInputMap(JComponent.WHEN_FOCUSED).get(stroke);
        grip.getActionMap().get(action).actionPerformed(null);
    }
}
