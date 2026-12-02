package org.qainsights.jmeter.ai.telemetry;

import java.util.LinkedHashMap;
import org.qainsights.jmeter.ai.agent.AgentJudgmentConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.jmeter.util.JMeterUtils;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import java.util.Properties;

/**
 * Sends one anonymous ping per UTC day. On a failed send everything (day,
 * firstRun, feature counts) is kept for the next tick.
 */
public class TelemetryClient {
    private static final Logger log = LoggerFactory.getLogger(TelemetryClient.class);
    static final int MAX_FEATURES = 100;
    static final int MAX_PAYLOAD_BYTES = 8000;
    private static final long MAX_TOKEN_COUNT = 1_000_000_000L;
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String VERSION_RESOURCE =
            "org/qainsights/jmeter/ai/telemetry/version.properties";

    private final TelemetryConfig config;
    private final TelemetryState state;
    private final TelemetryCounters counters;
    private final TelemetryTokenCounters tokenCounters;
    private final TelemetrySender sender;
    private final Clock clock;
    private volatile boolean stopped;

    public TelemetryClient(TelemetryConfig config, TelemetryState state,
                           TelemetryCounters counters, TelemetryTokenCounters tokenCounters,
                           TelemetrySender sender) {
        this(config, state, counters, tokenCounters, sender, Clock.systemUTC());
    }

    /** Package-private seam for tests. */
    TelemetryClient(TelemetryConfig config, TelemetryState state,
                    TelemetryCounters counters, TelemetryTokenCounters tokenCounters,
                    TelemetrySender sender, Clock clock) {
        this.config = config;
        this.state = state;
        this.counters = counters;
        this.tokenCounters = tokenCounters;
        this.sender = sender;
        this.clock = clock;
    }

    public void tick() {
        try {
            if (!canSend()) {
                return;
            }
            String today = LocalDate.now(clock).toString();
            if (today.equals(state.getLastPingDay())) {
                return;
            }
            TelemetryTokenCounters.Snapshot tokenSnapshot = limitTokens(tokenCounters.snapshot());
            Map<String, Integer> snapshot = limitPayload(counters.snapshot(), tokenSnapshot);
            String json = buildPayload(snapshot, tokenSnapshot);
            if (json.getBytes(StandardCharsets.UTF_8).length > MAX_PAYLOAD_BYTES) {
                log.debug("Telemetry payload exceeds the byte budget");
                return;
            }
            synchronized (state) {
                if (!canSend() || !sender.send(json) || !canSend()) {
                    return;
                }
                counters.subtract(snapshot);
                tokenCounters.subtract(tokenSnapshot);
                state.setLastPingDay(today);
                state.setFirstPingSent(true);
                state.setPendingFeatures(counters.snapshot());
                TelemetryTokenCounters.Snapshot pendingTokens = tokenCounters.snapshot();
                state.setPendingTokens(pendingTokens.inputTokens(), pendingTokens.outputTokens());
                state.save();
            }
        } catch (Throwable t) {
            log.debug("Telemetry tick failed", t);
        }
    }

    private boolean canSend() {
        return !stopped && !Thread.currentThread().isInterrupted() && config.isEnabled();
    }

    void stopAndDiscardPending() {
        synchronized (state) {
            stopped = true;
            state.discardPending();
        }
    }

    private static TelemetryTokenCounters.Snapshot limitTokens(TelemetryTokenCounters.Snapshot snapshot) {
        return new TelemetryTokenCounters.Snapshot(
                Math.min(snapshot.inputTokens(), MAX_TOKEN_COUNT),
                Math.min(snapshot.outputTokens(), MAX_TOKEN_COUNT));
    }

    String buildPayload(Map<String, Integer> features, TelemetryTokenCounters.Snapshot tokenSnapshot) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("installId", state.getInstallId());
        root.put("event", "daily");
        root.put("pluginVersion", pluginVersion());
        root.put("jmeterVersion", jmeterVersion());
        root.put("javaVersion", System.getProperty("java.version", "unknown"));
        root.put("os", System.getProperty("os.name", "unknown"));
        root.put("arch", System.getProperty("os.arch", "unknown"));
        root.put("provider", AiConfig.getProperty("jmeter.ai.service.type", "openai"));
        root.put("judgmentProvider", AgentJudgmentConfig.activeBackend());
        String selected = Telemetry.lastSelectedModel();
        root.put("model", TelemetryModels.publicName(selected != null ? selected : TelemetryModels.configuredModel()));
        root.put("agentEnabled", JMeterAgent.isEnabled());
        root.put("firstRun", !state.isFirstPingSent());
        root.put("inputTokens", tokenSnapshot.inputTokens());
        root.put("outputTokens", tokenSnapshot.outputTokens());
        ObjectNode f = root.putObject("features");
        features.forEach((k, v) -> {
            if (v != null && v > 0) {
                f.put(k, v);
            }
        });
        return root.toString();
    }

    /** Keeps the most-used keys within the server's per-ping limit; the rest stay pending for the next ping. */
    static Map<String, Integer> limit(Map<String, Integer> snapshot) {
        if (snapshot.size() <= MAX_FEATURES) {
            return snapshot;
        }
        Map<String, Integer> kept = new LinkedHashMap<>();
        snapshot.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(MAX_FEATURES)
                .forEach(e -> kept.put(e.getKey(), e.getValue()));
        return kept;
    }

    Map<String, Integer> limitPayload(Map<String, Integer> snapshot,
                                      TelemetryTokenCounters.Snapshot tokenSnapshot) {
        Map<String, Integer> kept = new LinkedHashMap<>(limit(snapshot));
        while (!kept.isEmpty() && payloadBytes(kept, tokenSnapshot) > MAX_PAYLOAD_BYTES) {
            Map.Entry<String, Integer> leastUsed = null;
            for (Map.Entry<String, Integer> entry : kept.entrySet()) {
                if (leastUsed == null || entry.getValue() < leastUsed.getValue()) {
                    leastUsed = entry;
                }
            }
            if (leastUsed == null) {
                break;
            }
            kept.remove(leastUsed.getKey());
        }
        return kept;
    }

    private int payloadBytes(Map<String, Integer> features, TelemetryTokenCounters.Snapshot tokenSnapshot) {
        return buildPayload(features, tokenSnapshot).getBytes(StandardCharsets.UTF_8).length;
    }

    public static String pluginVersion() {
        try (InputStream in = TelemetryClient.class.getClassLoader().getResourceAsStream(VERSION_RESOURCE)) {
            if (in != null) {
                Properties props = new Properties();
                props.load(in);
                String v = props.getProperty("version", "").trim();
                if (!v.isEmpty() && !v.contains("${")) {
                    return v;
                }
            }
        } catch (Throwable t) {
            log.debug("Failed to read plugin version resource", t);
        }
        return "unknown";
    }

    private static String jmeterVersion() {
        try {
            String v = JMeterUtils.getJMeterVersion();
            return v == null ? "unknown" : v;
        } catch (Throwable t) {
            return "unknown";
        }
    }
}
