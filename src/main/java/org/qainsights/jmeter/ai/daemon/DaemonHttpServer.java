package org.qainsights.jmeter.ai.daemon;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.agent.jmeter.PlanEditProposal;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunSummary;
import org.qainsights.jmeter.ai.agent.tool.ToolConfirmationGate;
import org.qainsights.jmeter.ai.agent.tool.UserQuestionGate;
import org.qainsights.jmeter.ai.load.WorkloadCalculator;
import org.qainsights.jmeter.ai.load.WorkloadParser;
import org.qainsights.jmeter.ai.load.WorkloadPlan;
import org.qainsights.jmeter.ai.mcpserver.McpHttpServer;
import org.qainsights.jmeter.ai.mcpserver.McpServerProtocol;
import org.qainsights.jmeter.ai.service.attach.Attachment;
import org.qainsights.jmeter.ai.service.attach.FileContentPreparer;
import org.qainsights.jmeter.ai.service.prompts.PromptLibrary;
import org.qainsights.jmeter.ai.service.session.ConversationStore;
import org.qainsights.jmeter.ai.telemetry.TelemetryClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Loopback-only HTTP + SSE + Streamable MCP server powering IDE extensions
 * (VS Code Agent View, future IntelliJ / desktop clients). Every route requires
 * {@code Authorization: Bearer <token>} and rejects non-local {@code Origin} headers.
 */
public final class DaemonHttpServer implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(DaemonHttpServer.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final byte[] IPV4_LOOPBACK = {127, 0, 0, 1};
    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]", "::1");
    private static final int MAX_BODY_BYTES = 16 * 1024 * 1024;
    private static final Pattern SESSION_ACTION_PATH = Pattern.compile("^/api/v1/sessions/([^/]+)/action$");
    private static final Pattern SESSION_EXPORT_PATH = Pattern.compile("^/api/v1/sessions/([^/]+)/export$");
    private static final Pattern SESSION_ID_PATH = Pattern.compile("^/api/v1/sessions/([^/]+)$");
    private static final Pattern REVIEW_DECIDE_PATH = Pattern.compile("^/api/v1/review/([^/]+)/decide$");
    private static final Pattern REVIEW_UNDO_PATH = Pattern.compile("^/api/v1/review/([^/]+)/undo$");
    private static final Pattern QUESTION_ANSWER_PATH = Pattern.compile("^/api/v1/question/([^/]+)/answer$");
    private static final Pattern CONFIRM_DECIDE_PATH = Pattern.compile("^/api/v1/confirm/([^/]+)/decide$");
    private static final Pattern ATTACHMENT_ID_PATH = Pattern.compile("^/api/v1/attachments/([^/]+)$");
    private static final Pattern CONNECTOR_ID_PATH = Pattern.compile("^/api/v1/connectors/([^/]+)$");
    private static final Pattern PROMPT_NAME_PATH = Pattern.compile("^/api/v1/prompts/(.+)$");

    private final HttpServer server;
    private final ExecutorService executor;
    private final byte[] expectedToken;
    private final HeadlessPlanSession planSession;
    private final DaemonProviderManager providers;
    private final DaemonPreferencesAndConnectors prefsAndConnectors;
    private final DaemonEventBus eventBus;
    private final DaemonAgentRunner agentRunner;
    private final DaemonRecordingManager recordingManager;
    private final McpServerProtocol mcpProtocol;
    private final Runnable shutdownHook;
    private final String version;

    public DaemonHttpServer(int port, String token, Path userPropertiesPath, ConversationStore store,
                            Runnable shutdownHook) throws IOException {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("token must not be blank");
        }
        this.expectedToken = token.getBytes(StandardCharsets.UTF_8);
        this.version = TelemetryClient.pluginVersion();
        this.planSession = new HeadlessPlanSession();
        this.providers = new DaemonProviderManager(userPropertiesPath);
        this.prefsAndConnectors = new DaemonPreferencesAndConnectors(userPropertiesPath);
        this.eventBus = new DaemonEventBus();
        this.agentRunner = new DaemonAgentRunner(planSession, providers, eventBus, store);
        this.agentRunner.setConnectorStoreSupplier(prefsAndConnectors::connectorStore);
        this.recordingManager = new DaemonRecordingManager(planSession, providers, eventBus);
        this.planSession.setOnPlanChanged(() -> {
            eventBus.emit("plan_changed", currentSnapshot());
        });
        ToolConfirmationGate mcpGate = (tool, args) ->
                !org.qainsights.jmeter.ai.agent.AgentReviewMode.configured().confirmsDestructive()
                        || agentRunner.confirmMcpTool(tool, args);
        this.mcpProtocol = new McpServerProtocol(
                planSession.createToolRegistry(null, null, null),
                JMeterAgent.destructiveTools(),
                mcpGate,
                version);
        this.shutdownHook = shutdownHook == null ? () -> { } : shutdownHook;

        this.server = HttpServer.create(
                new InetSocketAddress(InetAddress.getByAddress("localhost", IPV4_LOOPBACK), port), 0);
        this.executor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "fw-daemon-http");
            t.setDaemon(true);
            return t;
        });
        this.server.createContext("/", this::dispatch);
        this.server.setExecutor(this.executor);
    }

    public void start() {
        server.start();
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public String url() {
        return "http://127.0.0.1:" + port();
    }

    public String mcpUrl() {
        return url() + McpHttpServer.PATH;
    }

    public String version() {
        return version;
    }

    public HeadlessPlanSession planSession() {
        return planSession;
    }

    public DaemonAgentRunner agentRunner() {
        return agentRunner;
    }

    private void dispatch(HttpExchange exchange) throws IOException {
        boolean isSse = false;
        try {
            String origin = exchange.getRequestHeaders().getFirst("Origin");
            if (origin != null && !isLocalOrigin(origin)) {
                sendText(exchange, 403, "Forbidden origin");
                return;
            }
            if (!authorized(exchange.getRequestHeaders().getFirst("Authorization"))) {
                exchange.getResponseHeaders().set("WWW-Authenticate", "Bearer realm=\"feather-wand\"");
                sendText(exchange, 401, "Missing or invalid bearer token");
                return;
            }
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();

            if (McpHttpServer.PATH.equals(path)) {
                handleMcp(exchange, method);
                return;
            }
            if ("GET".equals(method) && "/api/v1/events".equals(path)) {
                isSse = true;
                eventBus.subscribe(exchange);
                return;
            }
            routeApi(exchange, method, path);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            sendError(exchange, 400, "Malformed JSON: " + e.getOriginalMessage());
        } catch (IllegalArgumentException e) {
            sendError(exchange, 400, e.getMessage());
        } catch (IllegalStateException e) {
            sendError(exchange, 409, e.getMessage());
        } catch (Exception e) {
            log.warn("Daemon HTTP error on {} {}", exchange.getRequestMethod(), exchange.getRequestURI(), e);
            try {
                sendError(exchange, 500, e.getMessage() == null ? "Internal error" : e.getMessage());
            } catch (IOException | RuntimeException ignored) {
                // response already committed
            }
        } finally {
            if (!isSse) {
                exchange.close();
            }
        }
    }

    private void handleMcp(HttpExchange exchange, String method) throws IOException {
        if (!"POST".equals(method)) {
            exchange.getResponseHeaders().set("Allow", "POST");
            sendText(exchange, 405, "Method not allowed");
            return;
        }
        String mcpVersion = exchange.getRequestHeaders().getFirst("MCP-Protocol-Version");
        if (mcpVersion != null && !McpServerProtocol.SUPPORTED_VERSIONS.contains(mcpVersion.trim())) {
            sendText(exchange, 400, "Unsupported MCP-Protocol-Version: " + mcpVersion);
            return;
        }
        JsonNode message;
        try {
            message = readJson(exchange);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            sendJson(exchange, 400, mcpProtocol.parseError());
            return;
        }
        if (message == null || message.isMissingNode()) {
            sendJson(exchange, 400, mcpProtocol.parseError());
            return;
        }
        JsonNode reply = mcpProtocol.handle(message);
        if (reply == null) {
            exchange.sendResponseHeaders(202, -1);
            return;
        }
        sendJson(exchange, 200, reply);
    }

    private ObjectNode currentSnapshot() {
        PlanEditProposal active = agentRunner.activePreviewProposal();
        return planSession.snapshotJson(active == null ? null : active.preview());
    }

    private void routeApi(HttpExchange exchange, String method, String path) throws Exception {
        if ("GET".equals(method) && "/api/v1/health".equals(path)) {
            ObjectNode out = JSON.createObjectNode();
            out.put("ok", true);
            out.put("version", version);
            out.put("busy", agentRunner.isBusy());
            out.put("running", planSession.isRunning());
            out.put("mcpUrl", mcpUrl());
            out.put("planPath", planSession.planFilePath());
            sendJson(exchange, 200, out);
            return;
        }
        if ("GET".equals(method) && "/api/v1/plan".equals(path)) {
            ObjectNode out = currentSnapshot();
            if ("true".equalsIgnoreCase(queryParam(exchange, "includeXml"))) {
                out.put("xml", planSession.serializeJmx());
            }
            sendJson(exchange, 200, out);
            return;
        }
        if ("POST".equals(method) && "/api/v1/plan/new".equals(path)) {
            recordingManager.requireIdleForPlanSwitch();
            planSession.newPlan();
            sendJson(exchange, 200, planSession.snapshotJson(null));
            return;
        }
        if ("POST".equals(method) && "/api/v1/plan/open".equals(path)) {
            recordingManager.requireIdleForPlanSwitch();
            JsonNode body = readJson(exchange);
            String filePath = body.path("path").asText("");
            if (filePath.isBlank()) {
                throw new IllegalArgumentException("path is required");
            }
            planSession.loadFromFile(Path.of(filePath));
            sendJson(exchange, 200, planSession.snapshotJson(null));
            return;
        }
        if ("POST".equals(method) && "/api/v1/plan/reload".equals(path)) {
            recordingManager.requireIdleForPlanSwitch();
            JsonNode body = readJson(exchange);
            String xml = body.path("xml").asText("");
            String associated = body.path("path").asText("");
            boolean dirty = body.path("dirty").asBoolean(true);
            if (!xml.isBlank()) {
                planSession.loadFromXml(xml, associated.isBlank() ? planSession.planFile() : Path.of(associated), dirty);
            } else if (planSession.planFile() != null) {
                planSession.loadFromFile(planSession.planFile());
            } else {
                throw new IllegalArgumentException("xml or open plan path is required");
            }
            sendJson(exchange, 200, planSession.snapshotJson(null));
            return;
        }
        if ("POST".equals(method) && "/api/v1/plan/xml/repair".equals(path)) {
            JsonNode body = readJson(exchange);
            ObjectNode out = JSON.createObjectNode();
            out.put("text", agentRunner.repairJmx(
                    body.path("model").asText(""),
                    body.path("text").asText(""),
                    body.path("problem").asText("")));
            sendJson(exchange, 200, out);
            return;
        }
        if ("POST".equals(method) && "/api/v1/plan/save".equals(path)) {
            JsonNode body = readJson(exchange);
            String target = body.path("path").asText("");
            planSession.saveToFile(target.isBlank() ? null : Path.of(target));
            ObjectNode out = planSession.snapshotJson(null);
            out.put("xml", planSession.serializeJmx());
            sendJson(exchange, 200, out);
            return;
        }
        if ("GET".equals(method) && "/api/v1/plan/element".equals(path)) {
            String elementId = queryParam(exchange, "id");
            if (elementId == null || elementId.isBlank()) {
                throw new IllegalArgumentException("id query parameter is required");
            }
            ObjectNode details = planSession.elementDetailsJson(elementId);
            if (details == null) {
                sendError(exchange, 404, "Element not found: " + elementId);
                return;
            }
            sendJson(exchange, 200, details);
            return;
        }
        if ("GET".equals(method) && "/api/v1/plan/search".equals(path)) {
            String query = queryParam(exchange, "q");
            sendJson(exchange, 200, planSession.searchJson(query == null ? "" : query));
            return;
        }
        if ("POST".equals(method) && "/api/v1/plan/element/enabled".equals(path)) {
            JsonNode body = readJson(exchange);
            String elementId = body.path("id").asText("");
            if (!body.path("enabled").isBoolean()) {
                throw new IllegalArgumentException("enabled must be true or false");
            }
            if (!planSession.setElementEnabled(elementId, body.path("enabled").asBoolean())) {
                sendError(exchange, 404, "Element not found: " + elementId);
                return;
            }
            sendJson(exchange, 200, currentSnapshot());
            return;
        }
        if ("POST".equals(method) && "/api/v1/plan/element/script".equals(path)) {
            JsonNode body = readJson(exchange);
            String elementId = body.path("id").asText("");
            String script = body.path("script").asText("");
            if (!planSession.setScript(elementId, script)) {
                sendError(exchange, 404, "JSR223 element not found: " + elementId);
                return;
            }
            ObjectNode out = planSession.snapshotJson(null);
            out.put("updated", true);
            sendJson(exchange, 200, out);
            return;
        }
        if ("POST".equals(method) && "/api/v1/plan/smoke".equals(path)) {
            JsonNode body = readJson(exchange);
            int threads = body.path("threads").asInt(1);
            int loops = body.path("loops").asInt(1);
            long timeoutSeconds = body.path("timeoutSeconds").asLong(60);
            TestRunSummary summary = planSession.runSmokeTest(threads, loops, timeoutSeconds);
            ObjectNode out = JSON.createObjectNode();
            out.put("totalSamples", summary.getTotalSamples());
            out.put("passed", summary.getSuccessCount());
            out.put("failed", summary.getFailureCount());
            out.put("timedOut", summary.isTimedOut());
            out.put("elapsedMs", summary.getElapsedMillis());
            if (summary.smokeRun() != null) {
                ObjectNode snap = PlanSnapshotSerializer.serializeSmokeRun(summary.smokeRun());
                out.set("smokeRun", snap);
                eventBus.emit("smoke_run", snap);
            }
            sendJson(exchange, 200, out);
            return;
        }
        if ("POST".equals(method) && "/api/v1/plan/stop".equals(path)) {
            JsonNode body = readJson(exchange);
            boolean force = body.path("force").asBoolean(true);
            boolean stopped = planSession.stopActiveRun(force);
            ObjectNode out = JSON.createObjectNode();
            out.put("stopped", stopped);
            sendJson(exchange, 200, out);
            return;
        }
        if ("GET".equals(method) && "/api/v1/plan/preflight".equals(path)) {
            sendJson(exchange, 200, planSession.runPreflight());
            return;
        }
        if ("GET".equals(method) && "/api/v1/record/status".equals(path)) {
            sendJson(exchange, 200, recordingManager.statusJson());
            return;
        }
        if ("POST".equals(method) && "/api/v1/record/start".equals(path)) {
            JsonNode body = readJson(exchange);
            String recMode = body.path("mode").asText("manual");
            String baseUri = body.path("baseUri").asText("");
            if ("ai".equalsIgnoreCase(recMode)) {
                String prompt = body.path("prompt").asText("");
                String modelId = body.path("model").asText("");
                String browser = body.path("browser").asText("chromium");
                sendJson(exchange, 200, recordingManager.startAi(baseUri, prompt, modelId, browser));
            } else {
                int recPort = body.path("port").asInt(0);
                boolean restrictToBaseHost = body.path("restrictToBaseHost").asBoolean(false);
                List<String> includes = new ArrayList<>();
                if (body.has("includePatterns") && body.get("includePatterns").isArray()) {
                    for (JsonNode item : body.get("includePatterns")) {
                        if (item.isTextual() && !item.asText().isBlank()) {
                            includes.add(item.asText().trim());
                        }
                    }
                }
                sendJson(exchange, 200, recordingManager.startManual(baseUri, recPort, includes, restrictToBaseHost));
            }
            return;
        }
        if ("POST".equals(method) && "/api/v1/record/step".equals(path)) {
            JsonNode body = readJson(exchange);
            sendJson(exchange, 200, recordingManager.beginStep(body.path("name").asText("")));
            return;
        }
        if ("POST".equals(method) && "/api/v1/record/stop".equals(path)) {
            sendJson(exchange, 200, recordingManager.stop());
            return;
        }
        if ("GET".equals(method) && "/api/v1/models".equals(path)) {
            boolean refresh = "true".equalsIgnoreCase(queryParam(exchange, "refresh"));
            sendJson(exchange, 200, providers.listModelsJson(refresh));
            return;
        }
        if ("POST".equals(method) && "/api/v1/models/pin".equals(path)) {
            JsonNode body = readJson(exchange);
            boolean pinned = providers.togglePin(body.path("id").asText(""));
            ObjectNode out = JSON.createObjectNode();
            out.put("pinned", pinned);
            sendJson(exchange, 200, out);
            return;
        }
        if ("POST".equals(method) && "/api/v1/reasoning".equals(path)) {
            JsonNode body = readJson(exchange);
            providers.updateReasoning(body.path("enabled").asBoolean(false), body.path("effort").asText("medium"));
            ObjectNode out = JSON.createObjectNode();
            out.put("enabled", providers.reasoningSettings().isThinkingEnabled());
            out.put("effort", providers.reasoningSettings().getEffort());
            sendJson(exchange, 200, out);
            return;
        }
        if ("GET".equals(method) && "/api/v1/providers".equals(path)) {
            sendJson(exchange, 200, providers.listProvidersJson());
            return;
        }
        if ("POST".equals(method) && "/api/v1/providers/test".equals(path)) {
            sendJson(exchange, 200, providers.testProvider(readJson(exchange)));
            return;
        }
        if ("POST".equals(method) && "/api/v1/providers/save".equals(path)) {
            sendJson(exchange, 200, providers.saveProvider(readJson(exchange)));
            return;
        }
        if ("GET".equals(method) && "/api/v1/sessions".equals(path)) {
            sendJson(exchange, 200, agentRunner.listSessionsJson());
            return;
        }
        if ("POST".equals(method) && "/api/v1/sessions/new".equals(path)) {
            agentRunner.newSession();
            ObjectNode out = JSON.createObjectNode();
            out.put("sessionId", agentRunner.currentSessionId());
            sendJson(exchange, 200, out);
            return;
        }
        Matcher actionMatch = SESSION_ACTION_PATH.matcher(path);
        if ("POST".equals(method) && actionMatch.matches()) {
            JsonNode body = readJson(exchange);
            String id = decode(actionMatch.group(1));
            boolean ok = agentRunner.sessionAction(id, body.path("action").asText(""), body.path("value").asText(""));
            ObjectNode out = JSON.createObjectNode();
            out.put("ok", ok);
            sendJson(exchange, ok ? 200 : 404, out);
            return;
        }
        Matcher exportMatch = SESSION_EXPORT_PATH.matcher(path);
        if ("GET".equals(method) && exportMatch.matches()) {
            String id = decode(exportMatch.group(1));
            String format = queryParam(exchange, "format");
            boolean isHtml = "html".equalsIgnoreCase(format);
            var opt = agentRunner.store().load(id);
            if (opt.isEmpty()) {
                sendError(exchange, 404, "Session not found: " + id);
                return;
            }
            var session = opt.get();
            String exported = isHtml
                    ? org.qainsights.jmeter.ai.service.session.ConversationExporter.toHtml(session)
                    : org.qainsights.jmeter.ai.service.session.ConversationExporter.toMarkdown(session);
            String safeName = (session.effectiveTitle() == null || session.effectiveTitle().isBlank()
                    ? "feather-wand-chat" : session.effectiveTitle())
                    .replaceAll("[^a-zA-Z0-9._-]+", "-")
                    .replaceAll("^-+|-+$", "");
            if (safeName.isBlank()) {
                safeName = "feather-wand-chat";
            }
            ObjectNode out = JSON.createObjectNode();
            out.put("id", session.id());
            out.put("format", isHtml ? "html" : "md");
            out.put("fileName", safeName + (isHtml ? ".html" : ".md"));
            out.put("content", exported);
            sendJson(exchange, 200, out);
            return;
        }
        Matcher sessionMatch = SESSION_ID_PATH.matcher(path);
        if ("GET".equals(method) && sessionMatch.matches()) {
            String id = decode(sessionMatch.group(1));
            ObjectNode loaded = agentRunner.loadSession(id);
            if (loaded == null) {
                sendError(exchange, 404, "Session not found: " + id);
                return;
            }
            sendJson(exchange, 200, loaded);
            return;
        }
        if ("POST".equals(method) && "/api/v1/attachments".equals(path)) {
            JsonNode body = readJson(exchange);
            boolean isImage = body.path("image").asBoolean(false);
            Attachment added;
            int size;
            if (isImage) {
                String fileName = body.path("fileName").asText("pasted-image.png");
                String mimeType = body.path("mimeType").asText("image/png");
                String base64 = body.path("base64").asText("");
                if (base64.isBlank()) {
                    throw new IllegalArgumentException("Image base64 payload is required.");
                }
                // Guard before decoding: 10 MB binary is ~13.4 MB base64
                final int maxImageBytes = 10 * 1024 * 1024;
                if (base64.length() > (maxImageBytes * 4L) / 3L + 16) {
                    throw new IllegalArgumentException("Image attachment exceeds maximum allowed size of 10 MB.");
                }
                byte[] imageBytes = java.util.Base64.getDecoder().decode(base64);
                if (imageBytes.length == 0 || imageBytes.length > maxImageBytes) {
                    throw new IllegalArgumentException("Image attachment must be between 1 byte and 10 MB.");
                }
                size = imageBytes.length;
                added = agentRunner.attachments().registerImage(fileName, mimeType, imageBytes);
            } else {
                String fileName = body.path("fileName").asText("attachment.txt");
                String content = body.path("content").asText("");
                String mode = body.path("mode").asText("smart");
                size = content.length();
                added = agentRunner.attachments().register(fileName, content, FileContentPreparer.Mode.parse(mode));
            }
            if (added == null) {
                throw new IllegalArgumentException("Could not register attachment (limit reached or unsupported content).");
            }
            ObjectNode out = JSON.createObjectNode();
            out.put("id", added.getId());
            out.put("fileName", added.getFileName());
            out.put("size", size);
            out.put("image", added.isImage());
            out.put("mode", added.isImage() ? "image" : added.getMode().name().toLowerCase(Locale.ROOT));
            sendJson(exchange, 200, out);
            return;
        }
        Matcher attachMatch = ATTACHMENT_ID_PATH.matcher(path);
        if ("DELETE".equals(method) && attachMatch.matches()) {
            agentRunner.attachments().remove(decode(attachMatch.group(1)));
            ObjectNode out = JSON.createObjectNode();
            out.put("removed", true);
            sendJson(exchange, 200, out);
            return;
        }
        if ("POST".equals(method) && "/api/v1/chat/send".equals(path)) {
            JsonNode body = readJson(exchange);
            List<String> attachmentIds = new ArrayList<>();
            body.path("attachmentIds").forEach(n -> attachmentIds.add(n.asText()));
            ObjectNode started = agentRunner.sendMessage(
                    body.path("message").asText(""),
                    body.path("model").asText(""),
                    body.path("mode").asText("agent"),
                    body.path("reviewMode").asText("review"),
                    attachmentIds);
            sendJson(exchange, 200, started);
            return;
        }
        if ("POST".equals(method) && "/api/v1/chat/stop".equals(path)) {
            agentRunner.stop();
            ObjectNode out = JSON.createObjectNode();
            out.put("stopped", true);
            sendJson(exchange, 200, out);
            return;
        }
        Matcher reviewDecide = REVIEW_DECIDE_PATH.matcher(path);
        if ("POST".equals(method) && reviewDecide.matches()) {
            JsonNode body = readJson(exchange);
            Set<String> selected = new LinkedHashSet<>();
            body.path("selectedIds").forEach(n -> selected.add(n.asText()));
            boolean ok = agentRunner.decideReview(
                    decode(reviewDecide.group(1)),
                    selected,
                    body.path("acceptForRun").asBoolean(false),
                    body.path("reject").asBoolean(false));
            ObjectNode out = JSON.createObjectNode();
            out.put("ok", ok);
            sendJson(exchange, ok ? 200 : 404, out);
            return;
        }
        Matcher reviewUndo = REVIEW_UNDO_PATH.matcher(path);
        if ("POST".equals(method) && reviewUndo.matches()) {
            boolean ok = agentRunner.undoReview(decode(reviewUndo.group(1)));
            ObjectNode out = JSON.createObjectNode();
            out.put("undone", ok);
            sendJson(exchange, ok ? 200 : 404, out);
            return;
        }
        Matcher questionAnswer = QUESTION_ANSWER_PATH.matcher(path);
        if ("POST".equals(method) && questionAnswer.matches()) {
            JsonNode body = readJson(exchange);
            boolean cancelled = body.path("cancelled").asBoolean(false);
            List<UserQuestionGate.Answer> answers = new ArrayList<>();
            body.path("answers").forEach(a -> {
                List<String> selected = new ArrayList<>();
                a.path("selected").forEach(s -> selected.add(s.asText()));
                boolean skipped = a.path("skipped").asBoolean(false);
                String text = a.path("text").asText("");
                answers.add(skipped ? UserQuestionGate.Answer.skip() : UserQuestionGate.Answer.of(selected, text));
            });
            boolean ok = agentRunner.answerQuestion(decode(questionAnswer.group(1)), answers, cancelled);
            ObjectNode out = JSON.createObjectNode();
            out.put("ok", ok);
            sendJson(exchange, ok ? 200 : 404, out);
            return;
        }
        Matcher confirmDecide = CONFIRM_DECIDE_PATH.matcher(path);
        if ("POST".equals(method) && confirmDecide.matches()) {
            JsonNode body = readJson(exchange);
            boolean ok = agentRunner.decideConfirmation(decode(confirmDecide.group(1)), body.path("allow").asBoolean(false));
            ObjectNode out = JSON.createObjectNode();
            out.put("ok", ok);
            sendJson(exchange, ok ? 200 : 404, out);
            return;
        }
        if ("GET".equals(method) && "/api/v1/quick-replies".equals(path)) {
            sendJson(exchange, 200, prefsAndConnectors.getQuickRepliesJson());
            return;
        }
        if ("POST".equals(method) && "/api/v1/quick-replies".equals(path)) {
            sendJson(exchange, 200, prefsAndConnectors.saveQuickReplies(readJson(exchange)));
            return;
        }
        if ("GET".equals(method) && "/api/v1/prompts".equals(path)) {
            sendJson(exchange, 200, prefsAndConnectors.listPromptsJson());
            return;
        }
        if ("POST".equals(method) && "/api/v1/prompts".equals(path)) {
            sendJson(exchange, 200, prefsAndConnectors.savePrompt(readJson(exchange)));
            return;
        }
        Matcher promptDelete = PROMPT_NAME_PATH.matcher(path);
        if ("DELETE".equals(method) && promptDelete.matches()) {
            sendJson(exchange, 200, prefsAndConnectors.deletePrompt(decode(promptDelete.group(1))));
            return;
        }
        if ("GET".equals(method) && "/api/v1/settings".equals(path)) {
            sendJson(exchange, 200, prefsAndConnectors.getSettingsJson());
            return;
        }
        if ("POST".equals(method) && "/api/v1/settings".equals(path)) {
            sendJson(exchange, 200, prefsAndConnectors.saveSettings(readJson(exchange)));
            return;
        }
        if ("GET".equals(method) && "/api/v1/connectors".equals(path)) {
            sendJson(exchange, 200, prefsAndConnectors.listConnectorsJson());
            return;
        }
        if ("POST".equals(method) && "/api/v1/connectors/test".equals(path)) {
            sendJson(exchange, 200, prefsAndConnectors.testConnector(readJson(exchange)));
            return;
        }
        if ("POST".equals(method) && "/api/v1/connectors/save".equals(path)) {
            sendJson(exchange, 200, prefsAndConnectors.saveConnector(readJson(exchange)));
            return;
        }
        Matcher connectorDelete = CONNECTOR_ID_PATH.matcher(path);
        if ("DELETE".equals(method) && connectorDelete.matches()) {
            sendJson(exchange, 200, prefsAndConnectors.removeConnector(decode(connectorDelete.group(1))));
            return;
        }
        if ("POST".equals(method) && "/api/v1/workload/calculate".equals(path)) {
            JsonNode body = readJson(exchange);
            String query = body.path("query").asText("");
            String planFileName = planSession.planFile() != null && planSession.planFile().getFileName() != null
                    ? planSession.planFile().getFileName().toString() : "plan.jmx";
            WorkloadPlan plan = calculateWorkload(query, planFileName);
            ObjectNode out = JSON.createObjectNode();
            out.put("threads", plan.threads());
            out.put("rampSeconds", plan.rampSeconds());
            out.put("holdSeconds", plan.holdSeconds());
            out.put("agents", plan.agents());
            out.put("command", plan.command());
            out.set("warnings", JSON.valueToTree(plan.warnings()));
            out.set("assumptions", JSON.valueToTree(plan.assumptions()));
            sendJson(exchange, 200, out);
            return;
        }
        if ("POST".equals(method) && "/api/v1/sla/apply".equals(path)) {
            JsonNode body = readJson(exchange);
            String summary = planSession.applySla(body.path("elementId").asText(null), body.path("sla").asText(""));
            ObjectNode out = JSON.createObjectNode();
            out.put("summary", summary);
            sendJson(exchange, 200, out);
            return;
        }
        if ("GET".equals(method) && "/api/v1/spend".equals(path)) {
            sendJson(exchange, 200, providers.getSpendJson());
            return;
        }
        if ("POST".equals(method) && "/api/v1/spend".equals(path)) {
            sendJson(exchange, 200, providers.saveSpendLimits(readJson(exchange)));
            return;
        }
        if ("POST".equals(method) && "/api/v1/plan/correlate/scan".equals(path)) {
            var scan = planSession.scanCorrelationCandidatesWithId();
            var candidates = scan.candidates();
            ObjectNode out = JSON.createObjectNode();
            out.put("scanId", scan.scanId());
            ArrayNode arr = out.putArray("candidates");
            for (int i = 0; i < candidates.size(); i++) {
                var c = candidates.get(i);
                ObjectNode item = arr.addObject();
                item.put("index", i);
                item.put("parameterName", c.getParameterName() == null ? "" : c.getParameterName());
                item.put("variableName", c.getVariableName() == null ? "" : c.getVariableName());
                item.put("sampleValue", c.getSampleValue() == null ? "" : c.getSampleValue());
                item.put("sourceSamplerName", c.getSourceSamplerName() == null ? "" : c.getSourceSamplerName());
                item.put("extractorType", c.getExtractorType() == null ? "regex" : c.getExtractorType());
                item.put("extractionPattern", c.getExtractionPattern() == null ? "" : c.getExtractionPattern());
                item.put("usageCount", c.getUsageCount());
                ArrayNode targets = item.putArray("targetSamplerNames");
                for (String t : c.getTargetSamplerNames()) {
                    targets.add(t);
                }
            }
            sendJson(exchange, 200, out);
            return;
        }
        if ("POST".equals(method) && "/api/v1/plan/correlate/apply".equals(path)) {
            JsonNode body = readJson(exchange);
            JsonNode indicesNode = body.path("indices");
            if (!indicesNode.isArray()) {
                throw new IllegalArgumentException("indices must be an array of integers");
            }
            List<Integer> indices = new ArrayList<>();
            for (JsonNode n : indicesNode) {
                if (!n.isIntegralNumber()) {
                    throw new IllegalArgumentException("Correlation index must be an integer: " + n);
                }
                indices.add(n.intValue());
            }
            String scanId = body.path("scanId").isTextual() ? body.path("scanId").asText() : null;
            int applied = planSession.applyCorrelationIndices(scanId, indices);
            ObjectNode out = JSON.createObjectNode();
            out.put("applied", applied);
            sendJson(exchange, 200, out);
            return;
        }
        if ("POST".equals(method) && "/api/v1/shutdown".equals(path)) {
            ObjectNode out = JSON.createObjectNode();
            out.put("shuttingDown", true);
            sendJson(exchange, 200, out);
            Thread t = new Thread(shutdownHook, "fw-daemon-shutdown");
            t.setDaemon(true);
            t.start();
            return;
        }
        sendError(exchange, 404, "Not found: " + method + " " + path);
    }

    static WorkloadPlan calculateWorkload(String query, String planFileName) {
        var spec = WorkloadParser.parse(query);
        org.qainsights.jmeter.ai.load.WorkloadInputs.TargetType targetType;
        double targetValue;
        Double rateCap = null;
        if (spec.users() != null) {
            targetType = org.qainsights.jmeter.ai.load.WorkloadInputs.TargetType.USERS;
            targetValue = spec.users();
            rateCap = spec.requestsPerSecond();
        } else if (spec.requestsPerSecond() != null) {
            targetType = org.qainsights.jmeter.ai.load.WorkloadInputs.TargetType.REQUEST_RATE;
            targetValue = spec.requestsPerSecond();
        } else if (spec.iterationsPerSecond() != null) {
            targetType = org.qainsights.jmeter.ai.load.WorkloadInputs.TargetType.ITERATION_RATE;
            targetValue = spec.iterationsPerSecond();
        } else if (spec.messagesPerSecond() != null) {
            targetType = org.qainsights.jmeter.ai.load.WorkloadInputs.TargetType.MESSAGE_RATE;
            targetValue = spec.messagesPerSecond();
        } else {
            targetType = org.qainsights.jmeter.ai.load.WorkloadInputs.TargetType.USERS;
            targetValue = 10.0;
        }
        String effectiveFile = (planFileName == null || planFileName.isBlank()) ? "plan.jmx" : planFileName;
        var inputs = new org.qainsights.jmeter.ai.load.WorkloadInputs(
                targetType, targetValue, rateCap, spec.responseMillis(), spec.thinkMillis(),
                spec.rampSeconds(), spec.holdSeconds(), spec.agents(), 1, "load", effectiveFile,
                1.0, null, List.of(), List.of(), List.of(), spec.generatorVcpus(), spec.generatorRamGb(),
                null, false, spec.shapeConfig());
        return WorkloadCalculator.calculate(inputs);
    }

    private static ObjectNode defaultQuickReplies() {
        ObjectNode out = JSON.createObjectNode();
        ArrayNode arr = out.putArray("replies");
        String[][] defaults = {
            {"check", "Yes", "Yes."},
            {"x", "No", "No."},
            {"chevrons-right", "Continue", "Continue from where you left off."},
            {"search", "More detail", "Explain that in more detail with a concrete example."},
            {"test-tube", "JMeter steps", "Walk me through this in JMeter, including which fields to set."},
            {"chart", "Analyze metrics", "Which metrics should I compare to isolate the bottleneck?"},
            {"timer", "Check load model", "How can I check whether the ramp-up, pacing and thread count match my target workload?"}
        };
        for (String[] row : defaults) {
            ObjectNode item = arr.addObject();
            item.put("icon", row[0]);
            item.put("label", row[1]);
            item.put("message", row[2]);
        }
        return out;
    }

    private JsonNode readJson(HttpExchange exchange) throws IOException {
        try (InputStream in = exchange.getRequestBody()) {
            byte[] bytes = in.readNBytes(MAX_BODY_BYTES + 1);
            if (bytes.length > MAX_BODY_BYTES) {
                throw new IllegalArgumentException("Request body too large");
            }
            if (bytes.length == 0) {
                return JSON.createObjectNode();
            }
            return JSON.readTree(bytes);
        }
    }

    private boolean authorized(String header) {
        if (header == null) {
            return false;
        }
        String value = header.trim();
        int space = value.indexOf(' ');
        if (space < 0 || !value.substring(0, space).equalsIgnoreCase("Bearer")) {
            return false;
        }
        return MessageDigest.isEqual(expectedToken, value.substring(space + 1).trim().getBytes(StandardCharsets.UTF_8));
    }

    static boolean isLocalOrigin(String origin) {
        try {
            URI uri = URI.create(origin.trim());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            return (scheme.equals("http") || scheme.equals("https")) && LOCAL_HOSTS.contains(host);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String queryParam(HttpExchange exchange, String key) {
        String raw = exchange.getRequestURI().getRawQuery();
        if (raw == null || raw.isBlank()) {
            return null;
        }
        Map<String, String> params = new HashMap<>();
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                params.put(decode(pair.substring(0, eq)), decode(pair.substring(eq + 1)));
            }
        }
        return params.get(key);
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }

    private void sendJson(HttpExchange exchange, int status, JsonNode body) throws IOException {
        send(exchange, status, "application/json; charset=utf-8", JSON.writeValueAsBytes(body));
    }

    private void sendError(HttpExchange exchange, int status, String message) throws IOException {
        ObjectNode node = JSON.createObjectNode();
        node.put("error", message == null ? "Error" : message);
        sendJson(exchange, status, node);
    }

    private static void sendText(HttpExchange exchange, int status, String body) throws IOException {
        send(exchange, status, "text/plain; charset=utf-8", body.getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange exchange, int status, String contentType, byte[] bytes) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @Override
    public void close() {
        recordingManager.close();
        agentRunner.close();
        eventBus.close();
        server.stop(0);
        executor.shutdownNow();
    }
}
