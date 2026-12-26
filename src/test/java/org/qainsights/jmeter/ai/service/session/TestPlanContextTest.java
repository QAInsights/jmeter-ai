package org.qainsights.jmeter.ai.service.session;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TestPlanContextTest {
    @Test
    void unsavedRunIdentitySurvivesRenameButNotReplacingThePlan() {
        var gui = mock(GuiPackage.class);
        var model = new JMeterTreeModel();
        when(gui.getTreeModel()).thenReturn(model);
        try (var guiLookup = mockStatic(GuiPackage.class)) {
            guiLookup.when(GuiPackage::getInstance).thenReturn(gui);
            var original = TestPlanContext.currentForRun();
            assertTrue(original.isPresent());
            var node = (JMeterTreeNode) model.getTestPlan().getArray()[0];
            node.setName("Renamed plan");

            var renamed = TestPlanContext.currentForRun();
            assertEquals("Renamed plan", renamed.displayName());
            assertEquals(original.key(), renamed.key());
            assertEquals(renamed, TestPlanContext.current());
            assertFalse(original.matchesFirstSave());
            when(gui.getTestPlanFile()).thenReturn("saved.jmx");
            assertTrue(original.matchesFirstSave());
            assertFalse(TestPlanContext.currentForRun().matchesFirstSave());

            when(gui.getTreeModel()).thenReturn(new JMeterTreeModel());
            assertFalse(original.matchesFirstSave());
            when(gui.getTestPlanFile()).thenReturn(null);
            assertNotEquals(original.key(), TestPlanContext.currentForRun().key());
        }
    }
}
