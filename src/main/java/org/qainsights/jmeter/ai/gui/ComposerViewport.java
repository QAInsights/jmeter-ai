package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.IntSupplier;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import org.qainsights.jmeter.ai.gui.composer.RichComposerPane;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** A resizable, scrolling editor above the fixed composer controls. */
final class ComposerViewport extends JPanel {
    private static final int GRIP_HEIGHT = UiTokens.SPACE_3;

    private final RichComposerPane input;
    private final IntSupplier availableHeight;
    private final JScrollPane scrollPane;
    private int manualHeight;

    ComposerViewport(RichComposerPane input, IntSupplier availableHeight) {
        this(input, availableHeight, null);
    }

    ComposerViewport(RichComposerPane input, IntSupplier availableHeight, AttachmentBar attachments) {
        super(new BorderLayout());
        this.input = input;
        this.availableHeight = availableHeight;
        setOpaque(false);

        scrollPane = new JScrollPane(input) {
            @Override
            public boolean isValidateRoot() {
                return false;
            }

            @Override
            public Dimension getPreferredSize() {
                Dimension size = super.getPreferredSize();
                int automaticHeight = Math.min(size.height, input.preferredViewportHeight());
                size.height = boundedHeight(manualHeight == 0 ? automaticHeight : manualHeight);
                return size;
            }
        };
        scrollPane.setBorder(BorderFactory.createEmptyBorder());
        scrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scrollPane.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
        org.qainsights.jmeter.ai.gui.ds.DsScrollPane.thinBar(scrollPane.getVerticalScrollBar());
        scrollPane.setOpaque(false);
        scrollPane.getViewport().setOpaque(false);
        add(scrollPane, BorderLayout.CENTER);

        JPanel gripRow = new JPanel(new GridBagLayout());
        gripRow.setOpaque(false);
        gripRow.add(new ResizeGrip());
        if (attachments != null) {
            GridBagConstraints belowGrip = new GridBagConstraints();
            belowGrip.gridy = 1;
            belowGrip.weightx = 1;
            belowGrip.fill = GridBagConstraints.HORIZONTAL;
            gripRow.add(attachments, belowGrip);
        }
        add(gripRow, BorderLayout.NORTH);
    }

    private int boundedHeight(int requestedHeight) {
        int minimum = input.preferredMinimumHeight();
        int available = availableHeight.getAsInt();
        int maximum = available > 0 ? Math.max(1, available - GRIP_HEIGHT) : input.preferredViewportHeight();
        int effectiveMinimum = available > 0 ? Math.min(minimum, maximum) : minimum;
        return Math.max(effectiveMinimum, Math.min(maximum, requestedHeight));
    }

    private void resizeTo(int height) {
        manualHeight = boundedHeight(height);
        revalidate();
    }

    private final class ResizeGrip extends JPanel {
        private int initialY;
        private int initialHeight;
        private boolean hovered;
        private boolean dragging;

        ResizeGrip() {
            setOpaque(false);
            setFocusable(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.N_RESIZE_CURSOR));
            setToolTipText("Drag to resize \u00B7 Double-click to reset");
            setPreferredSize(new Dimension(UiTokens.SPACE_6 * 2, GRIP_HEIGHT));
            getAccessibleContext().setAccessibleName("Resize message box");
            getAccessibleContext().setAccessibleDescription("Use Up and Down to resize, or Home to reset.");
            addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent event) {
                    repaint();
                }

                @Override
                public void focusLost(FocusEvent event) {
                    repaint();
                }
            });

            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent event) {
                    hovered = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent event) {
                    hovered = false;
                    repaint();
                }

                @Override
                public void mouseClicked(MouseEvent event) {
                    if (SwingUtilities.isLeftMouseButton(event) && event.getClickCount() == 2) {
                        resetHeight();
                    }
                }

                @Override
                public void mousePressed(MouseEvent event) {
                    if (SwingUtilities.isLeftMouseButton(event)) {
                        initialY = event.getYOnScreen();
                        initialHeight = scrollPane.getPreferredSize().height;
                        dragging = true;
                        requestFocusInWindow();
                        repaint();
                    }
                }

                @Override
                public void mouseDragged(MouseEvent event) {
                    if (dragging) {
                        resizeTo(initialHeight + initialY - event.getYOnScreen());
                    }
                }

                @Override
                public void mouseReleased(MouseEvent event) {
                    if (SwingUtilities.isLeftMouseButton(event)) {
                        dragging = false;
                        repaint();
                    }
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
            bindArrow(KeyEvent.VK_UP, "expand", UiTokens.SPACE_4);
            bindArrow(KeyEvent.VK_DOWN, "shrink", -UiTokens.SPACE_4);
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_HOME, 0), "reset");
            getActionMap().put("reset", new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent event) {
                    resetHeight();
                }
            });
        }

        private void resetHeight() {
            manualHeight = 0;
            revalidate();
            repaint();
        }

        private void bindArrow(int keyCode, String action, int change) {
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(keyCode, 0), action);
            getActionMap().put(action, new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent event) {
                    resizeTo(scrollPane.getPreferredSize().height + change);
                }
            });
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g2 = (Graphics2D) graphics.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                boolean focused = isFocusOwner();
                g2.setColor(hovered || dragging || focused ? ThemeColors.accent()
                        : ThemeColors.blend(ThemeColors.secondaryText(), ThemeColors.elevatedSurface(), 0.55f));
                int width = UiTokens.SPACE_8;
                int x = (getWidth() - width) / 2;
                int y = getHeight() / 2;
                g2.fillRoundRect(x, y - 1, width, 3, 3, 3);
                if (focused) {
                    g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1,
                            UiTokens.RADIUS_SMALL, UiTokens.RADIUS_SMALL);
                }
            } finally {
                g2.dispose();
            }
        }
    }
}
