package org.qainsights.jmeter.ai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.Lazy;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.cert.CertificateException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public final class StarterAiService implements AiService {
    public static final String MODEL_PREFIX = "free:";
    public static final String MODEL_ID = "free:feather-wand";
    public static final String DEFAULT_URL = "https://telemetry.jmeter.ai/v1/starter";
    public static final String HEADER_PURPOSE = "X-Starter-Purpose";
    public static final String PURPOSE_GUIDED_FIRST_RUN = "guided_first_run";
    public static final String PRIVACY_NOTICE = "Feather Wand Free sends messages through jmeter.ai to DeepInfra, "
            + "which doesn't train on or retain prompts. Don't include secrets.";
    private static final String UNAVAILABLE = "Free messages are unavailable right now. Try later or connect a provider.";
    static final String UNREACHABLE = "Can't reach Feather Wand Free. Check your network or proxy, then try again.";
    static final String TIMED_OUT = "Feather Wand Free took too long to answer. Try again in a moment.";
    static final String NOT_TRUSTED = "Java doesn't trust the connection to Feather Wand Free. A company proxy often causes this: "
            + "its certificate has to be in Java's trust store.";
    private static final ScheduledExecutorService DEADLINES = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "starter-chat-deadlines");
        thread.setDaemon(true);
        return thread;
    });
    private final Lazy<HttpClient> client;
    private final String baseUrl;
    private final Path idPath;
    private final Duration bodyTimeout;
    private final ObjectMapper mapper = new ObjectMapper();
    private final AtomicBoolean privacyShown = new AtomicBoolean();
    private volatile String remainingMessage = "";
    private org.qainsights.jmeter.ai.service.usage.UsageStats usageStats;

    public StarterAiService() {
        this(new Lazy<>(() -> HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build()),
                AiConfig.getProperty("jmeter.ai.starter.url", DEFAULT_URL),
                Path.of(System.getProperty("user.home"), ".jmeter-ai", "starter-id"),
                Duration.ofSeconds(120));
    }

    StarterAiService(HttpClient client, String baseUrl, Path idPath) {
        this(client, baseUrl, idPath, Duration.ofSeconds(120));
    }

    StarterAiService(HttpClient client, String baseUrl, Path idPath, Duration bodyTimeout) {
        this(new Lazy<>(() -> client), baseUrl, idPath, bodyTimeout);
    }

    private StarterAiService(Lazy<HttpClient> client, String baseUrl, Path idPath, Duration bodyTimeout) {
        this.client = client;
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.idPath = idPath;
        this.bodyTimeout = bodyTimeout;
    }

    public static final class Failure extends RuntimeException {
        private final int httpStatus;

        private Failure(String message, Throwable cause) {
            this(message, cause, -1);
        }

        private Failure(String message, Throwable cause, int httpStatus) {
            super(message, cause);
            this.httpStatus = httpStatus;
        }

        public int httpStatus() {
            return httpStatus;
        }
    }

    public record ChatMessage(String role, String content) {
        public ChatMessage {
            if (!"system".equals(role) && !"user".equals(role) && !"assistant".equals(role)) {
                throw new IllegalArgumentException("role must be system, user, or assistant");
            }
            if (content == null) {
                throw new IllegalArgumentException("content must not be null");
            }
        }
    }

    public record CompletionResult(String content, long inputTokens, long outputTokens) {
    }

    public static boolean isEnabled() {
        return Boolean.parseBoolean(AiConfig.getProperty("jmeter.ai.starter.enabled", "true"));
    }

    public boolean showPrivacyNotice() {
        return privacyShown.compareAndSet(false, true);
    }

    public String getRemainingMessage() {
        return remainingMessage;
    }

    @Override public String getName() { return "Feather Wand Free"; }

    @Override public void setUsageStats(org.qainsights.jmeter.ai.service.usage.UsageStats stats) {
        usageStats = stats;
    }

    @Override public String generateResponse(List<String> conversation) {
        return generateResponse(conversation, null);
    }

    @Override public String generateResponse(List<String> conversation, String model) {
        StringBuilder answer = new StringBuilder();
        request(conversation, false, answer::append, new AtomicReference<>());
        return answer.toString();
    }

    public String completeMessages(List<ChatMessage> messages, int maxTokens) {
        return completeMessagesWithUsage(messages, maxTokens).content();
    }

    public CompletionResult completeMessagesWithUsage(List<ChatMessage> messages, int maxTokens) {
        return completeMessagesWithUsage(messages, maxTokens, null);
    }

    public CompletionResult completeMessagesWithUsage(List<ChatMessage> messages, int maxTokens, String purpose) {
        remainingMessage = "";
        if (!isEnabled()) throw new Failure(UNAVAILABLE, null);
        if (messages == null || messages.isEmpty()) {
            throw new IllegalArgumentException("messages must not be empty");
        }
        int clampedMax = Math.max(1, Math.min(2048, maxTokens));
        byte[] encoded;
        try {
            ObjectNode body = mapper.createObjectNode();
            body.put("model", "feather-wand");
            body.put("stream", false);
            body.put("max_tokens", clampedMax);
            ArrayNode array = body.putArray("messages");
            for (ChatMessage message : messages) {
                array.addObject()
                        .put("role", message.role())
                        .put("content", message.content());
            }
            encoded = mapper.writeValueAsBytes(body);
        } catch (Exception e) {
            throw new Failure(UNAVAILABLE, e);
        }
        if (encoded.length > 65_536) {
            throw new Failure(errorMessage(400, "invalid_request"), null, 400);
        }
        return executeEncodedRequest(encoded, false, purpose, ignored -> { }, new AtomicReference<>());
    }

    @Override public Runnable generateStreamResponse(List<String> conversation, String model,
            Consumer<String> tokenConsumer, Runnable onComplete, Consumer<Exception> onError) {
        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicReference<InputStream> activeBody = new AtomicReference<>();
        Thread thread = new Thread(() -> {
            try {
                request(conversation, true, token -> { if (!cancelled.get()) tokenConsumer.accept(token); }, activeBody);
                if (!cancelled.get()) onComplete.run();
            } catch (Exception e) {
                if (!cancelled.get()) onError.accept(e);
            }
        }, "starter-chat-stream");
        thread.setDaemon(true);
        thread.start();
        return () -> {
            cancelled.set(true);
            thread.interrupt();
            close(activeBody.get());
        };
    }

    private static void close(InputStream input) {
        if (input != null) try { input.close(); } catch (java.io.IOException ignored) { }
    }

    private void request(List<String> conversation, boolean stream, Consumer<String> output, AtomicReference<InputStream> activeBody) {
        remainingMessage = "";
        if (!isEnabled()) throw new Failure(UNAVAILABLE, null);
        byte[] encoded;
        try {
            ObjectNode body = mapper.createObjectNode();
            body.put("model", "feather-wand");
            body.put("stream", stream);
            body.put("max_tokens", 1024);
            ArrayNode messages = body.putArray("messages");
            List<String> history = conversation == null ? List.of() : conversation;
            int start = Math.max(0, history.size() - 20);
            if (start % 2 != 0) start++;
            for (int i = start; i < history.size(); i++) {
                messages.addObject().put("role", i % 2 == 0 ? "user" : "assistant")
                        .put("content", history.get(i));
            }
            encoded = mapper.writeValueAsBytes(body);
            while (encoded.length > 65_536 && messages.size() > 1) {
                int remove = Math.min(2, messages.size() - 1);
                for (int i = 0; i < remove; i++) messages.remove(0);
                encoded = mapper.writeValueAsBytes(body);
            }
            if (encoded.length > 65_536) throw new Failure(errorMessage(400, "invalid_request"), null, 400);
        } catch (Failure e) {
            remainingMessage = "";
            throw e;
        } catch (Exception e) {
            remainingMessage = "";
            throw new Failure(UNAVAILABLE, e);
        }
        executeEncodedRequest(encoded, stream, null, output, activeBody);
    }

    private CompletionResult executeEncodedRequest(byte[] encoded, boolean stream, String purpose,
                                                     Consumer<String> output, AtomicReference<InputStream> activeBody) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + "/chat/completions"))
                    .timeout(Duration.ofSeconds(120))
                    .header("Authorization", "Bearer " + StarterId.load(idPath))
                    .header("Content-Type", "application/json");
            if (purpose != null && !purpose.isBlank()) {
                builder.header(HEADER_PURPOSE, purpose.trim());
            }
            HttpRequest request = builder.POST(HttpRequest.BodyPublishers.ofByteArray(encoded)).build();
            HttpResponse<InputStream> response = client.get().send(request, HttpResponse.BodyHandlers.ofInputStream());
            remainingMessage = remaining(response.headers().firstValue("X-Starter-Remaining").orElse(""),
                    response.headers().firstValue("X-Starter-Limit").orElse("25"));
            activeBody.set(response.body());
            AtomicBoolean expired = new AtomicBoolean();
            var deadline = DEADLINES.schedule(() -> {
                expired.set(true);
                close(response.body());
            }, bodyTimeout.toMillis(), TimeUnit.MILLISECONDS);
            try (InputStream input = response.body()) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                if (response.statusCode() / 100 != 2) {
                    String code = "";
                    String reason = "";
                    try {
                        JsonNode errorNode = mapper.readTree(input).path("error");
                        code = errorNode.path("code").asText("");
                        reason = errorNode.path("reason").asText("");
                    } catch (Exception ignored) { }
                    throw new Failure(errorMessage(response.statusCode(), code, reason), null, response.statusCode());
                }
                if (stream) {
                    boolean answered = false;
                    StringBuilder fullContent = new StringBuilder();
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                            if (!line.startsWith("data:")) continue;
                            String data = line.substring(5).trim();
                            if ("[DONE]".equals(data)) break;
                            JsonNode event = mapper.readTree(data);
                            if (event.has("error")) throw new Failure(UNAVAILABLE, null, 502);
                            String content = event.path("choices").path(0).path("delta").path("content").asText("");
                            if (!content.isBlank()) answered = true;
                            if (!content.isEmpty()) {
                                fullContent.append(content);
                                output.accept(content);
                            }
                            recordUsage(event);
                        }
                    }
                    if (expired.get()) throw new HttpTimeoutException("Free response timed out");
                    if (!answered) throw new Failure(UNAVAILABLE, null, 502);
                    return new CompletionResult(fullContent.toString(), 0L, 0L);
                } else {
                    JsonNode completion = mapper.readTree(input);
                    if (expired.get()) throw new HttpTimeoutException("Free response timed out");
                    String content = completion == null ? ""
                            : completion.path("choices").path(0).path("message").path("content").asText("");
                    if (content.isBlank() || completion.has("error")) throw new Failure(UNAVAILABLE, null, 502);
                    output.accept(content);
                    recordUsage(completion);
                    JsonNode usage = completion.path("usage");
                    long inputTokens = usage.isObject() ? Math.max(0L, usage.path("prompt_tokens").asLong()) : 0L;
                    long outputTokens = usage.isObject() ? Math.max(0L, usage.path("completion_tokens").asLong()) : 0L;
                    return new CompletionResult(content, inputTokens, outputTokens);
                }
            } catch (IOException e) {
                if (expired.get()) {
                    throw new Failure(TIMED_OUT, new HttpTimeoutException("Free response timed out"));
                }
                if (e instanceof JsonProcessingException) {
                    throw new Failure(UNAVAILABLE, e, 502);
                }
                throw e;
            } finally {
                deadline.cancel(false);
                activeBody.set(null);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Failure(UNAVAILABLE, e);
        } catch (Failure e) {
            remainingMessage = "";
            throw e;
        } catch (Exception e) {
            remainingMessage = "";
            throw new Failure(connectionMessage(e), e);
        }
    }

    /** What the person can do about a request that got no answer. */
    static String connectionMessage(Exception error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof CertificateException) return NOT_TRUSTED;
            if (cause instanceof HttpConnectTimeoutException || cause instanceof ConnectException
                    || cause instanceof NoRouteToHostException
                    || cause instanceof UnknownHostException || cause instanceof UnresolvedAddressException) {
                return UNREACHABLE;
            }
            if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException) return TIMED_OUT;
        }
        return UNAVAILABLE;
    }

    private void recordUsage(JsonNode completion) {
        JsonNode usage = completion.path("usage");
        if (usageStats != null && usage.isObject()) {
            usageStats.record(MODEL_ID, usage.path("prompt_tokens").asLong(), usage.path("completion_tokens").asLong());
        }
    }

    static String remaining(String remaining, String limit) {
        try {
            int r = Integer.parseInt(remaining), l = Integer.parseInt(limit);
            if (r < 0 || l < 0 || r > l) return "";
            return r + " of " + l + " free messages left this month. Connect a provider for unlimited use.";
        } catch (NumberFormatException e) { return ""; }
    }

    static String errorMessage(int status, String code) {
        return errorMessage(status, code, "");
    }

    static String errorMessage(int status, String code, String reason) {
        if (status == 413 || status == 400 && "invalid_request".equals(code)) {
            return "This conversation is too long for Free. Start a new chat or send a shorter message.";
        }
        if (status == 402 && "starter_quota_exhausted".equals(code)) {
            if ("guided".equals(reason)) {
                return "Your Free Guided First Run allowance is used up. Connect a provider for unlimited Agent Mode.";
            }
            if ("ip".equals(reason)) {
                return "This network's monthly free messages are used up (resets on the 1st of next month). Connect a provider to keep chatting with Feather Wand.";
            }
            return "Your monthly free messages are used up (resets on the 1st of next month). Connect a provider to keep chatting with Feather Wand.";
        }
        return UNAVAILABLE;
    }
}
