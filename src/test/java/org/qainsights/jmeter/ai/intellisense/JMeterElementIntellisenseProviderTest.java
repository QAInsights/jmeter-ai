package org.qainsights.jmeter.ai.intellisense;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.ThreadGroup;
import org.junit.jupiter.api.Test;

class JMeterElementIntellisenseProviderTest {

    @Test
    void filtersLiveTreeElementsWithTypeAndPath() {
        JMeterElementIntellisenseProvider provider = new JMeterElementIntellisenseProvider(this::tree);

        List<ElementMention> matches = provider.suggestions("log");

        assertEquals(1, matches.size());
        ElementMention mention = matches.get(0);
        assertEquals("Login API", mention.name());
        assertEquals("HTTP Request", mention.type());
        assertEquals("Test Plan / Smoke Group", mention.path());
        assertEquals("HTTP Request · Test Plan / Smoke Group", mention.description());
    }

    @Test
    void exactMatchRequiresOneUnambiguousName() {
        JMeterElementIntellisenseProvider provider = new JMeterElementIntellisenseProvider(this::tree);

        assertTrue(provider.exactMatch("Login API").isPresent());
        assertTrue(provider.exactMatch("login api").isPresent());
        assertTrue(provider.exactMatch("missing").isEmpty());
    }

    @Test
    void blankQueryReturnsTreeElementsInOrder() {
        JMeterElementIntellisenseProvider provider = new JMeterElementIntellisenseProvider(this::tree);

        List<ElementMention> matches = provider.suggestions("");

        assertEquals("Test Plan", matches.get(0).name());
        assertEquals("Smoke Group", matches.get(1).name());
        assertEquals("Login API", matches.get(2).name());
    }

    @Test
    void collapsesDuplicateSyntheticTestPlanWrapperInPaths() {
        JMeterTreeNode outer = new JMeterTreeNode(tree().getTestElement(), null);
        JMeterTreeNode inner = tree();
        outer.add(inner);
        JMeterElementIntellisenseProvider provider = new JMeterElementIntellisenseProvider(() -> outer);

        List<ElementMention> matches = provider.suggestions("log");

        assertEquals("Test Plan / Smoke Group", matches.get(0).path());
        assertEquals(1, provider.allElements().stream().filter(m -> m.name().equals("Test Plan")).count());
    }

    private JMeterTreeNode tree() {
        TestPlan plan = new TestPlan();
        plan.setName("Test Plan");
        plan.setProperty(TestElement.GUI_CLASS, "org.apache.jmeter.control.gui.TestPlanGui");
        ThreadGroup group = new ThreadGroup();
        group.setName("Smoke Group");
        group.setProperty(TestElement.GUI_CLASS, "org.apache.jmeter.threads.gui.ThreadGroupGui");
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setName("Login API");
        sampler.setProperty(TestElement.GUI_CLASS,
                "org.apache.jmeter.protocol.http.control.gui.HttpTestSampleGui");

        JMeterTreeNode root = new JMeterTreeNode(plan, null);
        JMeterTreeNode groupNode = new JMeterTreeNode(group, null);
        groupNode.add(new JMeterTreeNode(sampler, null));
        root.add(groupNode);
        return root;
    }
}
