package org.qainsights.jmeter.ai.claudecode;

import org.qainsights.jmeter.ai.utils.AiConfig;

import java.nio.file.Path;
import java.util.List;

public class ClaudeCodeCliAdapter extends BaseCliAdapter {

    public static final String PATH_KEY = "jmeter.ai.terminal.claudecode.path";

    @Override
    public String getName() {
        return "Claude Code";
    }

    @Override
    public boolean detect() {
        detectedPath = findConfiguredOrOnPath("claude", PATH_KEY);
        return detectedPath != null;
    }

    @Override
    public List<String> buildCommand(String workingDirectory) {
        List<String> command = super.buildCommand(workingDirectory);
        if (workingDirectory != null) {
            command.add("--add-dir");
            command.add(workingDirectory);
        }
        return command;
    }

    List<String> buildCommand(String workingDirectory, Path sessionPrompt) {
        List<String> command = buildCommand(workingDirectory);
        command.add("--append-system-prompt-file");
        command.add(sessionPrompt.toString());
        return command;
    }

    @Override
    public String enablementProperty() {
        return "jmeter.ai.terminal.claudecode.enabled";
    }

    @Override
    public boolean isEnabled() {
        return AiConfig.getProperty(enablementProperty(), "true").equals("true");
    }

    @Override
    public String defaultPrompt() {
        return AiConfig.getProperty("jmeter.ai.terminal.claudecode.prompt",
                "You are a performance engineer and testing expert in JMeter. " +
                        "Help the user to optimize the JMeter test plan, scripting, and performance related issues.");
    }
}
