package org.qainsights.jmeter.ai.gui;

import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.event.KeyEvent;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JButton;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.accessibility.AccessibleRole;
import javax.accessibility.AccessibleState;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class SegmentedControlTest {

    @Test
    void wrapLayoutReportsTwoRowsAtTheAvailableWidth() {
        JPanel panel = new JPanel(new WrapLayout());
        JLabel first = new JLabel("first");
        JLabel second = new JLabel("second");
        first.setPreferredSize(new Dimension(60, 20));
        second.setPreferredSize(new Dimension(60, 20));
        panel.add(first);
        panel.add(second);

        Dimension preferred = ((WrapLayout) panel.getLayout()).preferredLayoutSizeForWidth(panel, 100);

        assertEquals(44, preferred.height);
    }

    @Test
    void compactTrackCentersItsSegmentsVertically() {
        JComboBox<String> combo = new JComboBox<>(new String[]{"s", "min", "h"});
        int trackHeight = UiTokens.CONTROL_HEIGHT - UiTokens.SPACE_2;
        SegmentedControl<String> control = new SegmentedControl<>(combo, value -> value,
                FlowLayout.RIGHT, UiTokens.SPACE_2, 2, trackHeight);

        int preferredWidth = control.getPreferredSize().width;
        control.setSize(Math.max(1, preferredWidth / 2), trackHeight);
        assertEquals(preferredWidth, control.getPreferredSize().width);

        control.setSize(200, trackHeight);
        control.doLayout();

        JButton firstPill = (JButton) control.getComponent(0);
        assertEquals(trackHeight, control.getPreferredSize().height);
        assertEquals((trackHeight - firstPill.getPreferredSize().height) / 2, firstPill.getY());
        assertEquals(UiTokens.SPACE_1, firstPill.getX());
        control.setSize(preferredWidth, trackHeight);
        control.doLayout();
        JButton lastPill = (JButton) control.getComponent(control.getComponentCount() - 1);
        assertEquals(UiTokens.SPACE_1,
                control.getWidth() - (lastPill.getX() + lastPill.getWidth()));
    }

    @Test
    void fieldShellKeepsCompactSegmentsOnOneRow() {
        JComboBox<String> combo = new JComboBox<>(new String[]{"s", "min", "h"});
        SegmentedControl<String> control = new SegmentedControl<>(combo, value -> value,
                FlowLayout.RIGHT, UiTokens.SPACE_2, 2, UiTokens.CONTROL_HEIGHT - UiTokens.SPACE_2);
        int preferredWidth = control.getPreferredSize().width;
        FieldShell shell = new FieldShell(new JTextField(), control);
        shell.setSize(240, UiTokens.CONTROL_HEIGHT);
        shell.doLayout();
        JPanel trailingSlot = (JPanel) shell.getComponent(1);
        trailingSlot.doLayout();
        control.doLayout();

        assertTrue(control.getWidth() >= preferredWidth);
        assertEquals(UiTokens.SPACE_2,
                trailingSlot.getWidth() - control.getX() - control.getWidth());
        assertEquals((UiTokens.CONTROL_HEIGHT - control.getPreferredSize().height) / 2,
                control.getY());
        assertEquals(((JButton) control.getComponent(0)).getY(),
                ((JButton) control.getComponent(2)).getY());
    }

    @Test
    void comboAndSegmentedControlStayBoundInBothDirections() {
        JComboBox<String> combo = new JComboBox<>(new String[]{"one", "two", "three"});
        SegmentedControl<String> control = new SegmentedControl<>(combo, value -> value);

        combo.setSelectedItem("three");
        assertEquals(2, control.selectedIndex());

        ((JButton) control.getComponent(0)).doClick();
        assertEquals("one", combo.getSelectedItem());
        assertEquals(0, control.selectedIndex());
    }

    @Test
    void arrowKeyEventsOnFocusedSegmentsMoveSelectionAndFocusSkippingDisabledSegments() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        AtomicReference<JFrame> frameRef = new AtomicReference<>();
        AtomicReference<JComboBox<String>> comboRef = new AtomicReference<>();
        AtomicReference<JButton> chatRef = new AtomicReference<>();
        AtomicReference<JButton> agentRef = new AtomicReference<>();
        AtomicReference<JButton> askRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            JComboBox<String> combo = new JComboBox<>(new String[] {"Chat", "Disabled", "Agent", "Ask"});
            combo.setSelectedItem("Agent");
            SegmentedControl<String> control = new SegmentedControl<>(combo, value -> value);
            control.setItemEnabled("Disabled", false);
            JFrame frame = new JFrame();
            frame.add(control);
            frame.setSize(420, 100);
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
            control.buttonFor("Chat").requestFocusInWindow();

            frameRef.set(frame);
            comboRef.set(combo);
            chatRef.set((JButton) control.buttonFor("Chat"));
            agentRef.set((JButton) control.buttonFor("Agent"));
            askRef.set((JButton) control.buttonFor("Ask"));
        });
        Robot robot = new Robot();
        try {
            robot.waitForIdle();
            JButton chat = chatRef.get();
            JButton agent = agentRef.get();
            JButton ask = askRef.get();
            assertTrue(chat.isFocusOwner());

            dispatchKey(chat, KeyEvent.VK_RIGHT);
            robot.waitForIdle();
            assertEquals("Agent", comboRef.get().getSelectedItem());
            assertTrue(agent.isFocusOwner());

            dispatchKey(agent, KeyEvent.VK_RIGHT);
            robot.waitForIdle();
            assertEquals("Ask", comboRef.get().getSelectedItem());
            assertTrue(ask.isFocusOwner());

            dispatchKey(ask, KeyEvent.VK_LEFT);
            robot.waitForIdle();
            assertEquals("Agent", comboRef.get().getSelectedItem());
            assertTrue(agent.isFocusOwner());
        } finally {
            SwingUtilities.invokeAndWait(() -> frameRef.get().dispose());
        }
    }

    private static void dispatchKey(JButton button, int keyCode) throws Exception {
        SwingUtilities.invokeAndWait(() -> button.dispatchEvent(new KeyEvent(
                button, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0,
                keyCode, KeyEvent.CHAR_UNDEFINED)));
    }

    @Test
    void segmentsExposeRadioRoleAndCheckedSelectionState() {
        JComboBox<String> combo = new JComboBox<>(new String[]{"Chat", "Agent"});
        SegmentedControl<String> control = new SegmentedControl<>(combo, value -> value);
        JButton chat = (JButton) control.getComponent(0);
        JButton agent = (JButton) control.getComponent(1);

        assertEquals(AccessibleRole.RADIO_BUTTON, chat.getAccessibleContext().getAccessibleRole());
        assertTrue(chat.getAccessibleContext().getAccessibleStateSet().contains(AccessibleState.CHECKED));
        combo.setSelectedItem("Agent");
        assertTrue(agent.getAccessibleContext().getAccessibleStateSet().contains(AccessibleState.CHECKED));
        assertTrue(!chat.getAccessibleContext().getAccessibleStateSet().contains(AccessibleState.CHECKED));
    }
}
