package org.qainsights.jmeter.ai.utils;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ModelsDiscoveryTest {
    @Test
    void blockedDiscoveryTimesOutWithoutWaitingForCollection() {
        var pool = Executors.newSingleThreadExecutor();
        var release = new CountDownLatch(1);
        try {
            var task = Models.submitDiscovery(pool, "Provider", 0, () -> {
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return List.of("late-model");
            });

            var error = assertThrows(ExecutionException.class, () -> task.future().get(5, TimeUnit.SECONDS));
            assertInstanceOf(TimeoutException.class, error.getCause());
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }
}
