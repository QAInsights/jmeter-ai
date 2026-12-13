package org.qainsights.jmeter.ai.gui;

import java.awt.GraphicsEnvironment;
import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class ToolActivityGroupTest {

    @Test
    void liveActivityFollowsOnlyWhileItsInnerViewportIsPinned() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        JFrame frame = new JFrame();
        ToolActivityGroup group = new ToolActivityGroup();
        try {
            var pane = (JScrollPane) ((javax.swing.JPanel) group.getComponent(1)).getComponent(0);
            var bar = pane.getVerticalScrollBar();
            SwingUtilities.invokeAndWait(() -> {
                frame.add(group, java.awt.BorderLayout.NORTH);
                for (int i = 0; i < 40; i++) {
                    group.addLine("Activity line " + i);
                }
                frame.setSize(380, 330);
                frame.setVisible(true);
                frame.validate();
            });
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(bar.isVisible());
                assertTrue(ChatScroller.isPinnedToBottom(pane));
                group.addLine("A new activity line while pinned");
                frame.validate();
            });
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(ChatScroller.isPinnedToBottom(pane));
                bar.setValueIsAdjusting(true);
                bar.setValue(10);
                bar.setValueIsAdjusting(false);
                group.addLine("A new activity line while unpinned");
                frame.validate();
            });
            SwingUtilities.invokeAndWait(() -> assertEquals(10, bar.getValue()));
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                group.dispose();
                frame.dispose();
            });
        }
    }

    @Test
    void startsRunningAndExpanded() {
        ToolActivityGroup group = new ToolActivityGroup();
        try {
            assertTrue(group.isRunning());
            assertFalse(group.isCollapsed());
            assertEquals(0, group.getLineCount());
        } finally {
            group.dispose();
        }
    }

    @Test
    void addLineAccumulatesText() {
        ToolActivityGroup group = new ToolActivityGroup();
        try {
            group.addLine("add_element 'HTTP Request'");
            group.addLine("done in 12ms");

            assertEquals(2, group.getLineCount());
            assertEquals("add_element 'HTTP Request'\ndone in 12ms", group.getText());
        } finally {
            group.dispose();
        }
    }

    @Test
    void longSingleLineResultIsShortInTheRowButWholeInTheCopiedText() {
        ToolActivityGroup group = new ToolActivityGroup();
        try {
            String result = "\u2190 " + "x".repeat(5000);
            group.addLine(result);

            assertEquals(result, group.getText());
            java.util.List<javax.swing.JLabel> labels = new java.util.ArrayList<>();
            collectLabels(group, labels);
            assertTrue(labels.stream().noneMatch(label -> label.getText() != null && label.getText().length() > 301));
        } finally {
            group.dispose();
        }
    }

    private static void collectLabels(java.awt.Container parent, java.util.List<javax.swing.JLabel> out) {
        for (java.awt.Component child : parent.getComponents()) {
            if (child instanceof javax.swing.JLabel label) {
                out.add(label);
            }
            if (child instanceof java.awt.Container container) {
                collectLabels(container, out);
            }
        }
    }

    @Test
    void summaryCountsErrorRowsOnceAndPreservesToolCallCount() {
        ToolActivityGroup group = new ToolActivityGroup();
        try {
            var header = (javax.swing.JLabel) group.getComponent(0);
            group.addLine("→ ERROR in a tool name");
            group.addLine("← No ERROR");
            assertFalse(header.getText().contains(" error"));
            group.addLine("→ Inspect missing element");
            group.addLine("← ERROR [not_found] Missing\nERROR detail");
            assertTrue(header.getText().contains("2 tool calls · 1 error"));
            group.addLine("→ Inspect another missing element");
            group.addLine("← ERROR [not_found] Missing");
            group.finish();
            assertTrue(group.isCollapsed());
            assertTrue(header.getText().contains("3 tool calls · 2 errors"));
        } finally {
            group.dispose();
        }
    }

    @Test
    void finishStopsSpinnerAndAutoCollapses() {
        ToolActivityGroup group = new ToolActivityGroup();
        try {
            group.addLine("line");
            group.finish();

            assertFalse(group.isRunning());
            assertTrue(group.isCollapsed());

            // Finishing twice is safe
            group.finish();
            assertFalse(group.isRunning());
        } finally {
            group.dispose();
        }
    }

    @Test
    void collapseTogglesBodyVisibility() {
        ToolActivityGroup group = new ToolActivityGroup();
        try {
            group.setCollapsed(true);
            assertTrue(group.isCollapsed());
            group.setCollapsed(false);
            assertFalse(group.isCollapsed());
        } finally {
            group.dispose();
        }
    }

    @Test
    void bodyAndHeaderMeetContrastInDarkDarculaPalette() {
        Object oldBg = javax.swing.UIManager.put("Panel.background", new java.awt.Color(0x2B, 0x2B, 0x2B));
        Object oldFg = javax.swing.UIManager.put("Label.foreground", new java.awt.Color(0xBB, 0xBB, 0xBB));
        Object oldDisabled = javax.swing.UIManager.put("Label.disabledForeground", new java.awt.Color(0x55, 0x55, 0x55));
        ToolActivityGroup group = new ToolActivityGroup();
        try {
            group.addLine("→ tool_call");
            group.finish();
            group.applyTheme();
            java.awt.Color surface = org.qainsights.jmeter.ai.gui.theme.ThemeColors.subtleSurface();
            javax.swing.JLabel header = (javax.swing.JLabel) group.getComponent(0);
            assertTrue(org.qainsights.jmeter.ai.gui.theme.ThemeColors.contrastRatio(
                    header.getForeground(), surface) >= 4.5);
        } finally {
            group.dispose();
            javax.swing.UIManager.put("Panel.background", oldBg);
            javax.swing.UIManager.put("Label.foreground", oldFg);
            javax.swing.UIManager.put("Label.disabledForeground", oldDisabled);
        }
    }
}
