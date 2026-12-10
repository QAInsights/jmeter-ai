package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Container;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class QueueStripTest {
    @Test
    void laterRowsAreReachableAndCanBeRemovedInline() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var removed = new AtomicInteger();
            var resumed = new AtomicInteger();
            var cleared = new AtomicInteger();
            var strip = new QueueStrip(resumed::incrementAndGet, cleared::incrementAndGet);
            strip.update(List.of(
                    new QueueStrip.Item("one", "", () -> {}),
                    new QueueStrip.Item("two", "", () -> {}),
                    new QueueStrip.Item("three", "", () -> {}),
                    new QueueStrip.Item("four", "Agent", removed::incrementAndGet)), true, false);

            assertEquals(3, visibleRows(strip).count());
            JButton more = button(strip, "Show more queued messages");
            assertEquals("+1 more", more.getText());
            more.doClick(0);
            assertEquals(1, visibleRows(strip).count());
            JButton remove = button(strip, "Remove queued message: four · Agent");
            assertTrue(remove.isFocusable());
            remove.doClick(0);
            button(strip, "Resume queue").doClick(0);
            button(strip, "Clear queue").doClick(0);
            assertEquals(1, removed.get());
            assertEquals(1, resumed.get());
            assertEquals(1, cleared.get());
        });
    }

    private static Stream<JButton> visibleRows(QueueStrip strip) {
        return buttons(strip).filter(button -> button.getAccessibleContext().getAccessibleName()
                .startsWith("Remove queued message: "));
    }

    private static JButton button(QueueStrip strip, String name) {
        return buttons(strip).filter(button -> name.equals(button.getAccessibleContext().getAccessibleName()))
                .findFirst().orElseThrow();
    }

    private static Stream<JButton> buttons(Container root) {
        return Stream.of(root.getComponents()).filter(Component::isVisible).flatMap(component ->
                component instanceof JButton button ? Stream.of(button)
                        : component instanceof Container container ? buttons(container) : Stream.empty());
    }
}
