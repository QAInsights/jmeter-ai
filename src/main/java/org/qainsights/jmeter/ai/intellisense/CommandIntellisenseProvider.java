package org.qainsights.jmeter.ai.intellisense;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Provides intellisense/autocomplete for AI chat commands (e.g., @code, @wrap).
 */
public class CommandIntellisenseProvider {
    private final List<String> commands;

    /** One-line descriptions shown under each command in the suggestion popup. */
    private static final Map<String, String> DESCRIPTIONS = new LinkedHashMap<>();
    static {
        DESCRIPTIONS.put("@code", "Disabled - use the JSR223 editor context menu");
        DESCRIPTIONS.put("@wrap", "Group HTTP samplers under Transaction Controllers");
        DESCRIPTIONS.put("@lint", "Rename elements with meaningful names");
        DESCRIPTIONS.put("@usage", "View AI usage statistics");
        DESCRIPTIONS.put("@optimize", "Get optimization suggestions for the plan");
        DESCRIPTIONS.put("@this", "Inspect the currently selected element");
        DESCRIPTIONS.put("@testplan", "Ask questions about the whole test plan");
        DESCRIPTIONS.put("@sla", "Add SLA assertions, e.g. @sla under 800 ms and no 5xx");
        DESCRIPTIONS.put("@load", "Design samples, messages, threads and generator setup, e.g. @load 200 rps for 1 hour");
        DESCRIPTIONS.put("@param", "Parameterize selected scope with CSV variables. No AI call.");
        DESCRIPTIONS.put("@fix", "Run the plan with 1 user and fix failures until it passes");
        DESCRIPTIONS.put("@prompts", "Browse and insert saved prompts");
    }

    public CommandIntellisenseProvider() {
        commands = new ArrayList<>();
        commands.add("@code");
        commands.add("@wrap");
        commands.add("@lint");
        commands.add("@usage");
        commands.add("@optimize");
        commands.add("@this");
        commands.add("@testplan");
        commands.add("@sla");
        commands.add("@load");
        commands.add("@param");
        commands.add("@fix");
        commands.add("@prompts");

        // Add more commands here as needed
    }

    public List<String> getSuggestions(String prefix) {
        List<String> suggestions = new ArrayList<>();
        for (String cmd : commands) {
            if (cmd.startsWith(prefix) && (!cmd.equals("@param")
                    || org.qainsights.jmeter.ai.param.ParameterizeThisMenu.enabled())) {
                suggestions.add(cmd);
            }
        }
        return suggestions;
    }

    /**
     * Returns the one-line description for a command, or an empty string if
     * the command is unknown (e.g. non-command suggestions).
     */
    public static String getDescription(String command) {
        return DESCRIPTIONS.getOrDefault(command, "");
    }

    /** True when the token is an exact built-in command, not merely a prefix. */
    public static boolean isCommand(String command) {
        return DESCRIPTIONS.containsKey(command);
    }
}
