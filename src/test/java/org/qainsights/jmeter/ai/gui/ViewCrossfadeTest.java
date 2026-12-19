package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.theme.MotionTokens;
import org.qainsights.jmeter.ai.utils.AiConfig;

import javax.swing.JFrame;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

class ViewCrossfadeTest {

    @Test
    void reducedMotionRunsChangeSynchronouslyWithoutOverlay() throws Exception {
        JFrame frame = createFrame();
        AtomicBoolean changed = new AtomicBoolean();
        try {
            boolean result = runWithMotionSetting(frame, true, () -> {
                changed.set(true);
                return true;
            });

            assertTrue(result);
            assertTrue(changed.get());
            assertEquals(0, componentsInDragLayer(frame));
        } finally {
            dispose(frame);
        }
    }

    @Test
    void animatedRunAddsOverlayAndRemovesItAfterFade() throws Exception {
        JFrame frame = createFrame();
        try {
            assertTrue(runWithMotionSetting(frame, false, () -> true));
            assertTrue(isFading(frame));
            assertEquals(1, componentsInDragLayer(frame));

            waitForEdtTimer(400);

            assertFalse(isFading(frame));
            assertEquals(0, componentsInDragLayer(frame));
        } finally {
            dispose(frame);
        }
    }

    @Test
    void rejectedChangeRemovesOverlayImmediately() throws Exception {
        JFrame frame = createFrame();
        try {
            assertFalse(runWithMotionSetting(frame, false, () -> false));
            assertFalse(isFading(frame));
            assertEquals(0, componentsInDragLayer(frame));
        } finally {
            dispose(frame);
        }
    }

    @Test
    void repeatedRunsLeaveOnlyOneOverlay() throws Exception {
        JFrame frame = createFrame();
        try {
            assertTrue(runWithMotionSetting(frame, false, () -> true));
            assertTrue(runWithMotionSetting(frame, false, () -> true));
            assertTrue(isFading(frame));
            assertEquals(1, componentsInDragLayer(frame));

            waitForEdtTimer(400);

            assertFalse(isFading(frame));
            assertEquals(0, componentsInDragLayer(frame));
        } finally {
            dispose(frame);
        }
    }

    private static JFrame createFrame() throws Exception {
        AtomicReference<JFrame> result = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            frame.setContentPane(new JPanel());
            frame.setSize(420, 300);
            frame.setVisible(true);
            frame.validate();
            result.set(frame);
        });
        return result.get();
    }

    private static boolean runWithMotionSetting(
            JFrame frame, boolean reduceMotion, BooleanSupplier change) throws Exception {
        AtomicBoolean result = new AtomicBoolean();
        SwingUtilities.invokeAndWait(() -> {
            try (var config = mockStatic(AiConfig.class)) {
                config.when(() -> AiConfig.getProperty(MotionTokens.REDUCE_MOTION_KEY, "false"))
                        .thenReturn(Boolean.toString(reduceMotion));
                result.set(ViewCrossfade.run(frame, change));
            }
        });
        return result.get();
    }

    private static int componentsInDragLayer(JFrame frame) throws Exception {
        AtomicReference<Integer> count = new AtomicReference<>();
        SwingUtilities.invokeAndWait(
                () -> count.set(frame.getLayeredPane().getComponentsInLayer(JLayeredPane.DRAG_LAYER).length));
        return count.get();
    }

    private static boolean isFading(JFrame frame) throws Exception {
        AtomicBoolean fading = new AtomicBoolean();
        SwingUtilities.invokeAndWait(() -> fading.set(ViewCrossfade.isFading(frame)));
        return fading.get();
    }

    private static void waitForEdtTimer(int delayMillis) throws Exception {
        CountDownLatch elapsed = new CountDownLatch(1);
        SwingUtilities.invokeAndWait(() -> {
            Timer timer = new Timer(delayMillis, event -> {
                ((Timer) event.getSource()).stop();
                elapsed.countDown();
            });
            timer.setRepeats(false);
            timer.start();
        });
        assertTrue(elapsed.await(2, TimeUnit.SECONDS));
    }

    private static void dispose(JFrame frame) throws Exception {
        SwingUtilities.invokeAndWait(frame::dispose);
    }
}
