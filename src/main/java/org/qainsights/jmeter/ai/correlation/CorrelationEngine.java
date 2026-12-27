package org.qainsights.jmeter.ai.correlation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.engine.StandardJMeterEngine;
import org.apache.jmeter.JMeter;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.control.Header;
import org.apache.jmeter.protocol.http.control.HeaderManager;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jmeter.samplers.*;
import org.apache.jmeter.testelement.AbstractTestElement;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.ListedHashTree;
import org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner;
import org.qainsights.jmeter.ai.extract.ReplacementExpressions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.tree.TreeNode;
import javax.xml.stream.*;
import java.io.*;
import java.net.MalformedURLException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class CorrelationEngine {

    private static final Logger log = LoggerFactory.getLogger(CorrelationEngine.class);
    private static final ReentrantLock REPLAY_LOCK = new ReentrantLock();
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern JSON_IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private final CorrelationConfig config = new CorrelationConfig();
    private final Map<AbstractSampler, List<HeaderManager>> samplerHeaders = new IdentityHashMap<>();

    private int samplersFound;
    private int resultsCaptured;
    private int candidatesFound;
    private int reusedFound;
    private volatile boolean cancelled;

    public synchronized void cancel() {
        cancelled = true;
    }

    private void checkCancelled() {
        if (cancelled || Thread.currentThread().isInterrupted()) {
            throw new CancellationException();
        }
    }

    public int getSamplersFound() { return samplersFound; }
    public int getResultsCaptured() { return resultsCaptured; }
    public int getCandidatesFound() { return candidatesFound; }
    public int getReusedFound() { return reusedFound; }

    public List<CorrelationCandidate> runAndCorrelate() throws Exception {
        checkCancelled();
        return runAndCorrelate(GuiPackage.getInstance().getTreeModel());
    }

    /** Headless entry point: runs correlation against an explicit {@link JMeterTreeModel} without GuiPackage. */
    public List<CorrelationCandidate> runAndCorrelate(JMeterTreeModel model) throws Exception {
        List<AbstractSampler> samplers = collectSamplers(model);
        samplersFound = samplers.size();
        if (samplers.isEmpty()) return Collections.emptyList();
        List<SampleResult> results = replayTestPlan(model);
        resultsCaptured = results.size();
        return correlate(samplers, results);
    }

    public List<CorrelationCandidate> correlateFromJtl(Path jtlPath) throws Exception {
        List<AbstractSampler> samplers = collectSamplers();
        samplersFound = samplers.size();
        List<SampleResult> results = parseJtl(jtlPath);
        resultsCaptured = results.size();
        return correlate(samplers, results);
    }

    List<CorrelationCandidate> correlate(List<AbstractSampler> samplers, List<SampleResult> results) {
        List<CorrelationCandidate> candidates = detectCandidates(samplers, results);
        candidatesFound = candidates.size();
        crossReference(candidates, samplers);
        List<CorrelationCandidate> reused = new ArrayList<>();
        Set<String> usedVarNames = new HashSet<>();
        for (CorrelationCandidate c : candidates) {
            checkCancelled();
            if (c.getUsageCount() > 0) {
                generatePattern(c);
                String base = c.getVariableName();
                String unique = base;
                int suffix = 2;
                while (!usedVarNames.add(unique)) {
                    unique = base + "_" + suffix++;
                }
                c.setVariableName(unique);
                reused.add(c);
            }
        }
        reusedFound = reused.size();
        return reused;
    }

    private List<AbstractSampler> collectSamplers() {
        checkCancelled();
        return collectSamplers(GuiPackage.getInstance().getTreeModel());
    }

    private List<AbstractSampler> collectSamplers(JMeterTreeModel model) {
        checkCancelled();
        samplerHeaders.clear();
        List<AbstractSampler> samplers = new ArrayList<>();
        JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
        Enumeration<TreeNode> nodes = root.depthFirstEnumeration();
        while (nodes.hasMoreElements()) {
            checkCancelled();
            JMeterTreeNode node = (JMeterTreeNode) nodes.nextElement();
            if (node.getTestElement() instanceof AbstractSampler) {
                AbstractSampler sampler = (AbstractSampler) node.getTestElement();
                samplers.add(sampler);
                List<HeaderManager> headers = new ArrayList<>();
                for (int i = 0; i < node.getChildCount(); i++) {
                    TreeNode child = node.getChildAt(i);
                    if (child instanceof JMeterTreeNode) {
                        JMeterTreeNode childNode = (JMeterTreeNode) child;
                        if (childNode.isEnabled() && childNode.getTestElement() instanceof HeaderManager) {
                            headers.add((HeaderManager) childNode.getTestElement());
                        }
                    }
                }
                if (!headers.isEmpty()) {
                    samplerHeaders.put(sampler, headers);
                }
            }
        }
        return samplers;
    }

    private List<SampleResult> replayTestPlan(JMeterTreeModel model) throws Exception {
        checkCancelled();
        if (!REPLAY_LOCK.tryLock()) {
            throw new IllegalStateException("A previous correlation replay is still running or stopping.");
        }
        try {
            return replayUnderLock(model);
        } finally {
            REPLAY_LOCK.unlock();
        }
    }

    private List<SampleResult> replayUnderLock(JMeterTreeModel model) throws Exception {
        HashTree testPlanTree = model.getTestPlan();
        ListedHashTree clonedTree = (ListedHashTree) testPlanTree.clone();
        HashTree execTree = JMeter.convertSubTree(clonedTree, true);
        TestPlanRunner.forceSingleIteration(execTree);
        checkCancelled();
        Collector.prepare();
        for (Object key : execTree.list()) {
            HashTree sub = execTree.getTree(key);
            if (sub == null) continue;
            sub.add(new Collector());
        }
        StandardJMeterEngine engine = new StandardJMeterEngine() {
            @Override
            public void run() {
                if (!cancelled) {
                    super.run();
                }
            }
        };
        engine.configure(execTree);
        synchronized (this) {
            checkCancelled();
            engine.runTest();
        }
        awaitReplay(engine);
        checkCancelled();
        return Collector.getResults();
    }

    private void awaitReplay(StandardJMeterEngine engine) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(300);
        long nextStop = System.nanoTime();
        boolean interrupted = false;
        boolean timedOut = false;
        try {
            while (true) {
                long now = System.nanoTime();
                timedOut |= now - deadline >= 0;
                if ((cancelled || interrupted || timedOut) && now - nextStop >= 0) {
                    engine.stopTest(true);
                    nextStop = now + TimeUnit.SECONDS.toNanos(1);
                }
                try {
                    engine.awaitTermination(Duration.ofMillis(100));
                    break;
                } catch (TimeoutException waiting) {
                    // Stop can race JMeter startup, so retry until the engine exits.
                } catch (InterruptedException stopRequested) {
                    interrupted = true;
                    cancel();
                }
            }
            if (timedOut && !cancelled) {
                throw new TimeoutException("Correlation replay exceeded 300 seconds.");
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    List<SampleResult> parseJtl(Path jtlPath) throws Exception {
        checkCancelled();
        byte[] bytes = Files.readAllBytes(jtlPath);
        checkCancelled();
        String content = new String(bytes, StandardCharsets.UTF_8).trim();
        if (content.isEmpty()) throw new IOException("JTL file is empty");
        if (!content.startsWith("<?xml") && !content.startsWith("<testResults")) {
            throw new IOException("JTL file is not XML. CSV JTL files are not supported.");
        }
        XMLInputFactory factory = XMLInputFactory.newInstance();
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        XMLStreamReader reader = factory.createXMLStreamReader(new ByteArrayInputStream(bytes));
        try {
            return readJtlResults(reader);
        } finally {
            reader.close();
        }
    }

    private List<SampleResult> readJtlResults(XMLStreamReader reader) throws XMLStreamException, MalformedURLException {
        List<SampleResult> results = new ArrayList<>();
        String label = null, responseHeaders = "", requestHeaders = "", responseData = "", requestData = "", url = "";
        long timestamp = 0;
        String currentElement = null;
        StringBuilder textBuf = new StringBuilder();
        int depth = 0;
        while (reader.hasNext()) {
            checkCancelled();
            switch (reader.next()) {
                case XMLStreamConstants.START_ELEMENT:
                    String name = reader.getLocalName();
                    if ("httpSample".equals(name) || "sample".equals(name)) {
                        if (depth == 0) {
                            label = getAttr(reader, "lb");
                            timestamp = parseLong(getAttr(reader, "ts"));
                            responseHeaders = ""; requestHeaders = ""; responseData = ""; requestData = "";
                            url = getAttr(reader, "url");
                        }
                        depth++;
                    } else if (depth == 1) {
                        currentElement = name; textBuf.setLength(0);
                    }
                    break;
                case XMLStreamConstants.CHARACTERS:
                    if (currentElement != null) textBuf.append(reader.getText());
                    break;
                case XMLStreamConstants.END_ELEMENT:
                    String endName = reader.getLocalName();
                    if ("httpSample".equals(endName) || "sample".equals(endName)) {
                        depth--;
                        if (depth == 0) {
                            SampleResult sr = new SampleResult();
                            sr.setSampleLabel(label != null ? label : "");
                            sr.setStampAndTime(timestamp, 0);
                            sr.setResponseData(responseData, StandardCharsets.UTF_8.name());
                            sr.setResponseHeaders(responseHeaders);
                            sr.setRequestHeaders(requestHeaders);
                            sr.setSamplerData(requestData);
                            if (!url.isEmpty()) sr.setURL(new java.net.URL(url));
                            sr.setSuccessful(true);
                            results.add(sr);
                        }
                    } else if (currentElement != null && depth == 1) {
                        String text = textBuf.toString();
                        switch (currentElement) {
                            case "responseHeader": responseHeaders = text; break;
                            case "requestHeader": requestHeaders = text; break;
                            case "responseData": responseData = text; break;
                            case "samplerData": requestData = text; break;
                            case "queryString": requestData = text; break;
                            case "java.net.URL": case "url": url = text; break;
                        }
                        currentElement = null;
                    }
                    break;
            }
        }
        checkCancelled();
        results.sort(Comparator.comparingLong(SampleResult::getTimeStamp));
        return results;
    }

    private static String getAttr(XMLStreamReader r, String n) {
        for (int i = 0; i < r.getAttributeCount(); i++)
            if (n.equals(r.getAttributeLocalName(i))) return r.getAttributeValue(i);
        return "";
    }
    private static long parseLong(String s) { try { return Long.parseLong(s); } catch (Exception e) { return 0; } }

    List<CorrelationCandidate> detectCandidates(List<AbstractSampler> samplers, List<SampleResult> results) {
        List<CorrelationCandidate> candidates = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Set<String> seenValues = new HashSet<>();
        for (int i = 0; i < results.size(); i++) {
            checkCancelled();
            SampleResult result = results.get(i);
            String body = result.getResponseDataAsString();
            String respHeaders = result.getResponseHeaders();
            int idx = findSampler(samplers, result.getSampleLabel(), i);
            if (idx < 0) continue;
            AbstractSampler sampler = samplers.get(idx);

            if (respHeaders != null) {
                Matcher cm = Pattern.compile("(?i)^Set-Cookie:\\s*([^=]+)=([^;\\r\\n]+)", Pattern.MULTILINE).matcher(respHeaders);
                while (cm.find()) {
                    checkCancelled();
                    String n = cm.group(1).trim(), v = cm.group(2).trim();
                    if (config.isDynamicKeyName(n) && okForKey(n, v)) {
                        String key = idx + "|" + n.toLowerCase(Locale.ROOT) + "|Response Header: Set-Cookie";
                        if (seen.add(key)) {
                            seenValues.add(idx + "|" + v);
                            candidates.add(mk(n, v, sampler, idx, "Response Header: Set-Cookie"));
                        }
                    }
                }
                Matcher hm = Pattern.compile("^([A-Za-z0-9-]+):\\s*([^\\r\\n]+)$", Pattern.MULTILINE).matcher(respHeaders);
                while (hm.find()) {
                    checkCancelled();
                    String headerName = hm.group(1).trim();
                    String headerVal = hm.group(2).trim();
                    if ("Set-Cookie".equalsIgnoreCase(headerName)) continue;
                    if (config.isDynamicKeyName(headerName) && okForKey(headerName, headerVal)) {
                        String loc = "Response Header: " + headerName;
                        String key = idx + "|" + headerName.toLowerCase(Locale.ROOT) + "|" + loc;
                        if (seen.add(key)) {
                            seenValues.add(idx + "|" + headerVal);
                            candidates.add(mk(headerName, headerVal, sampler, idx, loc));
                        }
                    }
                }
            }
            if (body != null) {
                boolean parsedJson = detectJsonCandidates(body, sampler, idx, candidates, seen, seenValues);
                for (String token : config.getKnownTokens()) {
                    String qt = Pattern.quote(token);
                    String[][] patterns = {
                        {"\"" + qt + "\"\\s*:\\s*(?:\"([^\"]+)\"|(-?\\d+))", "Response Body (JSON)"},
                        {";" + qt + "=([^;/?#\"'<>\\s]+)", "Response Body (URL path)"},
                        {"(?<![A-Za-z0-9_.-])" + qt + "=([^&;\\s\"'<>]+)", "Response Body (form)"},
                        {"<input[^>]*name=[\"']" + qt + "[\"'][^>]*value=[\"']([^\"']+)[\"']", "Response Body (hidden input)"},
                        {"<input[^>]*value=[\"']([^\"']+)[\"'][^>]*name=[\"']" + qt + "[\"']", "Response Body (hidden input)"}
                    };
                    for (int pIdx = 0; pIdx < patterns.length; pIdx++) {
                        if (parsedJson && pIdx == 0) continue;
                        String[] pp = patterns[pIdx];
                        checkCancelled();
                        Matcher m = Pattern.compile(pp[0], Pattern.CASE_INSENSITIVE).matcher(body);
                        while (m.find()) {
                            checkCancelled();
                            String v = m.group(1);
                            if (v == null && m.groupCount() >= 2) {
                                v = m.group(2);
                            }
                            String key = idx + "|" + token + "|" + pp[1];
                            if (okForKey(token, v) && seen.add(key)) {
                                seenValues.add(idx + "|" + v);
                                CorrelationCandidate c = mk(token, v, sampler, idx, pp[1]);
                                if (pIdx == 4) {
                                    String cleanName = token.replaceAll("^_+", "");
                                    c.setExtractorType("regex");
                                    c.setExtractionPattern("(?is)<input[^>]*?value=[\"']([^\"']+)[\"'][^>]*?name=[\"']_*"
                                            + escapeRegex(cleanName) + "[\"']");
                                }
                                candidates.add(c);
                            }
                        }
                    }
                }
                for (CorrelationConfig.CustomPattern cp : config.getCustomPatterns()) {
                    checkCancelled();
                    Matcher m = cp.getPattern().matcher(body);
                    while (m.find()) {
                        checkCancelled();
                        String v = m.group();
                        String key = idx + "|" + cp.getName().toLowerCase(Locale.ROOT) + "|Response Body (custom)";
                        if (okCustom(v) && !seenValues.contains(idx + "|" + v) && seen.add(key)) {
                            seenValues.add(idx + "|" + v);
                            CorrelationCandidate c = mk(cp.getName(), v, sampler, idx, "Response Body (custom)");
                            c.setExtractorType("regex");
                            c.setExtractionPattern("(" + cp.getPattern().pattern() + ")");
                            candidates.add(c);
                        }
                    }
                }
            }
        }
        return candidates;
    }

    private boolean detectJsonCandidates(String body, AbstractSampler sampler, int idx,
                                         List<CorrelationCandidate> candidates,
                                         Set<String> seen, Set<String> seenValues) {
        String trimmed = body.trim();
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            return false;
        }
        JsonNode root;
        try {
            root = JSON.readTree(trimmed);
        } catch (Exception e) {
            return false;
        }
        if (root == null || (!root.isObject() && !root.isArray())) {
            return false;
        }
        walkJson(root, "$", null, sampler, idx, candidates, seen, seenValues);
        return true;
    }

    private void walkJson(JsonNode node, String path, String key, AbstractSampler sampler, int idx,
                          List<CorrelationCandidate> candidates, Set<String> seen, Set<String> seenValues) {
        checkCancelled();
        if (node == null) return;
        if (node.isTextual() || node.isIntegralNumber()) {
            if (key != null && config.isDynamicKeyName(key)) {
                String v = node.asText();
                String dedupKey = idx + "|" + path + "|Response Body (JSON)";
                if (okForKey(key, v) && seen.add(dedupKey)) {
                    seenValues.add(idx + "|" + v);
                    CorrelationCandidate c = mk(key, v, sampler, idx, "Response Body (JSON)");
                    c.setExtractorType("json");
                    c.setExtractionPattern(path);
                    candidates.add(c);
                }
            }
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                walkJson(node.get(i), path + "[" + i + "]", key, sampler, idx, candidates, seen, seenValues);
            }
        } else if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> it = node.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> entry = it.next();
                String k = entry.getKey();
                String segment = JSON_IDENTIFIER.matcher(k).matches()
                        ? "." + k
                        : "['" + k.replace("\\", "\\\\").replace("'", "\\'") + "']";
                walkJson(entry.getValue(), path + segment, k, sampler, idx, candidates, seen, seenValues);
            }
        }
    }

    private CorrelationCandidate mk(String n, String v, AbstractSampler s, int i, String loc) {
        CorrelationCandidate c = new CorrelationCandidate();
        c.setParameterName(n); c.setSampleValue(v); c.setSourceSamplerName(s.getName());
        c.setSourceSamplerIndex(i); c.setSourceLocation(loc);
        return c;
    }

    private int findSampler(List<AbstractSampler> samplers, String label, int fb) {
        if (label == null) return fb < samplers.size() ? fb : -1;
        for (int i = 0; i < samplers.size(); i++) if (label.equals(samplers.get(i).getName())) return i;
        return fb < samplers.size() ? fb : -1;
    }

    private boolean okForKey(String key, String v) {
        if (v == null || v.isEmpty() || v.contains("${")) {
            return false;
        }
        if (config.getExcludeValues().contains(v.toLowerCase(Locale.ROOT))) {
            return false;
        }
        if (v.matches("-?\\d+")) {
            if (v.startsWith("-")) {
                return false;
            }
            if (config.isIdKey(key)) {
                return v.matches("[1-9]\\d*");
            }
            return config.isDynamicKeyName(key) && v.length() >= config.getMinValueLength();
        }
        return v.length() >= config.getMinValueLength();
    }

    private boolean okCustom(String v) {
        return v != null && v.length() >= config.getMinValueLength() && !v.contains("${")
                && !config.getExcludeValues().contains(v.toLowerCase(Locale.ROOT));
    }

    void crossReference(List<CorrelationCandidate> candidates, List<AbstractSampler> samplers) {
        for (CorrelationCandidate c : candidates) {
            for (int i = c.getSourceSamplerIndex() + 1; i < samplers.size(); i++) {
                checkCancelled();
                AbstractSampler s = samplers.get(i);
                boolean found = false;
                if (s instanceof HTTPSamplerBase) {
                    HTTPSamplerBase http = (HTTPSamplerBase) s;
                    Arguments args = http.getArguments();
                    if (args != null) {
                        for (int j = 0; j < args.getArgumentCount(); j++) {
                            org.apache.jmeter.config.Argument a = args.getArgument(j);
                            String argName = a.getName();
                            String argVal = a.getValue();
                            boolean rawBodyArg = http.getPostBodyRaw() || argName == null || argName.isEmpty();
                            if (rawBodyArg) {
                                if (jsonBodyHasField(argVal, c.getParameterName())
                                        || matchesValueInText(argVal, c.getSampleValue(), false)) {
                                    found = true;
                                    break;
                                }
                            } else {
                                if (argName.equalsIgnoreCase(c.getParameterName())
                                        && (argVal == null || !argVal.contains("${"))) {
                                    found = true;
                                    break;
                                }
                                if (matchesValueInText(argVal, c.getSampleValue(), true)) {
                                    found = true;
                                    break;
                                }
                            }
                        }
                    }
                    if (!found && matchesValueInPath(http.getPath(), c.getSampleValue())) {
                        found = true;
                    }
                    if (!found && matchesInHeaderManagers(samplers, s, i, c, candidates)) {
                        found = true;
                    }
                }
                if (found) { c.addTargetSamplerName(s.getName()); c.addTargetSamplerIndex(i); }
            }
        }
    }

    private boolean matchesInHeaderManagers(List<AbstractSampler> samplers, AbstractSampler sampler, int samplerIndex,
                                            CorrelationCandidate c, List<CorrelationCandidate> allCandidates) {
        List<HeaderManager> managers = samplerHeaders.get(sampler);
        if (managers == null || managers.isEmpty()) {
            return false;
        }
        AbstractSampler sourceSampler = c.getSourceSamplerIndex() >= 0 && c.getSourceSamplerIndex() < samplers.size()
                ? samplers.get(c.getSourceSamplerIndex())
                : null;
        for (HeaderManager hm : managers) {
            for (int i = 0; i < hm.size(); i++) {
                Header h = hm.get(i);
                if (h == null) continue;
                String name = h.getName();
                String val = h.getValue();
                if (val == null || val.isEmpty()) continue;
                if (name != null && name.equalsIgnoreCase(c.getParameterName()) && !val.contains("${")) {
                    return true;
                }
                if (matchesValueInText(val, c.getSampleValue(), true)) {
                    return true;
                }
                if (name != null && "Authorization".equalsIgnoreCase(name)
                        && val.regionMatches(true, 0, "Bearer ", 0, 7)
                        && !val.contains("${")
                        && isBearerTokenKey(c.getParameterName())
                        && sameOrigin(sourceSampler, sampler)
                        && isPreferredBearerCandidate(c, samplerIndex, val, allCandidates)) {
                    c.addBearerTargetSamplerName(sampler.getName());
                    return true;
                }
            }
        }
        return false;
    }

    static boolean sameOrigin(AbstractSampler source, AbstractSampler target) {
        if (!(source instanceof HTTPSamplerBase) || !(target instanceof HTTPSamplerBase)) {
            return true;
        }
        HTTPSamplerBase s = (HTTPSamplerBase) source;
        HTTPSamplerBase t = (HTTPSamplerBase) target;
        String sDomain = s.getDomain() == null ? "" : s.getDomain().trim();
        String tDomain = t.getDomain() == null ? "" : t.getDomain().trim();
        if (sDomain.isEmpty() || tDomain.isEmpty()) {
            return true;
        }
        if (!sDomain.equalsIgnoreCase(tDomain)) {
            return false;
        }
        String sProto = s.getProtocol() == null || s.getProtocol().isBlank() ? "http" : s.getProtocol().trim();
        String tProto = t.getProtocol() == null || t.getProtocol().isBlank() ? "http" : t.getProtocol().trim();
        if (!sProto.equalsIgnoreCase(tProto)) {
            return false;
        }
        return s.getPort() == t.getPort();
    }

    private boolean isPreferredBearerCandidate(CorrelationCandidate candidate, int samplerIndex,
                                               String headerValue, List<CorrelationCandidate> allCandidates) {
        int myPriority = bearerPriority(candidate.getParameterName());
        for (CorrelationCandidate other : allCandidates) {
            if (other == candidate || other.getSourceSamplerIndex() >= samplerIndex) continue;
            if (!isBearerTokenKey(other.getParameterName())) continue;
            // If another candidate literally matches the header value, let that one win.
            if (matchesValueInText(headerValue, other.getSampleValue(), true)) {
                return false;
            }
            int otherPriority = bearerPriority(other.getParameterName());
            if (otherPriority < myPriority) {
                return false;
            }
            if (otherPriority == myPriority && other.getSourceSamplerIndex() > candidate.getSourceSamplerIndex()) {
                return false;
            }
        }
        return true;
    }

    private static int bearerPriority(String paramName) {
        if (paramName == null) return 99;
        String lower = paramName.toLowerCase(Locale.ROOT);
        if ("access_token".equals(lower) || "accesstoken".equals(lower)) return 1;
        if ("auth_token".equals(lower) || "authtoken".equals(lower)) return 2;
        if ("bearer".equals(lower)) return 3;
        if ("jwt".equals(lower)) return 4;
        if ("id_token".equals(lower) || "idtoken".equals(lower)) return 5;
        return 99;
    }

    static boolean isBearerTokenKey(String paramName) {
        return bearerPriority(paramName) < 99;
    }

    private boolean matchesValueInText(String text, String sampleValue, boolean allowExactWholeMatch) {
        if (text == null || sampleValue == null || sampleValue.isEmpty()) {
            return false;
        }
        if (allowExactWholeMatch && text.equals(sampleValue)) {
            return (!sampleValue.matches("\\d+") && sampleValue.length() >= config.getMinValueLength())
                    || sampleValue.length() > 5;
        }
        if (sampleValue.length() > 5 && containsOutsideVariables(text, sampleValue)) {
            return true;
        }
        return false;
    }

    static boolean containsOutsideVariables(String text, String needle) {
        if (text == null || needle == null || needle.isEmpty()) return false;
        BitSet protectedSpans = ReplacementExpressions.protectedCharacters(text);
        int idx = text.indexOf(needle);
        while (idx >= 0) {
            int nextProtected = protectedSpans.nextSetBit(idx);
            if (nextProtected < 0 || nextProtected >= idx + needle.length()) {
                return true;
            }
            idx = text.indexOf(needle, idx + 1);
        }
        return false;
    }

    static boolean matchesValueInPath(String path, String sampleValue) {
        if (path == null || sampleValue == null || sampleValue.isEmpty()) {
            return false;
        }
        boolean numeric = sampleValue.matches("\\d+");
        if (!numeric && sampleValue.length() > 5 && containsOutsideVariables(path, sampleValue)) {
            return true;
        }
        String pathOnly = path;
        int q = pathOnly.indexOf('?');
        if (q >= 0) pathOnly = pathOnly.substring(0, q);
        int semi = pathOnly.indexOf(';');
        if (semi >= 0) pathOnly = pathOnly.substring(0, semi);
        BitSet protectedSpans = ReplacementExpressions.protectedCharacters(pathOnly);
        int segStart = 0;
        for (int i = 0; i <= pathOnly.length(); i++) {
            if (i == pathOnly.length() || (pathOnly.charAt(i) == '/' && !protectedSpans.get(i))) {
                int nextProtected = protectedSpans.nextSetBit(segStart);
                if ((nextProtected < 0 || nextProtected >= i)
                        && pathOnly.substring(segStart, i).equals(sampleValue)) {
                    return true;
                }
                segStart = i + 1;
            }
        }
        return false;
    }

    static boolean jsonBodyHasField(String body, String paramName) {
        if (body == null || paramName == null || paramName.isEmpty()) {
            return false;
        }
        String trimmed = body.trim();
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            return false;
        }
        try {
            // Quote unquoted JMeter ${var} placeholders outside JSON strings so partially correlated templates parse.
            String parseable = quoteUnquotedJsonVariables(trimmed);
            return jsonNodeHasField(JSON.readTree(parseable), paramName);
        } catch (Exception e) {
            return false;
        }
    }

    static String quoteUnquotedJsonVariables(String json) {
        StringBuilder out = new StringBuilder(json.length());
        boolean inString = false;
        boolean escaped = false;
        int i = 0;
        while (i < json.length()) {
            char c = json.charAt(i);
            if (inString) {
                out.append(c);
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                i++;
            } else if (c == '"') {
                inString = true;
                out.append(c);
                i++;
            } else if (c == '$' && i + 1 < json.length() && json.charAt(i + 1) == '{') {
                int end = ReplacementExpressions.end(json, i);
                if (end > i) {
                    out.append("\"__JMETER_VAR__\"");
                    i = end;
                } else {
                    out.append(c);
                    i++;
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    private static boolean jsonNodeHasField(JsonNode node, String paramName) {
        if (node == null) return false;
        if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> it = node.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> entry = it.next();
                JsonNode val = entry.getValue();
                if (entry.getKey().equalsIgnoreCase(paramName) && (val.isTextual() || val.isIntegralNumber())) {
                    String textVal = val.asText();
                    if (!textVal.contains("${") && !"__JMETER_VAR__".equals(textVal)) {
                        return true;
                    }
                }
                if (jsonNodeHasField(val, paramName)) {
                    return true;
                }
            }
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                if (jsonNodeHasField(node.get(i), paramName)) {
                    return true;
                }
            }
        }
        return false;
    }

    void generatePattern(CorrelationCandidate c) {
        String paramName = c.getParameterName();
        c.setVariableName(toVarName(paramName));
        String loc = c.getSourceLocation();

        if ("json".equals(c.getExtractorType())
                && c.getExtractionPattern() != null && !c.getExtractionPattern().isEmpty()) {
            return;
        }
        if (c.getExtractionPattern() != null && !c.getExtractionPattern().isEmpty()
                && loc != null && (loc.contains("custom") || loc.contains("hidden input"))) {
            c.setExtractorType("regex");
            return;
        }

        c.setExtractorType("regex");

        // Make the pattern flexible for parameters with leading underscores
        // Strip leading underscores and make them optional in the regex
        // e.g., _sourcePage or __token in config should match sourcepage, _sourcepage, __sourcepage, etc. in HTML
        String cleanName = paramName.replaceAll("^_+", ""); // Remove all leading underscores
        String esc = escapeRegex(cleanName);

        // Add optional underscore prefix pattern: _* matches zero or more underscores
        String flexibleEsc = "_*" + esc;

        // Use (?i) for case-insensitive matching and (?s) for DOTALL mode
        if (loc != null && loc.contains("Set-Cookie"))
            c.setExtractionPattern("(?i)Set-Cookie:\\s*" + flexibleEsc + "=([^;\\r\\n]+)");
        else if (loc != null && loc.startsWith("Response Header:"))
            c.setExtractionPattern("(?im)^" + escapeRegex(paramName) + ":\\s*([^\\r\\n]+)");
        else if (loc != null && loc.contains("hidden input"))
            // (?is) = case-insensitive + DOTALL mode to handle newlines and case variations
            c.setExtractionPattern("(?is)<input[^>]*?name=[\"']" + flexibleEsc + "[\"'][^>]*?value=[\"']([^\"']+)[\"']");
        else if (loc != null && loc.contains("JSON")) {
            if (c.getSampleValue() != null && c.getSampleValue().matches("-?\\d+")) {
                c.setExtractionPattern("(?i)\"" + flexibleEsc + "\"\\s*:\\s*\"?([^\",}\\]\\s]+)\"?");
            } else {
                c.setExtractionPattern("(?i)\"" + flexibleEsc + "\"\\s*:\\s*\"([^\"]+)\"");
            }
        } else if (loc != null && loc.contains("URL path"))
            c.setExtractionPattern("(?i);" + flexibleEsc + "=([^;/?#\"'<>\\s]+)");
        else
            c.setExtractionPattern("(?i)" + flexibleEsc + "=([^&;\"'<>\\s]+)");
    }

    static String escapeRegex(String s) { return s.replaceAll("([\\\\\\[\\](){}.*+?^$|])", "\\\\$1"); }
    static String toVarName(String s) { return s.replaceAll("[^A-Za-z0-9]+", "_").replaceAll("^_+|_+$", "").toLowerCase(Locale.ROOT); }

    public static class Collector extends AbstractTestElement implements SampleListener {
        private static volatile List<SampleResult> shared;
        public static void prepare() { 
            // Clear any existing results to prevent duplicates across multiple runs
            if (shared != null) {
                shared.clear();
            }
            shared = Collections.synchronizedList(new ArrayList<>()); 
        }
        public static List<SampleResult> getResults() { return shared != null ? new ArrayList<>(shared) : Collections.emptyList(); }
        @Override public void sampleOccurred(SampleEvent e) {
            if (shared != null) {
                SampleResult r = e.getResult();
                if (r != null && r.getParent() == null) shared.add(r);
            }
        }
        @Override public void sampleStarted(SampleEvent e) {}
        @Override public void sampleStopped(SampleEvent e) {}
    }

}
