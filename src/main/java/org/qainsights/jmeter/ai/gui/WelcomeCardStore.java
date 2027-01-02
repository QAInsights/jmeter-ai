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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.qainsights.jmeter.ai.telemetry.TelemetryClient;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.Constants;
import org.qainsights.jmeter.ai.utils.Lazy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Loads welcome cards from a local disk cache (falling back to built-in defaults)
 * and refreshes them asynchronously from {@code telemetry.jmeter.ai/v1/welcome}.
 */
final class WelcomeCardStore {

    record UpdateInfo(String latestVersion, String releaseUrl) {
    }

    static final String ENABLED_PROPERTY = "jmeter.ai.welcome.remote.enabled";
    static final String URL_PROPERTY = "jmeter.ai.welcome.remote.url";
    static final String DEFAULT_URL = "https://telemetry.jmeter.ai/v1/welcome";
    static final int MAX_CARDS = 3;

    private static final Logger log = LoggerFactory.getLogger(WelcomeCardStore.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String FILE_NAME = "welcome-cards.json";
    private static final Duration CACHE_TTL = Duration.ofHours(12);
    private static final Duration TIMEOUT = Duration.ofSeconds(3);
    private static final Pattern VERSION_PATTERN = Pattern.compile(
            "^(\\d+(?:\\.\\d+)*)(?:-([\\da-zA-Z-]+(?:\\.[\\da-zA-Z-]+)*))?(?:\\+[\\da-zA-Z-]+(?:\\.[\\da-zA-Z-]+)*)?$");
    private static final Pattern NUMERIC_PATTERN = Pattern.compile("^\\d+$");

    private final Path cacheFile;
    private final Lazy<HttpClient> client;
    private final Clock clock;
    private final String pluginVersion;
    private final Map<String, CompletableFuture<List<WelcomeCardSpec>>> inFlight = new HashMap<>();
    private volatile InMemoryUpdate lastFetchedUpdate;

    WelcomeCardStore() {
        this(defaultDir(), new Lazy<>(WelcomeCardStore::defaultHttpClient), Clock.systemUTC(), TelemetryClient.pluginVersion());
    }

    WelcomeCardStore(Path cacheDir, HttpClient client, Clock clock, String pluginVersion) {
        this(cacheDir, new Lazy<>(() -> client), clock, pluginVersion);
    }

    private WelcomeCardStore(Path cacheDir, Lazy<HttpClient> client, Clock clock, String pluginVersion) {
        this.cacheFile = cacheDir.resolve(FILE_NAME);
        this.client = client;
        this.clock = clock;
        this.pluginVersion = pluginVersion == null ? "" : pluginVersion;
    }

    List<WelcomeCardSpec> currentCards() {
        if (!isRemoteEnabled()) {
            return WelcomeCardSpec.defaults();
        }
        return currentCards(sourceUrl());
    }

    Optional<UpdateInfo> availableUpdate() {
        if (!isRemoteEnabled()) {
            return Optional.empty();
        }
        String source = sourceUrl();
        if (!WelcomeCardSpec.isSafeHttpsUrl(source)) {
            return Optional.empty();
        }
        InMemoryUpdate inMemory = lastFetchedUpdate;
        if (inMemory != null && source.equals(inMemory.source()) && pluginVersion.equals(inMemory.pluginVersion())) {
            return toUpdateInfo(inMemory.latestVersion(), inMemory.releaseUrl(), pluginVersion);
        }
        return readCache(source)
                .flatMap(cached -> toUpdateInfo(cached.latestVersion, cached.releaseUrl, pluginVersion));
    }

    private List<WelcomeCardSpec> currentCards(String source) {
        return readCache(source)
                .map(cached -> WelcomeCardSpec.sanitizeAll(cached.cards, MAX_CARDS, clock.instant()))
                .orElseGet(WelcomeCardSpec::defaults);
    }

    boolean refreshAsync(Consumer<List<WelcomeCardSpec>> onUpdate) {
        String source = sourceUrl();
        if (!isRemoteEnabled() || !WelcomeCardSpec.isSafeHttpsUrl(source)
                || isDefaultUrlInTestJvm(source)) {
            return false;
        }
        synchronized (inFlight) {
            var pending = inFlight.get(source);
            if (pending != null) {
                pending.thenAccept(onUpdate);
                return true;
            }
            if (isCacheFresh(source)) {
                return false;
            }
            var result = new CompletableFuture<List<WelcomeCardSpec>>();
            result.thenAccept(onUpdate);
            inFlight.put(source, result);
            Thread thread = new Thread(() -> completeRefresh(source, result), "feather-wand-welcome-cards");
            thread.setDaemon(true);
            thread.start();
            return true;
        }
    }

    private void completeRefresh(String source, CompletableFuture<List<WelcomeCardSpec>> result) {
        List<WelcomeCardSpec> cards;
        try {
            cards = fetchAndCache(source).orElseGet(this::currentCards);
        } finally {
            synchronized (inFlight) {
                inFlight.remove(source);
            }
        }
        result.complete(cards);
    }

    Optional<List<WelcomeCardSpec>> fetchAndCache() {
        return fetchAndCache(sourceUrl());
    }

    private synchronized Optional<List<WelcomeCardSpec>> fetchAndCache(String source) {
        if (!isRemoteEnabled() || !source.equals(sourceUrl()) || !WelcomeCardSpec.isSafeHttpsUrl(source)) {
            return Optional.empty();
        }
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(requestUri(source))
                    .timeout(TIMEOUT)
                    .header("Accept", "application/json")
                    .header("User-Agent", "FeatherWand/" + pluginVersion)
                    .GET()
                    .build();
            HttpResponse<String> response = client.get().send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return Optional.empty();
            }
            RemotePayload payload = MAPPER.readValue(response.body(), RemotePayload.class);
            if (payload == null || payload.cards == null) {
                return Optional.empty();
            }
            List<WelcomeCardSpec> cards = WelcomeCardSpec.sanitizeAll(payload.cards, MAX_CARDS, clock.instant());
            if (!isRemoteEnabled() || !source.equals(sourceUrl())) {
                return Optional.empty();
            }
            lastFetchedUpdate = new InMemoryUpdate(
                    source, pluginVersion, trimToNull(payload.latestVersion), trimToNull(payload.releaseUrl));
            writeCache(source, cards, payload.latestVersion, payload.releaseUrl);
            return Optional.of(cards);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (Exception t) {
            log.debug("Remote welcome card fetch failed; keeping local cards", t);
            return Optional.empty();
        }
    }

    boolean isRemoteEnabled() {
        return Boolean.parseBoolean(AiConfig.getProperty(ENABLED_PROPERTY, "true"));
    }

    static boolean isNewerVersion(String candidate, String current) {
        ParsedVersion parsedCandidate = parseVersion(candidate);
        ParsedVersion parsedCurrent = parseVersion(current);
        if (parsedCandidate == null || parsedCurrent == null) {
            return false;
        }
        return compareParsedVersions(parsedCandidate, parsedCurrent) > 0;
    }

    private static Optional<UpdateInfo> toUpdateInfo(String latestVersion, String releaseUrl, String currentVersion) {
        String latest = trimToNull(latestVersion);
        if (latest == null || !isNewerVersion(latest, currentVersion)) {
            return Optional.empty();
        }
        String candidateUrl = trimToNull(releaseUrl);
        String safeUrl = candidateUrl != null && WelcomeCardSpec.isSafeHttpsUrl(candidateUrl)
                ? candidateUrl
                : Constants.WHATS_NEW_LINK;
        return Optional.of(new UpdateInfo(latest, safeUrl));
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static ParsedVersion parseVersion(String raw) {
        if (raw == null) {
            return null;
        }
        Matcher matcher = VERSION_PATTERN.matcher(raw.trim());
        if (!matcher.matches()) {
            return null;
        }
        String[] core = matcher.group(1).split("\\.");
        String preGroup = matcher.group(2);
        String[] pre = preGroup == null ? null : preGroup.split("\\.");
        return new ParsedVersion(core, pre);
    }

    private static int compareDigits(String a, String b) {
        String left = stripLeadingZeros(a);
        String right = stripLeadingZeros(b);
        int lengthDiff = Integer.compare(left.length(), right.length());
        return lengthDiff != 0 ? lengthDiff : left.compareTo(right);
    }

    private static String stripLeadingZeros(String value) {
        int index = 0;
        while (index < value.length() && value.charAt(index) == '0') {
            index++;
        }
        return value.substring(index);
    }

    private static int compareParsedVersions(ParsedVersion pa, ParsedVersion pb) {
        int len = Math.max(pa.core.length, pb.core.length);
        for (int i = 0; i < len; i++) {
            String left = i < pa.core.length ? pa.core[i] : "0";
            String right = i < pb.core.length ? pb.core[i] : "0";
            int diff = compareDigits(left, right);
            if (diff != 0) {
                return diff;
            }
        }
        if (pa.pre == null || pb.pre == null) {
            return Boolean.compare(pa.pre == null, pb.pre == null);
        }
        int shared = Math.min(pa.pre.length, pb.pre.length);
        for (int i = 0; i < shared; i++) {
            String left = pa.pre[i];
            String right = pb.pre[i];
            if (left.equals(right)) {
                continue;
            }
            boolean leftNumeric = NUMERIC_PATTERN.matcher(left).matches();
            boolean rightNumeric = NUMERIC_PATTERN.matcher(right).matches();
            if (leftNumeric && rightNumeric) {
                int diff = compareDigits(left, right);
                if (diff != 0) {
                    return diff;
                }
            } else if (leftNumeric != rightNumeric) {
                return leftNumeric ? -1 : 1;
            } else {
                return left.compareTo(right);
            }
        }
        return Integer.compare(pa.pre.length, pb.pre.length);
    }

    private record ParsedVersion(String[] core, String[] pre) {
    }

    private static boolean isDefaultUrlInTestJvm(String source) {
        if (!DEFAULT_URL.equals(source)) {
            return false;
        }
        try {
            Class.forName("org.junit.platform.launcher.core.LauncherFactory", false,
                    WelcomeCardStore.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    private static String sourceUrl() {
        return AiConfig.getProperty(URL_PROPERTY, DEFAULT_URL).trim();
    }

    private URI requestUri(String base) {
        int fragment = base.indexOf('#');
        if (fragment >= 0) {
            base = base.substring(0, fragment);
        }
        if (pluginVersion.isBlank()) {
            return URI.create(base);
        }
        String sep = base.contains("?") ? "&" : "?";
        return URI.create(base + sep + "version=" + URLEncoder.encode(pluginVersion, StandardCharsets.UTF_8));
    }

    private boolean isCacheFresh(String source) {
        return readCache(source)
                .map(cached -> clock.millis() - cached.fetchedAtEpochMs < CACHE_TTL.toMillis())
                .orElse(false);
    }

    private Optional<CachedPayload> readCache(String source) {
        if (!WelcomeCardSpec.isSafeHttpsUrl(source) || !Files.isRegularFile(cacheFile)) {
            return Optional.empty();
        }
        try {
            CachedPayload cached = MAPPER.readValue(cacheFile.toFile(), CachedPayload.class);
            return cached != null && cached.cards != null && source.equals(cached.source)
                    && pluginVersion.equals(cached.pluginVersion) ? Optional.of(cached) : Optional.empty();
        } catch (Exception e) {
            log.debug("Welcome card cache unreadable; using defaults", e);
            return Optional.empty();
        }
    }

    private void writeCache(String source, List<WelcomeCardSpec> cards, String latestVersion, String releaseUrl) {
        Path tmp = null;
        try {
            Files.createDirectories(cacheFile.getParent());
            CachedPayload cached = new CachedPayload();
            cached.fetchedAtEpochMs = clock.millis();
            cached.source = source;
            cached.pluginVersion = pluginVersion;
            cached.latestVersion = trimToNull(latestVersion);
            cached.releaseUrl = trimToNull(releaseUrl);
            cached.cards = cards.stream().map(WelcomeCardSpec.RawCard::fromSpec).toList();
            tmp = Files.createTempFile(cacheFile.getParent(), FILE_NAME, ".tmp");
            MAPPER.writeValue(tmp.toFile(), cached);
            try {
                Files.move(tmp, cacheFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, cacheFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.debug("Failed to persist welcome card cache", e);
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException e) {
                    log.debug("Failed to remove welcome card cache temporary file", e);
                }
            }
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

    private record InMemoryUpdate(String source, String pluginVersion, String latestVersion, String releaseUrl) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static final class RemotePayload {
        public int version;
        public String latestVersion;
        public String releaseUrl;
        public List<WelcomeCardSpec.RawCard> cards;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static final class CachedPayload {
        public long fetchedAtEpochMs;
        public String source;
        public String pluginVersion;
        public String latestVersion;
        public String releaseUrl;
        public List<WelcomeCardSpec.RawCard> cards;
    }
}
