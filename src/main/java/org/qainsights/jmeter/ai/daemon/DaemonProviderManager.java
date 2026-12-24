package org.qainsights.jmeter.ai.daemon;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.genai.Client;
import org.qainsights.jmeter.ai.gui.AiResponseRouter;
import org.qainsights.jmeter.ai.service.AiService;
import org.qainsights.jmeter.ai.service.AiServiceHolder;
import org.qainsights.jmeter.ai.service.AppleFoundationAiService;
import org.qainsights.jmeter.ai.service.BedrockAiService;
import org.qainsights.jmeter.ai.service.ClaudeCodeAiService;
import org.qainsights.jmeter.ai.service.ClaudeService;
import org.qainsights.jmeter.ai.service.CodexAiService;
import org.qainsights.jmeter.ai.service.DeepseekAiService;
import org.qainsights.jmeter.ai.service.GoogleAiService;
import org.qainsights.jmeter.ai.service.GrokAiService;
import org.qainsights.jmeter.ai.service.MetaMuseAiService;
import org.qainsights.jmeter.ai.service.OllamaAiService;
import org.qainsights.jmeter.ai.service.OpenAiService;
import org.qainsights.jmeter.ai.service.OpenCodeAiService;
import org.qainsights.jmeter.ai.service.OpenRouterAiService;
import org.qainsights.jmeter.ai.service.ProviderConnectionTester;
import org.qainsights.jmeter.ai.service.ProviderSetupOption;
import org.qainsights.jmeter.ai.service.ProviderStatus;
import org.qainsights.jmeter.ai.service.StarterAiService;
import org.qainsights.jmeter.ai.service.prefs.ModelSelectorPreferences;
import org.qainsights.jmeter.ai.service.reasoning.ModelCapabilityCatalog;
import org.qainsights.jmeter.ai.service.reasoning.ReasoningSettings;
import org.qainsights.jmeter.ai.service.usage.UsageStats;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.GatewayConfig;
import org.qainsights.jmeter.ai.utils.Models;
import org.qainsights.jmeter.ai.utils.UserPropertiesWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Owns AI provider services, model discovery, reasoning settings, model pins,
 * usage stats, and live provider setup for the headless daemon.
 */
public final class DaemonProviderManager {

    private static final Logger log = LoggerFactory.getLogger(DaemonProviderManager.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> NON_AGENT_PREFIXES = Set.of("ollama:", "bedrock:", "apple:", "free:");

    private final Path userPropertiesPath;
    private final ReasoningSettings reasoningSettings = new ReasoningSettings();
    private final UsageStats usageStats = new UsageStats(
            org.qainsights.jmeter.ai.service.usage.SpendLedger.getInstance());
    private final ModelSelectorPreferences preferences = ModelSelectorPreferences.load();
    private final ProviderConnectionTester connectionTester = new ProviderConnectionTester();

    private volatile AiServiceHolder holder;
    private volatile AiResponseRouter router;
    private volatile List<String> cachedModels = List.of();

    public DaemonProviderManager(Path userPropertiesPath) {
        this.userPropertiesPath = userPropertiesPath;
        Thread warmup = new Thread(() -> {
            try {
                ensureInitialized();
            } catch (Throwable t) {
                log.warn("Background provider initialization failed: {}", t.getMessage(), t);
            }
        }, "fw-daemon-provider-init");
        warmup.setDaemon(true);
        warmup.start();
    }

    private void ensureInitialized() {
        if (holder != null) {
            return;
        }
        synchronized (this) {
            if (holder == null) {
                reloadServices();
            }
        }
    }

    public synchronized void reloadServices() {
        AiServiceHolder next = new AiServiceHolder();
        next.setClaudeService(new ClaudeService());
        next.setOpenAiService(new OpenAiService());
        next.setOllamaService(new OllamaAiService());
        next.setDeepseekService(new DeepseekAiService());
        next.setGrokService(new GrokAiService());
        next.setOpenRouterService(new OpenRouterAiService());
        next.setMetaMuseService(new MetaMuseAiService());
        next.setBedrockService(new BedrockAiService());
        next.setCodexService(new CodexAiService());
        next.setClaudeCodeService(new ClaudeCodeAiService());
        next.setOpenCodeService(new OpenCodeAiService());
        next.setAppleFoundationAiService(new AppleFoundationAiService());
        if (StarterAiService.isEnabled()) {
            next.setStarterService(new StarterAiService());
        }
        String googleApiKey = AiConfig.getProperty("google.api.key", "");
        if (googleApiKey != null && !googleApiKey.isEmpty() && !googleApiKey.equals("YOUR_API_KEY")) {
            try {
                Client googleClient = Client.builder().apiKey(googleApiKey).build();
                next.setGoogleService(new GoogleAiService(googleClient));
            } catch (RuntimeException e) {
                log.warn("Could not initialize Google Gemini client: {}", e.getMessage());
            }
        }
        injectSettings(next);
        this.router = new AiResponseRouter(next);
        this.holder = next;
    }

    public AiServiceHolder serviceHolder() {
        ensureInitialized();
        return holder;
    }

    public AiResponseRouter router() {
        ensureInitialized();
        return router;
    }

    public AiService resolveService(String modelId) {
        return router().resolveAiService(modelId);
    }

    public StarterAiService starterService() {
        AiServiceHolder h = serviceHolder();
        return h == null ? null : h.getStarterService();
    }

    public ReasoningSettings reasoningSettings() {
        return reasoningSettings;
    }

    public UsageStats usageStats() {
        return usageStats;
    }

    public ModelSelectorPreferences preferences() {
        return preferences;
    }

    public void updateReasoning(boolean thinkingEnabled, String effort) {
        reasoningSettings.userSetThinkingEnabled(thinkingEnabled);
        if (effort != null && !effort.isBlank()) {
            reasoningSettings.userSetEffort(effort);
        }
    }

    public ObjectNode listModelsJson(boolean refresh) {
        List<String> modelIds;
        if (refresh || cachedModels.isEmpty()) {
            List<String> discovered = new ArrayList<>();
            try {
                discovered.addAll(Models.loadAllModels(serviceHolder()));
            } catch (RuntimeException e) {
                log.warn("Model discovery failed: {}", e.getMessage());
            }
            if (StarterAiService.isEnabled() && !discovered.contains(StarterAiService.MODEL_ID)) {
                discovered.add(0, StarterAiService.MODEL_ID);
            }
            cachedModels = List.copyOf(discovered);
            modelIds = cachedModels;
        } else {
            modelIds = cachedModels;
        }

        List<String> pinned = preferences.pinned();
        List<String> recents = preferences.recents();
        ModelCapabilityCatalog catalog = ModelCapabilityCatalog.getInstance();

        ObjectNode out = JSON.createObjectNode();
        out.put("defaultModel", defaultModel(modelIds));
        out.put("thinkingEnabled", reasoningSettings.isThinkingEnabled());
        out.put("thinkingEffort", reasoningSettings.getEffort());
        ArrayNode models = out.putArray("models");
        for (String id : modelIds) {
            ObjectNode m = models.addObject();
            m.put("id", id);
            m.put("provider", providerOf(id));
            m.put("displayName", displayNameOf(id));
            m.put("pinned", pinned.contains(id));
            m.put("recent", recents.contains(id));
            m.put("supportsAgent", supportsAgent(id));
            if (StarterAiService.MODEL_ID.equals(id)) {
                m.put("vision", false);
                m.put("thinking", false);
                m.put("contextWindow", 32768);
                m.put("costIn", 0.0);
                m.put("costOut", 0.0);
                m.putArray("effortLevels");
                continue;
            }
            catalog.capabilities(id).ifPresentOrElse(cap -> {
                m.put("vision", cap.isVision());
                m.put("thinking", cap.isReasoning());
                m.put("toggleableThinking", cap.isToggleable());
                m.put("contextWindow", cap.getContextWindow());
                m.put("costIn", cap.getCostIn());
                m.put("costOut", cap.getCostOut());
                ArrayNode levels = m.putArray("effortLevels");
                for (String level : cap.getEffortLevels()) {
                    levels.add(level);
                }
            }, () -> {
                m.put("vision", false);
                m.put("thinking", false);
                m.put("toggleableThinking", false);
                m.put("contextWindow", 0);
                m.put("costIn", 0.0);
                m.put("costOut", 0.0);
                m.putArray("effortLevels");
            });
        }
        return out;
    }

    public ObjectNode listProvidersJson() {
        ObjectNode out = JSON.createObjectNode();
        out.put("propertiesPath", userPropertiesPath.toString());
        ArrayNode list = out.putArray("providers");
        for (ProviderSetupOption option : ProviderSetupOption.values()) {
            if (!option.isChatProvider()) {
                continue;
            }
            ObjectNode p = list.addObject();
            p.put("id", option.name());
            p.put("displayName", option.displayName());
            p.put("hint", option.listHint());
            p.put("description", option.description());
            p.put("requiresKey", option.requiresKey());
            p.put("keyProperty", option.keyProperty() == null ? "" : option.keyProperty());
            p.put("consoleUrl", option.consoleUrl() == null ? "" : option.consoleUrl());
            p.put("configured", isOptionConfigured(option));
            if (option == ProviderSetupOption.OPENAI) {
                p.put("baseUrl", AiConfig.getProperty("openai.base.url", ""));
                p.put("models", AiConfig.getProperty("openai.models", ""));
            } else if (option == ProviderSetupOption.ANTHROPIC) {
                p.put("baseUrl", AiConfig.getProperty("anthropic.base.url", ""));
                p.put("models", AiConfig.getProperty("anthropic.models", ""));
            } else if (option == ProviderSetupOption.OLLAMA) {
                p.put("baseUrl", AiConfig.getProperty("ollama.host", "http://localhost"));
                p.put("port", AiConfig.getProperty("ollama.port", "11434"));
            }
        }
        return out;
    }

    public ObjectNode testProvider(JsonNode body) {
        String id = body.path("id").asText("");
        ProviderSetupOption option = ProviderSetupOption.valueOf(id.toUpperCase(Locale.ROOT));
        String apiKey = body.path("apiKey").asText("");
        String baseUrl = body.path("baseUrl").asText("");
        String extraHeaders = body.path("extraHeaders").asText("");
        int port = body.path("port").asInt(-1);
        ProviderConnectionTester.Result result;
        if (option == ProviderSetupOption.FREE) {
            boolean enabled = StarterAiService.isEnabled();
            ObjectNode freeOut = JSON.createObjectNode();
            freeOut.put("ok", enabled);
            freeOut.put("outcome", enabled ? "OK" : "DISABLED");
            freeOut.put("modelCount", enabled ? 1 : 0);
            freeOut.put("reason", enabled ? "Feather Wand Free is ready." : "Disabled via jmeter.ai.starter.enabled=false");
            return freeOut;
        }
        if (option == ProviderSetupOption.OLLAMA) {
            result = connectionTester.test(option, apiKey, baseUrl.isBlank() ? null : baseUrl, port);
        } else {
            result = connectionTester.test(
                    option,
                    apiKey,
                    null,
                    -1,
                    baseUrl.isBlank() ? null : baseUrl,
                    extraHeaders.isBlank() ? null : extraHeaders);
        }
        ObjectNode out = JSON.createObjectNode();
        out.put("ok", result.outcome() == ProviderConnectionTester.Outcome.OK);
        out.put("outcome", result.outcome().name());
        out.put("modelCount", result.modelCount());
        out.put("httpCode", result.httpCode());
        out.put("reason", result.reason() == null ? "" : result.reason());
        return out;
    }

    public ObjectNode saveProvider(JsonNode body) {
        String id = body.path("id").asText("");
        ProviderSetupOption option = ProviderSetupOption.valueOf(id.toUpperCase(Locale.ROOT));
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        if (option.serviceType() != null) {
            values.put("jmeter.ai.service.type", option.serviceType());
        }
        if (option == ProviderSetupOption.FREE) {
            values.put("jmeter.ai.starter.enabled", "true");
        }
        if (option.keyProperty() != null) {
            String apiKey = body.path("apiKey").asText("");
            if (!apiKey.isBlank()) {
                values.put(option.keyProperty(), apiKey.trim());
            }
        }
        if (option == ProviderSetupOption.OPENAI) {
            putIfPresent(values, "openai.base.url", body.path("baseUrl").asText(null));
            putIfPresent(values, "openai.extra.headers", body.path("extraHeaders").asText(null));
            putIfPresent(values, "openai.models", body.path("models").asText(null));
        } else if (option == ProviderSetupOption.ANTHROPIC) {
            putIfPresent(values, "anthropic.base.url", body.path("baseUrl").asText(null));
            putIfPresent(values, "anthropic.extra.headers", body.path("extraHeaders").asText(null));
            putIfPresent(values, "anthropic.models", body.path("models").asText(null));
        } else if (option == ProviderSetupOption.OLLAMA) {
            putIfPresent(values, "ollama.host", body.path("baseUrl").asText(null));
            if (body.has("port") && body.path("port").asInt(0) > 0) {
                values.put("ollama.port", String.valueOf(body.path("port").asInt()));
            }
        } else if (option == ProviderSetupOption.CODEX) {
            values.put("jmeter.ai.codex.enabled", "true");
        } else if (option == ProviderSetupOption.CLAUDE_CODE) {
            values.put("jmeter.ai.claudecode.provider.enabled", "true");
        } else if (option == ProviderSetupOption.OPENCODE) {
            values.put("jmeter.ai.opencode.enabled", "true");
        }
        boolean persisted = true;
        String persistenceWarning = null;
        if (!values.isEmpty()) {
            try {
                UserPropertiesWriter.apply(userPropertiesPath, values);
            } catch (IOException e) {
                // UserPropertiesWriter.apply still updates runtime properties on IOException;
                // reload services so live clients stay consistent and report the partial save.
                persisted = false;
                persistenceWarning = "Applied for this session only (could not write "
                        + userPropertiesPath + ": " + e.getMessage() + ")";
                log.warn("Provider settings applied in memory only: {}", e.getMessage());
            }
        }
        reloadServices();
        cachedModels = List.of();
        ObjectNode out = listModelsJson(true);
        out.put("saved", persisted);
        out.put("appliedInMemory", true);
        if (persistenceWarning != null) {
            out.put("warning", persistenceWarning);
        }
        return out;
    }

    public ObjectNode getSpendJson() {
        var ledger = org.qainsights.jmeter.ai.service.usage.SpendLedger.getInstance();
        var guard = org.qainsights.jmeter.ai.service.usage.SpendGuard.getInstance();
        var verdict = guard.evaluate();
        ObjectNode out = JSON.createObjectNode();
        out.put("conversationUsd", ledger.conversationUsd());
        out.put("todayUsd", ledger.todayUsd());
        out.put("monthUsd", ledger.monthUsd());
        ObjectNode limits = out.putObject("limits");
        limits.put("conversation", org.qainsights.jmeter.ai.service.usage.SpendGuard.limit(
                org.qainsights.jmeter.ai.service.usage.SpendGuard.CONVERSATION_LIMIT_KEY));
        limits.put("day", org.qainsights.jmeter.ai.service.usage.SpendGuard.limit(
                org.qainsights.jmeter.ai.service.usage.SpendGuard.DAY_LIMIT_KEY));
        limits.put("month", org.qainsights.jmeter.ai.service.usage.SpendGuard.limit(
                org.qainsights.jmeter.ai.service.usage.SpendGuard.MONTH_LIMIT_KEY));
        ObjectNode v = out.putObject("verdict");
        v.put("level", verdict.level().name());
        v.put("scope", verdict.scope() == null ? "" : verdict.scope().name());
        v.put("description", verdict.describe());
        out.put("propertiesPath", userPropertiesPath.toString());
        return out;
    }

    public ObjectNode saveSpendLimits(JsonNode body) {
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        putLimit(values, org.qainsights.jmeter.ai.service.usage.SpendGuard.CONVERSATION_LIMIT_KEY, body.path("conversation"));
        putLimit(values, org.qainsights.jmeter.ai.service.usage.SpendGuard.DAY_LIMIT_KEY, body.path("day"));
        putLimit(values, org.qainsights.jmeter.ai.service.usage.SpendGuard.MONTH_LIMIT_KEY, body.path("month"));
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
        ObjectNode out = getSpendJson();
        out.put("saved", persisted);
        if (warning != null) {
            out.put("warning", warning);
        }
        return out;
    }

    private static void putLimit(LinkedHashMap<String, String> map, String key, JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return;
        }
        double val;
        if (node.isNumber()) {
            val = node.asDouble();
        } else if (node.isTextual()) {
            String raw = node.asText().trim();
            if (raw.isEmpty()) {
                map.put(key, "");
                return;
            }
            try {
                val = Double.parseDouble(raw);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid spend limit for " + key + ": " + raw);
            }
        } else {
            throw new IllegalArgumentException("Spend limit for " + key + " must be a number");
        }
        if (!Double.isFinite(val) || val < 0) {
            throw new IllegalArgumentException("Spend limit for " + key + " must be a non-negative finite number");
        }
        map.put(key, val > 0 ? String.valueOf(val) : "");
    }

    public boolean togglePin(String modelId) {
        if (modelId == null || modelId.isBlank()) {
            return false;
        }
        preferences.togglePinned(modelId);
        return preferences.isPinned(modelId);
    }

    public void recordRecent(String modelId) {
        if (modelId != null && !modelId.isBlank()) {
            preferences.recordUse(modelId);
        }
    }

    public static boolean supportsAgent(String modelId) {
        if (modelId == null || modelId.isBlank()) {
            return false;
        }
        for (String prefix : NON_AGENT_PREFIXES) {
            if (modelId.startsWith(prefix)) {
                return false;
            }
        }
        return true;
    }

    private void injectSettings(AiServiceHolder h) {
        AiService[] services = {
            h.getStarterService(), h.getClaudeService(), h.getOpenAiService(), h.getOllamaService(),
            h.getDeepseekService(), h.getGoogleService(), h.getGrokService(), h.getOpenRouterService(),
            h.getMetaMuseService(), h.getBedrockService(), h.getCodexService(), h.getClaudeCodeService(),
            h.getOpenCodeService()
        };
        for (AiService service : services) {
            if (service != null) {
                service.setReasoningSettings(reasoningSettings);
                service.setUsageStats(usageStats);
            }
        }
    }

    private boolean isOptionConfigured(ProviderSetupOption option) {
        return switch (option) {
            case FREE -> StarterAiService.isEnabled();
            case ANTHROPIC -> ProviderStatus.isApiKeyConfigured("anthropic.api.key")
                    || GatewayConfig.hasAnthropicGatewayCredentials();
            case OPENAI -> ProviderStatus.isApiKeyConfigured("openai.api.key")
                    || GatewayConfig.hasOpenAiGatewayCredentials();
            case OLLAMA -> serviceHolder().getOllamaService() != null;
            case CODEX -> {
                AiServiceHolder h = serviceHolder();
                yield h.getCodexService() != null && h.getCodexService().getCodexProvider().isEnabled();
            }
            case CLAUDE_CODE -> {
                AiServiceHolder h = serviceHolder();
                yield h.getClaudeCodeService() != null
                        && h.getClaudeCodeService().getClaudeCodeProvider().isEnabled();
            }
            case OPENCODE -> {
                AiServiceHolder h = serviceHolder();
                yield h.getOpenCodeService() != null
                        && h.getOpenCodeService().getOpenCodeProvider().isEnabled();
            }
            default -> option.keyProperty() != null && ProviderStatus.isApiKeyConfigured(option.keyProperty());
        };
    }

    private String defaultModel(List<String> modelIds) {
        List<String> recents = preferences.recents();
        for (String recent : recents) {
            if (modelIds.contains(recent)) {
                return recent;
            }
        }
        for (String id : modelIds) {
            if (!StarterAiService.MODEL_ID.equals(id)) {
                return id;
            }
        }
        return modelIds.isEmpty() ? StarterAiService.MODEL_ID : modelIds.get(0);
    }

    private static String providerOf(String id) {
        if (id == null) {
            return "unknown";
        }
        int colon = id.indexOf(':');
        if (colon < 0) {
            return "anthropic";
        }
        return id.substring(0, colon);
    }

    private static String displayNameOf(String id) {
        if (StarterAiService.MODEL_ID.equals(id)) {
            return "Feather Wand Free";
        }
        int colon = id.indexOf(':');
        return colon >= 0 && colon + 1 < id.length() ? id.substring(colon + 1) : id;
    }

    private static void putIfPresent(LinkedHashMap<String, String> map, String key, String value) {
        if (value != null) {
            map.put(key, value.trim());
        }
    }
}
