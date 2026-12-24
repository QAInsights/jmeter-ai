package org.qainsights.jmeter.ai.gui;

import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.jmeter.assertions.Assertion;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.config.ConfigTestElement;
import org.apache.jmeter.config.CSVDataSet;
import org.apache.jmeter.control.Controller;
import org.apache.jmeter.control.IfController;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.control.ModuleController;
import org.apache.jmeter.control.TestFragmentController;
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

    private PlanPeekDetails() {
    }

    public static String summary(TestElement element) {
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
            variables.add(findSource(name, node, root));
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

    private static VariableUse findSource(String name, JMeterTreeNode node, JMeterTreeNode root) {
        if (root == null) {
            return new VariableUse(name, null, Confidence.UNDEFINED);
        }
        List<JMeterTreeNode> preorder = new ArrayList<>();
        Enumeration<?> nodes = root.preorderEnumeration();
        while (nodes.hasMoreElements()) {
            preorder.add((JMeterTreeNode) nodes.nextElement());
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
        if (best == null) {
            return new VariableUse(name, null, Confidence.UNDEFINED);
        }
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
        return new VariableUse(name, source, usingHeaderFallback ? Confidence.POSSIBLE : Confidence.CONFIRMED);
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
}
