package org.qainsights.jmeter.ai.telemetry;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class TelemetryClientTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static Properties props;

    @TempDir
    Path dir;

    private TelemetryState state;
    private TelemetryCounters counters;
    private TelemetryTokenCounters tokenCounters;
    private List<String> sent;
    private boolean sendResult = true;

    @BeforeAll
    static void initJMeter() {
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties("nonexistent.properties");
        }
        props = JMeterUtils.getJMeterProperties();
    }

    @BeforeEach
    void setUp() {
        props.remove(TelemetryConfig.ENABLED_PROPERTY);
        state = TelemetryState.load(dir);
        counters = new TelemetryCounters();
        tokenCounters = new TelemetryTokenCounters();
        sent = new ArrayList<>();
        sendResult = true;
    }

    private TelemetryClient client(Clock clock) {
        TelemetrySender sender = json -> {
            sent.add(json);
            return sendResult;
        };
        return new TelemetryClient(new TelemetryConfig(k -> null), state, counters, tokenCounters, sender, clock);
    }

    private static Clock clockAt(String day) {
        return Clock.fixed(Instant.parse(day + "T12:00:00Z"), ZoneOffset.UTC);
    }

    @Test
    void disabledNeverSends() {
        props.setProperty(TelemetryConfig.ENABLED_PROPERTY, "false");
        client(clockAt("2026-01-05")).tick();
        assertTrue(sent.isEmpty());
        assertNull(state.getLastPingDay());
    }

    @Test
    void stoppingAnInProgressTickPreventsSendAndDiscardsStoredCounts() throws Exception {
        state.setPendingFeatures(Map.of("chat_message", 3));
        state.save();
        CountDownLatch tickStarted = new CountDownLatch(1);
        CountDownLatch resumeTick = new CountDownLatch(1);
        TelemetryConfig config = new TelemetryConfig(key -> null) {
            @Override
            public boolean isEnabled() {
                tickStarted.countDown();
                try {
                    return resumeTick.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        };
        TelemetryClient client = new TelemetryClient(config, state, counters, tokenCounters, sent::add,
                clockAt("2026-01-05"));
        Thread tick = new Thread(client::tick);
        tick.start();
        try {
            assertTrue(tickStarted.await(5, TimeUnit.SECONDS));
            client.stopAndDiscardPending();
        } finally {
            resumeTick.countDown();
            tick.join(5000);
        }
        assertFalse(tick.isAlive());
        assertTrue(sent.isEmpty());
        assertTrue(TelemetryState.load(dir).getPendingFeatures().isEmpty());
    }

    @Test
    void disabledStartWritesNoStateFile() throws Exception {
        // Reproduces Telemetry.start()'s disabled path: the config check runs
        // before any state file would be created.
        props.setProperty(TelemetryConfig.ENABLED_PROPERTY, "false");
        Path other = dir.resolve("other");
        if (new TelemetryConfig(k -> null).isEnabled()) {
            TelemetryState.load(other);
        }
        assertFalse(Files.exists(other.resolve("telemetry.json")));
    }

    @Test
    void sendsOncePerUtcDay() {
        TelemetryClient c = client(clockAt("2026-01-05"));
        c.tick();
        c.tick();
        assertEquals(1, sent.size());
        assertEquals("2026-01-05", state.getLastPingDay());

        TelemetryClient nextDay = client(clockAt("2026-01-06"));
        nextDay.tick();
        assertEquals(2, sent.size());
        assertEquals("2026-01-06", state.getLastPingDay());
    }

    @Test
    void failureKeepsCountsAndDoesNotAdvanceDay() {
        counters.increment(TelemetryFeature.CHAT_MESSAGE);
        sendResult = false;
        TelemetryClient c = client(clockAt("2026-01-05"));
        c.tick();
        assertEquals(1, sent.size());
        assertNull(state.getLastPingDay());
        assertFalse(state.isFirstPingSent());
        assertEquals(Map.of("chat_message", 1), counters.snapshot());

        sendResult = true;
        c.tick();
        assertEquals(2, sent.size());
        assertEquals("2026-01-05", state.getLastPingDay());
        assertTrue(counters.snapshot().isEmpty());
    }

    @Test
    void pendingCountsPersistedAfterSuccess() {
        counters.increment(TelemetryFeature.CMD_LINT);
        client(clockAt("2026-01-05")).tick();
        TelemetryState reloaded = TelemetryState.load(dir);
        // The sent counts were subtracted, so nothing pending remains.
        assertEquals(Map.of(), reloaded.getPendingFeatures());
        assertEquals("2026-01-05", reloaded.getLastPingDay());
        assertTrue(reloaded.isFirstPingSent());
    }

    @Test
    void payloadMatchesContract() throws Exception {
        counters.increment(TelemetryFeature.CHAT_MESSAGE);
        counters.increment(TelemetryFeature.CHAT_MESSAGE);
        client(clockAt("2026-01-05")).tick();
        assertEquals(1, sent.size());

        JsonNode p = MAPPER.readTree(sent.get(0));
        assertEquals(Set.of("installId", "event", "pluginVersion", "jmeterVersion",
                        "javaVersion", "os", "arch", "provider", "judgmentProvider", "model",
                        "agentEnabled", "firstRun", "inputTokens", "outputTokens", "features"),
                fieldSet(p));
        assertEquals(state.getInstallId(), p.get("installId").asText());
        assertEquals("daily", p.get("event").asText());
        assertTrue(p.get("agentEnabled").asBoolean());
        assertTrue(p.get("firstRun").asBoolean());
        assertEquals(2, p.get("features").get("chat_message").asInt());
    }

    @Test
    void decisionsBackendAndModelAreAggregateLabels() throws Exception {
        client(clockAt("2026-01-05")).tick();
        JsonNode p = MAPPER.readTree(sent.get(0));
        assertEquals("none", p.get("judgmentProvider").asText());
        String model = p.get("model").asText();
        assertTrue(model.length() <= 64 && model.matches("[a-z0-9.:/-]+"), model);
    }

    @Test
    void sendsAtMostOneHundredKeysAndKeepsTheRestPending() throws Exception {
        for (int i = 0; i < 120; i++) {
            for (int n = 0; n <= i; n++) {
                counters.increment("tool_t" + i);
            }
        }
        client(clockAt("2026-01-05")).tick();
        JsonNode f = MAPPER.readTree(sent.get(0)).get("features");
        assertEquals(100, f.size());
        assertEquals(120, f.get("tool_t119").asInt());
        assertEquals(20, counters.snapshot().size());
        assertEquals(1, counters.snapshot().get("tool_t0"));
    }

    @Test
    void worstCaseFeaturePayloadStaysWithinByteBudget() throws Exception {
        Map<String, Integer> pending = new LinkedHashMap<>();
        for (int i = 0; i < 100; i++) {
            pending.put("f" + String.format(Locale.ROOT, "%02d", i) + "_" + "x".repeat(36), 1_000_000);
        }
        counters.loadPending(pending);

        client(clockAt("2026-01-05")).tick();

        assertEquals(1, sent.size());
        assertTrue(sent.get(0).getBytes(StandardCharsets.UTF_8).length
                <= TelemetryClient.MAX_PAYLOAD_BYTES);
        JsonNode features = MAPPER.readTree(sent.get(0)).get("features");
        assertEquals(100, features.size());
        assertTrue(counters.snapshot().isEmpty());
    }

    @Test
    void byteBudgetDropsLeastUsedFeaturesAndLeavesThemPending() throws Exception {
        Map<String, Integer> pending = new LinkedHashMap<>();
        for (int i = 0; i < 100; i++) {
            pending.put("f" + String.format(Locale.ROOT, "%02d", i) + "_" + "x".repeat(36), i + 1);
        }
        counters.loadPending(pending);
        TelemetryClient client = new TelemetryClient(new TelemetryConfig(k -> null), state, counters, tokenCounters,
                json -> {
                    sent.add(json);
                    return true;
                }, clockAt("2026-01-05")) {
            @Override
            String buildPayload(Map<String, Integer> features, TelemetryTokenCounters.Snapshot tokens) {
                return super.buildPayload(features, tokens) + " ".repeat(4000);
            }
        };

        client.tick();

        String leastUsed = "f00_" + "x".repeat(36);
        String mostUsed = "f99_" + "x".repeat(36);
        JsonNode sentFeatures = MAPPER.readTree(sent.get(0)).get("features");
        assertTrue(sent.get(0).getBytes(StandardCharsets.UTF_8).length
                <= TelemetryClient.MAX_PAYLOAD_BYTES);
        assertTrue(sentFeatures.size() < 100);
        assertFalse(sentFeatures.has(leastUsed));
        assertTrue(sentFeatures.has(mostUsed));
        assertEquals(1, counters.snapshot().get(leastUsed));
        assertFalse(counters.snapshot().containsKey(mostUsed));
    }

    @Test
    void tokenTotalsAreSentAndSubtractedAfterSuccess() throws Exception {
        tokenCounters.add(1200, 300);
        client(clockAt("2026-01-05")).tick();

        JsonNode p = MAPPER.readTree(sent.get(0));
        assertEquals(1200, p.get("inputTokens").asLong());
        assertEquals(300, p.get("outputTokens").asLong());
        assertEquals(0, tokenCounters.snapshot().inputTokens());
        assertEquals(0, tokenCounters.snapshot().outputTokens());

        TelemetryState reloaded = TelemetryState.load(dir);
        assertEquals(0, reloaded.getPendingInputTokens());
        assertEquals(0, reloaded.getPendingOutputTokens());
    }

    @Test
    void tokenUsageAboveThePerPingLimitStaysPending() throws Exception {
        tokenCounters.add(1_500_000_000L, 100);
        client(clockAt("2026-01-05")).tick();

        JsonNode p = MAPPER.readTree(sent.get(0));
        assertEquals(1_000_000_000L, p.get("inputTokens").asLong());
        assertEquals(100, p.get("outputTokens").asLong());
        assertEquals(500_000_000L, tokenCounters.snapshot().inputTokens());
        assertEquals(0, tokenCounters.snapshot().outputTokens());
        assertEquals(500_000_000L, state.getPendingInputTokens());
        assertEquals(0, state.getPendingOutputTokens());
    }

    @Test
    void failedSendKeepsTokenTotalsPending() throws Exception {
        tokenCounters.add(700, 100);
        sendResult = false;
        client(clockAt("2026-01-05")).tick();

        assertEquals(700, tokenCounters.snapshot().inputTokens());
        assertEquals(100, tokenCounters.snapshot().outputTokens());
    }

    @Test
    void tokenUsageRecordedDuringSendStaysPending() {
        tokenCounters.add(700, 100);
        TelemetryClient client = new TelemetryClient(new TelemetryConfig(k -> null), state, counters, tokenCounters,
                json -> {
                    sent.add(json);
                    tokenCounters.add(50, 10);
                    return true;
                }, clockAt("2026-01-05"));

        client.tick();

        assertEquals(50, tokenCounters.snapshot().inputTokens());
        assertEquals(10, tokenCounters.snapshot().outputTokens());
        assertEquals(50, state.getPendingInputTokens());
        assertEquals(10, state.getPendingOutputTokens());
    }

    private static Set<String> fieldSet(JsonNode n) {
        Set<String> s = new java.util.HashSet<>();
        n.fieldNames().forEachRemaining(s::add);
        return s;
    }

    @Test
    void zeroFeaturesOmitted() throws Exception {
        counters.increment(TelemetryFeature.CHAT_MESSAGE);
        counters.subtract(Map.of("chat_message", 1)); // back to zero
        client(clockAt("2026-01-05")).tick();
        JsonNode p = MAPPER.readTree(sent.get(0));
        assertEquals(0, p.get("features").size());
    }

    @Test
    void firstRunTrueOnlyOnFirstSuccess() throws Exception {
        sendResult = false;
        TelemetryClient c = client(clockAt("2026-01-05"));
        c.tick();
        assertTrue(MAPPER.readTree(sent.get(0)).get("firstRun").asBoolean());

        sendResult = true;
        c.tick();
        assertTrue(MAPPER.readTree(sent.get(1)).get("firstRun").asBoolean());

        TelemetryClient nextDay = client(clockAt("2026-01-06"));
        nextDay.tick();
        assertFalse(MAPPER.readTree(sent.get(2)).get("firstRun").asBoolean());
    }
}
