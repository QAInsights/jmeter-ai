package org.qainsights.jmeter.ai.gui;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StreamingMarkdownControllerTest {

    @Test
    void firstTokenRendersImmediatelyAndLaterTokenGetsTrailingRender() throws Exception {
        AtomicInteger renders = new AtomicInteger();
        AtomicLong clock = new AtomicLong(1_000L);
        CountDownLatch firstRender = new CountDownLatch(1);
        CountDownLatch trailingRender = new CountDownLatch(1);
        SwingUtilities.invokeAndWait(() -> {
            StreamingMarkdownController controller = new StreamingMarkdownController(() -> {
                if (renders.incrementAndGet() == 1) {
                    firstRender.countDown();
                } else {
                    trailingRender.countDown();
                }
            }, clock::get);
            controller.onToken(1);
            assertEquals(1, renders.get());

            clock.addAndGet(10L);
            controller.onToken(2);
            assertEquals(1, renders.get());
        });

        assertTrue(firstRender.await(1, TimeUnit.SECONDS));
        assertTrue(trailingRender.await(2, TimeUnit.SECONDS));
        assertEquals(2, renders.get());
    }

    @Test
    void stopCancelsPendingTrailingRender() throws Exception {
        AtomicInteger renders = new AtomicInteger();
        AtomicLong clock = new AtomicLong(1_000L);
        StreamingMarkdownController[] controller = new StreamingMarkdownController[1];
        SwingUtilities.invokeAndWait(() -> {
            controller[0] = new StreamingMarkdownController(renders::incrementAndGet, clock::get);
            controller[0].onToken(1);
            clock.addAndGet(10L);
            controller[0].onToken(2);
            controller[0].stop();
        });

        Thread.sleep(100L);

        assertEquals(1, renders.get());
    }

    @Test
    void largeBufferUsesLongerTrailingInterval() throws Exception {
        AtomicInteger renders = new AtomicInteger();
        AtomicLong clock = new AtomicLong(1_000L);
        CountDownLatch trailingRender = new CountDownLatch(1);
        SwingUtilities.invokeAndWait(() -> {
            StreamingMarkdownController controller = new StreamingMarkdownController(() -> {
                if (renders.incrementAndGet() == 2) {
                    trailingRender.countDown();
                }
            }, clock::get);
            controller.onToken(1);
            clock.addAndGet(10L);
            controller.onToken(StreamingMarkdownController.LARGE_BUFFER_CHARS + 1);
        });

        assertFalse(trailingRender.await(100, TimeUnit.MILLISECONDS));
        assertTrue(trailingRender.await(1, TimeUnit.SECONDS));
        assertEquals(2, renders.get());
    }
}
