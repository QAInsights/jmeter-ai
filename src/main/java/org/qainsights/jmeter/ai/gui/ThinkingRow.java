package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Font;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;

import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** Small animated "thinking" row shown while the AI works. */
final class ThinkingRow extends JPanel {
    private final JLabel label;
    private final SpinnerIcon spinner = new SpinnerIcon(12);
    private final Timer timer;
    private final long startedAtNanos = System.nanoTime();

    ThinkingRow() {
        super(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0));
        setOpaque(false);
        setAlignmentX(Component.LEFT_ALIGNMENT);
        label = new JLabel("Feather Wand is thinking\u2026", spinner, JLabel.LEFT);
        label.setIconTextGap(UiTokens.SPACE_2);
        label.setFont(UiTokens.caption(label.getFont()).deriveFont(Font.ITALIC));
        label.setForeground(ThemeColors.accent());
        label.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_3,
                UiTokens.SPACE_2, UiTokens.SPACE_3));
        add(label);
        boolean reduceMotion = MotionPreference.isReduceMotionEnabled();
        timer = new Timer(reduceMotion ? 1000 : 90, e -> advance(!reduceMotion));
        timer.start();
    }

    void applyFont(Font font) {
        if (font == null) {
            return;
        }
        label.setFont(UiTokens.caption(font).deriveFont(Font.ITALIC));
        revalidate();
        repaint();
    }

    void applyTheme() {
        label.setForeground(ThemeColors.accent());
        repaint();
    }

    void dispose() {
        timer.stop();
    }

    private void advance(boolean animateSpinner) {
        if (animateSpinner) {
            spinner.advance();
        }
        long seconds = java.util.concurrent.TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - startedAtNanos);
        label.setText(seconds >= 2
                ? "Feather Wand is thinking\u2026 (" + seconds + "s)"
                : "Feather Wand is thinking\u2026");
        label.repaint();
    }
}
