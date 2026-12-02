package org.qainsights.jmeter.ai.utils;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.service.AiServiceHolder;
import org.qainsights.jmeter.ai.service.OllamaAiService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class ModelsDiscoveryTest {
    @Test
    void submissionCompletesTheBlockedDiscoveryFutureWithATimeout() {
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

    @Test
    void interruptionStopsDiscoveryAndPreservesTheInterruptFlag() throws Exception {
        var holder = new AiServiceHolder();
        var ollama = mock(OllamaAiService.class);
        holder.setOllamaService(ollama);
        var release = new CountDownLatch(1);
        when(ollama.listModels()).thenAnswer(call -> {
            release.await();
            return List.of();
        });
        try (var config = mockStatic(AiConfig.class)) {
            config.when(() -> AiConfig.getProperty("jmeter.ai.starter.enabled", "true")).thenReturn("true");
            Thread.currentThread().interrupt();
            assertEquals(List.of(), Models.loadAllModels(holder));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
            release.countDown();
        }
    }
}
