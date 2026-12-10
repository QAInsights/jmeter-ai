package org.qainsights.jmeter.ai.agent.jmeter;

import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.config.CSVDataSet;
import org.apache.jmeter.config.ConfigTestElement;
import org.apache.jmeter.config.gui.SimpleConfigGui;
import org.apache.jmeter.control.GenericController;
import org.apache.jmeter.control.ModuleController;
import org.apache.jmeter.control.TestFragmentController;
import org.apache.jmeter.extractor.RegexExtractor;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.config.gui.HttpDefaultsGui;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.protocol.java.sampler.JavaSampler;
import org.apache.jmeter.protocol.jdbc.config.DataSourceElement;
import org.apache.jmeter.protocol.jdbc.sampler.JDBCSampler;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.property.CollectionProperty;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.visualizers.backend.BackendListener;
import org.apache.jmeter.visualizers.backend.graphite.GraphiteBackendListenerClient;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.ListedHashTree;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PlanReadinessTest {
    private final HashTree tree = new ListedHashTree();
    private final TestPlan plan = new TestPlan("Plan");
    private final HashTree planTree = tree.add(plan);
    private final HashTree group = planTree.add(named(new ThreadGroup(), "Users"));

    @Test
    void moduleRejectsDeletedCachedFragmentAndFallsBackToAnAttachedSavedPath() {
        JMeterTreeNode root = new JMeterTreeNode(new TestPlan("Root"), null);
        JMeterTreeNode planNode = new JMeterTreeNode(plan, null);
        root.add(planNode);
        ModuleController module = named(new ModuleController(), "Reuse");
        planNode.add(new JMeterTreeNode(module, null));
        JMeterTreeNode removed = new JMeterTreeNode(named(new TestFragmentController(), "Checkout"), null);
        planNode.add(removed);
        module.setSelectedNode(removed);
        planNode.remove(removed);

        assertSame(removed, module.getSelectedNode());
        assertTrue(PlanReadiness.inspect(planNode).blockedMessage().contains("Reuse: Module Controller target is missing"));

        JMeterTreeNode replacement = new JMeterTreeNode(named(new TestFragmentController(), "Checkout"), null);
        planNode.add(replacement);
        replacement.add(new JMeterTreeNode(named(new HTTPSamplerProxy(), "New draft"), null));
        assertTrue(PlanReadiness.inspect(planNode).blockedMessage().contains("Reuse / Checkout / New draft: Set the HTTP"));
        assertSame(removed, module.getSelectedNode());
    }

    @Test
    void jdbcAndHttpInheritOnlyApplicableEnabledSimpleConfigProperties() {
        HashTree unrelated = group.add(named(new GenericController(), "Unrelated"));
        HashTree branch = group.add(named(new GenericController(), "Requests"));
        JDBCSampler jdbc = named(new JDBCSampler(), "Query");
        branch.add(jdbc);
        HTTPSamplerProxy http = request(branch, "HTTP");
        DataSourceElement pool = named(new DataSourceElement(), "Database");
        pool.setProperty("dataSource", "db");
        planTree.add(pool);

        ConfigTestElement config = named(new ConfigTestElement(), "Shared settings");
        config.setProperty(TestElement.GUI_CLASS, SimpleConfigGui.class.getName());
        config.setProperty("dataSource", "db");
        config.setProperty(HTTPSamplerBase.DOMAIN, "example.test");
        unrelated.add(config);
        assertEquals(2, inspect().blockers().size());
        branch.add(config);
        config.setEnabled(false);
        assertEquals(2, inspect().blockers().size());
        config.setEnabled(true);
        assertTrue(inspect().blockers().isEmpty());
        assertEquals("", jdbc.getPropertyAsString("dataSource"));
        assertEquals("", http.getDomain());
        jdbc.setProperty("dataSource", "explicit-missing");
        assertEquals(1, inspect().blockers().size());
    }

    @Test
    void moduleChecksTheCachedFragmentEvenWhenItsSavedNameIsStale() {
        JMeterTreeNode planNode = new JMeterTreeNode(plan, null);
        TestFragmentController fragment = named(new TestFragmentController(), "Checkout");
        JMeterTreeNode fragmentNode = new JMeterTreeNode(fragment, null);
        planNode.add(fragmentNode);
        HTTPSamplerProxy sampler = named(new HTTPSamplerProxy(), "Pay");
        fragmentNode.add(new JMeterTreeNode(sampler, null));
        planTree.add(fragment).add(sampler);
        ModuleController module = named(new ModuleController(), "Reuse");
        module.setSelectedNode(fragmentNode);
        List<?> savedPath = module.getNodePath();
        group.add(module);
        fragment.setName("Renamed checkout");

        assertTrue(inspect().blockedMessage().contains("Reuse / Renamed checkout / Pay: Set the HTTP"));
        group.add(defaults("payments.example"));
        assertTrue(inspect().blockers().isEmpty());
        assertEquals(savedPath, module.getNodePath());
        assertSame(fragmentNode, module.getSelectedNode());
    }

    @Test
    void httpDefaultsAreInheritedOnlyInTheirEnabledScope() {
        HashTree branch = group.add(named(new GenericController(), "Checkout"));
        branch.add(defaults("shop.example"));
        HTTPSamplerProxy configured = request(branch, "Cart");
        request(group, "Search");
        ConfigTestElement disabled = defaults("ignored.example");
        disabled.setEnabled(false);
        planTree.add(disabled);

        assertEquals(1, inspect().blockers().size());
        assertTrue(inspect().blockedMessage().contains("Plan / Users / Search"));
        assertEquals("", configured.getDomain());
        planTree.add(defaults("shared.example"));
        assertTrue(inspect().blockers().isEmpty());
    }

    @Test
    void samplerChildDefaultsApplyAndWrongConfigTypeDoesNot() {
        HTTPSamplerProxy sampler = request(group, "Cart");
        ConfigTestElement other = named(new ConfigTestElement(), "Not HTTP defaults");
        other.setProperty(HTTPSamplerBase.DOMAIN, "ignored.example");
        group.add(other);
        assertEquals(1, inspect().blockers().size());
        group.getTree(sampler).add(defaults("shop.example"));
        assertTrue(inspect().blockers().isEmpty());
    }

    @Test
    void allowsDynamicDomainsAbsolutePathsFileUrlsAndOptionalSettings() {
        plan.getArguments().addArgument("host", "localhost");
        HTTPSamplerProxy dynamic = request(group, "Dynamic");
        dynamic.setDomain("${host}");
        dynamic.setProperty(HTTPSamplerBase.PORT, "0");
        dynamic.setFollowRedirects(false);
        dynamic.setPath("");
        request(group, "Absolute").setPath("https://example.test/");
        request(group, "Local file").setProtocol("file");

        assertTrue(inspect().blockers().isEmpty());
        assertTrue(inspect().warnings().isEmpty());
        assertEquals("${host}", dynamic.getDomain());
        assertEquals("0", dynamic.getPropertyAsString(HTTPSamplerBase.PORT));
        assertFalse(dynamic.getFollowRedirects());
        assertEquals("", dynamic.getPath());
    }

    @Test
    void disabledAncestorsSuppressChildChecksAndDefinitions() {
        GenericController disabled = named(new GenericController(), "Disabled");
        disabled.setEnabled(false);
        HashTree hidden = group.add(disabled);
        request(hidden, "Unconfigured");
        HashTree enabled = group.add(named(new GenericController(), "Enabled"));
        request(enabled, "Uses hidden value").setDomain("${hidden}");
        RegexExtractor extractor = named(new RegexExtractor(), "Extractor");
        extractor.setRefName("hidden");
        hidden.add(extractor);

        assertTrue(inspect().blockers().isEmpty());
        assertEquals(2, inspect().warnings().size());
        assertTrue(inspect().warningText().contains("Plan / Users / Disabled: Disabled"));
        assertTrue(inspect().warningText().contains("${hidden}"));
    }

    @Test
    void jdbcUsesEnabledEngineWidePoolsAndReportsMissingConfiguration() {
        JDBCSampler sampler = named(new JDBCSampler(), "Query");
        sampler.setProperty("dataSource", "db");
        group.add(sampler);
        DataSourceElement pool = named(new DataSourceElement(), "Pool");
        pool.setProperty("dataSource", "db");
        pool.setEnabled(false);
        planTree.add(named(new ThreadGroup(), "Other users")).add(pool);
        assertTrue(inspect().blockedMessage().contains("Plan / Users / Query: No enabled JDBC"));

        pool.setEnabled(true);
        pool.setProperty("poolMax", "0");
        assertTrue(inspect().blockers().isEmpty());
        sampler.setProperty("dataSource", "${chosenPool}");
        assertTrue(inspect().blockers().isEmpty());
        assertTrue(inspect().warningText().contains("matches an enabled JDBC Connection"));
        sampler.setProperty("dataSource", "");
        assertTrue(inspect().blockedMessage().contains("Set the JDBC Request pool name"));
    }

    @Test
    void moduleResolvesTheSavedPathAndChecksTheReferencedFragmentInCallersScope() {
        ModuleController module = named(new ModuleController(), "Reusable checkout");
        group.add(module);
        assertTrue(inspect().blockedMessage().contains("Reusable checkout: Module Controller target is missing"));

        TestFragmentController fragment = named(new TestFragmentController(), "Fragment");
        fragment.setEnabled(false);
        request(planTree.add(fragment), "Pay");
        module.setProperty(new CollectionProperty("ModuleController.node_path", List.of("Root", "Plan", "Fragment")));
        assertTrue(inspect().blockedMessage().contains("Reusable checkout / Fragment / Pay"));
        group.add(defaults("payments.example"));
        assertTrue(inspect().blockers().isEmpty());
        assertFalse(fragment.isEnabled());
        assertEquals(List.of("Root", "Plan", "Fragment"), module.getNodePath().stream().map(Object::toString).toList());
    }

    @Test
    void varReferencesAreAdvisoryAndKnowCoreExtractorAndConfigDefinitions() {
        HTTPSamplerProxy sampler = request(group, "Look up");
        sampler.setDomain("api.example");
        sampler.addArgument("lookup", "${token_g1}-${env}-${record}-${absent}-${__P(external)}");
        RegexExtractor extractor = named(new RegexExtractor(), "Token extractor");
        extractor.setRefName("token");
        group.getTree(sampler).add(extractor);
        Arguments variables = named(new Arguments(), "Variables");
        variables.addArgument("env", "");
        planTree.add(variables);
        CSVDataSet csv = named(new CSVDataSet(), "Records");
        csv.setProperty("variableNames", "record,other");
        group.add(csv);

        PlanReadiness.Result result = inspect();
        assertTrue(result.blockers().isEmpty());
        assertEquals(1, result.warnings().size());
        assertTrue(result.warningText().contains("Plan / Users / Look up:"));
        assertTrue(result.warningText().contains("${absent}"));
    }

    @Test
    void checksClientTypesWithoutInstantiatingAndKeepsExistingClasspathGuidance() {
        JavaSampler java = named(new JavaSampler(), "Custom request");
        java.setClassname("missing.CustomClient");
        group.add(java);
        BackendListener backend = named(new BackendListener(), "Metrics");
        backend.setClassname(String.class.getName());
        planTree.add(backend);
        assertEquals(2, inspect().blockers().size());
        assertTrue(inspect().blockedMessage().contains("Custom request: Java Request client 'missing.CustomClient'"));
        assertTrue(inspect().blockedMessage().contains("Test Plan > Add directory or jar to classpath"));
        assertTrue(inspect().blockedMessage().contains("Metrics: Backend Listener client can't load"));

        java.setClassname(JavaSamplerClients.DEFAULT_CLIENT);
        backend.setClassname(GraphiteBackendListenerClient.class.getName());
        assertTrue(inspect().blockers().isEmpty());
        java.setClassname("${client}");
        assertTrue(inspect().blockers().isEmpty());
        assertTrue(inspect().warningText().contains("Java Request client is an expression"));
    }

    @Test
    void inspectionDoesNotAddMissingPropertiesOrChangeTree() {
        String userVariablesKey = plan.getUserDefinedVariablesAsProperty().getName();
        plan.removeProperty(userVariablesKey);
        HTTPSamplerProxy sampler = request(group, "Draft");
        TestElement before = (TestElement) sampler.clone();
        assertEquals(1, inspect().blockers().size());
        assertNull(plan.getUserDefinedVariablesAsProperty().getObjectValue());
        assertEquals(List.of(sampler), List.copyOf(group.list()));
        assertEquals(before, sampler);
    }

    private PlanReadiness.Result inspect() {
        return PlanReadiness.inspect(tree);
    }

    private static HTTPSamplerProxy request(HashTree parent, String name) {
        HTTPSamplerProxy sampler = named(new HTTPSamplerProxy(), name);
        parent.add(sampler);
        return sampler;
    }

    private static ConfigTestElement defaults(String domain) {
        ConfigTestElement defaults = named(new ConfigTestElement(), "HTTP Request Defaults");
        defaults.setProperty(TestElement.GUI_CLASS, HttpDefaultsGui.class.getName());
        defaults.setProperty(HTTPSamplerBase.DOMAIN, domain);
        return defaults;
    }

    private static <T extends TestElement> T named(T element, String name) {
        element.setName(name);
        return element;
    }
}
