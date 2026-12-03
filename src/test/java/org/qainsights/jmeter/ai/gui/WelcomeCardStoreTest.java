package org.qainsights.jmeter.ai.gui;

import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WelcomeCardStoreTest {

    private static Properties props;

    @TempDir
    Path tempDir;

    private HttpServer server;

    @BeforeAll
    static void initJMeter() {
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties("nonexistent.properties");
        }
        props = JMeterUtils.getJMeterProperties();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
        props.remove(WelcomeCardStore.ENABLED_PROPERTY);
        props.remove(WelcomeCardStore.URL_PROPERTY);
    }

    @Test
    void fallsBackToDefaultsWhenNoCacheExists() {
        WelcomeCardStore store = new WelcomeCardStore(
                tempDir, HttpClient.newHttpClient(), fixedClock("2026-12-03T00:00:00Z"), "4.0.3");
        List<WelcomeCardSpec> cards = store.currentCards();
        assertEquals(2, cards.size());
        assertEquals("p95_bench", cards.get(0).id());
        assertEquals("feedback", cards.get(1).id());
    }

    @Test
    void fetchesSanitizesCachesAndRejectsUnsafeOrExpiredCards() throws Exception {
        AtomicReference<String> receivedQuery = new AtomicReference<>();
        String body = """
                {
                  "version": 1,
                  "cards": [
                    {
                      "id": "Release-4.1!",
                      "icon": "announcement",
                      "title": "What's new in 4.1",
                      "description": "Faster agent runs.",
                      "cta": "Read notes",
                      "url": "https://jmeter.ai/changelog"
                    },
                    {
                      "id": "bad_scheme",
                      "icon": "docs",
                      "title": "Bad",
                      "description": "Unsafe scheme",
                      "cta": "Click",
                      "url": "javascript:alert(1)"
                    },
                    {
                      "id": "expired_card",
                      "icon": "feedback",
                      "title": "Old",
                      "description": "Expired",
                      "cta": "Open",
                      "url": "https://jmeter.ai/old",
                      "expiresAt": "2020-01-01T00:00:00Z"
                    }
                  ]
                }
                """;
        startServer(200, body, receivedQuery);

        WelcomeCardStore store = new WelcomeCardStore(
                tempDir, HttpClient.newHttpClient(), fixedClock("2026-12-03T00:00:00Z"), "4.0.3");
        Optional<List<WelcomeCardSpec>> fetched = store.fetchAndCache();

        assertTrue(fetched.isPresent());
        assertEquals("version=4.0.3", receivedQuery.get());
        assertEquals(1, fetched.get().size());
        assertEquals("release_4_1", fetched.get().get(0).id());
        assertEquals("https://jmeter.ai/changelog", fetched.get().get(0).action().url());

        // Reloading from disk returns the cached remote card without hitting the network.
        WelcomeCardStore reloaded = new WelcomeCardStore(
                tempDir, HttpClient.newHttpClient(), fixedClock("2026-12-03T01:00:00Z"), "4.0.3");
        assertEquals(fetched.get(), reloaded.currentCards());
    }

    @Test
    void respectsOptOutProperty() throws Exception {
        startServer(200, "{\"version\":1,\"cards\":[]}", new AtomicReference<>());
        props.setProperty(WelcomeCardStore.ENABLED_PROPERTY, "false");

        WelcomeCardStore store = new WelcomeCardStore(
                tempDir, HttpClient.newHttpClient(), fixedClock("2026-12-03T00:00:00Z"), "4.0.3");
        assertTrue(store.fetchAndCache().isEmpty());
        assertEquals(2, store.currentCards().size());
    }

    @Test
    void failsSilentlyOnServerErrorAndKeepsDefaults() throws Exception {
        startServer(500, "internal error", new AtomicReference<>());
        WelcomeCardStore store = new WelcomeCardStore(
                tempDir, HttpClient.newHttpClient(), fixedClock("2026-12-03T00:00:00Z"), "4.0.3");
        assertTrue(store.fetchAndCache().isEmpty());
        assertEquals(2, store.currentCards().size());
    }

    private void startServer(int status, String body, AtomicReference<String> queryCapture) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/welcome", exchange -> {
            queryCapture.set(exchange.getRequestURI().getQuery());
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        props.setProperty(WelcomeCardStore.URL_PROPERTY,
                "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/welcome");
    }

    private static Clock fixedClock(String iso) {
        return Clock.fixed(Instant.parse(iso), ZoneOffset.UTC);
    }
}
