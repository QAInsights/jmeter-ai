package org.qainsights.jmeter.ai.gui;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Composite;
import java.awt.Graphics2D;

import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

final class ActivityOutlinePainter {

    private ActivityOutlinePainter() {
    }

    static void paint(Graphics2D graphics, int width, int height, float strokeWidth,
                      int arc, int inset, float alpha) {
        if (width <= inset * 2 || height <= inset * 2 || alpha <= 0f) {
            return;
        }
        Composite original = graphics.getComposite();
        if (alpha < 1f) {
            graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
        }
        graphics.setColor(ThemeColors.info());
        graphics.setStroke(new BasicStroke(strokeWidth));
        graphics.drawRoundRect(inset, inset, width - inset * 2 - 1, height - inset * 2 - 1, arc, arc);
        graphics.setComposite(original);
    }
}
