package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.Icon;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * An icon that grows with Feather Wand's zoom, like the text beside it. The zoom is read each time it paints,
 * so a live change needs no reload. At 100% the picture is painted exactly as it is.
 */
public record ZoomIcon(Icon picture) implements Icon {
    @Override public int getIconWidth() {
        return Math.round(picture.getIconWidth() * UiTokens.zoom());
    }

    @Override public int getIconHeight() {
        return Math.round(picture.getIconHeight() * UiTokens.zoom());
    }

    @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
        if (UiTokens.zoom() == 1f) {
            picture.paintIcon(component, graphics, x, y);
            return;
        }
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.translate(x, y);
            g.scale(UiTokens.zoom(), UiTokens.zoom());
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            picture.paintIcon(component, g, 0, 0);
        } finally {
            g.dispose();
        }
    }
}
