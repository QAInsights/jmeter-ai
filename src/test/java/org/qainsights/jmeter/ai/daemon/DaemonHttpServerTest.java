package org.qainsights.jmeter.ai.daemon;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.service.session.ConversationStore;

class DaemonHttpServerTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String TOKEN = "test-secret-token-12345";

    private DaemonHttpServer server;
    private HttpClient client;

    @BeforeAll
    static void init() throws Exception {
        Path jmeterHome = Path.of("/tmp/apache-jmeter-5.6.3");
        HeadlessJMeterBootstrap.initialize(java.nio.file.Files.isDirectory(jmeterHome) ? jmeterHome : null, null);
    }

    @BeforeEach
    void setUp(@TempDir Path tempDir) throws Exception {
        server = new DaemonHttpServer(0, TOKEN, tempDir.resolve("user.properties"),
                new ConversationStore(tempDir.resolve("sessions")), () -> { });
        server.start();
        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.close();
        }
    }

    @Test
    void enforcesBearerAuthAndRejectsForeignOrigins() throws Exception {
        HttpResponse<String> noAuth = client.send(
                HttpRequest.newBuilder(URI.create(server.url() + "/api/v1/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(401, noAuth.statusCode());

        HttpResponse<String> badOrigin = client.send(
                HttpRequest.newBuilder(URI.create(server.url() + "/api/v1/health"))
                        .header("Authorization", "Bearer " + TOKEN)
                        .header("Origin", "https://evil.example.com")
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(403, badOrigin.statusCode());
    }

    @Test
    void repairRejectsAMissingProblem() throws Exception {
        HttpResponse<String> response = post("/api/v1/plan/xml/repair", JSON.writeValueAsString(Map.of("text", "<a>")));
        assertEquals(400, response.statusCode());
        assertEquals("problem is required", JSON.readTree(response.body()).path("error").asText());
    }

    @Test
    void servesHealthPlanModelsSessionsAndMcp() throws Exception {
        HttpResponse<String> health = get("/api/v1/health");
        assertEquals(200, health.statusCode());
        JsonNode healthJson = JSON.readTree(health.body());
        assertTrue(healthJson.path("ok").asBoolean());
        assertEquals(server.mcpUrl(), healthJson.path("mcpUrl").asText());

        HttpResponse<String> plan = get("/api/v1/plan?includeXml=true");
        assertEquals(200, plan.statusCode());
        JsonNode planJson = JSON.readTree(plan.body());
        assertTrue(planJson.path("root").has("children"));
        String xml = planJson.path("xml").asText();
        assertTrue(xml.contains("jmeterTestPlan") || xml.contains("TestPlan"), () -> "Unexpected XML: " + xml);

        HttpResponse<String> sessions = get("/api/v1/sessions");
        assertEquals(200, sessions.statusCode());
        assertTrue(JSON.readTree(sessions.body()).has("activeSessionId"));

        // Verify Streamable HTTP MCP endpoint works headlessly
        String initPayload = JSON.writeValueAsString(Map.of(
                "jsonrpc", "2.0",
                "id", 1,
                "method", "initialize",
                "params", Map.of(
                        "protocolVersion", "2025-06-18",
                        "capabilities", Map.of(),
                        "clientInfo", Map.of("name", "vscode-test", "version", "0.1.0"))));
        HttpResponse<String> initRes = post("/mcp", initPayload);
        assertEquals(200, initRes.statusCode());
        assertEquals("feather-wand", JSON.readTree(initRes.body()).path("result").path("serverInfo").path("name").asText());

        String listPayload = JSON.writeValueAsString(Map.of(
                "jsonrpc", "2.0",
                "id", 2,
                "method", "tools/list",
                "params", Map.of()));
        HttpResponse<String> listRes = post("/mcp", listPayload);
        assertEquals(200, listRes.statusCode());
        assertTrue(JSON.readTree(listRes.body()).path("result").path("tools").size() >= 24);

        String callPayload = JSON.writeValueAsString(Map.of(
                "jsonrpc", "2.0",
                "id", 3,
                "method", "tools/call",
                "params", Map.of("name", "get_tree_state", "arguments", Map.of("depth", -1))));
        HttpResponse<String> callRes = post("/mcp", callPayload);
        assertEquals(200, callRes.statusCode());
        assertTrue(callRes.body().contains("Test Plan"));

        // Workload calculator endpoint
        HttpResponse<String> workload = post("/api/v1/workload/calculate",
                JSON.writeValueAsString(Map.of("query", "100 rps for 10 min")));
        assertEquals(200, workload.statusCode());
        assertTrue(JSON.readTree(workload.body()).path("threads").asInt() > 0);
    }

    @Test
    void supportsScriptRoundTripAndQuickReplies() throws Exception {
        HttpResponse<String> qr = get("/api/v1/quick-replies");
        assertEquals(200, qr.statusCode());
        assertEquals(7, JSON.readTree(qr.body()).path("replies").size());

        HttpResponse<String> prompts = get("/api/v1/prompts");
        assertEquals(200, prompts.statusCode());
        assertTrue(JSON.readTree(prompts.body()).path("prompts").size() >= 6);

        // Add ThreadGroup then JSR223 sampler via MCP, then update its script via REST API
        String addTgPayload = JSON.writeValueAsString(Map.of(
                "jsonrpc", "2.0",
                "id", 4,
                "method", "tools/call",
                "params", Map.of("name", "add_element", "arguments", Map.of(
                        "element_type", "ThreadGroup",
                        "parent_id", "Test Plan",
                        "name", "Users",
                        "config", Map.of()))));
        HttpResponse<String> addTgRes = post("/mcp", addTgPayload);
        assertEquals(200, addTgRes.statusCode());
        assertFalse(JSON.readTree(addTgRes.body()).path("result").path("isError").asBoolean(false), addTgRes.body());

        String addPayload = JSON.writeValueAsString(Map.of(
                "jsonrpc", "2.0",
                "id", 5,
                "method", "tools/call",
                "params", Map.of("name", "add_element", "arguments", Map.of(
                        "element_type", "JSR223Sampler",
                        "parent_id", "Test Plan/Users",
                        "name", "ScriptNode",
                        "config", Map.of("script", "log.info('initial')")))));
        HttpResponse<String> addRes = post("/mcp", addPayload);
        assertEquals(200, addRes.statusCode());
        assertFalse(JSON.readTree(addRes.body()).path("result").path("isError").asBoolean(false), addRes.body());

        HttpResponse<String> updateScript = post("/api/v1/plan/element/script",
                JSON.writeValueAsString(Map.of("id", "Test Plan/Users/ScriptNode", "script", "log.info('edited')")));
        assertEquals(200, updateScript.statusCode());

        HttpResponse<String> details = get("/api/v1/plan/element?id=Test%20Plan%2FUsers%2FScriptNode");
        assertEquals(200, details.statusCode());
        assertEquals("log.info('edited')", JSON.readTree(details.body()).path("script").asText());
    }

    @Test
    void searchesAndTogglesPlanElements() throws Exception {
        String addPayload = JSON.writeValueAsString(Map.of(
                "jsonrpc", "2.0", "id", 1, "method", "tools/call",
                "params", Map.of("name", "add_element", "arguments", Map.of(
                        "element_type", "ThreadGroup", "parent_id", "Test Plan",
                        "name", "Users & Admins", "config", Map.of()))));
        assertEquals(200, post("/mcp", addPayload).statusCode());

        JsonNode found = JSON.readTree(get("/api/v1/plan/search?q=users%20%26").body());
        assertEquals(1, found.path("ids").size());
        String id = found.path("ids").get(0).asText();
        assertEquals("Test Plan/Users & Admins", id);
        assertEquals(0, JSON.readTree(get("/api/v1/plan/search?q=").body()).path("ids").size());

        HttpResponse<String> disabled = post("/api/v1/plan/element/enabled",
                JSON.writeValueAsString(Map.of("id", id, "enabled", false)));
        assertEquals(200, disabled.statusCode());
        assertFalse(JSON.readTree(get("/api/v1/plan/element?id=Test%20Plan%2FUsers%20%26%20Admins").body())
                .path("enabled").asBoolean());

        assertEquals(404, post("/api/v1/plan/element/enabled",
                JSON.writeValueAsString(Map.of("id", "Nope", "enabled", false))).statusCode());
        assertEquals(400, post("/api/v1/plan/element/enabled",
                JSON.writeValueAsString(Map.of("id", id))).statusCode());
        assertEquals(400, post("/api/v1/plan/element/enabled",
                JSON.writeValueAsString(Map.of("id", "Test Plan", "enabled", false))).statusCode());
    }

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create(server.url() + path))
                .header("Authorization", "Bearer " + TOKEN)
                .GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String jsonBody) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create(server.url() + path))
                .header("Authorization", "Bearer " + TOKEN)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build(), HttpResponse.BodyHandlers.ofString());
    }
}
