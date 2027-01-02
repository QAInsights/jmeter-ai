package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.EventQueue;
import java.awt.FlowLayout;
import java.awt.Point;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.OverlayLayout;
import javax.swing.SwingUtilities;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Wraps the transcript {@link JScrollPane} with a floating "Latest" pill that
 * appears when the user scrolls up away from the bottom of the conversation.
 */
final class TranscriptScrollContainer extends JPanel {

    private final JScrollPane scrollPane;
    private final QuietButton jumpButton;
    private final SelectionQuoteLayer quoteLayer;
    private boolean following = true;
    private boolean followQueued;
    private int previousValue;
    private int previousExtent;
    private int previousMaximum;

    TranscriptScrollContainer(JScrollPane scrollPane) {
        this.scrollPane = scrollPane;
        setLayout(new OverlayLayout(this));
        setOpaque(false);

        jumpButton = new QuietButton("\u2193 Latest", QuietButton.Kind.OUTLINED).compact();
        jumpButton.setToolTipText("Jump to the latest message");
        jumpButton.getAccessibleContext().setAccessibleName("Jump to latest message");
        jumpButton.setVisible(false);
        jumpButton.addActionListener(e -> scrollToBottom());

        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        buttonRow.setOpaque(false);
        buttonRow.setBorder(BorderFactory.createEmptyBorder(0, 0, UiTokens.SPACE_2, 0));
        buttonRow.add(jumpButton);

        JPanel overlay = new JPanel(new BorderLayout()) {
            @Override
            public boolean contains(int x, int y) {
                if (!jumpButton.isShowing()) {
                    return false;
                }
                Point point = SwingUtilities.convertPoint(this, x, y, jumpButton);
                return jumpButton.contains(point);
            }
        };
        overlay.setOpaque(false);
        overlay.add(buttonRow, BorderLayout.SOUTH);
        overlay.setAlignmentX(Component.CENTER_ALIGNMENT);
        overlay.setAlignmentY(Component.CENTER_ALIGNMENT);

        scrollPane.setAlignmentX(Component.CENTER_ALIGNMENT);
        scrollPane.setAlignmentY(Component.CENTER_ALIGNMENT);

        quoteLayer = new SelectionQuoteLayer(scrollPane);
        quoteLayer.setAlignmentX(Component.CENTER_ALIGNMENT);
        quoteLayer.setAlignmentY(Component.CENTER_ALIGNMENT);

        add(quoteLayer);
        add(overlay);
        add(scrollPane);

        JScrollBar bar = scrollPane.getVerticalScrollBar();
        if (bar != null) {
            rememberScrollRange(bar);
            following = ChatScroller.isPinnedToBottom(scrollPane);
            bar.getModel().addChangeListener(e -> scrollRangeChanged(bar));
            updateJumpVisibility();
        }
        if (scrollPane.getViewport().getView() instanceof TranscriptView view) {
            view.addPropertyChangeListener("welcomeShowing", e -> {
                if (Boolean.TRUE.equals(e.getNewValue())) {
                    following = false;
                    scrollToTop();
                    SwingUtilities.invokeLater(this::scrollToTop);
                } else {
                    following = true;
                }
                updateJumpVisibility();
            });
        }
    }

    private boolean welcomeShowing() {
        return scrollPane.getViewport().getView() instanceof TranscriptView view && view.isWelcomeShowing();
    }

    private void scrollToTop() {
        if (welcomeShowing()) {
            scrollPane.getViewport().setViewPosition(new Point(0, 0));
            updateJumpVisibility();
        }
    }

    @Override
    public boolean isOptimizedDrawingEnabled() {
        return false;
    }

    void scrollToBottom() {
        following = true;
        ChatScroller.scrollToBottomIfPinned(scrollPane, true);
        updateJumpVisibility();
    }

    void scrollSelectionDrag(Component source, Point point) {
        var viewport = scrollPane.getViewport();
        int y = SwingUtilities.convertPoint(source, point, viewport).y;
        int distance = y < 0 ? y : Math.max(0, y - viewport.getHeight() + 1);
        JScrollBar bar = scrollPane.getVerticalScrollBar();
        int target = Math.max(bar.getMinimum(),
                Math.min(bar.getMaximum() - bar.getVisibleAmount(), bar.getValue() + distance));
        if (target != bar.getValue()) {
            following = false;
            bar.setValue(target);
            following = ChatScroller.isPinnedToBottom(scrollPane);
            updateJumpVisibility();
        }
    }

    private void scrollRangeChanged(JScrollBar bar) {
        boolean geometryChanged = bar.getVisibleAmount() != previousExtent || bar.getMaximum() != previousMaximum;
        boolean positionChanged = bar.getValue() != previousValue;
        rememberScrollRange(bar);
        boolean atBottom = ChatScroller.isPinnedToBottom(scrollPane);
        if (welcomeShowing()) {
            // The welcome / guided first-run view reads top-down; never auto-follow it to the bottom.
            following = false;
            updateJumpVisibility();
            return;
        }
        if (!geometryChanged && positionChanged && isScrollInput(bar)) {
            following = atBottom;
        }
        if (following && !atBottom && !bar.getValueIsAdjusting() && !followQueued) {
            followQueued = true;
            SwingUtilities.invokeLater(() -> {
                followQueued = false;
                ChatScroller.scrollToBottomIfPinned(scrollPane, following && !bar.getValueIsAdjusting());
            });
        }
        updateJumpVisibility();
    }

    private boolean isScrollInput(JScrollBar bar) {
        // The scroll pane mirrors viewport moves (including layout and caret requests) to the bar.
        // A bar-driven scroll changes the model before its new position reaches the viewport.
        if (bar.getValueIsAdjusting() || bar.getValue() != scrollPane.getViewport().getViewPosition().y) {
            return true;
        }
        var event = EventQueue.getCurrentEvent();
        return (event instanceof KeyEvent || event instanceof MouseWheelEvent
                        || event instanceof MouseEvent mouse && mouse.getID() == MouseEvent.MOUSE_DRAGGED)
                && event.getSource() instanceof Component source
                && SwingUtilities.isDescendingFrom(source, scrollPane);
    }

    private void rememberScrollRange(JScrollBar bar) {
        previousValue = bar.getValue();
        previousExtent = bar.getVisibleAmount();
        previousMaximum = bar.getMaximum();
    }

    private void updateJumpVisibility() {
        boolean shouldShow = !welcomeShowing() && !following && !ChatScroller.isPinnedToBottom(scrollPane);
        if (jumpButton.isVisible() != shouldShow) {
            jumpButton.setVisible(shouldShow);
            revalidate();
            repaint();
        }
    }

    void applyTheme() {
        scrollPane.getViewport().setBackground(ThemeColors.canvas());
        repaint();
    }

    SelectionQuoteLayer quoteLayer() {
        return quoteLayer;
    }

    QuietButton jumpButton() {
        return jumpButton;
    }
}
