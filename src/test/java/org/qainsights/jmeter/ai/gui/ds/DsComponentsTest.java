package org.qainsights.jmeter.ai.gui.ds;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.accessibility.AccessibleRole;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DsComponentsTest {

    @Test
    void aControlWithItsOwnBackgroundLeavesTheOutlineWhole() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JComboBox<String> filled = new JComboBox<>() {
                @Override
                public void paint(Graphics graphics) {
                    graphics.setColor(Color.MAGENTA);
                    graphics.fillRect(0, 0, getWidth(), getHeight());
                }
            };
            assertArrayEquals(outline(new DsField(new JTextField())), outline(new DsField(filled)));
        });
    }

    /** The top and bottom rows of a field, where its outline runs. */
    private static int[] outline(DsField field) {
        field.setSize(120, 32);
        field.doLayout();
        BufferedImage image = new BufferedImage(120, 32, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        field.paint(graphics);
        graphics.dispose();
        int[] pixels = new int[4 * 120];
        image.getRGB(0, 0, 120, 2, pixels, 0, 120);
        image.getRGB(0, 30, 120, 2, pixels, 240, 120);
        return pixels;
    }

    @Test
    void plainPillIsSizedForTheTrackedLabelItPaints() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DsPill pill = new DsPill("Sampler", DsPill.Tone.SUCCESS);
            java.awt.Insets insets = pill.getInsets();
            int expected = insets.left + insets.right
                    + org.qainsights.jmeter.ai.gui.theme.TextRendering.width("Sampler", pill.getFont());
            assertEquals(expected, pill.getPreferredSize().width);
            assertEquals(expected, pill.getMinimumSize().width);
            assertTrue(pill.getMaximumSize().width >= expected);

            BufferedImage image = new BufferedImage(120, 30, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = image.createGraphics();
            try {
                pill.setSize(pill.getPreferredSize());
                pill.paint(g);
            } finally {
                g.dispose();
            }
        });
    }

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

            // Accessible name tracks setText() and exposes AccessibleAction when clickable.
            pill.setText("Updated");
            assertEquals("Updated", pill.getAccessibleContext().getAccessibleName());
            javax.accessibility.AccessibleAction a11yAction = pill.getAccessibleContext().getAccessibleAction();
            assertNotNull(a11yAction);
            assertEquals(1, a11yAction.getAccessibleActionCount());
            assertTrue(a11yAction.doAccessibleAction(0));
            assertEquals(2, clicks.get());

            // Right-click must not invoke onClick.
            pill.dispatchEvent(new java.awt.event.MouseEvent(
                    pill, java.awt.event.MouseEvent.MOUSE_ENTERED, System.currentTimeMillis(), 0, 5, 5, 0, false));
            pill.dispatchEvent(new java.awt.event.MouseEvent(
                    pill, java.awt.event.MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(),
                    java.awt.event.InputEvent.BUTTON3_DOWN_MASK, 5, 5, 1, false, java.awt.event.MouseEvent.BUTTON3));
            pill.dispatchEvent(new java.awt.event.MouseEvent(
                    pill, java.awt.event.MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(),
                    0, 5, 5, 1, false, java.awt.event.MouseEvent.BUTTON3));
            assertEquals(2, clicks.get());

            DsPill staticPill = new DsPill("Static", DsPill.Tone.WARNING);
            assertFalse(staticPill.isClickable());
            assertEquals(AccessibleRole.LABEL, staticPill.getAccessibleContext().getAccessibleRole());
            assertEquals(null, staticPill.getAccessibleContext().getAccessibleAction());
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

            // Narrow DsCard header must never overlap title and caption.
            DsCard timing = new DsCard(DsCard.Variant.FLAT, "Timing", "Blank fields use the defaults shown");
            timing.setSize(220, 80);
            timing.doLayout();
            java.awt.Container header = timing.titleLabel().getParent();
            header.doLayout();
            java.awt.Component caption = header.getComponent(1);
            assertTrue(caption.getX() >= timing.titleLabel().getX() + timing.titleLabel().getWidth(),
                    "Caption should start to the right of the title without overlap");
        });
    }

    @Test
    void dsFieldSupportsSuffixInvalidEnabledAndPreservesCallerTrailingLabel() throws Exception {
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

            // Caller-supplied trailing JLabel keeps its custom foreground on refreshTheme().
            JLabel customTrailing = new JLabel("Custom");
            java.awt.Color customColor = java.awt.Color.MAGENTA;
            customTrailing.setForeground(customColor);
            DsField customField = new DsField(new JTextField(), customTrailing);
            customField.refreshTheme();
            assertEquals(customColor, customTrailing.getForeground());
        });
    }

    @Test
    void dsPopupTableAndScrollPaneStyleCleanly() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DsPopup popup = new DsPopup();
            popup.add(new JLabel("Item"));
            paintToImage(popup, 180, 80);

            JPopupMenu menu = new JPopupMenu();
            JMenuItem initiallyDisabled = new JMenuItem("Approve");
            initiallyDisabled.setEnabled(false);
            menu.add(initiallyDisabled);
            menu.addSeparator();
            JMenu sub = new JMenu("More");
            sub.add(new JMenuItem("Reset"));
            menu.add(sub);
            assertEquals(menu, DsPopup.styleMenu(menu));
            initiallyDisabled.setEnabled(true);
            assertEquals(org.qainsights.jmeter.ai.gui.theme.ThemeColors.foreground(),
                    initiallyDisabled.getForeground());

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
    void thinScrollBarSurvivesLookAndFeelRefresh() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            javax.swing.JScrollBar bar = new javax.swing.JScrollBar(javax.swing.JScrollBar.VERTICAL);
            DsScrollPane.thinBar(bar);
            Object thinUi = bar.getUI().getClass();

            bar.updateUI();

            assertEquals(thinUi, bar.getUI().getClass());
        });
    }

    @Test
    void scrollThumbFollowsTheAccentWithoutAReload() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Object previous = UIManager.get("FeatherWand.accent");
            try {
                javax.swing.JScrollBar bar =
                        new javax.swing.JScrollBar(javax.swing.JScrollBar.VERTICAL, 0, 50, 0, 100);
                DsScrollPane.thinBar(bar);
                bar.setSize(10, 200);
                bar.doLayout();
                for (Color accent : ThemeColors.ACCENT_PRESETS) {
                    UIManager.put("FeatherWand.accent", accent);
                    var image = new BufferedImage(10, 200, BufferedImage.TYPE_INT_ARGB);
                    var graphics = image.createGraphics();
                    bar.paint(graphics);
                    graphics.dispose();
                    assertEquals(ThemeColors.scrollThumb(false, false), new Color(image.getRGB(5, 50)));
                }
            } finally {
                UIManager.put("FeatherWand.accent", previous);
            }
        });
    }

    @Test
    void dsDialogEliminatesOsChromePreservesTitleAndHandlesEscapeResizeAndMaximize() throws Exception {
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
            DsDialog fixedDialog = new DsDialog(null, "Shortcuts", null, null, false, false);
            try {
                assertTrue(dialog.isUndecorated());
                assertTrue(dialog.isResizable());
                assertFalse(fixedDialog.isResizable());
                assertEquals("Workload Designer", dialog.getTitle());
                assertEquals("Workload Designer", dialog.dialogHeader().titleText());
                assertTrue(dialog.isEdgeResizable());
                assertTrue(dialog.dialogHeader().maximizeButton().isVisible());

                dialog.pack();
                dialog.setSize(600, 420);
                dialog.validate();
                // Header top edge routes to edge resize rather than window drag.
                assertTrue(dialog.beginEdgeResize(dialog.dialogHeader(), new java.awt.Point(200, 1),
                        new java.awt.Point(200, 1)));
                dialog.endEdgeResize();
                assertFalse(dialog.beginEdgeResize(dialog.dialogHeader(), new java.awt.Point(200, 20),
                        new java.awt.Point(200, 20)));

                dialog.toggleMaximize();
                assertTrue(dialog.isMaximized());
                dialog.prepareForDrag(new java.awt.Point(300, 15));
                assertFalse(dialog.isMaximized());
                assertEquals(600, dialog.getWidth());

                SwingUtilities.updateComponentTreeUI(dialog);
                assertEquals(org.qainsights.jmeter.ai.gui.theme.ThemeColors.canvas(),
                        dialog.bodyPanel().getBackground());

                Object escKey = dialog.getRootPane()
                        .getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW)
                        .get(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
                assertNotNull(escKey);
                dialog.getRootPane().getActionMap().get(escKey)
                        .actionPerformed(new ActionEvent(dialog, ActionEvent.ACTION_PERFORMED, ""));
                assertTrue(closed.get());
            } finally {
                dialog.dispose();
                fixedDialog.dispose();
            }
        });
    }

    @Test
    void dsDialogFocusesFirstBodyInputBeforeHeaderButtons() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires display (Xvfb) for JDialog");
        SwingUtilities.invokeAndWait(() -> {
            DsDialog dialog = new DsDialog(null, "Form", "Subtitle", null, false, true);
            JTextField firstInput = new JTextField(16);
            DsButton save = new DsButton("Save", DsButton.Kind.PRIMARY);
            javax.swing.JPanel form = new javax.swing.JPanel();
            form.add(new DsField(firstInput));
            form.add(save);
            dialog.bodyPanel().add(form, java.awt.BorderLayout.CENTER);
            try {
                dialog.pack();
                dialog.setVisible(true);
                assertEquals(firstInput, dialog.getFocusTraversalPolicy().getInitialComponent(dialog));
                // Header buttons remain reachable via normal Tab traversal.
                java.awt.Component afterSave = dialog.getFocusTraversalPolicy().getComponentAfter(dialog, save);
                assertTrue(afterSave == dialog.dialogHeader().maximizeButton()
                        || afterSave == dialog.dialogHeader().closeButton());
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

    @Test
    void dsToastShowsOnePerWindowAndKeepsErrorsUntilDismissed() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            javax.swing.JFrame frame = new javax.swing.JFrame();
            try {
                frame.setSize(300, 700);
                frame.setVisible(true);
                String longMessage = "Could not save preference to user.properties: " + "path ".repeat(30);

                DsToast first = DsToast.info(frame.getContentPane(), "Nothing to export yet.");
                assertNotNull(first);
                assertTrue(DsToast.Tone.INFO.visibleMillis() > 0);
                assertEquals(AccessibleRole.ALERT, first.getAccessibleContext().getAccessibleRole());
                assertEquals("Notice: Nothing to export yet.", first.getAccessibleContext().getAccessibleName());

                DsToast error = DsToast.error(frame.getContentPane(), longMessage);
                assertTrue(first.isDismissed(), "a new notice replaces the previous one");
                assertEquals(0, DsToast.Tone.ERROR.visibleMillis(), "errors stay until dismissed");
                javax.swing.JLayeredPane layered = frame.getLayeredPane();
                assertEquals(layered, error.getParent());
                assertTrue(error.getX() >= 0 && error.getX() + error.getWidth() <= layered.getWidth());
                assertTrue(error.getY() >= 0 && error.getY() + error.getHeight() <= layered.getHeight());
                assertTrue(error.getHeight() > first.getHeight(), "long text wraps instead of clipping");
                paintToImage(error, error.getWidth(), error.getHeight());

                java.awt.Font before = javax.swing.UIManager.getFont("Label.font");
                java.awt.Font buttonBefore = javax.swing.UIManager.getFont("Button.font");
                try {
                    javax.swing.UIManager.put("Label.font", before.deriveFont(before.getSize2D() * 2f));
                    javax.swing.UIManager.put("Button.font", buttonBefore.deriveFont(buttonBefore.getSize2D() * 1.5f));
                    int heightBefore = error.getHeight();
                    SwingUtilities.updateComponentTreeUI(error);
                    assertTrue(error.getHeight() > heightBefore, "open notice follows zoom");
                    javax.swing.JTextArea body = findAll(error, javax.swing.JTextArea.class).get(0);
                    javax.swing.JButton close = findAll(error, javax.swing.JButton.class).get(0);
                    error.doLayout();
                    java.awt.Insets insets = error.getInsets();
                    assertTrue(body.getWidth() + close.getPreferredSize().width
                                    <= error.getWidth() - insets.left - insets.right,
                            "text is measured against the zoomed button");
                    body.setSize(body.getWidth(), Short.MAX_VALUE);
                    assertTrue(body.getPreferredSize().height + insets.top + insets.bottom <= error.getHeight(),
                            "last wrapped line is not clipped");
                    assertTrue(error.getY() >= 0 && error.getY() + error.getHeight() <= layered.getHeight());
                } finally {
                    javax.swing.UIManager.put("Label.font", before);
                    javax.swing.UIManager.put("Button.font", buttonBefore);
                }

                javax.swing.JPanel narrow = new javax.swing.JPanel();
                frame.getContentPane().setLayout(null);
                frame.getContentPane().add(narrow);
                narrow.setBounds(0, 0, 200, 200);
                DsToast inNarrowPane = DsToast.warning(narrow, longMessage);
                assertTrue(inNarrowPane.getWidth() > narrow.getWidth(), "narrow owner falls back to the window");
                assertTrue(inNarrowPane.getY() >= 0
                        && inNarrowPane.getY() + inNarrowPane.getHeight() <= layered.getHeight());
                error = inNarrowPane;

                error.dismiss();
                error.dismiss();
                assertTrue(error.isDismissed());
                assertEquals(null, error.getParent());
            } finally {
                frame.dispose();
            }
        });
    }

    private static <T> java.util.List<T> findAll(java.awt.Container root, Class<T> type) {
        java.util.List<T> found = new java.util.ArrayList<>();
        for (java.awt.Component child : root.getComponents()) {
            if (type.isInstance(child)) {
                found.add(type.cast(child));
            }
            if (child instanceof java.awt.Container container) {
                found.addAll(findAll(container, type));
            }
        }
        return found;
    }
}
