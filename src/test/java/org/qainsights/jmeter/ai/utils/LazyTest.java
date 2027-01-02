package org.qainsights.jmeter.ai.utils;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LazyTest {

    @Test
    void buildsOnFirstUseAndOnlyOnceAcrossThreads() throws Exception {
        AtomicInteger built = new AtomicInteger();
        Lazy<Integer> lazy = new Lazy<>(built::incrementAndGet);
        assertEquals(0, built.get());

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return lazy.get();
            }));
        }
        start.countDown();
        pool.shutdown();
        for (Future<Integer> result : results) {
            assertEquals(1, result.get(10, TimeUnit.SECONDS));
        }

        assertEquals(1, lazy.get());
        assertEquals(1, built.get());
    }

    @Test
    void keepsNullWithoutBuildingAgain() {
        AtomicInteger calls = new AtomicInteger();
        Lazy<String> missing = new Lazy<>(() -> {
            calls.incrementAndGet();
            return null;
        });
        assertNull(missing.get());
        assertNull(missing.get());
        assertEquals(1, calls.get());
    }

    @Test
    void triesAgainAfterAFailure() {
        AtomicInteger calls = new AtomicInteger();
        Lazy<String> flaky = new Lazy<>(() -> {
            if (calls.incrementAndGet() == 1) {
                throw new IllegalStateException("not yet");
            }
            return "ready";
        });
        assertThrows(IllegalStateException.class, flaky::get);
        assertEquals("ready", flaky.get());
        assertEquals("ready", flaky.get());
        assertEquals(2, calls.get());
    }
}
