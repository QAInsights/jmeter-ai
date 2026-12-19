package org.qainsights.jmeter.ai.gui;

import org.apache.jmeter.assertions.ResponseAssertion;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.config.CSVDataSet;
import org.apache.jmeter.control.IfController;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.control.WhileController;
import org.apache.jmeter.extractor.BoundaryExtractor;
import org.apache.jmeter.extractor.RegexExtractor;
import org.apache.jmeter.extractor.XPath2Extractor;
import org.apache.jmeter.extractor.XPathExtractor;
import org.apache.jmeter.extractor.json.jsonpath.JSONPostProcessor;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jmeter.threads.PostThreadGroup;
import org.apache.jmeter.threads.SetupThreadGroup;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlanPeekDetailsTest {

    @BeforeAll
    static void initializeJMeter() {
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties("nonexistent.properties");
        }
    }

    @Test
    void summarizesThreadGroupsAndSetupAndTearDownGroups() {
        ThreadGroup group = new ThreadGroup();
        group.setNumThreads(5);
        group.setRampUp(12);
        group.setSamplerController(loop(3));
        assertEquals("5 users · ramp-up 12s · 3 loops", PlanPeekDetails.summary(group));

        SetupThreadGroup setup = new SetupThreadGroup();
        setup.setNumThreads(2);
        setup.setRampUp(4);
        setup.setSamplerController(loop(1));
        assertEquals("2 users · ramp-up 4s · 1 loops", PlanPeekDetails.summary(setup));

        PostThreadGroup teardown = new PostThreadGroup();
        teardown.setNumThreads(1);
        teardown.setRampUp(0);
        teardown.setSamplerController(loop(LoopController.INFINITE_LOOP_COUNT));
        assertEquals("1 users · ramp-up 0s · ∞ loops", PlanPeekDetails.summary(teardown));

        ThreadGroup expressionGroup = new ThreadGroup();
        expressionGroup.setProperty(AbstractThreadGroup.NUM_THREADS, " ${__P(users,50)} ");
        expressionGroup.setProperty(ThreadGroup.RAMP_TIME, " ${RAMP} ");
        LoopController expressionLoop = loop(10);
        expressionGroup.setSamplerController(expressionLoop);
        assertEquals("${__P(users,50)} users · ramp-up ${RAMP}s · 10 loops",
                PlanPeekDetails.summary(expressionGroup));
    }

    @Test
    void summarizesFiniteAndInfiniteLoopControllers() {
        assertEquals("4 loops", PlanPeekDetails.summary(loop(4)));
        assertEquals("infinite", PlanPeekDetails.summary(loop(LoopController.INFINITE_LOOP_COUNT)));
        LoopController expressionLoop = loop(1);
        expressionLoop.setProperty(LoopController.LOOPS, " ${__P(loops,10)} ");
        assertEquals("${__P(loops,10)} loops", PlanPeekDetails.summary(expressionLoop));
        assertEquals("", PlanPeekDetails.summary(new TestPlan()));
    }

    @Test
    void usesQuestionMarksForBlankThreadGroupAndLoopValues() {
        ThreadGroup group = new ThreadGroup();
        group.setProperty(AbstractThreadGroup.NUM_THREADS, " ");
        group.setProperty(ThreadGroup.RAMP_TIME, "");
        LoopController loop = loop(1);
        loop.setProperty(LoopController.LOOPS, "");
        group.setSamplerController(loop);
        assertEquals("? users · ramp-up ?s · ? loops", PlanPeekDetails.summary(group));

        assertEquals("? loops", PlanPeekDetails.summary(loop));
    }

    @Test
    void summarizesIfConditionTrimmedAndTruncatedToSixtyCharacters() {
        IfController conditional = new IfController();
        conditional.setCondition("  ${ready}  ");
        assertEquals("${ready}", PlanPeekDetails.summary(conditional));

        conditional.setCondition("x".repeat(65));
        String summary = PlanPeekDetails.summary(conditional);
        assertEquals(60, summary.length());
        assertTrue(summary.endsWith("…"));
    }

    @Test
    void summarizesWhileCondition() {
        WhileController conditional = new WhileController();
        conditional.setCondition("${continue}");
        assertEquals("${continue}", PlanPeekDetails.summary(conditional));
    }

    @Test
    void summarizesHttpRequestMethodAndPath() {
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setMethod("GET");
        sampler.setPath("/api/users");
        assertEquals("GET /api/users", PlanPeekDetails.summary(sampler));
    }

    @Test
    void buildsHttpRequestUrlAndOmitsDefaultPort() {
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setName("Create user");
        sampler.setProtocol("https");
        sampler.setDomain("example.test");
        sampler.setPort(443);
        sampler.setMethod("POST");
        sampler.setPath("/users/${userId}");
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        JMeterTreeNode request = node(sampler);
        root.add(request);

        PlanPeekDetails.Details details = PlanPeekDetails.of(request, root);
        assertEquals("POST", details.method());
        assertEquals("https://example.test/users/${userId}", details.url());
        assertFalse(details.type().isBlank());

        sampler.setPort(8443);
        assertEquals("https://example.test:8443/users/${userId}",
                PlanPeekDetails.of(request, root).url());
    }

    @Test
    void listsDirectChildAssertions() {
        JMeterTreeNode request = node(new HTTPSamplerProxy());
        ResponseAssertion assertion = new ResponseAssertion();
        assertion.setName("Status is successful");
        request.add(node(assertion));
        request.add(node(new TestPlan("Nested non-assertion")));

        assertEquals(List.of("Status is successful"),
                PlanPeekDetails.of(request, request).assertions());
    }

    @Test
    void resolvesVariableDefinersAndIgnoresFunctionsInFirstSeenOrder() {
        TestPlan plan = new TestPlan("Test Plan");
        Arguments planVariables = new Arguments();
        planVariables.addArgument("planToken", "value");
        plan.setUserDefinedVariables(planVariables);
        JMeterTreeNode root = node(plan);
        JMeterTreeNode group = node(new ThreadGroup());
        root.add(group);

        RegexExtractor regex = new RegexExtractor();
        regex.setName("Regex extractor");
        regex.setRefName("regexToken");
        group.add(node(regex));

        BoundaryExtractor boundary = new BoundaryExtractor();
        boundary.setName("Boundary extractor");
        boundary.setRefName("boundaryToken");
        group.add(node(boundary));

        JSONPostProcessor json = new JSONPostProcessor();
        json.setName("JSON extractor");
        json.setRefNames("jsonToken; jsonOther");
        group.add(node(json));

        XPathExtractor xpath = new XPathExtractor();
        xpath.setName("XPath extractor");
        xpath.setRefName("xpathToken");
        group.add(node(xpath));

        XPath2Extractor xpath2 = new XPath2Extractor();
        xpath2.setName("XPath2 extractor");
        xpath2.setRefName("xpath2Token");
        group.add(node(xpath2));

        CSVDataSet csv = new CSVDataSet();
        csv.setName("CSV data set");
        csv.setVariableNames("csvToken, csvOther");
        group.add(node(csv));

        Arguments userVariables = new Arguments();
        userVariables.setName("User Defined Variables");
        userVariables.addArgument("udvToken", "value");
        group.add(node(userVariables));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setPath("/${regexToken}/${boundaryToken}/${jsonToken}/${xpathToken}/${xpath2Token}"
                + "/${csvToken}/${udvToken}/${planToken}/${missing}/${__time()}/${regexToken}");
        JMeterTreeNode request = node(sampler);
        group.add(request);

        List<PlanPeekDetails.VariableUse> variables = PlanPeekDetails.of(request, root).variables();
        assertEquals(List.of("regexToken", "boundaryToken", "jsonToken", "xpathToken", "xpath2Token",
                        "csvToken", "udvToken", "planToken", "missing"),
                variables.stream().map(PlanPeekDetails.VariableUse::name).toList());
        assertEquals(java.util.Arrays.asList("Regex extractor", "Boundary extractor", "JSON extractor", "XPath extractor",
                        "XPath2 extractor", "CSV data set", "User Defined Variables", "Test Plan", null),
                variables.stream().map(PlanPeekDetails.VariableUse::source).toList());
        assertFalse(variables.stream().anyMatch(variable -> variable.name().startsWith("__")));
    }

    @Test
    void ignoresOtherGroupsRuntimeVariablesButKeepsSharedUserDefinedVariables() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        JMeterTreeNode other = node(new SetupThreadGroup());
        root.add(other);
        RegexExtractor extractor = new RegexExtractor();
        extractor.setName("Setup token");
        extractor.setRefName("token");
        other.add(node(extractor));
        CSVDataSet csv = new CSVDataSet();
        csv.setName("Setup data");
        csv.setVariableNames("user");
        other.add(node(csv));
        Arguments shared = new Arguments();
        shared.setName("Shared variables");
        shared.addArgument("host", "example.test");
        other.add(node(shared));

        JMeterTreeNode group = node(new ThreadGroup());
        root.add(group);
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setPath("/${token}/${user}/${host}");
        JMeterTreeNode request = node(sampler);
        group.add(request);

        assertEquals(List.of(new PlanPeekDetails.VariableUse("token", null),
                        new PlanPeekDetails.VariableUse("user", null),
                        new PlanPeekDetails.VariableUse("host", "Shared variables")),
                PlanPeekDetails.of(request, root).variables());
    }

    @Test
    void prefersAnAncestorScopedSiblingDefiner() {
        TestPlan plan = new TestPlan("Test Plan");
        Arguments globalVariables = new Arguments();
        globalVariables.addArgument("token", "global");
        plan.setUserDefinedVariables(globalVariables);
        JMeterTreeNode root = node(plan);
        JMeterTreeNode group = node(new ThreadGroup());
        root.add(group);

        RegexExtractor local = new RegexExtractor();
        local.setName("Local extractor");
        local.setRefName("token");
        group.add(node(local));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setPath("/${token}");
        JMeterTreeNode request = node(sampler);
        group.add(request);

        assertEquals("Local extractor",
                PlanPeekDetails.of(request, root).variables().get(0).source());
    }

    private static LoopController loop(int count) {
        LoopController controller = new LoopController();
        controller.setLoops(count);
        return controller;
    }

    private static JMeterTreeNode node(TestElement element) {
        return new JMeterTreeNode(element, null);
    }
}
