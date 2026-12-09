package org.qainsights.jmeter.ai.service;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.qainsights.jmeter.ai.utils.AiConfig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;

class ProviderConnectionTesterTest {
    private final Map<String, String> properties = new HashMap<>();
    private MockedStatic<AiConfig> aiConfig;

    @BeforeEach
    void setUp() {
        aiConfig = mockStatic(AiConfig.class);
        aiConfig.when(() -> AiConfig.getProperty(anyString(), anyString())).thenAnswer(invocation ->
                properties.getOrDefault(invocation.getArgument(0), invocation.getArgument(1)));
    }

    @AfterEach
    void tearDown() {
        aiConfig.close();
    }

    @Test
    void configuredGatewayAuthorizationReplacesTheVendorHeader() {
        properties.put("openai.extra.headers", "authorization=Bearer gateway");
        var captured = new AtomicReference<HttpRequest>();
        tester(captured, 200, "{\"data\":[]}").test(ProviderSetupOption.OPENAI, "vendor-key");

        assertEquals(java.util.List.of("Bearer gateway"), captured.get().headers().allValues("Authorization"));
    }

    @Test
    void configuredGatewayVersionReplacesTheAnthropicDefault() {
        properties.put("anthropic.base.url", "https://gateway.example");
        properties.put("anthropic.extra.headers", "Anthropic-Version=2024-01-01;x-api-key=gateway");
        var captured = new AtomicReference<HttpRequest>();
        tester(captured, 200, "{\"data\":[]}").test(ProviderSetupOption.ANTHROPIC, "");

        assertEquals(java.util.List.of("2024-01-01"), captured.get().headers().allValues("anthropic-version"));
        assertEquals(java.util.List.of("gateway"), captured.get().headers().allValues("x-api-key"));
    }

    @Test
    void providerListHintsAreConciseAndDescriptionsRemainDetailed() {
        for (ProviderSetupOption option : java.util.List.of(
                ProviderSetupOption.ANTHROPIC,
                ProviderSetupOption.OPENAI,
                ProviderSetupOption.DEEPSEEK,
                ProviderSetupOption.GROK,
                ProviderSetupOption.OPENROUTER,
                ProviderSetupOption.META_MUSE)) {
            assertEquals(option == ProviderSetupOption.OPENROUTER
                    ? "Chat and Agent Mode, 300+ models" : "Chat and Agent Mode", option.listHint());
        }
        assertEquals("Chat and Agent Mode, AI Studio key", ProviderSetupOption.GEMINI.listHint());
        assertEquals("Local models, no API key", ProviderSetupOption.OLLAMA.listHint());
        assertEquals("Connect Claude models for chat and Agent Mode.",
                ProviderSetupOption.ANTHROPIC.description());
        assertEquals("Connect Gemini models with an AI Studio key.",
                ProviderSetupOption.GEMINI.description());
    }

    @Test
    void sendsProviderSpecificUrlsAndAuthenticationHeaders() {
        properties.put("openai.base.url", "https://openai.example/v1/");
        properties.put("anthropic.base.url", "https://anthropic.example");
        properties.put("deepseek.base.url", "https://deepseek.example/v1");
        properties.put("grok.base.url", "https://grok.example/v1");
        properties.put("meta.base.url", "https://meta.example/v1");
        properties.put("openrouter.base.url", "https://openrouter.example/api/v1/");
        assertRequest(ProviderSetupOption.ANTHROPIC, "key-one",
                "https://anthropic.example/v1/models", "x-api-key", "key-one");
        assertRequest(ProviderSetupOption.OPENAI, "key-two",
                "https://openai.example/v1/models", "Authorization", "Bearer key-two");
        assertRequest(ProviderSetupOption.GEMINI, "key-three",
                "https://generativelanguage.googleapis.com/v1beta/models",
                "x-goog-api-key", "key-three");
        assertRequest(ProviderSetupOption.DEEPSEEK, "key-four",
                "https://deepseek.example/v1/models", "Authorization", "Bearer key-four");
        assertRequest(ProviderSetupOption.GROK, "key-five",
                "https://grok.example/v1/models", "Authorization", "Bearer key-five");
        assertRequest(ProviderSetupOption.META_MUSE, "key-six",
                "https://meta.example/v1/models", "Authorization", "Bearer key-six");
        assertRequest(ProviderSetupOption.OPENROUTER, "key-seven",
                "https://openrouter.example/api/v1/key", "Authorization", "Bearer key-seven");
    }

    @Test
    void openRouterKeyCheckAcceptsKeysAndSendsAttributionHeaders() {
        AtomicReference<HttpRequest> captured = new AtomicReference<>();
        ProviderConnectionTester tester = tester(captured, 200, "{}");

        ProviderConnectionTester.Result result =
                tester.test(ProviderSetupOption.OPENROUTER, "openrouter-test-key");

        assertEquals(ProviderConnectionTester.Outcome.OK, result.outcome());
        assertEquals("Key accepted", result.reason());
        assertEquals(0, result.modelCount());
        assertEquals("/api/v1/key", captured.get().uri().getPath());
        assertEquals("Bearer openrouter-test-key",
                captured.get().headers().firstValue("Authorization").orElseThrow());
        assertEquals(OpenRouterAiService.REFERER_VALUE,
                captured.get().headers().firstValue(OpenRouterAiService.REFERER_HEADER).orElseThrow());
        assertEquals(OpenRouterAiService.TITLE_VALUE,
                captured.get().headers().firstValue(OpenRouterAiService.TITLE_HEADER).orElseThrow());

        ProviderConnectionTester.Result rejected =
                new ProviderConnectionTester(request -> new ProviderConnectionTester.Response(401, "{}"))
                        .test(ProviderSetupOption.OPENROUTER, "bad-key");
        assertEquals(ProviderConnectionTester.Outcome.AUTH_REJECTED, rejected.outcome());
    }

    @Test
    void openRouterKeyCheckNormalizesLegacyApiBaseUrl() throws Exception {
        AtomicReference<String> requestPath = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requestPath.set(exchange.getRequestURI().getPath());
            exchange.sendResponseHeaders(200, 0);
            exchange.close();
        });
        server.start();
        try {
            String stubBaseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            properties.put("openrouter.base.url", stubBaseUrl + "/api");

            ProviderConnectionTester.Result result =
                    new ProviderConnectionTester().test(ProviderSetupOption.OPENROUTER, "test-key");

            assertEquals(ProviderConnectionTester.Outcome.OK, result.outcome());
            assertEquals("/api/v1/key", requestPath.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void anthropicRequestIncludesVersionHeader() {
        AtomicReference<HttpRequest> captured = new AtomicReference<>();
        ProviderConnectionTester tester = tester(captured, 200, "{\"data\":[]}");

        tester.test(ProviderSetupOption.ANTHROPIC, "key-one");

        assertEquals("2023-06-01",
                captured.get().headers().firstValue("anthropic-version").orElseThrow());
    }

    @Test
    void parsesModelCountAndOllamaModelNames() {
        ProviderConnectionTester cloud = new ProviderConnectionTester(request ->
                new ProviderConnectionTester.Response(200, "{\"data\":[{},{}]}"));
        ProviderConnectionTester ollama = new ProviderConnectionTester(request ->
                new ProviderConnectionTester.Response(200,
                        "{\"models\":[{\"name\":\"llama3.1\"},{\"name\":\"qwen2.5\"}]}"));

        ProviderConnectionTester.Result cloudResult = cloud.test(ProviderSetupOption.OPENAI, "secret");
        ProviderConnectionTester.Result ollamaResult =
                ollama.test(ProviderSetupOption.OLLAMA, null, "localhost", 11434);

        assertEquals(ProviderConnectionTester.Outcome.OK, cloudResult.outcome());
        assertEquals(2, cloudResult.modelCount());
        assertTrue(cloudResult.ollamaModelNames().isEmpty());
        assertEquals(ProviderConnectionTester.Outcome.OK, ollamaResult.outcome());
        assertEquals(2, ollamaResult.modelCount());
        assertEquals(java.util.List.of("llama3.1", "qwen2.5"), ollamaResult.ollamaModelNames());
        assertNoKey(cloudResult, "secret");
        assertNoKey(ollamaResult, "secret");
    }

    @Test
    void usesConfiguredOllamaHostAndPortWithoutSendingAKey() {
        AtomicReference<HttpRequest> captured = new AtomicReference<>();
        ProviderConnectionTester tester = tester(captured, 200, "{\"models\":[]}");

        ProviderConnectionTester.Result result =
                tester.test(ProviderSetupOption.OLLAMA, "must-not-be-sent", "http://127.0.0.2", 12345);

        assertEquals("http://127.0.0.2:12345/api/tags", captured.get().uri().toString());
        assertTrue(captured.get().headers().firstValue("Authorization").isEmpty());
        assertNoKey(result, "must-not-be-sent");
    }

    @Test
    void twoArgumentTestUsesConfiguredOllamaHostAndPort() {
        properties.put("ollama.host", "http://127.0.0.3");
        properties.put("ollama.port", "23456");
        AtomicReference<HttpRequest> captured = new AtomicReference<>();
        ProviderConnectionTester tester = tester(captured, 200, "{\"models\":[]}");

        tester.test(ProviderSetupOption.OLLAMA, null);

        assertEquals("http://127.0.0.3:23456/api/tags", captured.get().uri().toString());
    }

    @Test
    void normalizesOllamaHostsAndExtractsInlinePorts() {
        assertEquals(new ProviderConnectionTester.OllamaEndpoint("http://localhost", null),
                ProviderConnectionTester.normalizeOllamaHost("localhost"));
        assertEquals(new ProviderConnectionTester.OllamaEndpoint("http://localhost", null),
                ProviderConnectionTester.normalizeOllamaHost("http://localhost"));
        assertEquals(new ProviderConnectionTester.OllamaEndpoint("http://192.0.2.10", "11500"),
                ProviderConnectionTester.normalizeOllamaHost("192.0.2.10:11500"));
        assertEquals(new ProviderConnectionTester.OllamaEndpoint("http://localhost", null),
                ProviderConnectionTester.normalizeOllamaHost("http://localhost/"));
        assertThrows(IllegalArgumentException.class,
                () -> ProviderConnectionTester.normalizeOllamaHost("http://localhost/ollama"));
    }

    @Test
    void mapsGeminiInvalidKey400ToAuthenticationRejected() {
        String key = "gemini-test-key";
        ProviderConnectionTester.Result result = tester(
                new AtomicReference<>(), 400, "{\"error\":{\"status\":\"API_KEY_INVALID\","
                        + "\"message\":\"API key not valid\"}}")
                .test(ProviderSetupOption.GEMINI, key);

        assertEquals(ProviderConnectionTester.Outcome.AUTH_REJECTED, result.outcome());
        assertNoKey(result, key);
    }

    @Test
    void serviceTypesAreOnlySetForTypesSupportedByBothRefactorPaths() {
        java.util.Set<String> supported = java.util.Set.of(
                "openai", "anthropic", "google", "deepseek", "ollama", "apple");
        for (ProviderSetupOption option : ProviderSetupOption.values()) {
            if (option.serviceType() != null) {
                assertTrue(supported.contains(option.serviceType()), option.name());
            }
        }
        assertNull(ProviderSetupOption.GROK.serviceType());
        assertNull(ProviderSetupOption.META_MUSE.serviceType());
    }

    @Test
    void usesAnInlineOllamaPortForTheTestedUrl() {
        AtomicReference<HttpRequest> captured = new AtomicReference<>();
        ProviderConnectionTester tester = tester(captured, 200, "{\"models\":[]}");

        tester.test(ProviderSetupOption.OLLAMA, null, "192.0.2.10:11500", 11434);

        assertEquals("http://192.0.2.10:11500/api/tags", captured.get().uri().toString());
    }

    @Test
    void normalizesPaddedPortsAndApiSuffixesForOllama() {
        AtomicReference<HttpRequest> captured = new AtomicReference<>();
        var tester = tester(captured, 200, "{\"models\":[{\"name\":\"llama3.1\"}]}");
        for (String suffix : java.util.List.of("/", "/api//", "/v1/")) {
            assertEquals(ProviderConnectionTester.Outcome.OK,
                    tester.test(ProviderSetupOption.OLLAMA, null, "127.0.0.1:011500" + suffix, 11434).outcome());
            assertEquals("http://127.0.0.1:11500/api/tags", captured.get().uri().toString());
        }
    }

    @Test
    void separatesOllamaConnectionAndModelListFailures() {
        var refused = new ProviderConnectionTester(request -> { throw new java.net.ConnectException(); });
        var timeout = new ProviderConnectionTester(request -> { throw new java.net.http.HttpTimeoutException("timeout"); });
        assertEquals(ProviderConnectionTester.Outcome.REFUSED, refused.test(ProviderSetupOption.OLLAMA, null).outcome());
        assertEquals(ProviderConnectionTester.Outcome.TIMEOUT, timeout.test(ProviderSetupOption.OLLAMA, null).outcome());
        assertEquals(ProviderConnectionTester.Outcome.HTTP_ERROR,
                tester(new AtomicReference<>(), 404, "").test(ProviderSetupOption.OLLAMA, null).outcome());
        assertEquals(ProviderConnectionTester.Outcome.INVALID_BODY,
                tester(new AtomicReference<>(), 200, "<html>").test(ProviderSetupOption.OLLAMA, null).outcome());
        assertEquals(ProviderConnectionTester.Outcome.NO_MODELS,
                tester(new AtomicReference<>(), 200, "{\"models\":[]}").test(ProviderSetupOption.OLLAMA, null).outcome());
    }

    @Test
    void mapsAuthRejectedRateLimitAndHttpErrorsWithoutExposingKey() {
        String key = "private-test-key";
        assertOutcome(401, ProviderConnectionTester.Outcome.AUTH_REJECTED, key);
        assertOutcome(403, ProviderConnectionTester.Outcome.AUTH_REJECTED, key);
        assertOutcome(429, ProviderConnectionTester.Outcome.RATE_LIMITED, key);
        ProviderConnectionTester.Result error = tester(new AtomicReference<>(), 503, "{}")
                .test(ProviderSetupOption.OPENAI, key);
        assertEquals(ProviderConnectionTester.Outcome.HTTP_ERROR, error.outcome());
        assertEquals(503, error.httpCode());
        assertNoKey(error, key);
    }

    @Test
    void mapsIoExceptionsToRedactedNetworkErrors() {
        String key = "token-should-not-appear";
        ProviderConnectionTester tester = new ProviderConnectionTester(request -> {
            throw new IOException("Failed https://alice:secret@example.test/models?token=" + key);
        });

        ProviderConnectionTester.Result result = tester.test(ProviderSetupOption.OPENAI, key);

        assertEquals(ProviderConnectionTester.Outcome.NETWORK_ERROR, result.outcome());
        assertTrue(result.reason().contains("https://***@example.test/models?***"));
        assertNoKey(result, key);
    }

    @Test
    void testsRealDecisionProvidersAndClassifiesHttpStatuses() throws Exception {
        Map<Integer, ProviderConnectionTester.Outcome> outcomes = Map.of(
                200, ProviderConnectionTester.Outcome.OK,
                401, ProviderConnectionTester.Outcome.AUTH_REJECTED,
                403, ProviderConnectionTester.Outcome.AUTH_REJECTED,
                429, ProviderConnectionTester.Outcome.RATE_LIMITED,
                500, ProviderConnectionTester.Outcome.HTTP_ERROR);
        for (String backend : java.util.List.of("typesafe", "openai", "openrouter")) {
            for (Map.Entry<Integer, ProviderConnectionTester.Outcome> expected : outcomes.entrySet()) {
                AtomicInteger requests = new AtomicInteger();
                HttpServer server = decisionServer(expected.getKey(), requests);
                server.start();
                try {
                    String base = "http://127.0.0.1:" + server.getAddress().getPort();
                    properties.put("typesafe.base.url", base);
                    properties.put("openai.base.url", base + "/v1");
                    properties.put("openai.max.retries", "0");
                    properties.put("openrouter.base.url", base + "/api");
                    ProviderConnectionTester.Result result =
                            new ProviderConnectionTester().testSmartRouting(backend, "dummy-test-key");
                    assertEquals(expected.getValue(), result.outcome(), backend + " " + expected.getKey());
                    assertEquals(expected.getKey(), result.httpCode());
                    assertEquals(1, requests.get(), backend + " should send one request for one choose call");
                    assertNoKey(result, "dummy-test-key");
                } finally {
                    server.stop(0);
                }
            }
        }
    }

    @Test
    void decisionProviderIoFailuresAreNetworkErrors() {
        properties.put("typesafe.base.url", "http://127.0.0.1:1");
        ProviderConnectionTester.Result result =
                new ProviderConnectionTester().testSmartRouting("typesafe", "dummy-test-key");
        assertEquals(ProviderConnectionTester.Outcome.NETWORK_ERROR, result.outcome());
        assertNoKey(result, "dummy-test-key");
    }

    @Test
    void smartRoutingPassesTriageFlagToTester() {
        AtomicReference<Boolean> triageSeen = new AtomicReference<>();
        ProviderConnectionTester tester = new ProviderConnectionTester(request -> null,
                (backend, key, triage) -> {
                    triageSeen.set(triage);
                    return new ProviderConnectionTester.Result(
                            ProviderConnectionTester.Outcome.OK, 0, java.util.List.of(), 200, null);
                });

        tester.testSmartRouting("typesafe", "unused-test-key", true);

        assertEquals(Boolean.TRUE, triageSeen.get());
    }

    @Test
    void decisionProviderScoresOnlyWhenTriageIsEnabledAndSupported() {
        for (boolean triage : new boolean[] {false, true}) {
            for (boolean scoreSupported : new boolean[] {false, true}) {
                AtomicInteger chooseCalls = new AtomicInteger();
                AtomicInteger scoreCalls = new AtomicInteger();
                java.util.List<String> calls = new java.util.ArrayList<>();
                JudgmentProvider provider = new JudgmentProvider() {
                    @Override
                    public Set<Capability> capabilities() {
                        return scoreSupported
                                ? Set.of(Capability.CHOICE, Capability.SCORE)
                                : Set.of(Capability.CHOICE);
                    }

                    @Override
                    public ChoiceAnswer choose(Object state, String instructions, Map<String, String> criteria) {
                        chooseCalls.incrementAndGet();
                        calls.add("choose");
                        return new ChoiceAnswer("FIRST", Map.of(), 1);
                    }

                    @Override
                    public ScoreAnswer score(Object state, String instructions, Map<String, String> levels) {
                        scoreCalls.incrementAndGet();
                        calls.add("score");
                        return new ScoreAnswer(0, 1);
                    }
                };

                ProviderConnectionTester.testSmartRoutingProvider(provider, triage);

                assertEquals(1, chooseCalls.get());
                assertEquals(triage && scoreSupported ? 1 : 0, scoreCalls.get());
                assertEquals(triage && scoreSupported
                        ? java.util.List.of("choose", "score") : java.util.List.of("choose"), calls);
            }
        }
    }

    @Test
    void testsConfiguredOllamaEmbeddingModelOnceAndReportsPullInstruction() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            byte[] body = "{\"error\":\"model not found\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(404, body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        server.start();
        try {
            properties.put("ollama.host", "http://127.0.0.1");
            properties.put("ollama.port", Integer.toString(server.getAddress().getPort()));
            properties.put(OllamaEmbeddingClient.MODEL_KEY, "embeddinggemma-test");
            ProviderConnectionTester.Result result = new ProviderConnectionTester().testOllamaEmbeddings();
            assertEquals(ProviderConnectionTester.Outcome.HTTP_ERROR, result.outcome());
            assertEquals(404, result.httpCode());
            assertTrue(result.reason().contains("ollama pull embeddinggemma-test"));
            assertEquals(1, requests.get());
        } finally {
            server.stop(0);
        }
    }

    private static HttpServer decisionServer(int status, AtomicInteger requests) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            String path = exchange.getRequestURI().getPath();
            String body = status == 200 && path.equals("/v1/decisions")
                    ? "{\"id\":\"test\",\"object\":\"decision\",\"model\":\"test\","
                            + "\"answers\":[{\"type\":\"choice\",\"name\":\"route\",\"choice\":\"FIRST\","
                            + "\"confidence\":0.9,\"probabilities\":[{\"value\":\"FIRST\","
                            + "\"probability\":0.9},{\"value\":\"SECOND\",\"probability\":0.1}]}]}"
                    : status == 200
                            ? "{\"answers\":{\"route\":{\"type\":\"choice\",\"choice\":\"FIRST\","
                                    + "\"probabilities\":{\"FIRST\":0.9,\"SECOND\":0.1},\"confidence\":0.9}}}"
                            : "{\"error\":{\"message\":\"request rejected\",\"type\":\"invalid_request_error\"}}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (var output = exchange.getResponseBody()) {
                output.write(bytes);
            }
        });
        return server;
    }

    private void assertRequest(
            ProviderSetupOption option, String key, String expectedUrl, String header, String expectedHeader) {
        AtomicReference<HttpRequest> captured = new AtomicReference<>();
        ProviderConnectionTester tester = tester(captured, 200, "{\"data\":[]}");

        ProviderConnectionTester.Result result = tester.test(option, key);

        assertEquals(expectedUrl, captured.get().uri().toString());
        assertEquals(expectedHeader, captured.get().headers().firstValue(header).orElseThrow());
        assertEquals("GET", captured.get().method());
        assertNoKey(result, key);
    }

    private void assertOutcome(int code, ProviderConnectionTester.Outcome outcome, String key) {
        ProviderConnectionTester.Result result = tester(new AtomicReference<>(), code, "{}")
                .test(ProviderSetupOption.OPENAI, key);
        assertEquals(outcome, result.outcome());
        assertNoKey(result, key);
    }

    private ProviderConnectionTester tester(
            AtomicReference<HttpRequest> captured, int status, String body) {
        return new ProviderConnectionTester(request -> {
            captured.set(request);
            return new ProviderConnectionTester.Response(status, body);
        });
    }

    private static void assertNoKey(ProviderConnectionTester.Result result, String key) {
        assertFalse(result.toString().contains(key), result.toString());
        assertFalse(result.reason() != null && result.reason().contains(key), result.toString());
    }
}
