package org.qainsights.jmeter.ai.gui;

import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.jmeter.assertions.Assertion;
import org.apache.jmeter.assertions.DurationAssertion;
import org.apache.jmeter.assertions.JSONPathAssertion;
import org.apache.jmeter.assertions.ResponseAssertion;
import org.apache.jmeter.assertions.SizeAssertion;
import org.apache.jmeter.config.Argument;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.config.ConfigTestElement;
import org.apache.jmeter.config.CSVDataSet;
import org.apache.jmeter.control.Controller;
import org.apache.jmeter.control.ForeachController;
import org.apache.jmeter.control.IfController;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.control.ModuleController;
import org.apache.jmeter.control.SwitchController;
import org.apache.jmeter.control.TestFragmentController;
import org.apache.jmeter.control.ThroughputController;
import org.apache.jmeter.control.TransactionController;
import org.apache.jmeter.control.WhileController;
import org.apache.jmeter.extractor.BoundaryExtractor;
import org.apache.jmeter.extractor.RegexExtractor;
import org.apache.jmeter.extractor.XPath2Extractor;
import org.apache.jmeter.extractor.XPathExtractor;
import org.apache.jmeter.extractor.json.jsonpath.JSONPostProcessor;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.config.gui.HttpDefaultsGui;
import org.apache.jmeter.protocol.http.control.AuthManager;
import org.apache.jmeter.protocol.http.control.CacheManager;
import org.apache.jmeter.protocol.http.control.CookieManager;
import org.apache.jmeter.protocol.http.control.Header;
import org.apache.jmeter.protocol.http.control.HeaderManager;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jmeter.samplers.Sampler;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.property.CollectionProperty;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.MultiProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;
import org.apache.jmeter.testelement.property.TestElementProperty;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.timers.ConstantThroughputTimer;
import org.apache.jmeter.timers.ConstantTimer;
import org.apache.jmeter.timers.GaussianRandomTimer;
import org.apache.jmeter.timers.RandomTimer;
import org.apache.jmeter.util.JSR223TestElement;
import org.qainsights.jmeter.ai.param.ParameterPlacement;

public final class PlanPeekDetails {
    private static final Pattern VARIABLE = Pattern.compile("\\$\\{([^{}]+)}");
    private static final Pattern ABSOLUTE_HTTP_URL = Pattern.compile("(?i)^https?://");

    public enum Confidence {
        CONFIRMED,
        POSSIBLE,
        UNDEFINED
    }

    public record VariableUse(String name, String source, Confidence confidence) {
    }

    public record Details(String type, String method, String url, List<String> assertions, List<VariableUse> variables) {
    }

    /** One key-value row in an inspector section; {@code masked} values render as bullets. */
    public record Entry(String label, String value, boolean masked) {
        public Entry(String label, String value) {
            this(label, value, false);
        }
    }

    /** A titled group of key-value entries in the inspector. */
    public record Section(String title, List<Entry> entries) {
    }

    /** A monospace preview block (script, condition, expression, body). */
    public record CodeBlock(String label, String language, String code) {
    }

    /** A child post-processor: extracted variable and its expression. */
    public record ExtractorUse(String variable, String expression) {
    }

    /** Structured, domain-aware property inspection for one tree node. */
    public record Inspection(
            String type,
            String method,
            String url,
            String inheritedDefaults,
            List<Entry> headers,
            List<Entry> parameters,
            String body,
            List<String> assertions,
            List<ExtractorUse> extractors,
            List<VariableUse> variables,
            List<String> definedVariables,
            List<Section> sections,
            List<CodeBlock> codeBlocks) {
    }

    /** Live plan census for the peek footer. */
    public record Census(int threadGroups, int requests, int warnings) {
    }

    private PlanPeekDetails() {
    }

    public static String summary(TestElement element) {
        if (element == null) {
            return "";
        }
        if (element instanceof AbstractThreadGroup group) {
            Controller samplerController = safeSamplerController(group);
            if (!(samplerController instanceof LoopController loop)) {
                return "";
            }
            String loops = loopValue(loop);
            String loopSummary = "-1".equals(loops) ? "∞ loops" : loops + " loops";
            return propertyValue(group, AbstractThreadGroup.NUM_THREADS) + " users · ramp-up "
                    + propertyValue(element, ThreadGroup.RAMP_TIME) + "s · " + loopSummary;
        }
        if (element instanceof IfController conditional) {
            String condition = conditional.getCondition();
            if (condition == null || condition.isBlank()) {
                return "";
            }
            condition = condition.trim();
            return condition.length() > 60 ? condition.substring(0, 59) + "…" : condition;
        }
        if (element instanceof WhileController conditional) {
            String condition = conditional.getPropertyAsString("WhileController.condition");
            return condition == null ? "" : condition;
        }
        if (element instanceof HTTPSamplerBase sampler) {
            String method = sampler.getMethod();
            String path = sampler.getPropertyAsString(HTTPSamplerBase.PATH);
            path = path == null ? "" : path.trim();
            if (ABSOLUTE_HTTP_URL.matcher(path).find()) {
                return (method == null ? "" : method) + " " + path;
            }
            if (path.isBlank()) {
                path = "/";
            } else if (!path.startsWith("/")) {
                path = "/" + path;
            }
            return (method == null ? "" : method) + " " + path;
        }
        if (element instanceof CSVDataSet csv) {
            String filename = csvString(csv, "filename", csv.getFilename());
            return filename.isBlank() ? "" : filename;
        }
        if (element instanceof ForeachController foreach) {
            String input = foreach.getPropertyAsString("ForeachController.inputVal");
            String output = foreach.getPropertyAsString("ForeachController.returnVal");
            if (input.isBlank()) {
                return "";
            }
            return output.isBlank() ? "${" + input.trim() + "}" : "${" + input.trim() + "} → ${" + output.trim() + "}";
        }
        if (element instanceof LoopController loop) {
            String loops = loopValue(loop);
            return "-1".equals(loops) ? "infinite" : loops + " loops";
        }
        if (element instanceof TransactionController transaction) {
            String base = transaction.isGenerateParentSample() ? "parent sample" : "no parent sample";
            return transaction.isIncludeTimers() ? base + " · timers" : base;
        }
        if (element instanceof ThroughputController throughput) {
            String suffix = throughput.isPerThread() ? " · per user" : "";
            if (throughput.getStyle() == ThroughputController.BYPERCENT) {
                String percent = throughput.getPercentThroughput();
                percent = percent == null ? "" : percent.trim();
                return percent.isBlank() ? "" : percent + "% executions" + suffix;
            }
            String max = throughput.getMaxThroughput();
            max = max == null ? "" : max.trim();
            if (max.isBlank()) {
                return "";
            }
            return max + ("1".equals(max) ? " execution" : " executions") + suffix;
        }
        if (element instanceof ModuleController module) {
            List<?> path = module.getNodePath();
            if (path == null || path.isEmpty()) {
                return "";
            }
            return "→ " + path.get(path.size() - 1);
        }
        if (element instanceof SwitchController switchController) {
            String value = switchController.getPropertyAsString("SwitchController.value");
            return value == null || value.isBlank() ? "" : value.trim();
        }
        if (element instanceof ConstantThroughputTimer timer) {
            String throughputValue = timer.getPropertyAsString(ConstantThroughputTimer.THROUGHPUT).trim();
            return throughputValue.isBlank() ? "" : throughputValue + " req/min";
        }
        if (element instanceof GaussianRandomTimer gaussian) {
            String delay = gaussian.getPropertyAsString(ConstantTimer.DELAY).trim();
            String deviation = gaussian.getPropertyAsString(RandomTimer.RANGE).trim();
            if (delay.isBlank() && deviation.isBlank()) {
                return "";
            }
            return (delay.isBlank() ? "0" : delay) + " ms ± " + (deviation.isBlank() ? "0" : deviation) + " ms";
        }
        if (element instanceof RandomTimer random) {
            String delay = random.getPropertyAsString(ConstantTimer.DELAY).trim();
            String range = random.getPropertyAsString(RandomTimer.RANGE).trim();
            if (delay.isBlank() && range.isBlank()) {
                return "";
            }
            return (delay.isBlank() ? "0" : delay) + " ms ± " + (range.isBlank() ? "0" : range) + " ms";
        }
        if (element instanceof ConstantTimer timer) {
            String delay = timer.getPropertyAsString(ConstantTimer.DELAY).trim();
            return delay.isBlank() ? "" : delay + " ms";
        }
        if (element instanceof RegexExtractor extractor) {
            return arrowRef(extractor.getRefName());
        }
        if (element instanceof BoundaryExtractor extractor) {
            return arrowRef(extractor.getRefName());
        }
        if (element instanceof XPathExtractor extractor) {
            return arrowRef(extractor.getRefName());
        }
        if (element instanceof XPath2Extractor extractor) {
            return arrowRef(extractor.getRefName());
        }
        if (element instanceof JSONPostProcessor extractor) {
            String refs = extractor.getRefNames();
            return refs == null || refs.isBlank() ? "" : "→ " + refs.split(";")[0].trim();
        }
        if (element instanceof ResponseAssertion assertion) {
            return assertionSummary(assertion.getTestField(), assertion.getTestType(),
                    firstTestString(assertion.getTestStrings()));
        }
        if (element instanceof DurationAssertion assertion) {
            String duration = assertion.getPropertyAsString(DurationAssertion.DURATION_KEY).trim();
            return duration.isBlank() ? "" : "<= " + duration + " ms";
        }
        if (element instanceof SizeAssertion assertion) {
            String size = assertion.getAllowedSize().trim();
            if (size.isBlank()) {
                return "";
            }
            String field = assertionFieldLabel(assertion.getTestField());
            String op = sizeOperatorSymbol(assertion.getCompOper());
            String prefix = field.isEmpty() ? "" : field + " ";
            String opPrefix = op.isEmpty() ? "" : op + " ";
            return prefix + opPrefix + size + " bytes";
        }
        if (element instanceof JSONPathAssertion assertion) {
            String path = assertion.getJsonPath();
            return path == null || path.isBlank() ? "" : path.trim();
        }
        if (element instanceof HeaderManager headers) {
            int count = headers.getHeaders() == null ? 0 : headers.getHeaders().size();
            return count == 0 ? "" : count + " header" + (count == 1 ? "" : "s");
        }
        if (element instanceof ConfigTestElement defaults && isHttpDefaults(defaults)) {
            String protocol = defaults.getPropertyAsString(HTTPSamplerBase.PROTOCOL).trim();
            String domain = defaults.getPropertyAsString(HTTPSamplerBase.DOMAIN).trim();
            String port = defaults.getPropertyAsString(HTTPSamplerBase.PORT).trim();
            String path = defaults.getPropertyAsString(HTTPSamplerBase.PATH).trim();
            StringBuilder summary = new StringBuilder();
            if (!protocol.isBlank()) {
                summary.append(protocol).append("://");
            }
            summary.append(domain);
            if (!portUnspecified(port) && !isDefaultPort(protocol, port)) {
                summary.append(':').append(port);
            }
            if (!path.isBlank()) {
                summary.append(path.startsWith("/") ? path : "/" + path);
            }
            return summary.toString();
        }
        if (element instanceof JSR223TestElement script) {
            String language = beanOrProperty(script, "scriptLanguage", script.getScriptLanguage());
            return language.isBlank() ? "" : language;
        }
        return "";
    }

    private static String arrowRef(String refName) {
        return refName == null || refName.isBlank() ? "" : "→ " + refName.trim();
    }

    private static String firstTestString(CollectionProperty strings) {
        if (strings == null || strings.size() == 0) {
            return "";
        }
        for (JMeterProperty property : strings) {
            String value = property.getStringValue();
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private static String assertionFieldLabel(String testField) {
        if (testField == null) {
            return "";
        }
        return switch (testField) {
            case "Assertion.response_code" -> "Response code";
            case "Assertion.response_message" -> "Response message";
            case "Assertion.response_data" -> "Response body";
            case "Assertion.response_data_as_document" -> "Response body (document)";
            case "Assertion.response_headers" -> "Response headers";
            case "Assertion.request_headers" -> "Request headers";
            case "Assertion.request_data" -> "Request body";
            case "Assertion.sample_URL" -> "Request URL";
            case "Assertion.response_network_size" -> "Response size";
            default -> humanize(testField);
        };
    }

    private static String assertionRuleLabel(int testType) {
        StringBuilder rule = new StringBuilder();
        if ((testType & 8) != 0) {
            rule.append("equals");
        } else if ((testType & 16) != 0) {
            rule.append("substring");
        } else if ((testType & 1) != 0) {
            rule.append("matches");
        } else if ((testType & 2) != 0) {
            rule.append("contains");
        }
        if ((testType & 4) != 0) {
            if (rule.length() > 0) {
                rule.append(", not");
            } else {
                rule.append("not");
            }
        }
        return rule.toString();
    }

    private static String assertionRuleLabel(String testType) {
        try {
            return assertionRuleLabel(Integer.parseInt(testType == null ? "0" : testType.trim()));
        } catch (NumberFormatException notNumeric) {
            return testType == null ? "" : testType;
        }
    }

    private static String assertionSummary(String testField, int testType, String expected) {
        String field = assertionFieldLabel(testField);
        String rule = assertionRuleLabel(testType);
        if (field.isBlank() && rule.isBlank()) {
            return "";
        }
        StringBuilder summary = new StringBuilder(field);
        if (!rule.isBlank()) {
            if (summary.length() > 0) {
                summary.append(' ');
            }
            summary.append(rule);
        }
        if (!expected.isBlank()) {
            if (summary.length() > 0) {
                summary.append(' ');
            }
            summary.append((testType & 8) != 0 ? "= " : "").append(expected);
        }
        return summary.toString();
    }

    static String humanize(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String name = raw;
        int dot = name.lastIndexOf('.');
        if (dot >= 0 && dot < name.length() - 1) {
            name = name.substring(dot + 1);
        }
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '_' || c == '-' || c == ' ') {
                if (result.length() > 0 && result.charAt(result.length() - 1) != ' ') {
                    result.append(' ');
                }
                continue;
            }
            if (i > 0 && Character.isUpperCase(c)
                    && (Character.isLowerCase(name.charAt(i - 1)) || Character.isDigit(name.charAt(i - 1))
                            || (i + 1 < name.length() && Character.isLowerCase(name.charAt(i + 1))
                                    && Character.isUpperCase(name.charAt(i - 1))))) {
                result.append(' ');
            }
            result.append(result.length() == 0 ? Character.toUpperCase(c) : c);
        }
        return result.toString().trim();
    }

    private static String loopValue(LoopController loop) {
        return propertyValue(loop, LoopController.LOOPS);
    }

    private static String propertyValue(TestElement element, String property) {
        String value = element.getPropertyAsString(property);
        if (value == null || value.isBlank()) {
            return "?";
        }
        return value.trim();
    }

    public static Details of(JMeterTreeNode node, JMeterTreeNode root) {
        TestElement element = node == null ? null : node.getTestElement();
        if (element == null) {
            return new Details("", "", "", List.of(), List.of());
        }
        String type = GuiPackage.getInstance() == null ? "" : node.getStaticLabel();
        if (type == null || type.isBlank()) {
            type = element.getClass().getSimpleName();
        }
        String method = "";
        String url = "";
        if (element instanceof HTTPSamplerBase sampler) {
            method = sampler.getMethod() == null ? "" : sampler.getMethod();
            url = requestUrl(sampler, node);
        }
        return new Details(type, method, url, assertions(node), variables(node, root));
    }

    private static String requestUrl(HTTPSamplerBase sampler, JMeterTreeNode node) {
        ConfigTestElement defaults = nearestHttpDefaults(node);
        String path = sampler.getPropertyAsString(HTTPSamplerBase.PATH);
        if (path == null || path.isBlank()) {
            path = defaults == null ? "" : defaults.getPropertyAsString(HTTPSamplerBase.PATH);
        }
        path = path == null ? "" : path.trim();
        if (path != null && ABSOLUTE_HTTP_URL.matcher(path).find()) {
            return path;
        }
        if (path.isBlank()) {
            path = "/";
        } else if (!path.startsWith("/")) {
            path = "/" + path;
        }

        String protocol = sampler.getPropertyAsString(HTTPSamplerBase.PROTOCOL).trim();
        String domain = sampler.getPropertyAsString(HTTPSamplerBase.DOMAIN).trim();
        String port = sampler.getPropertyAsString(HTTPSamplerBase.PORT).trim();
        if (defaults != null) {
            if (domain.isBlank()) {
                domain = defaults.getPropertyAsString(HTTPSamplerBase.DOMAIN).trim();
            }
            if (protocol.isBlank()) {
                protocol = defaults.getPropertyAsString(HTTPSamplerBase.PROTOCOL).trim();
            }
            if (portUnspecified(port)) {
                port = defaults.getPropertyAsString(HTTPSamplerBase.PORT).trim();
            }
        }
        if (protocol.isBlank()) {
            protocol = "http";
        }
        StringBuilder url = new StringBuilder();
        if (!domain.isBlank()) {
            url.append(protocol).append("://").append(domain);
            if (!portUnspecified(port) && !isDefaultPort(protocol, port)) {
                url.append(':').append(port);
            }
        }
        url.append(path);
        String contentEncoding = sampler.getPropertyAsString(HTTPSamplerBase.CONTENT_ENCODING).trim();
        if (contentEncoding.isBlank() && defaults != null) {
            contentEncoding = defaults.getPropertyAsString(HTTPSamplerBase.CONTENT_ENCODING).trim();
        }
        contentEncoding = queryEncoding(contentEncoding);
        appendGetArguments(url, sampler, path, contentEncoding);
        return url.toString();
    }

    private static String queryEncoding(String contentEncoding) {
        if (contentEncoding == null || contentEncoding.isBlank() || contentEncoding.contains("${")) {
            return "UTF-8";
        }
        try {
            return Charset.isSupported(contentEncoding) ? contentEncoding : "UTF-8";
        } catch (IllegalCharsetNameException exception) {
            return "UTF-8";
        }
    }

    private static ConfigTestElement nearestHttpDefaults(JMeterTreeNode samplerNode) {
        for (JMeterTreeNode ancestor = samplerNode; ancestor != null;
                ancestor = ancestor.getParent() instanceof JMeterTreeNode parent ? parent : null) {
            for (int i = 0; i < ancestor.getChildCount(); i++) {
                JMeterTreeNode child = (JMeterTreeNode) ancestor.getChildAt(i);
                if (isEnabledInTree(child)
                        && child.getTestElement() instanceof ConfigTestElement defaults
                        && isHttpDefaults(defaults)) {
                    return defaults;
                }
            }
        }
        return null;
    }

    private static boolean isHttpDefaults(ConfigTestElement element) {
        return !element.getPropertyAsString(HTTPSamplerBase.DOMAIN).isBlank()
                || HttpDefaultsGui.class.getName().equals(element.getPropertyAsString(TestElement.GUI_CLASS));
    }

    private static boolean portUnspecified(String port) {
        return port == null || port.isBlank() || HTTPSamplerBase.UNSPECIFIED_PORT_AS_STRING.equals(port);
    }

    private static boolean isDefaultPort(String protocol, String port) {
        return ("http".equalsIgnoreCase(protocol) && "80".equals(port))
                || ("https".equalsIgnoreCase(protocol) && "443".equals(port));
    }

    private static void appendGetArguments(
            StringBuilder url, HTTPSamplerBase sampler, String path, String contentEncoding) {
        if (!"GET".equalsIgnoreCase(sampler.getMethod())) {
            return;
        }
        String query = sampler.getQueryString(contentEncoding);
        if (query.isEmpty()) {
            return;
        }
        url.append(path.contains("?") ? '&' : '?').append(query);
    }

    private static List<String> assertions(JMeterTreeNode node) {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < node.getChildCount(); i++) {
            JMeterTreeNode child = (JMeterTreeNode) node.getChildAt(i);
            TestElement element = child.getTestElement();
            if (element instanceof Assertion) {
                String name = element.getName();
                if (name == null || name.isBlank()) {
                    name = GuiPackage.getInstance() == null
                            ? element.getClass().getSimpleName() : child.getStaticLabel();
                }
                names.add(name);
            }
        }
        return List.copyOf(names);
    }

    /**
     * Statically identifies literal variable references and candidate sources for one element.
     * A confirmed declaration is not proof that it executes or produces a value during replay.
     * CSV header candidates are inferred without opening the file.
     */
    public static List<VariableUse> variables(JMeterTreeNode node, JMeterTreeNode root) {
        return inspectVariables(node, root, Integer.MAX_VALUE).references();
    }

    public record VariableInspection(int count, List<VariableUse> references) {}

    /**
     * Counts all distinct references but resolves source candidates only for the requested prefix.
     * The same preorder snapshot is reused for those lookups.
     */
    public static VariableInspection inspectVariables(JMeterTreeNode node, JMeterTreeNode root, int limit) {
        if (limit < 0) {
            throw new IllegalArgumentException("limit must not be negative");
        }
        LinkedHashSet<String> references = new LinkedHashSet<>();
        TestElement element = node.getTestElement();
        if (element != null) {
            PropertyIterator properties = element.propertyIterator();
            while (properties.hasNext()) {
                collectReferences(properties.next(), references);
            }
        }
        if (references.isEmpty() || limit == 0) {
            return new VariableInspection(references.size(), List.of());
        }
        List<JMeterTreeNode> preorder = root == null ? List.of() : collectPreorder(root);
        List<VariableUse> variables = references.stream().limit(limit)
                .map(name -> findSource(name, node, root, preorder)).toList();
        return new VariableInspection(references.size(), variables);
    }

    private static void collectReferences(JMeterProperty property, Set<String> references) {
        if (property instanceof MultiProperty multiProperty) {
            PropertyIterator children = multiProperty.iterator();
            while (children.hasNext()) {
                collectReferences(children.next(), references);
            }
            return;
        }
        String value = property.getStringValue();
        if (value == null) {
            return;
        }
        Matcher matcher = VARIABLE.matcher(value);
        while (matcher.find()) {
            String name = matcher.group(1).trim();
            if (!name.isEmpty() && !name.startsWith("__")) {
                references.add(name);
            }
        }
    }

    /** Resolves the defining node for a referenced variable using the same scoping rules as {@link #of}. */
    public static JMeterTreeNode resolveVariableSource(String name, JMeterTreeNode node, JMeterTreeNode root) {
        if (name == null || name.isBlank() || node == null || root == null) {
            return null;
        }
        ResolvedSource resolved = findBestSourceNode(name.trim(), node, root);
        return resolved == null ? null : resolved.node();
    }

    /** Resolves a {@link ModuleController}'s target node in {@code root}, or {@code null} if unresolved. */
    public static JMeterTreeNode resolveModuleTarget(JMeterTreeNode node, JMeterTreeNode root) {
        if (node == null || root == null || !(node.getTestElement() instanceof ModuleController module)) {
            return null;
        }
        List<?> nodePath = module.getNodePath();
        if (nodePath == null || nodePath.isEmpty()) {
            return null;
        }
        Enumeration<?> nodes = root.preorderEnumeration();
        while (nodes.hasMoreElements()) {
            JMeterTreeNode candidate = (JMeterTreeNode) nodes.nextElement();
            if (candidate != root && candidate.getTestElement() != null && nodePathMatches(nodePath, candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private record ResolvedSource(JMeterTreeNode node, boolean headerFallback) {
    }

    private static VariableUse findSource(String name, JMeterTreeNode node, JMeterTreeNode root,
                                          List<JMeterTreeNode> preorder) {
        ResolvedSource resolved = findBestSourceNode(name, node, root, preorder);
        if (resolved == null) {
            return new VariableUse(name, null, Confidence.UNDEFINED);
        }
        JMeterTreeNode best = resolved.node();
        TestElement element = best.getTestElement();
        String source = element.getName();
        if (source == null || source.isBlank()) {
            source = best.getName();
        }
        if (source == null || source.isBlank()) {
            source = element.getClass().getSimpleName();
        }
        if (source == null || source.isBlank()) {
            return new VariableUse(name, null, Confidence.UNDEFINED);
        }
        return new VariableUse(name, source, resolved.headerFallback() ? Confidence.POSSIBLE : Confidence.CONFIRMED);
    }

    private static ResolvedSource findBestSourceNode(String name, JMeterTreeNode node, JMeterTreeNode root) {
        if (root == null) {
            return null;
        }
        return findBestSourceNode(name, node, root, collectPreorder(root));
    }

    private static List<JMeterTreeNode> collectPreorder(JMeterTreeNode root) {
        List<JMeterTreeNode> preorder = new ArrayList<>();
        Enumeration<?> nodes = root.preorderEnumeration();
        while (nodes.hasMoreElements()) {
            preorder.add((JMeterTreeNode) nodes.nextElement());
        }
        return preorder;
    }

    private static ResolvedSource findBestSourceNode(
            String name, JMeterTreeNode node, JMeterTreeNode root, List<JMeterTreeNode> preorder) {
        if (root == null) {
            return null;
        }
        int nodeIndex = identityIndexOf(preorder, node);
        JMeterTreeNode selectedThreadGroup = ParameterPlacement.threadGroupOf(node);
        List<JMeterTreeNode> callerThreadGroups = selectedThreadGroup == null
                ? callerThreadGroups(node, root) : List.of();
        JMeterTreeNode headerFallback = null;
        int headerFallbackIndex = -1;
        JMeterTreeNode precedingRuntime = null;
        int precedingRuntimeIndex = -1;
        JMeterTreeNode precedingConfig = null;
        int precedingConfigIndex = -1;
        JMeterTreeNode directChild = null;
        int directChildIndex = -1;
        JMeterTreeNode other = null;
        int otherScopeDepth = -1;
        int otherIndex = -1;
        for (int i = 0; i < preorder.size(); i++) {
            JMeterTreeNode candidate = preorder.get(i);
            TestElement element = candidate.getTestElement();
            if (!isEnabledInTree(candidate)
                    || !isInThreadGroupScope(candidate, selectedThreadGroup, callerThreadGroups)) {
                continue;
            }
            if (isPossibleCsvHeaderDefiner(element)) {
                if (i > headerFallbackIndex) {
                    headerFallback = candidate;
                    headerFallbackIndex = i;
                }
                continue;
            }
            if (!defines(element, name)) {
                continue;
            }
            if (isConfigDefiner(element)) {
                if (i > precedingConfigIndex) {
                    precedingConfig = candidate;
                    precedingConfigIndex = i;
                }
            } else if (nodeIndex >= 0 && i < nodeIndex) {
                if (i > precedingRuntimeIndex) {
                    precedingRuntime = candidate;
                    precedingRuntimeIndex = i;
                }
            } else if (candidate.getParent() == node) {
                if (i > directChildIndex) {
                    directChild = candidate;
                    directChildIndex = i;
                }
            } else {
                int scopeDepth = commonAncestorDepth(node, candidate);
                if (scopeDepth > otherScopeDepth || (scopeDepth == otherScopeDepth && i > otherIndex)) {
                    other = candidate;
                    otherScopeDepth = scopeDepth;
                    otherIndex = i;
                }
            }
        }
        JMeterTreeNode best = precedingRuntime != null ? precedingRuntime
                : precedingConfig != null ? precedingConfig
                : directChild != null ? directChild : other;
        boolean usingHeaderFallback = best == null;
        if (usingHeaderFallback) {
            best = headerFallback;
        }
        return best == null ? null : new ResolvedSource(best, usingHeaderFallback);
    }

    private static int identityIndexOf(List<JMeterTreeNode> nodes, JMeterTreeNode node) {
        for (int i = 0; i < nodes.size(); i++) {
            if (nodes.get(i) == node) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isEnabledInTree(JMeterTreeNode node) {
        for (JMeterTreeNode current = node; current != null;
                current = current.getParent() instanceof JMeterTreeNode parent ? parent : null) {
            if (current.getTestElement() != null && !current.isEnabled()) {
                return false;
            }
        }
        return true;
    }

    private static boolean isInThreadGroupScope(
            JMeterTreeNode candidate,
            JMeterTreeNode selectedThreadGroup,
            List<JMeterTreeNode> callerThreadGroups) {
        if (candidate.getTestElement() instanceof Arguments) {
            return true;
        }
        JMeterTreeNode candidateThreadGroup = ParameterPlacement.threadGroupOf(candidate);
        if (selectedThreadGroup == null) {
            return candidateThreadGroup == null
                    || containsIdentity(callerThreadGroups, candidateThreadGroup);
        }
        return candidateThreadGroup == null || candidateThreadGroup == selectedThreadGroup;
    }

    private static List<JMeterTreeNode> callerThreadGroups(JMeterTreeNode node, JMeterTreeNode root) {
        List<JMeterTreeNode> callerGroups = new ArrayList<>();
        if (root == null) {
            return callerGroups;
        }
        Set<JMeterTreeNode> visitedFragments = Collections.newSetFromMap(new IdentityHashMap<>());
        collectCallerThreadGroups(node, root, callerGroups, visitedFragments);
        return callerGroups;
    }

    private static void collectCallerThreadGroups(
            JMeterTreeNode node,
            JMeterTreeNode root,
            List<JMeterTreeNode> callerGroups,
            Set<JMeterTreeNode> visitedFragments) {
        JMeterTreeNode fragment = nearestTestFragment(node);
        if (fragment != null && !visitedFragments.add(fragment)) {
            return;
        }
        Enumeration<?> nodes = root.preorderEnumeration();
        while (nodes.hasMoreElements()) {
            JMeterTreeNode candidate = (JMeterTreeNode) nodes.nextElement();
            if (!isEnabledInTree(candidate)
                    || !(candidate.getTestElement() instanceof ModuleController module)
                    || !targetsNodeOrAncestor(module, node)) {
                continue;
            }
            JMeterTreeNode threadGroup = ParameterPlacement.threadGroupOf(candidate);
            if (threadGroup != null) {
                if (!containsIdentity(callerGroups, threadGroup)) {
                    callerGroups.add(threadGroup);
                }
            } else {
                JMeterTreeNode callerFragment = nearestTestFragment(candidate);
                if (callerFragment != null) {
                    collectCallerThreadGroups(callerFragment, root, callerGroups, visitedFragments);
                }
            }
        }
    }

    private static JMeterTreeNode nearestTestFragment(JMeterTreeNode node) {
        for (JMeterTreeNode current = node; current != null;
                current = current.getParent() instanceof JMeterTreeNode parent ? parent : null) {
            if (current.getTestElement() instanceof TestFragmentController) {
                return current;
            }
        }
        return null;
    }

    private static boolean targetsNodeOrAncestor(ModuleController module, JMeterTreeNode node) {
        List<?> nodePath = module.getNodePath();
        if (nodePath == null || nodePath.isEmpty()) {
            return false;
        }
        for (JMeterTreeNode target = node; target != null;
                target = target.getParent() instanceof JMeterTreeNode parent ? parent : null) {
            if (nodePathMatches(nodePath, target)) {
                return true;
            }
        }
        return false;
    }

    private static boolean nodePathMatches(List<?> nodePath, JMeterTreeNode target) {
        Object[] targetPath = target.getPath();
        int offset = nodePath.size() - targetPath.length;
        if (offset < 0) {
            return false;
        }
        for (int i = 0; i < targetPath.length; i++) {
            Object pathNode = targetPath[i];
            String targetName = pathNode instanceof JMeterTreeNode treeNode
                    ? treeNode.getName() : String.valueOf(pathNode);
            if (!targetName.equals(String.valueOf(nodePath.get(offset + i)))) {
                return false;
            }
        }
        return true;
    }

    private static boolean containsIdentity(List<JMeterTreeNode> nodes, JMeterTreeNode target) {
        for (JMeterTreeNode node : nodes) {
            if (node == target) {
                return true;
            }
        }
        return false;
    }

    private static boolean isConfigDefiner(TestElement element) {
        return element instanceof CSVDataSet || element instanceof Arguments || element instanceof TestPlan;
    }

    private static boolean defines(TestElement element, String name) {
        if (element == null) {
            return false;
        }
        if (element instanceof RegexExtractor extractor && name.equals(extractor.getRefName())) {
            return true;
        }
        if (element instanceof BoundaryExtractor extractor && name.equals(extractor.getRefName())) {
            return true;
        }
        if (element instanceof JSONPostProcessor processor && containsDelimited(processor.getRefNames(), ";", name)) {
            return true;
        }
        if (element instanceof XPathExtractor extractor && name.equals(extractor.getRefName())) {
            return true;
        }
        if (element instanceof XPath2Extractor extractor && name.equals(extractor.getRefName())) {
            return true;
        }
        if (element instanceof CSVDataSet csv) {
            String variableNames = csv.getPropertyAsString("variableNames");
            return !variableNames.isBlank() && containsDelimited(variableNames, ",", name);
        }
        if (element instanceof Arguments arguments) {
            return definesArgument(arguments, name);
        }
        if (element instanceof TestPlan plan) {
            JMeterProperty variables = plan.getUserDefinedVariablesAsProperty();
            return variables instanceof TestElementProperty testElementProperty
                    && testElementProperty.getElement() instanceof Arguments arguments
                    && definesArgument(arguments, name);
        }
        return false;
    }

    private static boolean isPossibleCsvHeaderDefiner(TestElement element) {
        return element instanceof CSVDataSet csv && csv.getPropertyAsString("variableNames").isBlank();
    }

    private static boolean definesArgument(Arguments arguments, String name) {
        for (int i = 0; i < arguments.getArgumentCount(); i++) {
            if (name.equals(arguments.getArgument(i).getName())) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsDelimited(String values, String delimiter, String name) {
        if (values == null || values.isBlank()) {
            return false;
        }
        for (String value : values.split(delimiter)) {
            if (name.equals(value.trim())) {
                return true;
            }
        }
        return false;
    }

    private static int commonAncestorDepth(JMeterTreeNode first, JMeterTreeNode second) {
        if (first == null || second == null) {
            return -1;
        }
        Object[] firstPath = first.getPath();
        Object[] secondPath = second.getPath();
        int depth = -1;
        for (int i = 0; i < Math.min(firstPath.length, secondPath.length); i++) {
            if (firstPath[i] != secondPath[i]) {
                break;
            }
            depth = i;
        }
        return depth;
    }

    // ------------------------------------------------------------------
    // Rich inspection, search, and census
    // ------------------------------------------------------------------

    private static final Pattern SENSITIVE_LABEL = Pattern.compile(
            "(?i).*(authorization|token|secret|password|passwd|api[_-]?key|credential|private[_-]?key|cookie|session).*");
    private static final Pattern AUTH_HEADER_LABEL = Pattern.compile("(?i)^(proxy-)?authorization$");
    private static final Pattern RECOGNIZED_AUTH_SCHEME = Pattern.compile(
            "(?i)^(bearer|basic|digest|negotiate|ntlm|hoba|mutual|vapid|scram-sha-256|aws4-hmac-sha256|token|apikey)(\\s+)(\\S.*)$");
    private static final String MASK = "••••••••";
    private static final int MAX_CODE_PREVIEW = 4000;
    private static final int MAX_VALUE_LENGTH = 240;

    /** True when a header/property label looks like it carries a secret. */
    public static boolean isSensitiveLabel(String label) {
        return label != null && SENSITIVE_LABEL.matcher(label).matches();
    }

    /** Masks a secret value completely so arbitrary passphrases never leak prefixes. */
    public static String maskSecret(String value) {
        return MASK;
    }

    /**
     * Masks a secret value completely by default, preserving a recognized
     * authentication scheme (e.g. {@code Bearer}) only on authentication headers.
     */
    public static String maskSecret(String label, String value) {
        if (value == null || value.isBlank()) {
            return MASK;
        }
        if (label != null && AUTH_HEADER_LABEL.matcher(label.trim()).matches()) {
            Matcher scheme = RECOGNIZED_AUTH_SCHEME.matcher(value.trim());
            if (scheme.matches()) {
                return scheme.group(1) + scheme.group(2) + MASK;
            }
        }
        return MASK;
    }

    /** Deep multi-attribute haystack for search: name, type, summary, URL, variables, and property values. */
    public static String searchableText(JMeterTreeNode node, JMeterTreeNode root) {
        if (node == null) {
            return "";
        }
        StringBuilder hay = new StringBuilder();
        TestElement element = node.getTestElement();
        append(hay, node.getName());
        if (GuiPackage.getInstance() != null) {
            append(hay, node.getStaticLabel());
        }
        if (element != null) {
            append(hay, element.getClass().getSimpleName());
            append(hay, element.getClass().getName());
            append(hay, summary(element));
            if (element instanceof HTTPSamplerBase sampler) {
                append(hay, sampler.getMethod());
                append(hay, requestUrl(sampler, node));
            }
            appendProperties(hay, element);
        }
        for (VariableUse variable : variables(node, root)) {
            append(hay, "${" + variable.name() + "}");
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            if (node.getChildAt(i) instanceof JMeterTreeNode child) {
                TestElement childElement = child.getTestElement();
                if (childElement instanceof Assertion) {
                    append(hay, childElement.getName());
                    append(hay, summary(childElement));
                }
                if (childElement instanceof JSONPostProcessor || childElement instanceof RegexExtractor
                        || childElement instanceof BoundaryExtractor || childElement instanceof XPathExtractor
                        || childElement instanceof XPath2Extractor) {
                    append(hay, summary(childElement));
                }
            }
        }
        return hay.toString();
    }

    private static void append(StringBuilder hay, String value) {
        if (value != null && !value.isBlank()) {
            hay.append(value).append('\n');
        }
    }

    private static void appendProperties(StringBuilder hay, TestElement element) {
        PropertyIterator properties = element.propertyIterator();
        while (properties.hasNext()) {
            appendProperty(hay, properties.next());
        }
    }

    private static void appendProperty(StringBuilder hay, JMeterProperty property) {
        if (property instanceof MultiProperty multiProperty) {
            PropertyIterator children = multiProperty.iterator();
            while (children.hasNext()) {
                appendProperty(hay, children.next());
            }
            return;
        }
        if (property instanceof TestElementProperty elementProperty) {
            appendProperties(hay, elementProperty.getElement());
            return;
        }
        append(hay, property.getName());
        append(hay, property.getStringValue());
    }

    /** Counts thread groups, samplers, and nodes referencing undefined variables. */
    public static Census census(JMeterTreeNode root) {
        if (root == null) {
            return new Census(0, 0, 0);
        }
        List<JMeterTreeNode> preorder = collectPreorder(root);
        int threadGroups = 0;
        int requests = 0;
        int warnings = 0;
        for (JMeterTreeNode node : preorder) {
            TestElement element = node.getTestElement();
            if (element instanceof AbstractThreadGroup) {
                threadGroups++;
            }
            if (element instanceof Sampler) {
                requests++;
            }
            if (element != null && isEnabledInTree(node) && hasUndefinedVariable(node, root, preorder)) {
                warnings++;
            }
        }
        return new Census(threadGroups, requests, warnings);
    }

    /** Nodes whose properties reference a {@code ${variable}} with no in-scope source (confirmed or possible CSV header). */
    public static Set<JMeterTreeNode> warningNodes(JMeterTreeNode root) {
        Set<JMeterTreeNode> warnings = Collections.newSetFromMap(new IdentityHashMap<>());
        if (root == null) {
            return warnings;
        }
        List<JMeterTreeNode> preorder = collectPreorder(root);
        for (JMeterTreeNode node : preorder) {
            if (node.getTestElement() != null && isEnabledInTree(node) && hasUndefinedVariable(node, root, preorder)) {
                warnings.add(node);
            }
        }
        return warnings;
    }

    private static boolean hasUndefinedVariable(
            JMeterTreeNode node, JMeterTreeNode root, List<JMeterTreeNode> preorder) {
        LinkedHashSet<String> references = new LinkedHashSet<>();
        TestElement element = node.getTestElement();
        if (element != null) {
            PropertyIterator properties = element.propertyIterator();
            while (properties.hasNext()) {
                collectReferences(properties.next(), references);
            }
        }
        for (String name : references) {
            ResolvedSource resolved = findBestSourceNode(name, node, root, preorder);
            if (resolved == null) {
                return true;
            }
            JMeterTreeNode best = resolved.node();
            TestElement bestElement = best.getTestElement();
            String source = bestElement == null ? null : bestElement.getName();
            if (source == null || source.isBlank()) {
                source = best.getName();
            }
            if (source == null || source.isBlank()) {
                source = bestElement == null ? null : bestElement.getClass().getSimpleName();
            }
            if (source == null || source.isBlank()) {
                return true;
            }
        }
        return false;
    }

    /** Builds the structured inspector model for one node. */
    public static Inspection inspect(JMeterTreeNode node, JMeterTreeNode root) {
        TestElement element = node == null ? null : node.getTestElement();
        if (element == null) {
            return new Inspection("", "", "", null, List.of(), List.of(), null,
                    List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        }
        String type = GuiPackage.getInstance() == null ? "" : node.getStaticLabel();
        if (type == null || type.isBlank()) {
            type = element.getClass().getSimpleName();
        }
        String method = "";
        String url = "";
        String inheritedDefaults = null;
        List<Entry> headers = List.of();
        List<Entry> parameters = List.of();
        String body = null;
        List<Section> sections = new ArrayList<>();
        List<CodeBlock> codeBlocks = new ArrayList<>();
        List<String> definedVariables = List.of();

        if (element instanceof HTTPSamplerBase sampler) {
            method = sampler.getMethod() == null ? "" : sampler.getMethod();
            url = requestUrl(sampler, node);
            ConfigTestElement defaults = nearestHttpDefaults(node);
            if (defaults != null) {
                String domain = defaults.getPropertyAsString(HTTPSamplerBase.DOMAIN).trim();
                String protocol = defaults.getPropertyAsString(HTTPSamplerBase.PROTOCOL).trim();
                String port = defaults.getPropertyAsString(HTTPSamplerBase.PORT).trim();
                StringBuilder label = new StringBuilder();
                if (!protocol.isBlank()) {
                    label.append(protocol).append("://");
                }
                label.append(domain);
                if (!portUnspecified(port) && !isDefaultPort(protocol, port)) {
                    label.append(':').append(port);
                }
                inheritedDefaults = label.toString();
            }
            headers = mergedHeaders(node);
            List<Entry> params = new ArrayList<>();
            Arguments arguments = sampler.getArguments();
            boolean rawBody = sampler.getPostBodyRaw();
            if (arguments != null && arguments.getArgumentCount() > 0) {
                boolean allUnnamed = true;
                for (int i = 0; i < arguments.getArgumentCount(); i++) {
                    String name = arguments.getArgument(i).getName();
                    if (name != null && !name.isBlank()) {
                        allUnnamed = false;
                        break;
                    }
                }
                boolean treatUnnamedAsBody = rawBody
                        || (allUnnamed && !"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method));
                StringBuilder rawBodyBuilder = new StringBuilder();
                for (int i = 0; i < arguments.getArgumentCount(); i++) {
                    Argument argument = arguments.getArgument(i);
                    String name = argument.getName();
                    String value = argument.getValue();
                    if (treatUnnamedAsBody && (name == null || name.isBlank())) {
                        if (value != null) {
                            rawBodyBuilder.append(value);
                        }
                    } else if (name != null && !name.isBlank()) {
                        params.add(new Entry(name, value, isSensitiveLabel(name)));
                    }
                }
                if (rawBodyBuilder.length() > 0) {
                    body = rawBodyBuilder.toString();
                }
            }
            parameters = List.copyOf(params);
            sections.add(httpSettingsSection(sampler));
        } else if (element instanceof TestPlan plan) {
            sections.addAll(testPlanSections(plan));
            definedVariables = argumentNames(plan.getUserDefinedVariablesAsProperty());
        } else if (element instanceof AbstractThreadGroup group) {
            sections.add(threadGroupSection(group));
        } else if (element instanceof HeaderManager headerManager) {
            sections.add(new Section("Headers", headerEntries(headerManager)));
        } else if (element instanceof ConfigTestElement defaults && isHttpDefaults(defaults)) {
            sections.add(httpDefaultsSection(defaults));
        } else if (element instanceof CookieManager cookies) {
            sections.add(cookieSection(cookies));
        } else if (element instanceof CacheManager cache) {
            sections.add(cacheSection(cache));
        } else if (element instanceof AuthManager auth) {
            sections.add(authSection(auth));
        } else if (element instanceof CSVDataSet csv) {
            sections.add(csvSection(csv));
            String names = csv.getPropertyAsString("variableNames");
            if (names == null || names.isBlank()) {
                names = csv.getVariableNames();
            }
            if (names != null && !names.isBlank()) {
                List<String> vars = new ArrayList<>();
                for (String name : names.split(",")) {
                    if (!name.isBlank()) {
                        vars.add(name.trim());
                    }
                }
                definedVariables = List.copyOf(vars);
            }
        } else if (element instanceof Arguments arguments) {
            sections.add(new Section("Variables", argumentEntries(arguments)));
        } else if (element instanceof IfController conditional) {
            addConditionSection(sections, codeBlocks, "Condition", conditional.getCondition(), "jexl3");
        } else if (element instanceof WhileController conditional) {
            addConditionSection(sections, codeBlocks, "Condition",
                    conditional.getPropertyAsString("WhileController.condition"), "jexl3");
        } else if (element instanceof ForeachController foreach) {
            sections.add(new Section("Loop", List.of(
                    new Entry("Input variable", "${" + foreach.getPropertyAsString("ForeachController.inputVal") + "}"),
                    new Entry("Output variable", "${" + foreach.getPropertyAsString("ForeachController.returnVal") + "}"),
                    new Entry("Start index", foreach.getPropertyAsString("ForeachController.startIndex")),
                    new Entry("End index", foreach.getPropertyAsString("ForeachController.endIndex")))));
        } else if (element instanceof LoopController loop) {
            sections.add(new Section("Loop", List.of(new Entry("Loop count", loopCountLabel(loop)))));
        } else if (element instanceof TransactionController transaction) {
            sections.add(new Section("Transaction", List.of(
                    new Entry("Generate parent sample", yesNo(transaction.isGenerateParentSample())),
                    new Entry("Include timers", yesNo(transaction.isIncludeTimers())))));
        } else if (element instanceof ThroughputController throughput) {
            boolean byPercent = throughput.getStyle() == ThroughputController.BYPERCENT;
            Entry limitEntry = byPercent
                    ? new Entry("Percent", (throughput.getPercentThroughput() == null
                            ? "" : throughput.getPercentThroughput().trim()) + "%")
                    : new Entry("Executions", throughput.getMaxThroughput() == null
                            ? "" : throughput.getMaxThroughput().trim());
            sections.add(new Section("Throughput", List.of(
                    new Entry("Mode", byPercent ? "Percent executions" : "Total executions"),
                    limitEntry,
                    new Entry("Per user", yesNo(throughput.isPerThread())))));
        } else if (element instanceof ModuleController module) {
            List<?> path = module.getNodePath();
            sections.add(new Section("Target", List.of(new Entry("Module path",
                    path == null ? "" : path.stream().map(String::valueOf).reduce((a, b) -> b).orElse("")))));
        } else if (element instanceof SwitchController switchController) {
            sections.add(new Section("Switch", List.of(new Entry("Value",
                    switchController.getPropertyAsString("SwitchController.value")))));
        } else if (element instanceof RegexExtractor extractor) {
            sections.add(new Section("Extraction rule", List.of(
                    new Entry("Target variable", "${" + extractor.getRefName() + "}"),
                    new Entry("Match number", extractor.getMatchNumberAsString()),
                    new Entry("Default value", extractor.getDefaultValue()),
                    new Entry("Template", extractor.getTemplate()))));
            codeBlocks.add(new CodeBlock("Regular expression", "regex", extractor.getRegex()));
        } else if (element instanceof JSONPostProcessor extractor) {
            sections.add(new Section("Extraction rule", List.of(
                    new Entry("Target variable", "${" + firstRef(extractor.getRefNames()) + "}"),
                    new Entry("Match number", extractor.getMatchNumbers()),
                    new Entry("Default value", extractor.getDefaultValues()))));
            codeBlocks.add(new CodeBlock("JSONPath expression", "jsonpath", extractor.getJsonPathExpressions()));
        } else if (element instanceof BoundaryExtractor extractor) {
            sections.add(new Section("Extraction rule", List.of(
                    new Entry("Target variable", "${" + extractor.getRefName() + "}"),
                    new Entry("Match number", extractor.getPropertyAsString("BoundaryExtractor.match_number")),
                    new Entry("Default value", extractor.getDefaultValue()))));
            codeBlocks.add(new CodeBlock("Boundaries", "text",
                    "left: " + extractor.getLeftBoundary() + "\nright: " + extractor.getRightBoundary()));
        } else if (element instanceof XPathExtractor extractor) {
            sections.add(new Section("Extraction rule", List.of(
                    new Entry("Target variable", "${" + extractor.getRefName() + "}"),
                    new Entry("Match number", extractor.getMatchNumberAsString()),
                    new Entry("Default value", extractor.getDefaultValue()))));
            codeBlocks.add(new CodeBlock("XPath query", "xpath", extractor.getXPathQuery()));
        } else if (element instanceof XPath2Extractor extractor) {
            sections.add(new Section("Extraction rule", List.of(
                    new Entry("Target variable", "${" + extractor.getRefName() + "}"),
                    new Entry("Match number", extractor.getMatchNumberAsString()),
                    new Entry("Default value", extractor.getDefaultValue()))));
            codeBlocks.add(new CodeBlock("XPath 2.0 query", "xpath", extractor.getXPathQuery()));
        } else if (element instanceof ResponseAssertion assertion) {
            List<Entry> entries = new ArrayList<>();
            entries.add(new Entry("Field to test", assertionFieldLabel(assertion.getTestField())));
            entries.add(new Entry("Matching rule", assertionRuleLabel(assertion.getTestType())));
            entries.add(new Entry("Expected pattern", testStrings(assertion.getTestStrings())));
            sections.add(new Section("Assertion rule", entries));
        } else if (element instanceof DurationAssertion assertion) {
            sections.add(new Section("Threshold", List.of(
                    new Entry("Max duration", assertion.getPropertyAsString(DurationAssertion.DURATION_KEY) + " ms"),
                    new Entry("Apply to", "Main sample only"))));
        } else if (element instanceof SizeAssertion assertion) {
            sections.add(new Section("Assertion rule", List.of(
                    new Entry("Field to test", assertionFieldLabel(assertion.getTestField())),
                    new Entry("Size", assertion.getAllowedSize() + " bytes"),
                    new Entry("Matching rule", sizeOperatorLabel(assertion.getCompOper())))));
        } else if (element instanceof JSONPathAssertion assertion) {
            sections.add(new Section("Assertion rule", List.of(
                    new Entry("JSONPath", assertion.getJsonPath()),
                    new Entry("Expected value", assertion.isExpectNull() ? "null" : assertion.getExpectedValue()))));
        } else if (element instanceof ConstantThroughputTimer timer) {
            sections.add(new Section("Pacing", List.of(
                    new Entry("Target throughput", timer.getPropertyAsString(ConstantThroughputTimer.THROUGHPUT) + " req/min"),
                    new Entry("Calculation mode", timer.getPropertyAsString(ConstantThroughputTimer.CALC_MODE)))));
        } else if (element instanceof GaussianRandomTimer timer) {
            sections.add(new Section("Pacing", List.of(
                    new Entry("Constant delay offset", timer.getPropertyAsString(ConstantTimer.DELAY) + " ms"),
                    new Entry("Standard deviation", timer.getPropertyAsString(RandomTimer.RANGE) + " ms"))));
        } else if (element instanceof RandomTimer timer) {
            sections.add(new Section("Pacing", List.of(
                    new Entry("Constant delay offset", timer.getPropertyAsString(ConstantTimer.DELAY) + " ms"),
                    new Entry("Random delay max", timer.getPropertyAsString(RandomTimer.RANGE) + " ms"))));
        } else if (element instanceof ConstantTimer timer) {
            sections.add(new Section("Pacing", List.of(
                    new Entry("Delay", timer.getPropertyAsString(ConstantTimer.DELAY) + " ms"))));
        } else if (element instanceof JSR223TestElement script) {
            String language = beanOrProperty(script, "scriptLanguage", script.getScriptLanguage());
            String filename = beanOrProperty(script, "filename", script.getFilename());
            String parametersVal = beanOrProperty(script, "parameters", script.getParameters());
            String cacheKey = beanOrProperty(script, "cacheKey", script.getCacheKey());
            List<Entry> entries = new ArrayList<>();
            entries.add(new Entry("Language", language));
            if (!filename.isBlank()) {
                entries.add(new Entry("Script file", filename));
            }
            entries.add(new Entry("Parameters", parametersVal));
            entries.add(new Entry("Cache compiled script", yesNo(cacheKey)));
            sections.add(new Section("Script config", List.copyOf(entries)));
            if (filename.isBlank()) {
                String code = beanOrProperty(script, "script", script.getScript());
                if (!code.isBlank()) {
                    codeBlocks.add(new CodeBlock("Script preview",
                            language.isBlank() ? "text" : language,
                            code.length() > MAX_CODE_PREVIEW
                                    ? code.substring(0, MAX_CODE_PREVIEW) + "\n…" : code));
                }
            }
        }
        if (sections.isEmpty()) {
            sections.addAll(genericSections(element));
        }
        return new Inspection(
                type, method, url, inheritedDefaults, headers, parameters, body,
                assertions(node), extractorUses(node), variables(node, root), definedVariables,
                List.copyOf(sections), List.copyOf(codeBlocks));
    }

    private static String firstRef(String refNames) {
        if (refNames == null || refNames.isBlank()) {
            return "";
        }
        return refNames.split(";")[0].trim();
    }

    private static String testStrings(CollectionProperty strings) {
        if (strings == null || strings.size() == 0) {
            return "";
        }
        List<String> values = new ArrayList<>();
        for (JMeterProperty property : strings) {
            String value = property.getStringValue();
            if (value != null && !value.isBlank()) {
                values.add(value);
            }
        }
        return String.join(", ", values);
    }

    private static void addConditionSection(
            List<Section> sections, List<CodeBlock> codeBlocks, String title, String condition, String language) {
        if (condition == null || condition.isBlank()) {
            return;
        }
        codeBlocks.add(new CodeBlock(title, language, condition));
    }

    private static String loopCountLabel(LoopController loop) {
        String loops = loopValue(loop);
        return "-1".equals(loops) ? "Infinite (∞)" : loops;
    }

    private static String yesNo(String value) {
        return yesNo("true".equalsIgnoreCase(value == null ? "" : value.trim()));
    }

    private static String yesNo(boolean value) {
        return value ? "Yes" : "No";
    }

    private static List<String> argumentNames(JMeterProperty property) {
        if (property instanceof TestElementProperty elementProperty
                && elementProperty.getElement() instanceof Arguments arguments) {
            List<String> names = new ArrayList<>();
            for (int i = 0; i < arguments.getArgumentCount(); i++) {
                names.add(arguments.getArgument(i).getName());
            }
            return List.copyOf(names);
        }
        return List.of();
    }

    private static List<Entry> argumentEntries(Arguments arguments) {
        List<Entry> entries = new ArrayList<>();
        for (int i = 0; i < arguments.getArgumentCount(); i++) {
            Argument argument = arguments.getArgument(i);
            String name = argument.getName();
            if (name == null || name.isBlank()) {
                continue;
            }
            entries.add(new Entry(name, argument.getValue(), isSensitiveLabel(name)));
        }
        return List.copyOf(entries);
    }

    private static List<Section> testPlanSections(TestPlan plan) {
        List<Entry> entries = new ArrayList<>();
        entries.add(new Entry("Run thread groups consecutively",
                yesNo(plan.getPropertyAsString("TestPlan.serialize_threadgroups"))));
        entries.add(new Entry("Functional test mode",
                yesNo(plan.getPropertyAsString("TestPlan.functional_mode"))));
        entries.add(new Entry("Tear down on shutdown",
                yesNo(plan.getPropertyAsString("TestPlan.teardown_on_shutdown"))));
        String comments = plan.getPropertyAsString(TestElement.COMMENTS);
        if (comments != null && !comments.isBlank()) {
            entries.add(new Entry("Comments", comments));
        }
        List<Section> sections = new ArrayList<>();
        sections.add(new Section("Execution", List.copyOf(entries)));
        List<Entry> udv = argumentEntries(plan.getUserDefinedVariablesAsProperty());
        if (!udv.isEmpty()) {
            sections.add(new Section("User defined variables", udv));
        }
        return sections;
    }

    private static List<Entry> argumentEntries(JMeterProperty property) {
        if (property instanceof TestElementProperty elementProperty
                && elementProperty.getElement() instanceof Arguments arguments) {
            return argumentEntries(arguments);
        }
        return List.of();
    }

    private static Section threadGroupSection(AbstractThreadGroup group) {
        List<Entry> entries = new ArrayList<>();
        entries.add(new Entry("Threads (users)", propertyValue(group, AbstractThreadGroup.NUM_THREADS)));
        entries.add(new Entry("Ramp-up period", propertyValue(group, ThreadGroup.RAMP_TIME) + " s"));
        Controller samplerController = safeSamplerController(group);
        if (samplerController instanceof LoopController loop) {
            entries.add(new Entry("Loop count", loopCountLabel(loop)));
        }
        entries.add(new Entry("Duration", propertyValue(group, "ThreadGroup.duration") + " s"));
        entries.add(new Entry("Startup delay", propertyValue(group, "ThreadGroup.delay") + " s"));
        entries.add(new Entry("Action on sample error", onErrorLabel(
                group.getPropertyAsString(AbstractThreadGroup.ON_SAMPLE_ERROR))));
        boolean scheduler = "true".equalsIgnoreCase(group.getPropertyAsString("ThreadGroup.scheduler").trim());
        entries.add(new Entry("Schedule", scheduler ? "Enabled" : "Off"));
        return new Section("Workload", List.copyOf(entries));
    }

    private static String onErrorLabel(String value) {
        if (value == null) {
            return "";
        }
        return switch (value) {
            case AbstractThreadGroup.ON_SAMPLE_ERROR_CONTINUE -> "Continue";
            case AbstractThreadGroup.ON_SAMPLE_ERROR_START_NEXT_LOOP -> "Start next thread loop";
            case AbstractThreadGroup.ON_SAMPLE_ERROR_STOPTHREAD -> "Stop thread";
            case AbstractThreadGroup.ON_SAMPLE_ERROR_STOPTEST -> "Stop test";
            case AbstractThreadGroup.ON_SAMPLE_ERROR_STOPTEST_NOW -> "Stop test now";
            default -> value;
        };
    }

    private static Section httpSettingsSection(HTTPSamplerBase sampler) {
        List<Entry> entries = new ArrayList<>();
        putIfSet(entries, "Connect timeout", timeoutValue(sampler.getPropertyAsString(HTTPSamplerBase.CONNECT_TIMEOUT)));
        putIfSet(entries, "Response timeout", timeoutValue(sampler.getPropertyAsString(HTTPSamplerBase.RESPONSE_TIMEOUT)));
        entries.add(new Entry("Follow redirects", yesNo(sampler.getPropertyAsString(HTTPSamplerBase.FOLLOW_REDIRECTS))));
        entries.add(new Entry("Keep-Alive", yesNo(sampler.getPropertyAsString(HTTPSamplerBase.USE_KEEPALIVE))));
        return new Section("Settings", List.copyOf(entries));
    }

    private static String timeoutValue(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        return raw.trim() + " ms";
    }

    private static void putIfSet(List<Entry> entries, String label, String value) {
        if (value != null && !value.isBlank()) {
            entries.add(new Entry(label, value.trim(), isSensitiveLabel(label)));
        }
    }

    private static Section httpDefaultsSection(ConfigTestElement defaults) {
        List<Entry> entries = new ArrayList<>();
        putIfSet(entries, "Protocol", defaults.getPropertyAsString(HTTPSamplerBase.PROTOCOL));
        putIfSet(entries, "Server", defaults.getPropertyAsString(HTTPSamplerBase.DOMAIN));
        putIfSet(entries, "Port", defaults.getPropertyAsString(HTTPSamplerBase.PORT));
        putIfSet(entries, "Base path", defaults.getPropertyAsString(HTTPSamplerBase.PATH));
        putIfSet(entries, "Content encoding", defaults.getPropertyAsString(HTTPSamplerBase.CONTENT_ENCODING));
        putIfSet(entries, "Connect timeout", timeoutValue(defaults.getPropertyAsString(HTTPSamplerBase.CONNECT_TIMEOUT)));
        putIfSet(entries, "Response timeout", timeoutValue(defaults.getPropertyAsString(HTTPSamplerBase.RESPONSE_TIMEOUT)));
        return new Section("Target defaults", List.copyOf(entries));
    }

    private static Section cookieSection(CookieManager cookies) {
        return new Section("Cookies", List.of(
                new Entry("Cookie policy", cookies.getPropertyAsString("CookieManager.policy")),
                new Entry("Clear each iteration", yesNo(cookies.getPropertyAsString("CookieManager.clearEachIteration"))),
                new Entry("Implementation", cookies.getPropertyAsString("CookieManager.implementation"))));
    }

    private static Section cacheSection(CacheManager cache) {
        return new Section("Cache", List.of(
                new Entry("Max size", cache.getPropertyAsString(CacheManager.MAX_SIZE)),
                new Entry("Use expires/ cache-control", yesNo(cache.getPropertyAsString(CacheManager.USE_EXPIRES))),
                new Entry("Clear each iteration", yesNo(cache.getPropertyAsString(CacheManager.CLEAR)))));
    }

    private static Section authSection(AuthManager auth) {
        List<Entry> entries = new ArrayList<>();
        for (int i = 0; i < auth.getAuthCount(); i++) {
            org.apache.jmeter.protocol.http.control.Authorization authEntry = auth.getAuthObjectAt(i);
            String user = authEntry.getUser();
            entries.add(new Entry(user == null || user.isBlank() ? "(entry " + (i + 1) + ")" : user,
                    authEntry.getPass(), true));
        }
        entries.add(new Entry("Clear each iteration", yesNo(auth.getPropertyAsString("AuthManager.clearEachIteration"))));
        return new Section("Credentials", List.copyOf(entries));
    }

    private static String beanOrProperty(TestElement element, String property, String fallback) {
        String value = element.getPropertyAsString(property);
        if (value == null || value.isBlank()) {
            value = fallback;
        }
        return value == null ? "" : value.trim();
    }

    private static String csvString(CSVDataSet csv, String property, String fallback) {
        return beanOrProperty(csv, property, fallback);
    }

    private static Section csvSection(CSVDataSet csv) {
        return new Section("Dataset", List.of(
                new Entry("Filename", csvString(csv, "filename", csv.getFilename())),
                new Entry("Delimiter", "\"" + csvString(csv, "delimiter", csv.getDelimiter()) + "\""),
                new Entry("Encoding", csvString(csv, "fileEncoding", csv.getFileEncoding())),
                new Entry("Quoted data", yesNo(csvString(csv, "quotedData", String.valueOf(csv.getQuotedData())))),
                new Entry("Ignore first line", yesNo(csv.getPropertyAsString("ignoreFirstLine"))),
                new Entry("Sharing mode", shareModeLabel(csvString(csv, "shareMode", csv.getShareMode()))),
                new Entry("Recycle on EOF", yesNo(csvString(csv, "recycle", String.valueOf(csv.getRecycle())))),
                new Entry("Stop thread on EOF", yesNo(csvString(csv, "stopThread", String.valueOf(csv.getStopThread()))))));
    }

    private static String shareModeLabel(String mode) {
        if (mode == null) {
            return "";
        }
        return switch (mode) {
            case "shareMode.all" -> "All threads";
            case "shareMode.thread" -> "Current thread";
            case "shareMode.group" -> "Current thread group";
            default -> mode;
        };
    }

    private static List<Entry> headerEntries(HeaderManager headerManager) {
        List<Entry> entries = new ArrayList<>();
        CollectionProperty headers = headerManager.getHeaders();
        if (headers != null) {
            for (JMeterProperty property : headers) {
                if (property instanceof TestElementProperty elementProperty
                        && elementProperty.getElement() instanceof Header header) {
                    String name = header.getName();
                    if (name == null || name.isBlank()) {
                        continue;
                    }
                    entries.add(new Entry(name, header.getValue(), isSensitiveLabel(name)));
                }
            }
        }
        return List.copyOf(entries);
    }

    /** Headers from the sampler's own Header Manager plus enabled ancestor managers; nearer wins per name. */
    private static List<Entry> mergedHeaders(JMeterTreeNode samplerNode) {
        List<HeaderManager> managers = new ArrayList<>();
        Set<HeaderManager> seenManagers = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int i = 0; i < samplerNode.getChildCount(); i++) {
            if (samplerNode.getChildAt(i) instanceof JMeterTreeNode child
                    && child.getTestElement() instanceof HeaderManager headerManager
                    && child.isEnabled()
                    && seenManagers.add(headerManager)) {
                managers.add(headerManager);
            }
        }
        for (JMeterTreeNode ancestor = samplerNode.getParent() instanceof JMeterTreeNode parent ? parent : null;
                ancestor != null;
                ancestor = ancestor.getParent() instanceof JMeterTreeNode parent ? parent : null) {
            for (int i = 0; i < ancestor.getChildCount(); i++) {
                if (ancestor.getChildAt(i) instanceof JMeterTreeNode child
                        && child.getTestElement() instanceof HeaderManager headerManager
                        && isEnabledInTree(child)
                        && seenManagers.add(headerManager)) {
                    managers.add(headerManager);
                }
            }
        }
        List<Entry> merged = new ArrayList<>();
        Set<String> claimedByNearerManagers = new java.util.HashSet<>();
        for (HeaderManager manager : managers) {
            List<Entry> entries = headerEntries(manager);
            for (Entry entry : entries) {
                String key = entry.label().toLowerCase(java.util.Locale.ROOT);
                if (!claimedByNearerManagers.contains(key)) {
                    merged.add(entry);
                }
            }
            for (Entry entry : entries) {
                claimedByNearerManagers.add(entry.label().toLowerCase(java.util.Locale.ROOT));
            }
        }
        return List.copyOf(merged);
    }

    private static List<ExtractorUse> extractorUses(JMeterTreeNode node) {
        List<ExtractorUse> uses = new ArrayList<>();
        for (int i = 0; i < node.getChildCount(); i++) {
            if (!(node.getChildAt(i) instanceof JMeterTreeNode child)) {
                continue;
            }
            TestElement element = child.getTestElement();
            if (element instanceof RegexExtractor extractor) {
                uses.add(new ExtractorUse(extractor.getRefName(), extractor.getRegex()));
            } else if (element instanceof JSONPostProcessor extractor) {
                uses.add(new ExtractorUse(firstRef(extractor.getRefNames()), extractor.getJsonPathExpressions()));
            } else if (element instanceof BoundaryExtractor extractor) {
                uses.add(new ExtractorUse(extractor.getRefName(),
                        "left: " + extractor.getLeftBoundary() + " · right: " + extractor.getRightBoundary()));
            } else if (element instanceof XPathExtractor extractor) {
                uses.add(new ExtractorUse(extractor.getRefName(), extractor.getXPathQuery()));
            } else if (element instanceof XPath2Extractor extractor) {
                uses.add(new ExtractorUse(extractor.getRefName(), extractor.getXPathQuery()));
            }
        }
        return List.copyOf(uses);
    }

    /** Plugin fallback: introspects non-empty properties with humanized labels, masking secrets. */
    private static List<Section> genericSections(TestElement element) {
        java.util.Map<String, List<Entry>> byGroup = new LinkedHashMap<>();
        PropertyIterator properties = element.propertyIterator();
        while (properties.hasNext()) {
            collectGeneric(properties.next(), byGroup);
        }
        List<Section> sections = new ArrayList<>();
        byGroup.forEach((group, entries) -> sections.add(new Section(group, List.copyOf(entries))));
        return sections;
    }

    private static void collectGeneric(JMeterProperty property, java.util.Map<String, List<Entry>> byGroup) {
        if (property instanceof MultiProperty multiProperty) {
            PropertyIterator children = multiProperty.iterator();
            while (children.hasNext()) {
                collectGeneric(children.next(), byGroup);
            }
            return;
        }
        if (property instanceof TestElementProperty elementProperty) {
            PropertyIterator children = elementProperty.getElement().propertyIterator();
            while (children.hasNext()) {
                collectGeneric(children.next(), byGroup);
            }
            return;
        }
        String name = property.getName();
        if (name == null || name.startsWith("TestElement.")
                || name.equalsIgnoreCase("gui_class") || name.equalsIgnoreCase("test_class")) {
            return;
        }
        String value = property.getStringValue();
        if (value == null || value.isBlank()) {
            return;
        }
        String group = "Properties";
        int dot = name.indexOf('.');
        if (dot > 0) {
            group = humanize(name.substring(0, dot));
        }
        String label = humanize(name);
        if (value.length() > MAX_VALUE_LENGTH) {
            value = value.substring(0, MAX_VALUE_LENGTH) + "…";
        }
        byGroup.computeIfAbsent(group, key -> new ArrayList<>())
                .add(new Entry(label, value, isSensitiveLabel(name) || isSensitiveLabel(label)));
    }

    private static Controller safeSamplerController(AbstractThreadGroup g) {
        try {
            return g.getSamplerController();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String sizeOperatorSymbol(int op) {
        switch (op) {
            case 1: return "=";
            case 2: return "\u2260";
            case 3: return ">";
            case 4: return "<";
            case 5: return "\u2265";
            case 6: return "\u2264";
            default: return "";
        }
    }

    private static String sizeOperatorLabel(int op) {
        switch (op) {
            case 1: return "Equal to";
            case 2: return "Not equal to";
            case 3: return "Greater than";
            case 4: return "Less than";
            case 5: return "Greater than or equal";
            case 6: return "Less than or equal";
            default: return "";
        }
    }
}
