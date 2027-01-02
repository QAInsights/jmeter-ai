package org.qainsights.jmeter.ai.agent.tool.handlers;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.jmeter.config.ConfigTestElement;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestPlan;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.agent.jmeter.ElementIdResolver;
import org.qainsights.jmeter.ai.agent.schema.SchemaGrounding;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;

import static org.junit.jupiter.api.Assertions.*;

/** Unit tests for {@link ReadToolHandlers}, using an in-memory tree (no GuiPackage). */
class ReadToolHandlersTest {

    private JMeterTreeNode root;
    private ReadToolHandlers handlers;

    private static JMeterTreeNode node(String name) {
        ConfigTestElement element = new ConfigTestElement();
        element.setName(name);
        return new JMeterTreeNode(element, null);
    }

    @BeforeEach
    void setUp() {
        root = node("Test Plan");
        JMeterTreeNode threadGroup = node("Thread Group");
        JMeterTreeNode sampler = node("HTTP Request");
        sampler.getTestElement().setProperty("HTTPSampler.domain", "example.com");
        root.add(threadGroup);
        threadGroup.add(sampler);
        // Mirror JMeter: the real Test Plan is the child of an internal wrapper
        // root, which the read tools treat as the (excluded, unrendered) origin.
        JMeterTreeNode wrapperRoot = new JMeterTreeNode();
        wrapperRoot.add(root);
        handlers = new ReadToolHandlers(() -> wrapperRoot, new ElementIdResolver(), new SchemaGrounding());
    }

    private Tool toolNamed(String name) {
        for (Tool tool : handlers.tools()) {
            if (tool.getSpec().getName().equals(name)) {
                return tool;
            }
        }
        throw new AssertionError("Tool not found: " + name);
    }

    private static Map<String, Object> args(String key, Object value) {
        Map<String, Object> map = new HashMap<>();
        map.put(key, value);
        return map;
    }

    @Test
    void tools_exposesReadTools() {
        List<Tool> tools = handlers.tools();
        assertEquals(6, tools.size());
    }

    @Test
    void variableDependenciesReportsDeclarationsAndMissingReferencesWithoutValues() throws Exception {
        var wrapper = new JMeterTreeNode();
        var plan = new TestPlan();
        plan.setName("Test Plan");
        var variables = new org.apache.jmeter.config.Arguments();
        variables.addArgument("account", "secret-value-not-for-output");
        plan.setUserDefinedVariables(variables);
        var planNode = new JMeterTreeNode(plan, null);
        wrapper.add(planNode);
        var group = new org.apache.jmeter.threads.ThreadGroup();
        group.setName("Users");
        var groupNode = new JMeterTreeNode(group, null);
        planNode.add(groupNode);
        var csv = new org.apache.jmeter.config.CSVDataSet();
        csv.setName("Header CSV");
        csv.setProperty("variableNames", "");
        csv.setProperty("filename", "never-read-this.csv");
        groupNode.add(new JMeterTreeNode(csv, null));
        var sampler = new org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy();
        sampler.setName("Request");
        sampler.setPath("/${account}/${unknown}/${__time()}");
        groupNode.add(new JMeterTreeNode(sampler, null));
        handlers = new ReadToolHandlers(() -> wrapper, new ElementIdResolver(), new SchemaGrounding());

        ToolResult result = toolNamed(ReadToolHandlers.GET_VARIABLE_DEPENDENCIES)
                .execute(args("element_id", "Test Plan/Users/Request"));
        assertTrue(result.isSuccess(), result.getMessage());
        assertFalse(result.getData().contains("secret-value-not-for-output"));
        assertFalse(result.getData().contains("never-read-this.csv"));
        var rows = new com.fasterxml.jackson.databind.ObjectMapper().readTree(result.getData()).path("references");
        assertEquals(2, rows.size());
        assertEquals("account", rows.get(0).path("name").asText());
        assertEquals("declared_candidate", rows.get(0).path("status").asText());
        assertEquals("possible_csv_header", rows.get(1).path("status").asText());
        assertEquals("Header CSV", rows.get(1).path("source_label").asText());

        csv.setProperty("variableNames", "different");
        var after = new com.fasterxml.jackson.databind.ObjectMapper().readTree(
                toolNamed(ReadToolHandlers.GET_VARIABLE_DEPENDENCIES)
                        .execute(args("element_id", "Test Plan/Users/Request")).getData()).path("references");
        assertEquals("no_static_source_found", after.get(1).path("status").asText());
        assertEquals("/${account}/${unknown}/${__time()}", sampler.getPath());
        // Exercise the same read tool through the MCP dispatch entry point.
        var registry = new org.qainsights.jmeter.ai.agent.tool.ToolRegistry();
        handlers.tools().forEach(registry::register);
        var protocol = new org.qainsights.jmeter.ai.mcpserver.McpServerProtocol(
                registry, java.util.Set.of(), (name, arguments) -> false, "test");
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var reply = protocol.handle(json.readTree("""
                {"jsonrpc":"2.0","id":1,"method":"tools/call","params":{
                  "name":"get_variable_dependencies","arguments":{"element_id":"Test Plan/Users/Request"}}}
                """));
        assertFalse(reply.path("result").path("isError").asBoolean(true), reply.toString());
        assertTrue(reply.path("result").path("content").get(0).path("text").asText()
                .contains("no_static_source_found"));
    }

    @Test
    void variableDependenciesBoundsReferencesAt100And101() throws Exception {
        var sampler = (JMeterTreeNode) ((JMeterTreeNode) root.getChildAt(0)).getChildAt(0);
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        for (int count : new int[]{100, 101}) {
            String references = java.util.stream.IntStream.range(0, count)
                    .mapToObj(i -> "${var" + i + "}").collect(java.util.stream.Collectors.joining("/"));
            sampler.getTestElement().setProperty("HTTPSampler.path", references);
            ToolResult result = toolNamed(ReadToolHandlers.GET_VARIABLE_DEPENDENCIES)
                    .execute(args("element_id", "Test Plan/Thread Group/HTTP Request"));
            assertTrue(result.isSuccess(), result.getMessage());
            var report = json.readTree(result.getData());
            assertEquals(count, report.path("count").asInt());
            assertEquals(count > 100, report.path("references_truncated").asBoolean());
            assertEquals(count > 100, report.path("truncated").asBoolean());
            assertEquals(100, report.path("references").size());
            assertEquals("var99", report.path("references").get(99).path("name").asText());
        }
    }

    @Test
    void variableDependenciesLongIdentifiersHaveDistinctDigestsNotMisleadingNames() throws Exception {
        var sampler = (JMeterTreeNode) ((JMeterTreeNode) root.getChildAt(0)).getChildAt(0);
        String prefix = "x".repeat(300);
        sampler.getTestElement().setProperty("HTTPSampler.path",
                "${" + prefix + "}/${" + prefix + "A}/${" + prefix + "B}");
        var result = toolNamed(ReadToolHandlers.GET_VARIABLE_DEPENDENCIES)
                .execute(args("element_id", "Test Plan/Thread Group/HTTP Request"));
        assertTrue(result.isSuccess(), result.getMessage());
        var report = new com.fasterxml.jackson.databind.ObjectMapper().readTree(result.getData());
        var rows = report.path("references");
        assertEquals(3, report.path("count").asInt());
        assertEquals(3, rows.size());
        assertFalse(report.path("references_truncated").asBoolean());
        assertTrue(report.path("truncated").asBoolean());
        assertEquals(prefix, rows.get(0).path("name").asText());
        assertFalse(rows.get(0).has("name_preview"));
        for (int i = 1; i <= 2; i++) {
            var row = rows.get(i);
            assertFalse(row.has("name"), "Clipped preview must not become the literal identifier");
            assertEquals(prefix + "...", row.path("name_preview").asText());
            assertTrue(row.path("name_truncated").asBoolean());
            assertEquals(64, row.path("name_sha256").asText().length());
        }
        assertNotEquals(rows.get(1).path("name_sha256").asText(), rows.get(2).path("name_sha256").asText());
    }

    @Test
    void variableDependenciesMarksClippedSourceLabelsWithoutSplittingUnicode() throws Exception {
        var group = (JMeterTreeNode) root.getChildAt(0);
        var sampler = (JMeterTreeNode) group.getChildAt(0);
        sampler.getTestElement().setProperty("HTTPSampler.path", "/${account}");
        var csv = new org.apache.jmeter.config.CSVDataSet();
        String prefix = "𐐷".repeat(300);
        csv.setName(prefix + "X");
        csv.setProperty("variableNames", "account");
        group.add(new JMeterTreeNode(csv, null));
        var result = toolNamed(ReadToolHandlers.GET_VARIABLE_DEPENDENCIES)
                .execute(args("element_id", "Test Plan/Thread Group/HTTP Request"));
        assertTrue(result.isSuccess(), result.getMessage());
        var report = new com.fasterxml.jackson.databind.ObjectMapper().readTree(result.getData());
        var row = report.path("references").get(0);
        assertEquals("account", row.path("name").asText());
        assertEquals(prefix + "...", row.path("source_label").asText());
        assertTrue(row.path("source_label_truncated").asBoolean());
        assertTrue(report.path("truncated").asBoolean());
        assertFalse(report.path("references_truncated").asBoolean());
    }

    @Test
    void variableDependenciesRejectsUnknownElement() {
        var result = toolNamed(ReadToolHandlers.GET_VARIABLE_DEPENDENCIES)
                .execute(args("element_id", "Test Plan/Nope"));
        assertFalse(result.isSuccess());
        assertEquals(ReadToolHandlers.ERR_ELEMENT_NOT_FOUND, result.getErrorCode());
    }

    @Test
    void configKeepsEntireClasspathSoNewEntriesCanBeAppended() {
        TestPlan plan = new TestPlan();
        plan.setName("Test Plan");
        String classpath = "/plugins/" + "directory/".repeat(31) + "client.jar,/plugins/last.jar";
        plan.setTestPlanClasspath(classpath);
        JMeterTreeNode wrapper = new JMeterTreeNode();
        wrapper.add(new JMeterTreeNode(plan, null));
        handlers = new ReadToolHandlers(() -> wrapper, new ElementIdResolver(), new SchemaGrounding());

        ToolResult result = toolNamed(ReadToolHandlers.GET_ELEMENT_CONFIG)
                .execute(args("element_id", "Test Plan"));
        assertTrue(result.isSuccess(), result.getMessage());
        assertTrue(result.getData().contains("TestPlan.user_define_classpath = " + classpath + "\n"),
                result.getData());
    }

    @Test
    void getTreeState_defaultDepth_includesAllNodes() {
        ToolResult r = toolNamed(ReadToolHandlers.GET_TREE_STATE).execute(Collections.emptyMap());
        assertTrue(r.isSuccess());
        assertTrue(r.getData().contains("Test Plan/Thread Group/HTTP Request"));
    }

    @Test
    void getTreeState_depthOne_hidesDeepNodes() {
        ToolResult r = toolNamed(ReadToolHandlers.GET_TREE_STATE).execute(args("depth", 1));
        assertTrue(r.isSuccess());
        assertFalse(r.getData().contains("HTTP Request"));
        assertTrue(r.getData().contains("hidden"));
    }

    @Test
    void getTreeState_noTestPlan_returnsError() {
        ReadToolHandlers empty = new ReadToolHandlers(() -> null, new ElementIdResolver(), new SchemaGrounding());
        ToolResult r = empty.tools().get(0).execute(Collections.emptyMap());
        assertFalse(r.isSuccess());
        assertEquals(ReadToolHandlers.ERR_NO_TEST_PLAN, r.getErrorCode());
    }

    @Test
    void getElementConfig_returnsProperties() {
        ToolResult r = toolNamed(ReadToolHandlers.GET_ELEMENT_CONFIG)
                .execute(args("element_id", "Test Plan/Thread Group/HTTP Request"));
        assertTrue(r.isSuccess());
        assertTrue(r.getData().contains("HTTPSampler.domain = example.com"));
    }

    @Test
    void getElementConfig_acceptsCopiedIdWithRedundantFirstIndex() {
        ToolResult r = toolNamed(ReadToolHandlers.GET_ELEMENT_CONFIG)
                .execute(args("element_id", " id=/Test Plan/Thread Group/HTTP Request[1]/ "));
        assertTrue(r.isSuccess(), r.getMessage());
        assertTrue(r.getData().contains("id=Test Plan/Thread Group/HTTP Request\n"));
        assertTrue(r.getData().contains("HTTPSampler.domain = example.com"));
    }

    @Test
    void getElementConfig_unknownId_returnsNotFound() {
        ToolResult r = toolNamed(ReadToolHandlers.GET_ELEMENT_CONFIG).execute(args("element_id", "Test Plan/Nope"));
        assertFalse(r.isSuccess());
        assertEquals(ReadToolHandlers.ERR_ELEMENT_NOT_FOUND, r.getErrorCode());
        assertTrue(r.getMessage().contains("get_tree_state with depth=-1"));
        assertTrue(r.getMessage().contains("get_element_children"));
        assertTrue(r.getMessage().contains("[n] indices"));
    }

    @Test
    void getElementChildren_listsChildrenWithIds() {
        ToolResult r = toolNamed(ReadToolHandlers.GET_ELEMENT_CHILDREN).execute(args("element_id", "Test Plan"));
        assertTrue(r.isSuccess());
        assertTrue(r.getData().contains("Thread Group"));
        assertTrue(r.getData().contains("id=Test Plan/Thread Group"));
    }

    @Test
    void getElementChildren_leafNode_reportsNoChildren() {
        ToolResult r = toolNamed(ReadToolHandlers.GET_ELEMENT_CHILDREN)
                .execute(args("element_id", "Test Plan/Thread Group/HTTP Request"));
        assertTrue(r.isSuccess());
        assertEquals("No children.", r.getData());
    }

    @Test
    void getElementSchema_knownType_succeeds() {
        ToolResult r = toolNamed(ReadToolHandlers.GET_ELEMENT_SCHEMA).execute(args("element_type", "HTTPSamplerProxy"));
        assertTrue(r.isSuccess());
        assertTrue(r.getData().contains("HTTPSamplerProxy"));
    }

    @Test
    void getElementSchema_qualifiedClassNameAndListGuidance() {
        ToolResult r = toolNamed(ReadToolHandlers.GET_ELEMENT_SCHEMA)
                .execute(args("element_type", "org.apache.jmeter.assertions.ResponseAssertion"));
        assertTrue(r.isSuccess(), r.getMessage());
        assertTrue(r.getData().contains("set_property_list"));
        assertTrue(r.getData().contains("Use update_element_property for scalar values only"));
    }

    @Test
    void getElementSchema_unknownType_returnsError() {
        ToolResult r = toolNamed(ReadToolHandlers.GET_ELEMENT_SCHEMA).execute(args("element_type", "Nope"));
        assertFalse(r.isSuccess());
        assertEquals(ReadToolHandlers.ERR_UNKNOWN_ELEMENT_TYPE, r.getErrorCode());
        assertTrue(r.getMessage().contains("get_element_config"));
    }
}
