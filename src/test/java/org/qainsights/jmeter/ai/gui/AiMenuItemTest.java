package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.qainsights.jmeter.ai.service.AiService;
import org.qainsights.jmeter.ai.service.ClaudeService;
import org.qainsights.jmeter.ai.service.GoogleAiService;
import org.qainsights.jmeter.ai.service.OpenAiService;
import org.qainsights.jmeter.ai.apple.AppleFoundationHelper;
import org.qainsights.jmeter.ai.service.AppleFoundationAiService;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.GatewayConfig;

import javax.swing.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;

@ExtendWith(MockitoExtension.class)
class AiMenuItemTest {
    @Test
    void sampleRowsFallsBackWhenChatHasNoModelOrNoService() {
        AiService fallback = org.mockito.Mockito.mock(AiService.class);
        org.mockito.Mockito.when(fallback.generateResponse(java.util.List.of("metadata")))
                .thenReturn("samples");
        try (MockedStatic<AiMenuItem> menu = mockStatic(AiMenuItem.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            menu.when(() -> AiMenuItem.createAiService("openai")).thenReturn(fallback);
            for (String model : new String[] {null, "unavailable:model"}) {
                AiChatPanel panel = org.mockito.Mockito.mock(AiChatPanel.class);
                org.mockito.Mockito.when(panel.wasOpened()).thenReturn(true);
                org.mockito.Mockito.when(panel.getPickerModel()).thenReturn(model);
                java.util.function.Function<String, String> call = AiMenuItem.sampleRowsAiCall(panel);
                assertNotNull(call);
                assertEquals("samples", call.apply("metadata"));
            }
            assertNotNull(AiMenuItem.sampleRowsAiCall(null));
        }
        org.mockito.Mockito.verify(fallback, org.mockito.Mockito.times(2))
                .generateResponse(java.util.List.of("metadata"));
    }

    @Test
    void sampleRowsUsesTheConfiguredProviderUntilChatIsOpened() {
        AiChatPanel panel = org.mockito.Mockito.mock(AiChatPanel.class);
        AiService picked = org.mockito.Mockito.mock(AiService.class);
        AiService configured = org.mockito.Mockito.mock(AiService.class);
        org.mockito.Mockito.lenient().when(panel.getPickerModel()).thenReturn("picked:model");
        org.mockito.Mockito.lenient().when(panel.resolveAiService("picked:model")).thenReturn(picked);
        org.mockito.Mockito.when(configured.generateResponse(java.util.List.of("metadata")))
                .thenReturn("configured samples");
        try (MockedStatic<AiMenuItem> menu = mockStatic(AiMenuItem.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            menu.when(() -> AiMenuItem.createAiService("openai")).thenReturn(configured);
            assertEquals("configured samples", AiMenuItem.sampleRowsAiCall(panel).apply("metadata"));
        }
        org.mockito.Mockito.verifyNoInteractions(picked);
    }

    @Test
    void sampleRowsPrefersAResolvedChatProviderAndCanRemainUnavailable() {
        AiChatPanel panel = org.mockito.Mockito.mock(AiChatPanel.class);
        AiService selected = org.mockito.Mockito.mock(AiService.class);
        org.mockito.Mockito.lenient().when(panel.getSelectedModel()).thenReturn("in-flight:model");
        org.mockito.Mockito.when(panel.wasOpened()).thenReturn(true);
        org.mockito.Mockito.when(panel.getPickerModel()).thenReturn("selected:model");
        org.mockito.Mockito.when(panel.resolveAiService("selected:model")).thenReturn(selected);
        org.mockito.Mockito.when(selected.generateResponse(java.util.List.of("metadata")))
                .thenReturn("selected samples");
        try (MockedStatic<AiMenuItem> menu = mockStatic(AiMenuItem.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            assertEquals("selected samples", AiMenuItem.sampleRowsAiCall(panel).apply("metadata"));
            menu.verify(() -> AiMenuItem.createAiService(anyString()), org.mockito.Mockito.never());
            menu.when(() -> AiMenuItem.createAiService("openai")).thenReturn(null);
            assertNull(AiMenuItem.sampleRowsAiCall(org.mockito.Mockito.mock(AiChatPanel.class)));
        }
    }


    @Test
    void sampleFallbackRoutesAdditionalConfiguredProvidersWithoutCallingThem() {
        for (String provider : java.util.List.of("grok", "openrouter", "meta")) {
            aiConfigMockedStatic.when(() -> AiConfig.getProperty(provider + ".api.key", ""))
                    .thenReturn("test-key");
        }
        try (var grok = org.mockito.Mockito.mockConstruction(org.qainsights.jmeter.ai.service.GrokAiService.class,
                    (service, context) -> org.mockito.Mockito.when(service.getCurrentModel()).thenReturn("grok-model"));
                var openRouter = org.mockito.Mockito.mockConstruction(org.qainsights.jmeter.ai.service.OpenRouterAiService.class,
                    (service, context) -> org.mockito.Mockito.when(service.getCurrentModel()).thenReturn("router-model"));
                var meta = org.mockito.Mockito.mockConstruction(org.qainsights.jmeter.ai.service.MetaMuseAiService.class,
                    (service, context) -> org.mockito.Mockito.when(service.getCurrentModel()).thenReturn("meta-model"));
                var bedrock = org.mockito.Mockito.mockConstruction(org.qainsights.jmeter.ai.service.BedrockAiService.class,
                    (service, context) -> org.mockito.Mockito.when(service.getCurrentModel()).thenReturn("bedrock-model"))) {
            for (String type : java.util.List.of("grok", "openrouter", "meta", "bedrock")) {
                assertNotNull(AiMenuItem.configuredSampleService(type));
            }
            org.mockito.Mockito.verify(grok.constructed().get(0)).setModel("grok-model");
            org.mockito.Mockito.verify(openRouter.constructed().get(0)).setModel("router-model");
            org.mockito.Mockito.verify(meta.constructed().get(0)).setModel("meta-model");
            org.mockito.Mockito.verify(bedrock.constructed().get(0)).setModel("bedrock-model");
            for (AiService service : java.util.List.of(grok.constructed().get(0), openRouter.constructed().get(0),
                    meta.constructed().get(0), bedrock.constructed().get(0))) {
                org.mockito.Mockito.verify(service, org.mockito.Mockito.never()).generateResponse(org.mockito.ArgumentMatchers.anyList());
            }
        }
    }

    private MockedStatic<AiConfig> aiConfigMockedStatic;
    private String configuredServiceType = "openai";
    private String configuredApiKey = "test-key";
    private String configuredModel = "gpt-4o";

    @BeforeEach
    void setUp() {
        aiConfigMockedStatic = mockStatic(AiConfig.class);
        aiConfigMockedStatic.when(() -> AiConfig.getProperty(anyString(), anyString())).thenAnswer(invocation -> {
            String key = invocation.getArgument(0);
            String defaultValue = invocation.getArgument(1);
            if (key.equals("jmeter.ai.service.type")) return configuredServiceType;
            if (key.equals("openai.api.key")) return configuredApiKey;
            if (key.equals("openai.default.model")) return configuredModel != null ? configuredModel : defaultValue;
            if (key.equals("anthropic.api.key")) return configuredApiKey;
            if (key.equals("anthropic.default.model")) return configuredModel != null ? configuredModel : defaultValue;
            if (key.equals("claude.default.model")) return configuredModel != null ? configuredModel : defaultValue;
            if (key.equals("anthropic.model")) return configuredModel != null ? configuredModel : defaultValue;
            if (key.equals("ollama.default.model")) return configuredModel != null ? configuredModel : defaultValue;
            if (key.equals("deepseek.api.key")) return configuredApiKey;
            if (key.equals("deepseek.default.model")) return configuredModel != null ? configuredModel : defaultValue;
            if (key.equals("google.api.key")) return configuredApiKey;
            if (key.equals("google.default.model")) return configuredModel != null ? configuredModel : defaultValue;
            return defaultValue;
        });
    }

    @AfterEach
    void tearDown() {
        if (aiConfigMockedStatic != null) {
            aiConfigMockedStatic.close();
        }
    }

    @Test
    void testConstructorWithOpenAi() {
        configuredServiceType = "openai";
        configuredApiKey = "test-key";
        configuredModel = "gpt-4o";

        JPanel parent = new JPanel();
        AiMenuItem item = new AiMenuItem(parent);

        assertNotNull(item);
        assertEquals("Open Feather Wand", item.getText());
    }

    @Test
    void testConstructorWithAnthropic() {
        configuredServiceType = "anthropic";
        configuredApiKey = "test-key";
        configuredModel = "claude-3-5-sonnet";

        JPanel parent = new JPanel();
        AiMenuItem item = new AiMenuItem(parent);

        assertNotNull(item);
    }

    @Test
    void testConstructorWithOllama() {
        configuredServiceType = "ollama";
        configuredModel = "llama3.1";

        JPanel parent = new JPanel();
        AiMenuItem item = new AiMenuItem(parent);

        assertNotNull(item);
    }

    @Test
    void testConstructorWithDeepseek() {
        configuredServiceType = "deepseek";
        configuredApiKey = "test-key";
        configuredModel = "deepseek-chat";

        JPanel parent = new JPanel();
        AiMenuItem item = new AiMenuItem(parent);

        assertNotNull(item);
    }

    @Test
    void createAppleServiceWhenHelperReportsAvailable() {
        AppleFoundationHelper.Status status = org.mockito.Mockito.mock(AppleFoundationHelper.Status.class);
        org.mockito.Mockito.when(status.isAvailable()).thenReturn(true);
        try (MockedStatic<AppleFoundationHelper> helper = mockStatic(AppleFoundationHelper.class)) {
            helper.when(AppleFoundationHelper::status).thenReturn(status);
            assertInstanceOf(AppleFoundationAiService.class, AiMenuItem.createAiService("apple"));
        }
    }

    @Test
    void createAppleServiceReturnsNullWhenHelperIsUnavailable() {
        AppleFoundationHelper.Status status = org.mockito.Mockito.mock(AppleFoundationHelper.Status.class);
        org.mockito.Mockito.when(status.isAvailable()).thenReturn(false);
        try (MockedStatic<AppleFoundationHelper> helper = mockStatic(AppleFoundationHelper.class)) {
            helper.when(AppleFoundationHelper::status).thenReturn(status);
            assertNull(AiMenuItem.createAiService("apple"));
        }
    }

    @Test
    void testConstructorWithUnknownService() {
        configuredServiceType = "unknown";

        JPanel parent = new JPanel();
        AiMenuItem item = new AiMenuItem(parent);

        assertNotNull(item);
    }

    @Test
    void createAiServiceUsesDocumentedAnthropicDefaultModelKey() {
        configuredServiceType = "anthropic";
        configuredApiKey = "test-key";
        configuredModel = "claude-sonnet-4-6";

        AiService service = AiMenuItem.createAiService(configuredServiceType);

        assertInstanceOf(ClaudeService.class, service);
    }

    @Test
    void createAiServiceSupportsOpenAiHeaderOnlyGateway() {
        configuredApiKey = "";
        configuredModel = "corp-gpt-4o";
        aiConfigMockedStatic.when(() -> AiConfig.getProperty("openai.base.url", GatewayConfig.OPENAI_DEFAULT_BASE_URL))
                .thenReturn("https://openai.example/v1");
        aiConfigMockedStatic.when(() -> AiConfig.getProperty("openai.extra.headers", ""))
                .thenReturn("X-Corp-Token=abc123");

        AiService service = AiMenuItem.createAiService("openai");

        assertInstanceOf(OpenAiService.class, service);
    }

    @Test
    void createAiServiceSupportsAnthropicHeaderOnlyGateway() {
        configuredServiceType = "anthropic";
        configuredApiKey = "";
        configuredModel = "claude-sonnet-4-6";
        aiConfigMockedStatic.when(() -> AiConfig.getProperty(
                "anthropic.base.url", GatewayConfig.ANTHROPIC_DEFAULT_BASE_URL))
                .thenReturn("https://anthropic.example");
        aiConfigMockedStatic.when(() -> AiConfig.getProperty("anthropic.extra.headers", ""))
                .thenReturn("X-Corp-Token=abc123");

        AiService service = AiMenuItem.createAiService("anthropic");

        assertInstanceOf(ClaudeService.class, service);
    }

    @Test
    void createAiServiceFallsBackToServiceDefaultModelsWhenOnlyAKeyIsSet() {
        configuredApiKey = "test-key";
        configuredModel = null;

        assertInstanceOf(OpenAiService.class, AiMenuItem.createAiService("openai"));
        assertInstanceOf(ClaudeService.class, AiMenuItem.createAiService("anthropic"));
    }

    @Test
    void createAiServiceRejectsMissingKeyAndGatewayHeaders() {
        configuredApiKey = "";

        assertNull(AiMenuItem.createAiService("openai"));
        assertNull(AiMenuItem.createAiService("anthropic"));
    }

    @Test
    void createAiServiceSupportsGoogleServiceType() {
        configuredServiceType = "google";
        configuredApiKey = "test-google-key";
        configuredModel = "gemini-2.5-flash";

        AiService service = AiMenuItem.createAiService(configuredServiceType);

        assertInstanceOf(GoogleAiService.class, service);
    }
}
