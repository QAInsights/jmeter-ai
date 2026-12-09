package org.qainsights.jmeter.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import com.openai.errors.OpenAIServiceException;
import org.qainsights.jmeter.ai.agent.AgentJudgmentConfig;
import org.qainsights.jmeter.ai.agent.AgentRoutingConfig;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.GatewayConfig;
import org.qainsights.jmeter.ai.utils.SafeText;

public final class ProviderConnectionTester {
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final ObjectMapper JSON = new ObjectMapper();

    public enum Outcome {
        OK,
        AUTH_REJECTED,
        RATE_LIMITED,
        HTTP_ERROR,
        NETWORK_ERROR,
        REFUSED,
        TIMEOUT,
        INVALID_BODY,
        NO_MODELS
    }

    public record Result(
            Outcome outcome,
            int modelCount,
            List<String> ollamaModelNames,
            int httpCode,
            String reason) {
        public Result {
            ollamaModelNames = ollamaModelNames == null ? List.of() : List.copyOf(ollamaModelNames);
        }
    }

    public record Response(int statusCode, String body) {
    }

    public record OllamaEndpoint(String host, String port) {
    }

    @FunctionalInterface
    public interface HttpSender {
        Response send(HttpRequest request) throws IOException, InterruptedException;
    }

    @FunctionalInterface
    public interface SmartRoutingTester {
        Result test(String backend, String key, boolean triage);
    }

    private final HttpSender sender;
    private final SmartRoutingTester smartRoutingTester;

    public ProviderConnectionTester() {
        this(defaultSender(), null);
    }

    private static HttpSender defaultSender() {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .build();
        return request -> {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return new Response(response.statusCode(), response.body());
        };
    }

    public ProviderConnectionTester(HttpSender sender) {
        this(sender, null);
    }

    public ProviderConnectionTester(HttpSender sender, SmartRoutingTester smartRoutingTester) {
        this.sender = Objects.requireNonNull(sender);
        this.smartRoutingTester = smartRoutingTester == null ? this::testSmartRoutingReal : smartRoutingTester;
    }

    public Result test(ProviderSetupOption option, String key) {
        return test(option, key, null, -1);
    }

    public Result test(ProviderSetupOption option, String key, String ollamaHost, int ollamaPort) {
        return test(option, key, ollamaHost, ollamaPort, null, null);
    }

    public Result test(ProviderSetupOption option, String key, String ollamaHost, int ollamaPort,
                       String baseUrlOverride, String extraHeadersOverride) {
        if (option == null) {
            throw new IllegalArgumentException("A provider is required");
        }
        try {
            HttpRequest request = requestFor(option, key, ollamaHost, ollamaPort,
                    baseUrlOverride, extraHeadersOverride);
            Response response = sender.send(request);
            int code = response.statusCode();
            if (option == ProviderSetupOption.GEMINI && code == 400
                    && isGeminiKeyRejected(response.body())) {
                return new Result(Outcome.AUTH_REJECTED, 0, List.of(), code, "Authentication was rejected");
            }
            if (code == 401 || code == 403) {
                return new Result(Outcome.AUTH_REJECTED, 0, List.of(), code, "Authentication was rejected");
            }
            if (code == 429) {
                return new Result(Outcome.RATE_LIMITED, 0, List.of(), code, "Provider rate limit reached");
            }
            if (code < 200 || code >= 300) {
                return new Result(Outcome.HTTP_ERROR, 0, List.of(), code, "HTTP " + code);
            }
            return parseSuccess(option, response.body(), code);
        } catch (IOException e) {
            if (option == ProviderSetupOption.OLLAMA) {
                if (e instanceof HttpTimeoutException || e instanceof SocketTimeoutException) {
                    return new Result(Outcome.TIMEOUT, 0, List.of(), 0, null);
                }
                if (e instanceof ConnectException && !hasUnresolvedAddress(e)) {
                    return new Result(Outcome.REFUSED, 0, List.of(), 0, null);
                }
            }
            return networkError(e, key);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(Outcome.NETWORK_ERROR, 0, List.of(), 0, "Connection test was interrupted");
        } catch (RuntimeException e) {
            return networkError(e, key);
        }
    }

    private static boolean hasUnresolvedAddress(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof java.nio.channels.UnresolvedAddressException) {
                return true;
            }
        }
        return false;
    }

    public Result testSmartRouting(String backend, String key) {
        return testSmartRouting(backend, key, false);
    }

    public Result testSmartRouting(String backend, String key, boolean triage) {
        return smartRoutingTester.test(backend, key, triage);
    }

    private Result testSmartRoutingReal(String backend, String key, boolean triage) {
        try {
            JudgmentProvider provider = switch (backend) {
                case "typesafe" -> new TypeSafeJudgmentProvider(
                        key,
                        AiConfig.getProperty(AgentRoutingConfig.BASE_URL_KEY,
                                TypeSafeJudgmentProvider.DEFAULT_BASE_URL),
                        AiConfig.getProperty(AgentRoutingConfig.MODEL_KEY,
                                TypeSafeJudgmentProvider.DEFAULT_MODEL),
                        AgentRoutingConfig.timeout());
                case "openai" -> new OpenAiDecisionsJudgmentProvider(
                        key,
                        AiConfig.getProperty(AgentJudgmentConfig.OPENAI_MODEL_KEY,
                                OpenAiDecisionsJudgmentProvider.DEFAULT_MODEL),
                        AgentRoutingConfig.timeout());
                case "openrouter" -> new OpenRouterDecisionsJudgmentProvider(
                        key,
                        AiConfig.getProperty(AgentJudgmentConfig.OPENROUTER_BASE_URL_KEY,
                                OpenRouterDecisionsJudgmentProvider.DEFAULT_BASE_URL),
                        AiConfig.getProperty(AgentJudgmentConfig.OPENROUTER_MODEL_KEY,
                                OpenRouterDecisionsJudgmentProvider.DEFAULT_MODEL),
                        AgentRoutingConfig.timeout());
                default -> throw new IllegalArgumentException("Unsupported smart routing backend");
            };
            testSmartRoutingProvider(provider, triage);
            return new Result(Outcome.OK, 0, List.of(), 200, null);
        } catch (RuntimeException e) {
            return judgmentError(e, key);
        }
    }

    static void testSmartRoutingProvider(JudgmentProvider provider, boolean triage) {
        provider.choose(
                Map.of("message", "Choose the first option for this connection check."),
                "Select the preferred option for this connection check.",
                Map.of("FIRST", "Select the first option.", "SECOND", "Select the second option."));
        if (triage && provider.capabilities().contains(JudgmentProvider.Capability.SCORE)) {
            Map<String, String> levels = new LinkedHashMap<>();
            levels.put("LOW", "Low severity.");
            levels.put("HIGH", "High severity.");
            provider.score(
                    Map.of("message", "This is a simple connection-check scenario."),
                    "Rate the severity of the scenario on the supplied scale.",
                    levels);
        }
    }

    public Result testOllamaEmbeddings() {
        try {
            OllamaEmbeddingClient client = OllamaEmbeddingClient.fromConfig(AgentRoutingConfig.timeout());
            client.embed(List.of("Connection check"));
            return new Result(Outcome.OK, 0, List.of(), 200, null);
        } catch (RuntimeException e) {
            return judgmentError(e, null);
        }
    }

    private static Result judgmentError(RuntimeException error, String key) {
        int code = 0;
        boolean ioFailure = false;
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof TypeSafeJudgmentProvider.JudgmentException judgment
                    && judgment.httpCode() != 0) {
                code = judgment.httpCode();
            } else if (cause instanceof OpenAIServiceException openAiError) {
                code = openAiError.statusCode();
            }
            ioFailure |= cause instanceof IOException;
        }
        Outcome outcome = code == 401 || code == 403 ? Outcome.AUTH_REJECTED
                : code == 429 ? Outcome.RATE_LIMITED
                : code != 0 ? Outcome.HTTP_ERROR
                : ioFailure ? Outcome.NETWORK_ERROR : Outcome.HTTP_ERROR;
        String reason = SafeText.redactUrls(error.getMessage() == null
                ? "Connection test failed" : error.getMessage());
        if (key != null && !key.isEmpty()) {
            reason = reason.replace(key, "***");
        }
        if (reason.length() > 300) {
            reason = reason.substring(0, 297) + "...";
        }
        return new Result(outcome, 0, List.of(), code, reason);
    }

    public static OllamaEndpoint normalizeOllamaHost(String value) {
        String hostValue = value == null || value.isBlank() ? "http://localhost" : value.trim();
        if (!hostValue.contains("://")) {
            hostValue = "http://" + hostValue;
        }
        URI uri = URI.create(hostValue);
        String scheme = uri.getScheme();
        String path = uri.getRawPath() == null ? "" : uri.getRawPath().replaceFirst("/+$", "");
        if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                || uri.getHost() == null
                || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null
                || uri.getRawFragment() != null
                || !(path.isEmpty() || "/api".equals(path) || "/v1".equals(path))) {
            throw new IllegalArgumentException("Invalid Ollama host");
        }

        String port = uri.getPort() < 0 ? null : Integer.toString(uri.getPort());
        String normalizedHost = scheme.toLowerCase(Locale.ROOT) + "://" + uri.getHost();
        return new OllamaEndpoint(normalizedHost, port);
    }

    public static String ollamaBaseUrl(String host, String port) {
        OllamaEndpoint endpoint = normalizeOllamaHost(host);
        String resolvedPort = endpoint.port() == null ? port : endpoint.port();
        int number = resolvedPort == null || resolvedPort.isBlank() ? 11434 : Integer.parseInt(resolvedPort.trim());
        if (number < 1 || number > 65535) {
            throw new IllegalArgumentException("Invalid Ollama port");
        }
        return endpoint.host() + ":" + number;
    }

    private static HttpRequest requestFor(
            ProviderSetupOption option, String key, String ollamaHost, int ollamaPort,
            String baseUrlOverride, String extraHeadersOverride) {
        String url;
        switch (option) {
            case ANTHROPIC -> url = appendPath(
                    baseUrlOverride == null
                            ? GatewayConfig.anthropicBaseUrl()
                            : (baseUrlOverride.isBlank()
                                    ? GatewayConfig.ANTHROPIC_DEFAULT_BASE_URL
                                    : baseUrlOverride.trim()),
                    "/v1/models");
            case OPENAI -> url = appendPath(
                    baseUrlOverride == null
                            ? GatewayConfig.openAiBaseUrl()
                            : (baseUrlOverride.isBlank()
                                    ? GatewayConfig.OPENAI_DEFAULT_BASE_URL
                                    : baseUrlOverride.trim()),
                    "/models");
            case GEMINI -> url = "https://generativelanguage.googleapis.com/v1beta/models";
            case DEEPSEEK -> url = appendPath(
                    AiConfig.getProperty("deepseek.base.url", "https://api.deepseek.com"), "/models");
            case GROK -> url = appendPath(
                    AiConfig.getProperty("grok.base.url", "https://api.x.ai/v1"), "/models");
            case OPENROUTER -> url = appendPath(
                    OpenRouterAiService.chatBaseUrl(
                            AiConfig.getProperty(AgentJudgmentConfig.OPENROUTER_BASE_URL_KEY,
                                    OpenRouterAiService.DEFAULT_BASE_URL)), "/key");
            case META_MUSE -> url = appendPath(
                    AiConfig.getProperty("meta.base.url", "https://api.meta.ai/v1"), "/models");
            case OLLAMA -> {
                String host = ollamaHost == null
                        ? AiConfig.getProperty("ollama.host", "http://localhost") : ollamaHost;
                String port = ollamaPort < 0
                        ? AiConfig.getProperty("ollama.port", "11434") : Integer.toString(ollamaPort);
                url = appendPath(ollamaBaseUrl(host, port), "/api/tags");
            }
            default -> throw new IllegalArgumentException("Unsupported provider");
        }

        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(TIMEOUT)
                .GET();
        if (option == ProviderSetupOption.ANTHROPIC) {
            java.util.Map<String, String> headers = extraHeadersOverride != null
                    ? GatewayConfig.parseHeaders(extraHeadersOverride)
                    : GatewayConfig.anthropicHeaders();
            boolean hasGatewayCreds = !headers.isEmpty();
            if ((key != null && !key.isBlank()) || !hasGatewayCreds) {
                builder.header("x-api-key", key == null ? "" : key);
            }
            builder.header("anthropic-version", "2023-06-01");
            applyExtraHeaders(builder, headers);
        } else if (option == ProviderSetupOption.GEMINI) {
            builder.header("x-goog-api-key", key == null ? "" : key);
        } else if (option.requiresKey()) {
            java.util.Map<String, String> headers = option == ProviderSetupOption.OPENAI
                    ? (extraHeadersOverride != null
                            ? GatewayConfig.parseHeaders(extraHeadersOverride)
                            : GatewayConfig.openAiHeaders())
                    : java.util.Map.of();
            boolean hasGatewayCreds = option == ProviderSetupOption.OPENAI && !headers.isEmpty();
            if (option != ProviderSetupOption.OPENAI
                    || (key != null && !key.isBlank())
                    || !hasGatewayCreds) {
                builder.header("Authorization", "Bearer " + (key == null ? "" : key));
            }
            if (option == ProviderSetupOption.OPENAI) {
                applyExtraHeaders(builder, headers);
            }
        }
        if (option == ProviderSetupOption.OPENROUTER) {
            builder.header(OpenRouterAiService.REFERER_HEADER, OpenRouterAiService.REFERER_VALUE)
                    .header(OpenRouterAiService.TITLE_HEADER, OpenRouterAiService.TITLE_VALUE);
        }
        return builder.build();
    }

    private static void applyExtraHeaders(HttpRequest.Builder builder, java.util.Map<String, String> headers) {
        if (headers == null || headers.isEmpty()) {
            return;
        }
        for (java.util.Map.Entry<String, String> entry : headers.entrySet()) {
            String name = entry.getKey();
            String value = entry.getValue();
            if (name != null && !name.isBlank() && value != null) {
                builder.setHeader(name.trim(), value);
            }
        }
    }

    private static Result parseSuccess(ProviderSetupOption option, String body, int code) {
        if (option == ProviderSetupOption.OPENROUTER) {
            return new Result(Outcome.OK, 0, List.of(), code, "Key accepted");
        }
        try {
            JsonNode root = JSON.readTree(body == null ? "{}" : body);
            JsonNode models = root.path("models");
            if (!models.isArray() && option != ProviderSetupOption.OLLAMA) {
                models = root.path("data");
            }
            if (!models.isArray()) {
                return unexpectedModelList(option, code);
            }
            if (option == ProviderSetupOption.OLLAMA) {
                List<String> names = new ArrayList<>();
                for (JsonNode model : models) {
                    String name = model.path("name").asText("");
                    if (!name.isBlank()) {
                        names.add(name);
                    }
                }
                if (names.isEmpty()) {
                    return models.isEmpty() ? new Result(Outcome.NO_MODELS, 0, List.of(), code, null)
                            : unexpectedModelList(option, code);
                }
                return new Result(Outcome.OK, names.size(), names, code, null);
            }
            return new Result(Outcome.OK, models.size(), List.of(), code, null);
        } catch (IOException | RuntimeException e) {
            return unexpectedModelList(option, code);
        }
    }

    private static Result unexpectedModelList(ProviderSetupOption option, int code) {
        return new Result(option == ProviderSetupOption.OLLAMA ? Outcome.INVALID_BODY : Outcome.HTTP_ERROR,
                0, List.of(), code, "Unexpected model-list response");
    }

    private static boolean isGeminiKeyRejected(String body) {
        if (body == null) {
            return false;
        }
        return body.contains("API_KEY_INVALID")
                || body.toLowerCase(Locale.ROOT).contains("api key not valid");
    }

    private static Result networkError(Exception error, String key) {
        String message = error.getMessage();
        if (message == null || message.isBlank()) {
            message = "Connection failed";
        }
        message = SafeText.redactUrls(message);
        if (key != null && !key.isEmpty()) {
            message = message.replace(key, "***");
        }
        if (message.length() > 300) {
            message = message.substring(0, 297) + "...";
        }
        return new Result(Outcome.NETWORK_ERROR, 0, List.of(), 0, message);
    }

    private static String appendPath(String base, String path) {
        String resolved = base == null || base.isBlank() ? "" : base.trim();
        while (resolved.endsWith("/")) {
            resolved = resolved.substring(0, resolved.length() - 1);
        }
        return resolved + path;
    }

}
