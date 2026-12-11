package org.qainsights.jmeter.ai.gui.ds;

import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

final class DsDialogTestSupport {

    private DsDialogTestSupport() {
    }

    static <T> T show(String title, Supplier<T> operation, Consumer<DsDialog> resolve) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation::get);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        int[] attempts = {0};
        Timer watcher = new Timer(20, event -> {
            Optional<DsDialog> active = Arrays.stream(Window.getWindows())
                    .filter(Window::isShowing)
                    .filter(DsDialog.class::isInstance)
                    .map(DsDialog.class::cast)
                    .filter(window -> title.equals(window.getTitle()))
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
                failure.set(new AssertionError("Dialog did not open: " + title));
            }
        });
        watcher.setRepeats(true);
        SwingUtilities.invokeLater(watcher::start);
        SwingUtilities.invokeLater(task);

        T result = task.get(5, TimeUnit.SECONDS);
        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
        return result;
    }

    static DsButton button(Container root, String label) {
        for (Component child : root.getComponents()) {
            if (child instanceof DsButton button && label.equals(button.getText())) {
                return button;
            }
            if (child instanceof Container nested) {
                DsButton found = button(nested, label);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    static <T extends Component> T component(Container root, Class<T> type) {
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) {
                return type.cast(child);
            }
            if (child instanceof Container nested) {
                T found = component(nested, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    static void pressEscape(DsDialog dialog) {
        KeyStroke escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
        Object binding = dialog.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(escape);
        if (binding == null) {
            throw new AssertionError("Dialog does not bind Escape");
        }
        Action action = dialog.getRootPane().getActionMap().get(binding);
        if (action == null) {
            throw new AssertionError("Dialog does not have an Escape action");
        }
        action.actionPerformed(new ActionEvent(dialog, ActionEvent.ACTION_PERFORMED, "escape"));
    }
}
