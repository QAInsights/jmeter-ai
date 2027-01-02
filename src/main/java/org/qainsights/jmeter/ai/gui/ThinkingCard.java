package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Font;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.Timer;
import javax.swing.text.DefaultCaret;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Collapsible card in the transcript that shows the model's reasoning. While
 * thinking streams in, a spinner animates next to a "Thinking" header and the
 * text accumulates live; when the first answer token arrives (or the stream
 * completes) the card auto-collapses to a "Thoughts" summary line, clickable
 * to re-expand. Modelled on {@link ToolActivityGroup}.
 */
class ThinkingCard extends JPanel {

    private static final int SPINNER_DELAY_MS = 90;
    private static final int MAX_HEADER_CHARS = 60;

    private final JLabel headerLabel;
    private final SpinnerIcon spinner = new SpinnerIcon(12);
    private final JTextArea bodyArea;
    private final JPanel bodyWrapper;
    private final Timer spinnerTimer;
    private final long startedAtNanos = System.nanoTime();

    private long elapsedSeconds;
    private boolean running = true;
    private boolean collapsed = false;

    ThinkingCard() {
        super(new BorderLayout());
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_1, UiTokens.SPACE_2,
                UiTokens.SPACE_1, UiTokens.SPACE_2));

        headerLabel = new JLabel();
        headerLabel.setFont(UiTokens.label(headerLabel.getFont()));
        headerLabel.setForeground(ThemeColors.secondaryText());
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
        bodyArea.setForeground(ThemeColors.secondaryText());
        bodyArea.setBorder(BorderFactory.createEmptyBorder(
                0, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_3));

        bodyWrapper = new JPanel(new BorderLayout());
        bodyWrapper.setOpaque(false);
        bodyWrapper.add(bodyArea, BorderLayout.CENTER);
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

    /** Appends streamed reasoning text to the card body. */
    void appendText(String text) {
        bodyArea.append(text);
        updateHeader();
        revalidate();
    }

    /**
     * Marks thinking as finished: stops the spinner and auto-collapses the
     * body, leaving a clickable "Thoughts" summary. Idempotent.
     */
    void finish() {
        if (!running) {
            return;
        }
        running = false;
        elapsedSeconds = java.util.concurrent.TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - startedAtNanos);
        spinnerTimer.stop();
        setCollapsed(true);
    }

    /** True while reasoning is still streaming (spinner active). */
    boolean isRunning() {
        return running;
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

    /** The accumulated reasoning text. */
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
        bodyArea.setForeground(ThemeColors.secondaryText());
        updateHeader();
        repaint();
    }

    /** Stops the spinner timer; call when discarding the card. */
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
        headerLabel.setForeground(running ? ThemeColors.accentText() : ThemeColors.secondaryText());
        if (running) {
            long seconds = java.util.concurrent.TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - startedAtNanos);
            headerLabel.setIcon(spinner);
            headerLabel.setIconTextGap(UiTokens.SPACE_1);
            headerLabel.setText(seconds >= 2
                    ? chevron + "Thinking\u2026 (" + seconds + "s)"
                    : chevron + "Thinking\u2026");
        } else {
            headerLabel.setIcon(null);
            String label = elapsedSeconds >= 1
                    ? "\u2726 Thought for " + elapsedSeconds + "s"
                    : "\u2726 Thoughts";
            headerLabel.setText(chevron + label + previewSuffix());
        }
    }

    /** A short single-line preview of the reasoning for the collapsed header. */
    private String previewSuffix() {
        String text = bodyArea.getText().replace('\n', ' ').trim();
        if (text.isEmpty()) {
            return "";
        }
        String preview = text.length() > MAX_HEADER_CHARS
                ? text.substring(0, MAX_HEADER_CHARS) + "…"
                : text;
        return " - " + preview;
    }
}
