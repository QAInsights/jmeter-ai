package org.qainsights.jmeter.ai.gui;

import org.apache.jmeter.assertions.ResponseAssertion;
import org.apache.jmeter.config.Argument;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.config.CSVDataSet;
import org.apache.jmeter.config.ConfigTestElement;
import org.apache.jmeter.control.IfController;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.control.ModuleController;
import org.apache.jmeter.control.TestFragmentController;
import org.apache.jmeter.control.WhileController;
import org.apache.jmeter.extractor.BoundaryExtractor;
import org.apache.jmeter.extractor.RegexExtractor;
import org.apache.jmeter.extractor.XPath2Extractor;
import org.apache.jmeter.extractor.XPathExtractor;
import org.apache.jmeter.extractor.json.jsonpath.JSONPostProcessor;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.config.gui.HttpDefaultsGui;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.protocol.http.util.HTTPArgument;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.property.CollectionProperty;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.MultiProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jmeter.threads.PostThreadGroup;
import org.apache.jmeter.threads.SetupThreadGroup;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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
        conditional.setProperty("WhileController.condition", "saved condition");
        conditional.setRunningVersion(true);
        conditional.getProperty("WhileController.condition").setObjectValue("${continue}");
        assertEquals("${continue}", PlanPeekDetails.summary(conditional));
        assertEquals("${continue}", conditional.getPropertyAsString("WhileController.condition"));
    }

    @Test
    void summarizesHttpRequestMethodAndPath() {
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setMethod("GET");
        sampler.setPath("/api/users");
        assertEquals("GET /api/users", PlanPeekDetails.summary(sampler));

        sampler.setPath(" https://example.test/items ");
        assertEquals("GET https://example.test/items", PlanPeekDetails.summary(sampler));

        sampler.setPath("items");
        assertEquals("GET /items", PlanPeekDetails.summary(sampler));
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
    void inheritsBlankHttpFieldsFromNearestRequestDefaults() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        ConfigTestElement rootDefaults = new ConfigTestElement();
        rootDefaults.setProperty(TestElement.GUI_CLASS, HttpDefaultsGui.class.getName());
        rootDefaults.setProperty(HTTPSamplerBase.DOMAIN, "root.example");
        rootDefaults.setProperty(HTTPSamplerBase.PROTOCOL, "http");
        root.add(node(rootDefaults));

        JMeterTreeNode group = node(new ThreadGroup());
        root.add(group);
        ConfigTestElement groupDefaults = new ConfigTestElement();
        groupDefaults.setProperty(TestElement.GUI_CLASS, HttpDefaultsGui.class.getName());
        groupDefaults.setProperty(HTTPSamplerBase.DOMAIN, "scope.example");
        groupDefaults.setProperty(HTTPSamplerBase.PROTOCOL, "https");
        groupDefaults.setProperty(HTTPSamplerBase.PORT, "443");
        group.add(node(groupDefaults));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setProperty(HTTPSamplerBase.DOMAIN, "");
        sampler.setProperty(HTTPSamplerBase.PROTOCOL, "");
        sampler.setProperty(HTTPSamplerBase.PORT, "");
        sampler.setPath("/orders");
        JMeterTreeNode request = node(sampler);
        group.add(request);

        assertEquals("https://scope.example/orders", PlanPeekDetails.of(request, root).url());
    }

    @Test
    void inheritsBlankRequestPathFromNearestDefaultsButKeepsExplicitPath() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        JMeterTreeNode group = node(new ThreadGroup());
        root.add(group);
        ConfigTestElement defaults = new ConfigTestElement();
        defaults.setProperty(TestElement.GUI_CLASS, HttpDefaultsGui.class.getName());
        defaults.setProperty(HTTPSamplerBase.DOMAIN, "example.test");
        defaults.setProperty(HTTPSamplerBase.PATH, "/api/v1");
        group.add(node(defaults));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setProperty(HTTPSamplerBase.PATH, "");
        JMeterTreeNode request = node(sampler);
        group.add(request);
        assertEquals("http://example.test/api/v1", PlanPeekDetails.of(request, root).url());

        sampler.setPath("/explicit");
        assertEquals("http://example.test/explicit", PlanPeekDetails.of(request, root).url());
    }

    @Test
    void absoluteGetPathIsReturnedWithoutSamplerArguments() {
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setMethod("GET");
        sampler.setPath("https://example.test/items");
        HTTPArgument argument = new HTTPArgument("y", "2");
        argument.setMetaData("=");
        Arguments arguments = new Arguments();
        arguments.addArgument(argument);
        sampler.setArguments(arguments);
        JMeterTreeNode request = node(sampler);

        assertEquals("https://example.test/items", PlanPeekDetails.of(request, request).url());
    }

    @Test
    void appendsSamplerArgumentsToInheritedPathQuery() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        JMeterTreeNode group = node(new ThreadGroup());
        root.add(group);
        ConfigTestElement defaults = new ConfigTestElement();
        defaults.setProperty(TestElement.GUI_CLASS, HttpDefaultsGui.class.getName());
        defaults.setProperty(HTTPSamplerBase.PATH, "/search?x=1");
        group.add(node(defaults));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setMethod("GET");
        sampler.setPath("");
        HTTPArgument argument = new HTTPArgument("y", "2");
        argument.setMetaData("=");
        Arguments arguments = new Arguments();
        arguments.addArgument(argument);
        sampler.setArguments(arguments);
        JMeterTreeNode request = node(sampler);
        group.add(request);

        assertEquals("/search?x=1&y=2", PlanPeekDetails.of(request, root).url());
    }

    @Test
    void inheritsContentEncodingFromHttpDefaultsForGetArguments() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        JMeterTreeNode group = node(new ThreadGroup());
        root.add(group);
        ConfigTestElement defaults = new ConfigTestElement();
        defaults.setProperty(TestElement.GUI_CLASS, HttpDefaultsGui.class.getName());
        defaults.setProperty(HTTPSamplerBase.PATH, "/search");
        defaults.setProperty(HTTPSamplerBase.CONTENT_ENCODING, "ISO-8859-1");
        group.add(node(defaults));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setMethod("GET");
        sampler.setPath("");
        HTTPArgument argument = new HTTPArgument("q", "é");
        argument.setMetaData("=");
        Arguments arguments = new Arguments();
        arguments.addArgument(argument);
        sampler.setArguments(arguments);
        JMeterTreeNode request = node(sampler);
        group.add(request);

        assertEquals("/search?q=%E9", PlanPeekDetails.of(request, root).url());
    }

    @Test
    void unresolvedOrUnsupportedDefaultContentEncodingFallsBackToUtf8() {
        for (String encoding : new String[] {"${enc}", "not a valid charset name"}) {
            JMeterTreeNode root = node(new TestPlan("Test Plan"));
            JMeterTreeNode group = node(new ThreadGroup());
            root.add(group);
            ConfigTestElement defaults = new ConfigTestElement();
            defaults.setProperty(TestElement.GUI_CLASS, HttpDefaultsGui.class.getName());
            defaults.setProperty(HTTPSamplerBase.PATH, "/search");
            defaults.setProperty(HTTPSamplerBase.CONTENT_ENCODING, encoding);
            group.add(node(defaults));

            HTTPSamplerProxy sampler = new HTTPSamplerProxy();
            sampler.setMethod("GET");
            sampler.setPath("");
            HTTPArgument argument = new HTTPArgument("q", "a b");
            argument.setMetaData("=");
            Arguments arguments = new Arguments();
            arguments.addArgument(argument);
            sampler.setArguments(arguments);
            JMeterTreeNode request = node(sampler);
            group.add(request);

            assertEquals("/search?q=a+b", PlanPeekDetails.of(request, root).url());
        }
    }

    @Test
    void ignoresDisabledHttpDefaultsAndFallsBackToEnabledOuterDefaults() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        ConfigTestElement rootDefaults = new ConfigTestElement();
        rootDefaults.setProperty(TestElement.GUI_CLASS, HttpDefaultsGui.class.getName());
        rootDefaults.setProperty(HTTPSamplerBase.DOMAIN, "outer.example");
        rootDefaults.setProperty(HTTPSamplerBase.PROTOCOL, "https");
        root.add(node(rootDefaults));

        JMeterTreeNode disabledDefaultsGroup = node(new ThreadGroup());
        root.add(disabledDefaultsGroup);
        ConfigTestElement disabledDefaults = new ConfigTestElement();
        disabledDefaults.setProperty(TestElement.GUI_CLASS, HttpDefaultsGui.class.getName());
        disabledDefaults.setProperty(HTTPSamplerBase.DOMAIN, "disabled.example");
        disabledDefaults.setEnabled(false);
        disabledDefaultsGroup.add(node(disabledDefaults));
        HTTPSamplerProxy firstSampler = new HTTPSamplerProxy();
        firstSampler.setPath("/first");
        JMeterTreeNode firstRequest = node(firstSampler);
        disabledDefaultsGroup.add(firstRequest);
        assertEquals("https://outer.example/first", PlanPeekDetails.of(firstRequest, root).url());

        JMeterTreeNode disabledAncestor = node(new ThreadGroup());
        disabledAncestor.setEnabled(false);
        root.add(disabledAncestor);
        ConfigTestElement nestedDefaults = new ConfigTestElement();
        nestedDefaults.setProperty(TestElement.GUI_CLASS, HttpDefaultsGui.class.getName());
        nestedDefaults.setProperty(HTTPSamplerBase.DOMAIN, "nested.example");
        disabledAncestor.add(node(nestedDefaults));
        HTTPSamplerProxy secondSampler = new HTTPSamplerProxy();
        secondSampler.setPath("/second");
        JMeterTreeNode secondRequest = node(secondSampler);
        disabledAncestor.add(secondRequest);
        assertEquals("https://outer.example/second", PlanPeekDetails.of(secondRequest, root).url());
    }

    @Test
    void preservesAbsoluteRequestUrls() {
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setPath("https://example.test:8443/api/items?active=true");
        JMeterTreeNode request = node(sampler);

        assertEquals("https://example.test:8443/api/items?active=true",
                PlanPeekDetails.of(request, request).url());
    }

    @Test
    void encodesGetArgumentsUsingJMeterQueryString() {
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setProtocol("http");
        sampler.setDomain("example.test");
        sampler.setPort(80);
        sampler.setMethod("GET");
        sampler.setPath("/search");
        Arguments arguments = new Arguments();
        Argument query = new Argument("q", "hello world");
        query.setMetaData("=");
        arguments.addArgument(query);
        Argument sort = new Argument("sort", "last name");
        sort.setMetaData("=");
        arguments.addArgument(sort);
        sampler.setArguments(arguments);
        JMeterTreeNode request = node(sampler);

        assertEquals("http://example.test/search?q=hello+world&sort=last+name",
                PlanPeekDetails.of(request, request).url());
    }

    @Test
    void alwaysEncodedGetValuesKeepReservedCharactersInOneField() {
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setMethod("GET");
        sampler.setPath("/search");
        Arguments arguments = new Arguments();
        arguments.addArgument(new HTTPArgument("value", "a&b"));
        sampler.setArguments(arguments);
        JMeterTreeNode request = node(sampler);

        assertEquals("/search?value=a%26b", PlanPeekDetails.of(request, request).url());
    }

    @Test
    void nonEncodedGetValuesKeepLiteralPercentSequences() {
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setMethod("GET");
        sampler.setPath("/search");
        HTTPArgument argument = new HTTPArgument("value", "a%26b");
        argument.setAlwaysEncoded(false);
        Arguments arguments = new Arguments();
        arguments.addArgument(argument);
        sampler.setArguments(arguments);
        JMeterTreeNode request = node(sampler);

        assertEquals("/search?value=a%26b", PlanPeekDetails.of(request, request).url());
    }

    @Test
    void getQueryStringKeepsArgumentsAsSeparateFields() {
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setMethod("GET");
        sampler.setPath("/search");
        Arguments arguments = new Arguments();
        Argument first = new Argument("first", "one");
        first.setMetaData("=");
        arguments.addArgument(first);
        Argument second = new Argument("second", "two");
        second.setMetaData("=");
        arguments.addArgument(second);
        sampler.setArguments(arguments);
        JMeterTreeNode request = node(sampler);

        assertEquals("/search?first=one&second=two", PlanPeekDetails.of(request, request).url());
    }

    @Test
    void omitsProtocolWhenRequestHasNoHost() {
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setProperty(HTTPSamplerBase.DOMAIN, "");
        sampler.setProperty(HTTPSamplerBase.PROTOCOL, "");
        sampler.setProperty(HTTPSamplerBase.PORT, "");
        sampler.setPath("/relative/path");
        JMeterTreeNode request = node(sampler);

        assertEquals("/relative/path", PlanPeekDetails.of(request, request).url());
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
        csv.setProperty("variableNames", "csvToken, csvOther");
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

        assertEquals(List.of(
                        new PlanPeekDetails.VariableUse("token", null, PlanPeekDetails.Confidence.UNDEFINED),
                        new PlanPeekDetails.VariableUse("user", null, PlanPeekDetails.Confidence.UNDEFINED),
                        new PlanPeekDetails.VariableUse(
                                "host", "Shared variables", PlanPeekDetails.Confidence.CONFIRMED)),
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

    @Test
    void earlierExtractorOutranksExtractorChildOfSampler() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        JMeterTreeNode group = node(new ThreadGroup());
        root.add(group);

        RegexExtractor login = new RegexExtractor();
        login.setName("Login extractor");
        login.setRefName("token");
        group.add(node(login));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setPath("/${token}");
        JMeterTreeNode request = node(sampler);
        RegexExtractor childExtractor = new RegexExtractor();
        childExtractor.setName("Sampler child extractor");
        childExtractor.setRefName("token");
        request.add(node(childExtractor));
        group.add(request);

        assertEquals("Login extractor", PlanPeekDetails.of(request, root).variables().get(0).source());
    }

    @Test
    void precedingExtractorOutranksUserDefinedVariableAfterSampler() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        JMeterTreeNode group = node(new ThreadGroup());
        root.add(group);
        RegexExtractor extractor = new RegexExtractor();
        extractor.setName("Login extractor");
        extractor.setRefName("token");
        group.add(node(extractor));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setPath("/${token}");
        JMeterTreeNode request = node(sampler);
        group.add(request);

        Arguments laterUserVariables = new Arguments();
        laterUserVariables.setName("Later User Defined Variables");
        laterUserVariables.addArgument("token", "static");
        group.add(node(laterUserVariables));

        assertEquals("Login extractor", PlanPeekDetails.of(request, root).variables().get(0).source());
    }

    @Test
    void ignoresDisabledVariableDefiners() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        JMeterTreeNode group = node(new ThreadGroup());
        root.add(group);
        RegexExtractor disabled = new RegexExtractor();
        disabled.setName("Disabled extractor");
        disabled.setRefName("token");
        disabled.setEnabled(false);
        group.add(node(disabled));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setPath("/${token}");
        JMeterTreeNode request = node(sampler);
        group.add(request);

        assertNull(PlanPeekDetails.of(request, root).variables().get(0).source());
    }

    @Test
    void ignoresVariableDefinersInAnotherThreadGroup() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        JMeterTreeNode firstGroup = node(new ThreadGroup());
        JMeterTreeNode secondGroup = node(new ThreadGroup());
        root.add(firstGroup);
        root.add(secondGroup);
        RegexExtractor extractor = new RegexExtractor();
        extractor.setName("Other group extractor");
        extractor.setRefName("token");
        firstGroup.add(node(extractor));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setPath("/${token}");
        JMeterTreeNode request = node(sampler);
        secondGroup.add(request);

        assertNull(PlanPeekDetails.of(request, root).variables().get(0).source());
    }

    @Test
    void resolvesCsvVariablesFromPropertyBeforeTestRun() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        JMeterTreeNode group = node(new ThreadGroup());
        root.add(group);

        CSVDataSet csv = new CSVDataSet();
        csv.setName("CSV users");
        csv.setProperty("variableNames", "account,region");
        group.add(node(csv));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setPath("/${account}/${region}");
        JMeterTreeNode request = node(sampler);
        group.add(request);

        assertEquals(List.of(
                        new PlanPeekDetails.VariableUse(
                                "account", "CSV users", PlanPeekDetails.Confidence.CONFIRMED),
                        new PlanPeekDetails.VariableUse(
                                "region", "CSV users", PlanPeekDetails.Confidence.CONFIRMED)),
                PlanPeekDetails.of(request, root).variables());
    }

    @Test
    void definiteExtractorBeatsEarlierBlankNamesCsv() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        JMeterTreeNode group = node(new ThreadGroup());
        root.add(group);
        CSVDataSet csv = new CSVDataSet();
        csv.setName("Earlier CSV");
        csv.setVariableNames("");
        group.add(node(csv));

        RegexExtractor extractor = new RegexExtractor();
        extractor.setName("Login extractor");
        extractor.setRefName("token");
        group.add(node(extractor));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setPath("/${token}");
        JMeterTreeNode request = node(sampler);
        group.add(request);

        assertEquals("Login extractor", PlanPeekDetails.of(request, root).variables().get(0).source());
    }

    @Test
    void definiteExtractorBeatsLaterBlankNamesCsv() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        JMeterTreeNode group = node(new ThreadGroup());
        root.add(group);
        RegexExtractor extractor = new RegexExtractor();
        extractor.setName("Login extractor");
        extractor.setRefName("token");
        group.add(node(extractor));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setPath("/${token}");
        JMeterTreeNode request = node(sampler);
        group.add(request);

        CSVDataSet csv = new CSVDataSet();
        csv.setName("Later CSV");
        csv.setVariableNames("");
        group.add(node(csv));

        assertEquals("Login extractor", PlanPeekDetails.of(request, root).variables().get(0).source());
    }

    @Test
    void blankNamesCsvIsUsedAsPossibleHeaderSource() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        JMeterTreeNode group = node(new ThreadGroup());
        root.add(group);
        CSVDataSet csv = new CSVDataSet();
        csv.setName("CSV users");
        csv.setVariableNames("");
        group.add(node(csv));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setPath("/${account}");
        JMeterTreeNode request = node(sampler);
        group.add(request);

        assertEquals(new PlanPeekDetails.VariableUse(
                        "account", "CSV users", PlanPeekDetails.Confidence.POSSIBLE),
                PlanPeekDetails.of(request, root).variables().get(0));
    }

    @Test
    void ignoresGroupScopedDefinersForUncalledTestFragment() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        JMeterTreeNode group = node(new ThreadGroup());
        root.add(group);
        CSVDataSet csv = new CSVDataSet();
        csv.setName("CSV users");
        csv.setProperty("variableNames", "account");
        group.add(node(csv));
        RegexExtractor extractor = new RegexExtractor();
        extractor.setName("Group extractor");
        extractor.setRefName("account");
        group.add(node(extractor));

        JMeterTreeNode fragment = node(new TestFragmentController());
        root.add(fragment);
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setPath("/${account}");
        JMeterTreeNode request = node(sampler);
        fragment.add(request);

        PlanPeekDetails.VariableUse variable = PlanPeekDetails.of(request, root).variables().get(0);
        assertEquals(PlanPeekDetails.Confidence.UNDEFINED, variable.confidence());
        assertNull(variable.source());
    }

    @Test
    void usesPlanWideCsvForUncalledTestFragment() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        CSVDataSet csv = new CSVDataSet();
        csv.setName("Plan-wide CSV");
        csv.setProperty("variableNames", "account");
        root.add(node(csv));

        JMeterTreeNode fragment = node(new TestFragmentController());
        root.add(fragment);
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setPath("/${account}");
        JMeterTreeNode request = node(sampler);
        fragment.add(request);

        assertEquals(new PlanPeekDetails.VariableUse(
                        "account", "Plan-wide CSV", PlanPeekDetails.Confidence.CONFIRMED),
                PlanPeekDetails.of(request, root).variables().get(0));
    }

    @Test
    void scopesTestFragmentVariablesToCallingThreadGroups() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        JMeterTreeNode groupA = node(new ThreadGroup());
        JMeterTreeNode groupB = node(new ThreadGroup());
        root.add(groupA);
        root.add(groupB);

        CSVDataSet csvA = new CSVDataSet();
        csvA.setName("Group A CSV");
        csvA.setProperty("variableNames", "callerCode");
        groupA.add(node(csvA));
        CSVDataSet csvB = new CSVDataSet();
        csvB.setName("Group B CSV");
        csvB.setProperty("variableNames", "callerCode");
        groupB.add(node(csvB));

        TestFragmentController fragmentElement = new TestFragmentController();
        fragmentElement.setName("Shared fragment");
        JMeterTreeNode fragment = node(fragmentElement);
        root.add(fragment);
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setPath("/${callerCode}");
        JMeterTreeNode request = node(sampler);
        fragment.add(request);

        ModuleController caller = new ModuleController();
        caller.setName("Group A module");
        caller.setProperty(new CollectionProperty(
                "ModuleController.node_path", List.of("Root", "Test Plan", "Shared fragment")));
        assertNull(selectedNode(caller));
        groupA.add(node(caller));

        assertEquals("Group A CSV", PlanPeekDetails.of(request, root).variables().get(0).source());
        assertNull(selectedNode(caller));
    }

    @Test
    void resolvesNestedFragmentCallersTransitively() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        JMeterTreeNode groupA = node(new ThreadGroup());
        root.add(groupA);
        CSVDataSet csv = new CSVDataSet();
        csv.setName("Group A CSV");
        csv.setProperty("variableNames", "callerCode");
        groupA.add(node(csv));

        TestFragmentController firstFragmentElement = new TestFragmentController();
        firstFragmentElement.setName("First fragment");
        JMeterTreeNode firstFragment = node(firstFragmentElement);
        root.add(firstFragment);
        TestFragmentController secondFragmentElement = new TestFragmentController();
        secondFragmentElement.setName("Second fragment");
        JMeterTreeNode secondFragment = node(secondFragmentElement);
        firstFragment.add(secondFragment);

        ModuleController firstCaller = new ModuleController();
        firstCaller.setName("Group A caller");
        firstCaller.setProperty(new CollectionProperty(
                "ModuleController.node_path", List.of("Root", "Test Plan", "First fragment")));
        groupA.add(node(firstCaller));
        ModuleController nestedCaller = new ModuleController();
        nestedCaller.setName("Nested caller");
        nestedCaller.setProperty(new CollectionProperty(
                "ModuleController.node_path", List.of("Root", "Test Plan", "First fragment", "Second fragment")));
        firstFragment.add(node(nestedCaller));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setPath("/${callerCode}");
        JMeterTreeNode request = node(sampler);
        secondFragment.add(request);

        assertEquals("Group A CSV", PlanPeekDetails.of(request, root).variables().get(0).source());
    }

    @Test
    void nestedFragmentCallerCyclesTerminateWithoutSelectingUnrelatedGroupVariables() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        JMeterTreeNode unrelatedGroup = node(new ThreadGroup());
        root.add(unrelatedGroup);
        CSVDataSet csv = new CSVDataSet();
        csv.setName("Unrelated CSV");
        csv.setProperty("variableNames", "token");
        unrelatedGroup.add(node(csv));

        TestFragmentController firstFragmentElement = new TestFragmentController();
        firstFragmentElement.setName("First fragment");
        JMeterTreeNode firstFragment = node(firstFragmentElement);
        root.add(firstFragment);
        TestFragmentController secondFragmentElement = new TestFragmentController();
        secondFragmentElement.setName("Second fragment");
        JMeterTreeNode secondFragment = node(secondFragmentElement);
        root.add(secondFragment);

        ModuleController firstCaller = new ModuleController();
        firstCaller.setName("Calls second fragment");
        firstCaller.setProperty(new CollectionProperty(
                "ModuleController.node_path", List.of("Root", "Test Plan", "Second fragment")));
        firstFragment.add(node(firstCaller));
        ModuleController secondCaller = new ModuleController();
        secondCaller.setName("Calls first fragment");
        secondCaller.setProperty(new CollectionProperty(
                "ModuleController.node_path", List.of("Root", "Test Plan", "First fragment")));
        secondFragment.add(node(secondCaller));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setPath("/${token}");
        JMeterTreeNode request = node(sampler);
        secondFragment.add(request);

        PlanPeekDetails.VariableUse variable = PlanPeekDetails.of(request, root).variables().get(0);
        assertEquals(PlanPeekDetails.Confidence.UNDEFINED, variable.confidence());
        assertNull(variable.source());
    }

    @Test
    void readingEveryPlanNodeDoesNotMutateElementPropertiesOrModuleControllerFields() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        ThreadGroup groupElement = new ThreadGroup();
        groupElement.setNumThreads(4);
        groupElement.setRampUp(8);
        groupElement.setSamplerController(loop(2));
        JMeterTreeNode group = node(groupElement);
        root.add(group);

        CSVDataSet csv = new CSVDataSet();
        csv.setProperty("variableNames", "account,region");
        group.add(node(csv));

        RegexExtractor regex = new RegexExtractor();
        regex.setRefName("captured");
        group.add(node(regex));

        Arguments arguments = new Arguments();
        arguments.addArgument("local", "value");
        group.add(node(arguments));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setPath("/${account}/${captured}/${local}/${missing}");
        JMeterTreeNode request = node(sampler);
        ResponseAssertion assertion = new ResponseAssertion();
        assertion.setName("Response assertion");
        request.add(node(assertion));
        group.add(request);

        TestFragmentController fragmentElement = new TestFragmentController();
        fragmentElement.setName("Shared fragment");
        JMeterTreeNode fragment = node(fragmentElement);
        root.add(fragment);
        HTTPSamplerProxy fragmentSampler = new HTTPSamplerProxy();
        fragmentSampler.setPath("/${account}");
        fragment.add(node(fragmentSampler));

        ModuleController caller = new ModuleController();
        caller.setName("Fragment caller");
        caller.setProperty(new CollectionProperty(
                "ModuleController.node_path", List.of("Root", "Test Plan", "Shared fragment")));
        group.add(node(caller));

        Map<TestElement, PropertySnapshot> before = new IdentityHashMap<>();
        Map<ModuleController, Map<String, Object>> moduleFieldsBefore = new IdentityHashMap<>();
        Enumeration<?> nodes = root.preorderEnumeration();
        while (nodes.hasMoreElements()) {
            JMeterTreeNode node = (JMeterTreeNode) nodes.nextElement();
            TestElement element = node.getTestElement();
            before.put(element, snapshotProperties(element));
            if (element instanceof ModuleController module) {
                moduleFieldsBefore.put(module, snapshotModuleControllerFields(module));
            }
        }

        nodes = root.preorderEnumeration();
        while (nodes.hasMoreElements()) {
            JMeterTreeNode node = (JMeterTreeNode) nodes.nextElement();
            PlanPeekDetails.summary(node.getTestElement());
            PlanPeekDetails.of(node, root);
        }

        for (Map.Entry<TestElement, PropertySnapshot> entry : before.entrySet()) {
            PropertySnapshot after = snapshotProperties(entry.getKey());
            assertEquals(entry.getValue().count(), after.count());
            assertEquals(entry.getValue().values(), after.values());
        }
        for (Map.Entry<ModuleController, Map<String, Object>> entry : moduleFieldsBefore.entrySet()) {
            assertEquals(entry.getValue(), snapshotModuleControllerFields(entry.getKey()));
        }
    }

    @Test
    void inspectsHttpSamplerHeadersBodyExtractorsAssertionsAndMasksSecrets() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        JMeterTreeNode group = node(new ThreadGroup());
        root.add(group);

        org.apache.jmeter.protocol.http.control.HeaderManager globalHeaders =
                new org.apache.jmeter.protocol.http.control.HeaderManager();
        globalHeaders.add(new org.apache.jmeter.protocol.http.control.Header("Authorization", "Bearer super-secret"));
        globalHeaders.add(new org.apache.jmeter.protocol.http.control.Header("X-Trace", "abc"));
        group.add(node(globalHeaders));

        ConfigTestElement defaults = new ConfigTestElement();
        defaults.setProperty(TestElement.GUI_CLASS, HttpDefaultsGui.class.getName());
        defaults.setProperty(HTTPSamplerBase.PROTOCOL, "https");
        defaults.setProperty(HTTPSamplerBase.DOMAIN, "api.example.test");
        group.add(node(defaults));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setName("Submit Order");
        sampler.setMethod("POST");
        sampler.setPath("/orders");
        sampler.setPostBodyRaw(true);
        sampler.setProperty(HTTPSamplerBase.CONNECT_TIMEOUT, "3000");
        Arguments bodyArgs = new Arguments();
        HTTPArgument bodyArg = new HTTPArgument("", "{\"sku\":\"${sku}\"}");
        bodyArgs.addArgument(bodyArg);
        sampler.setArguments(bodyArgs);
        JMeterTreeNode req = node(sampler);
        group.add(req);

        org.apache.jmeter.protocol.http.control.HeaderManager localHeaders =
                new org.apache.jmeter.protocol.http.control.HeaderManager();
        localHeaders.add(new org.apache.jmeter.protocol.http.control.Header("Content-Type", "application/json"));
        req.add(node(localHeaders));

        JSONPostProcessor extractor = new JSONPostProcessor();
        extractor.setName("Extract Order ID");
        extractor.setRefNames("orderId");
        extractor.setJsonPathExpressions("$.id");
        req.add(node(extractor));

        ResponseAssertion assertion = new ResponseAssertion();
        assertion.setName("HTTP 201");
        req.add(node(assertion));

        PlanPeekDetails.Inspection info = PlanPeekDetails.inspect(req, root);
        assertEquals("POST", info.method());
        assertEquals("https://api.example.test/orders", info.url());
        assertEquals("https://api.example.test", info.inheritedDefaults());
        assertEquals("{\"sku\":\"${sku}\"}", info.body());
        assertEquals(List.of("HTTP 201"), info.assertions());
        assertEquals(1, info.extractors().size());
        assertEquals("orderId", info.extractors().get(0).variable());
        assertEquals("$.id", info.extractors().get(0).expression());
        assertTrue(info.headers().stream().anyMatch(h -> "Authorization".equals(h.label()) && h.masked()));
        assertTrue(info.headers().stream().anyMatch(h -> "Content-Type".equals(h.label()) && !h.masked()));
        assertTrue(info.sections().stream().anyMatch(s -> "Settings".equals(s.title())
                && s.entries().stream().anyMatch(e -> "Connect timeout".equals(e.label()) && "3000 ms".equals(e.value()))));
        String haystack = PlanPeekDetails.searchableText(req, root).toLowerCase(java.util.Locale.ROOT);
        assertTrue(haystack.contains("submit order"));
        assertTrue(haystack.contains("/orders"));
    }

    @Test
    void inspectsControllersExtractorsAssertionsTimersScriptsCsvAndGenericPluginFallback() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));

        ThreadGroup tg = new ThreadGroup();
        tg.setName("Users");
        tg.setNumThreads(10);
        tg.setRampUp(5);
        tg.setSamplerController(loop(3));
        assertTrue(PlanPeekDetails.inspect(node(tg), root).sections().stream()
                .anyMatch(s -> "Workload".equals(s.title())
                        && s.entries().stream().anyMatch(e -> "10".equals(e.value()))));

        CSVDataSet csv = new CSVDataSet();
        csv.setProperty("filename", "users.csv");
        csv.setProperty("variableNames", "user, pass");
        PlanPeekDetails.Inspection csvInfo = PlanPeekDetails.inspect(node(csv), root);
        assertEquals(List.of("user", "pass"), csvInfo.definedVariables());
        assertEquals("users.csv", PlanPeekDetails.summary(csv));

        IfController ifCtrl = new IfController();
        ifCtrl.setCondition("${ready} == true");
        assertTrue(PlanPeekDetails.inspect(node(ifCtrl), root).codeBlocks().stream()
                .anyMatch(b -> "jexl3".equals(b.language()) && b.code().contains("${ready}")));

        WhileController whileCtrl = new WhileController();
        whileCtrl.setCondition("${hasMore}");
        assertFalse(PlanPeekDetails.inspect(node(whileCtrl), root).codeBlocks().isEmpty());

        org.apache.jmeter.control.ForeachController foreach = new org.apache.jmeter.control.ForeachController();
        foreach.setProperty("ForeachController.inputVal", "items");
        foreach.setProperty("ForeachController.returnVal", "item");
        assertEquals("${items} → ${item}", PlanPeekDetails.summary(foreach));
        assertFalse(PlanPeekDetails.inspect(node(foreach), root).sections().isEmpty());

        org.apache.jmeter.control.TransactionController tx = new org.apache.jmeter.control.TransactionController();
        tx.setGenerateParentSample(true);
        assertFalse(PlanPeekDetails.inspect(node(tx), root).sections().isEmpty());

        org.apache.jmeter.control.ThroughputController tp = new org.apache.jmeter.control.ThroughputController();
        tp.setProperty("ThroughputController.percentThroughput", "50");
        assertFalse(PlanPeekDetails.inspect(node(tp), root).sections().isEmpty());

        RegexExtractor regex = new RegexExtractor();
        regex.setRefName("csrf");
        regex.setRegex("token=(.*)");
        assertEquals("→ csrf", PlanPeekDetails.summary(regex));
        assertTrue(PlanPeekDetails.inspect(node(regex), root).codeBlocks().stream()
                .anyMatch(b -> "regex".equals(b.language())));

        BoundaryExtractor boundary = new BoundaryExtractor();
        boundary.setRefName("bid");
        boundary.setLeftBoundary("<id>");
        boundary.setRightBoundary("</id>");
        assertTrue(PlanPeekDetails.inspect(node(boundary), root).codeBlocks().stream()
                .anyMatch(b -> b.code().contains("<id>")));

        org.apache.jmeter.assertions.DurationAssertion duration = new org.apache.jmeter.assertions.DurationAssertion();
        duration.setAllowedDuration(500);
        assertFalse(PlanPeekDetails.inspect(node(duration), root).sections().isEmpty());

        org.apache.jmeter.timers.ConstantTimer ct = new org.apache.jmeter.timers.ConstantTimer();
        ct.setDelay("250");
        assertEquals("250 ms", PlanPeekDetails.summary(ct));

        org.apache.jmeter.timers.GaussianRandomTimer grt = new org.apache.jmeter.timers.GaussianRandomTimer();
        grt.setDelay("100");
        grt.setRange(50);
        assertFalse(PlanPeekDetails.inspect(node(grt), root).sections().isEmpty());

        org.apache.jmeter.protocol.java.sampler.JSR223Sampler jsr =
                new org.apache.jmeter.protocol.java.sampler.JSR223Sampler();
        jsr.setProperty("scriptLanguage", "groovy");
        jsr.setProperty("script", "log.info('hi')");
        assertEquals("groovy", PlanPeekDetails.summary(jsr));
        assertTrue(PlanPeekDetails.inspect(node(jsr), root).codeBlocks().stream()
                .anyMatch(b -> "groovy".equals(b.language()) && b.code().contains("log.info")));

        ConfigTestElement custom = new ConfigTestElement();
        custom.setProperty("CustomPlugin.endpoint", "wss://example.test");
        custom.setProperty("CustomPlugin.apiToken", "secret-token-value");
        PlanPeekDetails.Inspection customInfo = PlanPeekDetails.inspect(node(custom), root);
        assertTrue(customInfo.sections().stream().flatMap(s -> s.entries().stream())
                .anyMatch(e -> e.label().toLowerCase().contains("token") && e.masked()));
        assertTrue(customInfo.sections().stream().flatMap(s -> s.entries().stream())
                .anyMatch(e -> "wss://example.test".equals(e.value())));
    }

    @Test
    void computesCensusWarningsAndResolvesVariableAndModuleLineageWithoutMutatingFields() {
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        ThreadGroup tgElement = new ThreadGroup();
        tgElement.setSamplerController(loop(1));
        JMeterTreeNode group = node(tgElement);
        root.add(group);

        CSVDataSet csv = new CSVDataSet();
        csv.setName("Users CSV");
        csv.setProperty("variableNames", "user");
        JMeterTreeNode csvNode = node(csv);
        group.add(csvNode);

        HTTPSamplerProxy ok = new HTTPSamplerProxy();
        ok.setPath("/users/${user}");
        JMeterTreeNode okNode = node(ok);
        group.add(okNode);

        HTTPSamplerProxy warn = new HTTPSamplerProxy();
        warn.setPath("/orders/${missingSku}");
        JMeterTreeNode warnNode = node(warn);
        group.add(warnNode);

        TestFragmentController fragElement = new TestFragmentController();
        fragElement.setName("Auth Fragment");
        JMeterTreeNode fragNode = node(fragElement);
        root.add(fragNode);

        ModuleController caller = new ModuleController();
        caller.setName("Call Auth");
        caller.setProperty(new CollectionProperty(
                "ModuleController.node_path", List.of("Root", "Test Plan", "Auth Fragment")));
        JMeterTreeNode callerNode = node(caller);
        group.add(callerNode);

        PlanPeekDetails.Census census = PlanPeekDetails.census(root);
        assertEquals(1, census.threadGroups());
        assertEquals(2, census.requests());
        assertEquals(1, census.warnings());
        assertTrue(PlanPeekDetails.warningNodes(root).contains(warnNode));
        assertFalse(PlanPeekDetails.warningNodes(root).contains(okNode));

        assertEquals(csvNode, PlanPeekDetails.resolveVariableSource("user", okNode, root));
        assertNull(PlanPeekDetails.resolveVariableSource("missingSku", warnNode, root));
        assertEquals(fragNode, PlanPeekDetails.resolveModuleTarget(callerNode, root));
        assertNull(selectedNode(caller));
    }

    private static Object selectedNode(ModuleController module) {
        try {
            Field field = ModuleController.class.getDeclaredField("selectedNode");
            field.setAccessible(true);
            return field.get(module);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Map<String, Object> snapshotModuleControllerFields(ModuleController module) {
        Map<String, Object> fields = new LinkedHashMap<>();
        for (Field field : ModuleController.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            try {
                field.setAccessible(true);
                fields.put(field.getName(), field.get(module));
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
        }
        return fields;
    }

    private static PropertySnapshot snapshotProperties(TestElement element) {
        List<String> values = new ArrayList<>();
        int count = 0;
        PropertyIterator properties = element.propertyIterator();
        while (properties.hasNext()) {
            count += appendPropertySnapshot(properties.next(), values);
        }
        return new PropertySnapshot(List.copyOf(values), count);
    }

    private static int appendPropertySnapshot(JMeterProperty property, List<String> values) {
        values.add(property.getName() + "=" + property.getStringValue());
        int count = 1;
        if (property instanceof MultiProperty multiProperty) {
            PropertyIterator children = multiProperty.iterator();
            while (children.hasNext()) {
                count += appendPropertySnapshot(children.next(), values);
            }
        }
        return count;
    }

    private record PropertySnapshot(List<String> values, int count) {
    }

    private static LoopController loop(int count) {
        LoopController controller = new LoopController();
        controller.setLoops(count);
        return controller;
    }

    @Test
    void throughputControllerUsesActiveStyleAndExecutionUnits() {
        JMeterTreeNode root = node(new TestPlan("Plan"));
        org.apache.jmeter.control.ThroughputController byNumber = new org.apache.jmeter.control.ThroughputController();
        byNumber.setStyle(org.apache.jmeter.control.ThroughputController.BYNUMBER);
        byNumber.setMaxThroughput(5);
        byNumber.setPercentThroughput(100);
        byNumber.setPerThread(true);

        assertEquals("5 executions · per user", PlanPeekDetails.summary(byNumber));
        PlanPeekDetails.Inspection numInspection = PlanPeekDetails.inspect(node(byNumber), root);
        String numDump = numInspection.sections().toString();
        assertTrue(numDump.contains("Total executions"), numDump);
        assertTrue(numDump.contains("5"), numDump);
        assertFalse(numDump.contains("per min"), numDump);

        org.apache.jmeter.control.ThroughputController byPercent = new org.apache.jmeter.control.ThroughputController();
        byPercent.setStyle(org.apache.jmeter.control.ThroughputController.BYPERCENT);
        byPercent.setPercentThroughput(25);
        byPercent.setPerThread(false);

        assertEquals("25.0% executions", PlanPeekDetails.summary(byPercent));
        PlanPeekDetails.Inspection pctInspection = PlanPeekDetails.inspect(node(byPercent), root);
        String pctDump = pctInspection.sections().toString();
        assertTrue(pctDump.contains("Percent executions"), pctDump);
        assertTrue(pctDump.contains("25.0%"), pctDump);
        assertFalse(pctDump.contains("per min"), pctDump);
    }

    @Test
    void mergedHeadersDeduplicatesCaseInsensitivelyWithNearestWinning() {
        JMeterTreeNode root = node(new TestPlan("Plan"));
        JMeterTreeNode group = node(new ThreadGroup());
        root.add(group);

        org.apache.jmeter.protocol.http.control.HeaderManager inherited =
                new org.apache.jmeter.protocol.http.control.HeaderManager();
        inherited.add(new org.apache.jmeter.protocol.http.control.Header("Authorization", "Bearer old-token"));
        inherited.add(new org.apache.jmeter.protocol.http.control.Header("Accept", "application/json"));
        group.add(node(inherited));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setMethod("GET");
        sampler.setPath("/me");
        JMeterTreeNode samplerNode = node(sampler);
        group.add(samplerNode);

        org.apache.jmeter.protocol.http.control.HeaderManager local =
                new org.apache.jmeter.protocol.http.control.HeaderManager();
        local.add(new org.apache.jmeter.protocol.http.control.Header("authorization", "Bearer new-token"));
        samplerNode.add(node(local));

        List<PlanPeekDetails.Entry> headers = PlanPeekDetails.inspect(samplerNode, root).headers();
        assertEquals(2, headers.size());
        assertTrue(headers.stream().anyMatch(e -> "authorization".equals(e.label()) && "Bearer new-token".equals(e.value())));
        assertFalse(headers.stream().anyMatch(e -> "Authorization".equals(e.label())));
    }

    @Test
    void inspectSurfacesUnnamedPostParametersAsBodyEvenWithoutPostBodyRawFlag() {
        JMeterTreeNode root = node(new TestPlan("Plan"));
        HTTPSamplerProxy post = new HTTPSamplerProxy();
        post.setMethod("POST");
        post.setPath("/submit");
        post.setPostBodyRaw(false);
        org.apache.jmeter.config.Arguments args = new org.apache.jmeter.config.Arguments();
        args.addArgument(new org.apache.jmeter.protocol.http.util.HTTPArgument("", "{\"hello\":\"world\"}"));
        post.setArguments(args);

        PlanPeekDetails.Inspection inspection = PlanPeekDetails.inspect(node(post), root);
        assertEquals("{\"hello\":\"world\"}", inspection.body());
        assertTrue(inspection.parameters().isEmpty());
    }

    @Test
    void censusAndWarningNodesRespectThreadGroupScopeAndCsvHeaderFallback() {
        JMeterTreeNode root = node(new TestPlan("Plan"));

        ThreadGroup groupA = new ThreadGroup();
        groupA.setName("Group A");
        JMeterTreeNode nodeA = node(groupA);
        root.add(nodeA);

        CSVDataSet csvA = new CSVDataSet();
        csvA.setName("Accounts CSV");
        csvA.setProperty("variableNames", "account");
        nodeA.add(node(csvA));

        ThreadGroup groupB = new ThreadGroup();
        groupB.setName("Group B");
        JMeterTreeNode nodeB = node(groupB);
        root.add(nodeB);

        HTTPSamplerProxy usesOtherGroupVar = new HTTPSamplerProxy();
        usesOtherGroupVar.setName("Uses Group A Var");
        usesOtherGroupVar.setMethod("GET");
        usesOtherGroupVar.setPath("/accounts/${account}");
        JMeterTreeNode otherGroupReq = node(usesOtherGroupVar);
        nodeB.add(otherGroupReq);

        ThreadGroup groupC = new ThreadGroup();
        groupC.setName("Group C");
        JMeterTreeNode nodeC = node(groupC);
        root.add(nodeC);

        CSVDataSet headerCsv = new CSVDataSet();
        headerCsv.setName("Header CSV");
        headerCsv.setProperty("filename", "users.csv");
        headerCsv.setProperty("variableNames", "");
        nodeC.add(node(headerCsv));

        HTTPSamplerProxy usesHeaderCsv = new HTTPSamplerProxy();
        usesHeaderCsv.setName("Uses Header CSV");
        usesHeaderCsv.setMethod("GET");
        usesHeaderCsv.setPath("/users/${email}");
        JMeterTreeNode headerReq = node(usesHeaderCsv);
        nodeC.add(headerReq);

        var warnings = PlanPeekDetails.warningNodes(root);
        assertTrue(warnings.contains(otherGroupReq), "variable from another thread group must warn");
        assertFalse(warnings.contains(headerReq), "POSSIBLE CSV header variable must not warn");
        assertEquals(1, PlanPeekDetails.census(root).warnings());
    }

    @Test
    void mergedHeadersKeepsDuplicateEntriesWithinSingleManagerAndOverridesAncestors() {
        JMeterTreeNode root = node(new TestPlan("Plan"));
        JMeterTreeNode group = node(new ThreadGroup());
        root.add(group);

        org.apache.jmeter.protocol.http.control.HeaderManager ancestor =
                new org.apache.jmeter.protocol.http.control.HeaderManager();
        ancestor.add(new org.apache.jmeter.protocol.http.control.Header("x-trace", "ancestor-trace"));
        ancestor.add(new org.apache.jmeter.protocol.http.control.Header("Accept", "*/*"));
        group.add(node(ancestor));

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setMethod("GET");
        sampler.setPath("/trace");
        JMeterTreeNode samplerNode = node(sampler);
        group.add(samplerNode);

        org.apache.jmeter.protocol.http.control.HeaderManager local =
                new org.apache.jmeter.protocol.http.control.HeaderManager();
        local.add(new org.apache.jmeter.protocol.http.control.Header("X-Trace", "first"));
        local.add(new org.apache.jmeter.protocol.http.control.Header("X-Trace", "second"));
        samplerNode.add(node(local));

        List<PlanPeekDetails.Entry> headers = PlanPeekDetails.inspect(samplerNode, root).headers();
        assertEquals(3, headers.size(), headers.toString());
        assertEquals(2, headers.stream().filter(h -> "X-Trace".equals(h.label())).count());
        assertTrue(headers.stream().anyMatch(h -> "first".equals(h.value())));
        assertTrue(headers.stream().anyMatch(h -> "second".equals(h.value())));
        assertFalse(headers.stream().anyMatch(h -> "ancestor-trace".equals(h.value())));
        assertTrue(headers.stream().anyMatch(h -> "Accept".equals(h.label()) && "*/*".equals(h.value())));
    }

    @Test
    void maskSecretPreservesAuthSchemeOnlyOnAuthorizationHeaders() {
        assertEquals("••••••••", PlanPeekDetails.maskSecret("Bearer super-secret"));
        assertEquals("••••••••", PlanPeekDetails.maskSecret("Password", "my pass phrase"));
        assertEquals("••••••••", PlanPeekDetails.maskSecret("X-Api-Key", "Bearer secret-key"));
        assertEquals("Bearer ••••••••", PlanPeekDetails.maskSecret("Authorization", "Bearer super-secret"));
        assertEquals("Basic ••••••••", PlanPeekDetails.maskSecret("Proxy-Authorization", "Basic dXNlcjpwYXNz"));
        assertEquals("••••••••", PlanPeekDetails.maskSecret("Authorization", "opaque-token-without-scheme"));
    }

    @Test
    void inspectsSizeAssertionOperatorsJsonPathAndGaussianTimerRange() {
        JMeterTreeNode root = node(new TestPlan("Plan"));

        org.apache.jmeter.assertions.SizeAssertion size = new org.apache.jmeter.assertions.SizeAssertion();
        size.setAllowedSize(1024L);
        size.setCompOper(org.apache.jmeter.assertions.SizeAssertion.LESSTHANEQUAL);
        assertEquals("≤ 1024 bytes", PlanPeekDetails.summary(size));
        String sizeDump = PlanPeekDetails.inspect(node(size), root).sections().toString();
        assertTrue(sizeDump.contains("Less than or equal"), sizeDump);
        assertTrue(sizeDump.contains("1024 bytes"), sizeDump);

        org.apache.jmeter.assertions.JSONPathAssertion json = new org.apache.jmeter.assertions.JSONPathAssertion();
        json.setJsonPath("$.status");
        json.setExpectedValue("ok");
        json.setJsonValidationBool(true);
        assertEquals("$.status", PlanPeekDetails.summary(json));
        String jsonDump = PlanPeekDetails.inspect(node(json), root).sections().toString();
        assertTrue(jsonDump.contains("$.status"), jsonDump);
        assertTrue(jsonDump.contains("ok"), jsonDump);

        org.apache.jmeter.timers.GaussianRandomTimer timer = new org.apache.jmeter.timers.GaussianRandomTimer();
        timer.setDelay("300");
        timer.setRange(75.0);
        assertEquals("300 ms ± 75.0 ms", PlanPeekDetails.summary(timer));
        String timerDump = PlanPeekDetails.inspect(node(timer), root).sections().toString();
        assertTrue(timerDump.contains("75.0 ms"), timerDump);
    }

    private static JMeterTreeNode node(TestElement element) {
        return new JMeterTreeNode(element, null);
    }
}
