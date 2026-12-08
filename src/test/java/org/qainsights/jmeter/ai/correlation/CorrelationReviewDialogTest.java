package org.qainsights.jmeter.ai.correlation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class CorrelationReviewDialogTest {
    @ParameterizedTest
    @ValueSource(ints = {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED})
    void popupTriggerSelectsAndApprovesTheClickedRow(int eventId) throws Exception {
        withDialog(dialog -> {
            var first = new CorrelationCandidate();
            var clicked = new CorrelationCandidate();
            dialog.updateResults(List.of(first, clicked));
            JTable table = candidateTable(dialog);
            table.setRowSelectionInterval(0, 0);
            dialog.pack();
            var cell = table.getCellRect(1, 1, true);
            var trigger = new MouseEvent(table, eventId, 0, 0,
                    cell.x + 2, cell.y + 2, 1, true, MouseEvent.BUTTON3);

            dialog.setVisible(true);
            table.dispatchEvent(trigger);

            assertEquals(1, table.getSelectedRow());
            JPopupMenu menu = (JPopupMenu) MenuSelectionManager.defaultManager().getSelectedPath()[0];
            assertTrue(menu.isVisible());
            JMenuItem approve = (JMenuItem) menu.getComponent(0);
            assertEquals("Approve", approve.getText());
            approve.doClick();
            assertEquals(CorrelationCandidate.Status.PENDING, first.getStatus());
            assertEquals(CorrelationCandidate.Status.APPROVED, clicked.getStatus());
        });
    }

    @Test
    void tableEnterClicksDefaultApplyOnlyWhenEnabled() throws Exception {
        withDialog(dialog -> {
            dialog.updateResults(List.of(new CorrelationCandidate(), new CorrelationCandidate()));
            JTable table = candidateTable(dialog);
            table.changeSelection(0, 1, false, false);
            JButton apply = dialog.getRootPane().getDefaultButton();
            assertEquals("Apply Approved", apply.getText());
            Arrays.stream(apply.getActionListeners()).forEach(apply::removeActionListener);
            AtomicInteger clicks = new AtomicInteger();
            apply.addActionListener(e -> clicks.incrementAndGet());

            assertFalse(apply.isEnabled());
            pressTableEnter(table);
            assertEquals(0, clicks.get());
            assertEquals(0, table.getSelectedRow());

            table.setValueAt(true, 0, 0);
            assertTrue(apply.isEnabled());
            pressTableEnter(table);
            assertEquals(1, clicks.get());
            assertEquals(0, table.getSelectedRow());
        });
    }

    private static void withDialog(Consumer<CorrelationReviewDialog> check) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            var dialog = new CorrelationReviewDialog(null);
            try {
                check.accept(dialog);
            } finally {
                MenuSelectionManager.defaultManager().clearSelectedPath();
                dialog.dispose();
            }
        });
    }

    private static JTable candidateTable(CorrelationReviewDialog dialog) {
        return findTable(dialog.getContentPane());
    }

    private static JTable findTable(java.awt.Container container) {
        for (java.awt.Component child : container.getComponents()) {
            if (child instanceof JTable table) {
                return table;
            }
            if (child instanceof JScrollPane pane && pane.getViewport().getView() instanceof JTable table) {
                return table;
            }
            if (child instanceof java.awt.Container nested) {
                JTable found = findTable(nested);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void pressTableEnter(JTable table) {
        KeyStroke enter = KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0);
        Object binding = table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).get(enter);
        var event = new KeyEvent(table, KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_ENTER, '\n');
        assertTrue(SwingUtilities.notifyAction(table.getActionMap().get(binding), enter, event, table, 0));
    }
}
