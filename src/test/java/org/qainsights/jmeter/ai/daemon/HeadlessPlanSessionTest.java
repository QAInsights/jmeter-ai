package org.qainsights.jmeter.ai.daemon;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.control.Header;
import org.apache.jmeter.protocol.http.control.HeaderManager;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.protocol.java.sampler.JSR223Sampler;
import org.apache.jmeter.protocol.java.sampler.JavaSampler;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet;
import org.qainsights.jmeter.ai.agent.jmeter.PlanEditProposal;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunSummary;
import org.qainsights.jmeter.ai.agent.tool.ToolExecutor;
import org.qainsights.jmeter.ai.agent.tool.ToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;

class HeadlessPlanSessionTest {

    @BeforeAll
    static void init() throws Exception {
        Path jmeterHome = Path.of("/tmp/apache-jmeter-5.6.3");
        if (JMeterUtils.getJMeterProperties() == null) {
            HeadlessJMeterBootstrap.initialize(Files.isDirectory(jmeterHome) ? jmeterHome : null, null);
        }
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
    void elementDetailsCarryInspectorDataWithMaskedSecretsAndJumpTargets() {
        HeadlessPlanSession session = new HeadlessPlanSession();
        JMeterTreeNode plan = (JMeterTreeNode) session.root().getChildAt(0);
        JMeterTreeNode group = insert(session, new ThreadGroup(), "Users", plan);
        Arguments variables = new Arguments();
        variables.addArgument("host", "example.com");
        insert(session, variables, "Shared variables", plan);
        HTTPSamplerProxy request = new HTTPSamplerProxy();
        request.setMethod("GET");
        request.setDomain("${host}");
        request.setPath("/orders/${orderId}");
        JMeterTreeNode requestNode = insert(session, request, "Get order", group);
        HeaderManager headers = new HeaderManager();
        headers.add(new Header("Authorization", "Bearer abc123"));
        insert(session, headers, "Headers", requestNode);

        ObjectNode details = session.elementDetailsJson("Test Plan/Users/Get order");
        assertEquals("HTTP Request", details.path("typeLabel").asText());
        assertEquals("Test Plan/Shared variables",
                variable(details, "host").path("sourceId").asText());
        assertEquals("UNDEFINED", variable(details, "orderId").path("confidence").asText());
        assertFalse(variable(details, "orderId").has("sourceId"));
        assertEquals("Settings", details.at("/inspection/sections/0/title").asText());
        assertEquals("Bearer ••••••••", details.at("/inspection/headers/0/value").asText());
        assertFalse(details.path("inspection").toString().contains("abc123"));

        ObjectNode snapshot = session.snapshotJson(null);
        assertEquals(1, snapshot.path("undefinedVariables").asInt());
        assertTrue(snapshot.at("/root/children/0/children/0/children/0/warning").asBoolean());
        assertFalse(snapshot.at("/root/children/0/children/0/warning").asBoolean());
        assertEquals("Test Plan/Users/Get order",
                session.searchJson("ORDERID").at("/ids/0").asText());
    }

    @Test
    void updateElementPropertyAcceptsExplicitNullThroughTheWriteLock() {
        HeadlessPlanSession session = new HeadlessPlanSession();
        JMeterTreeNode plan = (JMeterTreeNode) session.root().getChildAt(0);
        JMeterTreeNode group = insert(session, new ThreadGroup(), "Users", plan);
        HTTPSamplerProxy request = new HTTPSamplerProxy();
        request.setProperty(HTTPSamplerBase.DOMAIN, "example.test");
        insert(session, request, "Request", group);
        var executor = new ToolExecutor(session.createToolRegistry(null, null, null), Set.of(), null);
        String toolName = "update_element_property";
        var args = new HashMap<String, Object>(Map.of(
                "element_id", "Test Plan/Users/Request", "property", HTTPSamplerBase.DOMAIN));

        assertEquals(ToolExecutor.ERR_MISSING_PARAMETER, executor.execute(toolName, args).getErrorCode());
        assertEquals("example.test", request.getDomain());
        args.put("value", null);
        ToolResult result = executor.execute(toolName, args);
        assertTrue(result.isSuccess(), result.getMessage());
        assertEquals("", request.getDomain());
    }

    @Test
    void mcpVariableDependenciesDoesNotChangeNativePlan() throws Exception {
        HeadlessPlanSession session = new HeadlessPlanSession();
        JMeterTreeNode plan = (JMeterTreeNode) session.root().getChildAt(0);
        JMeterTreeNode group = insert(session, new ThreadGroup(), "Users", plan);
        Arguments variables = new Arguments();
        variables.addArgument("account", "private-test-value");
        insert(session, variables, "Shared variables", plan);
        HTTPSamplerProxy request = new HTTPSamplerProxy();
        request.setMethod("GET");
        request.setDomain("example.test");
        request.setPath("/${account}/${missing}");
        var requestNode = insert(session, request, "Get account", group);
        HeaderManager headers = new HeaderManager();
        headers.add(new Header("Authorization", "secret-header"));
        insert(session, headers, "Headers", requestNode);
        String beforeJmx = session.serializeJmx();
        JsonNode beforeTree = session.snapshotJson(null).path("root");
        boolean beforeDirty = session.isDirty();

        var protocol = new org.qainsights.jmeter.ai.mcpserver.McpServerProtocol(
                session.createToolRegistry(null, null, null), Set.of(),
                (name, arguments) -> { throw new AssertionError("Read tool must not prompt"); }, "test");
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        JsonNode response = protocol.handle(json.readTree("""
                {"jsonrpc":"2.0","id":42,"method":"tools/call","params":{
                  "name":"get_variable_dependencies","arguments":{"element_id":"Test Plan/Users/Get account"}}}
                """));
        JsonNode payload = response.path("result");
        assertFalse(payload.path("isError").asBoolean(true), response.toString());
        String resultText = payload.path("content").get(0).path("text").asText();
        assertFalse(resultText.contains("private-test-value"));
        assertFalse(resultText.contains("secret-header"));
        JsonNode rows = json.readTree(resultText).path("references");
        assertEquals("account", rows.get(0).path("name").asText());
        assertEquals("declared_candidate", rows.get(0).path("status").asText());
        assertEquals("no_static_source_found", rows.get(1).path("status").asText());
        assertEquals(beforeJmx, session.serializeJmx(), "MCP lookup must preserve all serialized properties and structure");
        assertEquals(beforeTree, session.snapshotJson(null).path("root"));
        assertEquals(beforeDirty, session.isDirty());
    }

    @Test
    void snapshotShowsPendingChangesInTheirProposedPosition() {
        HeadlessPlanSession session = new HeadlessPlanSession();
        JMeterTreeNode plan = (JMeterTreeNode) session.root().getChildAt(0);
        insert(session, new ThreadGroup(), "First", plan);
        insert(session, new ThreadGroup(), "Second", plan);
        PlanEditProposal proposal = session.captureProposal();
        assertTrue(proposal.stage("rename_element", Map.of(
                "element_id", "Test Plan/First", "new_name", "Renamed")).isSuccess());
        assertTrue(proposal.stage("add_element", Map.of(
                "element_type", "ThreadGroup", "parent_id", "Test Plan",
                "name", "Third", "config", Map.of())).isSuccess());
        proposal.review();

        ObjectNode snapshot = session.snapshotJson(proposal.preview());
        assertEquals(2, snapshot.path("pendingChanges").asInt());
        ObjectNode renamed = (ObjectNode) snapshot.at("/root/children/0/children/0");
        assertEquals("CHANGED", renamed.path("changeKind").asText());
        assertEquals("First", renamed.at("/change/properties/0/before").asText());
        assertEquals("Renamed", renamed.at("/change/properties/0/after").asText());
        assertFalse(snapshot.at("/root/children/0/children/1").has("changeKind"));
        ObjectNode added = (ObjectNode) snapshot.at("/root/children/0/children/2");
        assertEquals("ADDED", added.path("changeKind").asText());
        assertEquals("Third", added.path("name").asText());
        assertTrue(added.path("id").asText().startsWith("staged:"));
    }

    private static JMeterTreeNode insert(HeadlessPlanSession session, TestElement element, String name,
                                         JMeterTreeNode parent) {
        element.setName(name);
        element.setProperty(TestElement.TEST_CLASS, element.getClass().getName());
        JMeterTreeNode node = new JMeterTreeNode(element, session.model());
        session.model().insertNodeInto(node, parent, parent.getChildCount());
        return node;
    }

    private static JsonNode variable(ObjectNode details, String name) {
        for (JsonNode variable : details.path("variables")) {
            if (name.equals(variable.path("name").asText())) {
                return variable;
            }
        }
        return fail("No variable " + name);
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
        JMeterTreeNode tgNode = new JMeterTreeNode(tg, builder.model());
        builder.model().insertNodeInto(tgNode, planNode, 0);
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setName("GET /checkout");
        sampler.setDomain("example.com");
        sampler.setPath("/checkout");
        sampler.setMethod("GET");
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
