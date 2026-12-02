package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Point;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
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

        add(overlay);
        add(scrollPane);

        JScrollBar bar = scrollPane.getVerticalScrollBar();
        if (bar != null) {
            bar.addAdjustmentListener(e -> updateJumpVisibility());
        }
        scrollPane.getViewport().addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                updateJumpVisibility();
            }
        });
    }

    @Override
    public boolean isOptimizedDrawingEnabled() {
        return false;
    }

    void scrollToBottom() {
        ChatScroller.scrollToBottomIfPinned(scrollPane, true);
        updateJumpVisibility();
    }

    void updateJumpVisibility() {
        JScrollBar bar = scrollPane.getVerticalScrollBar();
        if (bar == null) {
            jumpButton.setVisible(false);
            return;
        }
        boolean scrollable = bar.getMaximum() > bar.getVisibleAmount() + ChatScroller.BOTTOM_TOLERANCE_PX;
        boolean shouldShow = scrollable && !ChatScroller.isPinnedToBottom(scrollPane);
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

    QuietButton jumpButton() {
        return jumpButton;
    }
}
