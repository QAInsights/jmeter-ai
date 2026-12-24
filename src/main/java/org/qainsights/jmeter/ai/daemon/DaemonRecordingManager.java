package org.qainsights.jmeter.ai.daemon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.util.JMeterUtils;
import org.qainsights.jmeter.ai.agent.AgentChatModelFactory;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.record.JMeterProxyRecorder;
import org.qainsights.jmeter.ai.record.PlaywrightMcpSession;
import org.qainsights.jmeter.ai.record.RecordedPlanFinalizer;
import org.qainsights.jmeter.ai.record.RecordingArtifactStore;
import org.qainsights.jmeter.ai.record.RecordingException;
import org.qainsights.jmeter.ai.record.RecordingFilters;
import org.qainsights.jmeter.ai.record.RecordingScaffold;
import org.qainsights.jmeter.ai.record.RecordingSession;
import org.qainsights.jmeter.ai.record.RecordingSessionController;
import org.qainsights.jmeter.ai.record.RecordingSessionState;
import org.qainsights.jmeter.ai.record.RecordingWorkflowService;
import org.qainsights.jmeter.ai.record.SessionConfig;
import org.qainsights.jmeter.ai.service.AiService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Manages headless recording sessions for the Feather Wand daemon, supporting both:
 * <ul>
 *   <li><b>Manual proxy mode:</b> starts JMeter's native {@link JMeterProxyRecorder} on a local
 *       port so users can record directly from any browser or HTTP client, add business step
 *       markers live, and promote recorded samplers into the active test plan on stop.</li>
 *   <li><b>AI browser mode:</b> delegates to {@link RecordingWorkflowService} +
 *       {@link PlaywrightMcpSession} so the selected LLM drives a real browser through the proxy
 *       and streams progress over SSE.</li>
 * </ul>
 */
public final class DaemonRecordingManager implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(DaemonRecordingManager.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_PROGRESS_LINES = 80;

    private final HeadlessPlanSession planSession;
    private final DaemonProviderManager providers;
    private final DaemonEventBus eventBus;
    private final RecordingArtifactStore artifactStore;
    private final ScheduledExecutorService poller;

    private final Object lock = new Object();
    private boolean active;
    private String mode = "";
    private String state = "IDLE";
    private int port;
    private String baseUri = "";
    private String jtlPath = "";
    private int sampleCount;
    private String error;
    private final List<String> progressLines = new CopyOnWriteArrayList<>();

    // Manual mode state
    private RecordingScaffold manualScaffold;
    private JMeterProxyRecorder manualRecorder;
    private RecordingSession manualSession;
    private ScheduledFuture<?> pollTask;
    private int lastPolledSamples = -1;

    // AI mode state
    private Thread aiThread;
    private List<String> lastStepNames = Collections.emptyList();

    public DaemonRecordingManager(HeadlessPlanSession planSession,
                                  DaemonProviderManager providers,
                                  DaemonEventBus eventBus) {
        this.planSession = planSession;
        this.providers = providers;
        this.eventBus = eventBus;
        this.artifactStore = new RecordingArtifactStore();
        this.poller = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "fw-record-poller");
            t.setDaemon(true);
            return t;
        });
    }

    /**
     * Rejects plan replacement (new/open/reload) while a recording is active so recorded
     * traffic is never silently written into an orphaned tree model.
     */
    public void requireIdleForPlanSwitch() {
        synchronized (lock) {
            if (active) {
                throw new IllegalStateException(
                        "Stop the active recording (" + mode + ") before switching or reloading the test plan.");
            }
        }
    }

    /**
     * Starts a manual HTTP(S) proxy recording session.
     */
    public ObjectNode startManual(String baseUri, int requestedPort, List<String> includePatterns,
                                  boolean restrictToBaseHost) {
        synchronized (lock) {
            if (active) {
                throw new IllegalStateException("A recording session is already active (" + mode + ")");
            }
            JMeterProxyRecorder.checkPrerequisites();

            String effectiveBaseUri = (baseUri == null || baseUri.isBlank())
                    ? "http://localhost"
                    : baseUri.trim();
            int bindPort = requestedPort > 0 ? requestedPort : JMeterProxyRecorder.findFreePort();

            Path sessionDir = createSessionDir();
            Path jtl = sessionDir.resolve("recording.jtl");

            List<String> effectiveIncludes = resolveIncludes(effectiveBaseUri, includePatterns, restrictToBaseHost);
            JMeterTreeModel treeModel = planSession.model();

            RecordingScaffold scaffold = planSession.withWriteLock(
                    () -> RecordingScaffold.createIn(treeModel, effectiveBaseUri));
            JMeterProxyRecorder recorder = new JMeterProxyRecorder(treeModel);
            try {
                recorder.start(scaffold.recordingControllerNode(), jtl, bindPort, effectiveIncludes);
            } catch (RuntimeException e) {
                planSession.withWriteLock(() -> {
                    RecordingScaffold.removeFrom(treeModel, scaffold);
                    return null;
                });
                throw e;
            }
            RecordingSession session = new RecordingSession(scaffold, recorder, 400L, 5_000L);

            this.active = true;
            this.mode = "manual";
            this.state = "RECORDING";
            this.port = bindPort;
            this.baseUri = effectiveBaseUri;
            this.jtlPath = jtl.toAbsolutePath().toString();
            this.sampleCount = 0;
            this.lastPolledSamples = 0;
            this.error = null;
            this.lastStepNames = Collections.emptyList();
            this.progressLines.clear();
            this.manualScaffold = scaffold;
            this.manualRecorder = recorder;
            this.manualSession = session;

            appendProgress("Manual proxy listening on 127.0.0.1:" + bindPort
                    + (effectiveIncludes.isEmpty() ? " (all hosts)" : " (filtered)"));
            planSession.markDirtyAndBump();
            startManualPoller();
            ObjectNode snapshot = statusJsonLocked();
            eventBus.emit("record_state", snapshot);
            return snapshot;
        }
    }

    /**
     * Starts an AI-guided browser recording session via {@link RecordingWorkflowService}.
     */
    public ObjectNode startAi(String baseUri, String prompt, String modelId, String browser) {
        synchronized (lock) {
            if (active) {
                throw new IllegalStateException("A recording session is already active (" + mode + ")");
            }
            if (baseUri == null || baseUri.isBlank()) {
                throw new IllegalArgumentException("baseUri is required for AI browser recording");
            }
            if (prompt == null || prompt.isBlank()) {
                throw new IllegalArgumentException("prompt is required for AI browser recording");
            }
            JMeterProxyRecorder.checkPrerequisites();

            String effectiveModel = (modelId == null || modelId.isBlank())
                    ? providers.listModelsJson(false).path("defaultModel").asText("")
                    : modelId.trim();
            AiService aiService = providers.resolveService(effectiveModel);
            AgentChatModelFactory chatFactory = JMeterAgent.chatModelFactoryFor(aiService);
            if (chatFactory == null) {
                throw new RecordingException(
                        "AI browser recording requires a tool-calling model (OpenAI, Anthropic, Gemini, etc.).");
            }

            Path sessionDir = createSessionDir();
            Path jtl = sessionDir.resolve("recording.jtl");
            SessionConfig config = new SessionConfig(
                    prompt.trim(),
                    baseUri.trim(),
                    (browser == null || browser.isBlank()) ? "chromium" : browser.trim());

            this.active = true;
            this.mode = "ai";
            this.state = "STARTING";
            this.port = 0;
            this.baseUri = config.baseUri();
            this.jtlPath = jtl.toAbsolutePath().toString();
            this.sampleCount = 0;
            this.error = null;
            this.lastStepNames = Collections.emptyList();
            this.progressLines.clear();
            appendProgress("Starting AI browser recording for " + config.baseUri() + "...");

            RecordingSessionController controller = new RecordingSessionController();
            controller.startSession(config, sessionDir.toAbsolutePath().toString());
            controller.addListener(snap -> {
                synchronized (lock) {
                    if (active && "ai".equals(mode)) {
                        this.state = snap.state().name();
                        eventBus.emit("record_state", statusJsonLocked());
                    }
                }
            });

            Thread worker = new Thread(() -> runAiRecording(config, sessionDir, chatFactory, controller),
                    "fw-ai-record");
            worker.setDaemon(true);
            this.aiThread = worker;

            ObjectNode snapshot = statusJsonLocked();
            eventBus.emit("record_state", snapshot);
            worker.start();
            return snapshot;
        }
    }

    /**
     * Opens a new named business step (Transaction Controller) during manual recording.
     */
    public ObjectNode beginStep(String stepName) {
        synchronized (lock) {
            if (!active || !"manual".equals(mode) || manualSession == null || manualScaffold == null) {
                throw new IllegalStateException("Manual recording is not active");
            }
            planSession.withWriteLock(() -> {
                manualSession.beginStep(stepName);
                return null;
            });
            // Report actual captured tree samplers rather than listener notifications (which include filtered requests)
            int captured = RecordedPlanFinalizer.countSamplers(manualScaffold.threadGroupNode());
            this.sampleCount = captured;
            this.lastPolledSamples = captured;
            this.lastStepNames = manualSession.stepNames();
            appendProgress("Started business step: " + stepName.trim());
            planSession.markDirtyAndBump();
            ObjectNode snapshot = statusJsonLocked();
            eventBus.emit("record_state", snapshot);
            return snapshot;
        }
    }

    /**
     * Stops the active recording (manual or AI), finalizes recorded steps into the active plan,
     * and returns the final status. Safe to call when idle.
     */
    public ObjectNode stop() {
        Thread threadToInterrupt = null;
        synchronized (lock) {
            if (!active) {
                return statusJsonLocked();
            }
            if ("manual".equals(mode)) {
                stopManualPollerLocked();
                int captured = 0;
                try {
                    if (manualSession != null) {
                        this.lastStepNames = manualSession.stepNames();
                    }
                    java.util.Map<org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase, long[]> timestamps =
                            Collections.emptyMap();
                    if (manualRecorder != null) {
                        manualRecorder.drainPendingInsertions(1_500L);
                        manualRecorder.stop();
                        timestamps = manualRecorder.samplerTimestamps();
                    }
                    if (manualScaffold != null) {
                        final java.util.Map<org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase, long[]> finalTs = timestamps;
                        final RecordingScaffold scaffoldRef = manualScaffold;
                        captured = planSession.withWriteLock(() -> {
                            JMeterTreeModel treeModel = planSession.model();
                            RecordedPlanFinalizer.orderSamplersChronologically(
                                    treeModel, scaffoldRef.recordingControllerNode(), finalTs);
                            int promoted = RecordedPlanFinalizer.promoteRecordedSteps(treeModel, scaffoldRef);
                            int count = RecordedPlanFinalizer.countSamplers(scaffoldRef.threadGroupNode());
                            if (count == 0 && promoted == 0) {
                                RecordingScaffold.removeFrom(treeModel, scaffoldRef);
                            }
                            return count;
                        });
                    }
                } catch (RuntimeException e) {
                    log.warn("Error while finalizing manual recording", e);
                    this.error = e.getMessage();
                    if (manualScaffold != null) {
                        final RecordingScaffold scaffoldRef = manualScaffold;
                        planSession.withWriteLock(() -> {
                            RecordingScaffold.removeFrom(planSession.model(), scaffoldRef);
                            return null;
                        });
                    }
                } finally {
                    this.manualRecorder = null;
                    this.manualScaffold = null;
                    this.manualSession = null;
                    this.sampleCount = captured;
                    this.active = false;
                    this.state = "DONE";
                    appendProgress("Recording stopped. Captured " + captured + " sampler(s).");
                }
                planSession.markDirtyAndBump();
                ObjectNode snapshot = statusJsonLocked();
                eventBus.emit("record_state", snapshot);
                return snapshot;
            } else {
                threadToInterrupt = this.aiThread;
                this.state = "STOPPING";
                appendProgress("Stopping AI browser recording...");
                ObjectNode snapshot = statusJsonLocked();
                eventBus.emit("record_state", snapshot);
            }
        }
        if (threadToInterrupt != null) {
            threadToInterrupt.interrupt();
        }
        return statusJson();
    }

    public ObjectNode statusJson() {
        synchronized (lock) {
            return statusJsonLocked();
        }
    }

    @Override
    public void close() {
        try {
            stop();
        } catch (RuntimeException e) {
            log.debug("Ignoring recording stop error during shutdown", e);
        }
        poller.shutdownNow();
    }

    private void runAiRecording(SessionConfig config, Path sessionDir,
                                AgentChatModelFactory chatFactory,
                                RecordingSessionController controller) {
        try {
            RecordingWorkflowService service = new RecordingWorkflowService(
                    planSession.model(),
                    chatFactory,
                    PlaywrightMcpSession.factory(),
                    controller);
            RecordingWorkflowService.RecordingOutcome outcome = service.record(
                    config,
                    sessionDir,
                    line -> {
                        synchronized (lock) {
                            appendProgress(line);
                            ObjectNode progress = JSON.createObjectNode();
                            progress.put("text", line);
                            progress.put("state", this.state);
                            progress.put("sampleCount", this.sampleCount);
                            eventBus.emit("record_progress", progress);
                        }
                    });
            synchronized (lock) {
                this.sampleCount = outcome.sampleCount();
                this.lastStepNames = outcome.stepNames();
                this.active = false;
                this.aiThread = null;
                this.state = outcome.completed() ? "DONE" : "STOPPED";
                appendProgress("AI recording finished: " + outcome.sampleCount() + " sampler(s).");
                planSession.markDirtyAndBump();
                eventBus.emit("record_state", statusJsonLocked());
            }
        } catch (RuntimeException e) {
            log.warn("AI browser recording failed", e);
            synchronized (lock) {
                this.error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                this.active = false;
                this.aiThread = null;
                this.state = "FAILED";
                appendProgress("Recording failed: " + this.error);
                planSession.markDirtyAndBump();
                eventBus.emit("record_state", statusJsonLocked());
            }
        } finally {
            controller.resetToOff();
        }
    }

    private void startManualPoller() {
        stopManualPollerLocked();
        this.pollTask = poller.scheduleAtFixedRate(() -> {
            synchronized (lock) {
                if (!active || !"manual".equals(mode) || manualScaffold == null) {
                    return;
                }
                int captured = RecordedPlanFinalizer.countSamplers(manualScaffold.threadGroupNode());
                if (captured != lastPolledSamples) {
                    lastPolledSamples = captured;
                    sampleCount = captured;
                    planSession.markDirtyAndBump();
                    eventBus.emit("record_state", statusJsonLocked());
                }
            }
        }, 1, 1, TimeUnit.SECONDS);
    }

    private void stopManualPollerLocked() {
        if (pollTask != null) {
            pollTask.cancel(false);
            pollTask = null;
        }
    }

    private Path createSessionDir() {
        try {
            return artifactStore.getSessionDirectory("rec-" + UUID.randomUUID().toString().substring(0, 8));
        } catch (IOException e) {
            throw new RecordingException("Failed to create recording artifact directory: " + e.getMessage(), e);
        }
    }

    private static List<String> resolveIncludes(String baseUri, List<String> explicitIncludes,
                                                boolean restrictToBaseHost) {
        List<String> out = new ArrayList<>();
        if (explicitIncludes != null) {
            for (String p : explicitIncludes) {
                if (p != null && !p.isBlank()) {
                    out.add(p.trim());
                }
            }
        }
        if (out.isEmpty() && restrictToBaseHost) {
            String host = RecordingFilters.hostOf(baseUri);
            if (host != null) {
                out.add(RecordingFilters.includeForHost(host));
            }
        }
        return out;
    }

    private void appendProgress(String line) {
        if (line == null || line.isBlank()) {
            return;
        }
        progressLines.add(line);
        while (progressLines.size() > MAX_PROGRESS_LINES) {
            progressLines.remove(0);
        }
    }

    private ObjectNode statusJsonLocked() {
        ObjectNode out = JSON.createObjectNode();
        out.put("active", active);
        out.put("mode", mode);
        out.put("state", state);
        out.put("port", port);
        out.put("baseUri", baseUri);
        out.put("certPath", resolveCertPath());
        out.put("jtlPath", jtlPath);
        out.put("sampleCount", sampleCount);
        if (error != null) {
            out.put("error", error);
        } else {
            out.putNull("error");
        }
        ArrayNode steps = out.putArray("stepNames");
        for (String step : lastStepNames) {
            steps.add(step);
        }
        ArrayNode prog = out.putArray("progress");
        for (String line : progressLines) {
            prog.add(line);
        }
        return out;
    }

    private static String resolveCertPath() {
        String home = JMeterUtils.getJMeterHome();
        if (home == null || home.isBlank()) {
            return "";
        }
        return Paths.get(home, "bin", "ApacheJMeterTemporaryRootCA.crt").toAbsolutePath().toString();
    }
}
