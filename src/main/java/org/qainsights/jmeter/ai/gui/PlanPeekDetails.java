package org.qainsights.jmeter.ai.gui;

import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.jmeter.assertions.Assertion;
import org.apache.jmeter.config.Arguments;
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
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.MultiProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jmeter.threads.ThreadGroup;
import org.qainsights.jmeter.ai.param.ParameterPlacement;

final class PlanPeekDetails {
    private static final Pattern VARIABLE = Pattern.compile("\\$\\{([^{}]+)}");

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
            url = requestUrl(sampler);
        }
        return new Details(type, method, url, assertions(node), variables(node, root));
    }

    private static String requestUrl(HTTPSamplerBase sampler) {
        String protocol = sampler.getProtocol();
        if (protocol == null || protocol.isBlank()) {
            protocol = "http";
        }
        String domain = sampler.getDomain() == null ? "" : sampler.getDomain();
        String path = sampler.getPath();
        if (path == null || path.isBlank()) {
            path = "/";
        } else if (!path.startsWith("/")) {
            path = "/" + path;
        }
        StringBuilder url = new StringBuilder(protocol).append("://").append(domain);
        if (!sampler.isProtocolDefaultPort() && sampler.getPort() > 0) {
            url.append(':').append(sampler.getPort());
        }
        return url.append(path).toString();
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
        for (String name : references) {
            variables.add(new VariableUse(name, findSource(name, node, root)));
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

    private static String findSource(String name, JMeterTreeNode node, JMeterTreeNode root) {
        if (root == null) {
            return null;
        }
        JMeterTreeNode selectedGroup = ParameterPlacement.threadGroupOf(node);
        JMeterTreeNode best = null;
        int bestScopeDepth = -1;
        Enumeration<?> nodes = root.preorderEnumeration();
        while (nodes.hasMoreElements()) {
            JMeterTreeNode candidate = (JMeterTreeNode) nodes.nextElement();
            TestElement element = candidate.getTestElement();
            if (!defines(element, name)) {
                continue;
            }
            // JMeter processes User Defined Variables across all groups before starting threads.
            JMeterTreeNode sourceGroup = ParameterPlacement.threadGroupOf(candidate);
            if (sourceGroup != null && sourceGroup != selectedGroup && !(element instanceof Arguments)) {
                continue;
            }
            int scopeDepth = commonAncestorDepth(node, candidate);
            if (scopeDepth > bestScopeDepth) {
                best = candidate;
                bestScopeDepth = scopeDepth;
            }
        }
        if (best == null) {
            return null;
        }
        String source = best.getTestElement().getName();
        if (source == null || source.isBlank()) {
            source = best.getName();
        }
        if (source == null || source.isBlank()) {
            source = best.getTestElement().getClass().getSimpleName();
        }
        return source == null || source.isBlank() ? null : source;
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
        if (element instanceof CSVDataSet csv && containsDelimited(csv.getVariableNames(), ",", name)) {
            return true;
        }
        if (element instanceof Arguments arguments) {
            for (int i = 0; i < arguments.getArgumentCount(); i++) {
                if (name.equals(arguments.getArgument(i).getName())) {
                    return true;
                }
            }
        }
        if (element instanceof TestPlan plan) {
            Map<String, String> variables = plan.getUserDefinedVariables();
            return variables != null && variables.containsKey(name);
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
