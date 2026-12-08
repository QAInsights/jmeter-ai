package org.qainsights.jmeter.ai.service.session;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TestPlanContextTest {
    @Test
    void firstSaveStillMatchesTheSamePlansUnsavedChat() {
        var gui = mock(GuiPackage.class);
        when(gui.getTreeModel()).thenReturn(new JMeterTreeModel());
        try (var guiLookup = mockStatic(GuiPackage.class)) {
            guiLookup.when(GuiPackage::getInstance).thenReturn(gui);
            var unsaved = TestPlanContext.currentForRun();
            when(gui.getTestPlanFile()).thenReturn("saved.jmx");
            assertTrue(TestPlanContext.currentForRun().matchesChatPlan(unsaved.key()));

            when(gui.getTreeModel()).thenReturn(new JMeterTreeModel());
            assertFalse(TestPlanContext.currentForRun().matchesChatPlan(unsaved.key()));
        }
    }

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

            when(gui.getTreeModel()).thenReturn(new JMeterTreeModel());
            assertNotEquals(original.key(), TestPlanContext.currentForRun().key());
        }
    }
}
