package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SubmissionQueueTest {
    @Test
    void waitsForTheActiveSubmissionAndDrainsInFifoOrder() {
        var queue = new SubmissionQueue<String>();
        queue.begin("first");
        queue.enqueue("second");
        queue.enqueue("third");
        assertNull(queue.next());
        assertFalse(queue.finish("second", true));
        assertTrue(queue.finish("first", true));
        assertEquals("second", queue.next());
        assertEquals("second", queue.active());
        assertNull(queue.next());
        assertTrue(queue.finish("second", true));
        assertEquals("third", queue.next());
    }

    @Test
    void stopOrErrorPausesUntilExplicitResumeAndAllowsRemovingIndividualItems() {
        var queue = new SubmissionQueue<String>();
        String first = new String("same text");
        String second = new String("same text");
        queue.begin("active");
        queue.enqueue(first);
        queue.enqueue(second);
        assertTrue(queue.finish("active", false));
        assertTrue(queue.isPaused());
        assertNull(queue.next());
        queue.remove(second);
        assertSame(first, queue.pending().get(0));
        queue.resume();
        assertSame(first, queue.next());
    }

    @Test
    void isBoundedAndDiscardingPendingDoesNotFinishTheActiveSubmission() {
        var queue = new SubmissionQueue<Integer>();
        queue.begin(-1);
        for (int i = 0; i < SubmissionQueue.LIMIT; i++) {
            queue.enqueue(i);
        }
        assertTrue(queue.isFull());
        assertThrows(IllegalStateException.class, () -> queue.enqueue(SubmissionQueue.LIMIT));
        queue.clear();
        assertFalse(queue.hasPending());
        assertEquals(-1, queue.active());
        assertNull(queue.next());
    }
}
