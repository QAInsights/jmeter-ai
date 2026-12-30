package org.qainsights.jmeter.ai.intellisense;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Provides intellisense/autocomplete for AI chat commands (e.g., @fix, @load, @this),
 * grouped into Actions and Context with associated icon names.
 */
public class CommandIntellisenseProvider {

    public enum Category {
        ACTION("Action"),
        CONTEXT("Context");

        private final String label;

        Category(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private final List<String> commands;

    /** One-line descriptions shown under each command in the suggestion popup. */
    private static final Map<String, String> DESCRIPTIONS = new LinkedHashMap<>();
    private static final Map<String, Category> CATEGORIES = new LinkedHashMap<>();
    private static final Map<String, String> ICONS = new LinkedHashMap<>();

    static {
        // Actions
        register("@fix", Category.ACTION, "circlecheck",
                "Run the plan with 1 user and fix failures until it passes");
        register("@load", Category.ACTION, "chartcolumn",
                "Design samples, messages, threads and generator setup, e.g. @load 200 rps for 1 hour");
        register("@sla", Category.ACTION, "timer",
                "Add SLA assertions, e.g. @sla under 800 ms and no 5xx");
        register("@chaos", Category.ACTION, "testtubediagonal",
                "Break an app under load and check the SLA, e.g. @chaos 300 ms delay on payment for 2 min");
        register("@param", Category.ACTION, "sheet",
                "Parameterize selected scope with CSV variables");
        register("@lint", Category.ACTION, "clipboardlist",
                "Rename elements with meaningful names");
        register("@wrap", Category.ACTION, "workflow",
                "Group HTTP samplers under Transaction Controllers");
        register("@optimize", Category.ACTION, "workflow",
                "Get optimization suggestions for the plan");
        register("@code", Category.ACTION, "code",
                "Disabled - use the JSR223 editor context menu");

        // Context
        register("@this", Category.CONTEXT, "atsign",
                "Inspect the currently selected element");
        register("@testplan", Category.CONTEXT, "globe",
                "Ask questions about the whole test plan");
        register("@prompts", Category.CONTEXT, "clipboardlist",
                "Browse and insert saved prompts");
        register("@skills", Category.CONTEXT, "brain",
                "Browse and invoke agent skills");
        register("@usage", Category.CONTEXT, "chartcolumn",
                "View AI usage statistics");
    }

    private static void register(String command, Category category, String iconName, String description) {
        DESCRIPTIONS.put(command, description);
        CATEGORIES.put(command, category);
        ICONS.put(command, iconName);
    }

    public CommandIntellisenseProvider() {
        commands = new ArrayList<>(DESCRIPTIONS.keySet());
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

    /** Returns the group category (Action vs Context) for a built-in command, or null. */
    public static Category categoryOf(String command) {
        return CATEGORIES.get(command);
    }

    /** Returns the vector action-icon name for a built-in command, or null. */
    public static String iconNameFor(String command) {
        return ICONS.get(command);
    }

    /** True when the token is an exact built-in command, not merely a prefix. */
    public static boolean isCommand(String command) {
        return DESCRIPTIONS.containsKey(command);
    }
}
