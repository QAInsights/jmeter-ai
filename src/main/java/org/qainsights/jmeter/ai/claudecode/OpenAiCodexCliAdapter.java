package org.qainsights.jmeter.ai.claudecode;

import org.qainsights.jmeter.ai.utils.AiConfig;

public class OpenAiCodexCliAdapter extends BaseCliAdapter {

    public static final String PATH_KEY = "jmeter.ai.terminal.codex.path";

    @Override
    public String getName() {
        return "OpenAI Codex CLI";
    }

    @Override
    public boolean detect() {
        detectedPath = findConfiguredOrOnPath("codex", PATH_KEY);
        return detectedPath != null;
    }

    @Override
    public String enablementProperty() {
        return "jmeter.ai.terminal.codex.enabled";
    }

    @Override
    public boolean isEnabled() {
        return AiConfig.getProperty(enablementProperty(), "false").equals("true");
    }

    @Override
    public String defaultPrompt() {
        return AiConfig.getProperty("jmeter.ai.terminal.codex.prompt",
                "You are a performance engineer and testing expert in JMeter. " +
                        "Help the user to optimize the JMeter test plan, scripting, and performance related issues.");
    }

}
