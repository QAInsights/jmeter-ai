package org.qainsights.jmeter.ai.gui.ds;

import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseEvent;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.plaf.basic.BasicScrollBarUI;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

/**
 * Lightweight styling helper for {@link JScrollPane} containers to remove
 * etched Swing borders and match the active Feather Wand theme canvas.
 */
public final class DsScrollPane {

    private DsScrollPane() {
    }

    /** Styles a scroll pane with a calm 1px hairline border and smooth scrolling. */
    public static JScrollPane style(JScrollPane scrollPane) {
        return style(scrollPane, true);
    }

    /** Styles a scroll pane with an optional 1px hairline border. */
    public static JScrollPane style(JScrollPane scrollPane, boolean bordered) {
        if (scrollPane == null) {
            return null;
        }
        scrollPane.setBorder(bordered
                ? BorderFactory.createLineBorder(ThemeColors.separator(), 1)
                : BorderFactory.createEmptyBorder());
        scrollPane.setBackground(ThemeColors.canvas());
        if (scrollPane.getViewport() != null) {
            scrollPane.getViewport().setBackground(ThemeColors.canvas());
        }
        thinBar(scrollPane.getVerticalScrollBar());
        thinBar(scrollPane.getHorizontalScrollBar());
        return scrollPane;
    }

    /** Replaces the look-and-feel scrollbar with a thin rounded thumb in the accent color on a transparent track. */
    public static void thinBar(JScrollBar bar) {
        if (bar == null) {
            return;
        }
        bar.setUnitIncrement(16);
        bar.setUI(new ThinBarUi());
        if (bar.getClientProperty(THIN_BAR_KEY) == null) {
            bar.putClientProperty(THIN_BAR_KEY, Boolean.TRUE);
            // A look-and-feel refresh (theme switch, JMeter zoom) reinstalls the stock delegate.
            bar.addPropertyChangeListener("UI", event -> {
                if (!(bar.getUI() instanceof ThinBarUi)) {
                    thinBar(bar);
                }
            });
        }
        bar.setOpaque(false);
        boolean vertical = bar.getOrientation() == JScrollBar.VERTICAL;
        bar.setPreferredSize(new Dimension(vertical ? BAR_SIZE : 0, vertical ? 0 : BAR_SIZE));
    }

    private static final int BAR_SIZE = 10;
    private static final String THIN_BAR_KEY = "fw.ds.thinBar";

    private static final class ThinBarUi extends BasicScrollBarUI {
        @Override
        protected JButton createDecreaseButton(int orientation) {
            return hidden();
        }

        @Override
        protected JButton createIncreaseButton(int orientation) {
            return hidden();
        }

        private static JButton hidden() {
            JButton button = new JButton();
            Dimension zero = new Dimension(0, 0);
            button.setPreferredSize(zero);
            button.setMinimumSize(zero);
            button.setMaximumSize(zero);
            button.setFocusable(false);
            return button;
        }

        /** The stock listener repaints only when the thumb moves, which would leave a pressed thumb's color behind. */
        @Override
        protected TrackListener createTrackListener() {
            return new TrackListener() {
                @Override
                public void mousePressed(MouseEvent event) {
                    super.mousePressed(event);
                    event.getComponent().repaint();
                }

                @Override
                public void mouseReleased(MouseEvent event) {
                    super.mouseReleased(event);
                    event.getComponent().repaint();
                }
            };
        }

        @Override
        protected void paintTrack(Graphics graphics, JComponent component, Rectangle bounds) {
        }

        @Override
        protected void paintThumb(Graphics graphics, JComponent component, Rectangle bounds) {
            if (bounds.isEmpty() || !scrollbar.isEnabled()) {
                return;
            }
            Graphics2D g2 = (Graphics2D) graphics.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(ThemeColors.scrollThumb(isThumbRollover(), isDragging));
                int inset = 2;
                int arc = BAR_SIZE - inset * 2;
                g2.fillRoundRect(bounds.x + inset, bounds.y + inset,
                        bounds.width - inset * 2, bounds.height - inset * 2, arc, arc);
            } finally {
                g2.dispose();
            }
        }
    }
}
