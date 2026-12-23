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
        HeadlessJMeterBootstrap.initialize(Files.isDirectory(cachedJMeter) ? cachedJMeter : null, null);
    }

    @Test
    void manualProxyRecordingCapturesRealHttpSamplersAndBusinessSteps(@TempDir Path tmp) throws Exception {
        // Skip only if no JMeter home with bin/ exists in this test environment
        Path jmeterBin = Path.of(org.apache.jmeter.util.JMeterUtils.getJMeterHome(), "bin");
        if (!Files.isDirectory(jmeterBin)) {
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
