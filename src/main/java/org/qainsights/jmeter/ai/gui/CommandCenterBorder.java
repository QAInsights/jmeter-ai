package org.qainsights.jmeter.ai.gui;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.RoundRectangle2D;
import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.Timer;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Design-System surface container for {@link CommandPalette} that supports SuperKey Pro dialog
 * styles ({@link CommandCenterConfig.DialogStyle}) and an opening accent border
 * animation that respects {@link MotionPreference#isReduceMotionEnabled()}.
 */
final class CommandCenterBorder extends JPanel {

    static final int ANIM_DURATION_MS = 1500;
    static final int ANIM_FADE_MS = 900;
    private static final float ANGLE_STEP = 0.14f;
    private static final int SHADOW_PAD = 10;

    private static final Color[] SHADOW_LAYERS = {
            new Color(0, 0, 0, 14),
            new Color(0, 0, 0, 28),
            new Color(0, 0, 0, 44),
            new Color(0, 0, 0, 60)
    };

    private final CommandCenterConfig.DialogStyle style;
    private final boolean animateBorder;
    private float angle;
    private long startTime;
    private Timer timer;

    CommandCenterBorder(CommandCenterConfig.DialogStyle style, boolean animateBorder) {
        super(new BorderLayout());
        this.style = style == null ? CommandCenterConfig.DialogStyle.FLOATING_SHADOW : style;
        this.animateBorder = animateBorder && !MotionPreference.isReduceMotionEnabled();
        setOpaque(this.style == CommandCenterConfig.DialogStyle.SHARP);
        int pad = this.style == CommandCenterConfig.DialogStyle.FLOATING_SHADOW ? SHADOW_PAD + 2 : 3;
        setBorder(BorderFactory.createEmptyBorder(pad, pad, pad, pad));
        if (this.animateBorder) {
            timer = new Timer(30, e -> tick());
        }
    }

    int extraPadding() {
        return style == CommandCenterConfig.DialogStyle.FLOATING_SHADOW ? SHADOW_PAD * 2 : 0;
    }

    Shape windowClip(int width, int height) {
        return switch (style) {
            case SHARP, FLOATING_SHADOW -> null;
            case PILL -> {
                int arc = height <= 72 ? height : UiTokens.RADIUS_LARGE;
                yield new RoundRectangle2D.Double(0, 0, width, height, arc, arc);
            }
        };
    }

    boolean requiresTransparentWindow() {
        return style != CommandCenterConfig.DialogStyle.SHARP;
    }

    private void tick() {
        long elapsed = System.currentTimeMillis() - startTime;
        if (elapsed > ANIM_DURATION_MS + ANIM_FADE_MS) {
            timer.stop();
            repaint();
            return;
        }
        angle += ANGLE_STEP;
        if (angle > Math.PI * 2) {
            angle -= (float) (Math.PI * 2);
        }
        repaint();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        if (timer != null) {
            startTime = System.currentTimeMillis();
            timer.start();
        }
    }

    @Override
    public void removeNotify() {
        if (timer != null) {
            timer.stop();
        }
        super.removeNotify();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            int w = getWidth();
            int h = getHeight();
            Color surface = ThemeColors.popupBackground();
            Color border = ThemeColors.border();

            int bx;
            int by;
            int bw;
            int bh;
            int arc;

            switch (style) {
                case SHARP -> {
                    bx = 0;
                    by = 0;
                    bw = w - 1;
                    bh = h - 1;
                    arc = 0;
                    g2.setColor(surface);
                    g2.fillRect(0, 0, w, h);
                    g2.setColor(border);
                    g2.setStroke(new BasicStroke(1f));
                    g2.drawRect(bx, by, bw, bh);
                }
                case PILL -> {
                    bx = 1;
                    by = 1;
                    bw = w - 3;
                    bh = h - 3;
                    arc = h <= 72 ? h : UiTokens.RADIUS_LARGE;
                    g2.setColor(surface);
                    g2.fillRoundRect(0, 0, w, h, arc, arc);
                    g2.setColor(border);
                    g2.setStroke(new BasicStroke(1.1f));
                    g2.drawRoundRect(bx, by, bw, bh, arc, arc);
                }
                case FLOATING_SHADOW -> {
                    int p = SHADOW_PAD;
                    arc = UiTokens.RADIUS_MEDIUM;
                    for (int i = 0; i < SHADOW_LAYERS.length; i++) {
                        int offset = SHADOW_LAYERS.length - i;
                        g2.setColor(SHADOW_LAYERS[i]);
                        g2.fillRoundRect(
                                p - offset,
                                p - offset + 2,
                                w - 2 * p + 2 * offset,
                                h - 2 * p + 2 * offset,
                                arc + 3,
                                arc + 3);
                    }
                    bx = p;
                    by = p;
                    bw = w - 2 * p - 1;
                    bh = h - 2 * p - 1;
                    g2.setColor(surface);
                    g2.fillRoundRect(bx, by, bw + 1, bh + 1, arc, arc);
                    g2.setColor(border);
                    g2.setStroke(new BasicStroke(1f));
                    g2.drawRoundRect(bx, by, bw, bh, arc, arc);
                }
                default -> {
                    bx = 0;
                    by = 0;
                    bw = w - 1;
                    bh = h - 1;
                    arc = UiTokens.RADIUS_MEDIUM;
                }
            }

            if (animateBorder) {
                float alpha = computeAlpha(System.currentTimeMillis() - startTime);
                if (alpha > 0f) {
                    g2.translate(bx + 1, by + 1);
                    AnimatedGradientPainter.paintRotatingBorder(g2, bw - 2, bh - 2,
                            Math.round((float) Math.toDegrees(angle)), 2f, arc, 0, alpha);
                }
            }
        } finally {
            g2.dispose();
        }
    }

    static float computeAlpha(long elapsedMs) {
        if (elapsedMs < 0) {
            return 1f;
        }
        if (elapsedMs > ANIM_DURATION_MS + ANIM_FADE_MS) {
            return -1f;
        }
        if (elapsedMs <= ANIM_DURATION_MS) {
            return 1f;
        }
        float remaining = 1f - ((float) (elapsedMs - ANIM_DURATION_MS) / ANIM_FADE_MS);
        return Math.max(0f, Math.min(1f, remaining));
    }
}
