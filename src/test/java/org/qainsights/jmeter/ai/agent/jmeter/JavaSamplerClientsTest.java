package org.qainsights.jmeter.ai.agent.jmeter;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

import javax.swing.SwingUtilities;
import javax.tools.ToolProvider;

import org.apache.jmeter.control.gui.TestPlanGui;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.java.sampler.AbstractJavaSamplerClient;
import org.apache.jmeter.protocol.java.sampler.JavaSampler;
import org.apache.jmeter.protocol.java.sampler.JavaSamplerContext;
import org.apache.jmeter.protocol.java.test.SleepTest;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.save.SaveService;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.threads.gui.ThreadGroupGui;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jorphan.collections.HashTree;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.handlers.AddElementHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ReadToolHandlers;
import org.qainsights.jmeter.ai.agent.tool.handlers.UpdateElementPropertyHandler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class JavaSamplerClientsTest {
    private static final String CUSTOM = "fixture.CustomClient";
    private static final String INITIALIZED = "featherwand.java-client-initialized";
    private static final String CLASSPATH = JavaSamplerClients.TEST_PLAN_CLASSPATH;
    private static final String ADD = AddElementHandler.ADD_ELEMENT;
    private static final String UPDATE = UpdateElementPropertyHandler.UPDATE_ELEMENT_PROPERTY;
    private static final String LIST = ReadToolHandlers.LIST_JAVA_SAMPLER_CLIENTS;

    @TempDir Path temp;

    @BeforeAll
    static void initializeJMeter() {
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties("nonexistent.properties");
        }
    }

    @Test
    void invalidLiveChangesAndAddsDoNotTouchSamplerOrTree() throws Exception {
        Plan plan = new Plan();
        SwingUtilities.invokeAndWait(() -> {
            try (var guiStatic = mockStatic(GuiPackage.class)) {
                GuiPackage gui = mock(GuiPackage.class);
                when(gui.getTreeModel()).thenReturn(plan.model);
                guiStatic.when(GuiPackage::getInstance).thenReturn(gui);
                var add = new AddElementHandler().tool();
                var update = new UpdateElementPropertyHandler().tool();
                ok(add.execute(plan.add()));
                JavaSampler sampler = plan.sampler();
                var originalArguments = sampler.getArguments();
                var invalid = Map.of("HelloWorld", "not on JMeter's classpath",
                        String.class.getName(), "does not implement JavaSamplerClient",
                        AbstractClient.class.getName(), "public and concrete",
                        NoDefaultConstructor.class.getName(), "public no-arg constructor");
                invalid.forEach((classname, reason) -> {
                    ToolResult edit = update.execute(plan.updateSampler(classname));
                    assertFalse(edit.isSuccess());
                    assertTrue(edit.getMessage().contains(reason), edit.getMessage());
                    assertTrue(edit.getMessage().contains(CLASSPATH));
                    ToolResult badAdd = add.execute(plan.add(classname));
                    assertFalse(badAdd.isSuccess());
                    assertTrue(badAdd.getMessage().contains(reason), badAdd.getMessage());
                    assertEquals(1, plan.group.getChildCount());
                    assertEquals(JavaSamplerClients.DEFAULT_CLIENT, sampler.getClassname());
                    assertEquals(originalArguments, sampler.getArguments());
                });
            }
        });
    }

    @Test
    void liveClasspathDiscoveryAndClientChangeMergeParameters() throws Exception {
        Path jar = createClientJar();
        Plan plan = new Plan();
        SwingUtilities.invokeAndWait(() -> {
            try (var guiStatic = mockStatic(GuiPackage.class)) {
                GuiPackage gui = mock(GuiPackage.class);
                when(gui.getTreeModel()).thenReturn(plan.model);
                guiStatic.when(GuiPackage::getInstance).thenReturn(gui);
                var list = new ReadToolHandlers().tools().stream()
                        .filter(tool -> LIST.equals(tool.getSpec().getName())).findFirst().orElseThrow();
                var update = new UpdateElementPropertyHandler().tool();
                var add = new AddElementHandler().tool();
                String initial = list.execute(Map.of()).getData();
                assertTrue(initial.contains(JavaSamplerClients.DEFAULT_CLIENT), initial);
                assertTrue(initial.contains(SleepTest.class.getName()), initial);
                assertFalse(initial.contains(CUSTOM));
                ok(update.execute(plan.classpath(jar.getParent())));
                System.clearProperty(INITIALIZED);
                try {
                    String discovered = list.execute(Map.of()).getData();
                    assertTrue(discovered.contains(CUSTOM), discovered);
                    assertNull(System.getProperty(INITIALIZED));
                    ok(add.execute(plan.add()));
                    JavaSampler sampler = plan.sampler();
                    sampler.getArguments().getArgument(0).setValue("keep this");
                    ok(update.execute(plan.updateSampler(CUSTOM)));
                    assertEquals(CUSTOM, sampler.getClassname());
                    assertEquals(Map.of("Sleep_Time", "keep this", "newArgument", "from jar"),
                            sampler.getArguments().getArgumentsAsMap());
                } finally {
                    System.clearProperty(INITIALIZED);
                }
            }
        });
    }

    @Test
    void stagedClasspathAndInitialClassCanBeReviewedAndRejectedWithoutResidue() throws Exception {
        Path jar = createClientJar();
        Plan plan = new Plan();
        PlanEditProposal proposal = plan.capture();
        assertFalse(proposal.stage(ADD, plan.add(CUSTOM)).isSuccess());
        assertTrue(proposal.review().groups().isEmpty());
        ok(proposal.stage(UPDATE, plan.classpath(jar)));
        ToolResult discovered = proposal.stage(LIST, Map.of());
        assertTrue(discovered.getData().contains(CUSTOM), discovered.getData());
        assertFalse(proposal.stage(ADD, plan.add("HelloWorld")).isSuccess());
        ok(proposal.stage(ADD, plan.add(CUSTOM)));
        assertEquals(0, plan.group.getChildCount());
        assertTrue(plan.plan.getTestPlanClasspath().isEmpty());

        var review = proposal.review();
        var selected = Set.copyOf(review.groups().stream().map(PlanChangeSet.Group::id).toList());
        var samplerEdit = review.groups().stream()
                .filter(g -> g.nodes().stream().anyMatch(n -> JavaSampler.class.getName().equals(n.className())))
                .findFirst().orElseThrow();
        assertTrue(review.selected(Set.of(samplerEdit.id())).isEmpty(),
                "The sampler must not be applied without its new Test Plan classpath");
        assertEquals(PlanEditProposal.Status.APPLIED, proposal.commit(review, selected).status());
        assertEquals(1, plan.group.getChildCount());
        assertEquals(jar.toString(), plan.plan.getTestPlanClasspath());
        assertEquals(CUSTOM, plan.sampler().getClassname());
        assertEquals(Map.of("Sleep_Time", "42", "newArgument", "from jar"),
                plan.sampler().getArguments().getArgumentsAsMap());

        PlanEditProposal edits = plan.capture();
        assertFalse(edits.stage(UPDATE, plan.updateSampler("HelloWorld")).isSuccess());
        assertTrue(edits.review().groups().isEmpty());
        ok(edits.stage(UPDATE, plan.updateSampler(JavaSamplerClients.DEFAULT_CLIENT)));
        assertEquals(CUSTOM, plan.sampler().getClassname());
        var changed = edits.review();
        assertEquals(PlanEditProposal.Status.APPLIED,
                edits.commit(changed, Set.of(changed.groups().get(0).id())).status());
        assertEquals(JavaSamplerClients.DEFAULT_CLIENT, plan.sampler().getClassname());
        assertEquals("42", plan.sampler().getArguments().getArgumentsAsMap().get("Sleep_Time"));
    }

    @Test
    void stagingAndDecliningJavaClientNeverInitializesIt() throws Exception {
        Path jar = createClientJar();
        Plan plan = new Plan();
        plan.plan.setTestPlanClasspath(jar.toString());
        System.clearProperty(INITIALIZED);
        try {
            var declined = plan.capture();
            ok(declined.stage(ADD, plan.add(CUSTOM)));
            assertNull(System.getProperty(INITIALIZED));
            assertEquals(PlanEditProposal.Status.APPLIED, declined.commit(declined.review(), Set.of()).status());
            assertNull(System.getProperty(INITIALIZED));
            assertEquals(0, plan.group.getChildCount());

            var accepted = plan.capture();
            ok(accepted.stage(ADD, plan.add()));
            commitAll(accepted);
            var edit = plan.capture();
            ok(edit.stage(UPDATE, plan.updateSampler(CUSTOM)));
            assertNull(System.getProperty(INITIALIZED));
            assertEquals(List.of(CUSTOM), edit.review().groups().get(0).nodes().get(0).deferredJavaClients());
            commitAll(edit);
            assertEquals("true", System.getProperty(INITIALIZED));
            assertEquals(CUSTOM, plan.sampler().getClassname());
            assertEquals("from jar", plan.sampler().getArguments().getArgumentsAsMap().get("newArgument"));
        } finally {
            System.clearProperty(INITIALIZED);
        }
    }

    @Test
    void stagedAddThenSwitchKeepsMatchingDefaultsFromTheInitialClient() throws Exception {
        Path jar = createClientJar();
        Plan plan = new Plan();
        var proposal = plan.capture();
        ok(proposal.stage(UPDATE, plan.classpath(jar)));
        ok(proposal.stage(ADD, plan.add()));
        ok(proposal.stage(UPDATE, Map.of("element_id", plan.ids.idOf(plan.group) + "/Java Request",
                "property", JavaSampler.CLASSNAME, "value", CUSTOM)));
        var samplerChange = proposal.review().groups().stream().flatMap(group -> group.nodes().stream())
                .filter(node -> JavaSampler.class.getName().equals(node.className())).findFirst().orElseThrow();
        assertEquals(List.of(JavaSamplerClients.DEFAULT_CLIENT, CUSTOM), samplerChange.deferredJavaClients());
        commitAll(proposal);
        assertEquals(CUSTOM, plan.sampler().getClassname());
        assertEquals(Map.of("Sleep_Time", "100", "newArgument", "from jar"),
                plan.sampler().getArguments().getArgumentsAsMap());
    }

    @Test
    void stagedAddThenSwitchCanRemoveTheIntermediateClientsJar() throws Exception {
        Path jar = createClientJar();
        Plan plan = new Plan();
        plan.plan.setTestPlanClasspath(jar.toString());
        var proposal = plan.capture();
        ok(proposal.stage(ADD, plan.add(CUSTOM)));
        ok(proposal.stage(UPDATE, Map.of("element_id", plan.ids.idOf(plan.group) + "/Java Request",
                "property", JavaSampler.CLASSNAME, "value", JavaSamplerClients.DEFAULT_CLIENT)));
        ok(proposal.stage(UPDATE, Map.of("element_id", plan.ids.idOf(plan.planNode),
                "property", CLASSPATH, "value", "")));
        commitAll(proposal);
        assertTrue(plan.plan.getTestPlanClasspath().isEmpty());
        assertEquals(JavaSamplerClients.DEFAULT_CLIENT, plan.sampler().getClassname());
        assertEquals("100", plan.sampler().getArguments().getArgumentsAsMap().get("Sleep_Time"));
    }

    @Test
    void removingRequiredClasspathCannotBeApprovedWithoutChangingTheSampler() throws Exception {
        Path jar = createClientJar();
        Plan plan = new Plan();
        var initial = plan.capture();
        ok(initial.stage(UPDATE, plan.classpath(jar)));
        ok(initial.stage(ADD, plan.add(CUSTOM)));
        commitAll(initial);

        var removal = Map.<String, Object>of("element_id", plan.ids.idOf(plan.planNode),
                "property", CLASSPATH, "value", "");
        var unchanged = plan.capture();
        ok(unchanged.stage(UPDATE, removal));
        var review = unchanged.review();
        var result = unchanged.commit(review, Set.of(review.groups().get(0).id()));
        assertEquals(PlanEditProposal.Status.INVALID_JAVA_CLIENT, result.status());
        assertTrue(result.message().contains(CUSTOM), result.message());
        assertEquals(jar.toString(), plan.plan.getTestPlanClasspath());

        var partial = plan.capture();
        ok(partial.stage(UPDATE, plan.updateSampler(JavaSamplerClients.DEFAULT_CLIENT)));
        ok(partial.stage(UPDATE, removal));
        review = partial.review();
        var classpathGroup = review.groups().stream().filter(group -> group.nodes().stream()
                .anyMatch(change -> TestPlan.class.getName().equals(change.className()))).findFirst().orElseThrow();
        result = partial.commit(review, Set.of(classpathGroup.id()));
        assertEquals(PlanEditProposal.Status.INVALID_JAVA_CLIENT, result.status());
        assertEquals(CUSTOM, plan.sampler().getClassname());
        assertEquals(jar.toString(), plan.plan.getTestPlanClasspath());

        var replace = plan.capture();
        ok(replace.stage(UPDATE, plan.updateSampler(JavaSamplerClients.DEFAULT_CLIENT)));
        ok(replace.stage(UPDATE, removal));
        commitAll(replace);
        assertEquals(JavaSamplerClients.DEFAULT_CLIENT, plan.sampler().getClassname());
        assertTrue(plan.plan.getTestPlanClasspath().isEmpty());
    }

    @Test
    void uppercaseJarIsNotExpandedFromDirectoryButCanBeListedExplicitly() throws Exception {
        Path jar = Files.move(createClientJar(), temp.resolve("client.JAR"));
        Plan plan = new Plan();
        var proposal = plan.capture();
        ok(proposal.stage(UPDATE, plan.classpath(jar.getParent())));
        assertFalse(proposal.stage(LIST, Map.of()).getData().contains(CUSTOM));
        assertFalse(proposal.stage(ADD, plan.add(CUSTOM)).isSuccess());

        ok(proposal.stage(UPDATE, plan.classpath(jar)));
        assertTrue(proposal.stage(LIST, Map.of()).getData().contains(CUSTOM));
        ok(proposal.stage(ADD, plan.add(CUSTOM)));
    }

    @Test
    void discoversLooseClassesInClasspathDirectoryRelativeToWorkingDirectory() throws Exception {
        Path jar = createClientJar();
        Path looseClass = temp.resolve("fixture/CustomClient.class");
        try (var archive = new JarFile(jar.toFile());
             var input = archive.getInputStream(archive.getJarEntry("fixture/CustomClient.class"))) {
            Files.copy(input, looseClass);
        }
        Files.delete(jar);
        Path relative = Path.of("").toAbsolutePath().relativize(temp.toAbsolutePath());
        Plan plan = new Plan();
        var proposal = plan.capture();
        ok(proposal.stage(UPDATE, plan.classpath(relative)));
        var result = proposal.stage(LIST, Map.of());
        ok(result);
        assertTrue(result.getData().contains(CUSTOM), result.getData());
        ok(proposal.stage(ADD, plan.add(CUSTOM)));
    }

    @Test
    void customClientConfigurationSurvivesJmxRoundTrip() throws Exception {
        Path aliases = temp.resolve("saveservice.properties");
        try (var input = getClass().getResourceAsStream("/scalar-saveservice.properties")) {
            Files.copy(input, aliases);
        }
        Files.writeString(aliases, """
                TestPlan=org.apache.jmeter.testelement.TestPlan
                TestPlanGui=org.apache.jmeter.control.gui.TestPlanGui
                JavaSampler=org.apache.jmeter.protocol.java.sampler.JavaSampler
                JavaTestSamplerGui=org.apache.jmeter.protocol.java.control.gui.JavaTestSamplerGui
                Arguments=org.apache.jmeter.config.Arguments
                Argument=org.apache.jmeter.config.Argument
                collectionProp=org.apache.jmeter.testelement.property.CollectionProperty
                _org.apache.jmeter.save.converters.MultiPropertyConverter=collection
                """, StandardOpenOption.APPEND);
        Path jar = createClientJar();
        Path log = temp.resolve("round-trip.log");
        Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Dsaveservice_properties=" + aliases, "-cp", classpath(), getClass().getName(),
                jar.toString(), temp.resolve("plan.jmx").toString())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS), () -> "JMX round trip timed out; see " + log);
            assertEquals(0, process.exitValue(), Files.readString(log));
        } finally {
            process.destroyForcibly();
        }
    }

    public static void main(String[] args) throws Exception {
        initializeJMeter();
        Plan plan = new Plan();
        var proposal = plan.capture();
        ok(proposal.stage(UPDATE, plan.classpath(Path.of(args[0]))));
        ok(proposal.stage(ADD, plan.add(CUSTOM)));
        commitAll(proposal);
        Path jmx = Path.of(args[1]);
        ElementSaver.writeTree(plan.model.getTestPlan(), jmx.toFile());
        HashTree reopened = SaveService.loadTree(jmx.toFile());
        var testPlan = (TestPlan) reopened.list().iterator().next();
        var groups = reopened.getTree(testPlan);
        var samplers = groups.getTree(groups.list().iterator().next());
        var sampler = (JavaSampler) samplers.list().iterator().next();
        assertEquals(args[0], testPlan.getTestPlanClasspath());
        assertEquals(CUSTOM, sampler.getClassname());
        assertEquals(Map.of("Sleep_Time", "42", "newArgument", "from jar"),
                sampler.getArguments().getArgumentsAsMap());
    }

    private Path createClientJar() throws Exception {
        Path source = temp.resolve("CustomClient.java");
        Files.writeString(source, """
                package fixture;
                import org.apache.jmeter.config.Arguments;
                import org.apache.jmeter.protocol.java.sampler.AbstractJavaSamplerClient;
                import org.apache.jmeter.protocol.java.sampler.JavaSamplerContext;
                import org.apache.jmeter.samplers.SampleResult;
                public class CustomClient extends AbstractJavaSamplerClient {
                    static { System.setProperty("featherwand.java-client-initialized", "true"); }
                    public Arguments getDefaultParameters() {
                        Arguments args = new Arguments();
                        args.addArgument("Sleep_Time", "42");
                        args.addArgument("newArgument", "from jar");
                        return args;
                    }
                    public SampleResult runTest(JavaSamplerContext context) { return new SampleResult(); }
                }
                """);
        var compiler = ToolProvider.getSystemJavaCompiler();
        assertEquals(0, compiler.run(null, null, null, "-classpath", classpath(), "-d", temp.toString(), source.toString()));
        Path jar = temp.resolve("client.jar");
        try (var output = new JarOutputStream(Files.newOutputStream(jar))) {
            output.putNextEntry(new JarEntry("fixture/CustomClient.class"));
            Files.copy(temp.resolve("fixture/CustomClient.class"), output);
            output.closeEntry();
        }
        Files.delete(temp.resolve("fixture/CustomClient.class"));
        return jar;
    }

    private static String classpath() {
        return System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
    }

    private static void ok(ToolResult result) {
        assertTrue(result.isSuccess(), result.getMessage());
    }

    private static void commitAll(PlanEditProposal proposal) {
        var review = proposal.review();
        var result = proposal.commit(review, Set.copyOf(review.groups().stream().map(PlanChangeSet.Group::id).toList()));
        assertEquals(PlanEditProposal.Status.APPLIED, result.status(), result.message());
    }

    public abstract static class AbstractClient extends AbstractJavaSamplerClient {
    }

    public static class NoDefaultConstructor extends AbstractJavaSamplerClient {
        public NoDefaultConstructor(String unused) {
        }

        @Override
        public SampleResult runTest(JavaSamplerContext context) {
            return new SampleResult();
        }
    }

    private static final class Plan {
        final JMeterTreeModel model = new JMeterTreeModel(new Object());
        final JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
        final JMeterTreeNode planNode = (JMeterTreeNode) root.getChildAt(0);
        final TestPlan plan = (TestPlan) planNode.getTestElement();
        final JMeterTreeNode group = new JMeterTreeNode(new ThreadGroup(), model);
        final ElementIdResolver ids = new ElementIdResolver();

        Plan() {
            plan.setName("Test Plan");
            plan.setProperty(TestPlan.GUI_CLASS, TestPlanGui.class.getName());
            group.setName("Users");
            group.getTestElement().setProperty(ThreadGroup.GUI_CLASS, ThreadGroupGui.class.getName());
            model.insertNodeInto(group, planNode, 0);
        }

        Map<String, Object> add() {
            return Map.of("element_type", "JavaSampler", "parent_id", ids.idOf(group));
        }

        Map<String, Object> add(String name) {
            return Map.of("element_type", "JavaSampler", "parent_id", ids.idOf(group), "classname", name);
        }

        Map<String, Object> updateSampler(String name) {
            return Map.of("element_id", ids.idOf((JMeterTreeNode) group.getChildAt(0)),
                    "property", JavaSampler.CLASSNAME, "value", name);
        }

        Map<String, Object> classpath(Path path) {
            return Map.of("element_id", ids.idOf(planNode), "property", CLASSPATH, "value", path.toString());
        }

        JavaSampler sampler() {
            return (JavaSampler) ((JMeterTreeNode) group.getChildAt(0)).getTestElement();
        }

        PlanEditProposal capture() {
            return PlanEditProposal.capture(EdtExecutor.direct(),
                    () -> new PlanEditProposal.LivePlan(model, model, null, () -> { }, () -> { }));
        }
    }
}
