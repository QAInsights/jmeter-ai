package org.qainsights.jmeter.ai.service.firstrun;

import java.util.List;
import java.util.Map;

import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.agent.jmeter.EdtExecutor;
import org.qainsights.jmeter.ai.agent.jmeter.ElementIdResolver;
import org.qainsights.jmeter.ai.agent.jmeter.JavaSamplerClients;
import org.qainsights.jmeter.ai.agent.jmeter.PropertyListUpdater;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunSummary;
import org.qainsights.jmeter.ai.agent.schema.SchemaGrounding;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.handlers.AddElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.SetPropertyListHandler;

import static org.junit.jupiter.api.Assertions.*;

class FirstRunToolsTest {

    @BeforeAll
    static void initJMeter() {
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties("nonexistent.properties");
        }
    }

    @Test
    void createRegistryRejectsNullScopedRunner() {
        assertThrows(NullPointerException.class, () -> FirstRunTools.createRegistry(null, summary -> { }));
    }

    @Test
    void registryBlocksDisallowedElementTypesAndScriptFunctions() {
        ToolRegistry registry = FirstRunTools.createRegistry(
                timeout -> TestRunSummary.of(List.of(), false, 10L),
                summary -> { });

        Tool add = registry.get("add_element");
        assertNotNull(add);

        ToolResult jsrResult = add.execute(Map.of(
                "element_type", "JSR223Sampler",
                "parent_id", "Test Plan/Thread Group"));
        assertFalse(jsrResult.isSuccess());
        assertEquals(FirstRunTools.ERR_DISALLOWED_ELEMENT_TYPE, jsrResult.getErrorCode());

        ToolResult osResult = add.execute(Map.of(
                "element_type", "SystemSampler",
                "parent_id", "Test Plan/Thread Group"));
        assertFalse(osResult.isSuccess());
        assertEquals(FirstRunTools.ERR_DISALLOWED_ELEMENT_TYPE, osResult.getErrorCode());

        Tool update = registry.get("update_element_property");
        assertNotNull(update);
        ToolResult fnResult = update.execute(Map.of(
                "element_id", "Test Plan/Thread Group/HTTP Request",
                "property", "HTTPSampler.path",
                "value", "/search?q=${__groovy(Runtime.getRuntime())}"));
        assertFalse(fnResult.isSuccess());
        assertEquals(FirstRunTools.ERR_DISALLOWED_FUNCTION, fnResult.getErrorCode());
        ToolResult classpathResult = update.execute(Map.of(
                "element_id", "Test Plan", "property", "TestPlan.user_classpath", "value", "/custom.jar"));
        assertEquals(FirstRunTools.ERR_DISALLOWED_ELEMENT_TYPE, classpathResult.getErrorCode());

        Tool setList = registry.get(SetPropertyListHandler.SET_PROPERTY_LIST);
        assertNotNull(setList);
        ToolResult nestedFnResult = setList.execute(Map.of(
                "element_id", "Test Plan/Thread Group/HTTP Request/Response Assertion",
                "property", "Asserion.test_strings",
                "values", List.of("${ __jexl3(1+1)}")));
        assertFalse(nestedFnResult.isSuccess());
        assertEquals(FirstRunTools.ERR_DISALLOWED_FUNCTION, nestedFnResult.getErrorCode());
    }

    @Test
    void extraInstructionsMatchAddElementConfigAndAllowSafeTypes() {
        String instructions = FirstRunTools.buildExtraInstructions(FirstRunTarget.demoTarget(), true);
        assertTrue(instructions.contains("add_element.config"));
        assertTrue(instructions.contains("'Asserion.test_strings': ['2[0-9][0-9]']"));
        assertTrue(instructions.contains("Assertion.test_type='1' (Matches)"));
        assertTrue(instructions.contains("Expected a 2xx response code"));
        assertFalse(instructions.contains("property_name="));

        SchemaGrounding schema = new SchemaGrounding();
        assertTrue(FirstRunTools.isAllowedElementType("ThreadGroup", schema));
        assertTrue(FirstRunTools.isAllowedElementType("HTTPSamplerProxy", schema));
        assertTrue(FirstRunTools.isAllowedElementType("ResponseAssertion", schema));
        assertTrue(FirstRunTools.isAllowedElementType("HeaderManager", schema));
        assertTrue(FirstRunTools.isAllowedElementType("ViewResultsTree", schema));
        assertTrue(FirstRunTools.isAllowedElementType("SummaryReport", schema));
        assertFalse(FirstRunTools.isAllowedElementType("JSR223PostProcessor", schema));
        assertFalse(FirstRunTools.isAllowedElementType("BeanShellSampler", schema));
    }

    @Test
    void guardedAddElementStillPermitsSafeHttpSampler() {
        JMeterTreeModel model = new JMeterTreeModel();
        JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
        JMeterTreeNode planNode = (JMeterTreeNode) root.getChildAt(0);
        ThreadGroup tg = new ThreadGroup();
        tg.setName("Guided First Run - jmeter.ai");
        tg.setSamplerController(new LoopController());
        JMeterTreeNode tgNode = new JMeterTreeNode(tg, model);
        model.insertNodeInto(tgNode, planNode, 0);

        AddElementHandler rawAdd = new AddElementHandler(
                () -> root,
                new ElementIdResolver(),
                new SchemaGrounding(),
                (parent, alias, name) -> new HTTPSamplerProxy(),
                (parent, element) -> {
                    JMeterTreeNode child = new JMeterTreeNode(element, model);
                    model.insertNodeInto(child, parent, 0);
                    return child;
                }, JavaSamplerClients::configure, EdtExecutor.direct());
        ToolResult ok = rawAdd.tool().execute(Map.of(
                "element_type", "HTTPSamplerProxy",
                "parent_id", new ElementIdResolver().idOf(tgNode)));
        assertTrue(ok.isSuccess(), String.valueOf(ok.getErrorCode()) + " " + ok.getMessage());
    }

    @Test
    void isInsideExcludedGroupDetectsPreExistingGroupAndDescendants() {
        JMeterTreeModel model = new JMeterTreeModel();
        JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
        JMeterTreeNode planNode = (JMeterTreeNode) root.getChildAt(0);

        ThreadGroup existingTg = new ThreadGroup();
        existingTg.setName("Existing");
        JMeterTreeNode existingTgNode = new JMeterTreeNode(existingTg, model);
        model.insertNodeInto(existingTgNode, planNode, 0);

        JMeterTreeNode existingSampler = new JMeterTreeNode(new HTTPSamplerProxy(), model);
        model.insertNodeInto(existingSampler, existingTgNode, 0);

        ThreadGroup newTg = new ThreadGroup();
        newTg.setName("Guided");
        JMeterTreeNode newTgNode = new JMeterTreeNode(newTg, model);
        model.insertNodeInto(newTgNode, planNode, 1);

        var excluded = java.util.Set.of(existingTgNode);
        assertTrue(FirstRunTools.isInsideExcludedGroup(existingTgNode, excluded));
        assertTrue(FirstRunTools.isInsideExcludedGroup(existingSampler, excluded));
        assertFalse(FirstRunTools.isInsideExcludedGroup(newTgNode, excluded));
        assertFalse(FirstRunTools.isInsideExcludedGroup(planNode, excluded));
    }
}
