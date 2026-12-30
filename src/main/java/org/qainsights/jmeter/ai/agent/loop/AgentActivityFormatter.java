package org.qainsights.jmeter.ai.agent.loop;

import java.util.Map;
import java.util.Objects;

import org.qainsights.jmeter.ai.agent.schema.SchemaGrounding;
import org.qainsights.jmeter.ai.utils.JMeterElementLabels;
import org.qainsights.jmeter.ai.utils.SafeText;

/**
 * Formats agent tool invocations into concise, human-readable activity lines
 * instead of dumping raw Java {@code Map.toString()} representations.
 */
final class AgentActivityFormatter {
    private static final SchemaGrounding SCHEMA = new SchemaGrounding();

    private AgentActivityFormatter() {
    }

    static String formatCall(AssistantTurn.ToolCall call) {
        String name = Objects.toString(call.getName(), "");
        Map<String, Object> args = call.getArguments() == null ? Map.of() : call.getArguments();
        return switch (name) {
            case "get_tree_state" -> "\u2192 Inspect test plan tree";
            case "get_element_details" -> "\u2192 Inspect " + shortString(args.get("element_id"));
            case "add_element" -> formatAdd(args);
            case "update_element_property", "set_property_list", "set_structured_property_list" ->
                    formatUpdateProperty(args);
            case "delete_element" -> "\u2192 Delete " + shortString(args.get("element_id"));
            case "move_element" -> "\u2192 Move " + shortString(args.get("element_id"))
                    + " under " + shortString(args.get("new_parent_id"));
            case "duplicate_element" -> "\u2192 Duplicate " + shortString(args.get("element_id"));
            case "toggle_element" -> "\u2192 Toggle " + shortString(args.get("element_id"));
            case "run_test" -> "\u2192 Run test plan";
            case "save_plan" -> "\u2192 Save test plan";
            case "open_plan" -> "\u2192 Open test plan " + shortString(args.get("file_path"));
            case "import_plan_content" -> "\u2192 Import JMX test plan";
            case "import_requests" -> "\u2192 Import requests from " + shortString(args.get("file"));
            case "find_correlation_candidates" -> "\u2192 Scan for dynamic correlation values";
            case "apply_correlation" -> "\u2192 Apply correlation extractors";
            case "parameterize_values" -> "\u2192 Parameterize " + shortString(args.get("element_id"));
            case "expand_tools" -> "\u2192 Load additional tools";
            case "ask_user" -> "\u2192 Ask the user";
            case "load_skill" -> "\u2192 Load skill " + shortString(args.get("name"));
            case "read_skill_file" -> "\u2192 Read skill reference "
                    + shortString(args.get("skill")) + "/" + shortString(args.get("path"));
            default -> "\u2192 " + humanize(name) + targetSuffix(args);
        };
    }

    private static String formatAdd(Map<String, Object> args) {
        String type = shortString(displayElementType(elementType(args)));
        String label = shortString(args.get("name"));
        String parent = shortString(args.get("parent_id"));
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
        String property = propertyName(args);
        String prop = shortString(property);
        String target = shortString(args.get("element_id"));
        String value = SafeText.isSensitiveFieldName(property)
                ? "" : shortString(args.get("value"));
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

    static String formatResult(AssistantTurn.ToolCall call, ToolOutcome outcome) {
        Map<String, Object> args = call.getArguments();
        String content = outcome.getContent();
        if ("ask_user".equals(call.getName()) && !outcome.isError()) {
            // Answers may hold credentials the user typed; the question card already shows them to the user.
            return "Answers received.";
        }
        if ("update_element_property".equals(call.getName()) && args != null
                && SafeText.isSensitiveFieldName(propertyName(args))) {
            if (!outcome.isError()) {
                return "Sensitive property updated.";
            }
            String value = Objects.toString(args.get("value"), "");
            if (!value.isEmpty()) {
                int codeEnd = content.startsWith("ERROR [") ? content.indexOf("] ") : -1;
                int reasonStart = codeEnd < 0 ? 0 : codeEnd + 2;
                content = content.substring(0, reasonStart)
                        + content.substring(reasonStart).replace(value, "[redacted]");
            }
        }
        if ("add_element".equals(call.getName()) && !outcome.isError() && args != null) {
            String type = elementType(args);
            if (!type.isEmpty() && content.startsWith("Added " + type + " ")) {
                content = "Added " + displayElementType(type) + content.substring("Added ".length() + type.length());
            }
        }
        return SafeText.redactSensitiveValues(SafeText.redactUrls(content));
    }

    private static String elementType(Map<String, Object> args) {
        return Objects.toString(args.get("element_type"), "").trim();
    }

    private static String displayElementType(String type) {
        int separator = type.lastIndexOf('.');
        SchemaGrounding.ElementType element = SCHEMA.get(type.substring(separator + 1));
        return element == null ? type : JMeterElementLabels.forClassName(element.getType());
    }

    private static String propertyName(Map<String, Object> args) {
        String property = Objects.toString(args.get("property"), "");
        return property.isBlank() ? Objects.toString(args.get("property_name"), "") : property;
    }

    private static String targetSuffix(Map<String, Object> args) {
        String target = shortString(args.get("element_id"));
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
        String s = SafeText.redactSensitiveValues(SafeText.redactUrls(
                String.valueOf(raw).replace('\n', ' ').replace('\r', ' ').trim()));
        return s.length() <= 60 ? s : s.substring(0, 60) + "\u2026";
    }
}
