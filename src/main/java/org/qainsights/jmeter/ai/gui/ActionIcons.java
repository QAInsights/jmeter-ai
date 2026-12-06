package org.qainsights.jmeter.ai.gui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import javax.swing.Icon;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

final class ActionIcons {

    private ActionIcons() {
    }

    static Icon plus(int size) {
        return icon(size, (g2, x, y, s) -> {
            int center = s / 2;
            int inset = Math.max(2, Math.round(s * 0.22f));
            g2.drawLine(x + center, y + inset, x + center, y + s - inset);
            g2.drawLine(x + inset, y + center, x + s - inset, y + center);
        });
    }

    static Icon send(int size) {
        return icon(size, (g2, x, y, s) -> {
            int center = s / 2;
            int top = Math.max(2, Math.round(s * 0.18f));
            int side = Math.max(3, Math.round(s * 0.28f));
            int bottom = s - Math.max(2, Math.round(s * 0.18f));
            g2.drawLine(x + center, y + top, x + center, y + bottom);
            g2.drawLine(x + center, y + top, x + side, y + Math.round(s * 0.45f));
            g2.drawLine(x + center, y + top, x + s - side, y + Math.round(s * 0.45f));
        });
    }

    static Icon chevronUp(int size) {
        return chevron(size, true);
    }

    static Icon chevronDown(int size) {
        return chevron(size, false);
    }

    static Icon more(int size) {
        return icon(size, (g2, x, y, s) -> {
            int diameter = Math.max(2, Math.round(s * 0.14f));
            int centerX = x + (s - diameter) / 2;
            for (float position : new float[] {0.23f, 0.5f, 0.77f}) {
                int centerY = y + Math.round(s * position) - diameter / 2;
                g2.fillOval(centerX, centerY, diameter, diameter);
            }
        });
    }

    static Icon copy(int size) {
        return icon(size, (g2, x, y, s) -> {
            int inset = Math.max(2, Math.round(s * 0.16f));
            int offset = Math.max(2, Math.round(s * 0.18f));
            int width = s - inset * 2 - offset;
            int height = s - inset * 2 - offset;
            int arc = Math.max(2, Math.round(s * 0.16f));
            g2.drawRoundRect(x + inset + offset, y + inset, width, height, arc, arc);
            g2.drawRoundRect(x + inset, y + inset + offset, width, height, arc, arc);
        });
    }

    static Icon benchmark(int size) {
        return icon(size, (g2, x, y, s) -> {
            g2.drawLine(x + 2, y + 2, x + 2, y + s - 2);
            g2.drawLine(x + 2, y + s - 2, x + s - 2, y + s - 2);
            g2.drawLine(x + 6, y + s - 5, x + 6, y + s / 2 + 2);
            g2.drawLine(x + s / 2 + 1, y + s - 5, x + s / 2 + 1, y + s / 2 - 1);
            g2.drawLine(x + s - 3, y + s - 5, x + s - 3, y + 3);
        });
    }

    static Icon feedback(int size) {
        return icon(size, (g2, x, y, s) -> {
            int inset = Math.max(2, Math.round(s * 0.14f));
            int arc = Math.max(2, Math.round(s * 0.16f));
            int tail = Math.max(2, Math.round(s * 0.24f));
            int left = x + inset;
            int top = y + inset;
            int right = x + s - inset;
            int bottom = y + s - inset - tail;
            Path2D bubble = new Path2D.Float();
            bubble.moveTo(left + arc, top);
            bubble.lineTo(right - arc, top);
            bubble.quadTo(right, top, right, top + arc);
            bubble.lineTo(right, bottom - arc);
            bubble.quadTo(right, bottom, right - arc, bottom);
            bubble.lineTo(left + tail, bottom);
            bubble.lineTo(left, bottom + tail);
            bubble.lineTo(left, top + arc);
            bubble.quadTo(left, top, left + arc, top);
            bubble.closePath();
            g2.draw(bubble);
        });
    }

    static Icon welcomeIcon(String name, int size) {
        if (name == null) {
            return announcement(size);
        }
        return switch (name) {
            case "benchmark" -> benchmark(size);
            case "feedback" -> feedback(size);
            case "docs" -> copy(size);
            default -> announcement(size);
        };
    }

    static Icon announcement(int size) {
        return icon(size, (g2, x, y, s) -> {
            int cx = x + s / 2;
            int cy = y + s / 2;
            int r = Math.max(3, Math.round(s * 0.32f));
            g2.drawLine(cx, cy - r, cx, cy + r);
            g2.drawLine(cx - r, cy, cx + r, cy);
            int d = Math.max(2, Math.round(r * 0.65f));
            g2.drawLine(cx - d, cy - d, cx + d, cy + d);
            g2.drawLine(cx - d, cy + d, cx + d, cy - d);
        });
    }

    static Icon externalLink(int size) {
        return icon(size, (g2, x, y, s) -> {
            g2.drawLine(x + 2, y + s - 2, x + s - 2, y + 2);
            g2.drawLine(x + s / 2, y + 2, x + s - 2, y + 2);
            g2.drawLine(x + s - 2, y + 2, x + s - 2, y + s / 2);
        });
    }

    static Icon regenerate(int size) {
        return icon(size, (g2, x, y, s) -> {
            int inset = Math.max(2, Math.round(s * 0.16f));
            int d = s - inset * 2;
            g2.drawArc(x + inset, y + inset, d, d, 45, 290);
            int ax = x + s - inset;
            int ay = y + inset + Math.max(2, Math.round(s * 0.18f));
            g2.drawLine(ax, ay, ax - 3, ay - 2);
            g2.drawLine(ax, ay, ax + 1, ay - 3);
        });
    }

    static Icon thumbUp(int size) {
        return thumb(size, true);
    }

    static Icon thumbDown(int size) {
        return thumb(size, false);
    }

    private static Icon thumb(int size, boolean up) {
        return icon(size, (g2, x, y, s) -> {
            int pad = Math.max(2, Math.round(s * 0.16f));
            int mid = s / 2;
            if (up) {
                g2.drawRect(x + pad, y + mid, Math.max(2, s / 5), s - mid - pad);
                g2.drawRoundRect(x + pad + Math.max(3, s / 4), y + pad + 1,
                        s - pad * 2 - Math.max(3, s / 4), s - pad * 2 - 1, 3, 3);
            } else {
                g2.drawRect(x + pad, y + pad, Math.max(2, s / 5), s - mid - pad);
                g2.drawRoundRect(x + pad + Math.max(3, s / 4), y + pad,
                        s - pad * 2 - Math.max(3, s / 4), s - pad * 2 - 1, 3, 3);
            }
        });
    }

    private static Icon chevron(int size, boolean up) {
        return icon(size, (g2, x, y, s) -> {
            int left = x + Math.round(s * 0.2f);
            int right = x + Math.round(s * 0.8f);
            int center = x + s / 2;
            int near = y + Math.round(s * (up ? 0.62f : 0.38f));
            int far = y + Math.round(s * (up ? 0.34f : 0.66f));
            g2.drawLine(left, near, center, far);
            g2.drawLine(center, far, right, near);
        });
    }

    private static Icon icon(int size, Painter painter) {
        return new Icon() {
            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }

            @Override
            public void paintIcon(Component component, Graphics graphics, int x, int y) {
                Graphics2D g2 = (Graphics2D) graphics.create();
                try {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                            RenderingHints.VALUE_ANTIALIAS_ON);
                    Color foreground = component != null && component.isEnabled()
                            ? component.getForeground() : ThemeColors.secondaryText();
                    g2.setColor(foreground != null ? foreground : ThemeColors.foreground());
                    g2.setStroke(new BasicStroke(Math.max(1.4f, size / 9f),
                            BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    painter.paint(g2, x, y, size);
                } finally {
                    g2.dispose();
                }
            }
        };
    }

    private interface Painter {
        void paint(Graphics2D graphics, int x, int y, int size);
    }
}
