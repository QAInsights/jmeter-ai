package org.qainsights.jmeter.ai.daemon;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.qainsights.jmeter.ai.agent.AgentReviewMode;
import org.qainsights.jmeter.ai.agent.AgentRunListeners;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.agent.jmeter.InteractivePlanReview;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeId;
import org.qainsights.jmeter.ai.agent.jmeter.PlanEditProposal;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunSummary;
import org.qainsights.jmeter.ai.agent.loop.AgentLoop;
import org.qainsights.jmeter.ai.agent.loop.AssistantTurn;
import org.qainsights.jmeter.ai.agent.loop.ToolOutcome;
import org.qainsights.jmeter.ai.agent.tool.ToolConfirmationGate;
import org.qainsights.jmeter.ai.agent.tool.UserQuestionGate;
import org.qainsights.jmeter.ai.gui.PlanOutline;
import org.qainsights.jmeter.ai.service.AiService;
import org.qainsights.jmeter.ai.service.StarterAiService;
import org.qainsights.jmeter.ai.service.attach.Attachment;
import org.qainsights.jmeter.ai.service.attach.AttachmentRegistry;
import org.qainsights.jmeter.ai.service.attach.FileContentPreparer;
import org.qainsights.jmeter.ai.service.attach.ImageAttachmentCodec;
import org.qainsights.jmeter.ai.service.prompts.NextStep;
import org.qainsights.jmeter.ai.service.session.ConversationSession;
import org.qainsights.jmeter.ai.service.session.ConversationStore;
import org.qainsights.jmeter.ai.service.session.ConversationTracker;
import org.qainsights.jmeter.ai.service.session.SessionSummary;
import org.qainsights.jmeter.ai.service.usage.UsageStats;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs Chat and Agent Mode turns headlessly, streaming events through
 * {@link DaemonEventBus} and bridging interactive Plan Review, Question Cards,
 * and destructive-action confirmations over HTTP calls from the IDE client.
 */
public final class DaemonAgentRunner implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(DaemonAgentRunner.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final HeadlessPlanSession planSession;
    private final DaemonProviderManager providers;
    private final DaemonEventBus events;
    private final ConversationStore store;
    private final ConversationTracker tracker;
    private final AttachmentRegistry attachments = new AttachmentRegistry();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "fw-daemon-agent-runner");
        t.setDaemon(true);
        return t;
    });

    private final AtomicBoolean busy = new AtomicBoolean(false);
    private final AtomicBoolean stopRequested = new AtomicBoolean(false);
    private final AtomicReference<Runnable> activeCancel = new AtomicReference<>();
    private final AtomicReference<CompletableFuture<Void>> activeTurn = new AtomicReference<>();

    private final Map<String, CompletableFuture<InteractivePlanReview.Decision>> pendingReviews =
            new ConcurrentHashMap<>();
    private final Map<String, PlanEditProposal> committedProposals =
            Collections.synchronizedMap(new LinkedHashMap<>(32, 0.75f, false) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, PlanEditProposal> eldest) {
                    return size() > 20;
                }
            });
    private final Map<String, CompletableFuture<List<UserQuestionGate.Answer>>> pendingQuestions =
            new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<Boolean>> pendingConfirmations = new ConcurrentHashMap<>();
    private volatile PlanEditProposal activePreviewProposal;
    private volatile java.util.function.Supplier<org.qainsights.jmeter.ai.connect.ConnectorStore> connectorStoreSupplier;

    public DaemonAgentRunner(HeadlessPlanSession planSession,
                             DaemonProviderManager providers,
                             DaemonEventBus events,
                             ConversationStore store) {
        this.planSession = planSession;
        this.providers = providers;
        this.events = events;
        this.store = store;
        this.tracker = new ConversationTracker(store, planSession::planContext);
    }

    public void setConnectorStoreSupplier(
            java.util.function.Supplier<org.qainsights.jmeter.ai.connect.ConnectorStore> supplier) {
        this.connectorStoreSupplier = supplier;
    }

    public PlanEditProposal activePreviewProposal() {
        return activePreviewProposal;
    }

    public boolean isBusy() {
        return busy.get();
    }

    public ConversationStore store() {
        return store;
    }

    public AttachmentRegistry attachments() {
        return attachments;
    }

    public String currentSessionId() {
        return tracker.sessionId();
    }

    public ObjectNode sendMessage(String message, String modelId, String mode, String reviewModeStr,
                                  List<String> attachmentIds) {
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("Message must not be blank.");
        }
        if (!busy.compareAndSet(false, true)) {
            throw new IllegalStateException("Another request is already running.");
        }
        stopRequested.set(false);
        String effectiveModel = (modelId == null || modelId.isBlank())
                ? StarterAiService.MODEL_ID : modelId.trim();
        String effectiveMode = "chat".equalsIgnoreCase(mode) ? "chat" : "agent";
        AgentReviewMode reviewMode = parseReviewMode(reviewModeStr);
        String turnId = UUID.randomUUID().toString();

        List<Attachment> pending = new ArrayList<>();
        if (attachmentIds != null && !attachmentIds.isEmpty()) {
            for (String id : attachmentIds) {
                Attachment found = attachments.find(id);
                if (found != null) {
                    pending.add(found);
                }
            }
            // Consume pending slots so the per-message quota resets while keeping byId entries for history.
            attachments.consumePending();
        }
        attachments.registerDispatched(pending);
        String storedPrompt = formatPromptWithAttachments(message, pending);
        String originSessionId = tracker.sessionId();
        tracker.addTurn("user", storedPrompt, effectiveModel, attachments.all());
        providers.recordRecent(effectiveModel);

        ObjectNode started = JSON.createObjectNode();
        started.put("turnId", turnId);
        started.put("sessionId", originSessionId);
        started.put("model", effectiveModel);
        started.put("mode", effectiveMode);
        events.emit("chat_started", started);

        CompletableFuture<Void> turnDone = new CompletableFuture<>();
        activeTurn.set(turnDone);
        executor.submit(() -> {
            try {
                executeTurn(turnId, originSessionId, message, storedPrompt, effectiveModel, effectiveMode, reviewMode);
            } finally {
                turnDone.complete(null);
                activeTurn.compareAndSet(turnDone, null);
            }
        });
        return started;
    }

    /** Asks the model to repair JMX text. Kept out of the conversation, so it adds no turn or history. */
    public String repairJmx(String modelId, String text, String problem) {
        String prompt = JmxRepair.prompt(text, problem);
        String model = modelId == null || modelId.isBlank() ? StarterAiService.MODEL_ID : modelId.trim();
        if (!busy.compareAndSet(false, true)) {
            throw new IllegalStateException("Another request is already running.");
        }
        try {
            AiService service = providers.resolveService(model);
            if (service == null) {
                throw new IllegalStateException("No AI provider is configured for " + model + ".");
            }
            // As in chat, the free model has its own quota and is exempt from the spend limit the router applies.
            String reply = StarterAiService.MODEL_ID.equals(model)
                    ? service.generateResponse(List.of(prompt))
                    : providers.router().getAiResponse(model, List.of(prompt));
            return JmxRepair.apply(text, reply);
        } finally {
            busy.set(false);
        }
    }

    public void stop() {
        stopRequested.set(true);
        Runnable cancel = activeCancel.get();
        if (cancel != null) {
            try {
                cancel.run();
            } catch (RuntimeException e) {
                log.debug("Cancel callback failed: {}", e.getMessage());
            }
        }
        planSession.stopActiveRun(true);
        pendingReviews.forEach((id, f) -> f.complete(new InteractivePlanReview.Decision(Set.of(), false)));
        pendingQuestions.forEach((id, f) -> f.complete(null));
        pendingConfirmations.forEach((id, f) -> f.complete(false));
    }

    public boolean decideReview(String proposalId, Set<String> selectedIds, boolean acceptForRun, boolean reject) {
        CompletableFuture<InteractivePlanReview.Decision> future = pendingReviews.remove(proposalId);
        if (future == null) {
            return false;
        }
        if (reject) {
            return future.complete(new InteractivePlanReview.Decision(Set.of(), false));
        }
        Set<NodeId> selected = new HashSet<>();
        if (selectedIds != null) {
            for (String id : selectedIds) {
                try {
                    selected.add(new NodeId(UUID.fromString(id)));
                } catch (IllegalArgumentException ignored) {
                    // ignore malformed id
                }
            }
        }
        return future.complete(new InteractivePlanReview.Decision(selected, acceptForRun));
    }

    public boolean undoReview(String proposalId) {
        PlanEditProposal proposal = committedProposals.remove(proposalId);
        if (proposal == null) {
            return false;
        }
        boolean undone = proposal.undo();
        if (undone) {
            planSession.markDirtyAndBump();
            events.emit("plan_changed", planSession.snapshotJson(null));
        }
        return undone;
    }

    public boolean answerQuestion(String questionId, List<UserQuestionGate.Answer> answers, boolean cancelled) {
        CompletableFuture<List<UserQuestionGate.Answer>> future = pendingQuestions.remove(questionId);
        if (future == null) {
            return false;
        }
        return future.complete(cancelled ? null : answers);
    }

    public boolean decideConfirmation(String confirmId, boolean allow) {
        CompletableFuture<Boolean> future = pendingConfirmations.remove(confirmId);
        if (future == null) {
            return false;
        }
        return future.complete(allow);
    }

    private void awaitActiveTurnStopped() {
        CompletableFuture<Void> current = activeTurn.get();
        if (current != null && !current.isDone()) {
            stop();
            try {
                current.get(5, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Exception ignored) {
                // proceed after timeout or interruption
            }
        }
    }

    public boolean confirmMcpTool(String toolName, Map<String, Object> arguments) {
        if (events.subscriberCount() == 0) {
            return false;
        }
        return new DaemonConfirmationGate(null).confirm(toolName, arguments);
    }

    public synchronized void newSession() {
        awaitActiveTurnStopped();
        tracker.rotate(StarterAiService.MODEL_ID, attachments.all());
        attachments.clear();
        providers.usageStats().reset();
    }

    public synchronized ObjectNode loadSession(String id) {
        awaitActiveTurnStopped();
        return store.load(id).map(session -> {
            tracker.adopt(session);
            attachments.clear();
            for (ConversationSession.AttachmentSnapshot snap : session.attachments()) {
                if (snap.image()) {
                    attachments.restoreImage(snap.id(), snap.fileName(), snap.mimeType(), snap.content());
                } else {
                    attachments.restore(snap.id(), snap.fileName(), snap.content(),
                            FileContentPreparer.Mode.parse(snap.mode()));
                }
            }
            return serializeSession(session);
        }).orElse(null);
    }

    public ObjectNode listSessionsJson() {
        ObjectNode out = JSON.createObjectNode();
        out.put("activeSessionId", tracker.sessionId());
        ArrayNode active = out.putArray("sessions");
        for (SessionSummary s : store.listSummaries()) {
            active.add(serializeSummary(s));
        }
        ArrayNode trash = out.putArray("trash");
        for (SessionSummary s : store.listTrash()) {
            trash.add(serializeSummary(s));
        }
        return out;
    }

    public synchronized boolean sessionAction(String id, String action, String value) {
        return switch (action == null ? "" : action) {
            case "pin" -> {
                boolean ok = store.setPinned(id, true);
                if (ok) {
                    tracker.syncPinnedIfActive(id, true);
                }
                yield ok;
            }
            case "unpin" -> {
                boolean ok = store.setPinned(id, false);
                if (ok) {
                    tracker.syncPinnedIfActive(id, false);
                }
                yield ok;
            }
            case "archive" -> {
                boolean ok = store.setArchived(id, true);
                if (ok) {
                    tracker.syncArchivedIfActive(id, true);
                }
                yield ok;
            }
            case "unarchive" -> {
                boolean ok = store.setArchived(id, false);
                if (ok) {
                    tracker.syncArchivedIfActive(id, false);
                }
                yield ok;
            }
            case "rename" -> {
                boolean ok = store.rename(id, value == null ? "" : value);
                if (ok) {
                    tracker.syncTitleIfActive(id, value == null ? "" : value);
                }
                yield ok;
            }
            case "delete" -> {
                boolean deletingActive = id != null && id.equals(tracker.sessionId());
                if (deletingActive) {
                    awaitActiveTurnStopped();
                }
                boolean ok = store.delete(id);
                if (ok && deletingActive) {
                    tracker.discardAndRotate();
                    attachments.clear();
                    providers.usageStats().reset();
                }
                yield ok;
            }
            case "restore" -> store.restoreFromTrash(id);
            case "deletePermanent" -> {
                boolean deletingActive = id != null && id.equals(tracker.sessionId());
                if (deletingActive) {
                    awaitActiveTurnStopped();
                }
                boolean ok = store.deletePermanently(id);
                if (ok && deletingActive) {
                    tracker.discardAndRotate();
                    attachments.clear();
                    providers.usageStats().reset();
                }
                yield ok;
            }
            default -> false;
        };
    }

    private void executeTurn(String turnId, String originSessionId, String rawMessage, String storedPrompt,
                             String model, String mode, AgentReviewMode reviewMode) {
        try {
            String trimmed = rawMessage.trim();
            if (trimmed.equalsIgnoreCase("@usage")) {
                completeTurn(turnId, originSessionId, model, formatUsage(), List.of(), true, null);
                return;
            }
            if (trimmed.toLowerCase(java.util.Locale.ROOT).startsWith("@sla ")) {
                String result = planSession.applySla(null, trimmed);
                completeTurn(turnId, originSessionId, model, result, List.of(), true, null);
                return;
            }
            if (trimmed.toLowerCase(java.util.Locale.ROOT).startsWith("@load ")) {
                String query = trimmed.substring(6).trim();
                String planFileName = planSession.planFile() != null && planSession.planFile().getFileName() != null
                        ? planSession.planFile().getFileName().toString() : "plan.jmx";
                var plan = DaemonHttpServer.calculateWorkload(query, planFileName);
                completeTurn(turnId, originSessionId, model, formatWorkload(plan), List.of(), true, null);
                return;
            }

            if ("agent".equals(mode)) {
                if (StarterAiService.MODEL_ID.equals(model)) {
                    completeTurn(turnId, originSessionId, model,
                            "Feather Wand Free supports Chat mode (25 free messages/month). "
                                    + "Switch to **Chat** or connect a provider (Anthropic, OpenAI, Gemini, "
                                    + "OpenRouter, DeepSeek, Grok, Meta Muse, Codex, Claude Code, or OpenCode) "
                                    + "for Agent Mode.",
                            List.of(), true, null);
                    return;
                }
                runAgentTurn(turnId, originSessionId, rawMessage, storedPrompt, model, reviewMode);
            } else {
                runChatTurn(turnId, originSessionId, model);
            }
        } catch (Exception e) {
            log.warn("Daemon turn failed", e);
            completeTurn(turnId, originSessionId, model,
                    "Error: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()),
                    List.of(), false, e.getMessage());
        } finally {
            activeCancel.set(null);
            activePreviewProposal = null;
            busy.set(false);
        }
    }

    private void runChatTurn(String turnId, String originSessionId, String model) {
        if (!StarterAiService.MODEL_ID.equals(model)
                && !org.qainsights.jmeter.ai.service.usage.SpendGuard.getInstance().permit()) {
            completeTurn(turnId, originSessionId, model,
                    "Not sent: " + AgentLoop.SPEND_LIMIT_NOTICE,
                    List.of(), false, AgentLoop.SPEND_LIMIT_NOTICE);
            return;
        }
        AiService service = providers.resolveService(model);
        if (service == null) {
            completeTurn(turnId, originSessionId, model,
                    "No AI provider is configured for `" + model + "`. Open **Connect a provider…** to set one up.",
                    List.of(), false, "Provider not configured");
            return;
        }
        boolean includeImages = ImageAttachmentCodec.supportsImageInput(model);
        List<String> history = tracker.historyCopy().stream()
                .map(msg -> attachments.resolveInlineMarkers(msg, includeImages))
                .toList();
        if (Boolean.parseBoolean(AiConfig.getProperty("jmeter.ai.chat.plan_outline", "true"))) {
            String outline = planSession.planOutline();
            history = PlanOutline.attach(history, outline);
        }
        history = NextStep.withInstructions(history);

        StringBuilder fullReply = new StringBuilder();
        StringBuilder reasoning = new StringBuilder();
        NextStep.StreamFilter streamFilter = new NextStep.StreamFilter();
        CompletableFuture<Void> done = new CompletableFuture<>();
        try {
            Runnable cancel = service.generateStreamResponse(
                    history,
                    stripPrefix(model),
                    token -> {
                        if (stopRequested.get()) {
                            return;
                        }
                        fullReply.append(token);
                        String visible = streamFilter.accept(token);
                        if (!visible.isEmpty()) {
                            emitToken(turnId, visible);
                        }
                    },
                    thought -> {
                        if (stopRequested.get()) {
                            return;
                        }
                        reasoning.append(thought);
                        ObjectNode r = JSON.createObjectNode();
                        r.put("turnId", turnId);
                        r.put("text", thought);
                        events.emit("chat_reasoning", r);
                    },
                    () -> done.complete(null),
                    done::completeExceptionally);
            Runnable wrappedCancel = () -> {
                try {
                    if (cancel != null) {
                        cancel.run();
                    }
                } finally {
                    done.complete(null);
                }
            };
            activeCancel.set(wrappedCancel);
            if (stopRequested.get()) {
                wrappedCancel.run();
            }
            done.join();
        } catch (UnsupportedOperationException nonStreaming) {
            String response = providers.router().getAiResponse(model, history);
            fullReply.append(response == null ? "" : response);
            String capturedReasoning = service.consumeLastReasoning();
            if (capturedReasoning != null && !capturedReasoning.isBlank()) {
                ObjectNode r = JSON.createObjectNode();
                r.put("turnId", turnId);
                r.put("text", capturedReasoning);
                events.emit("chat_reasoning", r);
            }
        } catch (RuntimeException ex) {
            String msg = ex.getCause() != null ? ex.getCause().getMessage() : ex.getMessage();
            completeTurn(turnId, originSessionId, model, fullReply.length() > 0 ? fullReply.toString() : "Error: " + msg,
                    List.of(), false, msg);
            return;
        }
        NextStep.Reply parsed = NextStep.parse(fullReply.toString());
        completeTurn(turnId, originSessionId, model, parsed.text() == null ? "" : parsed.text(),
                parsed.suggestions(), !stopRequested.get(), null);
    }

    private void runAgentTurn(String turnId, String originSessionId, String rawMessage, String storedPrompt,
                              String model, AgentReviewMode reviewMode) throws Exception {
        if (!org.qainsights.jmeter.ai.service.usage.SpendGuard.getInstance().permit()) {
            completeTurn(turnId, originSessionId, model,
                    "Not sent: " + AgentLoop.SPEND_LIMIT_NOTICE,
                    List.of(), false, AgentLoop.SPEND_LIMIT_NOTICE);
            return;
        }
        AiService service = providers.resolveService(model);
        if (service == null) {
            completeTurn(turnId, originSessionId, model,
                    "No AI provider is configured for `" + model + "`. Open **Connect a provider…** to set one up.",
                    List.of(), false, "Provider not configured");
            return;
        }
        ToolConfirmationGate gate = reviewMode.confirmsDestructive() ? new DaemonConfirmationGate(turnId) : null;
        JMeterAgent agent = JMeterAgent.forService(service, gate, sinks -> {
            org.qainsights.jmeter.ai.agent.tool.ToolRegistry registry = planSession.createToolRegistry(
                    sinks.triageNotice(), sinks.testResults(), attachments::findApiSource);
            registerConnectorTools(registry, turnId, reviewMode);
            return registry;
        });
        if (agent == null) {
            completeTurn(turnId, originSessionId, model,
                    "Agent mode is not supported for `" + model + "`. Switch to Chat or pick a tool-capable provider.",
                    List.of(), false, "Agent unsupported");
            return;
        }

        List<String> prior = tracker.providerHistory(true).stream()
                .map(msg -> attachments.resolveInlineMarkers(msg, ImageAttachmentCodec.supportsImageInput(model)))
                .toList();
        InteractivePlanReview review = new InteractivePlanReview(
                reviewMode,
                new DaemonPlanReviewer(turnId),
                planSession::captureProposal,
                result -> {
                    activePreviewProposal = null;
                    events.emit("plan_changed", planSession.snapshotJson(null));
                });

        AgentRunListeners listeners = new AgentRunListeners(
                progress -> {
                    ObjectNode p = JSON.createObjectNode();
                    p.put("turnId", turnId);
                    p.put("text", progress);
                    events.emit("tool_progress", p);
                },
                call -> {
                    ObjectNode t = JSON.createObjectNode();
                    t.put("turnId", turnId);
                    t.put("id", call.getId());
                    t.put("name", call.getName());
                    t.set("arguments", JSON.valueToTree(call.getArguments() == null ? Map.of() : call.getArguments()));
                    events.emit("tool_started", t);
                },
                thought -> {
                    ObjectNode r = JSON.createObjectNode();
                    r.put("turnId", turnId);
                    r.put("text", thought);
                    events.emit("chat_reasoning", r);
                },
                notice -> {
                    ObjectNode n = JSON.createObjectNode();
                    n.put("turnId", turnId);
                    n.put("route", notice.decision().route().displayName());
                    n.put("confidence", notice.decision().confidence());
                    n.put("outcome", notice.decision().outcome().name());
                    n.put("focusedTools", notice.toolNames().size());
                    n.put("totalTools", notice.totalToolCount());
                    events.emit("routing_notice", n);
                },
                triage -> {
                    ObjectNode n = JSON.createObjectNode();
                    n.put("turnId", turnId);
                    n.put("summary", triage.toString());
                    events.emit("triage_notice", n);
                },
                (TestRunSummary summary) -> {
                    if (summary != null && summary.smokeRun() != null) {
                        ObjectNode snap = PlanSnapshotSerializer.serializeSmokeRun(summary.smokeRun());
                        snap.put("turnId", turnId);
                        events.emit("smoke_run", snap);
                    }
                },
                (AssistantTurn.ToolCall call, ToolOutcome outcome) -> {
                    ObjectNode t = JSON.createObjectNode();
                    t.put("turnId", turnId);
                    t.put("id", call.getId());
                    t.put("name", call.getName());
                    t.put("isError", outcome.isError());
                    t.put("content", outcome.getContent());
                    events.emit("tool_completed", t);
                },
                planSession.runController(),
                review,
                null,
                new DaemonQuestionGate(turnId),
                attachments::findApiSource);

        String resolvedPrompt = attachments.resolveInlineMarkers(storedPrompt,
                ImageAttachmentCodec.supportsImageInput(model));
        AgentLoop.AgentResult result;
        try (AutoCloseable ignored = org.qainsights.jmeter.ai.service.usage.SpendLedger.pricingRunAs(model)) {
            result = agent.run(resolvedPrompt, rawMessage, prior, listeners, stopRequested::get);
        }
        String finalText = result.getFinalText() == null ? "" : result.getFinalText();
        NextStep.Reply parsed = NextStep.parse(finalText);
        completeTurn(turnId, originSessionId, model, parsed.text() == null ? "" : parsed.text(),
                parsed.suggestions(), result.isCompleted(),
                result.isCompleted() ? null : finalText);
    }

    private void registerConnectorTools(org.qainsights.jmeter.ai.agent.tool.ToolRegistry registry,
                                        String turnId, AgentReviewMode reviewMode) {
        var supplier = this.connectorStoreSupplier;
        if (supplier == null) {
            return;
        }
        try {
            org.qainsights.jmeter.ai.connect.ConnectorStore cStore = supplier.get();
            org.qainsights.jmeter.ai.connect.ConnectorApproval approval = (connector, toolName, args) -> {
                if (!reviewMode.confirmsDestructive()) {
                    return org.qainsights.jmeter.ai.connect.ConnectorApproval.Decision.ALLOW_ONCE;
                }
                boolean allowed = new DaemonConfirmationGate(turnId)
                        .confirm(connector.name() + ": " + toolName, args);
                return allowed
                        ? org.qainsights.jmeter.ai.connect.ConnectorApproval.Decision.ALLOW_ONCE
                        : org.qainsights.jmeter.ai.connect.ConnectorApproval.Decision.DENY;
            };
            List<org.qainsights.jmeter.ai.agent.tool.Tool> connectorTools =
                    org.qainsights.jmeter.ai.connect.ConnectorManager.get().agentTools(
                            cStore, approval, notice -> {
                                ObjectNode p = JSON.createObjectNode();
                                p.put("turnId", turnId);
                                p.put("text", notice);
                                events.emit("tool_progress", p);
                            });
            if (!connectorTools.isEmpty()) {
                for (org.qainsights.jmeter.ai.agent.tool.Tool tool : connectorTools) {
                    registry.register(tool);
                }
                registry.register(new org.qainsights.jmeter.ai.connect.RunWindowTool());
            }
        } catch (RuntimeException e) {
            log.warn("Could not load connector tools for Agent run: {}", e.getMessage());
        }
    }

    private void emitToken(String turnId, String token) {
        ObjectNode node = JSON.createObjectNode();
        node.put("turnId", turnId);
        node.put("text", token);
        events.emit("chat_token", node);
    }

    private void completeTurn(String turnId, String originSessionId, String model, String text, List<String> suggestions,
                              boolean completed, String error) {
        if (text != null && !text.isBlank()
                && originSessionId != null && originSessionId.equals(tracker.sessionId())) {
            tracker.addTurn("assistant", text, model, attachments.all(), completed);
        }
        ObjectNode out = JSON.createObjectNode();
        out.put("turnId", turnId);
        out.put("sessionId", originSessionId == null ? tracker.sessionId() : originSessionId);
        out.put("model", model);
        out.put("text", text == null ? "" : text);
        out.put("completed", completed);
        if (error != null && !error.isBlank()) {
            out.put("error", error);
        }
        ArrayNode next = out.putArray("suggestions");
        for (String suggestion : suggestions) {
            next.add(suggestion);
        }
        out.set("usage", usageJson());
        events.emit("chat_completed", out);
    }

    private ObjectNode usageJson() {
        UsageStats.Snapshot snap = providers.usageStats().snapshot();
        ObjectNode u = JSON.createObjectNode();
        u.put("inputTokens", snap.totalInput());
        u.put("outputTokens", snap.totalOutput());
        u.put("lastInputTokens", snap.lastInputTokens());
        u.put("costUsd", snap.costUsd());
        u.put("costKnown", snap.costKnown());
        u.put("calls", snap.calls());
        return u;
    }

    private String formatUsage() {
        UsageStats.Snapshot snap = providers.usageStats().snapshot();
        String cost = snap.costKnown() ? String.format("$%.4f", snap.costUsd()) : "unavailable";
        return String.format("**Session usage**\n- Calls: %d\n- Input tokens: %d\n- Output tokens: %d\n- Estimated cost: %s",
                snap.calls(), snap.totalInput(), snap.totalOutput(), cost);
    }

    private static String formatWorkload(org.qainsights.jmeter.ai.load.WorkloadPlan plan) {
        StringBuilder sb = new StringBuilder();
        sb.append("**Workload calculation**\n");
        sb.append("- Threads: ").append(plan.threads()).append('\n');
        sb.append("- Ramp-up: ").append(plan.rampSeconds()).append(" s\n");
        sb.append("- Hold: ").append(plan.holdSeconds()).append(" s\n");
        sb.append("- Load generators: ").append(plan.agents()).append('\n');
        if (plan.command() != null && !plan.command().isBlank()) {
            sb.append("\n```bash\n").append(plan.command()).append("\n```\n");
        }
        if (plan.warnings() != null && !plan.warnings().isEmpty()) {
            sb.append("\n**Warnings**\n");
            for (String warning : plan.warnings()) {
                sb.append("- ").append(warning).append('\n');
            }
        }
        if (plan.assumptions() != null && !plan.assumptions().isEmpty()) {
            sb.append("\n**Assumptions**\n");
            for (String assumption : plan.assumptions()) {
                sb.append("- ").append(assumption).append('\n');
            }
        }
        return sb.toString().trim();
    }

    private final class DaemonPlanReviewer implements InteractivePlanReview.Reviewer {
        private final String turnId;
        private String lastProposalId;
        private PlanEditProposal activeProposal;

        DaemonPlanReviewer(String turnId) {
            this.turnId = turnId;
        }

        @Override
        public InteractivePlanReview.Decision decide(PlanEditProposal proposal, PlanChangeSet changes,
                                                     BooleanSupplier stopped) {
            String proposalId = UUID.randomUUID().toString();
            lastProposalId = proposalId;
            activeProposal = proposal;
            activePreviewProposal = proposal;
            CompletableFuture<InteractivePlanReview.Decision> future = new CompletableFuture<>();
            pendingReviews.put(proposalId, future);

            ObjectNode payload = PlanSnapshotSerializer.serializeChangeSet(proposalId, changes);
            payload.put("turnId", turnId);
            events.emit("review_requested", payload);
            events.emit("plan_changed", planSession.snapshotJson(proposal.preview()));

            try {
                if (stopped.getAsBoolean()) {
                    activePreviewProposal = null;
                    return new InteractivePlanReview.Decision(Set.of(), false);
                }
                InteractivePlanReview.Decision decision = future.join();
                if (decision == null || (decision.selected().isEmpty() && !stopped.getAsBoolean())) {
                    activePreviewProposal = null;
                    activeProposal = null;
                    ObjectNode declined = JSON.createObjectNode();
                    declined.put("turnId", turnId);
                    declined.put("proposalId", proposalId);
                    declined.put("status", "DECLINED");
                    declined.put("appliedCount", 0);
                    declined.put("canUndo", false);
                    events.emit("review_completed", declined);
                    events.emit("plan_changed", planSession.snapshotJson(null));
                }
                return decision == null ? new InteractivePlanReview.Decision(Set.of(), false) : decision;
            } finally {
                pendingReviews.remove(proposalId);
            }
        }

        @Override
        public void completed(PlanEditProposal.CommitResult result) {
            activePreviewProposal = null;
            boolean canUndo = result.status() == PlanEditProposal.Status.APPLIED && !result.applied().isEmpty();
            if (canUndo && lastProposalId != null && activeProposal != null) {
                committedProposals.put(lastProposalId, activeProposal);
            } else if (lastProposalId != null) {
                committedProposals.remove(lastProposalId);
            }
            activeProposal = null;
            ObjectNode payload = JSON.createObjectNode();
            payload.put("turnId", turnId);
            payload.put("proposalId", lastProposalId == null ? "" : lastProposalId);
            payload.put("status", result.status().name());
            payload.put("appliedCount", result.applied().size());
            payload.put("canUndo", canUndo);
            events.emit("review_completed", payload);
            events.emit("plan_changed", planSession.snapshotJson(null));
        }
    }

    private final class DaemonQuestionGate implements UserQuestionGate {
        private final String turnId;

        DaemonQuestionGate(String turnId) {
            this.turnId = turnId;
        }

        @Override
        public List<Answer> ask(List<Question> questions) {
            String questionId = UUID.randomUUID().toString();
            CompletableFuture<List<Answer>> future = new CompletableFuture<>();
            pendingQuestions.put(questionId, future);
            try {
                if (stopRequested.get()) {
                    return null;
                }
                ObjectNode payload = JSON.createObjectNode();
                payload.put("turnId", turnId);
                payload.put("questionId", questionId);
                ArrayNode arr = payload.putArray("questions");
                for (Question q : questions) {
                    ObjectNode qNode = arr.addObject();
                    qNode.put("question", q.question());
                    qNode.put("allowMultiple", q.allowMultiple());
                    qNode.put("allowFreeText", q.allowFreeText());
                    ArrayNode opts = qNode.putArray("options");
                    for (String opt : q.options()) {
                        opts.add(opt);
                    }
                }
                events.emit("question_requested", payload);
                return future.join();
            } finally {
                pendingQuestions.remove(questionId);
            }
        }
    }

    private final class DaemonConfirmationGate implements ToolConfirmationGate {
        private final String turnId;

        DaemonConfirmationGate(String turnId) {
            this.turnId = turnId;
        }

        @Override
        public boolean confirm(String toolName, Map<String, Object> arguments) {
            String confirmId = UUID.randomUUID().toString();
            CompletableFuture<Boolean> future = new CompletableFuture<>();
            pendingConfirmations.put(confirmId, future);
            try {
                if (turnId != null && stopRequested.get()) {
                    return false;
                }
                ObjectNode payload = JSON.createObjectNode();
                if (turnId != null) {
                    payload.put("turnId", turnId);
                }
                payload.put("confirmId", confirmId);
                payload.put("toolName", toolName);
                payload.set("arguments", JSON.valueToTree(arguments == null ? Map.of() : arguments));
                events.emit("confirm_requested", payload);
                return Boolean.TRUE.equals(future.join());
            } finally {
                pendingConfirmations.remove(confirmId);
            }
        }
    }

    private static ObjectNode serializeSummary(SessionSummary s) {
        ObjectNode node = JSON.createObjectNode();
        node.put("id", s.id());
        node.put("title", s.title());
        node.put("pinned", s.pinned());
        node.put("archived", s.archived());
        node.put("updatedAt", s.updatedAt());
        node.put("deletedAt", s.deletedAt());
        node.put("model", s.model());
        node.put("turnCount", s.turnCount());
        node.put("testPlanKey", s.testPlanKey());
        node.put("testPlanName", s.testPlanName());
        return node;
    }

    private static ObjectNode serializeSession(ConversationSession session) {
        ObjectNode node = JSON.createObjectNode();
        node.put("id", session.id());
        node.put("title", session.effectiveTitle());
        node.put("model", session.model());
        node.put("pinned", session.pinned());
        node.put("archived", session.archived());
        node.put("testPlanKey", session.testPlanKey());
        node.put("testPlanName", session.testPlanName());
        ArrayNode turns = node.putArray("turns");
        for (ConversationSession.Turn turn : session.displayTurns()) {
            ObjectNode t = turns.addObject();
            t.put("role", turn.role());
            t.put("text", turn.text());
            t.put("timestamp", turn.timestamp());
            if (turn.completed() != null) {
                t.put("completed", turn.completed());
            }
        }
        return node;
    }

    private static String formatPromptWithAttachments(String message, List<Attachment> list) {
        if (list == null || list.isEmpty()) {
            return message;
        }
        StringBuilder sb = new StringBuilder();
        for (Attachment a : list) {
            sb.append("[file:").append(a.getId()).append("] ");
        }
        return sb.append(message).toString();
    }

    private static AgentReviewMode parseReviewMode(String raw) {
        if (raw == null || raw.isBlank()) {
            return AgentReviewMode.configured();
        }
        return switch (raw.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "full-auto", "full_auto" -> AgentReviewMode.FULL_AUTO;
            case "auto-edits", "auto_edits" -> AgentReviewMode.AUTO_EDITS;
            default -> AgentReviewMode.REVIEW;
        };
    }

    private static String stripPrefix(String model) {
        int colon = model == null ? -1 : model.indexOf(':');
        return colon >= 0 && colon + 1 < model.length() ? model.substring(colon + 1) : model;
    }

    @Override
    public void close() {
        stop();
        executor.shutdownNow();
    }
}
