package org.qainsights.jmeter.ai.utils;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.models.models.ModelInfo;
import com.anthropic.models.models.ModelListPage;
import com.anthropic.models.models.ModelListParams;
import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.models.models.Model;
import org.qainsights.jmeter.ai.claudecode.ClaudeCodeCliProvider;
import org.qainsights.jmeter.ai.codex.CodexCliProvider;
import org.qainsights.jmeter.ai.opencode.OpenCodeCliProvider;
import org.qainsights.jmeter.ai.service.AiServiceHolder;
import org.qainsights.jmeter.ai.service.StarterAiService;
import org.qainsights.jmeter.ai.service.ProviderStatus;
import org.qainsights.jmeter.ai.service.AppleFoundationAiService;
import org.qainsights.jmeter.ai.apple.AppleFoundationHelper;
import org.qainsights.jmeter.ai.service.DeepseekAiService;
import org.qainsights.jmeter.ai.service.GoogleAiService;
import org.qainsights.jmeter.ai.service.GrokAiService;
import org.qainsights.jmeter.ai.service.OpenRouterAiService;
import org.qainsights.jmeter.ai.service.BedrockAiService;
import org.qainsights.jmeter.ai.service.MetaMuseAiService;
import org.qainsights.jmeter.ai.service.OllamaAiService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class Models {
    private static final Logger log = LoggerFactory.getLogger(Models.class);
    private static final long OLLAMA_DISCOVERY_TIMEOUT_SECONDS = 2L;
    private static final long PROVIDER_DISCOVERY_TIMEOUT_SECONDS = 12L;

    record DiscoveryTask(String provider, CompletableFuture<List<String>> future, long timeoutSeconds) {
    }

    /**
     * Load all available models with provider prefixes for use in the model selector.
     * Anthropic models are returned as-is; OpenAI models are prefixed with "openai:";
     * Ollama models are prefixed with "ollama:".
     *
     * @param serviceHolder Container holding all AI services
     * @return List of prefixed model IDs
     */
    public static List<String> loadAllModels(AiServiceHolder serviceHolder) {
        List<String> allModels = new ArrayList<>();
        if (serviceHolder == null) {
            return allModels;
        }

        boolean anthropicReady = serviceHolder.getClaudeService() != null
                && (ProviderStatus.isApiKeyConfigured("anthropic.api.key")
                || GatewayConfig.hasAnthropicGatewayCredentials());
        boolean openAiReady = serviceHolder.getOpenAiService() != null
                && (ProviderStatus.isApiKeyConfigured("openai.api.key")
                || GatewayConfig.hasOpenAiGatewayCredentials());
        boolean ollamaReady = serviceHolder.getOllamaService() != null;
        boolean deepseekReady = serviceHolder.getDeepseekService() != null
                && ProviderStatus.isApiKeyConfigured("deepseek.api.key");
        boolean googleReady = serviceHolder.getGoogleService() != null;
        boolean grokReady = serviceHolder.getGrokService() != null;
        boolean openRouterReady = serviceHolder.getOpenRouterService() != null;
        boolean metaMuseReady = serviceHolder.getMetaMuseService() != null
                && ProviderStatus.isApiKeyConfigured("meta.api.key");
        boolean bedrockReady = serviceHolder.getBedrockService() != null
                && (ProviderStatus.isBedrockConfigured()
                || "bedrock".equalsIgnoreCase(AiConfig.getProperty("jmeter.ai.service.type", "")));

        ExecutorService pool = Executors.newFixedThreadPool(9, r -> {
            Thread t = new Thread(r, "fw-model-discovery");
            t.setDaemon(true);
            return t;
        });
        List<DiscoveryTask> tasks = new ArrayList<>();
        try {
            if (anthropicReady) {
                tasks.add(submitDiscovery(pool, "Anthropic", PROVIDER_DISCOVERY_TIMEOUT_SECONDS, () ->
                        getAnthropicModelIds(serviceHolder.getClaudeService().getClient())));
            }
            if (openAiReady) {
                tasks.add(submitDiscovery(pool, "OpenAI", PROVIDER_DISCOVERY_TIMEOUT_SECONDS, () ->
                        prefixModels("openai:", getOpenAiModelIds(serviceHolder.getOpenAiService().getClient()))));
            }
            if (ollamaReady) {
                tasks.add(submitDiscovery(pool, "Ollama", OLLAMA_DISCOVERY_TIMEOUT_SECONDS, () -> {
                    List<io.github.ollama4j.models.response.Model> ollamaModels =
                            serviceHolder.getOllamaService().listModels();
                    if (ollamaModels == null) {
                        return List.of();
                    }
                    List<String> ids = new ArrayList<>(ollamaModels.size());
                    for (io.github.ollama4j.models.response.Model m : ollamaModels) {
                        ids.add("ollama:" + m.getName());
                    }
                    return ids;
                }));
            }
            if (deepseekReady) {
                tasks.add(submitDiscovery(pool, "DeepSeek", PROVIDER_DISCOVERY_TIMEOUT_SECONDS, () ->
                        prefixModels("deepseek:", getDeepSeekModelIds(serviceHolder.getDeepseekService()))));
            }
            if (googleReady) {
                tasks.add(submitDiscovery(pool, "Google", PROVIDER_DISCOVERY_TIMEOUT_SECONDS, () ->
                        prefixModels("google:", getGoogleModelIds(serviceHolder.getGoogleService()))));
            }
            if (grokReady) {
                tasks.add(submitDiscovery(pool, "Grok", PROVIDER_DISCOVERY_TIMEOUT_SECONDS, () ->
                        prefixModels("grok:", getGrokModelIds(serviceHolder.getGrokService()))));
            }
            if (openRouterReady) {
                tasks.add(submitDiscovery(pool, "OpenRouter", PROVIDER_DISCOVERY_TIMEOUT_SECONDS, () ->
                        prefixModels(OpenRouterAiService.MODEL_PREFIX,
                                serviceHolder.getOpenRouterService().listModels())));
            }
            if (metaMuseReady) {
                tasks.add(submitDiscovery(pool, "Meta Muse", PROVIDER_DISCOVERY_TIMEOUT_SECONDS, () ->
                        prefixModels("meta:", getMetaMuseModelIds(serviceHolder.getMetaMuseService()))));
            }
            if (bedrockReady) {
                tasks.add(submitDiscovery(pool, "Bedrock", PROVIDER_DISCOVERY_TIMEOUT_SECONDS, () ->
                        prefixModels("bedrock:", getBedrockModelIds(serviceHolder.getBedrockService()))));
            }

            for (DiscoveryTask task : tasks) {
                collectDiscovery(task, allModels);
            }
        } finally {
            pool.shutdownNow();
        }

        // Add subscription CLI models (no API call: the CLI owns its model list)
        try {
            if (serviceHolder.getCodexService() != null
                    && serviceHolder.getCodexService().getCodexProvider().isEnabled()
                    && serviceHolder.getCodexService().getCodexProvider().isInstalled()) {
                for (String modelId : serviceHolder.getCodexService().getCodexProvider().listModels()) {
                    allModels.add(CodexCliProvider.MODEL_PREFIX + modelId);
                }
                log.info("Added Codex CLI models to selector");
            }
        } catch (Exception e) {
            log.error("Error adding Codex CLI models: {}", e.getMessage(), e);
        }

        try {
            if (serviceHolder.getClaudeCodeService() != null
                    && serviceHolder.getClaudeCodeService().getClaudeCodeProvider().isEnabled()
                    && serviceHolder.getClaudeCodeService().getClaudeCodeProvider().isInstalled()) {
                for (String modelId : serviceHolder.getClaudeCodeService().getClaudeCodeProvider().listModels()) {
                    allModels.add(ClaudeCodeCliProvider.MODEL_PREFIX + modelId);
                }
                log.info("Added Claude Code CLI models to selector");
            }
        } catch (Exception e) {
            log.error("Error adding Claude Code CLI models: {}", e.getMessage(), e);
        }

        try {
            if (serviceHolder.getOpenCodeService() != null
                    && serviceHolder.getOpenCodeService().getOpenCodeProvider().isEnabled()
                    && serviceHolder.getOpenCodeService().getOpenCodeProvider().isInstalled()) {
                for (String modelId : serviceHolder.getOpenCodeService().getOpenCodeProvider().listModels()) {
                    allModels.add(OpenCodeCliProvider.MODEL_PREFIX + modelId);
                }
                log.info("Added OpenCode CLI models to selector");
            }
        } catch (Exception e) {
            log.error("Error adding OpenCode CLI models: {}", e.getMessage(), e);
        }

        if (Boolean.parseBoolean(AiConfig.getProperty("apple.enabled", "true"))) {
            AppleFoundationHelper.Status status = AppleFoundationHelper.status();
            if (status.isAvailable()) {
                allModels.add(AppleFoundationAiService.MODEL_ID);
                log.info("Added Apple on-device model to selector");
            } else {
                log.info("Apple on-device model is unavailable: {}", status.getReason());
            }
        }

        addConfiguredFallback(allModels, serviceHolder.getClaudeService() != null
                        && (ProviderStatus.isApiKeyConfigured("anthropic.api.key") || GatewayConfig.hasAnthropicGatewayCredentials()),
                "", () -> serviceHolder.getClaudeService().getCurrentModel());
        addConfiguredFallback(allModels, serviceHolder.getOpenAiService() != null
                        && (ProviderStatus.isApiKeyConfigured("openai.api.key") || GatewayConfig.hasOpenAiGatewayCredentials()),
                "openai:", () -> serviceHolder.getOpenAiService().getCurrentModel());
        addConfiguredFallback(allModels, serviceHolder.getDeepseekService() != null && ProviderStatus.isApiKeyConfigured("deepseek.api.key"),
                "deepseek:", () -> serviceHolder.getDeepseekService().getCurrentModel());
        addConfiguredFallback(allModels, serviceHolder.getGoogleService() != null && ProviderStatus.isApiKeyConfigured("google.api.key"),
                "google:", () -> serviceHolder.getGoogleService().getCurrentModel());
        addConfiguredFallback(allModels, serviceHolder.getGrokService() != null && ProviderStatus.isApiKeyConfigured("grok.api.key"),
                "grok:", () -> serviceHolder.getGrokService().getCurrentModel());
        addConfiguredFallback(allModels, serviceHolder.getOpenRouterService() != null && ProviderStatus.isApiKeyConfigured("openrouter.api.key"),
                OpenRouterAiService.MODEL_PREFIX, () -> serviceHolder.getOpenRouterService().getCurrentModel());
        addConfiguredFallback(allModels, serviceHolder.getMetaMuseService() != null && ProviderStatus.isApiKeyConfigured("meta.api.key"),
                "meta:", () -> serviceHolder.getMetaMuseService().getCurrentModel());
        addConfiguredFallback(allModels, serviceHolder.getBedrockService() != null && ProviderStatus.isBedrockConfigured(),
                "bedrock:", () -> serviceHolder.getBedrockService().getCurrentModel());
        addConfiguredFallback(allModels, serviceHolder.getOllamaService() != null
                        && "ollama".equalsIgnoreCase(AiConfig.getProperty("jmeter.ai.service.type", "")),
                "ollama:", () -> AiConfig.getProperty("ollama.default.model", "deepseek-r1:1.5b"));
        if (StarterAiService.isEnabled()) {
            allModels.add(StarterAiService.MODEL_ID);
        }
        return allModels;
    }

    static DiscoveryTask submitDiscovery(
            ExecutorService pool, String provider, long timeoutSeconds, Supplier<List<String>> loader) {
        CompletableFuture<List<String>> future = CompletableFuture.supplyAsync(() -> {
            try {
                List<String> result = loader.get();
                return result == null ? List.of() : result;
            } catch (Exception e) {
                log.error("Error loading {} models: {}", provider, e.getMessage(), e);
                return List.of();
            }
        }, pool);
        return new DiscoveryTask(provider, future.orTimeout(timeoutSeconds, TimeUnit.SECONDS), timeoutSeconds);
    }

    private static void collectDiscovery(DiscoveryTask task, List<String> allModels) {
        try {
            List<String> ids = task.future().get();
            allModels.addAll(ids);
            if (!ids.isEmpty()) {
                log.info("Added {} {} models to selector", ids.size(), task.provider());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof TimeoutException) {
                log.warn("Timed out loading {} models after {}s", task.provider(), task.timeoutSeconds());
            } else {
                log.error("Error collecting {} models", task.provider(), e.getCause());
            }
        }
    }

    private static List<String> prefixModels(String prefix, List<String> modelIds) {
        if (modelIds == null || modelIds.isEmpty()) {
            return List.of();
        }
        List<String> prefixed = new ArrayList<>(modelIds.size());
        for (String id : modelIds) {
            prefixed.add(prefix + id);
        }
        return prefixed;
    }

    private static void addConfiguredFallback(List<String> models, boolean configured, String prefix, Supplier<String> currentModel) {
        if (!configured || models.stream().anyMatch(model -> prefix.isEmpty() ? !model.contains(":") : model.startsWith(prefix))) return;
        String model = currentModel.get();
        if (model != null && !model.isBlank()) models.add(prefix + model);
    }

    public static String defaultChatModel(List<String> models, String preferred) {
        if (preferred != null && models.contains(preferred) && !StarterAiService.MODEL_ID.equals(preferred)) {
            return preferred;
        }
        return models.stream().filter(model -> !StarterAiService.MODEL_ID.equals(model)).findFirst()
                .orElse(models.contains(StarterAiService.MODEL_ID) ? StarterAiService.MODEL_ID : null);
    }

    private static List<String> getGoogleModelIds(GoogleAiService googleService) {
        return googleService.listModels();
    }

    private static List<String> getGrokModelIds(GrokAiService grokService) {
        if (grokService == null) {
            return new ArrayList<>();
        }
        return grokService.listModels();
    }

    private static List<String> getOpenRouterModelIds(OpenRouterAiService openRouterService) {
        return openRouterService == null ? new ArrayList<>() : openRouterService.listModels();
    }

    private static List<String> getMetaMuseModelIds(MetaMuseAiService metaMuseService) {
        if (metaMuseService == null) {
            return new ArrayList<>();
        }
        return metaMuseService.listModels();
    }

    private static List<String> getBedrockModelIds(BedrockAiService bedrockService) {
        if (bedrockService == null) {
            return new ArrayList<>();
        }
        return bedrockService.listModels();
    }

    /**
     * Get a combined list of model IDs from all active services.
     *
     * @param serviceHolder Container holding all AI services
     * @return List of model IDs
     */
    public static List<String> getModelIds(AiServiceHolder serviceHolder) {
        List<String> modelIds = new ArrayList<>();
        if (serviceHolder == null) {
            return modelIds;
        }

        try {
            // Get Anthropic models
            if (serviceHolder.getClaudeService() != null) {
                List<String> anthropicModels = getAnthropicModelIds(serviceHolder.getClaudeService().getClient());
                if (anthropicModels != null) {
                    modelIds.addAll(anthropicModels);
                }
            }

            // Get OpenAI models
            if (serviceHolder.getOpenAiService() != null) {
                List<String> openAiModels = getOpenAiModelIds(serviceHolder.getOpenAiService().getClient());
                if (openAiModels != null) {
                    modelIds.addAll(openAiModels);
                }
            }

            // Get Ollama models
            if (serviceHolder.getOllamaService() != null) {
                List<String> ollamaModels = getOllamaModelIds(serviceHolder.getOllamaService());
                if (ollamaModels != null) {
                    modelIds.addAll(ollamaModels);
                }
            }

            // Get DeepSeek models
            if (serviceHolder.getDeepseekService() != null) {
                List<String> deepseekModels = getDeepSeekModelIds(serviceHolder.getDeepseekService());
                if (deepseekModels != null) {
                    modelIds.addAll(deepseekModels);
                }
            }

            // Get Google models
            if (serviceHolder.getGoogleService() != null) {
                List<String> googleModels = getGoogleModelIds(serviceHolder.getGoogleService());
                if (googleModels != null) {
                    modelIds.addAll(googleModels);
                }
            }

            // Get Grok models
            if (serviceHolder.getGrokService() != null) {
                List<String> grokModels = getGrokModelIds(serviceHolder.getGrokService());
                if (grokModels != null) {
                    modelIds.addAll(grokModels);
                }
            }

            if (serviceHolder.getOpenRouterService() != null) {
                List<String> openRouterModels = getOpenRouterModelIds(serviceHolder.getOpenRouterService());
                if (openRouterModels != null) {
                    modelIds.addAll(openRouterModels);
                }
            }

            // Get Meta Muse models
            if (serviceHolder.getMetaMuseService() != null) {
                List<String> metaMuseModels = getMetaMuseModelIds(serviceHolder.getMetaMuseService());
                if (metaMuseModels != null) {
                    modelIds.addAll(metaMuseModels);
                }
            }

            // Get Bedrock models
            if (serviceHolder.getBedrockService() != null) {
                List<String> bedrockModels = getBedrockModelIds(serviceHolder.getBedrockService());
                if (bedrockModels != null) {
                    modelIds.addAll(bedrockModels);
                }
            }

            log.info("Combined {} models from Anthropic, OpenAI, Ollama, DeepSeek, Google, Grok, OpenRouter, Meta Muse, and Bedrock", modelIds.size());
            return modelIds;
        } catch (Exception e) {
            log.error("Error combining models: {}", e.getMessage(), e);
            return modelIds;
        }
    }

    private static List<String> getOllamaModelIds(OllamaAiService ollamaService) {
        try {
            List<io.github.ollama4j.models.response.Model> ollamaModels = ollamaService.listModels();
            log.info("Successfully retrieved {} models from Ollama API", ollamaModels.size());
            return ollamaModels.stream()
                    .map(io.github.ollama4j.models.response.Model::getName)
                    .collect(Collectors.toList());
        } catch (Exception e) {
            log.error("Error fetching models from Ollama API: {}", e.getMessage(), e);
            return null;
        }
    }

    /**
     * Get Anthropic models as ModelListPage
     *
     * @param client Anthropic client
     * @return ModelListPage containing Anthropic models
     */
    public static ModelListPage getAnthropicModels(AnthropicClient client) {
        try {
            log.info("Fetching available models from Anthropic API");
            if (client == null) {
                client = GatewayConfig.apply(AnthropicOkHttpClient.builder()
                        .apiKey(AiConfig.getProperty("anthropic.api.key", "YOUR_API_KEY")))
                        .build();
            }

            ModelListParams modelListParams = ModelListParams.builder().build();
            ModelListPage models = client.models().list(modelListParams);

            log.info("Successfully retrieved {} models from Anthropic API", models.data().size());
            for (ModelInfo model : models.data()) {
                log.debug("Available Anthropic model: {}", model.id());
            }
            return models;
        } catch (Exception e) {
            log.error("Error fetching models from Anthropic API: {}", e.getMessage(), e);
            return null;
        }
    }

    /**
     * Get Anthropic model IDs as a List of Strings
     *
     * @param client Anthropic client
     * @return List of model IDs
     */
    public static List<String> getAnthropicModelIds(AnthropicClient client) {
        List<String> configuredModels = GatewayConfig.anthropicConfiguredModels();
        if (!configuredModels.isEmpty()) {
            return configuredModels;
        }

        ModelListPage models = getAnthropicModels(client);
        if (models != null && models.data() != null) {
            return models.data().stream()
                    .map(ModelInfo::id)
                    .collect(Collectors.toList());
        }
        return new ArrayList<>();
    }

    /**
     * Get OpenAI models as ModelListPage
     *
     * @param client OpenAI client
     * @return OpenAI ModelListPage
     */
    public static com.openai.models.models.ModelListPage getOpenAiModels(OpenAIClient client) {
        try {
            log.info("Fetching available models from OpenAI API");
            if (client == null) {
                client = GatewayConfig.apply(OpenAIOkHttpClient.builder(),
                        AiConfig.getProperty("openai.api.key", "YOUR_API_KEY"))
                        .build();
            }

            com.openai.models.models.ModelListPage models = client.models().list();

            log.info("Successfully retrieved {} models from OpenAI API", models.data().size());
            for (Model model : models.data()) {
                log.debug("Available OpenAI model: {}", model.id());
            }
            return models;
        } catch (Exception e) {
            log.error("Error fetching models from OpenAI API: {}", e.getMessage(), e);
            return null;
        }
    }

    /**
     * Get OpenAI model IDs as a List of Strings
     *
     * @param client OpenAI client
     * @return List of model IDs
     */
    public static List<String> getOpenAiModelIds(OpenAIClient client) {
        List<String> configuredModels = GatewayConfig.openAiConfiguredModels();
        if (!configuredModels.isEmpty()) {
            return configuredModels;
        }

        com.openai.models.models.ModelListPage models = getOpenAiModels(client);
        if (models != null && models.data() != null) {
            boolean gateway = GatewayConfig.isOpenAiGateway();
            return models.data().stream()
                    .filter(model -> isOpenAiModelIncluded(model.id(), gateway))
                    .map(Model::id)
                    .collect(Collectors.toList());
        }
        return new ArrayList<>();
    }

    private static final List<String> NON_CHAT_MODEL_MARKERS = List.of(
            "audio", "tts", "whisper", "davinci", "search", "transcribe", "realtime", "instruct",
            "embedding", "moderation", "image", "dall-e", "sora");

    /** Official OpenAI models that only work on {@code /v1/responses}, not chat completions. */
    private static final Pattern RESPONSES_ONLY_MODEL = Pattern.compile(
            "codex|deep-research|computer-use|^gpt-live|-pro(-|$)");

    private static final Pattern OPENAI_CHAT_FAMILY = Pattern.compile("^(gpt-|o\\d|chat-latest$)");

    static boolean isOpenAiModelIncluded(String modelId, boolean gateway) {
        if (modelId == null || modelId.isBlank()) {
            return false;
        }
        String id = modelId.toLowerCase(Locale.ROOT);
        if (NON_CHAT_MODEL_MARKERS.stream().anyMatch(id::contains)) {
            return false;
        }
        return gateway
                || (OPENAI_CHAT_FAMILY.matcher(id).find() && !RESPONSES_ONLY_MODEL.matcher(id).find());
    }

    private static List<String> getDeepSeekModelIds(DeepseekAiService deepseekService) {
        try {
            if (deepseekService.isAnthropicFormat()) {
                com.anthropic.models.models.ModelListPage models = deepseekService.getAnthropicClient().models().list(
                        com.anthropic.models.models.ModelListParams.builder().build());
                if (models != null && models.data() != null) {
                    List<String> modelIds = new ArrayList<>();
                    for (com.anthropic.models.models.ModelInfo model : models.data()) {
                        modelIds.add(model.id());
                        log.debug("Available DeepSeek model (Anthropic format): {}", model.id());
                    }
                    log.info("Successfully retrieved {} models from DeepSeek API (Anthropic format)", modelIds.size());
                    return modelIds;
                }
            } else {
                com.openai.models.models.ModelListPage models = deepseekService.getClient().models().list();
                if (models != null && models.data() != null) {
                    List<String> modelIds = new ArrayList<>();
                    for (com.openai.models.models.Model model : models.data()) {
                        modelIds.add(model.id());
                        log.debug("Available DeepSeek model (OpenAI format): {}", model.id());
                    }
                    log.info("Successfully retrieved {} models from DeepSeek API (OpenAI format)", modelIds.size());
                    return modelIds;
                }
            }
        } catch (Exception e) {
            log.error("Error fetching models from DeepSeek API: {}", e.getMessage(), e);
        }
        return new ArrayList<>();
    }


}
