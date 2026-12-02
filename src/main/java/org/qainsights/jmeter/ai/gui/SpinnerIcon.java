package org.qainsights.jmeter.ai.gui;

import java.awt.BasicStroke;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.Icon;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

/**
 * Fixed-width anti-aliased rotating arc icon for working/thinking indicators.
 * Unlike ASCII spinners in proportional labels, this never causes text jitter.
 */
final class SpinnerIcon implements Icon {

    private final int size;
    private int angleDegrees;

    SpinnerIcon(int size) {
        this.size = size;
    }

    void advance() {
        angleDegrees = (angleDegrees + 30) % 360;
    }

    @Override
    public int getIconWidth() {
        return size;
    }

    @Override
    public int getIconHeight() {
        return size;
    }

    @Override
    public void paintIcon(Component c, Graphics g, int x, int y) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            float stroke = Math.max(1.5f, size / 7f);
            int pad = Math.round(stroke);
            int d = size - pad * 2;
            g2.setStroke(new BasicStroke(stroke, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.setColor(ThemeColors.separator());
            g2.drawOval(x + pad, y + pad, d, d);
            g2.setColor(ThemeColors.accent());
            g2.drawArc(x + pad, y + pad, d, d, -angleDegrees, 100);
        } finally {
            g2.dispose();
        }
    }
}
