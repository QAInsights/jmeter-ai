package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.qainsights.jmeter.ai.service.ProviderStatus;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.Constants;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;

@ExtendWith(MockitoExtension.class)
class WelcomeMessagesTest {

    private MockedStatic<AiConfig> aiConfig;

    @BeforeEach
    void setUp() {
        aiConfig = mockStatic(AiConfig.class);
        aiConfig.when(() -> AiConfig.getProperty(anyString(), anyString()))
                .thenAnswer(inv -> inv.getArgument(1));
    }

    @AfterEach
    void tearDown() {
        if (aiConfig != null) {
            aiConfig.close();
        }
    }

    @Test
    void forStatus_nullOrNotReady_returnsSetupCta() {
        String msg = WelcomeMessages.forStatus(ProviderStatus.fromConfig(() -> false));
        assertTrue(msg.contains("No provider is connected yet."));
        assertTrue(msg.contains("Cloud providers need an API key."));
        assertFalse(msg.contains("user.properties"));
        assertTrue(msg.contains("Ollama"));
        assertNotEquals(Constants.WELCOME_MESSAGE, msg);
    }

    @Test
    void forStatus_ready_returnsFullWelcome() {
        aiConfig.when(() -> AiConfig.getProperty(anyString(), anyString())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            String def = inv.getArgument(1);
            if ("openai.api.key".equals(key)) {
                return "sk-test";
            }
            return def;
        });
        String msg = WelcomeMessages.forStatus(ProviderStatus.fromConfig(() -> false));
        assertEquals(Constants.WELCOME_MESSAGE, msg);
        assertTrue(msg.contains("@this"));
    }

    @Test
    void forCurrentConfig_appleAvailableWithoutKeys_returnsFullWelcome() {
        String msg = WelcomeMessages.forCurrentConfig(new AgentModeNudge(), () -> true);

        assertEquals(Constants.WELCOME_MESSAGE, msg);
    }

    @Test
    void forCurrentConfig_cliProviderReadyWithoutKeys_returnsFullWelcome() {
        String msg = WelcomeMessages.forCurrentConfig(false, true);

        assertEquals(Constants.WELCOME_MESSAGE, msg);
    }

    @Test
    void forStatus_nullStatus_treatedAsNotReady() {
        assertTrue(WelcomeMessages.forStatus(null).contains("No provider is connected yet."));
    }

    @Test
    void setupWelcome_linksLocalOptionWithoutSetupPlumbing() {
        String setup = WelcomeMessages.setupWelcome();
        assertTrue(setup.contains("[Ollama](https://ollama.com/)"));
        assertFalse(setup.contains("user.properties"));
        assertFalse(setup.contains("restart JMeter"));
        assertFalse(setup.contains("Connect a provider"));
    }

    @Test
    void setupWelcomeExplainsDetectedOllamaWithoutDuplicatingTheConnectAction() {
        String setup = WelcomeMessages.setupWelcome(true);

        assertTrue(setup.startsWith("# Welcome to Feather Wand"));
        assertFalse(setup.contains("Connect a provider"));
        assertTrue(setup.contains(
                "Ollama is already running on this machine. You can use it without an API key."));
        assertTrue(setup.contains("Cloud providers need an API key."));
        assertFalse(setup.contains("user.properties"));
        assertFalse(setup.contains("set up [Ollama]"));
    }

    @Test
    void freeWelcomeAndDetailsReflectMonthly25QuotaAndGuidedFirstRun() {
        String welcome = WelcomeMessages.freeWelcome();
        assertTrue(welcome.contains("25 free chat messages/month"));
        assertTrue(welcome.contains("Guided First Run"));

        String details = WelcomeMessages.freeDetails();
        assertTrue(details.contains("25 free chat messages each month"));
        assertTrue(details.contains("1st of the month"));
        assertTrue(details.contains("10-turn Guided First Run"));
    }
}
