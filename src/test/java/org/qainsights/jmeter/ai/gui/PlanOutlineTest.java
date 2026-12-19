package org.qainsights.jmeter.ai.gui;

import java.util.ArrayList;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.SwingUtilities;

import org.apache.jmeter.config.Argument;
import org.apache.jmeter.control.IfController;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.MultiProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class PlanOutlineTest {
    private static final String PROPERTY = "jmeter.ai.chat.plan_outline";
    private static final String HEADER =
            "Current JMeter test plan outline (live, read-only, may include unsaved edits):";

    @BeforeAll
    static void initializeJMeter() {
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties("nonexistent.properties");
        }
    }

    @Test
    void formatsTheLivePlanWithNestedElementsSummariesAndDisabledState() {
        TestPlanTree tree = planTree("Checkout load test");
        JMeterTreeNode root = tree.root();
        JMeterTreeNode plan = tree.plan();
        ThreadGroup group = new ThreadGroup();
        group.setName("Checkout users");
        group.setProperty(AbstractThreadGroup.NUM_THREADS, "${__P(users,7)}");
        group.setRampUp(60);
        LoopController loop = new LoopController();
        loop.setLoops(10);
        group.setSamplerController(loop);
        JMeterTreeNode groupNode = node(group);
        plan.add(groupNode);

        HTTPSamplerProxy login = new HTTPSamplerProxy();
        login.setName("Login");
        login.setMethod("POST");
        login.setPath("/login");
        groupNode.add(node(login));

        IfController conditional = new IfController();
        conditional.setName("If cart has items");
        conditional.setCondition("${CART_COUNT} > 0");
        conditional.setEnabled(false);
        JMeterTreeNode conditionalNode = node(conditional);
        groupNode.add(conditionalNode);

        HTTPSamplerProxy cart = new HTTPSamplerProxy();
        cart.setName("Cart request");
        cart.setMethod("GET");
        cart.setPath("/cart");
        conditionalNode.add(node(cart));

        try (MockedStatic<GuiPackage> gui = mockStatic(GuiPackage.class)) {
            gui.when(GuiPackage::getInstance).thenReturn(null);
            assertEquals("""
                    Current JMeter test plan outline (live, read-only, may include unsaved edits):
                    - TestPlan "Checkout load test"
                      - ThreadGroup "Checkout users": ${__P(users,7)} users · ramp-up 60s · 10 loops
                        - HTTPSamplerProxy "Login": POST /login
                        - IfController "If cart has items": ${CART_COUNT} > 0 (disabled)
                          - HTTPSamplerProxy "Cart request": GET /cart""",
                    PlanOutline.format(root));
        }
    }

    @Test
    void capsTheOutlineAtTwoHundredElementsAndReportsTheRemainder() {
        TestPlanTree tree = planTree("Test Plan");
        JMeterTreeNode root = tree.root();
        JMeterTreeNode plan = tree.plan();
        for (int i = 0; i < 200; i++) {
            Argument argument = new Argument();
            argument.setName("A" + i);
            plan.add(node(argument));
        }

        try (MockedStatic<GuiPackage> gui = mockStatic(GuiPackage.class)) {
            gui.when(GuiPackage::getInstance).thenReturn(null);
            String outline = PlanOutline.format(root);
            assertEquals(200, outline.lines().filter(line -> line.contains("\"")).count());
            assertTrue(outline.endsWith("- … 1 more elements not shown"));
        }
    }

    @Test
    void capsTheOutlineAtSixThousandCharacters() {
        TestPlanTree tree = planTree("Test Plan");
        JMeterTreeNode root = tree.root();
        JMeterTreeNode plan = tree.plan();
        for (int i = 0; i < 20; i++) {
            HTTPSamplerProxy sampler = new HTTPSamplerProxy();
            sampler.setName("x".repeat(500));
            plan.add(node(sampler));
        }

        try (MockedStatic<GuiPackage> gui = mockStatic(GuiPackage.class)) {
            gui.when(GuiPackage::getInstance).thenReturn(null);
            String outline = PlanOutline.format(root);
            assertTrue(outline.length() <= 6000);
            assertTrue(outline.endsWith("more elements not shown"));
        }
    }

    @Test
    void omitsTheHiddenRootAndFormatsTheTestPlanOnlyOnce() {
        TestPlanTree tree = planTree("Test Plan");
        try (MockedStatic<GuiPackage> gui = mockStatic(GuiPackage.class)) {
            gui.when(GuiPackage::getInstance).thenReturn(null);
            String outline = PlanOutline.format(tree.root());
            assertTrue(outline.startsWith(HEADER + "\n- TestPlan \"Test Plan\""));
            assertEquals(1, outline.lines().filter(line -> line.equals("- TestPlan \"Test Plan\"")).count());
            assertFalse(outline.contains("Hidden tree root"));
        }
    }

    @Test
    void currentFlushesEditorValuesBeforeReadingThePlan() throws Exception {
        String previous = JMeterUtils.getProperty(PROPERTY);
        JMeterUtils.setProperty(PROPERTY, "true");
        GuiPackage guiPackage = mock(GuiPackage.class);
        JMeterTreeModel model = mock(JMeterTreeModel.class);
        TestPlanTree tree = planTree("Current plan");
        when(guiPackage.getTreeModel()).thenReturn(model);
        when(model.getRoot()).thenReturn(tree.root());
        try {
            SwingUtilities.invokeAndWait(() -> {
                try (MockedStatic<GuiPackage> gui = mockStatic(GuiPackage.class)) {
                    gui.when(GuiPackage::getInstance).thenReturn(guiPackage);
                    assertTrue(PlanOutline.current().contains("- TestPlan \"Current plan\""));
                }

                InOrder calls = inOrder(guiPackage);
                calls.verify(guiPackage).updateCurrentNode();
            });
        } finally {
            if (previous == null) {
                JMeterUtils.getJMeterProperties().remove(PROPERTY);
            } else {
                JMeterUtils.setProperty(PROPERTY, previous);
            }
        }
    }

    @Test
    void redactsUrlUserinfoFromElementSummaries() {
        TestPlanTree tree = planTree("Credentials");
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setName("Authenticated request");
        sampler.setPath("https://user:pass@example.test/x");
        tree.plan().add(node(sampler));

        try (MockedStatic<GuiPackage> gui = mockStatic(GuiPackage.class)) {
            gui.when(GuiPackage::getInstance).thenReturn(null);
            String outline = PlanOutline.format(tree.root());
            assertTrue(outline.contains(
                    "- HTTPSamplerProxy \"Authenticated request\": GET https://***@example.test/x"));
            assertFalse(outline.contains("user:pass"));
        }
    }

    @Test
    void preservesAtSignsInUrlQueryValues() {
        TestPlanTree tree = planTree("Query email");
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setName("Email query");
        sampler.setPath("https://example.test?email=a@b.test");
        tree.plan().add(node(sampler));

        try (MockedStatic<GuiPackage> gui = mockStatic(GuiPackage.class)) {
            gui.when(GuiPackage::getInstance).thenReturn(null);
            String outline = PlanOutline.format(tree.root());
            assertTrue(outline.contains("- HTTPSamplerProxy \"Email query\": GET https://example.test?email=a@b.test"));
        }
    }

    @Test
    void attachChangesOnlyTheFinalUserTurnAndLeavesTheSourceHistoryUntouched() {
        List<String> history = List.of("first question", "first answer", "last question");

        List<String> attached = PlanOutline.attach(history, "plan outline");

        assertEquals(List.of("first question", "first answer",
                "plan outline\n\nQuestion: last question"), attached);
        assertEquals(List.of("first question", "first answer", "last question"), history);
        assertFalse(attached == history);
    }

    @Test
    void attachReturnsTheInputForBlankOutlinesOrExistingTestPlanContext() {
        List<String> history = List.of("question");
        assertSame(history, PlanOutline.attach(history, "  "));

        List<String> testPlanHistory = List.of(
                "Here is the context of the current JMeter test plan\n\nserialized plan\n\nQuestion: question");
        assertSame(testPlanHistory, PlanOutline.attach(testPlanHistory, "outline"));
        List<String> completedHistory = List.of("question", "answer");
        assertSame(completedHistory, PlanOutline.attach(completedHistory, "outline"));
    }

    @Test
    void currentReturnsEmptyWhenPlanOutlineIsDisabled() {
        String previous = JMeterUtils.getProperty(PROPERTY);
        JMeterUtils.setProperty(PROPERTY, "false");
        try {
            assertEquals("", PlanOutline.current());
        } finally {
            if (previous == null) {
                JMeterUtils.getJMeterProperties().remove(PROPERTY);
            } else {
                JMeterUtils.setProperty(PROPERTY, previous);
            }
        }
    }

    @Test
    void currentReturnsEmptyWhenThereIsNoGuiPackage() throws Exception {
        String previous = JMeterUtils.getProperty(PROPERTY);
        JMeterUtils.setProperty(PROPERTY, "true");
        try {
            assertEquals("", PlanOutline.current());
        } finally {
            if (previous == null) {
                JMeterUtils.getJMeterProperties().remove(PROPERTY);
            } else {
                JMeterUtils.setProperty(PROPERTY, previous);
            }
        }
    }

    @Test
    void formattingDoesNotChangeAnyElementProperties() {
        TestPlanTree tree = planTree("Checkout load test");
        JMeterTreeNode root = tree.root();
        JMeterTreeNode plan = tree.plan();
        ThreadGroup group = new ThreadGroup();
        group.setProperty(AbstractThreadGroup.NUM_THREADS, "${USERS}");
        group.setRampUp(60);
        LoopController loop = new LoopController();
        loop.setLoops(10);
        group.setSamplerController(loop);
        JMeterTreeNode groupNode = node(group);
        plan.add(groupNode);

        IfController conditional = new IfController();
        conditional.setCondition("${READY}");
        conditional.setEnabled(false);
        JMeterTreeNode conditionalNode = node(conditional);
        groupNode.add(conditionalNode);

        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setMethod("GET");
        sampler.setPath("/${PATH}");
        conditionalNode.add(node(sampler));

        Map<TestElement, PropertySnapshot> before = new IdentityHashMap<>();
        Enumeration<?> nodes = root.preorderEnumeration();
        while (nodes.hasMoreElements()) {
            JMeterTreeNode node = (JMeterTreeNode) nodes.nextElement();
            before.put(node.getTestElement(), snapshotProperties(node.getTestElement()));
        }

        try (MockedStatic<GuiPackage> gui = mockStatic(GuiPackage.class)) {
            gui.when(GuiPackage::getInstance).thenReturn(null);
            PlanOutline.format(root);
        }

        for (Map.Entry<TestElement, PropertySnapshot> entry : before.entrySet()) {
            PropertySnapshot after = snapshotProperties(entry.getKey());
            assertEquals(entry.getValue().count(), after.count());
            assertEquals(entry.getValue().values(), after.values());
        }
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

    private static JMeterTreeNode node(TestElement element) {
        return new JMeterTreeNode(element, null);
    }

    private static TestPlanTree planTree(String name) {
        JMeterTreeNode root = node(new TestPlan("Hidden tree root"));
        JMeterTreeNode plan = node(new TestPlan(name));
        root.add(plan);
        return new TestPlanTree(root, plan);
    }

    private record TestPlanTree(JMeterTreeNode root, JMeterTreeNode plan) {
    }

    private record PropertySnapshot(List<String> values, int count) {
    }

}
