package org.qainsights.jmeter.ai.gui;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.qainsights.jmeter.ai.telemetry.TelemetryClient;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Loads welcome cards from a local disk cache (falling back to built-in defaults)
 * and refreshes them asynchronously from {@code telemetry.jmeter.ai/v1/welcome}.
 */
final class WelcomeCardStore {

    static final String ENABLED_PROPERTY = "jmeter.ai.welcome.remote.enabled";
    static final String URL_PROPERTY = "jmeter.ai.welcome.remote.url";
    static final String DEFAULT_URL = "https://telemetry.jmeter.ai/v1/welcome";
    static final int MAX_CARDS = 3;

    private static final Logger log = LoggerFactory.getLogger(WelcomeCardStore.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String FILE_NAME = "welcome-cards.json";
    private static final Duration CACHE_TTL = Duration.ofHours(12);
    private static final Duration TIMEOUT = Duration.ofSeconds(3);

    private final Path cacheFile;
    private final HttpClient client;
    private final Clock clock;
    private final String pluginVersion;

    WelcomeCardStore() {
        this(defaultDir(), defaultHttpClient(), Clock.systemUTC(), TelemetryClient.pluginVersion());
    }

    WelcomeCardStore(Path cacheDir, HttpClient client, Clock clock, String pluginVersion) {
        this.cacheFile = cacheDir.resolve(FILE_NAME);
        this.client = client;
        this.clock = clock;
        this.pluginVersion = pluginVersion == null ? "" : pluginVersion;
    }

    List<WelcomeCardSpec> currentCards() {
        return readCache()
                .map(cached -> WelcomeCardSpec.sanitizeAll(cached.cards, MAX_CARDS, clock.instant()))
                .orElseGet(WelcomeCardSpec::defaults);
    }

    void refreshAsync(Consumer<List<WelcomeCardSpec>> onUpdate) {
        if (!isRemoteEnabled() || isDefaultUrlInTestJvm() || isCacheFresh()) {
            return;
        }
        Thread thread = new Thread(() -> {
            List<WelcomeCardSpec> before = currentCards();
            Optional<List<WelcomeCardSpec>> fetched = fetchAndCache();
            if (fetched.isPresent() && !fetched.get().equals(before) && onUpdate != null) {
                onUpdate.accept(fetched.get());
            }
        }, "feather-wand-welcome-cards");
        thread.setDaemon(true);
        thread.start();
    }

    Optional<List<WelcomeCardSpec>> fetchAndCache() {
        if (!isRemoteEnabled()) {
            return Optional.empty();
        }
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(requestUri())
                    .timeout(TIMEOUT)
                    .header("Accept", "application/json")
                    .header("User-Agent", "FeatherWand/" + pluginVersion)
                    .GET()
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return Optional.empty();
            }
            RemotePayload payload = MAPPER.readValue(response.body(), RemotePayload.class);
            if (payload == null || payload.cards == null) {
                return Optional.empty();
            }
            List<WelcomeCardSpec> cards = WelcomeCardSpec.sanitizeAll(payload.cards, MAX_CARDS, clock.instant());
            writeCache(cards);
            return Optional.of(cards);
        } catch (Throwable t) {
            log.debug("Remote welcome card fetch failed; keeping local cards", t);
            return Optional.empty();
        }
    }

    boolean isRemoteEnabled() {
        return Boolean.parseBoolean(AiConfig.getProperty(ENABLED_PROPERTY, "true"));
    }

    private boolean isDefaultUrlInTestJvm() {
        if (!DEFAULT_URL.equals(AiConfig.getProperty(URL_PROPERTY, DEFAULT_URL).trim())) {
            return false;
        }
        try {
            Class.forName("org.junit.platform.launcher.core.LauncherFactory", false, getClass().getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    private URI requestUri() {
        String base = AiConfig.getProperty(URL_PROPERTY, DEFAULT_URL).trim();
        if (pluginVersion.isBlank()) {
            return URI.create(base);
        }
        String sep = base.contains("?") ? "&" : "?";
        return URI.create(base + sep + "version=" + URLEncoder.encode(pluginVersion, StandardCharsets.UTF_8));
    }

    private boolean isCacheFresh() {
        return readCache()
                .map(cached -> clock.millis() - cached.fetchedAtEpochMs < CACHE_TTL.toMillis())
                .orElse(false);
    }

    private Optional<CachedPayload> readCache() {
        if (!Files.isRegularFile(cacheFile)) {
            return Optional.empty();
        }
        try {
            CachedPayload cached = MAPPER.readValue(cacheFile.toFile(), CachedPayload.class);
            return cached != null && cached.cards != null ? Optional.of(cached) : Optional.empty();
        } catch (Exception e) {
            log.debug("Welcome card cache unreadable; using defaults", e);
            return Optional.empty();
        }
    }

    private void writeCache(List<WelcomeCardSpec> cards) {
        try {
            Files.createDirectories(cacheFile.getParent());
            CachedPayload cached = new CachedPayload();
            cached.fetchedAtEpochMs = clock.millis();
            cached.cards = cards.stream().map(WelcomeCardSpec.RawCard::fromSpec).toList();
            Path tmp = cacheFile.resolveSibling(FILE_NAME + ".tmp");
            MAPPER.writeValue(tmp.toFile(), cached);
            try {
                Files.move(tmp, cacheFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, cacheFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.debug("Failed to persist welcome card cache", e);
        }
    }

    private static Path defaultDir() {
        return Path.of(System.getProperty("user.home"), ".jmeter-ai");
    }

    private static HttpClient defaultHttpClient() {
        return HttpClient.newBuilder()
                .proxy(ProxySelector.getDefault())
                .connectTimeout(TIMEOUT)
                .build();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static final class RemotePayload {
        public int version;
        public List<WelcomeCardSpec.RawCard> cards;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static final class CachedPayload {
        public long fetchedAtEpochMs;
        public List<WelcomeCardSpec.RawCard> cards;
    }
}
