package org.qainsights.jmeter.ai.gui.ds;

import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.accessibility.AccessibleRole;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DsComponentsTest {

    @Test
    void dsButtonSupportsAllKindsCompactAndIconOnly() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (DsButton.Kind kind : DsButton.Kind.values()) {
                DsButton button = new DsButton("Action", kind);
                assertEquals(kind, button.kind());
                assertTrue(button.getPreferredSize().height >= UiTokens.CONTROL_HEIGHT);
                paintToImage(button, 120, 36);

                button.setEnabled(false);
                paintToImage(button, 120, 36);
            }

            DsButton compact = new DsButton("Compact", DsButton.Kind.OUTLINED).compact();
            assertTrue(compact.isCompact());
            assertTrue(compact.getPreferredSize().height >= UiTokens.COMPACT_CONTROL_HEIGHT);

            DsButton iconBtn = new DsButton("X", DsButton.Kind.GHOST).iconOnly(28);
            assertEquals(new Dimension(28, 28), iconBtn.getPreferredSize());
        });
    }

    @Test
    void dsPillSupportsSemanticTonesStatusDotAndKeyboardActivation() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AtomicInteger clicks = new AtomicInteger();
            DsPill pill = new DsPill("Approved", DsPill.Tone.SUCCESS)
                    .withStatusDot(true)
                    .monoFont()
                    .onClick(clicks::incrementAndGet);

            assertEquals(DsPill.Tone.SUCCESS, pill.tone());
            assertNotNull(pill.getIcon());
            assertTrue(pill.isClickable());
            assertEquals(AccessibleRole.PUSH_BUTTON, pill.getAccessibleContext().getAccessibleRole());
            assertTrue(pill.getPreferredSize().height >= UiTokens.PILL_HEIGHT);
            paintToImage(pill, 120, 28);

            Object actionKey = pill.getInputMap(DsPill.WHEN_FOCUSED)
                    .get(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0));
            assertNotNull(actionKey);
            pill.getActionMap().get(actionKey).actionPerformed(new ActionEvent(pill, ActionEvent.ACTION_PERFORMED, ""));
            assertEquals(1, clicks.get());

            DsPill staticPill = new DsPill("Static", DsPill.Tone.WARNING);
            assertFalse(staticPill.isClickable());
            assertEquals(AccessibleRole.LABEL, staticPill.getAccessibleContext().getAccessibleRole());
        });
    }

    @Test
    void dsCardSupportsAllVariantsHeaderTrailingAndFooter() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (DsCard.Variant variant : DsCard.Variant.values()) {
                DsCard card = new DsCard(variant, "Title", "Caption");
                card.body().add(new JLabel("Body"));
                card.footer().add(new JLabel("Footer"));
                card.setHeaderTrailing(new DsPill("Active", DsPill.Tone.ACCENT));
                card.refreshTheme();
                paintToImage(card, 260, 120);
            }
        });
    }

    @Test
    void dsFieldSupportsSuffixInvalidAndEnabledPropagation() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTextField input = new JTextField("150");
            DsField field = new DsField(input, "req/s");
            assertEquals(input, field.control());
            assertFalse(field.isInvalid());
            assertTrue(field.getPreferredSize().height >= UiTokens.CONTROL_HEIGHT);

            field.setInvalid(true);
            assertTrue(field.isInvalid());
            paintToImage(field, 180, 32);

            field.setEnabled(false);
            assertFalse(input.isEnabled());
            paintToImage(field, 180, 32);
        });
    }

    @Test
    void dsPopupTableAndScrollPaneStyleCleanly() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DsPopup popup = new DsPopup();
            popup.add(new JLabel("Item"));
            paintToImage(popup, 180, 80);

            JPopupMenu menu = new JPopupMenu();
            menu.add(new JMenuItem("Approve"));
            menu.addSeparator();
            JMenu sub = new JMenu("More");
            sub.add(new JMenuItem("Reset"));
            menu.add(sub);
            assertEquals(menu, DsPopup.styleMenu(menu));

            JTable table = new JTable(new Object[][] {{"csrfToken", "JSON"}}, new Object[] {"Var", "Type"});
            DsTable.style(table);
            assertEquals(UiTokens.TABLE_ROW_HEIGHT, table.getRowHeight());
            assertTrue(table.getFillsViewportHeight());

            JScrollPane scrollPane = new JScrollPane(table);
            DsScrollPane.style(scrollPane);
            assertNotNull(scrollPane.getBorder());
            assertEquals(16, scrollPane.getVerticalScrollBar().getUnitIncrement());
        });
    }

    @Test
    void dsDialogEliminatesOsChromePreservesTitleAndHandlesEscapeAndMaximize() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires display (Xvfb) for JDialog");
        SwingUtilities.invokeAndWait(() -> {
            AtomicBoolean closed = new AtomicBoolean();
            DsDialog dialog = new DsDialog(null, "Workload Designer", "Configure shape", null, false, true) {
                @Override
                protected void handleCloseRequested() {
                    closed.set(true);
                    super.handleCloseRequested();
                }
            };
            try {
                assertTrue(dialog.isUndecorated());
                assertEquals("Workload Designer", dialog.getTitle());
                assertEquals("Workload Designer", dialog.dialogHeader().titleText());
                assertTrue(dialog.isEdgeResizable());
                assertTrue(dialog.dialogHeader().maximizeButton().isVisible());

                dialog.setSize(600, 420);
                dialog.toggleMaximize();
                assertTrue(dialog.isMaximized());
                dialog.toggleMaximize();
                assertFalse(dialog.isMaximized());

                Object escKey = dialog.getRootPane()
                        .getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW)
                        .get(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
                assertNotNull(escKey);
                dialog.getRootPane().getActionMap().get(escKey)
                        .actionPerformed(new ActionEvent(dialog, ActionEvent.ACTION_PERFORMED, ""));
                assertTrue(closed.get());
            } finally {
                dialog.dispose();
            }
        });
    }

    private static void paintToImage(javax.swing.JComponent component, int width, int height) {
        component.setSize(width, height);
        component.doLayout();
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = image.createGraphics();
        try {
            component.paint(g2);
        } finally {
            g2.dispose();
        }
    }
}
