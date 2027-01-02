package org.qainsights.jmeter.ai.service;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.http.StreamResponse;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.RawMessageStreamEvent;
import com.anthropic.models.messages.TextDelta;
import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import com.openai.models.chat.completions.ChatCompletionStreamOptions;
import org.qainsights.jmeter.ai.service.reasoning.DeepSeekReasoning;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.Constants;
import org.qainsights.jmeter.ai.utils.Lazy;
import org.qainsights.jmeter.ai.utils.ModelUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class DeepseekAiService implements AiService {

    private static final Logger log = LoggerFactory.getLogger(DeepseekAiService.class);

    private final Lazy<OpenAIClient> openAiClient;
    private final Lazy<AnthropicClient> anthropicClient;
    private final boolean isAnthropicFormat;
    private final String baseUrl;
    private final int maxHistorySize;
    private final String systemPrompt;
    private String model;
    private float temperature;
    private long maxTokens;
    private String lastReasoning;
    private org.qainsights.jmeter.ai.service.usage.UsageStats usageStats;
    private final java.util.concurrent.atomic.AtomicBoolean extraFieldsLogged =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    public DeepseekAiService() {
        String apiKey = AiConfig.getProperty("deepseek.api.key", "");
        this.baseUrl = AiConfig.getProperty("deepseek.base.url", "https://api.deepseek.com");
        String format = AiConfig.getProperty("deepseek.api.format", "openai");
        this.isAnthropicFormat = "anthropic".equalsIgnoreCase(format);

        if (isAnthropicFormat) {
            this.anthropicClient = new Lazy<>(() -> AnthropicOkHttpClient.builder()
                    .apiKey(apiKey)
                    .baseUrl(baseUrl)
                    .build());
            this.openAiClient = new Lazy<>(() -> null);
        } else {
            this.openAiClient = new Lazy<>(() -> OpenAIOkHttpClient.builder()
                    .apiKey(apiKey)
                    .baseUrl(baseUrl)
                    .build());
            this.anthropicClient = new Lazy<>(() -> null);
        }

        this.model = AiConfig.getProperty("deepseek.default.model", "deepseek-chat");
        this.temperature = parseTemperature(AiConfig.getProperty("deepseek.temperature", "0.7"));
        this.maxHistorySize = Integer.parseInt(AiConfig.getProperty("deepseek.max.history.size", "10"));
        this.maxTokens = Long.parseLong(AiConfig.getProperty("deepseek.max.tokens", "4096"));

        String configuredPrompt = AiConfig.getProperty("deepseek.system.prompt", "");
        this.systemPrompt = (configuredPrompt != null && !configuredPrompt.isEmpty())
                ? configuredPrompt : Constants.DEFAULT_JMETER_SYSTEM_PROMPT;

        log.info("Initialized DeepSeek service with format: {}, baseUrl: {}, model: {}, temperature: {}",
                format, this.baseUrl, this.model, this.temperature);
    }

    DeepseekAiService(OpenAIClient openAiClient, AnthropicClient anthropicClient,
                      boolean isAnthropicFormat, String baseUrl, String model, float temperature,
                      int maxHistorySize, long maxTokens, String systemPrompt) {
        this.openAiClient = new Lazy<>(() -> openAiClient);
        this.anthropicClient = new Lazy<>(() -> anthropicClient);
        this.isAnthropicFormat = isAnthropicFormat;
        this.baseUrl = baseUrl;
        this.model = model;
        this.temperature = temperature;
        this.maxHistorySize = maxHistorySize;
        this.maxTokens = maxTokens;
        this.systemPrompt = systemPrompt;
    }

    private static float parseTemperature(String value) {
        return ModelUtils.parseTemperature(value);
    }

    public boolean isAnthropicFormat() {
        return isAnthropicFormat;
    }

    public OpenAIClient getClient() {
        return openAiClient.get();
    }

    public AnthropicClient getAnthropicClient() {
        return anthropicClient.get();
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setModel(String modelId) {
        this.model = modelId;
        log.info("DeepSeek model set to: {}", modelId);
    }

    public String getCurrentModel() {
        return model;
    }

    @Override
    public String consumeLastReasoning() {
        String reasoning = lastReasoning;
        lastReasoning = null;
        return reasoning;
    }

    /** Receives the session usage accumulator (context-stats label). */
    @Override
    public void setUsageStats(org.qainsights.jmeter.ai.service.usage.UsageStats stats) {
        this.usageStats = stats;
    }

    @Override
    public String getName() {
        return "DeepSeek";
    }

    @Override
    public String generateResponse(List<String> conversation) {
        return generateResponse(conversation, this.model);
    }

    @Override
    public String generateResponse(List<String> conversation, String model) {
        if (isAnthropicFormat) {
            return generateAnthropicResponse(conversation, model);
        } else {
            return generateOpenAiResponse(conversation, model);
        }
    }

    private String generateOpenAiResponse(List<String> conversation, String model) {
        if (openAiClient.get() == null) {
            return "Error: OpenAI client not initialized";
        }
        try {
            String modelToUse = (model != null && !model.isEmpty()) ? model : this.model;

            ChatCompletionCreateParams.Builder paramsBuilder = ChatCompletionCreateParams.builder()
                    .maxCompletionTokens(maxTokens)
                    .model(modelToUse)
                    .temperature((double) temperature);

            paramsBuilder.addSystemMessage(systemPrompt);

            List<String> limitedHistory = buildLimitedHistory(conversation);
            List<String> cleanHistory = filterErrorMessages(limitedHistory);

            if (cleanHistory.isEmpty()) {
                paramsBuilder.addUserMessage("Hello, how can you help me with JMeter?");
            } else {
                for (int i = 0; i < cleanHistory.size(); i++) {
                    String msg = cleanHistory.get(i);
                    if (msg == null || msg.isEmpty()) {
                        continue;
                    }
                    if (i % 2 == 0) {
                        paramsBuilder.addUserMessage(msg);
                    } else {
                        paramsBuilder.addAssistantMessage(msg);
                    }
                }
            }

            ChatCompletionCreateParams params = paramsBuilder.build();
            ChatCompletion chatCompletion = openAiClient.get().chat().completions().create(params);

            if (usageStats != null) {
                chatCompletion.usage().ifPresent(usage ->
                        usageStats.record("deepseek:" + modelToUse, usage.promptTokens(), usage.completionTokens()));
            }

            ChatCompletion.Choice choice = chatCompletion.choices().get(0);
            lastReasoning = DeepSeekReasoning.reasoningContent(
                    choice.message()._additionalProperties());
            return choice.message().content().orElse("No content available");

        } catch (Exception e) {
            log.error("Error generating response from DeepSeek (OpenAI format)", e);
            return "Error: " + e.getMessage();
        }
    }

    private String generateAnthropicResponse(List<String> conversation, String model) {
        if (anthropicClient.get() == null) {
            return "Error: Anthropic client not initialized";
        }
        try {
            String modelToUse = (model != null && !model.isEmpty()) ? model : this.model;

            MessageCreateParams.Builder paramsBuilder = MessageCreateParams.builder()
                    .maxTokens(maxTokens)
                    .model(modelToUse)
                    .temperature(temperature);

            paramsBuilder.system(systemPrompt);

            List<String> limitedHistory = buildLimitedHistory(conversation);
            List<String> cleanHistory = filterErrorMessages(limitedHistory);

            if (cleanHistory.isEmpty()) {
                paramsBuilder.addUserMessage("Hello, how can you help me with JMeter?");
            } else {
                for (int i = 0; i < cleanHistory.size(); i++) {
                    String msg = cleanHistory.get(i);
                    if (msg == null || msg.isEmpty()) {
                        continue;
                    }
                    if (i % 2 == 0) {
                        paramsBuilder.addUserMessage(msg);
                    } else {
                        paramsBuilder.addAssistantMessage(msg);
                    }
                }
            }

            MessageCreateParams params = paramsBuilder.build();
            Message message = anthropicClient.get().messages().create(params);

            if (usageStats != null) {
                usageStats.record("deepseek:" + modelToUse,
                        message.usage().inputTokens(), message.usage().outputTokens());
            }

            StringBuilder sb = new StringBuilder();
            for (com.anthropic.models.messages.ContentBlock block : message.content()) {
                if (block.text().isPresent()) {
                    sb.append(block.text().get());
                }
            }
            return sb.toString();

        } catch (Exception e) {
            log.error("Error generating response from DeepSeek (Anthropic format)", e);
            return "Error: " + e.getMessage();
        }
    }

    @Override
    public Runnable generateStreamResponse(List<String> conversation, String model, Consumer<String> tokenConsumer, Runnable onComplete, Consumer<Exception> onError) {
        return generateStreamResponse(conversation, model, tokenConsumer, reasoning -> {}, onComplete, onError);
    }

    @Override
    public Runnable generateStreamResponse(List<String> conversation, String model, Consumer<String> tokenConsumer, Consumer<String> reasoningConsumer, Runnable onComplete, Consumer<Exception> onError) {
        if (isAnthropicFormat) {
            return generateAnthropicStreamResponse(conversation, model, tokenConsumer, onComplete, onError);
        } else {
            return generateOpenAiStreamResponse(conversation, model, tokenConsumer, reasoningConsumer, onComplete, onError);
        }
    }

    private Runnable generateOpenAiStreamResponse(List<String> conversation, String model, Consumer<String> tokenConsumer, Consumer<String> reasoningConsumer, Runnable onComplete, Consumer<Exception> onError) {
        if (openAiClient.get() == null) {
            return () -> {
            };
        }
        String modelToUse = (model != null && !model.isEmpty()) ? model : this.model;

        ChatCompletionCreateParams.Builder paramsBuilder = ChatCompletionCreateParams.builder()
                .maxCompletionTokens(maxTokens)
                .model(modelToUse)
                .temperature((double) temperature)
                .streamOptions(ChatCompletionStreamOptions.builder()
                        .includeUsage(true)
                        .build());

        paramsBuilder.addSystemMessage(systemPrompt);

        List<String> limitedHistory = buildLimitedHistory(conversation);
        List<String> cleanHistory = filterErrorMessages(limitedHistory);

        if (cleanHistory.isEmpty()) {
            paramsBuilder.addUserMessage("Hello, how can you help me with JMeter?");
        } else {
            for (int i = 0; i < cleanHistory.size(); i++) {
                String msg = cleanHistory.get(i);
                if (msg == null || msg.isEmpty()) {
                    continue;
                }
                if (i % 2 == 0) {
                    paramsBuilder.addUserMessage(msg);
                } else {
                    paramsBuilder.addAssistantMessage(msg);
                }
            }
        }

        ChatCompletionCreateParams params = paramsBuilder.build();

        Thread streamThread = new Thread(() -> {
            try {
                java.util.concurrent.atomic.AtomicReference<com.openai.models.completions.CompletionUsage>
                        streamUsage = new java.util.concurrent.atomic.AtomicReference<>();
                try (com.openai.core.http.StreamResponse<ChatCompletionChunk> stream = openAiClient.get().chat().completions().createStreaming(params)) {
                    stream.stream()
                            .forEach(chunk -> {
                                chunk.usage().ifPresent(streamUsage::set);
                                chunk.choices().forEach(choice -> {
                                    java.util.Map<String, com.openai.core.JsonValue> extraFields =
                                            choice.delta()._additionalProperties();
                                    if (!extraFields.isEmpty() && extraFieldsLogged.compareAndSet(false, true)) {
                                        log.info("DeepSeek stream extra fields: {}", extraFields.keySet());
                                    }
                                    String reasoning = DeepSeekReasoning.reasoningContent(extraFields);
                                    if (reasoning != null && !reasoning.isEmpty()) {
                                        javax.swing.SwingUtilities.invokeLater(
                                                () -> reasoningConsumer.accept(reasoning));
                                    }
                                    choice.delta().content().ifPresent(text ->
                                            javax.swing.SwingUtilities.invokeLater(
                                                    () -> tokenConsumer.accept(text)));
                                });
                            });
                }
                if (usageStats != null && streamUsage.get() != null) {
                    usageStats.record("deepseek:" + modelToUse,
                            streamUsage.get().promptTokens(), streamUsage.get().completionTokens());
                }

                javax.swing.SwingUtilities.invokeLater(onComplete);
            } catch (Exception e) {
                log.error("Error in DeepSeek streaming response (OpenAI format)", e);
                javax.swing.SwingUtilities.invokeLater(() -> onError.accept(e));
            }
        });
        streamThread.setDaemon(true);
        streamThread.start();

        return () -> {
            log.info("Cancelling DeepSeek stream");
            if (streamThread.isAlive()) {
                streamThread.interrupt();
            }
        };
    }

    private Runnable generateAnthropicStreamResponse(List<String> conversation, String model, Consumer<String> tokenConsumer, Runnable onComplete, Consumer<Exception> onError) {
        if (anthropicClient.get() == null) {
            return () -> {
            };
        }
        String modelToUse = (model != null && !model.isEmpty()) ? model : this.model;

        MessageCreateParams.Builder paramsBuilder = MessageCreateParams.builder()
                .maxTokens(maxTokens)
                .model(modelToUse)
                .temperature(temperature);

        paramsBuilder.system(systemPrompt);

        List<String> limitedHistory = buildLimitedHistory(conversation);
        List<String> cleanHistory = filterErrorMessages(limitedHistory);

        if (cleanHistory.isEmpty()) {
            paramsBuilder.addUserMessage("Hello, how can you help me with JMeter?");
        } else {
            for (int i = 0; i < cleanHistory.size(); i++) {
                String msg = cleanHistory.get(i);
                if (msg == null || msg.isEmpty()) {
                    continue;
                }
                if (i % 2 == 0) {
                    paramsBuilder.addUserMessage(msg);
                } else {
                    paramsBuilder.addAssistantMessage(msg);
                }
            }
        }

        MessageCreateParams params = paramsBuilder.build();

        Thread streamThread = new Thread(() -> {
            try {
                // Server-reported usage rides message_start (input) and
                // message_delta (output) events; -1 = not seen.
                long[] streamUsage = { -1, -1 };
                try (StreamResponse<RawMessageStreamEvent> stream = anthropicClient.get().messages().createStreaming(params)) {
                    stream.stream()
                            .forEach(event -> {
                                event.messageStart().ifPresent(start ->
                                        streamUsage[0] = start.message().usage().inputTokens());
                                event.messageDelta().ifPresent(delta ->
                                        streamUsage[1] = delta.usage().outputTokens());
                                event.contentBlockDelta().stream()
                                        .flatMap(delta -> delta.delta().text().stream())
                                        .map(TextDelta::text)
                                        .forEach(text ->
                                                javax.swing.SwingUtilities.invokeLater(() -> tokenConsumer.accept(text)));
                            });
                }
                if (usageStats != null && (streamUsage[0] >= 0 || streamUsage[1] >= 0)) {
                    usageStats.record("deepseek:" + modelToUse,
                            Math.max(streamUsage[0], 0), Math.max(streamUsage[1], 0));
                }

                javax.swing.SwingUtilities.invokeLater(onComplete);
            } catch (Exception e) {
                log.error("Error in DeepSeek streaming response (Anthropic format)", e);
                javax.swing.SwingUtilities.invokeLater(() -> onError.accept(e));
            }
        });
        streamThread.setDaemon(true);
        streamThread.start();

        return () -> {
            log.info("Cancelling DeepSeek stream");
            if (streamThread.isAlive()) {
                streamThread.interrupt();
            }
        };
    }

    private List<String> buildLimitedHistory(List<String> conversation) {
        if (conversation == null || conversation.isEmpty()) {
            return new ArrayList<>();
        }
        if (conversation.size() > maxHistorySize) {
            return HistoryWindow.lastTurns(conversation, maxHistorySize);
        }
        return new ArrayList<>(conversation);
    }

    private List<String> filterErrorMessages(List<String> messages) {
        List<String> clean = new ArrayList<>();
        for (String msg : HistoryWindow.maskFailedReplies(messages)) {
            if (msg != null) {
                clean.add(msg);
            }
        }
        return clean;
    }
}
