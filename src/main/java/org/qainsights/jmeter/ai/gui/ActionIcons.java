package org.qainsights.jmeter.ai.gui;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BaseMultiResolutionImage;
import java.net.URL;
import java.util.function.Supplier;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

public final class ActionIcons {

    private static final Icon RECORD_ICON = loadRecordIcon();

    private ActionIcons() {
    }

    public static Icon recordIcon() {
        return RECORD_ICON;
    }

    private static Icon loadRecordIcon() {
        int[] sizes = {16, 32, 48};
        Image[] variants = new Image[sizes.length];
        for (int i = 0; i < sizes.length; i++) {
            String path = "/org/qainsights/jmeter/ai/featherwand-record-" + sizes[i] + "x" + sizes[i] + ".png";
            URL resource = ActionIcons.class.getResource(path);
            if (resource == null) {
                return null;
            }
            variants[i] = new ImageIcon(resource).getImage();
        }
        return new ImageIcon(new BaseMultiResolutionImage(variants));
    }

    public static Icon statusDot(int size, Supplier<Color> color) {
        return icon(size, (g2, x, y, s) -> {
            g2.setColor(color.get());
            g2.fillOval(x, y, s, s);
        });
    }

    static Icon plus(int size) {
        return icon(size, (g2, x, y, s) -> {
            int center = s / 2;
            int inset = Math.max(2, Math.round(s * 0.22f));
            g2.drawLine(x + center, y + inset, x + center, y + s - inset);
            g2.drawLine(x + inset, y + center, x + s - inset, y + center);
        });
    }

    static Icon queue(int size) {
        return icon(size, (g2, x, y, s) -> {
            int unit = s / 4;
            g2.drawLine(x, y + unit, x + s - 1, y + unit);
            g2.drawLine(x, y + 2 * unit, x + unit, y + 2 * unit);
            g2.drawLine(x, y + 3 * unit, x + unit, y + 3 * unit);
            g2.drawLine(x + 2 * unit, y + 3 * unit, x + s - 1, y + 3 * unit);
            g2.drawLine(x + 3 * unit, y + 2 * unit, x + 3 * unit, y + s - 1);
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

    static Icon check(int size) {
        return icon(size, (g2, x, y, s) -> {
            int x1 = x + Math.round(s * 0.18f);
            int y1 = y + Math.round(s * 0.54f);
            int x2 = x + Math.round(s * 0.42f);
            int y2 = y + Math.round(s * 0.78f);
            int x3 = x + Math.round(s * 0.84f);
            int y3 = y + Math.round(s * 0.24f);
            g2.drawLine(x1, y1, x2, y2);
            g2.drawLine(x2, y2, x3, y3);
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
            float scale = s / 24f;
            Graphics2D g = (Graphics2D) g2.create();
            try {
                g.translate(x, y);
                if (!up) {
                    g.translate(0, s);
                    g.scale(1.0, -1.0);
                }
                g.scale(scale, scale);
                g.setStroke(new BasicStroke(2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

                // Lucide-style thumbs-up silhouette (cuff + smooth thumb & fingers)
                Path2D cuff = new Path2D.Float();
                cuff.moveTo(7f, 10f);
                cuff.lineTo(4f, 10f);
                cuff.quadTo(2f, 10f, 2f, 12f);
                cuff.lineTo(2f, 19f);
                cuff.quadTo(2f, 21f, 4f, 21f);
                cuff.lineTo(7f, 21f);
                cuff.closePath();
                g.draw(cuff);

                Path2D hand = new Path2D.Float();
                hand.moveTo(7f, 10f);
                hand.lineTo(11f, 3.2f);
                hand.quadTo(12.2f, 1.8f, 13.8f, 2.5f);
                hand.quadTo(15f, 3.2f, 14.5f, 5.2f);
                hand.lineTo(13.6f, 9f);
                hand.lineTo(19.2f, 9f);
                hand.quadTo(21.4f, 9f, 21.1f, 11.3f);
                hand.lineTo(19.9f, 18.8f);
                hand.quadTo(19.5f, 21f, 17.3f, 21f);
                hand.lineTo(7f, 21f);
                g.draw(hand);
            } finally {
                g.dispose();
            }
        });
    }

    static Icon panelPlacement(int size, boolean floating) {
        return icon(size, (g2, x, y, s) -> {
            int unit = Math.max(1, s / 8);
            int left = x + unit;
            int top = y + unit;
            int right = x + s - unit;
            int bottom = y + s - unit;
            g2.drawPolyline(new int[]{right, right, left, left, right - 3 * unit},
                    new int[]{top + 3 * unit, bottom, bottom, top, top}, 5);
            int innerX = right - 3 * unit;
            int innerY = top + 3 * unit;
            g2.drawLine(innerX, innerY, right, top);
            int tipX = floating ? innerX : right;
            int tipY = floating ? innerY : top;
            int direction = floating ? 1 : -1;
            g2.drawLine(tipX, tipY, tipX + direction * 2 * unit, tipY);
            g2.drawLine(tipX, tipY, tipX, tipY - direction * 2 * unit);
        });
    }

    static Icon agentView(int size) {
        Icon tandem = BrandLogo.actionIcon("tandem", size);
        if (tandem != null) {
            return tandem;
        }
        return icon(size, (g2, x, y, s) -> {
            int inset = Math.max(2, Math.round(s * 0.14f));
            int width = s - inset * 2;
            int height = s - inset * 2;
            int arc = Math.max(2, Math.round(s * 0.18f));
            int dividerX = x + inset + Math.max(3, Math.round(width * 0.3f));
            int lineY = y + inset + Math.round(height * 0.38f);
            g2.drawRoundRect(x + inset, y + inset, width, height, arc, arc);
            g2.drawLine(dividerX, y + inset, dividerX, y + inset + height);
            g2.drawLine(dividerX + Math.max(2, Math.round(width * 0.16f)), lineY,
                    x + s - inset - Math.max(2, Math.round(width * 0.16f)), lineY);
        });
    }

    static Icon sidebar(int size) {
        return icon(size, (g2, x, y, s) -> {
            int inset = Math.max(2, Math.round(s * 0.14f));
            int w = s - inset * 2;
            int h = s - inset * 2;
            int arc = Math.max(2, Math.round(s * 0.2f));
            int dividerX = x + inset + Math.max(3, Math.round(w * 0.35f));
            g2.drawRoundRect(x + inset, y + inset, w, h, arc, arc);
            g2.drawLine(dividerX, y + inset, dividerX, y + inset + h);
        });
    }

    static Icon pin(int size) {
        return pinIcon(size, false);
    }

    static Icon pinFilled(int size) {
        return pinIcon(size, true);
    }

    private static Icon pinIcon(int size, boolean filled) {
        return icon(size, (g2, x, y, s) -> {
            Graphics2D g = (Graphics2D) g2.create();
            try {
                float scale = s / 16f;
                g.translate(x, y);
                g.scale(scale, scale);
                g.setStroke(new BasicStroke(1.35f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                Path2D head = new Path2D.Float();
                head.moveTo(5.5f, 2.5f);
                head.lineTo(10.5f, 2.5f);
                head.lineTo(9.8f, 6.8f);
                head.lineTo(12.0f, 9.2f);
                head.lineTo(4.0f, 9.2f);
                head.lineTo(6.2f, 6.8f);
                head.closePath();
                if (filled) {
                    g.fill(head);
                }
                g.draw(head);
                g.drawLine(8, 9, 8, 14);
            } finally {
                g.dispose();
            }
        });
    }

    static Icon mutedIcon(Icon source) {
        return new Icon() {
            @Override
            public void paintIcon(Component component, Graphics graphics, int x, int y) {
                Graphics2D g2 = (Graphics2D) graphics.create();
                try {
                    g2.setComposite(AlphaComposite.SrcOver.derive(0.5f));
                    source.paintIcon(component, g2, x, y);
                } finally {
                    g2.dispose();
                }
            }

            @Override
            public int getIconWidth() {
                return source.getIconWidth();
            }

            @Override
            public int getIconHeight() {
                return source.getIconHeight();
            }
        };
    }

    static Icon peekPlan(int size) {
        return peekPlanIcon(size, false);
    }

    static Icon peekPlanSelected(int size) {
        return peekPlanIcon(size, true);
    }

    private static Icon peekPlanIcon(int size, boolean selected) {
        Icon tree = BrandLogo.actionIcon(selected ? "peekplanopen" : "peekplan", size);
        if (tree != null) {
            return tree;
        }
        return icon(size, (g2, x, y, s) -> {
            int left = x + Math.round(s * 0.24f);
            int branch = x + Math.round(s * 0.48f);
            int right = x + Math.round(s * 0.76f);
            int top = y + Math.round(s * 0.22f);
            int middle = y + Math.round(s * 0.5f);
            int bottom = y + Math.round(s * 0.78f);
            g2.drawLine(left, top, branch, top);
            g2.drawLine(branch, top, branch, bottom);
            g2.drawLine(branch, middle, right, middle);
            g2.drawLine(branch, bottom, right, bottom);
            int node = Math.max(2, Math.round(s * 0.16f));
            if (selected) {
                g2.fillRoundRect(left - node / 2, top - node / 2, node, node, node, node);
            }
            g2.drawRoundRect(left - node / 2, top - node / 2, node, node, node, node);
            g2.drawRoundRect(right - node / 2, middle - node / 2, node, node, node, node);
            g2.drawRoundRect(right - node / 2, bottom - node / 2, node, node, node, node);
        });
    }

    static Icon close(int size) {
        return icon(size, (g2, x, y, s) -> {
            int inset = Math.max(2, Math.round(s * 0.24f));
            g2.drawLine(x + inset, y + inset, x + s - inset, y + s - inset);
            g2.drawLine(x + s - inset, y + inset, x + inset, y + s - inset);
        });
    }

    static Icon chevronRight(int size) {
        return icon(size, (g2, x, y, s) -> {
            int top = y + Math.round(s * 0.22f);
            int bottom = y + Math.round(s * 0.78f);
            int center = y + s / 2;
            int left = x + Math.round(s * 0.36f);
            int right = x + Math.round(s * 0.66f);
            g2.drawLine(left, top, right, center);
            g2.drawLine(right, center, left, bottom);
        });
    }

    static Icon chevronLeft(int size) {
        return icon(size, (g2, x, y, s) -> {
            int top = y + Math.round(s * 0.22f);
            int bottom = y + Math.round(s * 0.78f);
            int center = y + s / 2;
            int right = x + Math.round(s * 0.64f);
            int left = x + Math.round(s * 0.34f);
            g2.drawLine(right, top, left, center);
            g2.drawLine(left, center, right, bottom);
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

    static Icon search(int size) {
        return icon(size, (g2, x, y, s) -> {
            int inset = Math.max(2, Math.round(s * 0.14f));
            int diameter = s - inset * 2 - Math.max(2, Math.round(s * 0.22f));
            int cx = x + inset;
            int cy = y + inset;
            g2.drawOval(cx, cy, diameter, diameter);
            int handleStart = Math.round(s * 0.68f);
            g2.drawLine(x + handleStart, y + handleStart, x + s - inset, y + s - inset);
        });
    }

    static Icon expandAll(int size) {
        return icon(size, (g2, x, y, s) -> {
            int left = x + Math.round(s * 0.28f);
            int right = x + Math.round(s * 0.72f);
            int centerX = x + s / 2;
            int topPeak = y + Math.round(s * 0.14f);
            int topValley = y + Math.round(s * 0.34f);
            int bottomValley = y + Math.round(s * 0.66f);
            int bottomPeak = y + Math.round(s * 0.86f);
            g2.drawLine(left, topValley, centerX, topPeak);
            g2.drawLine(centerX, topPeak, right, topValley);
            g2.drawLine(left, bottomValley, centerX, bottomPeak);
            g2.drawLine(centerX, bottomPeak, right, bottomValley);
        });
    }

    static Icon collapseAll(int size) {
        return icon(size, (g2, x, y, s) -> {
            int left = x + Math.round(s * 0.28f);
            int right = x + Math.round(s * 0.72f);
            int centerX = x + s / 2;
            int topPeak = y + Math.round(s * 0.16f);
            int topValley = y + Math.round(s * 0.38f);
            int bottomValley = y + Math.round(s * 0.62f);
            int bottomPeak = y + Math.round(s * 0.84f);
            g2.drawLine(left, topPeak, centerX, topValley);
            g2.drawLine(centerX, topValley, right, topPeak);
            g2.drawLine(left, bottomPeak, centerX, bottomValley);
            g2.drawLine(centerX, bottomValley, right, bottomPeak);
        });
    }

    static Icon warning(int size) {
        return icon(size, (g2, x, y, s) -> {
            float scale = s / 24f;
            Graphics2D g = (Graphics2D) g2.create();
            try {
                g.translate(x, y);
                g.scale(scale, scale);
                g.setStroke(new BasicStroke(2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                Path2D triangle = new Path2D.Float();
                triangle.moveTo(10.29f, 3.86f);
                triangle.lineTo(1.82f, 18f);
                triangle.quadTo(2.53f, 21f, 4.53f, 21f);
                triangle.lineTo(19.47f, 21f);
                triangle.quadTo(21.47f, 21f, 22.18f, 18f);
                triangle.lineTo(13.71f, 3.86f);
                triangle.quadTo(12f, 2.6f, 10.29f, 3.86f);
                triangle.closePath();
                g.draw(triangle);
                g.drawLine(12, 9, 12, 13);
                g.fillOval(11, 16, 2, 2);
            } finally {
                g.dispose();
            }
        });
    }

    static Icon mention(int size) {
        return icon(size, (g2, x, y, s) -> {
            float scale = s / 24f;
            Graphics2D g = (Graphics2D) g2.create();
            try {
                g.translate(x, y);
                g.scale(scale, scale);
                g.setStroke(new BasicStroke(1.9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawOval(8, 8, 8, 8);
                g.drawArc(3, 3, 18, 18, -45, 315);
                Path2D tail = new Path2D.Float();
                tail.moveTo(16f, 8f);
                tail.lineTo(16f, 13.5f);
                tail.quadTo(16f, 16f, 18.5f, 16f);
                tail.quadTo(21f, 16f, 21f, 12f);
                g.draw(tail);
            } finally {
                g.dispose();
            }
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
