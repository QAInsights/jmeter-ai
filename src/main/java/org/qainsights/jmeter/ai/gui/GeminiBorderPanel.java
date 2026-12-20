package org.qainsights.jmeter.ai.gui;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.Timer;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Composer surface with distinct focus and request-in-progress outlines.
 */
public class GeminiBorderPanel extends JPanel {

    private boolean isThinking = false;
    private boolean focused = false;
    private boolean reduceMotion;
    private int rotationAngle;
    private final Timer animationTimer;

    public GeminiBorderPanel() {
        super(new BorderLayout());

        setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_1, UiTokens.SPACE_2, UiTokens.SPACE_1, UiTokens.SPACE_2));
        setOpaque(false);
        applyThemeBackground();

        animationTimer = new Timer(45, e -> {
            rotationAngle = (rotationAngle + 2) % 360;
            repaint();
        });
    }

    @Override
    public void addNotify() {
        super.addNotify();
        if (isThinking) {
            showActivity();
        }
    }

    @Override
    public void removeNotify() {
        animationTimer.stop();
        super.removeNotify();
    }

    boolean isAnimationRunning() {
        return animationTimer.isRunning();
    }

    public void setThinking(boolean thinking) {
        if (this.isThinking == thinking) {
            return;
        }
        this.isThinking = thinking;
        if (thinking) {
            showActivity();
        } else {
            animationTimer.stop();
            rotationAngle = 0;
        }
        repaint();
    }

    private void showActivity() {
        reduceMotion = MotionPreference.isReduceMotionEnabled();
        if (isDisplayable() && !reduceMotion) {
            animationTimer.start();
        }
    }

    public boolean isThinking() {
        return isThinking;
    }

    public void setFocused(boolean focused) {
        if (this.focused != focused) {
            this.focused = focused;
            repaint();
        }
    }

    boolean isFocused() {
        return focused;
    }

    /**
     * Re-applies the theme background when the look-and-feel changes
     * (e.g. switching between JMeter's light and dark themes), so the
     * composer never keeps a stale color from the previous theme.
     */
    @Override
    public void updateUI() {
        super.updateUI();
        applyThemeBackground();
    }

    /**
     * Applies the elevated composer surface for the active theme. Reads the
     * color from the current theme on every call rather than caching it.
     */
    public void applyThemeBackground() {
        setBackground(ThemeColors.elevatedSurface());
        repaint();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g2 = (Graphics2D) graphics.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int width = getWidth();
            int height = getHeight();
            int inset = 2;
            int arc = UiTokens.RADIUS_LARGE * 2;
            int paintedWidth = Math.max(0, width - inset * 2 - 1);
            int paintedHeight = Math.max(0, height - inset * 2 - 2);

            g2.setColor(ThemeColors.shadow());
            g2.fillRoundRect(inset, inset + 2, paintedWidth, paintedHeight, arc, arc);
            g2.setColor(getBackground());
            g2.fillRoundRect(inset, inset, paintedWidth, paintedHeight, arc, arc);

            Color border = focused && !isThinking ? ThemeColors.focusRing()
                    : ThemeColors.blend(ThemeColors.secondaryText(), ThemeColors.elevatedSurface(), 0.45f);
            g2.setColor(border);
            g2.setStroke(new BasicStroke(focused && !isThinking ? 1.6f : 1f));
            g2.drawRoundRect(inset, inset, paintedWidth, paintedHeight, arc, arc);
            if (isThinking) {
                if (reduceMotion) {
                    ActivityOutlinePainter.paint(g2, width, height - 1, 1.6f, arc, inset, 1f);
                } else {
                    AnimatedGradientPainter.paintRotatingBorder(
                            g2, width, height - 1, rotationAngle, 2f, arc, inset, 0.68f);
                }
            }
        } finally {
            g2.dispose();
        }
    }
}
