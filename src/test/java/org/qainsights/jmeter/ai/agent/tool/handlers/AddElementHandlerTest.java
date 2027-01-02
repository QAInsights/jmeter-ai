package org.qainsights.jmeter.ai.agent.tool.handlers;

import java.util.HashMap;
import java.util.Map;

import org.apache.jmeter.assertions.ResponseAssertion;
import org.apache.jmeter.config.ConfigTestElement;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.agent.jmeter.EdtExecutor;
import org.qainsights.jmeter.ai.agent.jmeter.ElementIdResolver;
import org.qainsights.jmeter.ai.agent.jmeter.JavaSamplerClients;
import org.qainsights.jmeter.ai.agent.schema.SchemaGrounding;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;

import static org.junit.jupiter.api.Assertions.*;

/** Unit tests for {@link AddElementHandler} using an in-memory tree and fake adder. */
class AddElementHandlerTest {

    /** Records the last call and, when enabled, attaches a real child so ids resolve. */
    private static final class FakeAdder {
        JMeterTreeNode lastParent;
        String lastAlias;
        String lastName;
        boolean succeed = true;

        TestElement create(JMeterTreeNode parent, String addAlias, String name) {
            this.lastParent = parent;
            this.lastAlias = addAlias;
            this.lastName = name;
            return "regexuserparameters".equals(addAlias)
                    ? new org.apache.jmeter.protocol.http.modifier.RegExUserParameters()
                    : node(name == null ? addAlias : name).getTestElement();
        }

        JMeterTreeNode insert(JMeterTreeNode parent, TestElement element) {
            if (!succeed) {
                return null;
            }
            JMeterTreeNode child = new JMeterTreeNode(element, null);
            parent.add(child);
            return child;
        }
    }

    private static JMeterTreeNode node(String name) {
        ConfigTestElement element = new ConfigTestElement();
        element.setName(name);
        return new JMeterTreeNode(element, null);
    }

    private JMeterTreeNode root;
    private FakeAdder adder;
    private AddElementHandler handler;
    private Tool tool;

    @BeforeEach
    void setUp() {
        root = node("Test Plan");
        root.add(node("Thread Group"));
        // Mirror JMeter: the real Test Plan is the child of an internal wrapper root.
        JMeterTreeNode wrapperRoot = new JMeterTreeNode();
        wrapperRoot.add(root);
        adder = new FakeAdder();
        handler = new AddElementHandler(() -> wrapperRoot, new ElementIdResolver(), new SchemaGrounding(),
                adder::create, adder::insert, JavaSamplerClients::configure, EdtExecutor.direct());
        tool = handler.tool();
    }

    private static Map<String, Object> args(Object type, Object parentId, Object name) {
        Map<String, Object> map = new HashMap<>();
        map.put("element_type", type);
        map.put("parent_id", parentId);
        if (name != null) {
            map.put("name", name);
        }
        return map;
    }

    @Test
    void spec_declaresNameAndRequiredParameters() {
        assertEquals(AddElementHandler.ADD_ELEMENT, tool.getSpec().getName());
        assertEquals(2, tool.getSpec().getRequiredParameters().size());
    }

    @Test
    void add_validRequest_delegatesWithAliasAndReturnsNewId() {
        ToolResult r = tool.execute(args("HTTPSamplerProxy", "Test Plan/Thread Group", "Login"));
        assertTrue(r.isSuccess());
        assertEquals("httpsampler", adder.lastAlias);
        assertEquals("Login", adder.lastName);
        assertSame(root.getChildAt(0), adder.lastParent);
        assertTrue(r.getData().contains("Test Plan/Thread Group/Login"));
    }

    @Test
    void add_regularExpressionUserParametersDisplayName_delegatesWithAlias() {
        var arguments = args("Regular Expression User Parameters", "Test Plan/Thread Group", null);
        arguments.put("config", Map.of("RegExUserParameters.regex_ref_name", "parts",
                "RegExUserParameters.param_names_gr_nr", 1, "RegExUserParameters.param_values_gr_nr", 2));
        ToolResult r = tool.execute(arguments);

        assertTrue(r.isSuccess());
        assertEquals("regexuserparameters", adder.lastAlias);
    }

    @Test
    void add_flowControlActionDisplayName_delegatesWithAlias() {
        ToolResult r = tool.execute(args("Flow Control Action", "Test Plan/Thread Group", null));

        assertTrue(r.isSuccess(), r.getMessage());
        assertEquals("flowcontrolaction", adder.lastAlias);
    }

    @Test
    void add_withoutName_passesNullNameToAdder() {
        ToolResult r = tool.execute(args("ConstantTimer", "Test Plan/Thread Group", null));
        assertTrue(r.isSuccess());
        assertNull(adder.lastName);
    }

    @Test
    void add_blankName_isTreatedAsNull() {
        tool.execute(args("ConstantTimer", "Test Plan/Thread Group", "   "));
        assertNull(adder.lastName);
    }

    @Test
    void add_unknownElementType_returnsError() {
        ToolResult r = tool.execute(args("NotAType", "Test Plan/Thread Group", null));
        assertFalse(r.isSuccess());
        assertEquals(AddElementHandler.ERR_UNKNOWN_ELEMENT_TYPE, r.getErrorCode());
    }

    @Test
    void add_parentNotFound_returnsError() {
        ToolResult r = tool.execute(args("HTTPSamplerProxy", "Test Plan/Missing", null));
        assertFalse(r.isSuccess());
        assertEquals(AddElementHandler.ERR_PARENT_NOT_FOUND, r.getErrorCode());
        assertTrue(r.getMessage().contains("get_tree_state with depth=-1"));
        assertTrue(r.getMessage().contains("get_element_children"));
        assertTrue(r.getMessage().contains("[n] indices"));
    }

    @Test
    void add_nullConfigAndBlankNonJavaClassnameAreOmitted() {
        var arguments = args("ConstantTimer", "Test Plan/Thread Group", null);
        arguments.put("classname", "  ");
        arguments.put("config", null);

        ToolResult result = tool.execute(arguments);
        assertTrue(result.isSuccess(), result.getMessage());
        arguments.put("classname", "not-a-java-sampler");
        assertEquals("invalid_classname", tool.execute(arguments).getErrorCode());
    }

    @Test
    void add_jsonObjectConfigAppliesElementMetadata() {
        var arguments = args("ConstantTimer", "Test Plan/Thread Group", null);
        arguments.put("config", """
                {"TestElement.name":"Pause", "enabled":false, "TestElement.comments":"Before login"}
                """);

        ToolResult result = tool.execute(arguments);
        assertTrue(result.isSuccess(), result.getMessage());
        assertTrue(result.getData().contains("New element id: Test Plan/Thread Group/Pause"));
        var added = ((JMeterTreeNode) adder.lastParent.getChildAt(0)).getTestElement();
        assertEquals("Pause", added.getName());
        assertFalse(added.isEnabled());
        assertEquals("Before login", added.getComment());
    }

    @Test
    void add_configNameAliasesAndEnabledInputsAreValidated() {
        var arguments = args("ConstantTimer", "Test Plan/Thread Group", null);
        for (Object invalid : new Object[]{"[]", "{", "{} {}", "{\"name\":\"x\",\"name\":\"y\"}",
                Map.of("name", "x", "TestElement.name", "y"), Map.of("TestElement.enabled", "maybe"),
                Map.of("comments", "x", TestElement.COMMENTS, "y")}) {
            arguments.put("config", invalid);
            assertEquals(AddElementHandler.ERR_INVALID_CONFIG, tool.execute(arguments).getErrorCode(), invalid.toString());
        }
        assertEquals(0, root.getChildAt(0).getChildCount());
    }

    @Test
    void add_jsonConfigPreservesDecimalResponseAssertionPattern() {
        var assertion = new ResponseAssertion();
        assertion.setName("Response Assertion");
        var assertionTool = new AddElementHandler(() -> (JMeterTreeNode) root.getParent(),
                new ElementIdResolver(), new SchemaGrounding(), (parent, alias, name) -> assertion,
                adder::insert, JavaSamplerClients::configure, EdtExecutor.direct()).tool();
        var arguments = args("Response Assertion", "Test Plan/Thread Group", null);
        arguments.put("config", """
                {"Asserion.test_strings":[1.10]}
                """);

        ToolResult result = assertionTool.execute(arguments);

        assertTrue(result.isSuccess(), result.getMessage());
        assertEquals("1.10", assertion.getTestStrings().get(0).getStringValue());
    }

    @Test
    void add_jsonConfigRejectsNumericMetadataRatherThanCoercingItToText() {
        var arguments = args("ConstantTimer", "Test Plan/Thread Group", null);
        for (String property : new String[]{"name", "comments"}) {
            arguments.put("config", "{\"" + property + "\":123}");
            ToolResult result = tool.execute(arguments);
            assertEquals(AddElementHandler.ERR_INVALID_CONFIG, result.getErrorCode());
            assertTrue(result.getMessage().contains("must be text"), result.getMessage());
        }
        assertEquals(0, root.getChildAt(0).getChildCount());
    }

    @Test
    void add_testPlanAliasesFindOnlyTheSoleRenamedTestPlan() {
        var plan = new TestPlan();
        plan.setName("Renamed Test Plan");
        root.setUserObject(plan);
        for (String id : new String[]{"testplan", "Test Plan"}) {
            ToolResult result = tool.execute(args("ThreadGroup", id, "New Group"));
            assertTrue(result.isSuccess(), result.getMessage());
            assertSame(root, adder.lastParent);
        }
        ((JMeterTreeNode) root.getParent()).add(node("Another child"));
        assertEquals(AddElementHandler.ERR_PARENT_NOT_FOUND,
                tool.execute(args("ThreadGroup", "TestPlan", null)).getErrorCode());
    }

    @Test
    void add_noTestPlan_returnsError() {
        AddElementHandler noPlan = new AddElementHandler(() -> null, new ElementIdResolver(),
                new SchemaGrounding(), adder::create, adder::insert, JavaSamplerClients::configure,
                EdtExecutor.direct());
        ToolResult r = noPlan.tool().execute(args("HTTPSamplerProxy", "Test Plan", null));
        assertFalse(r.isSuccess());
        assertEquals(AddElementHandler.ERR_NO_TEST_PLAN, r.getErrorCode());
    }

    @Test
    void add_whenAdderFails_returnsAddFailedError() {
        adder.succeed = false;
        ToolResult r = tool.execute(args("HTTPSamplerProxy", "Test Plan/Thread Group", null));
        assertFalse(r.isSuccess());
        assertEquals(AddElementHandler.ERR_ADD_FAILED, r.getErrorCode());
        assertTrue(r.getMessage().contains("ThreadGroup, Controller"), r.getMessage());
        assertTrue(r.getMessage().contains("get_tree_state"), r.getMessage());
    }
}
