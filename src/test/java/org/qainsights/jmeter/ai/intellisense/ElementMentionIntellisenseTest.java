package org.qainsights.jmeter.ai.intellisense;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.List;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.composer.RichComposerPane;

class ElementMentionIntellisenseTest {

    @Test
    void selectedLiveElementInsertsInlineTokenInsteadOfPlaintext() throws Exception {
        RichComposerPane composer = new RichComposerPane(4, 20);
        composer.setText("Check @log");
        composer.setCaretPosition(composer.getDocument().getLength());
        InputBoxIntellisense intellisense = new InputBoxIntellisense(composer);
        intellisense.setElementProvider(new JMeterElementIntellisenseProvider(this::tree));

        Method mixed = InputBoxIntellisense.class.getDeclaredMethod("mixedSuggestions", String.class);
        mixed.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<String> suggestions = (List<String>) mixed.invoke(intellisense, "@log");
        assertTrue(suggestions.contains("Login API"));
        int elementIndex = suggestions.indexOf("Login API");
        intellisense.popup().suggestionList.setListData(suggestions.toArray(new String[0]));
        intellisense.popup().setSelectedIndex(elementIndex);

        Method insert = InputBoxIntellisense.class.getDeclaredMethod("insertSelectedCommand");
        insert.setAccessible(true);
        insert.invoke(intellisense);

        assertEquals(1, composer.tokenCount());
        assertEquals("Login API", composer.tokens().get(0).label());
        assertEquals("Check @[Login API | HTTP Request | Test Plan] ", composer.serializedText());
    }

    private JMeterTreeNode tree() {
        TestPlan plan = new TestPlan();
        plan.setName("Test Plan");
        plan.setProperty(TestElement.GUI_CLASS, "org.apache.jmeter.control.gui.TestPlanGui");
        HTTPSamplerProxy sampler = new HTTPSamplerProxy();
        sampler.setName("Login API");
        sampler.setProperty(TestElement.GUI_CLASS,
                "org.apache.jmeter.protocol.http.control.gui.HttpTestSampleGui");
        JMeterTreeNode root = new JMeterTreeNode(plan, null);
        root.add(new JMeterTreeNode(sampler, null));
        return root;
    }
}
