package org.qainsights.jmeter.ai.gui;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class WelcomeCardStoreTest {

    private static Properties props;

    @TempDir
    Path tempDir;

    private static final String SOURCE = "https://welcome.test/v1/welcome";
    private static final String NOW = "2026-12-03T00:00:00Z";
    private HttpClient client;

    @BeforeAll
    static void initJMeter() {
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties("nonexistent.properties");
        }
        props = JMeterUtils.getJMeterProperties();
    }

    @AfterEach
    void tearDown() {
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
                      "id": "cleartext",
                      "icon": "docs",
                      "title": "Bad",
                      "description": "Unsafe scheme",
                      "cta": "Click",
                      "url": "http://jmeter.ai/changelog"
                    },
                    {
                      "id": "bad_expiry",
                      "icon": "docs",
                      "title": "Bad",
                      "description": "Invalid expiry",
                      "cta": "Click",
                      "url": "https://jmeter.ai/changelog",
                      "expiresAt": "2026-12-04"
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
        stubResponse(200, body, receivedQuery);

        WelcomeCardStore store = new WelcomeCardStore(
                tempDir, client, fixedClock(NOW), "4.0.3");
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
        stubResponse(200, cards("cached", null), new AtomicReference<>());
        WelcomeCardStore store = storeAt(NOW, "4.0.3");
        assertTrue(store.fetchAndCache().isPresent());
        assertEquals("cached", store.currentCards().get(0).id());

        props.setProperty(WelcomeCardStore.ENABLED_PROPERTY, "false");
        assertTrue(store.fetchAndCache().isEmpty());
        assertEquals(WelcomeCardSpec.defaults(), storeAt(NOW, "4.0.3").currentCards());
    }

    @Test
    void failsSilentlyOnServerErrorAndKeepsDefaults() throws Exception {
        stubResponse(500, "internal error", new AtomicReference<>());
        WelcomeCardStore store = storeAt(NOW, "4.0.3");
        assertTrue(store.fetchAndCache().isEmpty());
        assertEquals(2, store.currentCards().size());
    }

    @Test
    void cachedExpiryIsRecheckedAndCacheIsScopedToVersionAndEndpoint() throws Exception {
        stubResponse(200, cards("release", "2026-12-03T02:00:00Z"), new AtomicReference<>());
        var store = storeAt(NOW, "4.0.3");
        assertTrue(store.fetchAndCache().isPresent());
        assertEquals("release", storeAt("2026-12-03T01:00:00Z", "4.0.3").currentCards().get(0).id());
        assertTrue(storeAt("2026-12-03T02:00:00Z", "4.0.3").currentCards().isEmpty());
        assertEquals(WelcomeCardSpec.defaults(), storeAt(NOW, "5.0.0").currentCards());
        props.setProperty(WelcomeCardStore.URL_PROPERTY, SOURCE + "?feed=other");
        assertEquals(WelcomeCardSpec.defaults(), store.currentCards());
    }

    @Test
    void asyncRefreshSkipsFreshCacheAndPublishesAfterTtl() throws Exception {
        stubResponse(200, cards("old", null), new AtomicReference<>());
        assertTrue(storeAt(NOW, "4.0.3").fetchAndCache().isPresent());
        stubResponse(200, cards("new", null), new AtomicReference<>());
        var update = new CompletableFuture<List<WelcomeCardSpec>>();
        assertFalse(storeAt("2026-12-03T11:59:59Z", "4.0.3").refreshAsync(update::complete));
        verifyNoInteractions(client);
        assertTrue(storeAt("2026-12-03T12:00:01Z", "4.0.3").refreshAsync(update::complete));
        assertEquals("new", update.get(5, TimeUnit.SECONDS).get(0).id());
        assertEquals("new", storeAt("2026-12-03T12:00:01Z", "4.0.3").currentCards().get(0).id());
    }

    @Test
    @SuppressWarnings("unchecked")
    void overlappingRefreshesShareOneFetchAndPublishTheCachedCards() throws Exception {
        props.setProperty(WelcomeCardStore.URL_PROPERTY, SOURCE);
        client = mock(HttpClient.class);
        var requestStarted = new CountDownLatch(1);
        var releaseResponse = new CountDownLatch(1);
        var requests = new AtomicInteger();
        when(client.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(call -> {
            int request = requests.incrementAndGet();
            requestStarted.countDown();
            if (!releaseResponse.await(5, TimeUnit.SECONDS)) {
                throw new java.io.IOException("Timed out waiting to release the response");
            }
            HttpResponse<String> response = mock(HttpResponse.class);
            when(response.statusCode()).thenReturn(200);
            when(response.body()).thenReturn(cards("response_" + request, null));
            return response;
        });
        var store = storeAt(NOW, "4.0.3");
        var first = new CompletableFuture<List<WelcomeCardSpec>>();
        var second = new CompletableFuture<List<WelcomeCardSpec>>();
        var latest = new CompletableFuture<List<WelcomeCardSpec>>();
        try {
            assertTrue(store.refreshAsync(first::complete));
            assertTrue(requestStarted.await(5, TimeUnit.SECONDS));
            assertTrue(store.refreshAsync(second::complete));
            assertTrue(store.refreshAsync(latest::complete));
        } finally {
            releaseResponse.countDown();
        }

        var visible = latest.get(5, TimeUnit.SECONDS);
        assertEquals("response_1", visible.get(0).id());
        assertEquals(visible, first.get(5, TimeUnit.SECONDS));
        assertEquals(visible, second.get(5, TimeUnit.SECONDS));
        assertEquals(visible, storeAt(NOW, "4.0.3").currentCards());
        assertFalse(store.refreshAsync(latest::complete));
        verify(client).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    void rejectsCleartextFeedBeforeSendingARequest() {
        props.setProperty(WelcomeCardStore.URL_PROPERTY, "http://welcome.test/v1/welcome");
        client = mock(HttpClient.class);
        assertTrue(storeAt(NOW, "4.0.3").fetchAndCache().isEmpty());
        verifyNoInteractions(client);
    }

    @Test
    void parsesCachesAndComparesAvailableUpdateInfo() throws Exception {
        String body = """
                {
                  "version": 1,
                  "latestVersion": "4.0.7",
                  "releaseUrl": "https://jmeter.ai/products/feather-wand/changelog/",
                  "cards": []
                }
                """;
        stubResponse(200, body, new AtomicReference<>());

        WelcomeCardStore outdatedStore = storeAt(NOW, "4.0.6");
        assertTrue(outdatedStore.fetchAndCache().isPresent());
        assertEquals(
                Optional.of(new WelcomeCardStore.UpdateInfo(
                        "4.0.7", "https://jmeter.ai/products/feather-wand/changelog/")),
                outdatedStore.availableUpdate());

        // Opting out of remote welcome disables update availability.
        props.setProperty(WelcomeCardStore.ENABLED_PROPERTY, "false");
        assertTrue(outdatedStore.availableUpdate().isEmpty());
        props.remove(WelcomeCardStore.ENABLED_PROPERTY);

        // Unsafe releaseUrl falls back cleanly to Constants.WHATS_NEW_LINK.
        String unsafeUrlBody = """
                {
                  "version": 1,
                  "latestVersion": "4.0.8",
                  "releaseUrl": "http://insecure.example/release",
                  "cards": []
                }
                """;
        stubResponse(200, unsafeUrlBody, new AtomicReference<>());
        WelcomeCardStore fallbackStore = storeAt(NOW, "4.0.6");
        assertTrue(fallbackStore.fetchAndCache().isPresent());
        assertEquals(
                Optional.of(new WelcomeCardStore.UpdateInfo(
                        "4.0.8", org.qainsights.jmeter.ai.utils.Constants.WHATS_NEW_LINK)),
                fallbackStore.availableUpdate());

        // Equal or older candidate returns empty on both in-memory and disk cache reads.
        stubResponse(200, unsafeUrlBody, new AtomicReference<>());
        WelcomeCardStore equalStore = storeAt(NOW, "4.0.8");
        assertTrue(equalStore.fetchAndCache().isPresent());
        assertTrue(equalStore.availableUpdate().isEmpty());
        assertTrue(storeAt(NOW, "4.0.8").availableUpdate().isEmpty());

        stubResponse(200, unsafeUrlBody, new AtomicReference<>());
        WelcomeCardStore newerStore = storeAt(NOW, "4.1.0");
        assertTrue(newerStore.fetchAndCache().isPresent());
        assertTrue(newerStore.availableUpdate().isEmpty());
        assertTrue(storeAt(NOW, "4.1.0").availableUpdate().isEmpty());
    }

    @Test
    void retainsUpdateMetadataInMemoryWhenCacheCannotBeWritten() throws Exception {
        Path blockedCacheDir = Files.writeString(tempDir.resolve("not-a-directory"), "occupied");
        String body = """
                {
                  "version": 1,
                  "latestVersion": "4.0.7",
                  "releaseUrl": "https://jmeter.ai/products/feather-wand/changelog/",
                  "cards": [
                    {
                      "id": "release",
                      "icon": "announcement",
                      "title": "New release",
                      "description": "Update available.",
                      "cta": "Update",
                      "url": "https://jmeter.ai/"
                    }
                  ]
                }
                """;
        AtomicReference<String> responseBody = new AtomicReference<>(body);
        HttpClient singleClient = mock(HttpClient.class);
        @SuppressWarnings("unchecked")
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenAnswer(ignored -> responseBody.get());
        when(singleClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);
        props.setProperty(WelcomeCardStore.URL_PROPERTY, SOURCE);

        WelcomeCardStore store = new WelcomeCardStore(blockedCacheDir, singleClient, fixedClock(NOW), "4.0.6");
        Optional<List<WelcomeCardSpec>> fetched = store.fetchAndCache();
        assertTrue(fetched.isPresent());
        assertEquals(1, fetched.get().size());
        assertEquals(
                Optional.of(new WelcomeCardStore.UpdateInfo(
                        "4.0.7", "https://jmeter.ai/products/feather-wand/changelog/")),
                store.availableUpdate());

        // Scoped to matching source URL.
        props.setProperty(WelcomeCardStore.URL_PROPERTY, SOURCE + "?other=1");
        assertTrue(store.availableUpdate().isEmpty());
        props.setProperty(WelcomeCardStore.URL_PROPERTY, SOURCE);
        assertTrue(store.availableUpdate().isPresent());

        // Subsequent fetch for same source updates in-memory metadata.
        responseBody.set("""
                {
                  "version": 1,
                  "latestVersion": "4.0.6",
                  "releaseUrl": "https://jmeter.ai/products/feather-wand/changelog/",
                  "cards": []
                }
                """);
        assertTrue(store.fetchAndCache().isPresent());
        assertTrue(store.availableUpdate().isEmpty());
    }

    @Test
    void comparesSemverVersionsCorrectlyAndRejectsUnparseable() {
        assertTrue(WelcomeCardStore.isNewerVersion("4.0.7", "4.0.6"));
        assertTrue(WelcomeCardStore.isNewerVersion("4.1.0", "4.0.9"));
        assertTrue(WelcomeCardStore.isNewerVersion("5.0", "4.9.9"));
        assertTrue(WelcomeCardStore.isNewerVersion("4.0.7", "4.0.7-rc.2"));
        assertTrue(WelcomeCardStore.isNewerVersion("4.0.7-rc.10", "4.0.7-rc.2"));

        assertFalse(WelcomeCardStore.isNewerVersion("4.0.6", "4.0.6"));
        assertFalse(WelcomeCardStore.isNewerVersion("4.0.5", "4.0.6"));
        assertFalse(WelcomeCardStore.isNewerVersion("4.0.7-SNAPSHOT", "4.0.7"));
        assertFalse(WelcomeCardStore.isNewerVersion("4.0.7", "unknown"));
        assertFalse(WelcomeCardStore.isNewerVersion("unknown", "4.0.6"));
        assertFalse(WelcomeCardStore.isNewerVersion(null, "4.0.6"));
        assertFalse(WelcomeCardStore.isNewerVersion("4.0.7", ""));
    }

    private WelcomeCardStore storeAt(String iso, String version) {
        return new WelcomeCardStore(tempDir, client, fixedClock(iso), version);
    }

    private static String cards(String id, String expiresAt) {
        return """
                {"version":1,"cards":[{"id":"%s","title":"Release","description":"Notes",
                "cta":"Open","url":"https://jmeter.ai/"%s}]}
                """.formatted(id, expiresAt == null ? "" : ",\"expiresAt\":\"" + expiresAt + "\"");
    }

    @SuppressWarnings("unchecked")
    private void stubResponse(int status, String body, AtomicReference<String> queryCapture) throws Exception {
        client = mock(HttpClient.class);
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body);
        when(client.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(call -> {
            queryCapture.set(call.<HttpRequest>getArgument(0).uri().getQuery());
            return response;
        });
        props.setProperty(WelcomeCardStore.URL_PROPERTY, SOURCE);
    }

    private static Clock fixedClock(String iso) {
        return Clock.fixed(Instant.parse(iso), ZoneOffset.UTC);
    }
}
