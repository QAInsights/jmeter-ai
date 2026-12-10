package org.qainsights.jmeter.ai.agent.schema;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.qainsights.jmeter.ai.agent.jmeter.JavaSamplerClients;

/**
 * Curated catalog of the most commonly edited JMeter property keys per element
 * type, so the agent can set values with {@code update_element_property} using
 * exact keys instead of guessing. Keys match JMeter's real property names (the
 * same keys {@code get_element_config} reports for a live element).
 * <p>
 * This is a representative subset of high-value types, not an exhaustive list.
 * For any type not covered here, the agent should add the element and inspect it
 * live with {@code get_element_config}.
 */
public final class ElementPropertyCatalog {

    /** A single settable property: its exact key, value type, description and (if enum-like) allowed values. */
    public static final class Property {
        private final String key;
        private final String type;
        private final String description;
        private final List<String> allowedValues;
        private final boolean strict;

        Property(String key, String type, String description, List<String> allowedValues) {
            this(key, type, description, allowedValues, false);
        }

        Property(String key, String type, String description, List<String> allowedValues, boolean strict) {
            this.key = key;
            this.type = type;
            this.description = description;
            this.allowedValues = allowedValues;
            this.strict = strict;
        }

        public String getKey() {
            return key;
        }

        public String getType() {
            return type;
        }

        public String getDescription() {
            return description;
        }

        /** Literal values (or "value (meaning)" pairs) this property accepts; empty when free-form. */
        public List<String> getAllowedValues() {
            return allowedValues;
        }

        /** True when JMeter rejects anything outside {@link #getAllowedValues()} (or a {@code ${...}} expression). */
        public boolean isStrict() {
            return strict;
        }

        /** The literal part of each allowed value, without the "(meaning)" suffix. */
        public List<String> allowedLiterals() {
            List<String> literals = new ArrayList<>();
            for (String allowed : allowedValues) {
                int meaning = allowed.indexOf(" (");
                literals.add(meaning < 0 ? allowed : allowed.substring(0, meaning));
            }
            return literals;
        }
    }

    private static final Map<String, List<Property>> BY_TYPE = build();

    private ElementPropertyCatalog() {
    }

    /** Common properties for a logical type (case-insensitive); empty if none curated. */
    public static List<Property> propertiesFor(String type) {
        if (type == null) {
            return Collections.emptyList();
        }
        return BY_TYPE.getOrDefault(type.toLowerCase(Locale.ROOT), Collections.emptyList());
    }

    public static Optional<String> resolveScalarProperty(String type, String key) {
        if (key == null) {
            return Optional.empty();
        }
        String requested = key.trim();
        if ("TestPlan".equalsIgnoreCase(type) && "TestPlan.user_classpath".equalsIgnoreCase(requested)) {
            return Optional.of(JavaSamplerClients.TEST_PLAN_CLASSPATH);
        }
        return propertiesFor(type).stream()
                .filter(property -> !property.getType().startsWith("list<"))
                .map(Property::getKey)
                .filter(canonical -> canonical.equalsIgnoreCase(requested))
                .findFirst();
    }

    /** Curated property keys whose final segment matches {@code suffix}, in catalog order. */
    public static List<String> keysWithSuffix(String suffix) {
        if (suffix == null || suffix.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String requested = suffix.trim();
        LinkedHashSet<String> keys = new LinkedHashSet<>();
        for (List<Property> properties : BY_TYPE.values()) {
            for (Property property : properties) {
                String key = property.getKey();
                int dot = key.lastIndexOf('.');
                String keySuffix = dot < 0 ? key : key.substring(dot + 1);
                if (keySuffix.equalsIgnoreCase(requested)) {
                    keys.add(key);
                }
            }
        }
        return new ArrayList<>(keys);
    }

    /**
     * Error hint when {@code value} is not an allowed literal of a strict enum-like property,
     * e.g. a CSV Data Set {@code shareMode} of "share mode". Empty values and JMeter
     * expressions are accepted.
     */
    public static Optional<String> invalidValueHint(String type, String key, String value) {
        if (value == null || value.trim().isEmpty() || value.contains("${")) {
            return Optional.empty();
        }
        for (Property property : propertiesFor(type)) {
            if (!property.getKey().equals(key) || !property.isStrict()) {
                continue;
            }
            List<String> literals = property.allowedLiterals();
            if (literals.contains(value.trim())) {
                return Optional.empty();
            }
            return Optional.of("Invalid value '" + value + "' for " + key + ". Use exactly one of: "
                    + String.join(", ", literals) + ".");
        }
        return Optional.empty();
    }

    private static final Map<String, List<String>> LIST_PROPERTIES_BY_TYPE = buildListProperties();
    private static final Map<String, Map<String, String>> LIST_PROPERTY_ALIASES = buildListPropertyAliases();

    /**
     * True when {@code property} is a curated flat string-list property for
     * {@code type} - i.e. safe to write with {@code set_property_list}. Kept
     * as an explicit allowlist (rather than sniffing the live property's
     * runtime shape) so an accidentally-empty structured collection (e.g. a
     * header/argument list with zero entries) is never mistaken for one.
     */
    public static boolean isFlatStringListProperty(String type, String property) {
        if (type == null || property == null) {
            return false;
        }
        return LIST_PROPERTIES_BY_TYPE
                .getOrDefault(type.toLowerCase(Locale.ROOT), Collections.emptyList())
                .contains(property);
    }

    /**
     * Resolves {@code property} to the canonical curated flat string-list key
     * for {@code type}, accepting case-insensitive matches and common aliases
     * (such as {@code Assertion.test_strings} for JMeter's {@code Asserion.test_strings}).
     */
    public static Optional<String> resolveFlatStringListProperty(String type, String property) {
        if (type == null || property == null) {
            return Optional.empty();
        }
        String typeKey = type.toLowerCase(Locale.ROOT);
        String trimmed = property.trim();
        for (String canonical : LIST_PROPERTIES_BY_TYPE.getOrDefault(typeKey, Collections.emptyList())) {
            if (canonical.equalsIgnoreCase(trimmed)) {
                return Optional.of(canonical);
            }
        }
        Map<String, String> aliases = LIST_PROPERTY_ALIASES.get(typeKey);
        if (aliases != null) {
            String resolved = aliases.get(trimmed.toLowerCase(Locale.ROOT));
            if (resolved != null) {
                return Optional.of(resolved);
            }
        }
        return Optional.empty();
    }

    /** Canonical flat string-list property keys supported for {@code type}. */
    public static List<String> flatStringListPropertiesFor(String type) {
        if (type == null) {
            return Collections.emptyList();
        }
        return LIST_PROPERTIES_BY_TYPE.getOrDefault(type.toLowerCase(Locale.ROOT), Collections.emptyList());
    }

    private static Map<String, List<String>> buildListProperties() {
        Map<String, List<String>> map = new LinkedHashMap<>();
        map.put("responseassertion", Collections.singletonList("Asserion.test_strings"));
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Map<String, String>> buildListPropertyAliases() {
        Map<String, String> responseAssertionAliases = new LinkedHashMap<>();
        responseAssertionAliases.put("assertion.test_strings", "Asserion.test_strings");
        responseAssertionAliases.put("test_strings", "Asserion.test_strings");
        responseAssertionAliases.put("patterns", "Asserion.test_strings");
        Map<String, Map<String, String>> map = new LinkedHashMap<>();
        map.put("responseassertion", Collections.unmodifiableMap(responseAssertionAliases));
        return Collections.unmodifiableMap(map);
    }

    private static final Map<String, List<String>> STRUCTURED_LIST_PROPERTIES_BY_TYPE = buildStructuredListProperties();

    /**
     * True when {@code property} is a curated structured-list property (entries
     * are objects with named fields, e.g. headers or auth records) for
     * {@code type} - i.e. safe to write with {@code set_structured_property_list}.
     * Kept as an explicit allowlist for the same reason as
     * {@link #isFlatStringListProperty}.
     */
    public static boolean isStructuredListProperty(String type, String property) {
        if (type == null || property == null) {
            return false;
        }
        return STRUCTURED_LIST_PROPERTIES_BY_TYPE
                .getOrDefault(type.toLowerCase(Locale.ROOT), Collections.emptyList())
                .contains(property);
    }

    /**
     * Resolves {@code property} to the canonical curated structured-list key
     * for {@code type}, accepting case-insensitive matches (e.g.
     * {@code HTTPSampler.Arguments} -> {@code HTTPsampler.Arguments}).
     */
    public static Optional<String> resolveStructuredListProperty(String type, String property) {
        if (type == null || property == null) {
            return Optional.empty();
        }
        String typeKey = type.toLowerCase(Locale.ROOT);
        String trimmed = property.trim();
        for (String canonical : STRUCTURED_LIST_PROPERTIES_BY_TYPE.getOrDefault(typeKey, Collections.emptyList())) {
            if (canonical.equalsIgnoreCase(trimmed)) {
                return Optional.of(canonical);
            }
        }
        return Optional.empty();
    }

    /** Canonical structured-list property keys supported for {@code type}. */
    public static List<String> structuredListPropertiesFor(String type) {
        if (type == null) {
            return Collections.emptyList();
        }
        return STRUCTURED_LIST_PROPERTIES_BY_TYPE.getOrDefault(type.toLowerCase(Locale.ROOT), Collections.emptyList());
    }

    private static Map<String, List<String>> buildStructuredListProperties() {
        Map<String, List<String>> map = new LinkedHashMap<>();
        map.put("headermanager", Collections.singletonList("HeaderManager.headers"));
        map.put("arguments", Collections.singletonList("Arguments.arguments"));
        map.put("authmanager", Collections.singletonList("AuthManager.auth_list"));
        map.put("httpsamplerproxy", Collections.singletonList("HTTPsampler.Arguments"));
        return Collections.unmodifiableMap(map);
    }

    /**
     * Renders a human-readable "Common properties" block for the given type, or an
     * empty string when no properties are curated for it.
     */
    public static String describe(String type) {
        List<Property> props = propertiesFor(type);
        if (props.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder("Common properties (key : type - description):\n");
        for (Property p : props) {
            sb.append("- ").append(p.getKey()).append(" : ").append(p.getType())
                    .append(" - ").append(p.getDescription());
            if (!p.getAllowedValues().isEmpty()) {
                sb.append(" Allowed: ").append(String.join(", ", p.getAllowedValues())).append('.');
            }
            sb.append('\n');
        }
        sb.append("Use update_element_property for scalar values only. For lists, use the tool named in "
                + "the property's description. Use the exact property keys above.");
        return sb.toString();
    }

    private static Map<String, List<Property>> build() {
        Map<String, List<Property>> map = new LinkedHashMap<>();

        put(map, "TestPlan",
                p(JavaSamplerClients.TEST_PLAN_CLASSPATH, "string", "Add directory or jar to classpath. Set with "
                        + "update_element_property using comma-separated local paths; preserve existing entries. "
                        + "Add only trusted JARs or directories explicitly provided by the user."));

        put(map, "JavaSampler",
                p("classname", "string", "Full JavaSamplerClient class name from list_java_sampler_clients. "
                        + "Set it on add_element or update_element_property; matching parameter values are retained."));

        put(map, "HTTPSamplerProxy",
                p("HTTPSampler.domain", "string", "Server name or IP (no scheme), e.g. example.com."),
                p("HTTPSampler.port", "int", "Server port; blank for protocol default."),
                p("HTTPSampler.protocol", "string", "Scheme used to build the request URL.", "http", "https"),
                p("HTTPSampler.path", "string", "Request path, e.g. /login."),
                p("HTTPSampler.method", "string", "HTTP method to use.",
                        "GET", "POST", "PUT", "DELETE", "HEAD", "OPTIONS", "TRACE", "PATCH"),
                p("HTTPSampler.contentEncoding", "string", "Request body/content encoding, e.g. UTF-8."),
                p("HTTPSampler.follow_redirects", "bool", "Follow HTTP redirects (true/false)."),
                p("HTTPSampler.use_keepalive", "bool", "Reuse the connection (Keep-Alive)."),
                p("HTTPSampler.postBodyRaw", "bool", "Send the raw body instead of form parameters."),
                p("HTTPSampler.connect_timeout", "int", "Connect timeout in milliseconds."),
                p("HTTPSampler.response_timeout", "int", "Response timeout in milliseconds."),
                p("HTTPsampler.Arguments", "list<object>",
                        "This request's own parameters (the 'Parameters'/'Body Data' table). Not settable via "
                                + "update_element_property - use set_structured_property_list with entries shaped "
                                + "{name, value}."));

        put(map, "ThreadGroup",
                p("ThreadGroup.num_threads", "int", "Number of virtual users (threads)."),
                p("ThreadGroup.ramp_time", "int", "Ramp-up period in seconds: time to start all threads "
                        + "(about ramp_time/num_threads between starts). Use 0 to start all threads at once, "
                        + "e.g. when users must run concurrently. Defaults to 1."),
                p("ThreadGroup.scheduler", "bool", "Enable the scheduler (needed for duration/delay)."),
                p("ThreadGroup.duration", "int", "Run duration in seconds (scheduler must be true)."),
                p("ThreadGroup.delay", "int", "Startup delay in seconds (scheduler must be true)."),
                p("ThreadGroup.same_user_on_next_iteration", "bool", "Reuse the same user across iterations."));

        put(map, "ConstantTimer",
                p("ConstantTimer.delay", "int", "Fixed delay before each sampler, in milliseconds."));

        put(map, "UniformRandomTimer",
                p("ConstantTimer.delay", "int", "Constant offset added to the random delay, in ms."),
                p("RandomTimer.range", "double", "Maximum random component of the delay, in ms."));

        put(map, "ConstantThroughputTimer",
                p("throughput", "double", "Target throughput in samples per minute."),
                oneOf("calcMode", "int", "Throughput scope for pacing (JMeter 5.6.x uses the plain int form below).",
                        "0 (this thread only)", "1 (all active threads)",
                        "2 (all active threads in current thread group)",
                        "3 (all active threads, shared)",
                        "4 (all active threads in current thread group, shared)"));

        put(map, "LoopController",
                p("LoopController.loops", "int", "Iteration count; -1 or continue_forever loops indefinitely."),
                p("LoopController.continue_forever", "bool", "Loop forever regardless of the loop count."));

        put(map, "IfController",
                p("IfController.condition", "string", "Condition expression or (with useExpression) a __groovy/JS expr."),
                p("IfController.useExpression", "bool", "Interpret the condition as an expression (recommended)."),
                p("IfController.evaluateAll", "bool", "Evaluate the condition for every child."));

        put(map, "WhileController",
                p("WhileController.condition", "string", "Loop while this expression is true (blank/LAST supported)."));

        put(map, "TransactionController",
                p("TransactionController.parent", "bool", "Generate a parent sample for the transaction."),
                p("TransactionController.includeTimers", "bool", "Include timer/processor time in the transaction."));

        put(map, "CSVDataSet",
                p("filename", "string", "Path to the CSV file."),
                p("variableNames", "string", "Comma-separated variable names for the columns."),
                p("delimiter", "string", "Column delimiter (default ,)."),
                p("ignoreFirstLine", "bool", "Skip the first line (header)."),
                p("recycle", "bool", "Restart from the top at end of file."),
                p("stopThread", "bool", "Stop the thread at end of file."),
                oneOf("shareMode", "string",
                        "Sharing scope; must be exactly one of the literal values below.",
                        "shareMode.all (all threads)", "shareMode.group (current thread group)",
                        "shareMode.thread (current thread)"));

        put(map, "ResponseAssertion",
                oneOf("Assertion.test_field", "string", "Field of the sample result to test.",
                        "Assertion.response_data", "Assertion.response_code", "Assertion.response_message",
                        "Assertion.response_headers", "Assertion.request_headers", "Assertion.request_data",
                        "Assertion.response_data_as_document", "Assertion.sample_label"),
                p("Assertion.test_type", "int",
                        "Bitmask: pick exactly one base value, optionally add 4 and/or 32 as modifiers.",
                        "1 (Matches)", "2 (Contains)", "8 (Equals)", "16 (Substring)",
                        "4 (Not, additive modifier)", "32 (Or, additive modifier)"),
                p("Asserion.test_strings", "list<string>",
                        "Patterns to test (note: JMeter's own property name has a typo, 'Asserion'). "
                                + "Not settable via update_element_property - use set_property_list instead."));

        put(map, "RegexExtractor",
                p("RegexExtractor.refname", "string", "Variable name to store the captured value."),
                p("RegexExtractor.regex", "string", "Regular expression with a capture group."),
                p("RegexExtractor.template", "string", "Group template, e.g. $1$."),
                p("RegexExtractor.match_number", "int", "Match to use: 0=random, n=nth, -1=all."),
                p("RegexExtractor.default", "string", "Default value when no match is found."));

        put(map, "JSONPostProcessor",
                p("JSONPostProcessor.referenceNames", "string", "Variable name(s) to store extracted value(s)."),
                p("JSONPostProcessor.jsonPathExprs", "string", "JSONPath expression(s), e.g. $.token."),
                p("JSONPostProcessor.match_numbers", "int", "Match to use: 0=random, n=nth, -1=all."),
                p("JSONPostProcessor.defaultValues", "string", "Default value when no match is found."));

        put(map, "DebugSampler",
                p("displayJMeterProperties", "bool", "Include JMeter properties in the output."),
                p("displayJMeterVariables", "bool", "Include JMeter variables in the output."),
                p("displaySystemProperties", "bool", "Include system properties in the output."));

        put(map, "JSR223Sampler",
                p("script", "string", "Script body to execute."),
                p("scriptLanguage", "string",
                        "Scripting engine; availability depends on installed JSR223 engines. groovy is bundled and recommended.",
                        "groovy", "beanshell", "javascript", "jexl3"),
                p("parameters", "string", "String available to the script as the Parameters/args variable."),
                p("cacheKey", "string", "Compiled-script cache key; blank disables caching."),
                p("filename", "string", "Optional external script file path (used instead of script)."));

        put(map, "JSR223PreProcessor",
                p("script", "string", "Script body to execute before the sampler runs."),
                p("scriptLanguage", "string",
                        "Scripting engine; availability depends on installed JSR223 engines. groovy is bundled and recommended.",
                        "groovy", "beanshell", "javascript", "jexl3"),
                p("parameters", "string", "String available to the script as the Parameters/args variable."),
                p("cacheKey", "string", "Compiled-script cache key; blank disables caching."),
                p("filename", "string", "Optional external script file path (used instead of script)."));

        put(map, "JSR223PostProcessor",
                p("script", "string", "Script body to execute after the sampler runs."),
                p("scriptLanguage", "string",
                        "Scripting engine; availability depends on installed JSR223 engines. groovy is bundled and recommended.",
                        "groovy", "beanshell", "javascript", "jexl3"),
                p("parameters", "string", "String available to the script as the Parameters/args variable."),
                p("cacheKey", "string", "Compiled-script cache key; blank disables caching."),
                p("filename", "string", "Optional external script file path (used instead of script)."));

        put(map, "DurationAssertion",
                p("DurationAssertion.duration", "long", "Maximum allowed sample duration, in milliseconds."));

        put(map, "SizeAssertion",
                p("SizeAssertion.size", "long", "Response size to compare against, in bytes."),
                oneOf("SizeAssertion.operator", "int", "Comparison operator.",
                        "1 (equal)", "2 (not equal)", "3 (greater than)", "4 (less than)",
                        "5 (greater-or-equal)", "6 (less-or-equal)"));

        put(map, "JSONPathAssertion",
                p("JSON_PATH", "string", "JSONPath expression to evaluate, e.g. $.status."),
                p("EXPECTED_VALUE", "string", "Expected value at that path (only checked if JSONVALIDATION is true)."),
                p("JSONVALIDATION", "bool", "Enable validating the extracted value against EXPECTED_VALUE."),
                p("EXPECT_NULL", "bool", "Assert the extracted value is null."),
                p("INVERT", "bool", "Invert the assertion result."),
                p("ISREGEX", "bool", "Treat EXPECTED_VALUE as a regular expression."));

        put(map, "GaussianRandomTimer",
                p("ConstantTimer.delay", "int", "Constant offset added to the random delay, in ms."),
                p("RandomTimer.range", "double", "Standard deviation of the Gaussian random delay, in ms."));

        put(map, "HeaderManager",
                p("HeaderManager.headers", "list<object>",
                        "HTTP headers to send. Not settable via update_element_property - use "
                                + "set_structured_property_list with entries shaped {name, value}."));

        put(map, "Arguments",
                p("Arguments.arguments", "list<object>",
                        "Name/value pairs (User Defined Variables, or an HTTP Request's parameters). Not settable "
                                + "via update_element_property - use set_structured_property_list with entries "
                                + "shaped {name, value}."));

        put(map, "AuthManager",
                p("AuthManager.auth_list", "list<object>",
                        "Per-URL credentials. Not settable via update_element_property - use "
                                + "set_structured_property_list with entries shaped {url, username, password, "
                                + "domain, realm, mechanism}; mechanism is one of BASIC_DIGEST, BASIC, DIGEST, KERBEROS."));

        return Collections.unmodifiableMap(map);
    }

    private static void put(Map<String, List<Property>> map, String type, Property... props) {
        map.put(type.toLowerCase(Locale.ROOT),
                Collections.unmodifiableList(new ArrayList<>(Arrays.asList(props))));
    }

    private static Property p(String key, String type, String description) {
        return new Property(key, type, description, Collections.emptyList());
    }

    /** Overload for enum-like properties; each entry is a literal value or a "value (meaning)" pair. */
    private static Property p(String key, String type, String description, String... allowedValues) {
        return new Property(key, type, description,
                Collections.unmodifiableList(new ArrayList<>(Arrays.asList(allowedValues))));
    }

    /** Like the enum-like overload, but values outside {@code allowedValues} are rejected. */
    private static Property oneOf(String key, String type, String description, String... allowedValues) {
        return new Property(key, type, description,
                Collections.unmodifiableList(new ArrayList<>(Arrays.asList(allowedValues))), true);
    }
}
