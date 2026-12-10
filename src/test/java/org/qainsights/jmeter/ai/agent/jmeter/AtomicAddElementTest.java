package org.qainsights.jmeter.ai.agent.jmeter;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.swing.SwingUtilities;
import javax.swing.undo.UndoManager;

import org.apache.jmeter.assertions.ResponseAssertion;
import org.apache.jmeter.control.GenericController;
import org.apache.jmeter.control.ModuleController;
import org.apache.jmeter.extractor.json.jsonpath.JSONPostProcessor;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.UndoHistory;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.modifiers.UserParameters;
import org.apache.jmeter.save.SaveService;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.property.CollectionProperty;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.qainsights.jmeter.ai.agent.schema.SchemaGrounding;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.handlers.AddElementHandler;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AtomicAddElementTest {
    private static final String ADD = AddElementHandler.ADD_ELEMENT;
    private static final SchemaGrounding SCHEMA = new SchemaGrounding();

    @BeforeAll
    static void setup() {
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties("nonexistent.properties");
        }
        assertEquals(58, SCHEMA.all().size());
    }

    static Stream<String> elementTypes() {
        return SCHEMA.all().stream().map(SchemaGrounding.ElementType::getType);
    }

    @ParameterizedTest
    @MethodSource("elementTypes")
    void liveCreatesOnlyValidElements(String type) throws Exception {
        var undoManager = UndoHistory.class.getDeclaredField("manager");
        undoManager.setAccessible(true);
        SwingUtilities.invokeAndWait(() -> {
            Plan plan = new Plan();
            Map<String, Object> config = configFor(type);
            JMeterTreeNode parent = plan.parent(type);
            int before = parent.getChildCount();
            try (var packageStatic = mockStatic(GuiPackage.class);
                 var undoStatic = mockStatic(UndoHistory.class, CALLS_REAL_METHODS)) {
                GuiPackage gui = mock(GuiPackage.class);
                when(gui.getTreeModel()).thenReturn(plan.model);
                packageStatic.when(GuiPackage::getInstance).thenReturn(gui);
                undoStatic.when(UndoHistory::isEnabled).thenReturn(true);
                UndoHistory history = new UndoHistory();
                try {
                    undoManager.set(history, new UndoManager());
                } catch (IllegalAccessException e) {
                    throw new AssertionError(e);
                }
                history.add(plan.model, "before");
                plan.model.addTreeModelListener(history);
                var tool = new AddElementHandler().tool();
                invalid(tool.execute(plan.arguments(type, Map.of("not.a.property", true))));
                if (!config.isEmpty()) {
                    invalid(tool.execute(plan.arguments(type, Map.of())));
                }
                assertEquals(before, parent.getChildCount());
                assertFalse(history.canUndo());
                ok(tool.execute(plan.arguments(type, config)));
                assertEquals(before + 1, parent.getChildCount());
                assertTrue(history.canUndo());
            }
        });
    }

    @ParameterizedTest
    @MethodSource("elementTypes")
    void stagedReviewAndUndoAreAtomic(String type) {
        Plan plan = new Plan();
        JMeterTreeNode parent = plan.parent(type);
        int before = parent.getChildCount();
        Map<String, Object> config = configFor(type);
        var proposal = plan.capture();
        assertNotNull(proposal);
        invalid(proposal.stage(ADD, plan.arguments(type, Map.of("not.a.property", true))));
        if (!config.isEmpty()) {
            invalid(proposal.stage(ADD, plan.arguments(type, Map.of())));
        }
        assertTrue(proposal.review().groups().isEmpty());
        ok(proposal.stage(ADD, plan.arguments(type, config)));
        assertEquals(before, parent.getChildCount());
        var review = proposal.review();
        var approved = review.groups().stream().map(PlanChangeSet.Group::id).collect(Collectors.toSet());
        assertEquals(1, approved.size());
        assertEquals(PlanEditProposal.Status.APPLIED, proposal.commit(review, approved).status());
        assertEquals(before + 1, parent.getChildCount());
        assertTrue(proposal.undo());
        assertEquals(before, parent.getChildCount());
    }

    @Test
    void rejectsJsonMatchNumbersThatJMeterCannotUse() {
        var extractor = new JSONPostProcessor();
        extractor.setMatchNumbers("not-an-integer");
        assertThrows(NumberFormatException.class, () -> extractor.getMatchNumbersAsInt(1));
        extractor.setMatchNumbers("1;2");
        assertThrows(ArrayIndexOutOfBoundsException.class, () -> extractor.getMatchNumbersAsInt(1));

        Plan plan = new Plan();
        var proposal = plan.capture();
        for (String numbers : List.of("not-an-integer", "1;2")) {
            var result = proposal.stage(ADD, plan.arguments("JSONPostProcessor", Map.of(
                    "JSONPostProcessor.referenceNames", "item",
                    "JSONPostProcessor.jsonPathExprs", "$.item",
                    "JSONPostProcessor.match_numbers", numbers)));
            invalid(result);
            assertTrue(result.getMessage().contains("JSONPostProcessor.match_numbers"));
        }
        assertTrue(proposal.review().groups().isEmpty());
        ok(proposal.stage(ADD, plan.arguments("JSONPostProcessor", Map.of(
                "JSONPostProcessor.referenceNames", "one;two",
                "JSONPostProcessor.jsonPathExprs", "$.one;$.two",
                "JSONPostProcessor.defaultValues", "none;none",
                "JSONPostProcessor.match_numbers", "-1;${match}"))));
        ok(proposal.stage(ADD, plan.arguments("JSONPostProcessor", Map.of(
                "JSONPostProcessor.referenceNames", "item",
                "JSONPostProcessor.jsonPathExprs", "$.item",
                "JSONPostProcessor.match_numbers", "${__property(match;a,,1)}"))));
    }

    @Test
    void rejectsUnavailableAndWrongTypeBackendClients() {
        Plan plan = new Plan();
        var proposal = plan.capture();
        for (String classname : List.of("example.MissingBackendClient", String.class.getName())) {
            var result = proposal.stage(ADD, plan.arguments("BackendListener", Map.of(
                    "classname", classname,
                    "arguments", List.of(Map.of("name", "graphiteHost", "value", "localhost")))));
            invalid(result);
            assertTrue(result.getMessage().contains("classname"));
        }
        assertTrue(proposal.review().groups().isEmpty());
        ok(proposal.stage(ADD, plan.arguments("BackendListener", configFor("BackendListener"))));
    }

    @Test
    void moduleRetargetingReplacesCachedSelectionOnApprovalAndUndo() {
        Plan plan = new Plan();
        var root = (JMeterTreeNode) plan.model.getRoot();
        var module = new ModuleController();
        var moduleNode = new JMeterTreeNode(module, plan.model);
        var first = new JMeterTreeNode(new GenericController(), plan.model);
        var second = new JMeterTreeNode(new GenericController(), plan.model);
        moduleNode.setName("Module");
        first.setName("First");
        second.setName("Second");
        plan.model.insertNodeInto(first, plan.group, 0);
        plan.model.insertNodeInto(second, plan.group, 1);
        plan.model.insertNodeInto(moduleNode, plan.group, 2);
        module.setSelectedNode(first);
        var secondPath = Stream.of(second.getPath()).map(node -> ((JMeterTreeNode) node).getName()).toList();
        String property = "ModuleController.node_path";

        assertTrue(JMeterTreeMutator.applyPropertyList(module, property, secondPath));
        module.resolveReplacementSubTree(root);
        assertSame(second, module.getSelectedNode());

        module.setSelectedNode(first);
        var proposal = plan.capture();
        ok(proposal.stage("set_property_list", Map.of("element_id", plan.ids.idOf(moduleNode),
                "property", property, "values", secondPath)));
        assertSame(first, module.getSelectedNode());
        var review = proposal.review();
        assertEquals(PlanEditProposal.Status.APPLIED,
                proposal.commit(review, Set.of(review.groups().get(0).id())).status());
        module.resolveReplacementSubTree(root);
        assertSame(second, module.getSelectedNode());
        assertTrue(proposal.undo());
        module.resolveReplacementSubTree(root);
        assertSame(first, module.getSelectedNode());
    }

    @Test
    void removingUserParameterNamePreservesSurvivingColumnOnApprovalAndUndo() {
        Plan plan = new Plan();
        var parameters = new UserParameters();
        var node = new JMeterTreeNode(parameters, plan.model);
        node.setName("Inputs");
        parameters.setNames(List.of("a", "b", "c"));
        parameters.setThreadLists(List.of(List.of("a1", "b1", "c1"), List.of("a2", "b2", "c2")));
        plan.model.insertNodeInto(node, plan.group, 0);
        var proposal = plan.capture();
        ok(proposal.stage("set_property_list", Map.of("element_id", plan.ids.idOf(node),
                "property", UserParameters.NAMES, "values", List.of("c", "b"))));
        var review = proposal.review();
        assertEquals(PlanEditProposal.Status.APPLIED,
                proposal.commit(review, Set.of(review.groups().get(0).id())).status());
        assertEquals("c", parameters.getNames().get(0).getStringValue());
        assertEquals("b", parameters.getNames().get(1).getStringValue());
        for (int i = 0; i < 2; i++) {
            var row = assertInstanceOf(CollectionProperty.class, parameters.getThreadLists().get(i));
            assertEquals(2, row.size());
            assertEquals("c" + (i + 1), row.get(0).getStringValue());
            assertEquals("b" + (i + 1), row.get(1).getStringValue());
        }
        assertTrue(proposal.undo());
        assertEquals("a", parameters.getNames().get(0).getStringValue());
        var restored = assertInstanceOf(CollectionProperty.class, parameters.getThreadLists().get(0));
        assertEquals("a1", restored.get(0).getStringValue());
        assertEquals("b1", restored.get(1).getStringValue());
        assertEquals("c1", restored.get(2).getStringValue());
    }

    @Test
    void editingUserParameterNamesPreservesAllRetainedDuplicateColumns() {
        var parameters = new UserParameters();
        parameters.setNames(List.of("dup", "remove", "dup"));
        parameters.setThreadLists(List.of(List.of("first", "unused", "second")));
        assertTrue(JMeterTreeMutator.applyPropertyList(parameters, UserParameters.NAMES, List.of("dup", "dup")));
        var row = assertInstanceOf(CollectionProperty.class, parameters.getThreadLists().get(0));
        assertEquals("first", row.get(0).getStringValue());
        assertEquals("second", row.get(1).getStringValue());
    }

    @Test
    void configuredAssertionSurvivesJmxRoundTrip(@TempDir Path temp) throws Exception {
        Path aliases = temp.resolve("saveservice.properties");
        try (var input = getClass().getResourceAsStream("/scalar-saveservice.properties")) {
            Files.copy(input, aliases);
        }
        Files.writeString(aliases, """
                ResponseAssertion=org.apache.jmeter.assertions.ResponseAssertion
                AssertionGui=org.apache.jmeter.assertions.gui.AssertionGui
                collectionProp=org.apache.jmeter.testelement.property.CollectionProperty
                _org.apache.jmeter.save.converters.MultiPropertyConverter=collection
                """, StandardOpenOption.APPEND);
        Path log = temp.resolve("round-trip.log");
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        Process process = new ProcessBuilder(java, "-Dsaveservice_properties=" + aliases,
                "-cp", classpath, getClass().getName(), temp.resolve("assertion.jmx").toString())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS), () -> "JMX round trip timed out; see " + log);
            assertEquals(0, process.exitValue(), Files.readString(log));
        } finally {
            process.destroyForcibly();
        }
    }

    public static void main(String[] args) throws Exception {
        setup();
        Plan plan = new Plan();
        var proposal = plan.capture();
        invalid(proposal.stage(ADD, plan.arguments("ResponseAssertion",
                Map.of("Assertion.test_type", 3, "patterns", List.of("200")))));
        ok(proposal.stage(ADD, plan.arguments("ResponseAssertion", configFor("ResponseAssertion"))));
        var review = proposal.review();
        assertEquals(PlanEditProposal.Status.APPLIED,
                proposal.commit(review, Set.of(review.groups().get(0).id())).status());
        Path file = Path.of(args[0]);
        ElementSaver.writeTree(plan.model.getTestPlan(), file.toFile());
        var saved = SaveService.loadTree(file.toFile());
        var groups = saved.getTree(saved.list().iterator().next());
        var assertions = groups.getTree(groups.list().iterator().next());
        var assertion = assertInstanceOf(ResponseAssertion.class, assertions.list().iterator().next());
        assertEquals("Assertion.response_code", assertion.getTestField());
        assertTrue(assertion.isEqualsType());
        assertEquals("200", assertion.getTestStrings().get(0).getStringValue());
    }

    private static Map<String, Object> configFor(String type) {
        return switch (type) {
            case "JDBCSampler" -> Map.of("dataSource", "pool", "query", "SELECT 1");
            case "JSR223Sampler", "JSR223Timer", "JSR223Assertion", "JSR223PreProcessor",
                    "JSR223PostProcessor" -> Map.of("filename", "example.groovy");
            case "TCPSampler" -> Map.of("TCPSampler.server", "localhost", "TCPSampler.port", "${tcp_port}");
            case "FTPSampler" -> Map.of("FTPSampler.server", "localhost", "FTPSampler.filename", "/example.txt",
                    "FTPSampler.upload", false);
            case "SystemSampler" -> Map.of("SystemSampler.command", "echo");
            case "IfController" -> Map.of("IfController.condition", "${shouldRun}");
            case "ConstantThroughputTimer" -> Map.of("throughput", 120);
            case "ForeachController" -> Map.of("ForeachController.inputVal", "items", "ForeachController.returnVal", "item");
            case "ResponseAssertion" -> Map.of("Assertion.test_field", "Assertion.response_code",
                    "Assertion.test_type", 8, "Assertion.test_strings", List.of("200"));
            case "JSONPathAssertion" -> Map.of("JSON_PATH", "$.result", "JSONVALIDATION", true, "EXPECTED_VALUE", "");
            case "DurationAssertion" -> Map.of("DurationAssertion.duration", "${max_duration}");
            case "SizeAssertion" -> Map.of("SizeAssertion.size", 0);
            case "BackendListener" -> Map.of("arguments", List.of(Map.of("name", "graphiteHost", "value", "localhost")));
            case "CSVDataSet" -> Map.of("filename", "data.csv");
            case "CounterConfig" -> Map.of("CounterConfig.name", "count", "CounterConfig.start", 0, "CounterConfig.incr", 1);
            case "RandomVariableConfig" -> Map.of("variableName", "id", "minimumValue", 0, "maximumValue", 10);
            case "UserParameters" -> Map.of("UserParameters.names", List.of("name"),
                    "UserParameters.thread_values", List.of(Map.of("name", "")));
            case "RegExUserParameters" -> Map.of("RegExUserParameters.regex_ref_name", "parts",
                    "RegExUserParameters.param_names_gr_nr", 1, "RegExUserParameters.param_values_gr_nr", 2);
            case "RegexExtractor" -> Map.of("RegexExtractor.refname", "item", "RegexExtractor.regex", "(.*)",
                    "RegexExtractor.template", "$1$");
            case "XPathExtractor" -> Map.of("XPathExtractor.refname", "item", "XPathExtractor.xpathQuery", "//item");
            case "JSONPostProcessor" -> Map.of("JSONPostProcessor.referenceNames", "item",
                    "JSONPostProcessor.jsonPathExprs", "$.item");
            case "BoundaryExtractor" -> Map.of("BoundaryExtractor.refname", "item",
                    "BoundaryExtractor.lboundary", "", "BoundaryExtractor.rboundary", "]");
            case "HtmlExtractor" -> Map.of("HtmlExtractor.refname", "item", "HtmlExtractor.expr", ".item",
                    "HtmlExtractor.attribute", "");
            default -> Map.of();
        };
    }

    private static void ok(ToolResult result) {
        assertTrue(result.isSuccess(), result.getMessage());
    }

    private static void invalid(ToolResult result) {
        assertFalse(result.isSuccess());
        assertEquals(AddElementHandler.ERR_INVALID_CONFIG, result.getErrorCode(), result.getMessage());
    }

    private static final class Plan {
        final JMeterTreeModel model = new JMeterTreeModel(new Object());
        final JMeterTreeNode plan = (JMeterTreeNode) ((JMeterTreeNode) model.getRoot()).getChildAt(0);
        final JMeterTreeNode group = new JMeterTreeNode(new ThreadGroup(), model);
        final ElementIdResolver ids = new ElementIdResolver();

        Plan() {
            plan.setName("Test Plan");
            plan.getTestElement().setProperty(TestPlan.GUI_CLASS, "org.apache.jmeter.control.gui.TestPlanGui");
            group.setName("Users");
            group.getTestElement().setProperty(ThreadGroup.GUI_CLASS, "org.apache.jmeter.threads.gui.ThreadGroupGui");
            model.insertNodeInto(group, plan, 0);
        }

        JMeterTreeNode parent(String type) {
            return "ThreadGroup".equals(type) ? plan : group;
        }

        Map<String, Object> arguments(String type, Map<String, Object> config) {
            return Map.of("element_type", type, "parent_id", ids.idOf(parent(type)), "config", config);
        }

        PlanEditProposal capture() {
            return PlanEditProposal.capture(EdtExecutor.direct(),
                    () -> new PlanEditProposal.LivePlan(model, model, null, () -> { }, () -> { }));
        }
    }
}
