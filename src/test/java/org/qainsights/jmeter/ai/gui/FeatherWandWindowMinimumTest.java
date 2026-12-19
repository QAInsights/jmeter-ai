package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.Test;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.awt.Dimension;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FeatherWandWindowMinimumTest {

    @Test
    void nullMinimumSetsZeroSizeAfterClearingExistingMinimum() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            try {
                frame.setMinimumSize(new Dimension(568, 400));

                FeatherWandWindow.applyMinimum(frame, null);

                assertTrue(frame.isMinimumSizeSet());
                assertEquals(new Dimension(0, 0), frame.getMinimumSize());
            } finally {
                frame.dispose();
            }
        });
    }

    @Test
    void equalMinimumDoesNotFirePropertyChange() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            try {
                Dimension minimum = new Dimension(568, 400);
                frame.setMinimumSize(minimum);
                AtomicInteger changes = new AtomicInteger();
                frame.addPropertyChangeListener("minimumSize", event -> changes.incrementAndGet());

                FeatherWandWindow.applyMinimum(frame, new Dimension(minimum));

                assertEquals(0, changes.get());
            } finally {
                frame.dispose();
            }
        });
    }

    @Test
    void nullMinimumSetsZeroSizeWhenNoMinimumWasConfigured() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            try {
                assertFalse(frame.isMinimumSizeSet());

                FeatherWandWindow.applyMinimum(frame, null);

                assertTrue(frame.isMinimumSizeSet());
                assertEquals(new Dimension(0, 0), frame.getMinimumSize());
            } finally {
                frame.dispose();
            }
        });
    }
}
