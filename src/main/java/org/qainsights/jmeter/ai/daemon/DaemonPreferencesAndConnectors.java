package org.qainsights.jmeter.ai.daemon;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.apache.jmeter.util.JMeterUtils;
import org.qainsights.jmeter.ai.agent.AgentReviewMode;
import org.qainsights.jmeter.ai.connect.ConnectorConfig;
import org.qainsights.jmeter.ai.connect.ConnectorManager;
import org.qainsights.jmeter.ai.connect.ConnectorPreset;
import org.qainsights.jmeter.ai.connect.ConnectorSession;
import org.qainsights.jmeter.ai.connect.ConnectorStore;
import org.qainsights.jmeter.ai.connect.ConnectorTools;
import org.qainsights.jmeter.ai.mcp.McpTool;
import org.qainsights.jmeter.ai.service.prompts.NextStep;
import org.qainsights.jmeter.ai.service.prompts.PromptLibrary;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.UserPropertiesWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Headless daemon facade for Connectors (external MCP servers), Feather Wand Preferences
 * ({@code user.properties}), Quick Replies ({@code ~/.jmeter-ai/quick-replies.json}), and
 * Prompt Library CRUD ({@code ~/.jmeter-ai/prompts.json}).
 * <p>
 * Shares the exact on-disk formats used by the JMeter GUI plugin so changes made in VS Code,
 * IntelliJ, or JMeter stay in sync automatically.
 */
public final class DaemonPreferencesAndConnectors {

    private static final Logger log = LoggerFactory.getLogger(DaemonPreferencesAndConnectors.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    static final String STREAMING_KEY = "jmeter.ai.streaming.enabled";
    static final String SESSION_RESTORE_KEY = "jmeter.ai.session.restore";
    static final String RESPONSE_CHIME_KEY = "jmeter.ai.response.chime";
    static final String REDUCE_MOTION_KEY = "jmeter.ai.reduce.motion";
    static final String MESSAGE_DELIVERY_KEY = "jmeter.ai.message.delivery";
    static final String TELEMETRY_KEY = "jmeter.ai.telemetry.enabled";

    private static final Set<String> VALID_SYMBOLS = Set.of(
            "CHECK", "CROSS", "CONTINUE", "SEARCH", "TEST", "CHART", "TIMER", "ASSERT", "USERS", "CODE");

    private final Path userPropertiesPath;
    private final Path quickRepliesPath;

    public DaemonPreferencesAndConnectors(Path userPropertiesPath) {
        this(userPropertiesPath, Path.of(System.getProperty("user.home"), ".jmeter-ai", "quick-replies.json"));
    }

    DaemonPreferencesAndConnectors(Path userPropertiesPath, Path quickRepliesPath) {
        this.userPropertiesPath = userPropertiesPath;
        this.quickRepliesPath = quickRepliesPath;
    }

    public ConnectorStore connectorStore() {
        return new ConnectorStore(
                JMeterUtils.getJMeterProperties(),
                values -> UserPropertiesWriter.apply(userPropertiesPath, values));
    }

    // ---- Connectors ------------------------------------------------------------------

    public ObjectNode listConnectorsJson() {
        ConnectorStore store = connectorStore();
        List<ConnectorConfig> saved = store.load();
        ObjectNode out = JSON.createObjectNode();

        ArrayNode presetsArr = out.putArray("presets");
        List<ConnectorPreset> allPresets = new ArrayList<>(ConnectorPreset.named());
        allPresets.add(ConnectorPreset.CUSTOM);
        for (ConnectorPreset preset : allPresets) {
            ObjectNode p = presetsArr.addObject();
            p.put("id", preset.id());
            p.put("name", preset.name());
            p.put("summary", preset.summary());
            p.put("command", preset.command());
            p.put("hint", preset.hint());
            p.put("helpLabel", preset.helpLabel());
            p.put("helpUrl", preset.helpUrl());
            p.put("available", preset.available());
            ArrayNode vars = p.putArray("environment");
            for (ConnectorPreset.Variable v : preset.environment()) {
                ObjectNode vn = vars.addObject();
                vn.put("name", v.name());
                vn.put("placeholder", v.placeholder());
                vn.put("secret", v.secret());
                vn.put("label", v.label());
                vn.put("prefix", v.prefix() == null ? "" : v.prefix());
                if (v.userLabel() != null) {
                    vn.put("userLabel", v.userLabel());
                }
            }
        }

        ArrayNode savedArr = out.putArray("connectors");
        for (ConnectorConfig cfg : saved) {
            savedArr.add(serializeConnector(cfg));
        }
        out.put("propertiesPath", userPropertiesPath.toString());
        return out;
    }

    public ObjectNode testConnector(JsonNode body) {
        ConnectorConfig config = parseConnectorConfig(body, connectorStore());
        ObjectNode out = JSON.createObjectNode();
        try (ConnectorSession session = ConnectorSession.start(config)) {
            out.put("ok", true);
            ArrayNode tools = out.putArray("tools");
            for (McpTool tool : session.tools()) {
                ObjectNode t = tools.addObject();
                t.put("name", tool.name());
                t.put("description", tool.description() == null ? "" : tool.description());
                t.put("readOnly", ConnectorTools.readOnly(tool));
            }
        } catch (RuntimeException e) {
            out.put("ok", false);
            out.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
        return out;
    }

    public ObjectNode saveConnector(JsonNode body) throws IOException {
        ConnectorStore store = connectorStore();
        ConnectorConfig config = parseConnectorConfig(body, store);
        boolean create = body.path("create").asBoolean(false);
        if (create) {
            if (store.find(config.id()) != null) {
                throw new IllegalArgumentException(
                        "Connector '" + config.id() + "' already exists. Choose a different id or edit the existing connector.");
            }
            for (ConnectorPreset preset : ConnectorPreset.named()) {
                if (preset.id().equals(config.id())) {
                    throw new IllegalArgumentException(
                            "Connector id '" + config.id() + "' is reserved for a built-in preset. Choose a different id.");
                }
            }
        }
        store.save(config);
        ConnectorManager.get().restart(config.id());
        ObjectNode out = listConnectorsJson();
        out.put("savedId", config.id());
        return out;
    }

    public ObjectNode removeConnector(String id) throws IOException {
        if (id == null || !id.matches("[a-z0-9]{1,24}")) {
            throw new IllegalArgumentException("Invalid connector id: " + id);
        }
        ConnectorStore store = connectorStore();
        store.remove(id);
        ConnectorManager.get().restart(id);
        ObjectNode out = listConnectorsJson();
        out.put("removedId", id);
        return out;
    }

    private static ConnectorConfig parseConnectorConfig(JsonNode body, ConnectorStore store) {
        String id = body.path("id").asText("").strip().toLowerCase(Locale.ROOT);
        if (!id.matches("[a-z0-9]{1,24}")) {
            throw new IllegalArgumentException("Connector id must be 1-24 lowercase letters or digits.");
        }
        String name = body.path("name").asText(id).strip();
        String command = body.path("command").asText("").strip();
        if (command.isEmpty()) {
            throw new IllegalArgumentException("Command or MCP server URL is required.");
        }
        boolean enabled = body.path("enabled").asBoolean(true);

        ConnectorConfig existing = store.find(id);
        Map<String, String> env = new LinkedHashMap<>();
        JsonNode envNode = body.path("environment");
        if (envNode.isObject()) {
            var fields = envNode.fields();
            while (fields.hasNext()) {
                var entry = fields.next();
                String k = entry.getKey() == null ? "" : entry.getKey().strip();
                if (k.isEmpty()) {
                    continue;
                }
                String v = entry.getValue().isNull() ? "" : entry.getValue().asText("");
                if ("__KEEP_SECRET__".equals(v)) {
                    if (existing != null && existing.environment().containsKey(k)) {
                        env.put(k, existing.environment().get(k));
                    }
                } else if (!v.isEmpty()) {
                    env.put(k, v);
                }
            }
        } else if (existing != null) {
            env.putAll(existing.environment());
        }

        Set<String> allowedTools = null;
        if (body.has("allowedTools") && !body.get("allowedTools").isNull()) {
            if (!body.get("allowedTools").isArray()) {
                throw new IllegalArgumentException("allowedTools must be an array or null");
            }
            allowedTools = new LinkedHashSet<>();
            for (JsonNode n : body.get("allowedTools")) {
                if (n.isTextual() && !n.asText().isBlank()) {
                    allowedTools.add(n.asText().strip());
                }
            }
        } else if (existing != null) {
            allowedTools = existing.allowedTools();
        }

        Set<String> alwaysAllowed = existing != null ? existing.alwaysAllowed() : Set.of();
        return new ConnectorConfig(id, name, command, env, enabled, allowedTools, alwaysAllowed);
    }

    private static ObjectNode serializeConnector(ConnectorConfig cfg) {
        ObjectNode node = JSON.createObjectNode();
        node.put("id", cfg.id());
        node.put("name", cfg.name());
        node.put("command", cfg.command());
        node.put("enabled", cfg.enabled());
        node.put("remote", cfg.remote());

        Set<String> secretKeys = secretKeysFor(cfg.id());
        ObjectNode env = node.putObject("environment");
        ArrayNode setSecrets = node.putArray("secretKeys");
        for (Map.Entry<String, String> e : cfg.environment().entrySet()) {
            if (isSecretKey(e.getKey(), secretKeys)) {
                env.put(e.getKey(), "__KEEP_SECRET__");
                setSecrets.add(e.getKey());
            } else {
                env.put(e.getKey(), e.getValue());
            }
        }
        if (cfg.allowedTools() == null) {
            node.putNull("allowedTools");
        } else {
            ArrayNode allowed = node.putArray("allowedTools");
            for (String t : cfg.allowedTools()) {
                allowed.add(t);
            }
        }
        return node;
    }

    private static Set<String> secretKeysFor(String connectorId) {
        Set<String> keys = new LinkedHashSet<>();
        for (ConnectorPreset preset : ConnectorPreset.named()) {
            if (preset.id().equals(connectorId)) {
                for (ConnectorPreset.Variable v : preset.environment()) {
                    if (v.secret()) {
                        keys.add(v.name());
                    }
                }
            }
        }
        return keys;
    }

    private static boolean isSecretKey(String key, Set<String> presetSecrets) {
        if (presetSecrets.contains(key)) {
            return true;
        }
        String lower = key.toLowerCase(Locale.ROOT);
        return lower.contains("token") || lower.contains("secret") || lower.contains("password")
                || lower.contains("key") || lower.equals("authorization");
    }

    // ---- Settings / Preferences ------------------------------------------------------

    public ObjectNode getSettingsJson() {
        ObjectNode out = JSON.createObjectNode();
        out.put("streamingEnabled", Boolean.parseBoolean(AiConfig.getProperty(STREAMING_KEY, "true")));
        out.put("defaultReviewMode", AgentReviewMode.configured().value());
        out.put("sessionRestore", Boolean.parseBoolean(AiConfig.getProperty(SESSION_RESTORE_KEY, "false")));
        out.put("responseChime", Boolean.parseBoolean(AiConfig.getProperty(RESPONSE_CHIME_KEY, "false")));
        out.put("nextStepEnabled", Boolean.parseBoolean(AiConfig.getProperty(NextStep.ENABLED_KEY, "true")));
        out.put("reduceMotion", Boolean.parseBoolean(AiConfig.getProperty(REDUCE_MOTION_KEY, "false")));
        out.put("messageDelivery", AiConfig.getProperty(MESSAGE_DELIVERY_KEY, "queue"));
        out.put("telemetryEnabled", Boolean.parseBoolean(AiConfig.getProperty(TELEMETRY_KEY, "true")));
        out.put("propertiesPath", userPropertiesPath.toString());
        return out;
    }

    public ObjectNode saveSettings(JsonNode body) {
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        if (body.has("streamingEnabled") && body.get("streamingEnabled").isBoolean()) {
            values.put(STREAMING_KEY, Boolean.toString(body.get("streamingEnabled").asBoolean()));
        }
        if (body.has("defaultReviewMode") && body.get("defaultReviewMode").isTextual()) {
            String mode = body.get("defaultReviewMode").asText().strip();
            if (!Set.of("review", "auto-edits", "full-auto").contains(mode)) {
                throw new IllegalArgumentException("Invalid defaultReviewMode: " + mode);
            }
            values.put(AgentReviewMode.KEY, mode);
        }
        if (body.has("sessionRestore") && body.get("sessionRestore").isBoolean()) {
            values.put(SESSION_RESTORE_KEY, Boolean.toString(body.get("sessionRestore").asBoolean()));
        }
        if (body.has("responseChime") && body.get("responseChime").isBoolean()) {
            values.put(RESPONSE_CHIME_KEY, Boolean.toString(body.get("responseChime").asBoolean()));
        }
        if (body.has("nextStepEnabled") && body.get("nextStepEnabled").isBoolean()) {
            values.put(NextStep.ENABLED_KEY, Boolean.toString(body.get("nextStepEnabled").asBoolean()));
        }
        if (body.has("reduceMotion") && body.get("reduceMotion").isBoolean()) {
            values.put(REDUCE_MOTION_KEY, Boolean.toString(body.get("reduceMotion").asBoolean()));
        }
        if (body.has("messageDelivery") && body.get("messageDelivery").isTextual()) {
            String delivery = body.get("messageDelivery").asText().strip().toLowerCase(Locale.ROOT);
            if (!Set.of("queue", "steer").contains(delivery)) {
                throw new IllegalArgumentException("Invalid messageDelivery: " + delivery);
            }
            values.put(MESSAGE_DELIVERY_KEY, delivery);
        }
        if (body.has("telemetryEnabled") && body.get("telemetryEnabled").isBoolean()) {
            values.put(TELEMETRY_KEY, Boolean.toString(body.get("telemetryEnabled").asBoolean()));
        }

        boolean persisted = true;
        String warning = null;
        if (!values.isEmpty()) {
            try {
                UserPropertiesWriter.apply(userPropertiesPath, values);
            } catch (IOException e) {
                persisted = false;
                warning = "Applied for this session only (could not write " + userPropertiesPath + ": " + e.getMessage() + ")";
            }
        }
        ObjectNode out = getSettingsJson();
        out.put("saved", persisted);
        if (warning != null) {
            out.put("warning", warning);
        }
        return out;
    }

    // ---- Quick Replies ---------------------------------------------------------------

    public ObjectNode getQuickRepliesJson() {
        if (Files.exists(quickRepliesPath)) {
            try {
                JsonNode data = JSON.readTree(quickRepliesPath.toFile());
                if (data.isObject() && data.path("replies").isArray() && data.path("replies").size() > 0) {
                    boolean sendImmediately = data.path("sendImmediately").asBoolean(true);
                    return buildQuickRepliesResponse(data.path("replies"), sendImmediately);
                }
                if (data.isArray() && data.size() > 0) {
                    return buildQuickRepliesResponse(data, true);
                }
            } catch (IOException e) {
                log.warn("Could not read quick replies at {}, falling back to defaults", quickRepliesPath);
            }
        }
        return defaultQuickRepliesJson();
    }

    public ObjectNode saveQuickReplies(JsonNode body) throws IOException {
        JsonNode repliesNode = body.path("replies");
        if (!repliesNode.isArray() || repliesNode.isEmpty() || repliesNode.size() > 7) {
            throw new IllegalArgumentException("Choose between 1 and 7 quick replies.");
        }
        boolean sendImmediately = body.path("sendImmediately").asBoolean(true);

        ObjectNode toWrite = JSON.createObjectNode();
        ArrayNode diskReplies = toWrite.putArray("replies");
        for (JsonNode item : repliesNode) {
            String rawSym = item.path("symbol").asText(item.path("icon").asText("CHECK"))
                    .strip().toUpperCase(Locale.ROOT);
            String symbol = VALID_SYMBOLS.contains(rawSym) ? rawSym : "CHECK";
            String label = item.path("label").asText("").strip();
            String message = item.path("message").asText("").strip();
            if (label.isEmpty() || label.length() > 20) {
                throw new IllegalArgumentException("Each quick reply label must be 1 to 20 characters.");
            }
            if (message.isEmpty() || message.length() > 280) {
                throw new IllegalArgumentException("Each quick reply message must be 1 to 280 characters.");
            }
            ObjectNode r = diskReplies.addObject();
            r.put("symbol", symbol);
            r.put("label", label);
            r.put("message", message);
        }
        toWrite.put("sendImmediately", sendImmediately);

        if (quickRepliesPath.getParent() != null) {
            Files.createDirectories(quickRepliesPath.getParent());
        }
        Path tmp = Files.createTempFile(quickRepliesPath.getParent(), "quick-replies-", ".tmp");
        try {
            JSON.writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), toWrite);
            try {
                Files.move(tmp, quickRepliesPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, quickRepliesPath, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
        return getQuickRepliesJson();
    }

    private static ObjectNode buildQuickRepliesResponse(JsonNode rawReplies, boolean sendImmediately) {
        ObjectNode out = JSON.createObjectNode();
        out.put("sendImmediately", sendImmediately);
        ArrayNode arr = out.putArray("replies");
        for (JsonNode item : rawReplies) {
            String sym = item.path("symbol").asText(item.path("icon").asText("CHECK"))
                    .strip().toUpperCase(Locale.ROOT);
            if (!VALID_SYMBOLS.contains(sym)) {
                sym = "CHECK";
            }
            ObjectNode r = arr.addObject();
            r.put("symbol", sym);
            r.put("icon", sym.toLowerCase(Locale.ROOT));
            r.put("label", item.path("label").asText(""));
            r.put("message", item.path("message").asText(""));
        }
        return out;
    }

    private static ObjectNode defaultQuickRepliesJson() {
        ObjectNode out = JSON.createObjectNode();
        out.put("sendImmediately", true);
        ArrayNode arr = out.putArray("replies");
        addQuick(arr, "CHECK", "Yes", "Yes.");
        addQuick(arr, "CROSS", "No", "No.");
        addQuick(arr, "CONTINUE", "Continue", "Continue from where you left off.");
        addQuick(arr, "SEARCH", "More detail", "Explain that in more detail with a concrete example.");
        addQuick(arr, "TEST", "JMeter steps",
                "Walk me through this in JMeter, including where to click and which fields to set.");
        addQuick(arr, "CHART", "Analyze metrics", "Which metrics should I compare to isolate the bottleneck?");
        addQuick(arr, "TIMER", "Check load model",
                "How can I check whether the ramp-up, pacing and thread count match my target workload?");
        return out;
    }

    private static void addQuick(ArrayNode arr, String symbol, String label, String message) {
        ObjectNode r = arr.addObject();
        r.put("symbol", symbol);
        r.put("icon", symbol.toLowerCase(Locale.ROOT));
        r.put("label", label);
        r.put("message", message);
    }

    // ---- Prompt Library CRUD ---------------------------------------------------------

    public ObjectNode listPromptsJson() {
        PromptLibrary library = PromptLibrary.load();
        ObjectNode out = JSON.createObjectNode();
        ArrayNode prompts = out.putArray("prompts");
        for (PromptLibrary.Prompt prompt : library.all()) {
            ObjectNode p = prompts.addObject();
            p.put("name", prompt.name());
            p.put("body", prompt.body());
            p.put("preview", prompt.preview());
            p.put("builtin", prompt.builtin());
        }
        return out;
    }

    public ObjectNode savePrompt(JsonNode body) {
        String name = body.path("name").asText("").strip();
        String text = body.path("body").asText("").strip();
        String originalName = body.path("originalName").asText("").strip();
        if (name.isEmpty() || text.isEmpty()) {
            throw new IllegalArgumentException("Prompt name and body are required.");
        }
        if (PromptLibrary.isBuiltinName(name)) {
            throw new IllegalArgumentException("Cannot overwrite built-in prompt '" + name + "'. Choose a different name.");
        }
        PromptLibrary library = PromptLibrary.load();
        boolean samePromptEdit = !originalName.isEmpty() && originalName.equals(name);
        if (!samePromptEdit) {
            boolean duplicate = library.all().stream().anyMatch(p -> p.name().equals(name));
            if (duplicate) {
                throw new IllegalArgumentException(
                        "A prompt named '" + name + "' already exists. Choose a different name.");
            }
        }
        if (!library.save(name, text)) {
            throw new IllegalStateException("Could not save prompt '" + name + "'.");
        }
        if (!originalName.isEmpty() && !originalName.equals(name) && !PromptLibrary.isBuiltinName(originalName)) {
            library.delete(originalName);
        }
        return listPromptsJson();
    }

    public ObjectNode deletePrompt(String name) {
        String trimmed = name == null ? "" : name.strip();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Prompt name is required.");
        }
        if (PromptLibrary.isBuiltinName(trimmed)) {
            throw new IllegalArgumentException("Built-in prompts cannot be deleted.");
        }
        PromptLibrary library = PromptLibrary.load();
        if (!library.delete(trimmed)) {
            throw new IllegalArgumentException("Prompt not found: " + trimmed);
        }
        return listPromptsJson();
    }
}
