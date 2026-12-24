package org.qainsights.jmeter.ai.daemon;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.protocol.java.sampler.JSR223Sampler;
import org.apache.jmeter.protocol.java.sampler.JavaSampler;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet;
import org.qainsights.jmeter.ai.agent.jmeter.PlanEditProposal;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunSummary;
import org.qainsights.jmeter.ai.agent.tool.ToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;

class HeadlessPlanSessionTest {

    @BeforeAll
    static void init() throws Exception {
        Path jmeterHome = Path.of("/tmp/apache-jmeter-5.6.3");
        HeadlessJMeterBootstrap.initialize(Files.isDirectory(jmeterHome) ? jmeterHome : null, null);
    }

    @Test
    void crudToolsAndPlanReviewWorkWithoutGuiPackage(@TempDir Path tempDir) throws Exception {
        HeadlessPlanSession session = new HeadlessPlanSession();
        ToolRegistry registry = session.createToolRegistry(null, null, null);
        assertTrue(registry.size() >= 24, "Expected at least 24 headless tools, got " + registry.size());

        ToolResult tree = registry.get("get_tree_state").execute(Map.of("depth", -1));
        assertTrue(tree.isSuccess(), tree.getMessage());
        assertTrue(tree.getData().contains("Test Plan"));

        ToolResult addGroup = registry.get("add_element").execute(Map.of(
                "element_type", "ThreadGroup",
                "parent_id", "Test Plan",
                "name", "Smoke Users",
                "config", Map.of()));
        assertTrue(addGroup.isSuccess(), addGroup.getMessage());

        ToolResult addSampler = registry.get("add_element").execute(Map.of(
                "element_type", "JSR223Sampler",
                "parent_id", "Test Plan/Smoke Users",
                "name", "Echo Step",
                "config", Map.of("script", "SampleResult.setResponseData('ok', 'UTF-8')")));
        assertTrue(addSampler.isSuccess(), addSampler.getMessage());
        assertTrue(session.isDirty());

        assertEquals("SampleResult.setResponseData('ok', 'UTF-8')",
                session.getScript("Test Plan/Smoke Users/Echo Step"));
        assertTrue(session.setScript("Test Plan/Smoke Users/Echo Step",
                "SampleResult.setResponseData('updated', 'UTF-8')"));
        assertEquals("SampleResult.setResponseData('updated', 'UTF-8')",
                session.getScript("Test Plan/Smoke Users/Echo Step"));

        ToolResult rename = registry.get("rename_element").execute(Map.of(
                "element_id", "Test Plan/Smoke Users/Echo Step",
                "new_name", "Hello Step"));
        assertTrue(rename.isSuccess(), rename.getMessage());

        // Plan review stage -> commit -> undo
        PlanEditProposal proposal = session.captureProposal();
        ToolResult staged = proposal.stage("rename_element", Map.of(
                "element_id", "Test Plan/Smoke Users/Hello Step",
                "new_name", "Reviewed Step"));
        assertTrue(staged.isSuccess(), staged.getMessage());
        PlanChangeSet changes = proposal.review();
        assertEquals(1, changes.groups().size());
        Set<PlanChangeSet.NodeId> allGroups = changes.groups().stream()
                .map(PlanChangeSet.Group::id).collect(Collectors.toSet());
        assertEquals(PlanEditProposal.Status.APPLIED, proposal.commit(changes, allGroups).status());
        assertNotNull(session.elementDetailsJson("Test Plan/Smoke Users/Reviewed Step"));
        assertTrue(proposal.undo());
        assertNotNull(session.elementDetailsJson("Test Plan/Smoke Users/Hello Step"));

        // SLA deterministic apply
        String slaMsg = session.applySla("Test Plan/Smoke Users/Hello Step", "p95 under 500 ms and no 5xx");
        assertTrue(slaMsg.contains("Added"), slaMsg);
        assertTrue(slaMsg.contains("Duration"), slaMsg);

        // Save and serialize round-trip
        String xml = session.serializeJmx();
        assertTrue(xml.contains("Hello Step"), "Serialized JMX should contain sampler name");
        Path saved = tempDir.resolve("headless-test.jmx");
        session.saveToFile(saved);
        assertTrue(Files.isRegularFile(saved));
        assertFalse(session.isDirty());

        ObjectNode snapshot = session.snapshotJson(null);
        assertEquals(saved.toString(), snapshot.path("planPath").asText());
        assertTrue(snapshot.path("root").path("children").size() > 0);
    }

    @Test
    void smokeTestRunsHeadlesslyWithJavaTestSampler() {
        HeadlessPlanSession session = new HeadlessPlanSession();
        JMeterTreeNode root = session.root();
        JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);

        ThreadGroup tg = new ThreadGroup();
        tg.setName("TG");
        tg.setNumThreads(1);
        tg.setRampUp(0);
        LoopController loop = new LoopController();
        loop.setLoops(1);
        tg.setSamplerController(loop);
        JMeterTreeNode tgNode = new JMeterTreeNode(tg, session.model());
        session.model().insertNodeInto(tgNode, plan, 0);

        JavaSampler javaSampler = new JavaSampler();
        javaSampler.setName("Local Check");
        javaSampler.setClassname("org.apache.jmeter.protocol.java.test.JavaTest");
        javaSampler.getArguments().addArgument("Sleep_Time", "10");
        JMeterTreeNode samplerNode = new JMeterTreeNode(javaSampler, session.model());
        session.model().insertNodeInto(samplerNode, tgNode, 0);

        TestRunSummary summary = session.runSmokeTest(1, 1, 30);
        assertEquals(1, summary.getTotalSamples());
        assertEquals(1, summary.getSuccessCount());
        assertEquals(0, summary.getFailureCount());
        assertNotNull(summary.smokeRun());
    }

    @Test
    void preflightReportsFindingsWithoutGui() {
        HeadlessPlanSession session = new HeadlessPlanSession();
        JMeterTreeNode plan = (JMeterTreeNode) session.root().getChildAt(0);
        ThreadGroup tg = new ThreadGroup();
        tg.setName("Users");
        JMeterTreeNode tgNode = new JMeterTreeNode(tg, session.model());
        session.model().insertNodeInto(tgNode, plan, 0);

        JSR223Sampler s = new JSR223Sampler();
        s.setName("Script");
        JMeterTreeNode sNode = new JMeterTreeNode(s, session.model());
        session.model().insertNodeInto(sNode, tgNode, 0);

        ObjectNode preflight = session.runPreflight();
        assertTrue(preflight.has("findings"));
        assertTrue(preflight.get("findings").isArray());
    }

    @Test
    void openAndSavePreservesLoadedPlanContent(@TempDir Path tempDir) throws Exception {
        // Always verify save -> reload -> resave preserves elements (works without a full JMeter install)
        HeadlessPlanSession builder = new HeadlessPlanSession();
        JMeterTreeNode planNode = (JMeterTreeNode) builder.root().getChildAt(0);
        ThreadGroup tg = new ThreadGroup();
        tg.setName("Checkout Users");
        tg.setProperty(org.apache.jmeter.testelement.TestElement.TEST_CLASS, ThreadGroup.class.getName());
        tg.setProperty(org.apache.jmeter.testelement.TestElement.GUI_CLASS,
                org.apache.jmeter.threads.gui.ThreadGroupGui.class.getName());
        JMeterTreeNode tgNode = new JMeterTreeNode(tg, builder.model());
        builder.model().insertNodeInto(tgNode, planNode, 0);
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setName("GET /checkout");
        sampler.setDomain("example.com");
        sampler.setPath("/checkout");
        sampler.setMethod("GET");
        sampler.setProperty(org.apache.jmeter.testelement.TestElement.TEST_CLASS, HTTPSamplerProxy.class.getName());
        sampler.setProperty(org.apache.jmeter.testelement.TestElement.GUI_CLASS,
                org.apache.jmeter.protocol.http.control.gui.HttpTestSampleGui.class.getName());
        JMeterTreeNode sNode = new JMeterTreeNode(sampler, builder.model());
        builder.model().insertNodeInto(sNode, tgNode, 0);

        Path initial = tempDir.resolve("initial.jmx");
        builder.saveToFile(initial);

        HeadlessPlanSession reloaded = new HeadlessPlanSession();
        reloaded.loadFromFile(initial);
        assertEquals(1, reloaded.root().getChildCount(), "Root should contain only the opened TestPlan");

        Path resaved = tempDir.resolve("resaved.jmx");
        reloaded.saveToFile(resaved);
        String savedXml = Files.readString(resaved);
        assertTrue(savedXml.contains("Checkout Users") && savedXml.contains("GET /checkout"),
                "Resaved JMX must preserve loaded elements, not overwrite with an empty plan");

        // Additionally verify loading a real JMeter-authored .jmx when saveservice.properties is available
        Path jmeterHome = Path.of("/tmp/apache-jmeter-5.6.3");
        Path sample = Path.of("examples/preflight/checkout.jmx");
        if (Files.isRegularFile(jmeterHome.resolve("bin").resolve("saveservice.properties"))
                && Files.isRegularFile(sample)) {
            HeadlessJMeterBootstrap.initialize(jmeterHome, null);
            HeadlessPlanSession sampleSession = new HeadlessPlanSession();
            sampleSession.loadFromFile(sample);
            assertEquals(1, sampleSession.root().getChildCount(), "Root should contain only the opened TestPlan");
            Path sampleOut = tempDir.resolve("sample-resaved.jmx");
            sampleSession.saveToFile(sampleOut);
            String sampleXml = Files.readString(sampleOut);
            assertTrue(sampleXml.contains("ThreadGroup") || sampleXml.contains("HTTPSamplerProxy"),
                    "Resaved sample JMX must preserve loaded elements");
        }
    }

    @Test
    void workloadCalculatorPreservesUsersWithRateCap() {
        var plan = DaemonHttpServer.calculateWorkload("100 users, 10 rps for 10 min", "plan.jmx");
        assertEquals(100, plan.threads());
    }
}
