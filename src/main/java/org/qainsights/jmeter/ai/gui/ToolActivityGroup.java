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
import javax.swing.Timer;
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
    private static final String CALL_PREFIX = "\u2192";
    private static final String RESULT_PREFIX = "\u2190";
    private static final String ROW_KIND = "fw.activity.kind";

    private final RowsPanel rows;
    /** A row is one line; the full result stays available through the tooltip and Copy activity. */
    private static final int MAX_ROW_CHARS = 300;
    private final StringBuilder text = new StringBuilder();
    private Font rowFont;
    private final JPanel bodyWrapper;
    private final Timer spinnerTimer;
    private final long startedAtNanos = System.nanoTime();

    private static final int MAX_LIVE_BODY_HEIGHT = 180;

    private long elapsedSeconds;
    private int lineCount = 0;
    private int toolCallCount = 0;
    private int errorCount;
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

        rows = new RowsPanel();
        javax.swing.JPopupMenu copyMenu = new javax.swing.JPopupMenu();
        javax.swing.JMenuItem copyItem = new javax.swing.JMenuItem("Copy activity");
        copyItem.addActionListener(e -> java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new java.awt.datatransfer.StringSelection(text.toString()), null));
        copyMenu.add(copyItem);
        copyMenu.addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e) {
                org.qainsights.jmeter.ai.gui.ds.DsPopup.styleMenu(copyMenu);
            }

            @Override
            public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e) {
            }

            @Override
            public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e) {
            }
        });
        rows.setComponentPopupMenu(copyMenu);
        rows.setBorder(BorderFactory.createEmptyBorder(
                0, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_3));

        JScrollPane bodyScroll = new JScrollPane(
                rows,
                javax.swing.ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER) {
            @Override
            public java.awt.Dimension getPreferredSize() {
                java.awt.Dimension pref = super.getPreferredSize();
                int cap = running ? MAX_LIVE_BODY_HEIGHT : Integer.MAX_VALUE;
                return new java.awt.Dimension(pref.width, Math.min(pref.height, cap));
            }
        };
        org.qainsights.jmeter.ai.gui.ds.DsScrollPane.style(bodyScroll, false);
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
        if (line != null && line.startsWith(CALL_PREFIX)) {
            toolCallCount++;
        }
        if (text.length() > 0) {
            text.append('\n');
        }
        text.append(line);
        JLabel activity = row(line == null ? "" : line);
        if ("error".equals(activity.getClientProperty(ROW_KIND))) {
            errorCount++;
        }
        rows.add(activity);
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
        return text.toString();
    }

    void applyFont(Font font) {
        if (font == null) {
            return;
        }
        headerLabel.setFont(UiTokens.label(font));
        rowFont = font;
        for (java.awt.Component child : rows.getComponents()) {
            styleRow((JLabel) child);
        }
        revalidate();
        repaint();
    }

    void applyTheme() {
        for (java.awt.Component child : rows.getComponents()) {
            styleRow((JLabel) child);
        }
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

    private JLabel row(String line) {
        boolean call = line.startsWith(CALL_PREFIX);
        boolean result = line.startsWith(RESULT_PREFIX);
        String body = call || result ? line.substring(1).strip() : line.strip();
        String[] parts = body.split("\\R");
        String shown = parts.length == 0 ? "" : parts[0].strip();
        if (result && parts.length > 1) {
            shown = "Returned " + parts.length + " lines";
        }
        if (shown.length() > MAX_ROW_CHARS) {
            shown = shown.substring(0, MAX_ROW_CHARS) + "\u2026";
        }
        JLabel label = new JLabel(shown);
        label.putClientProperty(ROW_KIND, call ? "call" : body.startsWith("ERROR") ? "error" : "detail");
        if (!shown.equals(body)) {
            String tip = body.length() > 1200 ? body.substring(0, 1200) + "\u2026" : body;
            label.setToolTipText("<html><pre>" + tip.replace("&", "&amp;").replace("<", "&lt;") + "</pre></html>");
        } else {
            label.setToolTipText(shown);
        }
        label.setAlignmentX(LEFT_ALIGNMENT);
        label.setInheritsPopupMenu(true);
        styleRow(label);
        return label;
    }

    private void styleRow(JLabel label) {
        Object kind = label.getClientProperty(ROW_KIND);
        Font base = rowFont != null ? rowFont : label.getFont();
        boolean call = "call".equals(kind);
        label.setFont(call ? UiTokens.body(base) : UiTokens.caption(base));
        label.setForeground("error".equals(kind) ? ThemeColors.error()
                : call ? ThemeColors.foreground() : ThemeColors.secondaryText(ThemeColors.subtleSurface()));
        label.setBorder(BorderFactory.createEmptyBorder(
                call ? UiTokens.SPACE_1 : 0, call ? 0 : UiTokens.SPACE_3, call ? 0 : UiTokens.SPACE_1, 0));
    }

    /** Rows track the viewport width so long lines truncate instead of scrolling sideways. */
    private static final class RowsPanel extends JPanel implements javax.swing.Scrollable {
        RowsPanel() {
            setLayout(new javax.swing.BoxLayout(this, javax.swing.BoxLayout.Y_AXIS));
            setOpaque(false);
        }

        @Override
        public java.awt.Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(java.awt.Rectangle visible, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(java.awt.Rectangle visible, int orientation, int direction) {
            return Math.max(16, visible.height - 16);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    private void updateHeader() {
        String chevron = collapsed ? "\u25B8 " : "\u25BE ";
        int displayCount = toolCallCount > 0 ? toolCallCount : lineCount;
        headerLabel.setForeground(running
                ? ThemeColors.accentText() : ThemeColors.secondaryText(ThemeColors.subtleSurface()));
        long seconds = running
                ? java.util.concurrent.TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - startedAtNanos)
                : elapsedSeconds;
        headerLabel.setIcon(running ? spinner : null);
        headerLabel.setIconTextGap(UiTokens.SPACE_1);
        StringBuilder title = new StringBuilder(chevron).append("Agent activity");
        if (displayCount > 0) {
            title.append(" \u00B7 ").append(stopped ? "stopped after " : "").append(displayCount)
                    .append(displayCount == 1 ? " tool call" : " tool calls");
        }
        if (errorCount > 0) {
            title.append(" · ").append(errorCount).append(errorCount == 1 ? " error" : " errors");
        }
        if (seconds >= (running ? 2 : 1)) {
            title.append(" \u00B7 ").append(seconds).append('s');
        }
        headerLabel.setText(title.toString());
        headerLabel.setToolTipText(title.substring(chevron.length()));
    }
}
