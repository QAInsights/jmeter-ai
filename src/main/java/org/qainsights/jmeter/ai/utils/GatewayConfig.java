package org.qainsights.jmeter.ai.utils;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import org.qainsights.jmeter.ai.service.ProviderStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Configuration shared by the OpenAI-compatible and Anthropic gateway clients.
 */
public final class GatewayConfig {
    public static final String OPENAI_DEFAULT_BASE_URL = "https://api.openai.com/v1";
    public static final String ANTHROPIC_DEFAULT_BASE_URL = "https://api.anthropic.com";
    /** Matches the SDK defaults, which retry 408/409/429/5xx with backoff. */
    public static final int DEFAULT_MAX_RETRIES = 2;

    private static final Logger log = LoggerFactory.getLogger(GatewayConfig.class);

    private GatewayConfig() {
    }

    public static String openAiBaseUrl() {
        return configuredBaseUrl("openai.base.url", OPENAI_DEFAULT_BASE_URL);
    }

    public static String anthropicBaseUrl() {
        return configuredBaseUrl("anthropic.base.url", ANTHROPIC_DEFAULT_BASE_URL);
    }

    public static boolean isOpenAiGateway() {
        try {
            URI url = URI.create(openAiBaseUrl());
            String path = url.getRawPath();
            return !("https".equalsIgnoreCase(url.getScheme())
                    && "api.openai.com".equalsIgnoreCase(url.getHost())
                    && (url.getPort() == -1 || url.getPort() == 443)
                    && ("/v1".equals(path) || "/v1/".equals(path))
                    && url.getRawUserInfo() == null
                    && url.getRawQuery() == null
                    && url.getRawFragment() == null);
        } catch (IllegalArgumentException invalidUrl) {
            return true;
        }
    }

    public static boolean isAnthropicGateway() {
        try {
            URI url = URI.create(anthropicBaseUrl());
            String path = url.getRawPath();
            return !("https".equalsIgnoreCase(url.getScheme())
                    && "api.anthropic.com".equalsIgnoreCase(url.getHost())
                    && (url.getPort() == -1 || url.getPort() == 443)
                    && ("".equals(path) || "/".equals(path))
                    && url.getRawUserInfo() == null
                    && url.getRawQuery() == null
                    && url.getRawFragment() == null);
        } catch (IllegalArgumentException invalidUrl) {
            return true;
        }
    }

    /**
     * True when a custom OpenAI-compatible gateway can authenticate with
     * configured headers instead of a vendor API key.
     */
    public static boolean hasOpenAiGatewayCredentials() {
        return isOpenAiGateway() && !openAiHeaders().isEmpty();
    }

    /**
     * True when a custom Anthropic-compatible gateway can authenticate with
     * configured headers instead of a vendor API key.
     */
    public static boolean hasAnthropicGatewayCredentials() {
        return isAnthropicGateway() && !anthropicHeaders().isEmpty();
    }

    public static Map<String, String> openAiHeaders() {
        return parseHeaders(AiConfig.getProperty("openai.extra.headers", ""));
    }

    public static Map<String, String> anthropicHeaders() {
        return parseHeaders(AiConfig.getProperty("anthropic.extra.headers", ""));
    }

    public static List<String> openAiConfiguredModels() {
        return parseModels(AiConfig.getProperty("openai.models", ""));
    }

    public static List<String> anthropicConfiguredModels() {
        return parseModels(AiConfig.getProperty("anthropic.models", ""));
    }

    public static Map<String, String> parseHeaders(String raw) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) {
            return headers;
        }

        for (String entry : raw.split(";", -1)) {
            if (entry.trim().isEmpty()) {
                continue;
            }
            int separator = entry.indexOf('=');
            if (separator < 0) {
                log.warn("Ignoring malformed gateway header entry without '=': {}", entry);
                continue;
            }
            String name = entry.substring(0, separator).trim();
            String value = entry.substring(separator + 1).trim();
            if (name.isEmpty()) {
                log.warn("Ignoring malformed gateway header entry with empty name: {}", entry);
                continue;
            }
            headers.put(name, value);
        }
        return headers;
    }

    /**
     * Automatic SDK retries for OpenAI-compatible requests. Each retry of a 429
     * response re-sends the whole prompt, so quota-metered gateways may want 0.
     */
    public static int openAiMaxRetries() {
        return parseRetries(AiConfig.getProperty("openai.max.retries", ""));
    }

    public static int anthropicMaxRetries() {
        return parseRetries(AiConfig.getProperty("anthropic.max.retries", ""));
    }

    static int parseRetries(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return DEFAULT_MAX_RETRIES;
        }
        try {
            int retries = Integer.parseInt(raw.trim());
            if (retries < 0) {
                log.warn("Ignoring negative max.retries value {}; using default {}", raw, DEFAULT_MAX_RETRIES);
                return DEFAULT_MAX_RETRIES;
            }
            return retries;
        } catch (NumberFormatException e) {
            log.warn("Ignoring non-numeric max.retries value '{}'; using default {}", raw, DEFAULT_MAX_RETRIES);
            return DEFAULT_MAX_RETRIES;
        }
    }

    static List<String> parseModels(String raw) {
        List<String> models = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return models;
        }

        for (String model : raw.split(",", -1)) {
            String trimmed = model.trim();
            if (!trimmed.isEmpty()) {
                models.add(trimmed);
            }
        }
        return models;
    }

    /**
     * Sets the API key and applies gateway settings. A blank key is allowed when a custom
     * gateway authenticates through {@code openai.extra.headers}; the SDK otherwise refuses
     * to send requests without a bearer token.
     */
    public static OpenAIOkHttpClient.Builder apply(OpenAIOkHttpClient.Builder builder, String apiKey) {
        openAiKey(apiKey).accept(builder);
        return apply(builder);
    }

    public static OpenAIOkHttpClient.Builder apply(OpenAIOkHttpClient.Builder builder) {
        openAiGateway().accept(builder);
        return builder;
    }

    /** Reads the settings now, so a later change can't mix an old key with a new URL, and builds the client on use. */
    public static Lazy<OpenAIClient> openAiClient(String apiKey) {
        Consumer<OpenAIOkHttpClient.Builder> settings = openAiKey(apiKey).andThen(openAiGateway());
        return new Lazy<>(() -> {
            OpenAIOkHttpClient.Builder builder = OpenAIOkHttpClient.builder();
            settings.accept(builder);
            return builder.build();
        });
    }

    private static Consumer<OpenAIOkHttpClient.Builder> openAiKey(String apiKey) {
        boolean headersOnly = (apiKey == null || apiKey.isBlank()) && hasOpenAiGatewayCredentials();
        return builder -> {
            builder.apiKey(apiKey == null ? "" : apiKey);
            if (headersOnly) {
                builder.removeHeaders("Authorization");
            }
        };
    }

    private static Consumer<OpenAIOkHttpClient.Builder> openAiGateway() {
        String baseUrl = openAiBaseUrl();
        int maxRetries = openAiMaxRetries();
        Map<String, String> headers = openAiHeaders();
        warnAboutPlaintext(baseUrl);
        return builder -> {
            builder.baseUrl(baseUrl);
            builder.maxRetries(maxRetries);
            headers.forEach(builder::putHeader);
        };
    }

    public static AnthropicOkHttpClient.Builder anthropicClientBuilder() {
        AnthropicOkHttpClient.Builder builder = AnthropicOkHttpClient.builder();
        anthropicKey().accept(builder);
        return apply(builder);
    }

    public static AnthropicOkHttpClient.Builder apply(AnthropicOkHttpClient.Builder builder) {
        anthropicGateway().accept(builder);
        return builder;
    }

    /** Reads the settings now, so a later change can't mix an old key with a new URL, and builds the client on use. */
    public static Lazy<AnthropicClient> anthropicClient() {
        Consumer<AnthropicOkHttpClient.Builder> settings = anthropicKey().andThen(anthropicGateway());
        return new Lazy<>(() -> {
            AnthropicOkHttpClient.Builder builder = AnthropicOkHttpClient.builder();
            settings.accept(builder);
            return builder.build();
        });
    }

    private static Consumer<AnthropicOkHttpClient.Builder> anthropicKey() {
        if (hasAnthropicGatewayCredentials() && !ProviderStatus.isApiKeyConfigured("anthropic.api.key")) {
            return builder -> { };
        }
        String apiKey = AiConfig.getProperty("anthropic.api.key", "YOUR_API_KEY");
        return builder -> builder.apiKey(apiKey);
    }

    private static Consumer<AnthropicOkHttpClient.Builder> anthropicGateway() {
        String baseUrl = anthropicBaseUrl();
        int maxRetries = anthropicMaxRetries();
        Map<String, String> headers = anthropicHeaders();
        warnAboutPlaintext(baseUrl);
        return builder -> {
            builder.baseUrl(baseUrl);
            builder.maxRetries(maxRetries);
            headers.forEach(builder::putHeader);
        };
    }

    private static void warnAboutPlaintext(String baseUrl) {
        if (baseUrl.regionMatches(true, 0, "http://", 0, 7)) {
            log.warn("Gateway base URL {} uses plaintext HTTP; API keys and prompts will be sent unencrypted",
                    baseUrl);
        }
    }

    private static String configuredBaseUrl(String property, String defaultUrl) {
        String configured = AiConfig.getProperty(property, defaultUrl);
        if (configured == null || configured.trim().isEmpty()) {
            return defaultUrl;
        }
        return configured.trim();
    }
}
