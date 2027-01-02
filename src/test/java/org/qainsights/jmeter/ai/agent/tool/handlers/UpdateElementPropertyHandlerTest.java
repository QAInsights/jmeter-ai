package org.qainsights.jmeter.ai.agent.tool.handlers;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.jmeter.assertions.ResponseAssertion;
import org.apache.jmeter.assertions.SizeAssertion;
import org.apache.jmeter.config.CSVDataSet;
import org.apache.jmeter.config.ConfigTestElement;
import org.apache.jmeter.control.IfController;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.config.gui.HttpDefaultsGui;
import org.apache.jmeter.protocol.http.control.gui.HttpTestSampleGui;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.property.BooleanProperty;
import org.apache.jmeter.testelement.property.NullProperty;
import org.apache.jmeter.testelement.property.StringProperty;
import org.apache.jmeter.threads.ThreadGroup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.agent.jmeter.EdtExecutor;
import org.qainsights.jmeter.ai.agent.jmeter.ElementIdResolver;
import org.qainsights.jmeter.ai.agent.jmeter.JMeterTreeMutator;
import org.qainsights.jmeter.ai.agent.jmeter.PropertyUpdater;
import org.qainsights.jmeter.ai.agent.tool.JsonSchemaMapper;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolExecutor;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** Unit tests for {@link UpdateElementPropertyHandler} using an in-memory tree and fake updater. */
class UpdateElementPropertyHandlerTest {

    /** Records the last update and toggles success. */
    private static final class FakeUpdater implements PropertyUpdater {
        JMeterTreeNode lastNode;
        String lastProperty;
        String lastValue;
        boolean succeed = true;

        @Override
        public boolean update(JMeterTreeNode node, String property, String value) {
            this.lastNode = node;
            this.lastProperty = property;
            this.lastValue = value;
            return succeed;
        }
    }

    private static JMeterTreeNode node(String name) {
        ConfigTestElement element = new ConfigTestElement();
        element.setName(name);
        return new JMeterTreeNode(element, null);
    }

    private JMeterTreeNode root;
    private JMeterTreeNode httpRequest;
    private JMeterTreeNode realThreadGroup;
    private FakeUpdater updater;
    private Tool tool;

    @BeforeEach
    void setUp() {
        root = node("Test Plan");
        JMeterTreeNode threadGroup = node("Thread Group");
        httpRequest = node("HTTP Request");
        root.add(threadGroup);
        threadGroup.add(httpRequest);
        ThreadGroup element = new ThreadGroup();
        element.setName("Real Thread Group");
        LoopController controller = new LoopController();
        controller.setLoops(1);
        element.setSamplerController(controller);
        realThreadGroup = new JMeterTreeNode(element, null);
        root.add(realThreadGroup);
        CSVDataSet csv = new CSVDataSet();
        csv.setName("Users CSV");
        root.add(new JMeterTreeNode(csv, null));
        // Mirror JMeter: the real Test Plan is the child of an internal wrapper root.
        JMeterTreeNode wrapperRoot = new JMeterTreeNode();
        wrapperRoot.add(root);
        updater = new FakeUpdater();
        tool = new UpdateElementPropertyHandler(() -> wrapperRoot, new ElementIdResolver(), updater).tool();
    }

    private static Map<String, Object> args(Object id, Object property, Object value) {
        Map<String, Object> map = new HashMap<>();
        map.put("element_id", id);
        map.put("property", property);
        map.put("value", value);
        return map;
    }

    @Test
    void spec_declaresThreeRequiredParameters() {
        assertEquals(UpdateElementPropertyHandler.UPDATE_ELEMENT_PROPERTY, tool.getSpec().getName());
        assertEquals(3, tool.getSpec().getRequiredParameters().size());
        Map<?, ?> value = (Map<?, ?>) JsonSchemaMapper.properties(tool.getSpec()).get("value");
        assertEquals(List.of("string", "null"), value.get("type"));
        assertTrue(JsonSchemaMapper.required(tool.getSpec()).contains("value"));
    }

    @Test
    void update_validRequest_delegatesAndReportsSuccess() {
        ToolResult r = tool.execute(
                args("Test Plan/Thread Group/HTTP Request", "HTTPSampler.path", "/login"));
        assertTrue(r.isSuccess());
        assertSame(httpRequest, updater.lastNode);
        assertEquals("HTTPSampler.path", updater.lastProperty);
        assertEquals("/login", updater.lastValue);
        assertTrue(r.getData().contains("HTTPSampler.path"));
    }

    @Test
    void update_emptyValue_isAllowedAndPassedThrough() {
        ToolResult r = tool.execute(args("Test Plan/Thread Group/HTTP Request", "HTTPSampler.path", ""));
        assertTrue(r.isSuccess());
        assertEquals("", updater.lastValue);
    }

    @Test
    void update_explicitNullClearsTextButMissingValueIsStillRejected() {
        var arguments = args("id=Test Plan/Thread Group/HTTP Request", "HTTPSampler.path", null);
        assertNull(ToolExecutor.validateRequiredArguments(tool, arguments));
        ToolResult result = tool.execute(arguments);
        assertTrue(result.isSuccess(), result.getMessage());
        assertEquals("", updater.lastValue);
        arguments.remove("value");
        assertEquals(ToolExecutor.ERR_MISSING_PARAMETER,
                ToolExecutor.validateRequiredArguments(tool, arguments).getErrorCode());
    }

    @Test
    void update_nullCannotClearRequiredNumericProperty() {
        JMeterTreeModel model = mock(JMeterTreeModel.class);
        ToolResult result = realTool(model).execute(args("Test Plan/Real Thread Group", LoopController.LOOPS, null));
        assertEquals(UpdateElementPropertyHandler.ERR_INVALID_PROPERTY, result.getErrorCode());
        assertTrue(result.getMessage().contains("Cannot clear"), result.getMessage());
        verifyNoInteractions(model);
    }

    @Test
    void update_blankSizeAssertionThresholdDoesNotChangeItsStringProperty() {
        SizeAssertion assertion = new SizeAssertion();
        assertion.setName("Check size");
        String key = "SizeAssertion.size";
        assertion.setProperty(key, "128");
        root.add(new JMeterTreeNode(assertion, null));
        JMeterTreeModel model = mock(JMeterTreeModel.class);
        Tool realTool = realTool(model);

        for (String value : new String[]{null, "   "}) {
            ToolResult result = realTool.execute(args("Test Plan/Check size", key, value));
            assertEquals(UpdateElementPropertyHandler.ERR_INVALID_PROPERTY, result.getErrorCode());
            assertTrue(result.getMessage().contains("Cannot clear " + key), result.getMessage());
        }
        assertEquals("128", assertion.getPropertyAsString(key));
        verifyNoInteractions(model);
    }

    @Test
    void update_blankProperty_returnsInvalidPropertyError() {
        ToolResult r = tool.execute(args("Test Plan/Thread Group/HTTP Request", "   ", "x"));
        assertFalse(r.isSuccess());
        assertEquals(UpdateElementPropertyHandler.ERR_INVALID_PROPERTY, r.getErrorCode());
    }

    @Test
    void update_elementNotFound_returnsError() {
        ToolResult r = tool.execute(args("Test Plan/Missing", "HTTPSampler.path", "/x"));
        assertFalse(r.isSuccess());
        assertEquals(UpdateElementPropertyHandler.ERR_ELEMENT_NOT_FOUND, r.getErrorCode());
        assertTrue(r.getMessage().contains("get_tree_state with depth=-1"));
        assertTrue(r.getMessage().contains("get_element_children"));
        assertTrue(r.getMessage().contains("[n] indices"));
    }

    @Test
    void update_noTestPlan_returnsError() {
        Tool noPlan = new UpdateElementPropertyHandler(() -> null, new ElementIdResolver(), updater).tool();
        ToolResult r = noPlan.execute(args("Test Plan", "HTTPSampler.path", "/x"));
        assertFalse(r.isSuccess());
        assertEquals(UpdateElementPropertyHandler.ERR_NO_TEST_PLAN, r.getErrorCode());
    }

    @Test
    void update_whenUpdaterFails_returnsUpdateFailedError() {
        updater.succeed = false;
        ToolResult r = tool.execute(
                args("Test Plan/Thread Group/HTTP Request", "HTTPSampler.path", "/x"));
        assertFalse(r.isSuccess());
        assertEquals(UpdateElementPropertyHandler.ERR_UPDATE_FAILED, r.getErrorCode());
    }

    @Test
    void update_unknownThreadGroupLoops_returnsHintWithoutUpdating() {
        ToolResult r = tool.execute(args("Test Plan/Real Thread Group", "ThreadGroup.loops", "2"));

        assertFalse(r.isSuccess());
        assertEquals(UpdateElementPropertyHandler.ERR_INVALID_PROPERTY, r.getErrorCode());
        assertTrue(r.getMessage().contains("LoopController.loops"));
        assertNull(updater.lastNode);
    }

    @Test
    void update_nestedLoopControllerProperty_delegatesToUpdater() {
        ToolResult r = tool.execute(args("Test Plan/Real Thread Group", "LoopController.loops", "2"));

        assertTrue(r.isSuccess());
        assertSame(realThreadGroup, updater.lastNode);
        assertEquals("LoopController.loops", updater.lastProperty);
    }

    @Test
    void update_knownCaseInsensitiveScalarKey_delegatesWithCanonicalKey() {
        ToolResult r = tool.execute(args("Test Plan/Real Thread Group", "threadgroup.NUM_THREADS", 3));

        assertTrue(r.isSuccess(), r.getMessage());
        assertSame(realThreadGroup, updater.lastNode);
        assertEquals("ThreadGroup.num_threads", updater.lastProperty);
        assertEquals("3", updater.lastValue);
    }

    @Test
    void update_listPropertiesRedirectToTheirToolsWithoutMutating() {
        ResponseAssertion assertion = new ResponseAssertion();
        assertion.setName("Assertion");
        root.add(new JMeterTreeNode(assertion, null));
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setName("Sampler");
        root.add(new JMeterTreeNode(sampler, null));

        ToolResult flat = tool.execute(args("Test Plan/Assertion", "Assertion.test_strings", List.of("200")));
        assertFalse(flat.isSuccess());
        assertTrue(flat.getMessage().contains("set_property_list") && flat.getMessage().contains("Asserion.test_strings"),
                flat.getMessage());
        ToolResult structured = tool.execute(args("Test Plan/Sampler", "HTTPsampler.Arguments", List.of()));
        assertFalse(structured.isSuccess());
        assertTrue(structured.getMessage().contains("set_structured_property_list"), structured.getMessage());
        ToolResult scalar = tool.execute(args("Test Plan/Sampler", "HTTPSampler.path", List.of("/x")));
        assertFalse(scalar.isSuccess());
        assertTrue(scalar.getMessage().contains("must be a scalar"), scalar.getMessage());
        assertNull(updater.lastNode);
    }

    @Test
    void update_invalidBooleanReturnsUsefulErrorWithoutChangingTheElement() {
        String key = "IfController.useExpression";
        IfController controller = new IfController();
        controller.setName("Check flag");
        controller.setUseExpression(true);
        root.add(new JMeterTreeNode(controller, null));
        JMeterTreeModel model = mock(JMeterTreeModel.class);
        JMeterTreeMutator mutator = new JMeterTreeMutator(EdtExecutor.direct());
        Tool realTool = new UpdateElementPropertyHandler(() -> (JMeterTreeNode) root.getParent(),
                new ElementIdResolver(),
                (node, property, value) -> mutator.updatePropertyOrThrow(model, node, property, value)).tool();

        ToolResult result = realTool.execute(args("Test Plan/Check flag", key, "yes"));

        assertFalse(result.isSuccess());
        assertEquals(UpdateElementPropertyHandler.ERR_INVALID_PROPERTY, result.getErrorCode());
        assertEquals("Invalid value 'yes' for IfController.useExpression. Expected true or false.",
                result.getMessage());
        assertTrue(controller.isUseExpression());
        verifyNoInteractions(model);
    }

    @Test
    void update_absentContinueForeverStillTargetsTheNestedLoopController() {
        String key = "LoopController.continue_forever";
        ThreadGroup group = (ThreadGroup) realThreadGroup.getTestElement();
        LoopController controller = (LoopController) group.getSamplerController();
        controller.removeProperty(key);
        JMeterTreeModel model = mock(JMeterTreeModel.class);
        ToolResult result = realTool(model).execute(args("Test Plan/Real Thread Group", key, "false"));

        assertTrue(result.isSuccess(), result.getMessage());
        assertInstanceOf(BooleanProperty.class, controller.getProperty(key));
        assertFalse(controller.getPropertyAsBoolean(key));
        assertInstanceOf(NullProperty.class, group.getProperty(key));
    }

    private Tool realTool(JMeterTreeModel model) {
        JMeterTreeMutator mutator = new JMeterTreeMutator(EdtExecutor.direct());
        return new UpdateElementPropertyHandler(() -> (JMeterTreeNode) root.getParent(), new ElementIdResolver(),
                (node, property, value) -> mutator.updatePropertyOrThrow(model, node, property, value)).tool();
    }

    @Test
    void update_blankRequiredScalarsReturnsInvalidPropertyAndKeepsExistingValues() {
        String continueForever = "LoopController.continue_forever";
        String operator = "SizeAssertion.operator";
        String groupId = "Test Plan/Real Thread Group";
        ThreadGroup group = (ThreadGroup) realThreadGroup.getTestElement();
        LoopController controller = (LoopController) group.getSamplerController();
        controller.setProperty(continueForever, true);
        group.setDuration(60L);
        SizeAssertion assertion = new SizeAssertion();
        assertion.setName("Check size");
        assertion.setCompOper(SizeAssertion.EQUAL);
        root.add(new JMeterTreeNode(assertion, null));

        JMeterTreeModel model = mock(JMeterTreeModel.class);
        Tool realTool = realTool(model);
        assertCannotClear(realTool, groupId, continueForever);
        assertCannotClear(realTool, groupId, LoopController.LOOPS);
        assertCannotClear(realTool, groupId, ThreadGroup.DURATION);
        assertCannotClear(realTool, "Test Plan/Check size", operator);

        assertTrue(controller.getPropertyAsBoolean(continueForever));
        assertEquals(1, controller.getPropertyAsInt(LoopController.LOOPS));
        assertEquals(60L, group.getDuration());
        assertEquals(SizeAssertion.EQUAL, assertion.getCompOper());
        verifyNoInteractions(model);
    }

    private static void assertCannotClear(Tool tool, String id, String key) {
        ToolResult result = tool.execute(args(id, key, ""));
        assertFalse(result.isSuccess());
        assertEquals(UpdateElementPropertyHandler.ERR_INVALID_PROPERTY, result.getErrorCode());
        assertTrue(result.getMessage().startsWith("Cannot clear " + key + " with a blank value."),
                result.getMessage());
    }

    @Test
    void update_httpPortsRejectMalformedLiteralsButAcceptExpressionsAndBlank() {
        TestElement sampler = new HttpTestSampleGui().createTestElement();
        TestElement defaults = new HttpDefaultsGui().createTestElement();
        sampler.setName("Sampler");
        defaults.setName("Defaults");
        Tool realTool = realTool(mock(JMeterTreeModel.class));
        String key = HTTPSamplerBase.PORT;
        for (TestElement element : List.of(sampler, defaults)) {
            root.add(new JMeterTreeNode(element, null));
            String id = "Test Plan/" + element.getName();
            assertTrue(realTool.execute(args(id, key, "8080")).isSuccess());
            ToolResult invalid = realTool.execute(args(id, key, "8080/tcp"));
            assertEquals(UpdateElementPropertyHandler.ERR_INVALID_PROPERTY, invalid.getErrorCode());
            assertTrue(invalid.getMessage().contains("Expected a numeric port or a JMeter expression."),
                    invalid.getMessage());
            assertEquals("8080", element.getPropertyAsString(key));

            assertTrue(realTool.execute(args(id, key, "${port}")).isSuccess());
            assertInstanceOf(StringProperty.class, element.getProperty(key));
            assertEquals("${port}", element.getPropertyAsString(key));
            assertTrue(realTool.execute(args(id, key, "")).isSuccess());
            assertInstanceOf(NullProperty.class, element.getProperty(key));
        }
    }

    @Test
    void update_catalogPropertyAbsentOnThreadGroup_delegatesToUpdater() {
        ToolResult r = tool.execute(args("Test Plan/Real Thread Group", "ThreadGroup.num_threads", "2"));

        assertTrue(r.isSuccess());
        assertSame(realThreadGroup, updater.lastNode);
        assertEquals("ThreadGroup.num_threads", updater.lastProperty);
    }

    @Test
    void update_brandNewConfigProperty_stillDelegatesToUpdater() {
        ToolResult r = tool.execute(
                args("Test Plan/Thread Group/HTTP Request", "some.brand_new_key", "value"));

        assertTrue(r.isSuccess());
        assertSame(httpRequest, updater.lastNode);
        assertEquals("some.brand_new_key", updater.lastProperty);
    }

    @Test
    void update_csvShareModeOutsideAllowedLiterals_returnsHintWithoutUpdating() {
        ToolResult r = tool.execute(args("Test Plan/Users CSV", "shareMode", "share mode"));

        assertFalse(r.isSuccess());
        assertTrue(r.getMessage().contains("shareMode.all, shareMode.group, shareMode.thread"), r.getMessage());
        assertNull(updater.lastProperty);
    }

    @Test
    void update_csvShareModeLiteral_delegatesToUpdater() {
        ToolResult r = tool.execute(args("Test Plan/Users CSV", "shareMode", "shareMode.group"));

        assertTrue(r.isSuccess());
        assertEquals("shareMode.group", updater.lastValue);
    }
}
