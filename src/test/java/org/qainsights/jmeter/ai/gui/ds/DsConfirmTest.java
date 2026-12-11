package org.qainsights.jmeter.ai.gui.ds;

import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class DsConfirmTest {

    @Test
    void htmlPreservesWhitespaceAndEscapesMarkup() {
        assertEquals("a &nbsp;b", DsConfirm.html("a  b"));
        assertEquals("a &nbsp;&nbsp;b", DsConfirm.html("a   b"));
        assertEquals("&nbsp;x", DsConfirm.html(" x"));
        assertEquals("x<br>&nbsp;y", DsConfirm.html("x\n y"));
        assertEquals("a&lt;b &amp; c", DsConfirm.html("a<b & c"));
        assertEquals("a&nbsp;&nbsp;&nbsp;&nbsp;b", DsConfirm.html("a\tb"));
    }

    @Test
    void confirmAndCancelButtonsHaveTheExpectedKindsLabelsAndDefault() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());

        assertTrue(askAndResolve(false, dialog -> {
            assertEquals("Confirm action", dialog.getTitle());
            assertEquals("Confirm", findButton(dialog, "Confirm").getText());
            assertEquals("Cancel", findButton(dialog, "Cancel").getText());
            assertEquals(DsButton.Kind.PRIMARY, findButton(dialog, "Confirm").kind());
            assertEquals(DsButton.Kind.OUTLINED, findButton(dialog, "Cancel").kind());
            assertEquals("Confirm", dialog.getRootPane().getDefaultButton().getText());
            assertEquals("The action message", dialog.getAccessibleContext().getAccessibleDescription());
            findButton(dialog, "Confirm").doClick(0);
        }));

        assertFalse(askAndResolve(true, dialog -> {
            assertEquals(DsButton.Kind.DANGER, findButton(dialog, "Confirm").kind());
            assertEquals(DsButton.Kind.OUTLINED, findButton(dialog, "Cancel").kind());
            assertEquals("Cancel", dialog.getRootPane().getDefaultButton().getText());
            findButton(dialog, "Cancel").doClick(0);
        }));
    }

    @Test
    void escapeClosesWithoutConfirming() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());

        assertFalse(askAndResolve(true, dialog -> {
            KeyStroke escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
            Object binding = dialog.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(escape);
            assertNotNull(binding);
            Action action = dialog.getRootPane().getActionMap().get(binding);
            assertNotNull(action);
            action.actionPerformed(new ActionEvent(dialog, ActionEvent.ACTION_PERFORMED, "escape"));
        }));
    }

    @Test
    void bodyOverloadUsesTheProvidedComponentAndDefaultsDestructiveActionToCancel() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        JPanel body = new JPanel();

        assertFalse(askBodyAndResolve(body, dialog -> {
            assertEquals("Confirm action", dialog.getTitle());
            assertTrue(SwingUtilities.isDescendingFrom(body, dialog.bodyPanel()));
            assertEquals("Cancel", dialog.getRootPane().getDefaultButton().getText());
            assertEquals(DsButton.Kind.DANGER, findButton(dialog, "Proceed").kind());
            findButton(dialog, "Cancel").doClick(0);
        }));
    }

    private static boolean askAndResolve(boolean destructive, Consumer<DsDialog> resolve) throws Exception {
        return resolve(new FutureTask<>(
                () -> DsConfirm.ask(null, "Confirm action", "The action message", "Confirm", "Cancel", destructive)),
                resolve);
    }

    private static boolean askBodyAndResolve(JComponent body, Consumer<DsDialog> resolve) throws Exception {
        return resolve(new FutureTask<>(
                () -> DsConfirm.ask(null, "Confirm action", body, "Proceed", "Cancel", true)), resolve);
    }

    private static boolean resolve(FutureTask<Boolean> ask, Consumer<DsDialog> resolve) throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        int[] attempts = {0};
        Timer watcher = new Timer(20, event -> {
            Optional<DsDialog> active = Arrays.stream(Window.getWindows())
                    .filter(Window::isShowing)
                    .filter(DsDialog.class::isInstance)
                    .map(DsDialog.class::cast)
                    .filter(window -> "Confirm action".equals(window.getTitle()))
                    .findFirst();
            if (active.isPresent()) {
                ((Timer) event.getSource()).stop();
                DsDialog dialog = active.get();
                try {
                    resolve.accept(dialog);
                } catch (Throwable throwable) {
                    failure.set(throwable);
                } finally {
                    if (dialog.isShowing()) {
                        dialog.dispose();
                    }
                }
            } else if (++attempts[0] >= 100) {
                ((Timer) event.getSource()).stop();
                failure.set(new AssertionError("Confirm dialog did not open"));
            }
        });
        watcher.setRepeats(true);
        SwingUtilities.invokeLater(watcher::start);
        SwingUtilities.invokeLater(ask);

        boolean confirmed = ask.get(5, TimeUnit.SECONDS);
        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
        return confirmed;
    }

    private static DsButton findButton(java.awt.Container root, String label) {
        for (java.awt.Component child : root.getComponents()) {
            if (child instanceof DsButton button && label.equals(button.getText())) {
                return button;
            }
            if (child instanceof java.awt.Container nested) {
                DsButton found = findButton(nested, label);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
