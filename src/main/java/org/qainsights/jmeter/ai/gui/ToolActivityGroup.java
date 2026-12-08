package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.EventQueue;
import java.awt.Font;
import java.awt.event.InputEvent;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.JTextArea;
import javax.swing.Timer;
import javax.swing.text.DefaultCaret;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Collapsible container for agent tool-call activity in the transcript,
 * in the style of modern AI coding tools: while the agent works, a spinner
 * animates next to an "Agent activity" header and each tool call appears as
 * a dim monospaced line; when the run finishes the spinner stops, the header
 * summarizes the call count, and the group auto-collapses to keep the chat
 * readable. Clicking the header toggles expansion at any time.
 */
class ToolActivityGroup extends JPanel {

    private static final int SPINNER_DELAY_MS = 90;

    private final JLabel headerLabel;
    private final SpinnerIcon spinner = new SpinnerIcon(12);
    private final JTextArea bodyArea;
    private final JPanel bodyWrapper;
    private final Timer spinnerTimer;
    private final long startedAtNanos = System.nanoTime();

    private static final int MAX_LIVE_BODY_HEIGHT = 180;

    private long elapsedSeconds;
    private int lineCount = 0;
    private int toolCallCount = 0;
    private boolean running = true;
    private boolean stopped = false;
    private boolean collapsed = false;

    ToolActivityGroup() {
        super(new BorderLayout());
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_1, UiTokens.SPACE_2,
                UiTokens.SPACE_1, UiTokens.SPACE_2));

        headerLabel = new JLabel();
        headerLabel.setFont(UiTokens.label(headerLabel.getFont()));
        headerLabel.setForeground(ThemeColors.secondaryText(ThemeColors.subtleSurface()));
        headerLabel.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        headerLabel.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_3,
                UiTokens.SPACE_2, UiTokens.SPACE_3));
        headerLabel.addMouseListener(
            new java.awt.event.MouseAdapter() {
                @Override
                public void mouseClicked(java.awt.event.MouseEvent e) {
                    setCollapsed(!collapsed);
                }
            }
        );
        add(headerLabel, BorderLayout.NORTH);

        bodyArea = new JTextArea();
        bodyArea.setEditable(false);
        ((DefaultCaret) bodyArea.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
        bodyArea.setOpaque(false);
        bodyArea.setLineWrap(true);
        bodyArea.setWrapStyleWord(true);
        bodyArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        bodyArea.setForeground(ThemeColors.secondaryText(ThemeColors.subtleSurface()));
        bodyArea.setBorder(BorderFactory.createEmptyBorder(
                0, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_3));

        JScrollPane bodyScroll = new JScrollPane(
                bodyArea,
                javax.swing.ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER) {
            @Override
            public java.awt.Dimension getPreferredSize() {
                java.awt.Dimension pref = super.getPreferredSize();
                int cap = running ? MAX_LIVE_BODY_HEIGHT : Integer.MAX_VALUE;
                return new java.awt.Dimension(pref.width, Math.min(pref.height, cap));
            }
        };
        bodyScroll.setBorder(BorderFactory.createEmptyBorder());
        bodyScroll.setOpaque(false);
        bodyScroll.getViewport().setOpaque(false);
        followLiveActivity(bodyScroll);

        bodyWrapper = new JPanel(new BorderLayout());
        bodyWrapper.setOpaque(false);
        bodyWrapper.add(bodyScroll, BorderLayout.CENTER);
        add(bodyWrapper, BorderLayout.CENTER);

        int initialDelay = MotionPreference.isReduceMotionEnabled() ? 1000 : SPINNER_DELAY_MS;
        spinnerTimer = new Timer(initialDelay, e -> {
            boolean reduceMotion = MotionPreference.isReduceMotionEnabled();
            int targetDelay = reduceMotion ? 1000 : SPINNER_DELAY_MS;
            if (e.getSource() instanceof Timer timer && timer.getDelay() != targetDelay) {
                timer.setDelay(targetDelay);
            }
            if (!reduceMotion) {
                spinner.advance();
            }
            updateHeader();
            headerLabel.repaint();
        });
        spinnerTimer.start();
        updateHeader();
    }

    private void followLiveActivity(JScrollPane scrollPane) {
        var bar = scrollPane.getVerticalScrollBar();
        bar.getModel().addChangeListener(new javax.swing.event.ChangeListener() {
            private int extent = bar.getVisibleAmount();
            private int maximum = bar.getMaximum();
            private int value = bar.getValue();
            private boolean following = true;
            private boolean queued;

            @Override
            public void stateChanged(javax.swing.event.ChangeEvent event) {
                boolean geometryChanged = extent != bar.getVisibleAmount() || maximum != bar.getMaximum();
                boolean positionChanged = value != bar.getValue();
                extent = bar.getVisibleAmount();
                maximum = bar.getMaximum();
                value = bar.getValue();
                var input = EventQueue.getCurrentEvent();
                boolean scrollInput = bar.getValueIsAdjusting()
                        || value != scrollPane.getViewport().getViewPosition().y
                        || input instanceof InputEvent && input.getSource() instanceof java.awt.Component source
                                && SwingUtilities.isDescendingFrom(source, scrollPane);
                boolean atBottom = ChatScroller.isPinnedToBottom(scrollPane);
                if (!geometryChanged && positionChanged && scrollInput) {
                    following = atBottom;
                }
                if (running && following && !atBottom && !bar.getValueIsAdjusting() && !queued) {
                    queued = true;
                    SwingUtilities.invokeLater(() -> {
                        queued = false;
                        ChatScroller.scrollToBottomIfPinned(scrollPane,
                                running && following && !bar.getValueIsAdjusting());
                    });
                }
            }
        });
    }

    /** Appends one tool-activity line to the group body. */
    void addLine(String line) {
        lineCount++;
        if (line != null && line.startsWith("\u2192")) {
            toolCallCount++;
        }
        if (bodyArea.getDocument().getLength() > 0) {
            bodyArea.append("\n");
        }
        bodyArea.append(line);
        updateHeader();
        revalidate();
    }

    /**
     * Marks the activity run as finished: stops the spinner, summarizes the
     * header, and auto-collapses the body to keep the transcript tidy.
     */
    void finish() {
        finish(false);
    }

    void finish(boolean cancelledByUser) {
        if (!running) {
            return;
        }
        running = false;
        stopped = cancelledByUser;
        elapsedSeconds = java.util.concurrent.TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - startedAtNanos);
        spinnerTimer.stop();
        setCollapsed(true);
    }

    /** True while the activity run is in progress (spinner active). */
    boolean isRunning() {
        return running;
    }

    /** Number of activity lines recorded so far. */
    int getLineCount() {
        return lineCount;
    }

    /** Toggles body visibility and updates the header affordance. */
    void setCollapsed(boolean collapsed) {
        this.collapsed = collapsed;
        bodyWrapper.setVisible(!collapsed);
        updateHeader();
        revalidate();
    }

    boolean isCollapsed() {
        return collapsed;
    }

    /** The activity text (one call per line). */
    String getText() {
        return bodyArea.getText();
    }

    void applyFont(Font font) {
        if (font == null) {
            return;
        }
        headerLabel.setFont(UiTokens.label(font));
        int monoSize = Math.max(9, Math.round(font.getSize2D() - 2f));
        bodyArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, monoSize));
        revalidate();
        repaint();
    }

    void applyTheme() {
        bodyArea.setForeground(ThemeColors.secondaryText(ThemeColors.subtleSurface()));
        updateHeader();
        repaint();
    }

    /** Stops the spinner timer; call when discarding the group. */
    void dispose() {
        spinnerTimer.stop();
    }

    @Override
    protected void paintComponent(java.awt.Graphics graphics) {
        java.awt.Graphics2D g2 = (java.awt.Graphics2D) graphics.create();
        try {
            g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,
                    java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            int x = UiTokens.SPACE_2;
            int width = Math.max(0, getWidth() - UiTokens.SPACE_4 - 1);
            int height = Math.max(0, getHeight() - UiTokens.SPACE_2 - 1);
            int arc = UiTokens.RADIUS_MEDIUM * 2;
            g2.setColor(ThemeColors.subtleSurface());
            g2.fillRoundRect(x, UiTokens.SPACE_1, width, height, arc, arc);
            g2.setColor(ThemeColors.separator());
            g2.drawRoundRect(x, UiTokens.SPACE_1, width, height, arc, arc);
        } finally {
            g2.dispose();
        }
        super.paintComponent(graphics);
    }

    private void updateHeader() {
        String chevron = collapsed ? "▸ " : "▾ ";
        int displayCount = toolCallCount > 0 ? toolCallCount : lineCount;
        headerLabel.setForeground(running
                ? ThemeColors.accent() : ThemeColors.secondaryText(ThemeColors.subtleSurface()));
        if (running) {
            long seconds = java.util.concurrent.TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - startedAtNanos);
            headerLabel.setIcon(spinner);
            headerLabel.setIconTextGap(UiTokens.SPACE_1);
            headerLabel.setText(
                chevron + "Agent activity"
                    + (displayCount > 0 ? " (" + displayCount + ")" : "")
                    + (seconds >= 2 ? " \u00B7 " + seconds + "s" : "")
            );
        } else {
            headerLabel.setIcon(null);
            headerLabel.setText(
                chevron + "\u2699 Agent activity - " + (stopped ? "stopped after " : "") + displayCount
                    + (displayCount == 1 ? " tool call" : " tool calls")
                    + (elapsedSeconds >= 1 ? " \u00B7 " + elapsedSeconds + "s" : "")
            );
        }
    }
}
