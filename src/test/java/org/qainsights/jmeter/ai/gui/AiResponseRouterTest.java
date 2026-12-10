package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.qainsights.jmeter.ai.service.AiServiceHolder;
import org.qainsights.jmeter.ai.service.ClaudeService;
import org.qainsights.jmeter.ai.service.OllamaAiService;
import org.qainsights.jmeter.ai.service.OpenAiService;
import org.qainsights.jmeter.ai.service.DeepseekAiService;
import org.qainsights.jmeter.ai.service.GoogleAiService;
import org.qainsights.jmeter.ai.service.GrokAiService;
import org.qainsights.jmeter.ai.service.OpenRouterAiService;
import org.qainsights.jmeter.ai.service.MetaMuseAiService;
import org.qainsights.jmeter.ai.service.BedrockAiService;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AiResponseRouterTest {

    @Mock
    private ClaudeService claudeService;

    @Mock
    private OpenAiService openAiService;

    @Mock
    private OllamaAiService ollamaService;

    @Mock
    private DeepseekAiService deepseekService;

    @Mock
    private GoogleAiService googleService;

    @Mock
    private GrokAiService grokService;

    @Mock
    private OpenRouterAiService openRouterService;

    @Mock
    private MetaMuseAiService metaMuseService;

    @Mock
    private BedrockAiService bedrockService;

    private AiResponseRouter router;
    private final List<String> history = Collections.singletonList("test prompt");

    @BeforeEach
    void setUp() {
        AiServiceHolder holder = new AiServiceHolder();
        holder.setClaudeService(claudeService);
        holder.setOpenAiService(openAiService);
        holder.setOllamaService(ollamaService);
        holder.setDeepseekService(deepseekService);
        holder.setGoogleService(googleService);
        holder.setGrokService(grokService);
        holder.setOpenRouterService(openRouterService);
        holder.setMetaMuseService(metaMuseService);
        holder.setBedrockService(bedrockService);
        router = new AiResponseRouter(holder);
    }

    @Test
    void testGetAiResponse_NullModel() {
        when(claudeService.getCurrentModel()).thenReturn("claude-sonnet");
        when(claudeService.generateResponse(history)).thenReturn("claude response");

        String response = router.getAiResponse(null, history);

        assertEquals("claude response", response);
        verify(claudeService).generateResponse(history);
    }

    @Test
    void testGetAiResponse_OpenAi() {
        when(openAiService.generateResponse(history, "gpt-4o")).thenReturn("openai response");

        String response = router.getAiResponse("openai:gpt-4o", history);

        assertEquals("openai response", response);
        verify(openAiService).generateResponse(history, "gpt-4o");
    }

    @Test
    void testGetAiResponse_Ollama() {
        when(ollamaService.generateResponse(history, "llama3.1")).thenReturn("ollama response");

        String response = router.getAiResponse("ollama:llama3.1", history);

        assertEquals("ollama response", response);
        verify(ollamaService).generateResponse(history, "llama3.1");
    }

    @Test
    void testGetAiResponse_Deepseek() {
        when(deepseekService.generateResponse(history, "deepseek-chat")).thenReturn("deepseek response");

        String response = router.getAiResponse("deepseek:deepseek-chat", history);

        assertEquals("deepseek response", response);
        verify(deepseekService).generateResponse(history, "deepseek-chat");
    }

    @Test
    void testGetAiResponse_Google_NotNull() {
        when(googleService.generateResponse(history, "gemini-1.5")).thenReturn("google response");

        String response = router.getAiResponse("google:gemini-1.5", history);

        assertEquals("google response", response);
        verify(googleService).generateResponse(history, "gemini-1.5");
    }

    @Test
    void testGetAiResponse_Google_NullService() {
        AiServiceHolder holder = new AiServiceHolder();
        holder.setClaudeService(claudeService);
        holder.setOpenAiService(openAiService);
        holder.setOllamaService(ollamaService);
        holder.setDeepseekService(deepseekService);
        // google is left null
        AiResponseRouter nullGoogleRouter = new AiResponseRouter(holder);
        String response = nullGoogleRouter.getAiResponse("google:gemini-1.5", history);

        assertTrue(response.contains("Google Gemini is not connected"));
        assertTrue(response.contains("google.api.key"));
        assertTrue(response.contains("user.properties"));
    }

    @Test
    void testGetAiResponse_Grok_NullService() {
        AiServiceHolder holder = new AiServiceHolder();
        holder.setClaudeService(claudeService);
        AiResponseRouter nullGrokRouter = new AiResponseRouter(holder);
        String response = nullGrokRouter.getAiResponse("grok:grok-4.5", history);

        assertTrue(response.contains("Grok is not connected"));
        assertTrue(response.contains("grok.api.key"));
        assertTrue(response.contains("user.properties"));
    }

    @Test
    void testGetAiResponse_Meta_NullService() {
        AiServiceHolder holder = new AiServiceHolder();
        holder.setClaudeService(claudeService);
        AiResponseRouter nullMetaRouter = new AiResponseRouter(holder);
        String response = nullMetaRouter.getAiResponse("meta:muse-spark-1.1", history);

        assertTrue(response.contains("Meta Muse is not connected"));
        assertTrue(response.contains("meta.api.key"));
        assertTrue(response.contains("user.properties"));
    }

    @Test
    void notConfiguredMessage_namesPropertyAndUserProperties() {
        String msg = AiResponseRouter.notConfiguredMessage("Grok", "grok.api.key");
        assertTrue(msg.contains("Grok is not connected"));
        assertTrue(msg.contains("Connect a provider"));
        assertTrue(msg.contains("⋯"));
        assertTrue(msg.contains("grok.api.key"));
        assertTrue(msg.contains("user.properties"));
        assertTrue(msg.contains("jmeter.properties"));
        assertTrue(msg.contains("restart JMeter"));
    }

    @Test
    void testGetAiResponse_Grok() {
        when(grokService.generateResponse(history, "grok-2")).thenReturn("grok response");

        String response = router.getAiResponse("grok:grok-2", history);

        assertEquals("grok response", response);
        verify(grokService).generateResponse(history, "grok-2");
    }

    @Test
    void testGetAiResponse_OpenRouter() {
        when(openRouterService.generateResponse(history, "anthropic/claude-sonnet-5.5"))
                .thenReturn("openrouter response");

        String response = router.getAiResponse("openrouter:anthropic/claude-sonnet-5.5", history);

        assertEquals("openrouter response", response);
        verify(openRouterService).generateResponse(history, "anthropic/claude-sonnet-5.5");
    }

    @Test
    void testGetAiResponse_Meta() {
        when(metaMuseService.generateResponse(history, "muse-spark-1.1")).thenReturn("meta response");

        String response = router.getAiResponse("meta:muse-spark-1.1", history);

        assertEquals("meta response", response);
        verify(metaMuseService).generateResponse(history, "muse-spark-1.1");
    }

    @Test
    void testGetAiResponse_Bedrock() {
        when(bedrockService.generateResponse(history, "anthropic.claude-3-5-sonnet-20241022-v2:0"))
                .thenReturn("bedrock response");

        String response = router.getAiResponse("bedrock:anthropic.claude-3-5-sonnet-20241022-v2:0", history);

        assertEquals("bedrock response", response);
        verify(bedrockService).generateResponse(history, "anthropic.claude-3-5-sonnet-20241022-v2:0");
    }

    @Test
    void testGetAiResponse_Bedrock_NullService() {
        AiServiceHolder holder = new AiServiceHolder();
        holder.setClaudeService(claudeService);
        holder.setOpenAiService(openAiService);
        holder.setOllamaService(ollamaService);
        holder.setDeepseekService(deepseekService);
        // bedrock is left null
        AiResponseRouter nullBedrockRouter = new AiResponseRouter(holder);
        String response = nullBedrockRouter.getAiResponse("bedrock:anthropic.claude-3-5-sonnet-20241022-v2:0", history);

        assertTrue(response.contains("Bedrock service not configured"));
        assertTrue(response.contains("user.properties"));
        assertTrue(response.contains("bedrock.api.key") || response.contains("bedrock.aws.access.key"));
    }

    @Test
    void testGetAiResponse_Anthropic() {
        when(claudeService.generateResponse(history, "claude-sonnet-4")).thenReturn("anthropic response");

        String response = router.getAiResponse("claude-sonnet-4", history);

        assertEquals("anthropic response", response);
        verify(claudeService).generateResponse(history, "claude-sonnet-4");
    }

    @Test
    void testResolveAiService() {
        assertEquals(openAiService, router.resolveAiService("openai:gpt-4o"));
        assertEquals(ollamaService, router.resolveAiService("ollama:llama3.1"));
        assertEquals(deepseekService, router.resolveAiService("deepseek:deepseek-chat"));
        assertEquals(googleService, router.resolveAiService("google:gemini-1.5"));
        assertEquals(grokService, router.resolveAiService("grok:grok-2"));
        assertEquals(metaMuseService, router.resolveAiService("meta:muse-spark-1.1"));
        assertEquals(bedrockService, router.resolveAiService("bedrock:anthropic.claude-3-5-sonnet-20241022-v2:0"));
        assertEquals(claudeService, router.resolveAiService("claude-sonnet-4"));
    }

    @Test
    void testGenerateStreamResponse_Google_NullService() {
        AiServiceHolder holder = new AiServiceHolder();
        holder.setClaudeService(claudeService);
        holder.setOpenAiService(openAiService);
        holder.setOllamaService(ollamaService);
        holder.setDeepseekService(deepseekService);
        // google is left null
        AiResponseRouter nullGoogleRouter = new AiResponseRouter(holder);
        Runnable cancelHandle = nullGoogleRouter.generateStreamResponse("google:gemini-1.5", history, token -> {}, () -> {}, err -> {});
        assertNotNull(cancelHandle);
        assertDoesNotThrow(cancelHandle::run);
    }
}
