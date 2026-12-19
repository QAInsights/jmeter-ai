package org.qainsights.jmeter.ai.gui;

import java.awt.AlphaComposite;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLayeredPane;
import javax.swing.Timer;
import org.qainsights.jmeter.ai.gui.theme.MotionTokens;

final class ViewCrossfade {
    private static final int FADE_MILLIS = 180;
    private static final int TIMER_DELAY_MILLIS = 15;
    private static final Map<JFrame, Fade> FADES = new WeakHashMap<>();

    private ViewCrossfade() {
    }

    static boolean run(JFrame frame, BooleanSupplier change) {
        Fade previous = FADES.get(frame);
        if (previous != null) {
            previous.finish();
        }

        JLayeredPane layeredPane = frame.getLayeredPane();
        int width = layeredPane.getWidth();
        int height = layeredPane.getHeight();
        if (!frame.isShowing() || width <= 0 || height <= 0 || MotionTokens.isReduceMotionEnabled()) {
            return change.getAsBoolean();
        }

        BufferedImage snapshot = snapshot(frame, layeredPane, width, height);
        SnapshotOverlay overlay = new SnapshotOverlay(snapshot, width, height);
        overlay.setBounds(0, 0, width, height);
        layeredPane.add(overlay, JLayeredPane.DRAG_LAYER);
        Fade fade = new Fade(frame, layeredPane, overlay);
        FADES.put(frame, fade);

        boolean changed;
        try {
            changed = change.getAsBoolean();
        } catch (RuntimeException | Error failure) {
            fade.finish();
            throw failure;
        }
        if (!changed) {
            fade.finish();
            return false;
        }
        fade.start();
        return true;
    }

    static boolean isFading(JFrame frame) {
        Fade fade = FADES.get(frame);
        return fade != null && fade.isRunning();
    }

    private static BufferedImage snapshot(JFrame frame, JLayeredPane layeredPane, int width, int height) {
        AffineTransform transform = frame.getGraphicsConfiguration() == null
                ? new AffineTransform() : frame.getGraphicsConfiguration().getDefaultTransform();
        double scaleX = positiveScale(transform.getScaleX());
        double scaleY = positiveScale(transform.getScaleY());
        BufferedImage image = new BufferedImage(
                Math.max(1, (int) Math.ceil(width * scaleX)),
                Math.max(1, (int) Math.ceil(height * scaleY)),
                BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.scale(scaleX, scaleY);
            layeredPane.paint(graphics);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static double positiveScale(double scale) {
        return Double.isFinite(scale) && scale > 0.0 ? scale : 1.0;
    }

    private static final class Fade {
        private final JFrame frame;
        private final JLayeredPane layeredPane;
        private final SnapshotOverlay overlay;
        private final Timer timer;
        private long startedAtNanos;

        private Fade(JFrame frame, JLayeredPane layeredPane, SnapshotOverlay overlay) {
            this.frame = frame;
            this.layeredPane = layeredPane;
            this.overlay = overlay;
            timer = new Timer(TIMER_DELAY_MILLIS, event -> tick());
        }

        private void start() {
            startedAtNanos = System.nanoTime();
            timer.start();
        }

        private boolean isRunning() {
            return timer.isRunning();
        }

        private void tick() {
            if (FADES.get(frame) != this) {
                timer.stop();
                return;
            }
            double elapsedMillis = (System.nanoTime() - startedAtNanos) / 1_000_000.0;
            double progress = Math.min(1.0, elapsedMillis / FADE_MILLIS);
            if (progress >= 1.0) {
                finish();
                return;
            }
            double eased = 1.0 - Math.pow(1.0 - progress, 3.0);
            overlay.setAlpha((float) (1.0 - eased));
        }

        private void finish() {
            timer.stop();
            if (FADES.get(frame) == this) {
                FADES.remove(frame);
            }
            if (overlay.getParent() == layeredPane) {
                layeredPane.remove(overlay);
            }
            layeredPane.repaint(0, 0, overlay.getWidth(), overlay.getHeight());
        }
    }

    private static final class SnapshotOverlay extends JComponent {
        private final BufferedImage snapshot;
        private float alpha = 1.0f;

        private SnapshotOverlay(BufferedImage snapshot, int width, int height) {
            this.snapshot = snapshot;
            setOpaque(false);
            setFocusable(false);
            setDoubleBuffered(false);
            setBounds(0, 0, width, height);
        }

        private void setAlpha(float alpha) {
            this.alpha = alpha;
            repaint();
        }

        @Override
        public boolean contains(int x, int y) {
            return false;
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
                g.drawImage(snapshot, 0, 0, getWidth(), getHeight(), null);
            } finally {
                g.dispose();
            }
        }
    }
}
