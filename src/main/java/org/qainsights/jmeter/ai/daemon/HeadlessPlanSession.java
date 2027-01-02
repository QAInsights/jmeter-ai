package org.qainsights.jmeter.ai.daemon;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Consumer;
import java.util.function.Function;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.jmeter.assertions.DurationAssertion;
import org.apache.jmeter.assertions.ResponseAssertion;
import org.apache.jmeter.exceptions.IllegalUserActionException;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.java.sampler.JavaSampler;
import org.apache.jmeter.save.SaveService;
import org.apache.jmeter.services.FileServer;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jmeter.threads.JMeterContextService;
import org.apache.jorphan.collections.HashTree;
import org.qainsights.jmeter.ai.agent.AgentTriageConfig;
import org.qainsights.jmeter.ai.agent.TriageNotice;
import org.qainsights.jmeter.ai.agent.correlation.CorrelationCandidateFinder;
import org.qainsights.jmeter.ai.agent.correlation.CorrelationExecutionException;
import org.qainsights.jmeter.ai.agent.jmeter.EdtExecutor;
import org.qainsights.jmeter.ai.agent.jmeter.ElementIdResolver;
import org.qainsights.jmeter.ai.agent.jmeter.ElementLoader;
import org.qainsights.jmeter.ai.agent.jmeter.ElementSaver;
import org.qainsights.jmeter.ai.agent.jmeter.HttpDefaultsSupport;
import org.qainsights.jmeter.ai.agent.jmeter.JMeterTreeMutator;
import org.qainsights.jmeter.ai.agent.jmeter.JavaSamplerClients;
import org.qainsights.jmeter.ai.agent.jmeter.PlanEditProposal;
import org.qainsights.jmeter.ai.agent.jmeter.PlanPreview;
import org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner;
import org.qainsights.jmeter.ai.agent.jmeter.TestResultsRunner;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunController;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunSummary;
import org.qainsights.jmeter.ai.agent.schema.SchemaGrounding;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.handlers.AddElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ApplyCorrelationHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.DeleteElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.DuplicateElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.FindCorrelationCandidatesHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.GetTestResultsHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ImportPlanContentHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ImportRequestsHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.MoveElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.OpenPlanHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ParameterizeValuesHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ReadToolHandlers;
import org.qainsights.jmeter.ai.agent.tool.handlers.RenameElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ReorderElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.RunTestHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.SavePlanHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.SetPropertyListHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.SetStructuredPropertyListHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.StopTestHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ToggleElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.UpdateElementPropertyHandler;
import org.qainsights.jmeter.ai.correlation.CorrelationCandidate;
import org.qainsights.jmeter.ai.correlation.CorrelationEngine;
import org.qainsights.jmeter.ai.correlation.CorrelationInjector;
import org.qainsights.jmeter.ai.gui.PlanOutline;
import org.qainsights.jmeter.ai.load.WorkloadCalculator;
import org.qainsights.jmeter.ai.load.WorkloadInputs;
import org.qainsights.jmeter.ai.load.WorkloadPlan;
import org.qainsights.jmeter.ai.load.WorkloadPreflight;
import org.qainsights.jmeter.ai.service.apiimport.ApiSource;
import org.qainsights.jmeter.ai.service.session.TestPlanContext;
import org.qainsights.jmeter.ai.sla.SlaParser;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot.Source;
import org.qainsights.jmeter.ai.utils.JMeterElementManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Headless owner of an active JMeter test plan. Never touches {@code GuiPackage}
 * or {@code SwingUtilities}; builds trees exclusively with {@code new JMeterTreeNode}
 * + {@code insertNodeInto} so it runs cleanly under {@code -Djava.awt.headless=true}.
 */
public final class HeadlessPlanSession {

    private static final Logger log = LoggerFactory.getLogger(HeadlessPlanSession.class);

    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock(true);
    private final ElementIdResolver resolver = new ElementIdResolver();
    private final SchemaGrounding schema = new SchemaGrounding();
    private final AtomicLong version = new AtomicLong(1);
    private final java.util.concurrent.atomic.AtomicReference<CorrelationEngine> activeCorrelation =
            new java.util.concurrent.atomic.AtomicReference<>();

    private JMeterTreeModel model;
    private Path planFile;
    private boolean dirty;
    private volatile Runnable onPlanChanged = () -> { };

    public HeadlessPlanSession() {
        this.model = createEmptyModel();
    }

    public void setOnPlanChanged(Runnable listener) {
        this.onPlanChanged = listener == null ? () -> { } : listener;
    }

    public void newPlan() {
        lock.writeLock().lock();
        try {
            this.model = createEmptyModel();
            this.planFile = null;
            this.dirty = false;
            this.version.incrementAndGet();
        } finally {
            lock.writeLock().unlock();
        }
        onPlanChanged.run();
    }

    public void loadFromFile(Path file) throws IOException, IllegalUserActionException {
        Objects.requireNonNull(file, "file");
        Path normalized = file.toAbsolutePath().normalize();
        HashTree loaded = SaveService.loadTree(normalized.toFile());
        HttpDefaultsSupport.validateTree(loaded);
        JMeterTreeModel fresh = buildModelFromHashTree(loaded);
        FileServer.getFileServer().setBaseForScript(normalized.toFile());
        lock.writeLock().lock();
        try {
            this.model = fresh;
            this.planFile = normalized;
            this.dirty = false;
            this.version.incrementAndGet();
        } finally {
            lock.writeLock().unlock();
        }
        onPlanChanged.run();
    }

    public void loadFromXml(String jmxXml, Path associatedFile, boolean markDirty)
            throws IOException, IllegalUserActionException {
        Path temp = Files.createTempFile("fw-daemon-", ".jmx");
        try {
            Files.writeString(temp, jmxXml == null ? "" : jmxXml, StandardCharsets.UTF_8);
            HashTree loaded = SaveService.loadTree(temp.toFile());
            HttpDefaultsSupport.validateTree(loaded);
            JMeterTreeModel fresh = buildModelFromHashTree(loaded);
            if (associatedFile != null) {
                FileServer.getFileServer().setBaseForScript(associatedFile.toAbsolutePath().normalize().toFile());
            }
            lock.writeLock().lock();
            try {
                this.model = fresh;
                this.planFile = associatedFile == null ? null : associatedFile.toAbsolutePath().normalize();
                this.dirty = markDirty;
                this.version.incrementAndGet();
            } finally {
                lock.writeLock().unlock();
            }
            onPlanChanged.run();
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public void saveToFile(Path target) throws IOException {
        Path destination;
        JMeterTreeModel capturedModel;
        long capturedVersion;
        byte[] serialized;
        lock.readLock().lock();
        try {
            destination = target != null ? target.toAbsolutePath().normalize() : planFile;
            if (destination == null) {
                throw new IllegalArgumentException("No destination path provided and no file is associated with this plan.");
            }
            HashTree tree = model.getTestPlan();
            if (tree == null || tree.size() == 0) {
                throw new IllegalStateException("The current test plan is empty.");
            }
            capturedModel = this.model;
            capturedVersion = this.version.get();
            serialized = ElementSaver.serializeTree(tree);
        } finally {
            lock.readLock().unlock();
        }
        if (destination.getParent() != null) {
            Files.createDirectories(destination.getParent());
        }
        Files.write(destination, serialized);
        boolean notify = false;
        lock.writeLock().lock();
        try {
            if (this.model == capturedModel && this.version.get() == capturedVersion) {
                this.planFile = destination;
                this.dirty = false;
                this.version.incrementAndGet();
                notify = true;
            }
        } finally {
            lock.writeLock().unlock();
        }
        if (notify) {
            onPlanChanged.run();
        }
    }

    public String serializeJmx() throws IOException {
        HashTree tree;
        lock.readLock().lock();
        try {
            tree = model.getTestPlan();
        } finally {
            lock.readLock().unlock();
        }
        if (tree == null || tree.size() == 0) {
            return "";
        }
        return new String(ElementSaver.serializeTree(tree), StandardCharsets.UTF_8);
    }

    public JMeterTreeModel model() {
        lock.readLock().lock();
        try {
            return model;
        } finally {
            lock.readLock().unlock();
        }
    }

    public JMeterTreeNode root() {
        lock.readLock().lock();
        try {
            return model == null ? null : (JMeterTreeNode) model.getRoot();
        } finally {
            lock.readLock().unlock();
        }
    }

    public Path planFile() {
        lock.readLock().lock();
        try {
            return planFile;
        } finally {
            lock.readLock().unlock();
        }
    }

    public String planFilePath() {
        Path file = planFile();
        return file == null ? null : file.toString();
    }

    public boolean isDirty() {
        lock.readLock().lock();
        try {
            return dirty;
        } finally {
            lock.readLock().unlock();
        }
    }

    public long version() {
        return version.get();
    }

    public TestPlanContext planContext() {
        Path file = planFile();
        if (file != null) {
            return TestPlanContext.fromFilePath(file.toString());
        }
        JMeterTreeNode root = root();
        String name = root != null && root.getChildCount() > 0 && root.getChildAt(0) instanceof JMeterTreeNode plan
                ? plan.getName() : "Test Plan";
        return new TestPlanContext("headless:" + name, name == null || name.isBlank() ? "Test Plan" : name);
    }

    public HashTree testPlanTree() {
        lock.readLock().lock();
        try {
            return model.getTestPlan();
        } finally {
            lock.readLock().unlock();
        }
    }

    public String planOutline() {
        lock.readLock().lock();
        try {
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            if (root == null || root.getChildCount() == 0) {
                return "";
            }
            return PlanOutline.format(root);
        } finally {
            lock.readLock().unlock();
        }
    }

    public ObjectNode snapshotJson(PlanPreview preview) {
        lock.readLock().lock();
        try {
            return PlanSnapshotSerializer.serializePlan((JMeterTreeNode) model.getRoot(), planFile, dirty,
                    version.get(), preview);
        } finally {
            lock.readLock().unlock();
        }
    }

    public ObjectNode elementDetailsJson(String elementId) {
        lock.readLock().lock();
        try {
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            JMeterTreeNode target = resolver.resolve(root, elementId);
            if (target == null) {
                return null;
            }
            return PlanSnapshotSerializer.serializeElementDetails(elementId, target, root);
        } finally {
            lock.readLock().unlock();
        }
    }

    public ObjectNode searchJson(String query) {
        lock.readLock().lock();
        try {
            return PlanSnapshotSerializer.serializeSearch((JMeterTreeNode) model.getRoot(), query);
        } finally {
            lock.readLock().unlock();
        }
    }

    /** Enables or disables an element; returns {@code false} when it does not exist. */
    public boolean setElementEnabled(String elementId, boolean enabled) {
        boolean changed = false;
        lock.writeLock().lock();
        try {
            JMeterTreeNode target = resolver.resolve((JMeterTreeNode) model.getRoot(), elementId);
            if (target == null) {
                return false;
            }
            if (target.getTestElement() instanceof TestPlan) {
                throw new IllegalArgumentException("The Test Plan cannot be disabled");
            }
            if (target.isEnabled() != enabled) {
                target.setEnabled(enabled);
                model.nodeChanged(target);
                markDirtyAndBumpLocked();
                changed = true;
            }
        } finally {
            lock.writeLock().unlock();
        }
        if (changed) {
            onPlanChanged.run();
        }
        return true;
    }

    public String getScript(String elementId) {
        lock.readLock().lock();
        try {
            JMeterTreeNode target = resolver.resolve((JMeterTreeNode) model.getRoot(), elementId);
            if (target == null || !PlanSnapshotSerializer.isJsr223Element(target.getTestElement())) {
                return null;
            }
            return target.getTestElement().getPropertyAsString("script", "");
        } finally {
            lock.readLock().unlock();
        }
    }

    public boolean setScript(String elementId, String script) {
        boolean updated = false;
        lock.writeLock().lock();
        try {
            JMeterTreeNode target = resolver.resolve((JMeterTreeNode) model.getRoot(), elementId);
            if (target != null && PlanSnapshotSerializer.isJsr223Element(target.getTestElement())) {
                target.getTestElement().setProperty("script", script == null ? "" : script);
                model.nodeChanged(target);
                markDirtyAndBumpLocked();
                updated = true;
            }
        } finally {
            lock.writeLock().unlock();
        }
        if (updated) {
            onPlanChanged.run();
        }
        return updated;
    }

    private EdtExecutor writeLockEdt() {
        return task -> {
            lock.writeLock().lock();
            try {
                task.run();
            } finally {
                lock.writeLock().unlock();
            }
        };
    }

    private Tool withWriteLock(Tool delegate) {
        return new Tool() {
            @Override
            public org.qainsights.jmeter.ai.agent.tool.ToolSpec getSpec() {
                return delegate.getSpec();
            }

            @Override
            public boolean acceptsNullArgument(String parameter) {
                return delegate.acceptsNullArgument(parameter);
            }

            @Override
            public org.qainsights.jmeter.ai.agent.tool.ToolResult execute(java.util.Map<String, Object> arguments) {
                long beforeVersion = version.get();
                org.qainsights.jmeter.ai.agent.tool.ToolResult result;
                lock.writeLock().lock();
                try {
                    result = delegate.execute(arguments);
                } finally {
                    lock.writeLock().unlock();
                }
                if (version.get() != beforeVersion) {
                    onPlanChanged.run();
                }
                return result;
            }
        };
    }

    public PlanEditProposal captureProposal() {
        return PlanEditProposal.capture(writeLockEdt(),
                () -> new PlanEditProposal.LivePlan(model(), model(), planFilePath(),
                        () -> { }, this::markDirtyAndBump));
    }

    public TestRunSummary runSmokeTest(int threads, int loops, long timeoutSeconds) {
        TestPlanRunner runner = new TestPlanRunner(Source.MANUAL, this::testPlanTree, this::planContext);
        if (threads > 0 && loops > 0) {
            return runner.runIterations(timeoutSeconds, threads, loops);
        }
        return runner.runSingleIteration(timeoutSeconds);
    }

    public TestRunSummary runConfiguredPlan(long timeoutSeconds) {
        TestPlanRunner runner = new TestPlanRunner(Source.AGENT, this::testPlanTree, this::planContext);
        return runner.run(timeoutSeconds);
    }

    public boolean stopActiveRun(boolean force) {
        boolean stoppedRun = TestPlanRunner.stopActive(force);
        CorrelationEngine engine = activeCorrelation.get();
        boolean stoppedCorrelation = false;
        if (engine != null) {
            engine.cancel();
            stoppedCorrelation = true;
        }
        return stoppedRun || stoppedCorrelation;
    }

    public boolean isRunning() {
        return TestPlanRunner.hasActiveRun()
                || activeCorrelation.get() != null
                || JMeterContextService.getNumberOfThreads() > 0;
    }

    public String applySla(String elementId, String slaText) {
        SlaParser.SlaSpec spec = SlaParser.parse(slaText);
        if (spec.isEmpty()) {
            StringBuilder msg = new StringBuilder("No supported SLA rules found.");
            if (!spec.unsupported().isEmpty()) {
                msg.append(" Unsupported (run-level): ").append(String.join(", ", spec.unsupported())).append('.');
            }
            if (!spec.unrecognized().isEmpty()) {
                msg.append(" Unrecognized: ").append(String.join(", ", spec.unrecognized())).append('.');
            }
            return msg.toString();
        }
        List<String> added = new ArrayList<>();
        lock.writeLock().lock();
        try {
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            JMeterTreeNode target = (elementId == null || elementId.isBlank())
                    ? (root.getChildCount() > 0 ? (JMeterTreeNode) root.getChildAt(0) : root)
                    : resolver.resolve(root, elementId);
            if (target == null) {
                throw new IllegalArgumentException("Element not found: " + elementId);
            }
            if (spec.maxMillis() > 0) {
                DurationAssertion da = new DurationAssertion();
                da.setName("SLA Duration <= " + spec.maxMillis() + " ms");
                da.setProperty(TestElement.TEST_CLASS, DurationAssertion.class.getName());
                da.setProperty(TestElement.GUI_CLASS, "org.apache.jmeter.assertions.gui.DurationAssertionGui");
                da.setAllowedDuration(spec.maxMillis());
                insertNodeLocked(target, da);
                added.add(da.getName());
            }
            if (spec.codeRule() != null || !spec.exactCode().isEmpty()) {
                ResponseAssertion ra = new ResponseAssertion();
                boolean exact = !spec.exactCode().isEmpty();
                String pattern = exact ? spec.exactCode() : spec.codeRule().pattern();
                String desc = exact ? "status " + spec.exactCode() : spec.codeRule().description();
                ra.setName("SLA Response Code: " + desc);
                ra.setProperty(TestElement.TEST_CLASS, ResponseAssertion.class.getName());
                ra.setProperty(TestElement.GUI_CLASS, "org.apache.jmeter.assertions.gui.AssertionGui");
                ra.setTestFieldResponseCode();
                if (exact) {
                    ra.setToEqualsType();
                } else {
                    ra.setToMatchType();
                    if (spec.codeRule().negated()) {
                        ra.setToNotType();
                    }
                }
                ra.addTestString(pattern);
                insertNodeLocked(target, ra);
                added.add(ra.getName());
            }
            if (!added.isEmpty()) {
                markDirtyAndBumpLocked();
            }
        } finally {
            lock.writeLock().unlock();
        }
        if (!added.isEmpty()) {
            onPlanChanged.run();
        }
        StringBuilder reply = new StringBuilder("Added ").append(String.join(", ", added)).append('.');
        if (!spec.statistic().isEmpty()) {
            reply.append(" Note: JMeter Duration Assertion checks each sample, not ").append(spec.statistic()).append('.');
        }
        if (!spec.unsupported().isEmpty()) {
            reply.append(" Not added (run-level targets): ").append(String.join(", ", spec.unsupported())).append('.');
        }
        return reply.toString();
    }

    public ObjectNode runPreflight() {
        List<WorkloadPreflight.Finding> all = new ArrayList<>();
        WorkloadPlan defaultPlan = WorkloadCalculator.calculate(new WorkloadInputs(
                WorkloadInputs.TargetType.USERS, 1, null, 500L, 0L, 1L, 60L, 1, 1, "load", "plan.jmx"));
        Path baseDir = planFile() != null && planFile().getParent() != null
                ? planFile().getParent() : Path.of("").toAbsolutePath();
        Path cwd = Path.of("").toAbsolutePath();
        List<WorkloadPreflight.Inspection> inspections = new ArrayList<>();
        lock.readLock().lock();
        try {
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            if (root != null) {
                collectThreadGroupInspections(root, defaultPlan, baseDir, cwd, inspections);
            }
        } finally {
            lock.readLock().unlock();
        }
        for (WorkloadPreflight.Inspection inspection : inspections) {
            all.addAll(inspection.run());
        }
        return PlanSnapshotSerializer.serializePreflightFindings(all);
    }

    private void collectThreadGroupInspections(JMeterTreeNode node, WorkloadPlan plan,
                                               Path baseDir, Path cwd,
                                               List<WorkloadPreflight.Inspection> out) {
        if (node.getTestElement() instanceof AbstractThreadGroup) {
            out.add(WorkloadPreflight.prepare(node, plan, baseDir, cwd, ""));
            return;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            if (node.getChildAt(i) instanceof JMeterTreeNode child) {
                collectThreadGroupInspections(child, plan, baseDir, cwd, out);
            }
        }
    }

    /** Builds the full headless Agent/MCP tool registry bound directly to this session. */
    public ToolRegistry createToolRegistry(Consumer<TriageNotice> triageNotice,
                                           Consumer<TestRunSummary> testResults,
                                           Function<String, ApiSource> apiSources) {
        ToolRegistry registry = new ToolRegistry();
        EdtExecutor lockedEdt = writeLockEdt();
        JMeterTreeMutator mutator = new JMeterTreeMutator(lockedEdt, node -> { },
                JavaSamplerClients::configure);
        ReadToolHandlers reads = new ReadToolHandlers(this::root, resolver, schema);
        for (Tool tool : reads.tools()) {
            registry.register(tool);
        }

        AddElementHandler addHandler = new AddElementHandler(this::root, resolver, schema,
                JMeterElementManager::createDetachedElement, this::insertNodeLocked,
                JavaSamplerClients::configure, lockedEdt);
        Tool addTool = withWriteLock(addHandler.tool());
        registry.register(addTool);

        registry.register(withWriteLock(new UpdateElementPropertyHandler(this::root, resolver,
                (node, property, value) -> markDirtyIfTrueLocked(mutator.updatePropertyOrThrow(model, node, property, value)))
                .tool()));
        registry.register(withWriteLock(new SetPropertyListHandler(this::root, resolver,
                (node, property, values) -> markDirtyIfTrueLocked(mutator.replacePropertyList(model, node, property, values)))
                .tool()));
        registry.register(withWriteLock(new SetStructuredPropertyListHandler(this::root, resolver,
                (node, property, entries) -> markDirtyIfTrueLocked(mutator.replaceStructuredPropertyList(model, node, property, entries)))
                .tool()));
        registry.register(withWriteLock(new DeleteElementHandler(this::root, resolver,
                (node, force) -> markDirtyIfTrueLocked(mutator.deleteElement(model, node, force))).tool()));
        registry.register(withWriteLock(new ToggleElementHandler(this::root, resolver,
                (node, enabled) -> markDirtyIfTrueLocked(mutator.setEnabled(model, node, enabled))).tool()));
        registry.register(withWriteLock(new MoveElementHandler(this::root, resolver,
                (node, parent) -> markDirtyIfTrueLocked(mutator.moveElement(model, node, parent))).tool()));
        registry.register(withWriteLock(new DuplicateElementHandler(this::root, resolver, node -> {
            JMeterTreeNode copy = mutator.duplicateElement(model, node);
            if (copy != null) {
                markDirtyAndBumpLocked();
            }
            return copy;
        }).tool()));
        registry.register(withWriteLock(new RenameElementHandler(this::root, resolver,
                (node, name) -> markDirtyIfTrueLocked(mutator.renameElement(model, node, name))).tool()));
        registry.register(withWriteLock(new ReorderElementHandler(this::root, resolver,
                (node, index) -> markDirtyIfTrueLocked(mutator.reorderElement(model, node, index))).tool()));

        TestRunController controller = runController();
        registry.register(new RunTestHandler(this::root, controller, EdtExecutor.direct()).tool());
        registry.register(new StopTestHandler(this::root, controller).tool());
        registry.register(new GetTestResultsHandler(this::root, controller,
                TestResultsRunner.forPlan(Source.AGENT, this::testPlanTree, this::planContext),
                AgentTriageConfig::createTriage, triageNotice, testResults).tool());

        registry.register(new SavePlanHandler(this::root, this::planFilePath, elementSaver()).tool());
        registry.register(new OpenPlanHandler(this::isDirty, controller, elementLoader()).tool());
        registry.register(new ImportPlanContentHandler(this::isDirty, controller, elementLoader()).tool());
        registry.register(new FindCorrelationCandidatesHandler(this::root, controller, correlationFinder()).tool());
        registry.register(new ApplyCorrelationHandler(this::root, this::applyCorrelation).tool());

        Tool rawParameterize = new ParameterizeValuesHandler(this::model, this::planFilePath, lockedEdt).tool();
        registry.register(withWriteLock(new Tool() {
            @Override
            public org.qainsights.jmeter.ai.agent.tool.ToolSpec getSpec() {
                return rawParameterize.getSpec();
            }

            @Override
            public org.qainsights.jmeter.ai.agent.tool.ToolResult execute(java.util.Map<String, Object> arguments) {
                org.qainsights.jmeter.ai.agent.tool.ToolResult result = rawParameterize.execute(arguments);
                if (result.isSuccess() && ParameterizeValuesHandler.writesFile(arguments)) {
                    markDirtyAndBumpLocked();
                }
                return result;
            }
        }));

        if (apiSources != null) {
            registry.register(new ImportRequestsHandler(apiSources, addTool::execute, this::root, resolver).tool());
        }
        return registry;
    }

    public TestRunController runController() {
        return new TestRunController() {
            @Override
            public boolean dispatch(String actionName) {
                if ("stop".equalsIgnoreCase(actionName) || "shutdown".equalsIgnoreCase(actionName)) {
                    boolean force = "stop".equalsIgnoreCase(actionName);
                    return stopActiveRun(force);
                }
                if ("start".equalsIgnoreCase(actionName)) {
                    Thread runner = new Thread(() -> {
                        try {
                            runConfiguredPlan(300);
                        } catch (RuntimeException e) {
                            log.warn("Headless run_test execution failed: {}", e.getMessage());
                        }
                    }, "fw-daemon-run-test");
                    runner.setDaemon(true);
                    runner.start();
                    return true;
                }
                return false;
            }

            @Override
            public boolean isRunning() {
                return HeadlessPlanSession.this.isRunning();
            }

            @Override
            public void stopOwnedRun() {
                stopActiveRun(true);
            }
        };
    }

    private ElementSaver elementSaver() {
        return file -> {
            saveToFile(file.toPath());
            return true;
        };
    }

    private ElementLoader elementLoader() {
        return new ElementLoader() {
            @Override
            public void validate(File file) throws IOException, IllegalUserActionException {
                HttpDefaultsSupport.validateTree(SaveService.loadTree(file));
            }

            @Override
            public boolean load(File file) throws IOException, IllegalUserActionException {
                loadFromFile(file.toPath());
                return true;
            }

            @Override
            public boolean loadUntitled(File file) throws IOException, IllegalUserActionException {
                String xml = Files.readString(file.toPath(), StandardCharsets.UTF_8);
                loadFromXml(xml, null, true);
                return true;
            }
        };
    }

    public record CorrelationScanResult(String scanId, List<CorrelationCandidate> candidates) { }

    private record CorrelationScanCache(String scanId, long planVersion, List<CorrelationCandidate> candidates) { }

    private volatile CorrelationScanCache lastCorrelationScan;

    public List<CorrelationCandidate> scanCorrelationCandidates() throws Exception {
        return scanCorrelationCandidatesWithId().candidates();
    }

    public CorrelationScanResult scanCorrelationCandidatesWithId() throws Exception {
        long scannedVersion = version.get();
        CorrelationEngine engine = new CorrelationEngine();
        activeCorrelation.set(engine);
        try {
            List<CorrelationCandidate> found = engine.runAndCorrelate(model());
            List<CorrelationCandidate> copy = found == null ? List.of() : List.copyOf(found);
            String scanId = java.util.UUID.randomUUID().toString();
            lastCorrelationScan = new CorrelationScanCache(scanId, scannedVersion, copy);
            return new CorrelationScanResult(scanId, copy);
        } finally {
            activeCorrelation.compareAndSet(engine, null);
        }
    }

    public int applyCorrelationIndices(List<Integer> indices) {
        return applyCorrelationIndices(null, indices);
    }

    public int applyCorrelationIndices(String scanId, List<Integer> indices) {
        CorrelationScanCache cache = lastCorrelationScan;
        if (cache == null || cache.planVersion() != version.get()) {
            throw new IllegalStateException("Correlation scan results are stale or missing; please scan the plan again.");
        }
        if (scanId != null && !scanId.isBlank() && !cache.scanId().equals(scanId)) {
            throw new IllegalStateException("Correlation scan ID does not match the latest scan; please scan again.");
        }
        List<CorrelationCandidate> current = cache.candidates();
        if (current.isEmpty() || indices == null || indices.isEmpty()) {
            return 0;
        }
        List<CorrelationCandidate> selected = new ArrayList<>();
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (Integer idx : indices) {
            if (idx == null || idx < 0 || idx >= current.size()) {
                throw new IllegalArgumentException("Correlation index out of range: " + idx);
            }
            if (seen.add(idx)) {
                CorrelationCandidate c = current.get(idx);
                c.setStatus(CorrelationCandidate.Status.APPROVED);
                selected.add(c);
            }
        }
        int applied = selected.isEmpty() ? 0 : applyCorrelation(selected);
        lastCorrelationScan = null;
        return applied;
    }

    private CorrelationCandidateFinder correlationFinder() {
        return () -> {
            try {
                return scanCorrelationCandidates();
            } catch (Exception e) {
                throw new CorrelationExecutionException(
                        e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            }
        };
    }

    private int applyCorrelation(List<CorrelationCandidate> candidates) {
        int applied;
        lock.writeLock().lock();
        try {
            applied = new CorrelationInjector().apply(candidates, model);
            if (applied > 0) {
                markDirtyAndBumpLocked();
            }
        } finally {
            lock.writeLock().unlock();
        }
        if (applied > 0) {
            onPlanChanged.run();
        }
        return applied;
    }

    /**
     * Executes {@code action} while holding the plan session's write lock so external tree
     * mutators (such as headless recording) never race with plan reads, saves, or reloads.
     */
    public <T> T withWriteLock(java.util.function.Supplier<T> action) {
        lock.writeLock().lock();
        try {
            return action.get();
        } finally {
            lock.writeLock().unlock();
        }
    }

    private JMeterTreeNode insertNodeLocked(JMeterTreeNode parent, TestElement element) {
        JMeterTreeNode created = new JMeterTreeNode(element, model);
        model.insertNodeInto(created, parent, parent.getChildCount());
        markDirtyAndBumpLocked();
        return created;
    }

    private boolean markDirtyIfTrueLocked(boolean changed) {
        if (changed) {
            markDirtyAndBumpLocked();
        }
        return changed;
    }

    public void markDirtyAndBump() {
        lock.writeLock().lock();
        try {
            markDirtyAndBumpLocked();
        } finally {
            lock.writeLock().unlock();
        }
        onPlanChanged.run();
    }

    private void markDirtyAndBumpLocked() {
        this.dirty = true;
        this.version.incrementAndGet();
        this.lastCorrelationScan = null;
    }

    private static JMeterTreeModel createEmptyModel() {
        JMeterTreeModel m = new JMeterTreeModel(new Object());
        JMeterTreeNode root = (JMeterTreeNode) m.getRoot();
        if (root.getChildCount() > 0 && root.getChildAt(0) instanceof JMeterTreeNode planNode) {
            planNode.setName("Test Plan");
            planNode.getTestElement().setProperty(TestElement.TEST_CLASS, TestPlan.class.getName());
            planNode.getTestElement().setProperty(TestPlan.GUI_CLASS, "org.apache.jmeter.control.gui.TestPlanGui");
        }
        return m;
    }

    private static JMeterTreeModel buildModelFromHashTree(HashTree loaded) {
        JMeterTreeModel fresh = createEmptyModel();
        JMeterTreeNode root = (JMeterTreeNode) fresh.getRoot();
        // JMeterTreeModel.removeNodeFromParent refuses to remove the initial TestPlan node;
        // clear children directly so the loaded TestPlan becomes child 0 for getTestPlan().
        root.removeAllChildren();
        fresh.nodeStructureChanged(root);
        addSubTreeHeadless(fresh, root, loaded);
        if (root.getChildCount() == 0) {
            return createEmptyModel();
        }
        return fresh;
    }

    private static void addSubTreeHeadless(JMeterTreeModel model, JMeterTreeNode parent, HashTree subTree) {
        if (subTree == null) {
            return;
        }
        for (Object key : new LinkedList<>(subTree.list())) {
            if (!(key instanceof TestElement element)) {
                continue;
            }
            JMeterTreeNode node = new JMeterTreeNode(element, model);
            model.insertNodeInto(node, parent, parent.getChildCount());
            addSubTreeHeadless(model, node, subTree.getTree(key));
        }
    }
}
