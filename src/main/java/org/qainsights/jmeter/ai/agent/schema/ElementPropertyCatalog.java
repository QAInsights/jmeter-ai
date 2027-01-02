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
import java.util.Set;

import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.property.CollectionProperty;
import org.qainsights.jmeter.ai.agent.jmeter.JavaSamplerClients;

/**
 * Curated catalog of the most commonly edited JMeter property keys per element
 * type, so the agent can set values with {@code update_element_property} using
 * exact keys instead of guessing. Keys match JMeter's real property names (the
 * same keys {@code get_element_config} reports for a live element).
 * <p>
 * This covers minimum creation requirements and commonly edited fields, not every JMeter option.
 */
public final class ElementPropertyCatalog {

    private enum InitialValue {
        NATIVE_DEFAULT("usable native default"),
        REQUIRED("required user intent"),
        ALTERNATIVE("required user intent (alternative)"),
        PLAN_DEPENDENT("depends on the plan");

        private final String label;

        InitialValue(String label) {
            this.label = label;
        }
    }

    /** A single settable property: its exact key, value type, description and (if enum-like) allowed values. */
    public static final class Property {
        private final String key;
        private final String type;
        private final String description;
        private final List<String> allowedValues;
        private final boolean strict;
        private final InitialValue initial;

        Property(String key, String type, String description, List<String> allowedValues) {
            this(key, type, description, allowedValues, false);
        }

        Property(String key, String type, String description, List<String> allowedValues, boolean strict) {
            this(key, type, description, allowedValues, strict, InitialValue.NATIVE_DEFAULT);
        }

        private Property(String key, String type, String description, List<String> allowedValues,
                         boolean strict, InitialValue initial) {
            this.key = key;
            this.type = type;
            this.description = description;
            this.allowedValues = allowedValues;
            this.strict = strict;
            this.initial = initial;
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
     * e.g. a CSV Data Set {@code shareMode} of "share mode", or when a required
     * numeric setting is blank. JMeter expressions are accepted.
     */
    public static Optional<String> invalidValueHint(String type, String key, String value) {
        if (value == null || value.contains("${")) {
            return Optional.empty();
        }
        for (Property property : propertiesFor(type)) {
            if (!property.getKey().equals(key)) {
                continue;
            }
            if (value.isBlank()) {
                return property.initial == InitialValue.REQUIRED && switch (property.type) {
                    case "int", "long", "double" -> true;
                    default -> false;
                } ? Optional.of("Cannot clear " + key + " with a blank value. Expected "
                        + property.type + " or a JMeter expression.") : Optional.empty();
            }
            if (!property.isStrict()) {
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
        map.put("userparameters", List.of("UserParameters.names"));
        map.put("modulecontroller", List.of("ModuleController.node_path"));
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
        map.put("backendlistener", List.of("arguments"));
        map.put("javasampler", List.of("arguments"));
        map.put("userparameters", List.of("UserParameters.thread_values"));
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
                    .append(" [").append(p.initial.label).append("] - ").append(p.getDescription());
            if (!p.getAllowedValues().isEmpty()) {
                sb.append(" Allowed: ").append(String.join(", ", p.getAllowedValues())).append('.');
            }
            sb.append('\n');
        }
        sb.append("For creation, pass initial values in add_element.config. "
                + "Use update_element_property for scalar values only. For existing lists, use "
                + "set_property_list for strings and set_structured_property_list for objects.");
        return sb.toString();
    }

    public static String describeCreation(String type) {
        String properties = describe(type);
        return properties.isEmpty() ? "Initial configuration: usable native defaults; no required fields." : properties;
    }

    public static List<String> missingInitialProperties(String type, TestElement element, Set<String> supplied) {
        List<String> missing = new ArrayList<>();
        for (Property property : propertiesFor(type)) {
            if (property.initial != InitialValue.REQUIRED) {
                continue;
            }
            String key = property.key;
            if ("BackendListener".equals(type) && "arguments".equals(key)) {
                var value = element.getProperty(key).getObjectValue();
                if (!supplied.contains(key) || !(value instanceof Arguments args) || !hasBackendEndpoint(element, args)) {
                    missing.add("arguments (include the backend endpoint)");
                }
                continue;
            }
            if ("JDBCSampler".equals(type) && "query".equals(key)
                    && List.of("Commit", "Rollback", "AutoCommit(true)", "AutoCommit(false)")
                            .contains(element.getPropertyAsString("queryType"))) {
                continue;
            }
            if (!supplied.contains(key) || !hasValue(element, key)) {
                missing.add(key);
            }
        }
        if (type.startsWith("JSR223") && !hasValue(element, "script") && !hasValue(element, "filename")) {
            missing.add("script or filename");
        }
        if ("BoundaryExtractor".equals(type) && !supplied.contains("BoundaryExtractor.lboundary")
                && !supplied.contains("BoundaryExtractor.rboundary")) {
            missing.add("BoundaryExtractor.lboundary or BoundaryExtractor.rboundary (empty is allowed)");
        }
        if ("JSONPathAssertion".equals(type) && element.getPropertyAsBoolean("JSONVALIDATION")
                && !element.getPropertyAsBoolean("EXPECT_NULL") && !supplied.contains("EXPECTED_VALUE")) {
            missing.add("EXPECTED_VALUE (may be empty)");
        }
        return missing;
    }

    public static Optional<String> invalidInitialCombination(String type, TestElement element) {
        if ("JSONPostProcessor".equals(type)) {
            String names = element.getPropertyAsString("JSONPostProcessor.referenceNames");
            String paths = element.getPropertyAsString("JSONPostProcessor.jsonPathExprs");
            String defaults = element.getPropertyAsString("JSONPostProcessor.defaultValues");
            if (List.of(names, paths, defaults).stream().noneMatch(value -> value.contains("${"))
                    && (names.split(";").length != paths.split(";").length
                            || names.split(";").length != defaults.split(";").length)) {
                return Optional.of("JSON extractor variable names, paths and defaults must have the same "
                        + "number of semicolon-separated values.");
            }
            String matches = element.getPropertyAsString("JSONPostProcessor.match_numbers");
            if (!matches.isBlank() && !matches.contains("${")) {
                String[] numbers = matches.split(";");
                for (String number : numbers) {
                    try {
                        Integer.parseInt(number.trim());
                    } catch (NumberFormatException e) {
                        return Optional.of("JSONPostProcessor.match_numbers must contain semicolon-separated "
                                + "integers or JMeter expressions.");
                    }
                }
                if (!defaults.contains("${") && numbers.length > defaults.split(";").length) {
                    return Optional.of("JSONPostProcessor.match_numbers cannot contain more entries than "
                            + "JSONPostProcessor.defaultValues.");
                }
            }
        }
        return Optional.empty();
    }

    public static Optional<String> invalidInitialValue(String type, String key, String value) {
        String literal = value.trim();
        if (literal.isEmpty() || literal.contains("${")) {
            return Optional.empty();
        }
        for (Property property : propertiesFor(type)) {
            if (property.key.equals(key)) {
                try {
                    switch (property.type) {
                        case "int" -> Integer.parseInt(literal);
                        case "long" -> Long.parseLong(literal);
                        case "double" -> {
                            if (!Double.isFinite(Double.parseDouble(literal))) {
                                throw new NumberFormatException();
                            }
                        }
                        default -> { }
                    }
                } catch (NumberFormatException e) {
                    return Optional.of("Expected " + property.type + " or a JMeter expression for '" + key + "'.");
                }
            }
        }
        if ("Assertion.test_type".equals(key)) {
            int mask = Integer.parseInt(literal);
            if ((mask & ~63) != 0 || Integer.bitCount(mask & 27) != 1) {
                return Optional.of("Assertion.test_type needs exactly one of 1, 2, 8 or 16, optionally plus 4 or 32.");
            }
        }
        if ("ConstantThroughputTimer".equals(type) && "throughput".equals(key)
                && Double.parseDouble(literal) <= 0) {
            return Optional.of("'throughput' must be greater than zero.");
        }
        return Optional.empty();
    }

    private static boolean hasBackendEndpoint(TestElement element, Arguments arguments) {
        Map<String, String> values = arguments.getArgumentsAsMap();
        String type = element.getPropertyAsString("classname");
        if (type.endsWith(".GraphiteBackendListenerClient")) {
            return !values.getOrDefault("graphiteHost", "").isBlank();
        }
        if (type.endsWith(".InfluxdbBackendListenerClient")) {
            return !values.getOrDefault("influxdbUrl", "").isBlank();
        }
        return values.values().stream().anyMatch(value -> !value.isBlank());
    }

    private static boolean hasValue(TestElement element, String key) {
        if (element.getProperty(key) instanceof CollectionProperty values) {
            for (var value : values) {
                if (!value.getStringValue().isBlank()) {
                    return true;
                }
            }
            return false;
        }
        return !element.getPropertyAsString(key).isBlank();
    }

    private static Map<String, List<Property>> build() {
        Map<String, List<Property>> map = new LinkedHashMap<>();

        put(map, "TestPlan",
                p(JavaSamplerClients.TEST_PLAN_CLASSPATH, "string", "Add directory or jar to classpath. Set with "
                        + "update_element_property using comma-separated local paths; preserve existing entries. "
                        + "Add only trusted JARs or directories explicitly provided by the user."));

        put(map, "JavaSampler",
                p("classname", "string", "Full JavaSamplerClient class name from list_java_sampler_clients. "
                        + "Defaults to JavaTest; matching parameter values are retained."),
                p("arguments", "list<object>", "Client parameter overrides shaped {name, value}."));

        put(map, "BackendListener", p("classname", "string", "Installed backend client (defaults to Graphite)."),
                required("arguments", "list<object>", "Backend parameters shaped {name, value}; include graphiteHost "
                        + "for Graphite or influxdbUrl for InfluxDB. Use the client's endpoint parameter for other clients."));

        put(map, "UserParameters",
                required("UserParameters.names", "list<string>",
                        "Variable names in display order. Editing the list keeps values for retained names."),
                required("UserParameters.thread_values", "list<object>",
                        "One object per user, keyed by variable name; use an empty string for intentionally blank values."),
                p("UserParameters.per_iteration", "bool", "Update once per iteration."));

        put(map, "HTTPSamplerProxy",
                dependent("HTTPSampler.domain", "string",
                        "Server name or IP; can be inherited from HTTP Request Defaults or given in an absolute path."),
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
        put(map, "ConfigTestElement",
                p("HTTPSampler.domain", "string", "Server inherited by in-scope HTTP requests."),
                p("HTTPSampler.port", "int", "Port inherited by in-scope HTTP requests."),
                p("HTTPSampler.protocol", "string", "Protocol inherited by in-scope HTTP requests."),
                p("HTTPSampler.path", "string", "Path inherited by in-scope HTTP requests."),
                p("HTTPSampler.connect_timeout", "int", "Inherited connect timeout in milliseconds."),
                p("HTTPSampler.response_timeout", "int", "Inherited response timeout in milliseconds."));

        put(map, "ThreadGroup",
                p("ThreadGroup.num_threads", "int", "Number of virtual users (threads)."),
                p("ThreadGroup.ramp_time", "int", "Ramp-up period in seconds: time to start all threads "
                        + "(about ramp_time/num_threads between starts). Use 0 to start all threads at once, "
                        + "e.g. when users must run concurrently. Defaults to 1."),
                p("ThreadGroup.scheduler", "bool", "Enable the scheduler (needed for duration/delay)."),
                p("ThreadGroup.duration", "int", "Run duration in seconds (scheduler must be true)."),
                p("ThreadGroup.delay", "int", "Startup delay in seconds (scheduler must be true)."),
                p("ThreadGroup.same_user_on_next_iteration", "bool", "Reuse the same user across iterations."),
                p("LoopController.loops", "int", "Loop count for each user (defaults to one)."));

        put(map, "JDBCSampler", required("dataSource", "string", "Name of the JDBC connection pool variable."),
                required("query", "string", "SQL statement; not used for Commit, Rollback or AutoCommit."),
                p("queryType", "string", "JDBC statement type (defaults to Select Statement)."),
                p("queryArguments", "string", "Prepared/callable statement argument values."),
                p("queryArgumentsTypes", "string", "SQL argument types for prepared/callable statements."));
        put(map, "TCPSampler", required("TCPSampler.server", "string", "TCP server host."),
                required("TCPSampler.port", "int", "TCP server port."),
                p("TCPSampler.request", "string", "Data to send; may be empty."));
        put(map, "FTPSampler", required("FTPSampler.server", "string", "FTP server host."),
                required("FTPSampler.filename", "string", "Remote file path."),
                p("FTPSampler.port", "int", "FTP server port; blank uses the protocol default."),
                p("FTPSampler.upload", "bool", "Upload instead of download."),
                p("FTPSampler.localfilename", "string", "Local file to send or save."),
                p("FTPSampler.inputdata", "string", "Inline data to upload instead of a file."));
        put(map, "SystemSampler", required("SystemSampler.command", "string", "Executable to run."));
        put(map, "ForeachController", required("ForeachController.inputVal", "string", "Input variable prefix."),
                required("ForeachController.returnVal", "string", "Output variable name."));
        put(map, "ModuleController", dependent("ModuleController.node_path", "list<string>",
                "Plan-specific path to the referenced controller; set the target in JMeter."));
        put(map, "TestAction",
                p("ActionProcessor.action", "int", "Flow-control action (defaults to Pause)."),
                p("ActionProcessor.duration", "long", "Pause time in milliseconds (defaults to zero)."),
                p("ActionProcessor.target", "int", "Action target (defaults to current thread)."));
        put(map, "WhileController", p("WhileController.condition", "string", "Condition; blank uses JMeter semantics."));
        put(map, "LoopController", p("LoopController.loops", "int", "Loop count (defaults to one)."));
        put(map, "GenericController");
        put(map, "OnceOnlyController");
        put(map, "TransactionController",
                p("TransactionController.includeTimers", "bool", "Include timer and processing duration."),
                p("TransactionController.parent", "bool", "Generate parent sample."));
        put(map, "RunTime", p("RunTime.seconds", "int", "Maximum controller runtime, defaults to one second."));
        put(map, "InterleaveControl", p("InterleaveControl.accrossThreads", "bool", "Interleave across threads."),
                p("InterleaveControl.style", "int", "Interleave style."));
        put(map, "RandomController", p("InterleaveControl.style", "int", "Selection style."));
        put(map, "ThroughputController",
                p("ThroughputController.style", "int", "Mode: total executions or percentage."),
                p("ThroughputController.maxThroughput", "int", "Maximum number of executions in total mode."),
                p("ThroughputController.percentThroughput", "double", "Percentage of executions in percent mode."),
                p("ThroughputController.perThread", "bool", "Apply throughput per user."));
        put(map, "SwitchController", p("SwitchController.value", "string", "Child name or index; blank uses JMeter's default."));
        put(map, "CounterConfig", required("CounterConfig.name", "string", "Counter variable name."),
                p("CounterConfig.start", "long", "Starting value (defaults to zero)."),
                required("CounterConfig.incr", "long", "Increment."),
                p("CounterConfig.end", "long", "Optional upper bound."));
        put(map, "RandomVariableConfig", required("variableName", "string", "Output variable name."),
                required("maximumValue", "long", "Maximum random value."),
                p("minimumValue", "long", "Minimum random value (defaults to one)."));
        put(map, "RegExUserParameters",
                required("RegExUserParameters.regex_ref_name", "string", "Reference name of the upstream extractor."),
                required("RegExUserParameters.param_names_gr_nr", "int", "Capture group for parameter names."),
                required("RegExUserParameters.param_values_gr_nr", "int", "Capture group for parameter values."));
        put(map, "XPathExtractor", required("XPathExtractor.refname", "string", "Output variable name."),
                required("XPathExtractor.xpathQuery", "string", "XPath expression."));
        put(map, "BoundaryExtractor", required("BoundaryExtractor.refname", "string", "Output variable name."),
                alternative("BoundaryExtractor.lboundary", "Left boundary; supply at least one boundary key. "
                        + "An empty left boundary starts at the beginning of the input."),
                alternative("BoundaryExtractor.rboundary", "Right boundary; supply at least one boundary key. "
                        + "An empty right boundary ends at the end of the input."));
        put(map, "HtmlExtractor", required("HtmlExtractor.refname", "string", "Output variable name."),
                required("HtmlExtractor.expr", "string", "CSS selector."),
                p("HtmlExtractor.attribute", "string", "Attribute to extract; blank extracts text."));
        put(map, "XPathAssertion", p("XPath.xpath", "string", "XPath expression; defaults to /."));
        for (String listener : List.of("ViewResultsTree", "AggregateReport", "SummaryReport")) {
            put(map, listener, p("filename", "string", "Optional results output filename; blank writes no file."));
        }
        put(map, "CookieManager",
                p("CookieManager.clearEachIteration", "bool", "Clear cookies on each iteration (defaults to false)."));
        put(map, "CacheManager",
                p("clearEachIteration", "bool", "Clear cache on each iteration (defaults to false)."),
                p("useExpires", "bool", "Honor cache-control and Expires headers (defaults to true)."));

        put(map, "ConstantTimer",
                p("ConstantTimer.delay", "int", "Fixed delay before each sampler, in milliseconds."));

        put(map, "UniformRandomTimer",
                p("ConstantTimer.delay", "int", "Constant offset added to the random delay, in ms."),
                p("RandomTimer.range", "double", "Maximum random component of the delay, in ms."));

        put(map, "ConstantThroughputTimer",
                required("throughput", "double", "Positive target throughput in samples per minute."),
                oneOf("calcMode", "int", "Throughput scope for pacing (JMeter 5.6.x uses the plain int form below).",
                        "0 (this thread only)", "1 (all active threads)",
                        "2 (all active threads in current thread group)",
                        "3 (all active threads, shared)",
                        "4 (all active threads in current thread group, shared)"));

        put(map, "LoopController",
                p("LoopController.loops", "int", "Iteration count; -1 or continue_forever loops indefinitely."),
                p("LoopController.continue_forever", "bool", "Loop forever regardless of the loop count."));

        put(map, "IfController",
                required("IfController.condition", "string", "Condition; in expression mode it must resolve to true to run the children."),
                p("IfController.useExpression", "bool", "Interpret the condition as an expression (recommended)."),
                p("IfController.evaluateAll", "bool", "Evaluate the condition for every child."));

        put(map, "WhileController",
                p("WhileController.condition", "string", "Loop while this expression is true (blank/LAST supported)."));

        put(map, "TransactionController",
                p("TransactionController.parent", "bool", "Generate a parent sample for the transaction."),
                p("TransactionController.includeTimers", "bool", "Include timer/processor time in the transaction."));

        put(map, "CSVDataSet",
                required("filename", "string", "Path to the CSV file."),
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
                required("Asserion.test_strings", "list<string>",
                        "Patterns to test (note: JMeter's own property name has a typo, 'Asserion'). "
                                + "Not settable via update_element_property - use set_property_list instead."));

        put(map, "RegexExtractor",
                required("RegexExtractor.refname", "string", "Variable name to store the captured value."),
                required("RegexExtractor.regex", "string", "Regular expression with a capture group."),
                required("RegexExtractor.template", "string", "Group template, e.g. $1$."),
                p("RegexExtractor.match_number", "int", "Match to use: 0=random, n=nth, -1=all."),
                p("RegexExtractor.default", "string", "Default value when no match is found."));

        put(map, "JSONPostProcessor",
                required("JSONPostProcessor.referenceNames", "string", "Variable name(s) to store extracted value(s)."),
                required("JSONPostProcessor.jsonPathExprs", "string", "JSONPath expression(s), e.g. $.token."),
                p("JSONPostProcessor.match_numbers", "string", "Semicolon-separated match numbers: 0=random, n=nth, -1=all."),
                p("JSONPostProcessor.defaultValues", "string", "Default value when no match is found."));

        put(map, "DebugSampler",
                p("displayJMeterProperties", "bool", "Include JMeter properties in the output."),
                p("displayJMeterVariables", "bool", "Include JMeter variables in the output."),
                p("displaySystemProperties", "bool", "Include system properties in the output."));
        put(map, "DebugPostProcessor",
                p("displayJMeterProperties", "bool", "Include JMeter properties in the output."),
                p("displayJMeterVariables", "bool", "Include JMeter variables in the output."),
                p("displaySamplerProperties", "bool", "Include sampler properties in the output."),
                p("displaySystemProperties", "bool", "Include system properties in the output."));

        put(map, "JSR223Sampler",
                alternative("script", "Script body to execute if filename is not supplied."),
                p("scriptLanguage", "string",
                        "Scripting engine; availability depends on installed JSR223 engines. groovy is bundled and recommended.",
                        "groovy", "beanshell", "javascript", "jexl3"),
                p("parameters", "string", "String available to the script as the Parameters/args variable."),
                p("cacheKey", "string", "Compiled-script cache key; blank disables caching."),
                alternative("filename", "External script file path (used instead of script)."));

        put(map, "JSR223PreProcessor",
                alternative("script", "Script body to execute before the sampler runs if filename is not supplied."),
                p("scriptLanguage", "string",
                        "Scripting engine; availability depends on installed JSR223 engines. groovy is bundled and recommended.",
                        "groovy", "beanshell", "javascript", "jexl3"),
                p("parameters", "string", "String available to the script as the Parameters/args variable."),
                p("cacheKey", "string", "Compiled-script cache key; blank disables caching."),
                alternative("filename", "External script file path (used instead of script)."));

        put(map, "JSR223PostProcessor",
                alternative("script", "Script body to execute after the sampler runs if filename is not supplied."),
                p("scriptLanguage", "string",
                        "Scripting engine; availability depends on installed JSR223 engines. groovy is bundled and recommended.",
                        "groovy", "beanshell", "javascript", "jexl3"),
                p("parameters", "string", "String available to the script as the Parameters/args variable."),
                p("cacheKey", "string", "Compiled-script cache key; blank disables caching."),
                alternative("filename", "External script file path (used instead of script)."));

        put(map, "JSR223Timer", alternative("script", "Script returning a delay in milliseconds if no file is supplied."),
                alternative("filename", "External script file path (used instead of script)."),
                p("scriptLanguage", "string", "JSR223 engine (defaults to groovy)."));
        put(map, "JSR223Assertion", alternative("script", "Script that evaluates the sample if no file is supplied."),
                alternative("filename", "External script file path (used instead of script)."),
                p("scriptLanguage", "string", "JSR223 engine (defaults to groovy)."));

        put(map, "DurationAssertion",
                required("DurationAssertion.duration", "long", "Maximum allowed sample duration, in milliseconds."));

        put(map, "SizeAssertion",
                required("SizeAssertion.size", "long", "Response size to compare against, in bytes."),
                oneOf("SizeAssertion.operator", "int", "Comparison operator.",
                        "1 (equal)", "2 (not equal)", "3 (greater than)", "4 (less than)",
                        "5 (greater-or-equal)", "6 (less-or-equal)"));

        put(map, "JSONPathAssertion",
                required("JSON_PATH", "string", "JSONPath expression to evaluate, e.g. $.status."),
                p("EXPECTED_VALUE", "string", "Supply when JSONVALIDATION is true and EXPECT_NULL is false; "
                        + "an empty string is allowed."),
                p("JSONVALIDATION", "bool", "Enable validating the extracted value against EXPECTED_VALUE."),
                p("EXPECT_NULL", "bool", "Assert the extracted value is null."),
                p("INVERT", "bool", "Invert the assertion result."),
                p("ISREGEX", "bool", "Treat EXPECTED_VALUE as a regular expression."));

        put(map, "GaussianRandomTimer",
                p("ConstantTimer.delay", "int", "Constant offset added to the random delay, in ms."),
                p("RandomTimer.range", "double", "Standard deviation of the Gaussian random delay, in ms."));
        put(map, "PoissonRandomTimer",
                p("ConstantTimer.delay", "int", "Constant offset added to the random delay, in ms."),
                p("RandomTimer.range", "double", "Lambda for the Poisson distribution."));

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

    private static Property required(String key, String type, String description) {
        return new Property(key, type, description, List.of(), false, InitialValue.REQUIRED);
    }

    private static Property alternative(String key, String description) {
        return new Property(key, "string", description, List.of(), false, InitialValue.ALTERNATIVE);
    }

    private static Property dependent(String key, String type, String description) {
        return new Property(key, type, description, List.of(), false, InitialValue.PLAN_DEPENDENT);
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
