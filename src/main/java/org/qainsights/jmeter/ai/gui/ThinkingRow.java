package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Font;
import java.util.concurrent.TimeUnit;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;

import org.qainsights.jmeter.ai.gui.theme.MotionTokens;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** Small animated "thinking" row shown while the AI works. */
final class ThinkingRow extends JPanel {
    private static final String THINKING = "Feather Wand is thinking\u2026";
    private final JLabel label;
    private final ThinkingIcon icon;
    private final Timer timer;
    private final long startedAtNanos = System.nanoTime();
    private long displayedSeconds;

    ThinkingRow(ThinkingIcon.Style style) {
        super(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0));
        icon = new ThinkingIcon(style);
        setOpaque(false);
        setAlignmentX(Component.LEFT_ALIGNMENT);
        label = new JLabel(THINKING, icon, JLabel.LEFT);
        label.setIconTextGap(UiTokens.SPACE_2);
        applyFont(label.getFont());
        label.setForeground(ThemeColors.accentText());
        label.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_3,
                UiTokens.SPACE_2, UiTokens.SPACE_3));
        add(label);
        timer = new Timer(frameDelay(MotionPreference.isReduceMotionEnabled()), e -> advance());
        timer.start();
    }

    void applyFont(Font font) {
        if (font == null) {
            return;
        }
        label.setFont(UiTokens.caption(font).deriveFont(Font.ITALIC));
        icon.setCaptionSize(label.getFont().getSize());
        revalidate();
        repaint();
    }

    void applyTheme() {
        label.setForeground(ThemeColors.accentText());
        repaint();
    }

    void dispose() {
        timer.stop();
    }

    private static int frameDelay(boolean reduceMotion) {
        return reduceMotion ? 1000 : MotionTokens.THINKING_FRAME_MILLIS;
    }

    private void advance() {
        boolean reduceMotion = MotionPreference.isReduceMotionEnabled();
        int delay = frameDelay(reduceMotion);
        if (timer.getDelay() != delay) {
            timer.setDelay(delay);
        }
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos);
        if (!reduceMotion) {
            icon.setElapsedMillis(elapsedMillis);
            label.repaint();
        }
        long seconds = TimeUnit.MILLISECONDS.toSeconds(elapsedMillis);
        if (seconds >= 2 && seconds != displayedSeconds) {
            displayedSeconds = seconds;
            label.setText(THINKING + " (" + seconds + "s)");
        }
    }
}
