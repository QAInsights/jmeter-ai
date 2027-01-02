package org.qainsights.jmeter.ai.service;

import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.Constants;
import org.qainsights.jmeter.ai.utils.Lazy;
import org.qainsights.jmeter.ai.utils.ModelUtils;
import org.qainsights.jmeter.ai.utils.ProviderErrors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.auth.token.credentials.SdkTokenProvider;
import software.amazon.awssdk.auth.token.credentials.StaticTokenProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.http.nio.netty.NettyNioAsyncHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.bedrock.BedrockClient;
import software.amazon.awssdk.services.bedrock.auth.scheme.BedrockAuthSchemeProvider;
import software.amazon.awssdk.services.bedrock.model.FoundationModelSummary;
import software.amazon.awssdk.services.bedrock.model.InferenceProfileModel;
import software.amazon.awssdk.services.bedrock.model.InferenceProfileSummary;
import software.amazon.awssdk.services.bedrock.model.ListFoundationModelsResponse;
import software.amazon.awssdk.services.bedrock.model.ListInferenceProfilesResponse;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeAsyncClient;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.auth.scheme.BedrockRuntimeAuthSchemeProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * AI service implementation for AWS Bedrock.
 * <p>
 * Uses the Bedrock Runtime {@code Converse} / {@code ConverseStream} APIs, which
 * provide a unified request/response schema across supported model providers
 * (Anthropic, Meta, Mistral, etc.) so no model-family-specific payload
 * formatting is required.
 *
 * @see <a href="https://docs.aws.amazon.com/bedrock/latest/userguide/conversation-inference.html">Bedrock Converse API</a>
 */
public class BedrockAiService implements AiService {

    private static final Logger log = LoggerFactory.getLogger(BedrockAiService.class);
    public static final String DEFAULT_MODEL = "global.anthropic.claude-sonnet-4-6";
    public static final String MISSING_CREDENTIALS = "AWS Bedrock credentials could not be loaded. "
            + "Set bedrock.api.key or configure AWS credentials; for SSO, run aws sso login for your profile.";

    private final Lazy<Clients> clients;
    private org.qainsights.jmeter.ai.service.usage.UsageStats usageStats;
    private final int maxHistorySize;
    private final String systemPrompt;
    private String model;
    private final float temperature;
    private final long maxTokens;
    private org.qainsights.jmeter.ai.service.reasoning.ReasoningSettings reasoningSettings;
    private String lastReasoning;
    private final List<String> modelProviders;

    public BedrockAiService() {
        String apiKey = AiConfig.getProperty("bedrock.api.key", "");
        String accessKey = AiConfig.getProperty("bedrock.aws.access.key", "");
        String secretKey = AiConfig.getProperty("bedrock.aws.secret.key", "");
        String regionStr = AiConfig.getProperty("bedrock.aws.region", "us-east-1");
        Region region = Region.of(regionStr);

        this.model = AiConfig.getProperty("bedrock.default.model", DEFAULT_MODEL);
        this.temperature = ModelUtils.parseTemperature(
                AiConfig.getProperty("bedrock.temperature", "0.5"));
        this.maxHistorySize = Integer.parseInt(
                AiConfig.getProperty("bedrock.max.history.size", "10"));
        this.maxTokens = Long.parseLong(
                AiConfig.getProperty("bedrock.max.tokens", "4096"));

        String configuredPrompt = AiConfig.getProperty("bedrock.system.prompt", "");
        this.systemPrompt = (configuredPrompt != null && !configuredPrompt.isEmpty())
                ? configuredPrompt : Constants.DEFAULT_JMETER_SYSTEM_PROMPT;

        String providersStr = AiConfig.getProperty("bedrock.model.providers", "Anthropic");
        this.modelProviders = new ArrayList<>();
        for (String p : providersStr.split(",")) {
            String trimmed = p.trim();
            if (!trimmed.isEmpty()) {
                this.modelProviders.add(trimmed);
            }
        }
        log.info("Bedrock model providers filter: {}", this.modelProviders);

        String bearerToken = bearerToken(apiKey);
        this.clients = new Lazy<>(() -> connect(region, bearerToken, accessKey, secretKey));

        log.info("Initialized Bedrock service with region: {}, model: {}, temperature: {}",
                regionStr, this.model, this.temperature);
    }

    /** The AWS SDK clients. {@code credentials} is null where there is nothing to check before listing models. */
    private record Clients(BedrockRuntimeClient runtime, BedrockRuntimeAsyncClient async, BedrockClient models,
                           AwsCredentialsProvider credentials, BedrockConverseClient converse) {
    }

    /** The saved API key, or else the one AWS tools read from the environment or a system property. */
    private static String bearerToken(String apiKey) {
        if (ProviderStatus.isUsableSecret(apiKey)) {
            return apiKey;
        }
        String environment = System.getenv("AWS_BEARER_TOKEN_BEDROCK");
        return ProviderStatus.isUsableSecret(environment) ? environment : System.getProperty("aws.bearerTokenBedrock");
    }

    private static Clients connect(Region region, String bearerToken, String accessKey, String secretKey) {
        BedrockRuntimeClient syncClient;
        BedrockRuntimeAsyncClient streamClient;
        BedrockClient listClient;
        AwsCredentialsProvider discoveryCredentials;

        if (ProviderStatus.isUsableSecret(bearerToken)) {
            log.info("Using Bedrock API key (bearer token) authentication");
            String token = bearerToken.trim();
            SdkTokenProvider tokens = StaticTokenProvider.create(() -> token);
            List<String> authPreference = List.of("httpBearerAuth");
            var runtimeAuth = BedrockRuntimeAuthSchemeProvider.defaultProvider(authPreference);
            discoveryCredentials = null;
            syncClient = BedrockRuntimeClient.builder()
                    .tokenProvider(tokens)
                    .authSchemeProvider(runtimeAuth)
                    .region(region)
                    .httpClient(UrlConnectionHttpClient.builder().build())
                    .build();
            streamClient = BedrockRuntimeAsyncClient.builder()
                    .tokenProvider(tokens)
                    .authSchemeProvider(runtimeAuth)
                    .region(region)
                    .httpClient(NettyNioAsyncHttpClient.builder().build())
                    .build();
            listClient = BedrockClient.builder()
                    .tokenProvider(tokens)
                    .authSchemeProvider(BedrockAuthSchemeProvider.defaultProvider(authPreference))
                    .region(region)
                    .httpClient(UrlConnectionHttpClient.builder().build())
                    .build();
        } else if (ProviderStatus.isUsableSecret(accessKey) && ProviderStatus.isUsableSecret(secretKey)) {
            log.info("Using Bedrock IAM access key authentication");
            StaticCredentialsProvider creds = StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(accessKey.trim(), secretKey.trim()));
            discoveryCredentials = creds;
            syncClient = BedrockRuntimeClient.builder()
                    .credentialsProvider(creds).region(region)
                    .httpClient(UrlConnectionHttpClient.builder().build())
                    .build();
            streamClient = BedrockRuntimeAsyncClient.builder()
                    .credentialsProvider(creds).region(region)
                    .httpClient(NettyNioAsyncHttpClient.builder().build())
                    .build();
            listClient = BedrockClient.builder()
                    .credentialsProvider(creds).region(region)
                    .httpClient(UrlConnectionHttpClient.builder().build())
                    .build();
        } else {
            log.info("Bedrock credentials not explicitly set, using default credential chain");
            DefaultCredentialsProvider defaultCreds = DefaultCredentialsProvider.create();
            discoveryCredentials = defaultCreds;
            syncClient = BedrockRuntimeClient.builder()
                    .credentialsProvider(defaultCreds).region(region)
                    .httpClient(UrlConnectionHttpClient.builder().build())
                    .build();
            streamClient = BedrockRuntimeAsyncClient.builder()
                    .credentialsProvider(defaultCreds).region(region)
                    .httpClient(NettyNioAsyncHttpClient.builder().build())
                    .build();
            listClient = BedrockClient.builder()
                    .credentialsProvider(defaultCreds).region(region)
                    .httpClient(UrlConnectionHttpClient.builder().build())
                    .build();
        }

        return new Clients(syncClient, streamClient, listClient, discoveryCredentials,
                new BedrockConverseClient(syncClient, streamClient));
    }

    private BedrockConverseClient converse() {
        BedrockConverseClient converse = clients.get().converse();
        converse.setUsageStats(usageStats);
        return converse;
    }

    /** Package-private constructor for testing. */
    BedrockAiService(BedrockRuntimeClient runtimeClient,
                     BedrockRuntimeAsyncClient asyncClient,
                     BedrockClient bedrockClient,
                     String model, float temperature, int maxHistorySize,
                     long maxTokens, String systemPrompt) {
        this(runtimeClient, asyncClient, bedrockClient, model, temperature,
                maxHistorySize, maxTokens, systemPrompt,
                List.of("Anthropic"));
    }

    /** Package-private constructor for testing. */
    BedrockAiService(BedrockRuntimeClient runtimeClient,
                     BedrockRuntimeAsyncClient asyncClient,
                     BedrockClient bedrockClient,
                     String model, float temperature, int maxHistorySize,
                     long maxTokens, String systemPrompt,
                     List<String> modelProviders) {
        this.clients = new Lazy<>(() -> new Clients(runtimeClient, asyncClient, bedrockClient, null,
                new BedrockConverseClient(runtimeClient, asyncClient)));
        this.model = model;
        this.temperature = temperature;
        this.maxHistorySize = maxHistorySize;
        this.maxTokens = maxTokens;
        this.systemPrompt = systemPrompt;
        this.modelProviders = modelProviders;
    }

    public void setModel(String modelId) {
        this.model = modelId;
        log.info("Bedrock model set to: {}", modelId);
    }

    public String getCurrentModel() {
        return model;
    }

    @Override
    public String getName() {
        return "AWS Bedrock";
    }

    @Override
    public String generateResponse(List<String> conversation) {
        return generateResponse(conversation, this.model);
    }

    @Override
    public void setReasoningSettings(
            org.qainsights.jmeter.ai.service.reasoning.ReasoningSettings settings) {
        this.reasoningSettings = settings;
    }

    /** Receives the session usage accumulator (context-stats label). */
    @Override
    public void setUsageStats(org.qainsights.jmeter.ai.service.usage.UsageStats stats) {
        // Usage lives on the Converse/ConverseStream responses, which are owned
        // by the converse client - delegate so it can record at the source.
        this.usageStats = stats;
    }

    @Override
    public String consumeLastReasoning() {
        String reasoning = lastReasoning;
        lastReasoning = null;
        return reasoning;
    }

    @Override
    public String generateResponse(List<String> conversation, String modelId) {
        try {
            if (clients.get().runtime() == null) {
                return "Error: " + MISSING_CREDENTIALS;
            }
            String modelToUse = (modelId != null && !modelId.isEmpty()) ? modelId : this.model;
            log.debug("Bedrock Converse request for model: {}", modelToUse);
            long thinkingBudget = org.qainsights.jmeter.ai.service.reasoning
                    .BedrockThinking.budgetFor(reasoningSettings, modelToUse);
            software.amazon.awssdk.core.document.Document thinkingFields =
                    org.qainsights.jmeter.ai.service.reasoning.BedrockThinking
                            .additionalFieldsFor(reasoningSettings, modelToUse);
            if (thinkingFields != null) {
                log.info("Reasoning fields applied for Bedrock model {}: {}", modelToUse, thinkingFields);
            }
            BedrockConverseClient.ConverseResult result = converse().generateResponseDetailed(
                    buildLimitedHistory(conversation), modelToUse,
                    systemPrompt, temperature, maxTokens, thinkingBudget, thinkingFields,
                    org.qainsights.jmeter.ai.service.reasoning.BedrockThinking
                            .dropsTemperature(reasoningSettings, modelToUse));
            lastReasoning = result.reasoning;
            return result.text;
        } catch (Exception e) {
            log.error("Error generating response from Bedrock", e);
            if (ProviderErrors.isBedrockCredentialFailure(e)) {
                return ProviderErrors.describe(e);
            }
            return "Error: " + e.getMessage();
        }
    }

    @Override
    public Runnable generateStreamResponse(List<String> conversation, String modelId,
                                           Consumer<String> tokenConsumer,
                                           Runnable onComplete,
                                           Consumer<Exception> onError) {
        return generateStreamResponse(conversation, modelId, tokenConsumer,
                reasoning -> {}, onComplete, onError);
    }

    @Override
    public Runnable generateStreamResponse(List<String> conversation, String modelId,
                                           Consumer<String> tokenConsumer,
                                           Consumer<String> reasoningConsumer,
                                           Runnable onComplete,
                                           Consumer<Exception> onError) {
        BedrockConverseClient converse;
        try {
            if (clients.get().async() == null) {
                throw new ProviderCredentialsException(MISSING_CREDENTIALS);
            }
            converse = converse();
        } catch (RuntimeException e) {
            log.warn("Could not start the Bedrock client", e);
            javax.swing.SwingUtilities.invokeLater(() -> onError.accept(e));
            return () -> {};
        }
        String modelToUse = (modelId != null && !modelId.isEmpty()) ? modelId : this.model;
        long thinkingBudget = org.qainsights.jmeter.ai.service.reasoning
                .BedrockThinking.budgetFor(reasoningSettings, modelToUse);
        software.amazon.awssdk.core.document.Document thinkingFields =
                org.qainsights.jmeter.ai.service.reasoning.BedrockThinking
                        .additionalFieldsFor(reasoningSettings, modelToUse);
        if (thinkingFields != null) {
            log.info("Reasoning fields applied for Bedrock model {}: {}", modelToUse, thinkingFields);
        }
        return converse.generateStreamResponse(
                buildLimitedHistory(conversation), modelToUse,
                systemPrompt, temperature, maxTokens,
                tokenConsumer, reasoningConsumer, onComplete, onError, thinkingBudget,
                thinkingFields,
                org.qainsights.jmeter.ai.service.reasoning.BedrockThinking
                        .dropsTemperature(reasoningSettings, modelToUse));
    }

    /**
     * Lists all available foundation models from Bedrock,
     * filtered to on-demand inference and TEXT output modality.
     */
    public List<String> listModels() {
        List<String> models = new ArrayList<>();
        AwsCredentialsProvider credentials;
        try {
            if (clients.get().models() == null) {
                return List.of();
            }
            credentials = clients.get().credentials();
        } catch (RuntimeException e) {
            log.warn("Skipping Bedrock model discovery: {}", e.getMessage());
            return List.of();
        }
        if (credentials != null) {
            try {
                credentials.resolveCredentials();
            } catch (RuntimeException e) {
                log.warn("Skipping Bedrock model discovery: {}", MISSING_CREDENTIALS);
                return List.of();
            }
        }
        try {
            ListFoundationModelsResponse response = clients.get().models().listFoundationModels(r -> r
                    .byInferenceType("ON_DEMAND")
                    .byOutputModality("TEXT"));

            for (FoundationModelSummary summary : response.modelSummaries()) {
                String providerName = summary.providerName();
                if (modelProviders.isEmpty() || modelProviders.stream()
                        .anyMatch(p -> p.equalsIgnoreCase(providerName))) {
                    models.add(summary.modelId());
                    log.debug("Added Bedrock model: {} (provider: {})",
                            summary.modelId(), providerName);
                } else {
                    log.debug("Skipping Bedrock model {} (provider: {} not in filter)",
                            summary.modelId(), providerName);
                }
            }
            models.addAll(listInferenceProfiles());
            log.info("Retrieved {} Bedrock models and inference profiles", models.size());
        } catch (Exception e) {
            if (ProviderErrors.isBedrockCredentialFailure(e)) {
                log.warn("Skipping Bedrock model discovery: {}", MISSING_CREDENTIALS);
                return List.of();
            }
            log.warn("Could not list Bedrock models (check IAM permissions for bedrock:ListFoundationModels): {}", e.getMessage());
        }
        if (models.isEmpty()) {
            log.info("No Bedrock models listed, falling back to default model: {}", this.model);
            models.add(this.model);
        }
        return models;
    }

    private List<String> listInferenceProfiles() {
        List<String> profiles = new ArrayList<>();
        String nextToken = null;
        do {
            final String pageToken = nextToken;
            ListInferenceProfilesResponse response = pageToken == null
                    ? clients.get().models().listInferenceProfiles(r -> r.typeEquals("SYSTEM_DEFINED"))
                    : clients.get().models().listInferenceProfiles(r -> r
                            .typeEquals("SYSTEM_DEFINED").nextToken(pageToken));
            for (InferenceProfileSummary summary : response.inferenceProfileSummaries()) {
                String profileId = summary.inferenceProfileId();
                if ("ACTIVE".equals(summary.statusAsString())
                        && matchesConfiguredProvider(profileId)
                        && isTextInferenceProfile(summary)
                        && isInferenceProfileAvailable(summary)) {
                    profiles.add(profileId);
                    log.debug("Added Bedrock inference profile: {}", profileId);
                }
            }
            nextToken = response.nextToken();
        } while (nextToken != null && !nextToken.isEmpty());
        return profiles;
    }

    private boolean isInferenceProfileAvailable(InferenceProfileSummary summary) {
        if (!summary.hasModels()) {
            log.debug("Skipping inference profile without foundation model sources: {}",
                    summary.inferenceProfileId());
            return false;
        }
        InferenceProfileModel source = summary.models().get(0);
        String modelArn = source.modelArn();
        String modelId = modelArn.substring(modelArn.lastIndexOf('/') + 1);
        try {
            var availability = clients.get().models().getFoundationModelAvailability(r -> r.modelId(modelId));
            boolean available = "AVAILABLE".equals(availability.agreementAvailability().statusAsString())
                    && "AUTHORIZED".equals(availability.authorizationStatusAsString())
                    && "AVAILABLE".equals(availability.entitlementAvailabilityAsString())
                    && "AVAILABLE".equals(availability.regionAvailabilityAsString());
            if (!available) {
                log.debug("Skipping unavailable Bedrock inference profile: {} ({})",
                        summary.inferenceProfileId(), modelId);
            }
            return available;
        } catch (Exception e) {
            if (ProviderErrors.isBedrockCredentialFailure(e)) {
                throw e;
            }
            log.debug("Could not verify Bedrock inference profile availability: {}",
                    summary.inferenceProfileId(), e);
            return false;
        }
    }

    private boolean matchesConfiguredProvider(String modelId) {
        String normalizedId = modelId == null ? "" : modelId.toLowerCase();
        return modelProviders.isEmpty() || modelProviders.stream()
                .map(String::toLowerCase)
                .anyMatch(normalizedId::contains);
    }

    private static boolean isTextInferenceProfile(InferenceProfileSummary summary) {
        String value = (summary.inferenceProfileId() + " "
                + summary.inferenceProfileName()).toLowerCase();
        return !value.matches(".*(embed|image|stable|rerank|search|control|erase|inpaint|background|recolor|style|outpaint).*" );
    }

    private List<String> buildLimitedHistory(List<String> conversation) {
        if (conversation == null || conversation.isEmpty()) {
            return new ArrayList<>();
        }
        List<String> clean = new ArrayList<>();
        for (String msg : HistoryWindow.maskFailedReplies(conversation)) {
            if (msg != null) {
                clean.add(msg);
            }
        }
        if (clean.size() > maxHistorySize) {
            return HistoryWindow.lastTurns(clean, maxHistorySize);
        }
        return clean;
    }
}
