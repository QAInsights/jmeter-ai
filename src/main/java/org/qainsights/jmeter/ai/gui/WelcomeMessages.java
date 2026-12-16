package org.qainsights.jmeter.ai.gui;

import java.util.function.BooleanSupplier;
import org.qainsights.jmeter.ai.apple.AppleFoundationHelper;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.service.ProviderStatus;
import org.qainsights.jmeter.ai.utils.Constants;

/**
 * Builds the markdown welcome bubble for the chat transcript based on
 * whether any AI provider looks configured. Pure string logic, no Swing; the one-time
 * Agent Mode tip is only marked shown by {@link #onShown(String)} once it is displayed.
 */
public final class WelcomeMessages {

    static final String QUICKSTART_URL =
            "https://github.com/QAInsights/jmeter-ai/blob/main/jmeter-ai-quickstart.properties";

    private WelcomeMessages() {
    }

    /** Welcome for the live {@link ProviderStatus#fromConfig()} snapshot. */
    public static String forCurrentConfig() {
        return forCurrentConfig(new AgentModeNudge());
    }

    /** Welcome for the live configuration with an optional local Ollama detection. */
    public static String forCurrentConfig(boolean ollamaDetected) {
        return forCurrentConfig(ollamaDetected, false);
    }

    /** Welcome for the live configuration with optional Ollama and CLI provider readiness. */
    public static String forCurrentConfig(boolean ollamaDetected, boolean cliProviderReady) {
        return forCurrentConfig(new AgentModeNudge(), () -> AppleFoundationHelper.cachedStatus()
                .map(AppleFoundationHelper.Status::isAvailable)
                .orElse(false), ollamaDetected, cliProviderReady);
    }

    /** Adds the one-time Agent Mode tip when {@code nudge} says it is due. Has no side effects. */
    static String forCurrentConfig(AgentModeNudge nudge) {
        return forCurrentConfig(nudge, () -> AppleFoundationHelper.cachedStatus()
                .map(AppleFoundationHelper.Status::isAvailable)
                .orElse(false));
    }

    static String forCurrentConfig(AgentModeNudge nudge, BooleanSupplier appleAvailable) {
        return forCurrentConfig(nudge, appleAvailable, false, false);
    }

    static String forCurrentConfig(
            AgentModeNudge nudge, BooleanSupplier appleAvailable, boolean ollamaDetected) {
        return forCurrentConfig(nudge, appleAvailable, ollamaDetected, false);
    }

    static String forCurrentConfig(AgentModeNudge nudge, BooleanSupplier appleAvailable,
                                   boolean ollamaDetected, boolean cliProviderReady) {
        ProviderStatus status = ProviderStatus.fromConfig(appleAvailable, cliProviderReady);
        String welcome = forStatus(status, ollamaDetected);
        if (nudge.shouldShow(status.hasAgentCapableProvider(), JMeterAgent.isEnabled())) {
            return welcome + AgentModeNudge.TIP;
        }
        return welcome;
    }

    /** Call after {@code welcome} is on screen: records the Agent Mode tip as shown if it was included. */
    public static void onShown(String welcome) {
        onShown(welcome, new AgentModeNudge());
    }

    static void onShown(String welcome, AgentModeNudge nudge) {
        if (welcome != null && welcome.contains(AgentModeNudge.TIP)) {
            nudge.markShown();
        }
    }

    /**
     * Ready: keep the full command-oriented welcome.
     * Not ready: short provider setup guidance.
     */
    public static String forStatus(ProviderStatus status) {
        return forStatus(status, false);
    }

    static String forStatus(ProviderStatus status, boolean ollamaDetected) {
        if (status != null && status.isReady()) {
            return Constants.WELCOME_MESSAGE;
        }
        return setupWelcome(ollamaDetected);
    }

    static String setupWelcome() {
        return setupWelcome(false);
    }

    public static String freeWelcome() {
        return "# Welcome to Feather Wand\n\n"
                + "**Feather Wand Free** includes 25 free chat messages/month (resets monthly) plus a Guided First Run demo — no API key needed.\n\n"
                + org.qainsights.jmeter.ai.service.StarterAiService.PRIVACY_NOTICE;
    }

    /** Full details shown when the user clicks "How Free works". */
    public static String freeDetails() {
        return "Feather Wand Free gives you 25 free chat messages each month (resets on the 1st of the month) plus a separate 10-turn Guided First Run demo, with no API key required.\n\n"
                + org.qainsights.jmeter.ai.service.StarterAiService.PRIVACY_NOTICE + "\n\n"
                + "Use your own provider to keep chatting or choose a supported provider for Agent Mode.";
    }

    public static String setupWelcome(boolean ollamaDetected) {
        return "# Welcome to Feather Wand\n\n"
                + "No provider is connected yet. Cloud providers need an API key.\n\n"
                + (ollamaDetected
                        ? "Ollama is already running on this machine. You can use it without an API key.\n\n"
                        : "")
                + (ollamaDetected ? "" : "To run a model on this machine, set up [Ollama](https://ollama.com/).\n\n")
                + "Once connected, ask about your test plan or type `@` for commands.";
    }
}
