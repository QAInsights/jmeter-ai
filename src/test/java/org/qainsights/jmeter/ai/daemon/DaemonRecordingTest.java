package org.qainsights.jmeter.ai.daemon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.service.session.ConversationStore;

class DaemonRecordingTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String TOKEN = "rec-test-token-123456";

    @BeforeAll
    static void initJMeter() throws Exception {
        Path cachedJMeter = Path.of("/tmp/apache-jmeter-5.6.3");
        Path jmeterHome;
        if (Files.isDirectory(cachedJMeter.resolve("bin"))) {
            jmeterHome = cachedJMeter;
        } else {
            jmeterHome = Path.of("target", "test-jmeter-home").toAbsolutePath();
            Files.createDirectories(jmeterHome.resolve("bin"));
        }
        HeadlessJMeterBootstrap.initialize(jmeterHome, null);
        if (org.apache.jmeter.util.JMeterUtils.getJMeterHome() == null) {
            org.apache.jmeter.util.JMeterUtils.setJMeterHome(jmeterHome.toString());
        }
    }

    private static boolean hasJMeterBin() {
        String home = org.apache.jmeter.util.JMeterUtils.getJMeterHome();
        return home != null && !home.isBlank() && Files.isDirectory(Path.of(home, "bin"));
    }

    @Test
    void manualProxyRecordingCapturesRealHttpSamplersAndBusinessSteps(@TempDir Path tmp) throws Exception {
        if (!hasJMeterBin()) {
            return;
        }

        HttpServer target = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        target.createContext("/api/hello", ex -> {
            byte[] body = "{\"ok\":true,\"step\":\"hello\"}".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json");
            ex.sendResponseHeaders(200, body.length);
            try (OutputStream out = ex.getResponseBody()) {
                out.write(body);
            }
        });
        target.createContext("/api/checkout", ex -> {
            byte[] body = "{\"orderId\":\"ORD-42\"}".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json");
            ex.sendResponseHeaders(200, body.length);
            try (OutputStream out = ex.getResponseBody()) {
                out.write(body);
            }
        });
        target.start();

        int targetPort = target.getAddress().getPort();
        String baseUri = "http://127.0.0.1:" + targetPort;

        Path props = tmp.resolve("user.properties");
        Files.writeString(props, "");
        ConversationStore store = new ConversationStore(tmp.resolve("conversations"));

        HttpClient direct = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

        try (DaemonHttpServer server = new DaemonHttpServer(0, TOKEN, props, store, () -> { })) {
            server.start();

            // 1. Start manual recording
            HttpResponse<String> startRes = postJson(direct, server.url() + "/api/v1/record/start",
                    "{\"mode\":\"manual\",\"baseUri\":\"" + baseUri + "\",\"port\":0,\"restrictToBaseHost\":false}");
            assertEquals(200, startRes.statusCode(), startRes.body());
            JsonNode started = JSON.readTree(startRes.body());
            assertTrue(started.path("active").asBoolean());
            assertEquals("manual", started.path("mode").asText());
            int proxyPort = started.path("port").asInt();
            assertTrue(proxyPort > 0, "Expected ephemeral proxy port");

            // 2. Send real HTTP traffic through JMeter's ProxyControl
            HttpClient proxied = HttpClient.newBuilder()
                    .proxy(ProxySelector.of(new InetSocketAddress("127.0.0.1", proxyPort)))
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

            HttpResponse<String> first = proxied.send(
                    HttpRequest.newBuilder(URI.create(baseUri + "/api/hello")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, first.statusCode());

            // 3. Open a named business step and send a second request
            HttpResponse<String> stepRes = postJson(direct, server.url() + "/api/v1/record/step",
                    "{\"name\":\"Checkout Flow\"}");
            assertEquals(200, stepRes.statusCode(), stepRes.body());

            HttpResponse<String> second = proxied.send(
                    HttpRequest.newBuilder(URI.create(baseUri + "/api/checkout")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, second.statusCode());

            // Give ProxyControl a moment to deliver the sampler asynchronously
            Thread.sleep(500);

            // 4. Stop recording and verify samplers were promoted into the active test plan
            HttpResponse<String> stopRes = postJson(direct, server.url() + "/api/v1/record/stop", "{}");
            assertEquals(200, stopRes.statusCode(), stopRes.body());
            JsonNode stopped = JSON.readTree(stopRes.body());
            assertFalse(stopped.path("active").asBoolean());
            assertTrue(stopped.path("sampleCount").asInt() >= 2,
                    "Expected at least 2 captured samplers, got: " + stopRes.body());

            // 5. Verify the live test plan XML contains both recorded paths and the step controller
            HttpResponse<String> planRes = direct.send(
                    HttpRequest.newBuilder(URI.create(server.url() + "/api/v1/plan?includeXml=true"))
                            .header("Authorization", "Bearer " + TOKEN)
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, planRes.statusCode());
            String xml = JSON.readTree(planRes.body()).path("xml").asText();
            assertTrue(xml.contains("/api/hello"), "Expected /api/hello in recorded JMX");
            assertTrue(xml.contains("/api/checkout"), "Expected /api/checkout in recorded JMX");
            assertTrue(xml.contains("Checkout Flow"), "Expected business step in recorded JMX");

            // 6. Verify AI recording input validation fails cleanly without sticking active
            HttpResponse<String> aiBad = postJson(direct, server.url() + "/api/v1/record/start",
                    "{\"mode\":\"ai\",\"baseUri\":\"\",\"prompt\":\"\"}");
            assertEquals(400, aiBad.statusCode());
            HttpResponse<String> statusAfter = direct.send(
                    HttpRequest.newBuilder(URI.create(server.url() + "/api/v1/record/status"))
                            .header("Authorization", "Bearer " + TOKEN)
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertFalse(JSON.readTree(statusAfter.body()).path("active").asBoolean());
        } finally {
            target.stop(0);
        }
    }

    @Test
    void manualProxyRecordingPreservesChronologicalOrderAndCleansUpEmptyRuns(@TempDir Path tmp) throws Exception {
        if (!hasJMeterBin()) {
            return;
        }

        HttpServer target = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        for (String endpoint : new String[] { "/api/login", "/api/cart", "/api/checkout" }) {
            target.createContext(endpoint, ex -> {
                byte[] body = ("{\"endpoint\":\"" + endpoint + "\"}").getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().set("Content-Type", "application/json");
                ex.sendResponseHeaders(200, body.length);
                try (OutputStream out = ex.getResponseBody()) {
                    out.write(body);
                }
            });
        }
        target.start();

        int targetPort = target.getAddress().getPort();
        String baseUri = "http://127.0.0.1:" + targetPort;
        Path props = tmp.resolve("user.properties");
        Files.writeString(props, "");
        ConversationStore store = new ConversationStore(tmp.resolve("conversations"));
        HttpClient direct = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

        try (DaemonHttpServer server = new DaemonHttpServer(0, TOKEN, props, store, () -> { })) {
            server.start();

            // 1. Start and stop an empty recording -> no orphaned Feather Wand Recording Thread Group
            HttpResponse<String> emptyStart = postJson(direct, server.url() + "/api/v1/record/start",
                    "{\"mode\":\"manual\",\"baseUri\":\"" + baseUri + "\",\"port\":0,\"restrictToBaseHost\":false}");
            assertEquals(200, emptyStart.statusCode(), emptyStart.body());
            HttpResponse<String> emptyStop = postJson(direct, server.url() + "/api/v1/record/stop", "{}");
            assertEquals(200, emptyStop.statusCode(), emptyStop.body());
            assertEquals(0, JSON.readTree(emptyStop.body()).path("sampleCount").asInt());

            HttpResponse<String> planAfterEmpty = direct.send(
                    HttpRequest.newBuilder(URI.create(server.url() + "/api/v1/plan?includeXml=true"))
                            .header("Authorization", "Bearer " + TOKEN)
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertFalse(JSON.readTree(planAfterEmpty.body()).path("xml").asText().contains("Feather Wand Recording"),
                    "Empty recording should not leave an orphaned Feather Wand Recording Thread Group");

            // 2. Record 3 sequential HTTP requests: login -> cart -> checkout
            HttpResponse<String> startRes = postJson(direct, server.url() + "/api/v1/record/start",
                    "{\"mode\":\"manual\",\"baseUri\":\"" + baseUri + "\",\"port\":0,\"restrictToBaseHost\":false}");
            assertEquals(200, startRes.statusCode(), startRes.body());
            int proxyPort = JSON.readTree(startRes.body()).path("port").asInt();

            HttpClient proxied = HttpClient.newBuilder()
                    .proxy(ProxySelector.of(new InetSocketAddress("127.0.0.1", proxyPort)))
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

            for (String endpoint : new String[] { "/api/login", "/api/cart", "/api/checkout" }) {
                HttpResponse<String> res = proxied.send(
                        HttpRequest.newBuilder(URI.create(baseUri + endpoint)).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals(200, res.statusCode());
                Thread.sleep(25);
            }

            HttpResponse<String> stopRes = postJson(direct, server.url() + "/api/v1/record/stop", "{}");
            assertEquals(200, stopRes.statusCode(), stopRes.body());
            assertEquals(3, JSON.readTree(stopRes.body()).path("sampleCount").asInt(), stopRes.body());

            // 3. Verify exact chronological order in JMX XML and exactly one Thread Group
            HttpResponse<String> planRes = direct.send(
                    HttpRequest.newBuilder(URI.create(server.url() + "/api/v1/plan?includeXml=true"))
                            .header("Authorization", "Bearer " + TOKEN)
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            JsonNode planJson = JSON.readTree(planRes.body());
            JsonNode testPlanNode = planJson.path("root").path("children").path(0);
            JsonNode recordingTg = null;
            int recordingThreadGroups = 0;
            for (JsonNode child : testPlanNode.path("children")) {
                if ("Feather Wand Recording".equals(child.path("name").asText())) {
                    recordingThreadGroups++;
                    recordingTg = child;
                }
            }
            assertEquals(1, recordingThreadGroups,
                    "Expected exactly one Feather Wand Recording Thread Group in: " + testPlanNode);

            java.util.List<String> samplerNames = new java.util.ArrayList<>();
            for (JsonNode child : recordingTg.path("children")) {
                if ("HTTPSamplerProxy".equals(child.path("type").asText())) {
                    samplerNames.add(child.path("name").asText());
                }
            }
            assertEquals(3, samplerNames.size(), "Expected 3 recorded HTTP samplers, got: " + samplerNames);
            assertTrue(samplerNames.get(0).contains("/api/login"), "First sampler should be /api/login: " + samplerNames);
            assertTrue(samplerNames.get(1).contains("/api/cart"), "Second sampler should be /api/cart: " + samplerNames);
            assertTrue(samplerNames.get(2).contains("/api/checkout"), "Third sampler should be /api/checkout: " + samplerNames);

            // When SaveService properties are loaded (real JMeter install), also verify serialized JMX XML order
            String xml = planJson.path("xml").asText();
            if (xml.contains("<jmeterTestPlan")) {
                int loginIdx = xml.indexOf("/api/login");
                int cartIdx = xml.indexOf("/api/cart");
                int checkoutIdx = xml.indexOf("/api/checkout");
                assertTrue(loginIdx > 0 && cartIdx > loginIdx && checkoutIdx > cartIdx,
                        "Expected login -> cart -> checkout in JMX XML, got indices: "
                                + loginIdx + ", " + cartIdx + ", " + checkoutIdx);
            }
        } finally {
            target.stop(0);
        }
    }

    private static HttpResponse<String> postJson(HttpClient client, String url, String json) throws Exception {
        return client.send(
                HttpRequest.newBuilder(URI.create(url))
                        .header("Authorization", "Bearer " + TOKEN)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
