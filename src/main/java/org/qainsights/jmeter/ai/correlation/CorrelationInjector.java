package org.qainsights.jmeter.ai.correlation;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.extractor.RegexExtractor;
import org.apache.jmeter.extractor.json.jsonpath.JSONPostProcessor;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.control.Header;
import org.apache.jmeter.protocol.http.control.HeaderManager;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jmeter.testelement.TestElement;
import org.qainsights.jmeter.ai.extract.ReplacementExpressions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.tree.TreeNode;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class CorrelationInjector {

    private static final Logger log = LoggerFactory.getLogger(CorrelationInjector.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> SKIPPED_PROPERTIES = Set.of(
            TestElement.NAME, TestElement.GUI_CLASS, TestElement.TEST_CLASS,
            TestElement.ENABLED, TestElement.COMMENTS);

    public int apply(List<CorrelationCandidate> candidates) {
        GuiPackage gui = GuiPackage.getInstance();
        int applied = apply(candidates, gui.getTreeModel());
        gui.getMainFrame().repaint();
        return applied;
    }

    public int apply(List<CorrelationCandidate> candidates, JMeterTreeModel model) {
        JMeterTreeNode root = (JMeterTreeNode) model.getRoot();

        int applied = 0;
        for (CorrelationCandidate c : candidates) {
            if (c.getStatus() != CorrelationCandidate.Status.APPROVED) continue;

            log.info("Applying correlation: {} -> {} (pattern: {})",
                    c.getSourceSamplerName(), c.getVariableName(), c.getExtractionPattern());

            JMeterTreeNode sourceNode = findNode(root, c.getSourceSamplerName());
            if (sourceNode == null) {
                log.warn("Source sampler '{}' not found in test plan tree. Available samplers:", c.getSourceSamplerName());
                dumpSamplers(root, "");
                continue;
            }

            TestElement extractor = createExtractor(c);
            if (extractor == null) {
                log.error("Failed to create extractor for {}", c.getVariableName());
                continue;
            }

            try {
                if (GuiPackage.getInstance() == null) {
                    JMeterTreeNode extractorNode = new JMeterTreeNode(extractor, model);
                    model.insertNodeInto(extractorNode, sourceNode, sourceNode.getChildCount());
                } else {
                    model.addComponent(extractor, sourceNode);
                }
                log.info("Added {} extractor to '{}'", c.getExtractorType(), sourceNode.getName());
            } catch (Exception ex) {
                log.error("Failed to add extractor to '{}': {}", sourceNode.getName(), ex.getMessage());
                continue;
            }

            for (String targetName : c.getTargetSamplerNames()) {
                replaceInTarget(root, targetName, c.getParameterName(), c.getSampleValue(), c.getVariableName(),
                        c.isBearerTargetSampler(targetName));
            }

            applied++;
        }
        return applied;
    }

    private void dumpSamplers(JMeterTreeNode node, String indent) {
        if (node.getTestElement() instanceof org.apache.jmeter.samplers.AbstractSampler) {
            log.warn("  {}'{}'", indent, node.getName());
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            TreeNode child = node.getChildAt(i);
            if (child instanceof JMeterTreeNode) {
                dumpSamplers((JMeterTreeNode) child, indent + "  ");
            }
        }
    }

    JMeterTreeNode findNode(JMeterTreeNode node, String name) {
        if (node.getName().equals(name)) return node;
        // Also try matching just the last segment (e.g., "Catalog.action-4" from "test/actions/Catalog.action-4")
        if (name.contains("/") && node.getName().equals(name.substring(name.lastIndexOf('/') + 1))) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            TreeNode child = node.getChildAt(i);
            if (child instanceof JMeterTreeNode) {
                JMeterTreeNode found = findNode((JMeterTreeNode) child, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    TestElement createExtractor(CorrelationCandidate c) {
        if ("json".equals(c.getExtractorType())) {
            return createJsonExtractor(c);
        }
        return createRegexExtractor(c);
    }

    private TestElement createRegexExtractor(CorrelationCandidate c) {
        try {
            RegexExtractor el = new RegexExtractor();
            el.setName("Correlation - " + c.getVariableName());
            el.setProperty(TestElement.TEST_CLASS, RegexExtractor.class.getName());
            el.setProperty(TestElement.GUI_CLASS, "org.apache.jmeter.extractor.gui.RegexExtractorGui");
            el.setRefName(c.getVariableName());
            el.setRegex(c.getExtractionPattern());
            el.setTemplate("$1$");
            el.setDefaultValue("NOT_FOUND");
            el.setMatchNumber(1);
            boolean isHeader = c.getSourceLocation() != null
                    && c.getSourceLocation().toLowerCase(Locale.ROOT).contains("header");
            el.setUseField(isHeader ? RegexExtractor.USE_HDRS : RegexExtractor.USE_BODY);
            return el;
        } catch (Exception e) {
            log.error("Failed to create RegexExtractor", e);
            return null;
        }
    }

    private TestElement createJsonExtractor(CorrelationCandidate c) {
        try {
            JSONPostProcessor el = new JSONPostProcessor();
            el.setName("Correlation - " + c.getVariableName());
            el.setProperty(TestElement.TEST_CLASS, JSONPostProcessor.class.getName());
            el.setProperty(TestElement.GUI_CLASS, "org.apache.jmeter.extractor.json.jsonpath.gui.JSONPostProcessorGui");
            el.setRefNames(c.getVariableName());
            el.setJsonPathExpressions(c.getExtractionPattern());
            el.setMatchNumbers("1");
            el.setDefaultValues("NOT_FOUND");
            return el;
        } catch (Exception e) {
            log.error("Failed to create JSONPostProcessor", e);
            return null;
        }
    }

    void replaceInTarget(JMeterTreeNode root, String targetName, String paramName, String value, String varName) {
        replaceInTarget(root, targetName, paramName, value, varName, true);
    }

    void replaceInTarget(JMeterTreeNode root, String targetName, String paramName, String value, String varName,
                         boolean allowBearerHeader) {
        JMeterTreeNode node = findNode(root, targetName);
        if (node == null) {
            log.warn("Target sampler '{}' not found for replacement", targetName);
            return;
        }

        TestElement te = node.getTestElement();
        String replacement = "${" + varName + "}";
        boolean replaced = false;

        if (te instanceof HTTPSamplerBase) {
            HTTPSamplerBase http = (HTTPSamplerBase) te;

            // Replace in path
            String path = http.getPath();
            String updatedPath = replaceInPath(path, value, replacement);
            if (updatedPath != null && !updatedPath.equals(path)) {
                http.setPath(updatedPath);
                log.info("Replaced value in path of '{}'", targetName);
                replaced = true;
            }

            // Replace in arguments (form/query params or raw JSON/text body)
            Arguments args = http.getArguments();
            if (args != null) {
                for (int i = 0; i < args.getArgumentCount(); i++) {
                    org.apache.jmeter.config.Argument arg = args.getArgument(i);
                    String argName = arg.getName();
                    String argVal = arg.getValue();
                    boolean rawBodyArg = http.getPostBodyRaw() || argName == null || argName.isEmpty();

                    if (rawBodyArg && argVal != null) {
                        String updatedBody = replaceInRawBody(argVal, paramName, value, replacement);
                        if (!updatedBody.equals(argVal)) {
                            arg.setValue(updatedBody);
                            log.info("Replaced value in raw body of '{}'", targetName);
                            replaced = true;
                        }
                        continue;
                    }

                    // If argument name matches the parameter name, replace the entire value
                    if (argName != null && argName.equalsIgnoreCase(paramName)) {
                        if (argVal == null || !argVal.contains("${")) {
                            arg.setValue(replacement);
                            log.info("Replaced argument '{}' value with variable reference in '{}'", argName, targetName);
                            replaced = true;
                        }
                        continue;
                    }

                    // Otherwise, check if the argument value equals or contains the extracted value
                    if (argVal != null && value != null && !value.isEmpty()) {
                        if (!argVal.contains("${") && argVal.equals(value)
                                && (!value.matches("\\d+") || value.length() > 5)) {
                            arg.setValue(replacement);
                            log.info("Replaced argument '{}' exact value in '{}'", argName, targetName);
                            replaced = true;
                        } else if (value.length() > 5) {
                            String updated = replaceOutsideVariables(argVal, value, replacement);
                            if (!updated.equals(argVal)) {
                                arg.setValue(updated);
                                log.info("Replaced value in argument '{}' of '{}'", argName, targetName);
                                replaced = true;
                            }
                        }
                    }
                }
            }

            // Replace in child HeaderManager elements
            if (replaceInChildHeaders(node, paramName, value, replacement, targetName, allowBearerHeader)) {
                replaced = true;
            }
        } else {
            // Scan all non-metadata properties on non-HTTP samplers
            if (value != null && !value.isEmpty()) {
                for (org.apache.jmeter.testelement.property.PropertyIterator it = te.propertyIterator(); it.hasNext(); ) {
                    org.apache.jmeter.testelement.property.JMeterProperty prop = it.next();
                    if (SKIPPED_PROPERTIES.contains(prop.getName())) continue;
                    String strVal = prop.getStringValue();
                    if (strVal != null && (strVal.equals(value) || value.length() > 5)) {
                        String updated = strVal.equals(value) && !strVal.contains("${")
                                ? replacement
                                : replaceOutsideVariables(strVal, value, replacement);
                        if (!updated.equals(strVal)) {
                            try {
                                prop.setObjectValue(updated);
                                log.info("Replaced value in property '{}' of '{}'", prop.getName(), targetName);
                                replaced = true;
                            } catch (Exception ignored) {}
                        }
                    }
                }
            }
        }

        if (!replaced) {
            log.warn("No replacements made in target sampler '{}' - parameter '{}' or value '{}' not found",
                    targetName, paramName, value);
        }
    }

    private boolean replaceInChildHeaders(JMeterTreeNode samplerNode, String paramName, String value,
                                          String replacement, String targetName, boolean allowBearerHeader) {
        boolean replaced = false;
        for (int i = 0; i < samplerNode.getChildCount(); i++) {
            TreeNode child = samplerNode.getChildAt(i);
            if (!(child instanceof JMeterTreeNode)) continue;
            JMeterTreeNode childNode = (JMeterTreeNode) child;
            if (!childNode.isEnabled() || !(childNode.getTestElement() instanceof HeaderManager)) continue;
            HeaderManager hm = (HeaderManager) childNode.getTestElement();
            for (int j = 0; j < hm.size(); j++) {
                Header h = hm.get(j);
                if (h == null) continue;
                String hName = h.getName();
                String hVal = h.getValue();
                if (hVal == null) continue;
                if (hName != null && hName.equalsIgnoreCase(paramName)) {
                    if (!hVal.contains("${")) {
                        h.setValue(replacement);
                        log.info("Replaced header '{}' value in '{}'", hName, targetName);
                        replaced = true;
                    }
                } else if (allowBearerHeader && hName != null && "Authorization".equalsIgnoreCase(hName)
                        && hVal.regionMatches(true, 0, "Bearer ", 0, 7)
                        && !hVal.contains("${")
                        && CorrelationEngine.isBearerTokenKey(paramName)) {
                    h.setValue("Bearer " + replacement);
                    log.info("Replaced Bearer token in Authorization header of '{}'", targetName);
                    replaced = true;
                } else if (value != null && !value.isEmpty()) {
                    if (!hVal.contains("${") && hVal.equals(value)
                            && (!value.matches("\\d+") || value.length() > 5)) {
                        h.setValue(replacement);
                        log.info("Replaced exact value in header '{}' of '{}'", hName, targetName);
                        replaced = true;
                    } else if (value.length() > 5) {
                        String updated = replaceOutsideVariables(hVal, value, replacement);
                        if (!updated.equals(hVal)) {
                            h.setValue(updated);
                            log.info("Replaced value in header '{}' of '{}'", hName, targetName);
                            replaced = true;
                        }
                    }
                }
            }
        }
        return replaced;
    }

    static String replaceInPath(String path, String value, String replacement) {
        if (path == null || value == null || value.isEmpty()) {
            return path;
        }
        boolean numeric = value.matches("\\d+");
        if (!numeric && value.length() > 5) {
            String updated = replaceOutsideVariables(path, value, replacement);
            if (!updated.equals(path)) {
                return updated;
            }
        }
        // Replace only exact path segments outside ${...} spans without matching /v42/ or /orders/91234567
        int splitIdx = path.length();
        int q = path.indexOf('?');
        if (q >= 0) splitIdx = Math.min(splitIdx, q);
        int semi = path.indexOf(';');
        if (semi >= 0) splitIdx = Math.min(splitIdx, semi);
        String pathPart = path.substring(0, splitIdx);
        String suffix = path.substring(splitIdx);
        BitSet protectedSpans = ReplacementExpressions.protectedCharacters(pathPart);
        StringBuilder out = new StringBuilder(pathPart.length());
        boolean changed = false;
        int segStart = 0;
        for (int i = 0; i <= pathPart.length(); i++) {
            if (i == pathPart.length() || (pathPart.charAt(i) == '/' && !protectedSpans.get(i))) {
                String seg = pathPart.substring(segStart, i);
                int nextProtected = protectedSpans.nextSetBit(segStart);
                if ((nextProtected < 0 || nextProtected >= i) && seg.equals(value)) {
                    out.append(replacement);
                    changed = true;
                } else {
                    out.append(seg);
                }
                if (i < pathPart.length()) {
                    out.append('/');
                }
                segStart = i + 1;
            }
        }
        return changed ? out.append(suffix).toString() : path;
    }

    static String replaceInRawBody(String body, String paramName, String value, String replacement) {
        if (body == null || body.isEmpty()) {
            return body;
        }
        String trimmed = body.trim();
        if ((trimmed.startsWith("{") || trimmed.startsWith("["))
                && paramName != null && !paramName.isEmpty()) {
            // Escape-aware JSON string ("((?:[^"\\]|\\.)*)") or complete integer token ((-?\d+)(?=[\s,}\]]|$))
            Pattern fieldPattern = Pattern.compile(
                    "(?i)(\"" + Pattern.quote(paramName) + "\"\\s*:\\s*)(?:\"((?:[^\"\\\\]|\\\\.)*)\"|(-?\\d+)(?=[\\s,}\\]]|$))");
            Matcher probe = fieldPattern.matcher(body);
            int eligibleCount = 0;
            int exactValueCount = 0;
            while (probe.find()) {
                String strVal = probe.group(2);
                String numVal = probe.group(3);
                String current = strVal != null ? decodeJsonString(strVal) : numVal;
                if (current != null && !current.contains("${")) {
                    eligibleCount++;
                    if (value != null && value.equals(current)) {
                        exactValueCount++;
                    }
                }
            }
            if (exactValueCount > 0 || eligibleCount == 1) {
                boolean exactOnly = exactValueCount > 0;
                Matcher m = fieldPattern.matcher(body);
                StringBuilder sb = new StringBuilder();
                boolean changed = false;
                while (m.find()) {
                    String strVal = m.group(2);
                    String numVal = m.group(3);
                    String current = strVal != null ? decodeJsonString(strVal) : numVal;
                    if (current != null && !current.contains("${")
                            && (!exactOnly || value.equals(current))) {
                        String newVal = strVal != null ? "\"" + replacement + "\"" : replacement;
                        m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + newVal));
                        changed = true;
                    }
                }
                if (changed) {
                    m.appendTail(sb);
                    return sb.toString();
                }
            }
        }
        if (value != null && value.length() > 5) {
            return value.matches("\\d+")
                    ? replaceNumericOutsideVariables(body, value, replacement)
                    : replaceOutsideVariables(body, value, replacement);
        }
        return body;
    }

    private static String decodeJsonString(String rawInner) {
        if (rawInner == null || rawInner.indexOf('\\') < 0) {
            return rawInner;
        }
        try {
            return JSON.readValue("\"" + rawInner + "\"", String.class);
        } catch (Exception e) {
            return rawInner;
        }
    }

    static String replaceNumericOutsideVariables(String text, String value, String replacement) {
        if (text == null || value == null || value.isEmpty() || !text.contains(value)) {
            return text;
        }
        BitSet protectedSpans = ReplacementExpressions.protectedCharacters(text);
        StringBuilder result = new StringBuilder(text.length());
        int pos = 0;
        while (pos < text.length()) {
            int idx = text.indexOf(value, pos);
            if (idx < 0) {
                result.append(text, pos, text.length());
                break;
            }
            int end = idx + value.length();
            int nextProtected = protectedSpans.nextSetBit(idx);
            boolean insideVar = nextProtected >= 0 && nextProtected < end;
            boolean badLeft = idx > 0 && isNumericTokenNeighbor(text.charAt(idx - 1));
            boolean badRight = end < text.length() && isNumericTokenNeighbor(text.charAt(end));
            if (!insideVar && !badLeft && !badRight) {
                result.append(text, pos, idx).append(replacement);
                pos = end;
            } else {
                result.append(text, pos, idx + 1);
                pos = idx + 1;
            }
        }
        return result.toString();
    }

    private static boolean isNumericTokenNeighbor(char c) {
        return (c >= '0' && c <= '9') || c == '.' || c == 'e' || c == 'E';
    }

    static String replaceOutsideVariables(String text, String value, String replacement) {
        if (text == null || value == null || value.isEmpty() || !text.contains(value)) {
            return text;
        }
        StringBuilder result = new StringBuilder();
        int start = 0;
        while (start < text.length()) {
            int variable = text.indexOf("${", start);
            if (variable < 0) {
                result.append(text.substring(start).replace(value, replacement));
                break;
            }
            result.append(text.substring(start, variable).replace(value, replacement));
            int end = ReplacementExpressions.end(text, variable);
            if (end < 0) {
                result.append(text.substring(variable));
                break;
            }
            result.append(text, variable, end);
            start = end;
        }
        return result.toString();
    }
}
