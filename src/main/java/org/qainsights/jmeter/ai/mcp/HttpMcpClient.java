package org.qainsights.jmeter.ai.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * MCP client for a server reached by URL over the Streamable HTTP transport: every message is a POST, and
 * the answer comes back either as one JSON object or as a short event stream that ends with it.
 * <p>
 * Redirects are not followed, so the headers that carry the user's token only ever go to the configured
 * address.
 */
public final class HttpMcpClient extends JsonRpcMcpClient {

    private static final String SESSION_HEADER = "Mcp-Session-Id";
    private static final int MAX_ERROR_BODY = 500;
    /** A response larger than this is not a tool result worth holding in memory. */
    private static final int MAX_BODY_CHARS = 8_000_000;

    private final HttpClient http;
    private final URI endpoint;
    private final Map<String, String> headers;
    private final long timeoutMillis;
    private final AtomicLong nextId = new AtomicLong(1);
    private volatile String sessionId;
    private volatile String protocolVersion;
    private volatile boolean closed;
    private volatile boolean sessionEnded;

    public HttpMcpClient(URI endpoint, Map<String, String> headers, long timeoutMillis) {
        if (endpoint == null || timeoutMillis <= 0) {
            throw new IllegalArgumentException("An endpoint and a positive timeout are required");
        }
        this.endpoint = endpoint;
        this.headers = new LinkedHashMap<>(headers == null ? Map.of() : headers);
        this.timeoutMillis = timeoutMillis;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.min(timeoutMillis, 20_000)))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /** True once the server has dropped this session, so a new client is needed. */
    public boolean sessionEnded() {
        return sessionEnded;
    }

    @Override
    protected void negotiated(String version) {
        protocolVersion = version;
    }

    @Override
    protected JsonNode request(String method, JsonNode params) {
        if (closed) {
            throw new McpException("MCP client is closed; cannot call " + method);
        }
        long id = nextId.getAndIncrement();
        ObjectNode message = mapper.createObjectNode();
        message.put("jsonrpc", "2.0");
        message.put("id", id);
        message.put("method", method);
        message.set("params", params);
        JsonNode response = post(message, id, method);
        if (response == null || response.path("id").asLong(-1) != id
                || !(response.has("result") || response.has("error"))) {
            throw new McpException(endpoint.getHost() + " did not answer '" + method
                    + "' as an MCP server. Check the address.");
        }
        if (response.has("error")) {
            JsonNode error = response.get("error");
            throw new McpException("MCP server rejected '" + method + "': "
                    + error.path("message").asText("unknown error") + " (code " + error.path("code").asInt() + ")");
        }
        return response.path("result");
    }

    @Override
    protected void notifyServer(String method, JsonNode params) {
        ObjectNode message = mapper.createObjectNode();
        message.put("jsonrpc", "2.0");
        message.put("method", method);
        message.set("params", params);
        post(message, -1, method);
    }

    /**
     * Posts one message and returns the response with this id, or null when the server sends none. The
     * whole exchange, body included, is held to the timeout: a server that stalls mid-answer is cut off.
     */
    private JsonNode post(ObjectNode message, long id, String method) {
        AtomicReference<InputStream> open = new AtomicReference<>();
        CompletableFuture<JsonNode> answer = new CompletableFuture<>();
        Thread worker = new Thread(() -> {
            try {
                answer.complete(exchange(message, id, method, open));
            } catch (RuntimeException e) {
                answer.completeExceptionally(e);
            }
        }, "mcp-http-" + method);
        worker.setDaemon(true);
        worker.start();
        try {
            return answer.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            abandon(worker, open);
            throw new McpException(endpoint.getHost() + " did not answer '" + method + "' within "
                    + timeoutMillis + "ms", e);
        } catch (InterruptedException e) {
            abandon(worker, open);
            Thread.currentThread().interrupt();
            throw new McpException("Interrupted while waiting for '" + method + "'", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof McpException known) {
                throw known;
            }
            throw new McpException("MCP request '" + method + "' failed: " + e.getCause().getMessage(),
                    e.getCause());
        }
    }

    private static void abandon(Thread worker, AtomicReference<InputStream> open) {
        worker.interrupt();
        InputStream body = open.get();
        if (body != null) {
            try {
                body.close();
            } catch (IOException ignored) {
                // The read is being given up anyway.
            }
        }
    }

    private JsonNode exchange(ObjectNode message, long id, String method, AtomicReference<InputStream> open) {
        HttpRequest.Builder request = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofMillis(timeoutMillis))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream");
        headers.forEach((name, value) -> {
            try {
                request.header(name, value);
            } catch (IllegalArgumentException e) {
                throw new McpException("'" + name + "' cannot be sent as a request header.");
            }
        });
        if (sessionId != null) {
            request.header(SESSION_HEADER, sessionId);
        }
        if (protocolVersion != null) {
            request.header("MCP-Protocol-Version", protocolVersion);
        }
        try {
            request.POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(message)));
            HttpResponse<InputStream> response = http.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                open.set(body);
                int status = response.statusCode();
                if (status < 200 || status >= 300) {
                    throw new McpException(failure(status, read(body, MAX_ERROR_BODY)));
                }
                response.headers().firstValue(SESSION_HEADER).ifPresent(value -> sessionId = value);
                if (id < 0 || status == 202) {
                    return null;
                }
                String type = response.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
                return type.startsWith("text/event-stream") ? fromEvents(body, id)
                        : parse(read(body, MAX_BODY_CHARS));
            }
        } catch (IOException e) {
            throw new McpException("Could not reach " + endpoint.getHost() + " for '" + method + "': "
                    + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new McpException("Interrupted while waiting for '" + method + "'", e);
        }
    }

    /** Reads server-sent events until the response with this id arrives; other messages are skipped. */
    private JsonNode fromEvents(InputStream body, long id) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8));
        StringBuilder data = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.startsWith("data:")) {
                if (data.length() > 0) {
                    data.append('\n');
                }
                data.append(line.substring(5).stripLeading());
                if (data.length() > MAX_BODY_CHARS) {
                    throw new McpException("The server's answer is too large to read.");
                }
            } else if (line.isEmpty() && data.length() > 0) {
                JsonNode message = parse(data.toString());
                data.setLength(0);
                if (message != null && message.path("id").asLong(-1) == id
                        && (message.has("result") || message.has("error"))) {
                    return message;
                }
            }
        }
        JsonNode last = data.length() == 0 ? null : parse(data.toString());
        return last != null && last.path("id").asLong(-1) == id ? last : null;
    }

    private JsonNode parse(String text) {
        try {
            return mapper.readTree(text);
        } catch (IOException e) {
            return null;
        }
    }

    private String failure(int status, String body) {
        String host = endpoint.getHost();
        if (status == 401 || status == 403) {
            return host + " refused the token (HTTP " + status + "). Check that it is valid and has access.";
        }
        if (status == 404 && sessionId != null) {
            sessionEnded = true;
            return host + " ended the session (HTTP 404).";
        }
        if (status >= 300 && status < 400) {
            return host + " answered with a redirect (HTTP " + status + "), which is not followed. "
                    + "Use the server's final address.";
        }
        String detail = body.strip();
        return host + " answered HTTP " + status + (detail.isEmpty() ? "." : ": " + detail);
    }

    private static String read(InputStream body, int limit) throws IOException {
        InputStreamReader reader = new InputStreamReader(body, StandardCharsets.UTF_8);
        StringBuilder text = new StringBuilder();
        char[] buffer = new char[8192];
        int count;
        while ((count = reader.read(buffer)) >= 0) {
            text.append(buffer, 0, count);
            if (text.length() > limit) {
                if (limit == MAX_BODY_CHARS) {
                    throw new McpException("The server's answer is too large to read.");
                }
                return text.substring(0, limit);
            }
        }
        return text.toString();
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        String session = sessionId;
        if (session == null) {
            return;
        }
        // Ends the server-side session; a server that does not support this answers 405, which is fine.
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(5))
                    .header(SESSION_HEADER, session).DELETE();
            if (protocolVersion != null) {
                request.header("MCP-Protocol-Version", protocolVersion);
            }
            headers.forEach(request::header);
            http.send(request.build(), HttpResponse.BodyHandlers.discarding());
        } catch (IOException | RuntimeException e) {
            // Nothing to clean up locally.
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
