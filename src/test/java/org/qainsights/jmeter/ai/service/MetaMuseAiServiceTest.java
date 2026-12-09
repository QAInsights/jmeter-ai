package org.qainsights.jmeter.ai.service;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.qainsights.jmeter.ai.utils.AiConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;

/**
 * Unit tests for {@link MetaMuseAiService}.
 */
@ExtendWith(MockitoExtension.class)
class MetaMuseAiServiceTest {

    private MetaMuseAiService metaService;
    private static MockedStatic<AiConfig> aiConfigMockedStatic;

    @BeforeAll
    static void setUpAll() {
        aiConfigMockedStatic = mockStatic(AiConfig.class);
        aiConfigMockedStatic.when(() -> AiConfig.getProperty(anyString(), anyString()))
                .thenAnswer(invocation -> {
                    String key = invocation.getArgument(0);
                    String defaultValue = invocation.getArgument(1);
                    if (key.equals("meta.api.key")) return "test-api-key";
                    if (key.equals("meta.base.url")) return "http://127.0.0.1:1";
                    if (key.equals("meta.default.model")) return "muse-spark-1.1";
                    if (key.equals("meta.temperature")) return "0.7";
                    if (key.equals("meta.max.tokens")) return "4096";
                    if (key.equals("meta.max.history.size")) return "10";
                    if (key.equals("meta.system.prompt")) return "You are a test assistant.";
                    return defaultValue;
                });
    }

    @AfterAll
    static void tearDownAll() {
        if (aiConfigMockedStatic != null) {
            aiConfigMockedStatic.close();
        }
    }

    @BeforeEach
    void setUp() {
        metaService = new MetaMuseAiService(
                null, "http://127.0.0.1:1", "muse-spark-1.1",
                0.7f, 10, 4096L, "You are a test assistant.");
    }

    @Test
    void testGetName() {
        assertEquals("Meta Muse", metaService.getName());
    }

    @Test
    void testGetCurrentModel() {
        assertEquals("muse-spark-1.1", metaService.getCurrentModel());
    }

    @Test
    void testSetModel() {
        metaService.setModel("muse-spark-2");
        assertEquals("muse-spark-2", metaService.getCurrentModel());
    }

    @Test
    void testGetClient() {
        assertNull(metaService.getClient());
    }

    @Test
    void testGenerateResponseNullClient() {
        List<String> conversation = List.of("Hello");
        String response = metaService.generateResponse(conversation);
        assertTrue(response.startsWith("Error:"));
    }

    @Test
    void testGenerateResponseWithModelNullClient() {
        List<String> conversation = List.of("Hello");
        String response = metaService.generateResponse(conversation, "muse-spark-1.1");
        assertTrue(response.startsWith("Error:"));
    }

    @Test
    void testGenerateStreamResponseNullClient() throws Exception {
        AtomicBoolean completeCalled = new AtomicBoolean(false);
        CompletableFuture<Exception> failure = new CompletableFuture<>();
        Runnable cancelHandle = metaService.generateStreamResponse(
                List.of("Hello"), "muse-spark-1.1",
                token -> {},
                () -> completeCalled.set(true),
                failure::complete);
        assertNotNull(cancelHandle);
        cancelHandle.run();
        assertFalse(completeCalled.get());
        assertEquals(MetaMuseAiService.MISSING_KEY, failure.get(5, TimeUnit.SECONDS).getMessage());
    }

    @Test
    void testGenerateResponseLargeHistory() {
        List<String> conversation = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            conversation.add("msg " + i);
        }
        String response = metaService.generateResponse(conversation);
        assertTrue(response.startsWith("Error:"));
    }

    @Test
    void testGenerateResponseErrorFiltering() {
        List<String> conversation = new ArrayList<>();
        conversation.add("Hello");
        conversation.add("Error: failed");
        conversation.add("Try again");
        String response = metaService.generateResponse(conversation);
        assertTrue(response.startsWith("Error:"));
    }

    @Test
    void testSetUsageStats() {
        org.qainsights.jmeter.ai.service.usage.UsageStats stats =
                new org.qainsights.jmeter.ai.service.usage.UsageStats();
        assertDoesNotThrow(() -> metaService.setUsageStats(stats));
        // Null client returns an error before any usage can be recorded.
        String response = metaService.generateResponse(List.of("Hello"));
        assertTrue(response.startsWith("Error:"));
        assertEquals(0, stats.snapshot().calls());
    }

    @Test
    void testListModelsNullClient() {
        List<String> models = metaService.listModels();
        assertNotNull(models);
        assertTrue(models.isEmpty());
    }

    @Test
    void agentDispatchWithoutAKeyReportsCredentialFailure() {
        var error = assertThrows(ProviderCredentialsException.class,
                () -> org.qainsights.jmeter.ai.agent.JMeterAgent.forMetaMuse(metaService));
        assertEquals("credentials", org.qainsights.jmeter.ai.utils.ProviderErrors.category(error));
        assertEquals(MetaMuseAiService.MISSING_KEY, error.getMessage());
    }

    @Test
    void filtersModelsThatCannotChat() {
        assertTrue(MetaMuseAiService.isChatModel("muse-spark-1.3"));
        assertTrue(MetaMuseAiService.isChatModel("muse-ember-1.1"));
        assertFalse(MetaMuseAiService.isChatModel("muse-voice-transcribe-1.0"));
        assertFalse(MetaMuseAiService.isChatModel("muse-image-1.0"));
    }

    @Test
    void testCancelHandleIdempotent() {
        Runnable cancelHandle = metaService.generateStreamResponse(
                List.of("Hello"), "muse-spark-1.1",
                token -> {}, () -> {}, error -> {});
        cancelHandle.run();
        cancelHandle.run();
    }
}
