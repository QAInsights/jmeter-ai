package org.qainsights.jmeter.ai.daemon;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.jmeter.assertions.Assertion;
import org.apache.jmeter.config.ConfigElement;
import org.apache.jmeter.control.Controller;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.processor.PostProcessor;
import org.apache.jmeter.processor.PreProcessor;
import org.apache.jmeter.samplers.Sampler;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.property.CollectionProperty;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.MultiProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;
import org.apache.jmeter.testelement.property.TestElementProperty;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jmeter.timers.Timer;
import org.apache.jmeter.visualizers.Visualizer;
import org.qainsights.jmeter.ai.agent.jmeter.ElementIdResolver;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Kind;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeChange;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeId;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.PathEntry;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.PropertyChange;
import org.qainsights.jmeter.ai.agent.jmeter.PlanPreview;
import org.qainsights.jmeter.ai.gui.PlanPeekChanges;
import org.qainsights.jmeter.ai.gui.PlanPeekChanges.PeekRow;
import org.qainsights.jmeter.ai.gui.PlanPeekDetails;
import org.qainsights.jmeter.ai.intellisense.JMeterElementIntellisenseProvider;
import org.qainsights.jmeter.ai.load.WorkloadPreflight;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot;
import org.qainsights.jmeter.ai.utils.JMeterElementLabels;
import org.qainsights.jmeter.ai.utils.SafeText;

/**
 * Serializes live headless JMeter trees, element details, pending plan-review
 * change sets, preflight findings, and smoke-run snapshots to JSON DTOs for
 * IDE Webview clients (VS Code Agent View).
 */
public final class PlanSnapshotSerializer {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_PROP_VALUE_LEN = 2000;

    private PlanSnapshotSerializer() {
    }

    public static ObjectNode serializePlan(JMeterTreeNode root, Path planFile, boolean dirty,
                                           long version, PlanPreview preview) {
        ObjectNode out = JSON.createObjectNode();
        out.put("planPath", planFile == null ? null : planFile.toString());
        out.put("planName", rootName(root, planFile));
        out.put("dirty", dirty);
        out.put("version", version);

        Set<JMeterTreeNode> warnings = PlanPeekDetails.warningNodes(root);
        ElementIdResolver resolver = new ElementIdResolver();
        if (preview == null) {
            out.set("root", serializeNode(root, resolver, warnings));
            out.put("pendingChanges", 0);
        } else {
            PeekRow overlay = (PeekRow) PlanPeekChanges.build(root, preview).getRoot();
            out.set("root", serializeRow(overlay, resolver, warnings, preview, root));
            out.put("pendingChanges", preview.changes().groups().stream().mapToInt(g -> g.nodes().size()).sum());
        }
        out.put("undefinedVariables", warnings.size());
        return out;
    }

    /** Ids of the elements whose name, type, URL, variables, or property values contain {@code query}. */
    public static ObjectNode serializeSearch(JMeterTreeNode root, String query) {
        ObjectNode out = JSON.createObjectNode();
        out.put("query", query);
        ArrayNode ids = out.putArray("ids");
        String needle = query.trim().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) {
            return out;
        }
        ElementIdResolver resolver = new ElementIdResolver();
        Enumeration<?> nodes = root.preorderEnumeration();
        while (nodes.hasMoreElements()) {
            JMeterTreeNode node = (JMeterTreeNode) nodes.nextElement();
            if (node == root || node.getTestElement() == null) {
                continue;
            }
            String text = JMeterElementIntellisenseProvider.friendlyType(node.getTestElement()) + '\n'
                    + PlanPeekDetails.searchableText(node, root);
            if (text.toLowerCase(Locale.ROOT).contains(needle)) {
                ids.add(resolver.idOf(node));
            }
        }
        return out;
    }

    private static ObjectNode serializeNode(JMeterTreeNode node, ElementIdResolver resolver,
                                            Set<JMeterTreeNode> warnings) {
        ObjectNode json = serializeLive(node, resolver, warnings);
        ArrayNode children = json.putArray("children");
        for (int i = 0; i < node.getChildCount(); i++) {
            if (node.getChildAt(i) instanceof JMeterTreeNode child) {
                children.add(serializeNode(child, resolver, warnings));
            }
        }
        return json;
    }

    private static ObjectNode serializeRow(PeekRow row, ElementIdResolver resolver,
                                           Set<JMeterTreeNode> warnings, PlanPreview preview, JMeterTreeNode root) {
        ObjectNode json = row.live == null
                ? serializeAddedNode(row.change) : serializeLive(row.live, resolver, warnings);
        if (row.change != null) {
            if (row.marker != null) {
                json.put("changeKind", row.marker.name());
            }
            json.set("change", serializeRowChange(row.change, preview, root));
        }
        ArrayNode children = json.putArray("children");
        for (int i = 0; i < row.getChildCount(); i++) {
            children.add(serializeRow((PeekRow) row.getChildAt(i), resolver, warnings, preview, root));
        }
        return json;
    }

    private static ObjectNode serializeRowChange(NodeChange change, PlanPreview preview, JMeterTreeNode root) {
        ObjectNode json = JSON.createObjectNode();
        ArrayNode kinds = json.putArray("kinds");
        change.kinds().forEach(kind -> kinds.add(kind.name()));
        json.put("beforePath", joinPath(change.beforePath()));
        json.put("afterPath", joinPath(change.afterPath()));
        if (change.kinds().contains(Kind.MOVED) && change.after() != null) {
            List<PathEntry> path = change.afterPath();
            if (!path.isEmpty() && preview.liveNodes().get(path.get(0).id()) == root) {
                path = path.subList(1, path.size());
            }
            json.put("movedTo", PlanPeekChanges.position(path, change.after().index()));
        }
        json.put("javaParametersPending", !change.deferredJavaClients().isEmpty());
        writeProperties(json.putArray("properties"), change);
        return json;
    }

    private static void writeProperties(ArrayNode properties, NodeChange change) {
        for (PropertyChange property : change.properties()) {
            ObjectNode json = properties.addObject();
            json.put("name", property.name());
            json.put("before", property.displayBefore());
            json.put("after", property.displayAfter());
        }
    }

    private static ObjectNode serializeLive(JMeterTreeNode node, ElementIdResolver resolver,
                                            Set<JMeterTreeNode> warnings) {
        ObjectNode json = JSON.createObjectNode();
        TestElement element = node.getTestElement();
        json.put("id", resolver.idOf(node));
        json.put("name", node.getName() == null ? "" : node.getName());
        json.put("className", element == null ? "" : element.getClass().getName());
        json.put("type", element == null ? "Node" : element.getClass().getSimpleName());
        json.put("typeLabel", element == null ? "Node" : JMeterElementIntellisenseProvider.friendlyType(element));
        json.put("guiClass", element == null ? "" : element.getPropertyAsString(TestElement.GUI_CLASS));
        json.put("category", categoryOf(element));
        json.put("enabled", node.isEnabled());
        json.put("summary", SafeText.redactUrls(PlanPeekDetails.summary(element)));
        boolean isScript = isJsr223Element(element);
        json.put("isScript", isScript);
        if (isScript) {
            json.put("scriptLanguage", element.getPropertyAsString("scriptLanguage", "groovy"));
        }
        json.put("warning", warnings.contains(node));
        return json;
    }

    private static ObjectNode serializeAddedNode(NodeChange change) {
        ObjectNode json = JSON.createObjectNode();
        json.put("id", "staged:" + change.id().value());
        json.put("name", change.name() == null ? "" : change.name());
        json.put("className", change.className() == null ? "" : change.className());
        json.put("type", simpleTypeName(change.className()));
        String guiClass = change.afterPath().isEmpty() ? ""
                : change.afterPath().get(change.afterPath().size() - 1).guiClass();
        json.put("guiClass", guiClass == null ? "" : guiClass);
        json.put("typeLabel", JMeterElementLabels.forClassName(
                guiClass == null || guiClass.isBlank() ? simpleTypeName(change.className()) : guiClass));
        json.put("category", categoryByClassName(change.className()));
        boolean enabled = true;
        for (PropertyChange prop : change.properties()) {
            if (TestElement.ENABLED.equals(prop.name()) && prop.displayAfter() != null) {
                enabled = !"false".equalsIgnoreCase(prop.displayAfter().trim());
            }
        }
        json.put("enabled", enabled);
        json.put("summary", "");
        json.put("isScript", change.className() != null && change.className().contains("JSR223"));
        json.put("warning", false);
        return json;
    }

    public static ObjectNode serializeElementDetails(String elementId, JMeterTreeNode node, JMeterTreeNode root) {
        ObjectNode out = JSON.createObjectNode();
        TestElement element = node.getTestElement();
        PlanPeekDetails.Details details = PlanPeekDetails.of(node, root);
        out.put("id", elementId);
        out.put("name", node.getName() == null ? "" : node.getName());
        out.put("type", details.type());
        out.put("typeLabel", element == null ? details.type()
                : JMeterElementIntellisenseProvider.friendlyType(element));
        out.put("className", element == null ? "" : element.getClass().getName());
        out.put("category", categoryOf(element));
        out.put("enabled", node.isEnabled());
        out.put("method", details.method());
        out.put("url", details.url());
        ArrayNode assertions = out.putArray("assertions");
        for (String assertion : details.assertions()) {
            assertions.add(assertion);
        }
        ElementIdResolver resolver = new ElementIdResolver();
        ArrayNode variables = out.putArray("variables");
        for (PlanPeekDetails.VariableUse use : details.variables()) {
            ObjectNode v = variables.addObject();
            v.put("name", use.name());
            v.put("source", use.source() == null ? "" : use.source());
            v.put("confidence", use.confidence().name());
            if (use.confidence() != PlanPeekDetails.Confidence.UNDEFINED) {
                putId(v, "sourceId", PlanPeekDetails.resolveVariableSource(use.name(), node, root), resolver);
            }
        }
        boolean isScript = isJsr223Element(element);
        out.put("isScript", isScript);
        if (isScript && element != null) {
            out.put("scriptLanguage", element.getPropertyAsString("scriptLanguage", "groovy"));
            out.put("script", element.getPropertyAsString("script", ""));
        }
        ArrayNode props = out.putArray("properties");
        if (element != null) {
            PropertyIterator it = element.propertyIterator();
            while (it.hasNext()) {
                JMeterProperty prop = it.next();
                String name = prop.getName();
                if (name == null || name.isBlank()) {
                    continue;
                }
                ObjectNode p = props.addObject();
                p.put("name", name);
                p.put("value", formatPropertyValue(prop));
                p.put("structured", prop instanceof MultiProperty || prop instanceof TestElementProperty);
            }
        }
        out.set("inspection", serializeInspection(PlanPeekDetails.inspect(node, root),
                PlanPeekDetails.resolveModuleTarget(node, root), resolver));
        return out;
    }

    private static ObjectNode serializeInspection(PlanPeekDetails.Inspection inspection,
                                                  JMeterTreeNode moduleTarget, ElementIdResolver resolver) {
        ObjectNode out = JSON.createObjectNode();
        out.put("inheritedDefaults", inspection.inheritedDefaults());
        out.put("body", inspection.body());
        writeEntries(out.putArray("headers"), inspection.headers());
        writeEntries(out.putArray("parameters"), inspection.parameters());
        ArrayNode sections = out.putArray("sections");
        for (PlanPeekDetails.Section section : inspection.sections()) {
            ObjectNode json = sections.addObject();
            json.put("title", section.title());
            ArrayNode entries = json.putArray("entries");
            writeEntries(entries, section.entries());
            for (JsonNode entry : entries) {
                if ("Module path".equals(entry.path("label").asText())) {
                    putId((ObjectNode) entry, "targetId", moduleTarget, resolver);
                }
            }
        }
        ArrayNode codeBlocks = out.putArray("codeBlocks");
        for (PlanPeekDetails.CodeBlock block : inspection.codeBlocks()) {
            ObjectNode json = codeBlocks.addObject();
            json.put("label", block.label());
            json.put("language", block.language());
            json.put("code", block.code());
        }
        ArrayNode extractors = out.putArray("extractors");
        for (PlanPeekDetails.ExtractorUse extractor : inspection.extractors()) {
            ObjectNode json = extractors.addObject();
            json.put("variable", extractor.variable());
            json.put("expression", extractor.expression());
        }
        ArrayNode defined = out.putArray("definedVariables");
        inspection.definedVariables().forEach(defined::add);
        return out;
    }

    /** Secrets are masked here so clients never receive the raw value through the inspector. */
    private static void writeEntries(ArrayNode out, List<PlanPeekDetails.Entry> entries) {
        for (PlanPeekDetails.Entry entry : entries) {
            String value = entry.value() == null ? "" : entry.value();
            ObjectNode json = out.addObject();
            json.put("label", entry.label());
            json.put("value", entry.masked() ? PlanPeekDetails.maskSecret(entry.label(), value) : value);
        }
    }

    private static void putId(ObjectNode json, String field, JMeterTreeNode target, ElementIdResolver resolver) {
        if (target != null) {
            json.put(field, resolver.idOf(target));
        }
    }

    public static ObjectNode serializeChangeSet(String proposalId, PlanChangeSet changes) {
        ObjectNode out = JSON.createObjectNode();
        out.put("proposalId", proposalId);
        ArrayNode groups = out.putArray("groups");
        for (PlanChangeSet.Group group : changes.groups()) {
            ObjectNode g = groups.addObject();
            g.put("id", group.id().value().toString());
            ArrayNode req = g.putArray("requires");
            for (NodeId required : group.requires()) {
                req.add(required.value().toString());
            }
            ArrayNode nodes = g.putArray("nodes");
            for (NodeChange change : group.nodes()) {
                ObjectNode n = nodes.addObject();
                n.put("id", change.id().value().toString());
                n.put("name", change.name() == null ? "" : change.name());
                n.put("className", change.className() == null ? "" : change.className());
                n.put("type", simpleTypeName(change.className()));
                ArrayNode kinds = n.putArray("kinds");
                for (Kind kind : change.kinds()) {
                    kinds.add(kind.name());
                }
                n.put("beforePath", joinPath(change.beforePath()));
                n.put("afterPath", joinPath(change.afterPath()));
                writeProperties(n.putArray("properties"), change);
            }
        }
        return out;
    }

    public static ObjectNode serializeSmokeRun(SmokeRunSnapshot snap) {
        ObjectNode out = JSON.createObjectNode();
        out.put("runId", snap.runId().toString());
        out.put("source", snap.source().name());
        out.put("startedAt", snap.startedAt() == null ? null : snap.startedAt().toString());
        out.put("planName", snap.plan() == null ? "" : snap.plan().displayName());
        out.put("samples", snap.samples());
        out.put("usersStarted", snap.usersStarted());
        out.put("peakActiveThreads", snap.peakActiveThreads());
        out.put("jmeterErrors", snap.jmeterErrors());
        out.put("softFailures", snap.softFailures());
        out.put("errorRate", snap.errorRate());
        out.put("timedOut", snap.timedOut());
        out.put("stopped", snap.stopped());
        out.put("hasTransactionFailures", snap.hasTransactionFailures());
        out.set("latency", serializeLatency(snap.latency()));
        ArrayNode samplers = out.putArray("samplers");
        for (SmokeRunSnapshot.Sampler s : snap.samplers()) {
            samplers.add(serializeSampler(s));
        }
        ArrayNode topFailures = out.putArray("topFailures");
        for (SmokeRunSnapshot.Sampler s : snap.topFailures()) {
            topFailures.add(serializeSampler(s));
        }
        ArrayNode transactions = out.putArray("transactions");
        for (SmokeRunSnapshot.Transaction tx : snap.transactions()) {
            ObjectNode t = transactions.addObject();
            t.put("label", tx.label());
            t.put("samples", tx.samples());
            t.put("failed", tx.failed());
            t.set("latency", serializeLatency(tx.latency()));
            tx.failingRequest().ifPresent(fr -> {
                ObjectNode f = t.putObject("failingRequest");
                f.put("label", fr.label());
                f.put("responseCode", fr.responseCode() == null ? "" : fr.responseCode());
                f.put("firstAssertionMessage", fr.firstAssertionMessage() == null ? "" : fr.firstAssertionMessage());
            });
        }
        return out;
    }

    public static ObjectNode serializePreflightFindings(List<WorkloadPreflight.Finding> findings) {
        ObjectNode out = JSON.createObjectNode();
        ArrayNode arr = out.putArray("findings");
        for (WorkloadPreflight.Finding f : findings) {
            ObjectNode item = arr.addObject();
            item.put("severity", f.severity().name());
            item.put("title", f.title());
            item.put("detail", f.detail());
            item.put("elementPath", f.elementPath());
        }
        return out;
    }

    public static boolean isJsr223Element(TestElement element) {
        return element != null && element.getClass().getSimpleName().startsWith("JSR223");
    }

    private static ObjectNode serializeSampler(SmokeRunSnapshot.Sampler s) {
        ObjectNode node = JSON.createObjectNode();
        node.put("label", s.label());
        node.put("samples", s.samples());
        node.put("jmeterErrors", s.jmeterErrors());
        node.put("softFailures", s.softFailures());
        node.put("responseCode", s.responseCode() == null ? "" : s.responseCode());
        node.put("firstAssertionMessage", s.firstAssertionMessage() == null ? "" : s.firstAssertionMessage());
        node.set("latency", serializeLatency(s.latency()));
        return node;
    }

    private static ObjectNode serializeLatency(SmokeRunSnapshot.Latency latency) {
        ObjectNode node = JSON.createObjectNode();
        if (latency == null) {
            return node;
        }
        if (latency.medianMillis().isPresent()) {
            node.put("medianMs", latency.medianMillis().getAsLong());
        }
        if (latency.maxMillis().isPresent()) {
            node.put("maxMs", latency.maxMillis().getAsLong());
        }
        latency.percentiles().ifPresent(p -> {
            node.put("p50Ms", p.p50Millis());
            node.put("p95Ms", p.p95Millis());
            node.put("p99Ms", p.p99Millis());
        });
        node.put("estimated", latency.estimated());
        return node;
    }

    private static String categoryOf(TestElement element) {
        if (element == null) {
            return "other";
        }
        if (element instanceof TestPlan) {
            return "plan";
        }
        if (element instanceof AbstractThreadGroup) {
            return "thread-group";
        }
        if (element instanceof Sampler) {
            return "sampler";
        }
        if (element instanceof Controller) {
            return "controller";
        }
        if (element instanceof Assertion) {
            return "assertion";
        }
        if (element instanceof Timer) {
            return "timer";
        }
        if (element instanceof PreProcessor) {
            return "pre-processor";
        }
        if (element instanceof PostProcessor) {
            return "post-processor";
        }
        if (element instanceof ConfigElement) {
            return "config";
        }
        if (element instanceof Visualizer) {
            return "listener";
        }
        return "other";
    }

    private static String categoryByClassName(String className) {
        if (className == null) {
            return "other";
        }
        String lower = className.toLowerCase(Locale.ROOT);
        if (lower.contains("threadgroup")) {
            return "thread-group";
        }
        if (lower.contains("sampler")) {
            return "sampler";
        }
        if (lower.contains("controller")) {
            return "controller";
        }
        if (lower.contains("assertion")) {
            return "assertion";
        }
        if (lower.contains("timer")) {
            return "timer";
        }
        if (lower.contains("extractor") || lower.contains("postprocessor")) {
            return "post-processor";
        }
        if (lower.contains("preprocessor")) {
            return "pre-processor";
        }
        if (lower.contains("config") || lower.contains("manager") || lower.contains("csvdataset")) {
            return "config";
        }
        if (lower.contains("visualizer") || lower.contains("listener")) {
            return "listener";
        }
        return "other";
    }

    private static String joinPath(List<PathEntry> path) {
        if (path == null || path.isEmpty()) {
            return "";
        }
        List<String> parts = new ArrayList<>(path.size());
        for (PathEntry entry : path) {
            parts.add(entry.name());
        }
        return String.join(" / ", parts);
    }

    private static String simpleTypeName(String className) {
        if (className == null || className.isBlank()) {
            return "Element";
        }
        int dot = className.lastIndexOf('.');
        return dot >= 0 && dot + 1 < className.length() ? className.substring(dot + 1) : className;
    }

    private static String rootName(JMeterTreeNode root, Path planFile) {
        if (planFile != null && planFile.getFileName() != null) {
            return planFile.getFileName().toString();
        }
        if (root != null && root.getChildCount() > 0 && root.getChildAt(0) instanceof JMeterTreeNode plan) {
            return plan.getName() == null ? "Test Plan" : plan.getName();
        }
        return "Test Plan";
    }

    private static String formatPropertyValue(JMeterProperty prop) {
        if (prop instanceof CollectionProperty list) {
            return "[" + list.size() + " items]";
        }
        if (prop instanceof TestElementProperty) {
            return "[nested element]";
        }
        if (prop instanceof MultiProperty) {
            return "[structured value]";
        }
        String value = prop.getStringValue();
        if (value == null) {
            return "";
        }
        return value.length() > MAX_PROP_VALUE_LEN ? value.substring(0, MAX_PROP_VALUE_LEN) + "…" : value;
    }
}
