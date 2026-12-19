package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.net.URL;
import java.util.concurrent.ThreadLocalRandom;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import org.qainsights.jmeter.ai.gui.theme.MotionTokens;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** Shared transparent frame strips, with playback state local to each thinking row. */
final class ThinkingIcon implements Icon {
    enum Style {
        FEATHER_GLINT("feather-glint"),
        LOAD_WAVE("load-wave"),
        INFINITY("infinity");

        private final ImageIcon strip;
        private final int frameCount;

        Style(String name) {
            URL url = ThinkingIcon.class.getResource("/org/qainsights/jmeter/ai/thinking/" + name + ".png");
            strip = url == null ? null : new ImageIcon(url);
            frameCount = strip != null && strip.getIconHeight() > 0
                    ? strip.getIconWidth() / strip.getIconHeight() : 0;
        }

        static Style random() {
            Style[] styles = values();
            return styles[ThreadLocalRandom.current().nextInt(styles.length)];
        }
    }

    private final Style style;
    private int size = UiTokens.THINKING_ICON_SIZE;
    private int frame;

    ThinkingIcon(Style style) {
        this.style = style;
    }

    void setCaptionSize(int captionSize) {
        size = Math.max(UiTokens.THINKING_ICON_SIZE, captionSize);
    }

    void setElapsedMillis(long elapsedMillis) {
        if (style.frameCount > 0) {
            frame = (int) ((elapsedMillis / MotionTokens.THINKING_FRAME_MILLIS) % style.frameCount);
        }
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
        if (style.frameCount == 0) {
            return;
        }
        int side = style.strip.getIconHeight();
        int left = frame * side;
        Graphics2D graphics = (Graphics2D) g.create();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(style.strip.getImage(), x, y, x + size, y + size,
                    left, 0, left + side, side, c);
        } finally {
            graphics.dispose();
        }
    }
}
