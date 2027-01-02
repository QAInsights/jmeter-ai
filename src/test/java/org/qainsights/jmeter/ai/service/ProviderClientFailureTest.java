package org.qainsights.jmeter.ai.service;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.qainsights.jmeter.ai.utils.Lazy;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** A client is built on first use, so a failure to build it has to end that request like any other error. */
class ProviderClientFailureTest {

    private static final List<String> QUESTION = List.of("hello");

    static Stream<Arguments> providers() {
        return Stream.of(
                Arguments.of(deepseek(false), "openAiClient"),
                Arguments.of(deepseek(true), "anthropicClient"),
                Arguments.of(GoogleAiService.forApiKey("test"), "googleClient"),
                Arguments.of(new BedrockAiService(), "clients"),
                Arguments.of(new OpenRouterAiService(), "openAiClient"),
                Arguments.of(new OllamaAiService(), "ollamaClient"),
                Arguments.of(new OpenAiService(), "client"),
                Arguments.of(new ClaudeService(), "client"));
    }

    private static AiService deepseek(boolean anthropicFormat) {
        return new DeepseekAiService(null, null, anthropicFormat, "http://127.0.0.1:1", "model", 0.7f, 10, 100, "");
    }

    @ParameterizedTest
    @MethodSource("providers")
    void reportsAClientThatCannotBeBuilt(AiService service, String field) throws Exception {
        var client = service.getClass().getDeclaredField(field);
        client.setAccessible(true);
        client.set(service, new Lazy<>(() -> {
            throw new IllegalStateException("no client");
        }));

        String response = service.generateResponse(QUESTION, "model");
        assertTrue(response.startsWith("Error: ") || response.startsWith("Error generating response: "), response);

        CompletableFuture<Exception> failure = new CompletableFuture<>();
        service.generateStreamResponse(QUESTION, "model", token -> fail(), () -> fail(), failure::complete);
        assertNotNull(failure.get(10, TimeUnit.SECONDS));
    }
}
