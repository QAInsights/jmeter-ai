package org.qainsights.jmeter.ai.gui;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.jmeter.assertions.Assertion;
import org.apache.jmeter.config.Argument;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.config.ConfigTestElement;
import org.apache.jmeter.config.CSVDataSet;
import org.apache.jmeter.control.Controller;
import org.apache.jmeter.control.IfController;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.control.WhileController;
import org.apache.jmeter.extractor.BoundaryExtractor;
import org.apache.jmeter.extractor.RegexExtractor;
import org.apache.jmeter.extractor.XPath2Extractor;
import org.apache.jmeter.extractor.XPathExtractor;
import org.apache.jmeter.extractor.json.jsonpath.JSONPostProcessor;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.config.gui.HttpDefaultsGui;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.MultiProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;
import org.apache.jmeter.testelement.property.TestElementProperty;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jmeter.threads.ThreadGroup;

final class PlanPeekDetails {
    private static final int MAX_CSV_HEADER_BYTES = 8 * 1024;
    private static final Pattern VARIABLE = Pattern.compile("\\$\\{([^{}]+)}");
    private static final Pattern ABSOLUTE_HTTP_URL = Pattern.compile("(?i)^https?://");

    record VariableUse(String name, String source) {
    }

    record Details(String type, String method, String url, List<String> assertions, List<VariableUse> variables) {
    }

    private PlanPeekDetails() {
    }

    static String summary(TestElement element) {
        if (element == null) {
            return "";
        }
        if (element instanceof AbstractThreadGroup group) {
            Controller samplerController = group.getSamplerController();
            if (!(samplerController instanceof LoopController loop)) {
                return "";
            }
            String loops = loopValue(loop);
            String loopSummary = "-1".equals(loops) ? "∞ loops" : loops + " loops";
            return propertyValue(group, AbstractThreadGroup.NUM_THREADS) + " users · ramp-up "
                    + propertyValue(element, ThreadGroup.RAMP_TIME) + "s · " + loopSummary;
        }
        if (element instanceof LoopController loop) {
            String loops = loopValue(loop);
            return "-1".equals(loops) ? "infinite" : loops + " loops";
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
            String condition = conditional.getCondition();
            return condition == null ? "" : condition;
        }
        if (element instanceof HTTPSamplerBase sampler) {
            String method = sampler.getMethod();
            String path = sampler.getPath();
            if (path == null || path.isBlank()) {
                path = "/";
            } else if (!path.startsWith("/")) {
                path = "/" + path;
            }
            return (method == null ? "" : method) + " " + path;
        }
        return "";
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

    static Details of(JMeterTreeNode node, JMeterTreeNode root) {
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
        String path = sampler.getPropertyAsString(HTTPSamplerBase.PATH);
        if (path != null && ABSOLUTE_HTTP_URL.matcher(path).find()) {
            return path;
        }
        if (path == null || path.isBlank()) {
            path = "/";
        } else if (!path.startsWith("/")) {
            path = "/" + path;
        }

        ConfigTestElement defaults = nearestHttpDefaults(node);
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
        appendGetArguments(url, sampler, path);
        return url.toString();
    }

    private static ConfigTestElement nearestHttpDefaults(JMeterTreeNode samplerNode) {
        for (JMeterTreeNode ancestor = samplerNode; ancestor != null;
                ancestor = ancestor.getParent() instanceof JMeterTreeNode parent ? parent : null) {
            for (int i = 0; i < ancestor.getChildCount(); i++) {
                JMeterTreeNode child = (JMeterTreeNode) ancestor.getChildAt(i);
                if (child.getTestElement() instanceof ConfigTestElement defaults && isHttpDefaults(defaults)) {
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

    private static void appendGetArguments(StringBuilder url, HTTPSamplerBase sampler, String path) {
        if (!"GET".equalsIgnoreCase(sampler.getMethod()) || path.contains("?")) {
            return;
        }
        Arguments arguments = sampler.getArguments();
        if (arguments == null || arguments.getArgumentCount() == 0) {
            return;
        }
        url.append('?');
        for (int i = 0; i < arguments.getArgumentCount(); i++) {
            if (i > 0) {
                url.append('&');
            }
            Argument argument = arguments.getArgument(i);
            url.append(argument.getName()).append('=').append(argument.getValue());
        }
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

    private static List<VariableUse> variables(JMeterTreeNode node, JMeterTreeNode root) {
        LinkedHashSet<String> references = new LinkedHashSet<>();
        TestElement element = node.getTestElement();
        if (element != null) {
            PropertyIterator properties = element.propertyIterator();
            while (properties.hasNext()) {
                collectReferences(properties.next(), references);
            }
        }
        List<VariableUse> variables = new ArrayList<>(references.size());
        Map<CSVDataSet, CsvHeader> csvHeaders = new IdentityHashMap<>();
        for (String name : references) {
            variables.add(new VariableUse(name, findSource(name, node, root, csvHeaders)));
        }
        return List.copyOf(variables);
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

    private static String findSource(
            String name, JMeterTreeNode node, JMeterTreeNode root, Map<CSVDataSet, CsvHeader> csvHeaders) {
        if (root == null) {
            return null;
        }
        List<JMeterTreeNode> preorder = new ArrayList<>();
        Enumeration<?> nodes = root.preorderEnumeration();
        while (nodes.hasMoreElements()) {
            preorder.add((JMeterTreeNode) nodes.nextElement());
        }
        int nodeIndex = identityIndexOf(preorder, node);
        JMeterTreeNode selectedThreadGroup = nearestThreadGroup(node);
        JMeterTreeNode preceding = null;
        int precedingIndex = -1;
        JMeterTreeNode directChild = null;
        int directChildIndex = -1;
        JMeterTreeNode other = null;
        int otherScopeDepth = -1;
        int otherIndex = -1;
        for (int i = 0; i < preorder.size(); i++) {
            JMeterTreeNode candidate = preorder.get(i);
            TestElement element = candidate.getTestElement();
            if (!isEnabledInTree(candidate)
                    || !isInThreadGroupScope(candidate, selectedThreadGroup)
                    || !defines(element, name, csvHeaders)) {
                continue;
            }
            if (isConfigDefiner(element) || (nodeIndex >= 0 && i < nodeIndex)) {
                if (i > precedingIndex) {
                    preceding = candidate;
                    precedingIndex = i;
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
        JMeterTreeNode best = preceding != null ? preceding : directChild != null ? directChild : other;
        if (best == null) {
            return null;
        }
        TestElement element = best.getTestElement();
        String source = element.getName();
        if (source == null || source.isBlank()) {
            source = best.getName();
        }
        if (source == null || source.isBlank()) {
            source = element.getClass().getSimpleName();
        }
        if (element instanceof CSVDataSet csv
                && csv.getPropertyAsString("variableNames").isBlank()
                && !csvHeaders.get(csv).readable()) {
            source += " header";
        }
        return source == null || source.isBlank() ? null : source;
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
            if (!current.isEnabled()) {
                return false;
            }
        }
        return true;
    }

    private static boolean isInThreadGroupScope(JMeterTreeNode candidate, JMeterTreeNode selectedThreadGroup) {
        if (selectedThreadGroup == null) {
            return true;
        }
        JMeterTreeNode candidateThreadGroup = nearestThreadGroup(candidate);
        return candidateThreadGroup == null || candidateThreadGroup == selectedThreadGroup;
    }

    private static JMeterTreeNode nearestThreadGroup(JMeterTreeNode node) {
        for (JMeterTreeNode current = node; current != null;
                current = current.getParent() instanceof JMeterTreeNode parent ? parent : null) {
            if (current.getTestElement() instanceof AbstractThreadGroup) {
                return current;
            }
        }
        return null;
    }

    private static boolean isConfigDefiner(TestElement element) {
        return element instanceof CSVDataSet || element instanceof Arguments || element instanceof TestPlan;
    }

    private static boolean defines(TestElement element, String name, Map<CSVDataSet, CsvHeader> csvHeaders) {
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
            if (!variableNames.isBlank()) {
                return containsDelimited(variableNames, ",", name);
            }
            CsvHeader header = csvHeaders.computeIfAbsent(csv, PlanPeekDetails::readCsvHeader);
            return !header.readable() ? true : header.variables().contains(name);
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

    private static CsvHeader readCsvHeader(CSVDataSet csv) {
        String filename = csv.getPropertyAsString("filename");
        if (filename.contains("${")) {
            return new CsvHeader(false, Set.of());
        }
        if (filename.isBlank()) {
            return new CsvHeader(false, Set.of());
        }
        try {
            Path path = Path.of(filename);
            if (!path.isAbsolute()) {
                GuiPackage gui = GuiPackage.getInstance();
                String planFile = gui == null ? null : gui.getTestPlanFile();
                if (planFile == null || planFile.isBlank()) {
                    path = path.toAbsolutePath();
                } else {
                    Path planPath = Path.of(planFile).toAbsolutePath().getParent();
                    path = planPath == null ? path.toAbsolutePath() : planPath.resolve(path).normalize();
                }
            }
            String encoding = csv.getPropertyAsString("fileEncoding");
            Charset charset = encoding.isBlank() ? StandardCharsets.UTF_8 : Charset.forName(encoding);
            byte[] firstLine;
            try (InputStream input = new BufferedInputStream(Files.newInputStream(path))) {
                firstLine = readFirstLine(input);
            }
            String delimiter = csv.getPropertyAsString("delimiter");
            if (delimiter.isBlank()) {
                delimiter = ",";
            } else if ("\\t".equals(delimiter)) {
                delimiter = "\t";
            }
            String header = new String(firstLine, charset);
            if (header.startsWith("\uFEFF")) {
                header = header.substring(1);
            }
            LinkedHashSet<String> names = new LinkedHashSet<>();
            for (String name : header.split(Pattern.quote(delimiter), -1)) {
                if (!name.isBlank()) {
                    names.add(name.trim());
                }
            }
            return new CsvHeader(true, Set.copyOf(names));
        } catch (IOException | RuntimeException exception) {
            return new CsvHeader(false, Set.of());
        }
    }

    private static byte[] readFirstLine(InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int count = 0; count < MAX_CSV_HEADER_BYTES; count++) {
            int next = input.read();
            if (next < 0 || next == '\n' || next == '\r') {
                break;
            }
            bytes.write(next);
        }
        return bytes.toByteArray();
    }

    private record CsvHeader(boolean readable, Set<String> variables) {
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
}
