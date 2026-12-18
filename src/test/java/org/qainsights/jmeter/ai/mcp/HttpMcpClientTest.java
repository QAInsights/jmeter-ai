package org.qainsights.jmeter.ai.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HttpMcpClientTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private HttpServer server;
    private URI endpoint;
    private final List<String> seen = new CopyOnWriteArrayList<>();
    private volatile boolean events;
    private volatile boolean expireSession;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/mcp", this::handle);
        server.createContext("/moved", exchange -> {
            exchange.getResponseHeaders().add("Location", "http://127.0.0.1:" + server.getAddress().getPort() + "/mcp");
            exchange.sendResponseHeaders(307, -1);
            exchange.close();
        });
        server.start();
        endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/mcp");
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String session = exchange.getRequestHeaders().getFirst("Mcp-Session-Id");
        if ("DELETE".equals(method)) {
            seen.add("DELETE " + session + " " + exchange.getRequestHeaders().getFirst("MCP-Protocol-Version"));
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
            return;
        }
        if (!"Bearer good".equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
            exchange.sendResponseHeaders(401, -1);
            exchange.close();
            return;
        }
        JsonNode message = MAPPER.readTree(exchange.getRequestBody());
        String rpc = message.path("method").asText();
        seen.add(rpc + " session=" + session + " version="
                + exchange.getRequestHeaders().getFirst("MCP-Protocol-Version"));
        if (!message.has("id")) {
            exchange.sendResponseHeaders(202, -1);
            exchange.close();
            return;
        }
        if (expireSession && !"initialize".equals(rpc)) {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }
        String result = switch (rpc) {
            case "initialize" -> "{\"protocolVersion\":\"2025-03-26\",\"serverInfo\":{\"name\":\"fake\"}}";
            case "tools/list" -> "{\"tools\":[{\"name\":\"list_issues\",\"description\":\"List\","
                    + "\"inputSchema\":{\"type\":\"object\"},\"annotations\":{\"readOnlyHint\":true}}]}";
            default -> "{\"content\":[{\"type\":\"text\",\"text\":\"issue 7: "
                    + message.path("params").path("arguments").path("repo").asText() + "\"}]}";
        };
        String response = "{\"jsonrpc\":\"2.0\",\"id\":" + message.get("id") + ",\"result\":" + result + "}";
        if ("initialize".equals(rpc)) {
            exchange.getResponseHeaders().add("Mcp-Session-Id", "s1");
        }
        byte[] body;
        if (events) {
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            body = ("event: message\ndata: {\"jsonrpc\":\"2.0\",\"method\":\"notifications/progress\"}\n\n"
                    + "event: message\ndata: " + response + "\n\n").getBytes(StandardCharsets.UTF_8);
        } else {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            body = response.getBytes(StandardCharsets.UTF_8);
        }
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private HttpMcpClient client(String token) {
        return new HttpMcpClient(endpoint, Map.of("Authorization", "Bearer " + token), 5_000);
    }

    @Test
    void handshakeListAndCallOverPlainJsonKeepTheSession() {
        HttpMcpClient client = client("good");
        assertEquals("2025-03-26", client.initialize());
        List<McpTool> tools = client.listTools();
        assertEquals("list_issues", tools.get(0).name());
        assertEquals(Boolean.TRUE, tools.get(0).readOnlyHint());
        McpToolResult result = client.callTool("list_issues", Map.of("repo", "a/b"));
        assertFalse(result.isError());
        assertEquals("issue 7: a/b", result.text());
        client.close();

        assertEquals("initialize session=null version=null", seen.get(0));
        assertEquals("notifications/initialized session=s1 version=2025-03-26", seen.get(1));
        assertEquals("tools/list session=s1 version=2025-03-26", seen.get(2));
        assertEquals("DELETE s1 2025-03-26", seen.get(seen.size() - 1));
    }

    @Test
    void answersSentAsAnEventStreamAreRead() {
        events = true;
        HttpMcpClient client = client("good");
        client.initialize();
        assertEquals(1, client.listTools().size());
        assertEquals("issue 7: x/y", client.callTool("list_issues", Map.of("repo", "x/y")).text());
    }

    @Test
    void aRefusedTokenIsReportedWithoutEchoingIt() {
        McpException error = assertThrows(McpException.class, () -> client("secret-bad").initialize());
        assertTrue(error.getMessage().contains("refused the token (HTTP 401)"), error.getMessage());
        assertFalse(error.getMessage().contains("secret-bad"));
    }

    @Test
    void redirectsAreNotFollowedSoTheTokenStaysWithTheConfiguredHost() {
        HttpMcpClient client = new HttpMcpClient(URI.create(endpoint.toString().replace("/mcp", "/moved")),
                Map.of("Authorization", "Bearer good"), 5_000);
        McpException error = assertThrows(McpException.class, client::initialize);
        assertTrue(error.getMessage().contains("redirect"), error.getMessage());
        assertTrue(seen.isEmpty());
    }

    @Test
    void aServerThatStallsMidAnswerIsCutOffAtTheTimeout() {
        server.createContext("/stall", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write("event: message\n".getBytes(StandardCharsets.UTF_8));
            exchange.getResponseBody().flush();
        });
        HttpMcpClient client = new HttpMcpClient(URI.create(endpoint.toString().replace("/mcp", "/stall")),
                Map.of(), 500);
        long started = System.currentTimeMillis();
        McpException error = assertThrows(McpException.class, client::initialize);
        assertTrue(error.getMessage().contains("within 500ms"), error.getMessage());
        assertTrue(System.currentTimeMillis() - started < 4_000);
    }

    @Test
    void anAddressThatIsNotAnMcpServerIsRejected() {
        for (String body : List.of("{\"status\":\"ok\"}", "<html>hello</html>")) {
            String path = "/plain" + body.length();
            server.createContext(path, exchange -> {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            HttpMcpClient client = new HttpMcpClient(URI.create(endpoint.toString().replace("/mcp", path)),
                    Map.of(), 5_000);
            McpException error = assertThrows(McpException.class, client::initialize);
            assertTrue(error.getMessage().contains("as an MCP server"), error.getMessage());
        }
    }

    @Test
    void aDroppedSessionIsNoticed() {
        HttpMcpClient client = client("good");
        client.initialize();
        assertFalse(client.sessionEnded());
        expireSession = true;
        assertThrows(McpException.class, client::listTools);
        assertTrue(client.sessionEnded());
    }
}
