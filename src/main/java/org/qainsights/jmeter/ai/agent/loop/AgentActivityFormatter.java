package org.qainsights.jmeter.ai.agent.loop;

import java.util.Map;

/**
 * Formats agent tool invocations into concise, human-readable activity lines
 * instead of dumping raw Java {@code Map.toString()} representations.
 */
final class AgentActivityFormatter {

    private AgentActivityFormatter() {
    }

    static String formatCall(AssistantTurn.ToolCall call) {
        String name = call.getName();
        Map<String, Object> args = call.getArguments() == null ? Map.of() : call.getArguments();
        return switch (name) {
            case "get_tree_state" -> "\u2192 Inspect test plan tree";
            case "get_element_details" -> "\u2192 Inspect " + shortTarget(args.get("element_id"));
            case "add_element" -> formatAdd(args);
            case "update_element_property", "set_property_list", "set_structured_property_list" ->
                    formatUpdateProperty(args);
            case "delete_element" -> "\u2192 Delete " + shortTarget(args.get("element_id"));
            case "move_element" -> "\u2192 Move " + shortTarget(args.get("element_id"))
                    + " under " + shortTarget(args.get("new_parent_id"));
            case "duplicate_element" -> "\u2192 Duplicate " + shortTarget(args.get("element_id"));
            case "toggle_element" -> "\u2192 Toggle " + shortTarget(args.get("element_id"));
            case "run_test" -> "\u2192 Run test plan";
            case "save_plan" -> "\u2192 Save test plan";
            case "open_plan" -> "\u2192 Open test plan " + shortString(args.get("file_path"));
            case "import_plan_content" -> "\u2192 Import JMX test plan";
            case "find_correlation_candidates" -> "\u2192 Scan for dynamic correlation values";
            case "apply_correlation" -> "\u2192 Apply correlation extractors";
            case "parameterize_values" -> "\u2192 Parameterize " + shortTarget(args.get("element_id"));
            case "expand_tools" -> "\u2192 Load additional tools";
            default -> "\u2192 " + humanize(name) + targetSuffix(args);
        };
    }

    private static String formatAdd(Map<String, Object> args) {
        String type = shortString(args.get("element_type"));
        String label = shortString(args.get("name"));
        String parent = shortTarget(args.get("parent_id"));
        StringBuilder sb = new StringBuilder("\u2192 Add ");
        sb.append(type.isEmpty() ? "element" : type);
        if (!label.isEmpty()) {
            sb.append(" '").append(label).append("'");
        }
        if (!parent.isEmpty()) {
            sb.append(" under ").append(parent);
        }
        return sb.toString();
    }

    private static String formatUpdateProperty(Map<String, Object> args) {
        String prop = shortString(args.get("property_name"));
        if (prop.isEmpty()) {
            prop = shortString(args.get("property"));
        }
        String target = shortTarget(args.get("element_id"));
        String value = shortString(args.get("value"));
        StringBuilder sb = new StringBuilder("\u2192 Update ");
        sb.append(prop.isEmpty() ? "property" : prop);
        if (!value.isEmpty() && value.length() <= 40) {
            sb.append(" = ").append(value);
        }
        if (!target.isEmpty()) {
            sb.append(" on ").append(target);
        }
        return sb.toString();
    }

    private static String shortTarget(Object raw) {
        String text = shortString(raw);
        int slash = text.lastIndexOf('/');
        return slash >= 0 && slash + 1 < text.length() ? text.substring(slash + 1) : text;
    }

    private static String targetSuffix(Map<String, Object> args) {
        String target = shortTarget(args.get("element_id"));
        return target.isEmpty() ? "" : " (" + target + ")";
    }

    private static String humanize(String snake) {
        if (snake == null || snake.isBlank()) {
            return "Run tool";
        }
        String spaced = snake.replace('_', ' ');
        return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }

    private static String shortString(Object raw) {
        if (raw == null) {
            return "";
        }
        String s = String.valueOf(raw).replace('\n', ' ').trim();
        return s.length() <= 60 ? s : s.substring(0, 60) + "\u2026";
    }
}
