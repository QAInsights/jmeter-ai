package org.qainsights.jmeter.ai.gui;

import java.util.ArrayList;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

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
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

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
        JMeterTreeNode root = node(new TestPlan("Checkout load test"));
        ThreadGroup group = new ThreadGroup();
        group.setName("Checkout users");
        group.setProperty(AbstractThreadGroup.NUM_THREADS, "${__P(users,7)}");
        group.setRampUp(60);
        LoopController loop = new LoopController();
        loop.setLoops(10);
        group.setSamplerController(loop);
        JMeterTreeNode groupNode = node(group);
        root.add(groupNode);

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
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        for (int i = 0; i < 200; i++) {
            Argument argument = new Argument();
            argument.setName("A" + i);
            root.add(node(argument));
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
        JMeterTreeNode root = node(new TestPlan("Test Plan"));
        for (int i = 0; i < 20; i++) {
            HTTPSamplerProxy sampler = new HTTPSamplerProxy();
            sampler.setName("x".repeat(500));
            root.add(node(sampler));
        }

        try (MockedStatic<GuiPackage> gui = mockStatic(GuiPackage.class)) {
            gui.when(GuiPackage::getInstance).thenReturn(null);
            String outline = PlanOutline.format(root);
            assertTrue(outline.length() <= 6000);
            assertTrue(outline.endsWith("more elements not shown"));
        }
    }

    @Test
    void skipsTheHiddenJMeterTreeRoot() {
        JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Test Plan"));
        try (MockedStatic<GuiPackage> gui = mockStatic(GuiPackage.class)) {
            gui.when(GuiPackage::getInstance).thenReturn(null);
            String outline = PlanOutline.format((JMeterTreeNode) model.getRoot());
            assertTrue(outline.startsWith(HEADER + "\n- TestPlan \"Test Plan\""));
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
        JMeterTreeNode root = node(new TestPlan("Checkout load test"));
        ThreadGroup group = new ThreadGroup();
        group.setProperty(AbstractThreadGroup.NUM_THREADS, "${USERS}");
        group.setRampUp(60);
        LoopController loop = new LoopController();
        loop.setLoops(10);
        group.setSamplerController(loop);
        JMeterTreeNode groupNode = node(group);
        root.add(groupNode);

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

    private record PropertySnapshot(List<String> values, int count) {
    }

}
