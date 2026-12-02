package org.qainsights.jmeter.ai.agent.loop;

import java.util.Map;
import java.util.Objects;

import org.apache.jmeter.util.JMeterUtils;
import org.qainsights.jmeter.ai.agent.schema.SchemaGrounding;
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
            case "find_correlation_candidates" -> "\u2192 Scan for dynamic correlation values";
            case "apply_correlation" -> "\u2192 Apply correlation extractors";
            case "parameterize_values" -> "\u2192 Parameterize " + shortString(args.get("element_id"));
            case "expand_tools" -> "\u2192 Load additional tools";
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
        if ("update_element_property".equals(call.getName()) && args != null
                && SafeText.isSensitiveFieldName(propertyName(args))) {
            return outcome.isError() ? "Sensitive property not updated." : "Sensitive property updated.";
        }
        String content = outcome.getContent();
        if ("add_element".equals(call.getName()) && !outcome.isError() && args != null) {
            String type = elementType(args);
            if (!type.isEmpty() && content.startsWith("Added " + type + " ")) {
                content = "Added " + displayElementType(type) + content.substring("Added ".length() + type.length());
            }
        }
        return SafeText.redactSensitiveValues(SafeText.redactUrls(content));
    }

    private static String elementType(Map<String, Object> args) {
        return Objects.toString(args.get("element_type"), Objects.toString(args.get("test_class"), "")).trim();
    }

    private static String displayElementType(String type) {
        int separator = type.lastIndexOf('.');
        SchemaGrounding.ElementType element = SCHEMA.get(type.substring(separator + 1));
        if (element == null) {
            return type;
        }
        String label = switch (element.getType()) {
            case "HTTPSamplerProxy" -> JMeterUtils.getResString("web_testing_title", "HTTP Request");
            case "ThreadGroup" -> JMeterUtils.getResString("threadgroup", "Thread Group");
            case "GenericController" -> JMeterUtils.getResString("logic_controller_title", "Simple Controller");
            case "ConfigTestElement" -> JMeterUtils.getResString("url_config_title", "HTTP Request Defaults");
            case "Arguments" -> JMeterUtils.getResString("user_defined_variables", "User Defined Variables");
            case "ResponseAssertion" -> JMeterUtils.getResString("assertion_title", "Response Assertion");
            case "JSONPathAssertion" -> JMeterUtils.getResString("json_assertion_title", "JSON Assertion");
            case "JSONPostProcessor" -> JMeterUtils.getResString("json_post_processor_title", "JSON Extractor");
            case "RegexExtractor" -> JMeterUtils.getResString("regex_extractor_title", "Regular Expression Extractor");
            case "HtmlExtractor" -> JMeterUtils.getResString("html_extractor_title", "CSS Selector Extractor");
            case "HeaderManager" -> JMeterUtils.getResString("header_manager_title", "HTTP Header Manager");
            case "CookieManager" -> JMeterUtils.getResString("cookie_manager_title", "HTTP Cookie Manager");
            case "CacheManager" -> JMeterUtils.getResString("cache_manager_title", "HTTP Cache Manager");
            case "AuthManager" -> JMeterUtils.getResString("auth_manager_title", "HTTP Authorization Manager");
            case "JDBCSampler" -> "JDBC Request";
            case "FTPSampler" -> JMeterUtils.getResString("ftp_testing_title", "FTP Request");
            case "JavaSampler" -> JMeterUtils.getResString("java_request", "Java Request");
            case "SystemSampler" -> JMeterUtils.getResString("system_sampler_title", "OS Process Sampler");
            case "CSVDataSet" -> "CSV Data Set Config";
            case "RunTime" -> JMeterUtils.getResString("runtime_controller_title", "Runtime Controller");
            case "OnceOnlyController" -> JMeterUtils.getResString("once_only_controller_title", "Once Only Controller");
            case "ForeachController" -> JMeterUtils.getResString("foreach_controller_title", "ForEach Controller");
            case "InterleaveControl" -> JMeterUtils.getResString("interleave_control_title", "Interleave Controller");
            case "CounterConfig" -> JMeterUtils.getResString("counter_config_title", "Counter");
            case "RandomVariableConfig" -> "Random Variable";
            default -> element.getType().replaceAll("(?<=[a-z0-9])(?=[A-Z])", " ");
        };
        return label;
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
