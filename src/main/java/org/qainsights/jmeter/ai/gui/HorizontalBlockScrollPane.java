package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.event.MouseWheelEvent;
import javax.swing.JScrollPane;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;

final class HorizontalBlockScrollPane extends JScrollPane {
    private boolean overflow;

    HorizontalBlockScrollPane(Component view) {
        super(view, VERTICAL_SCROLLBAR_NEVER, HORIZONTAL_SCROLLBAR_AS_NEEDED);
        org.qainsights.jmeter.ai.gui.ds.DsScrollPane.thinBar(getHorizontalScrollBar());
    }

    /** A line-wrapping text view grows taller instead of scrolling sideways. */
    private javax.swing.JTextArea wrappingView() {
        return getViewport() != null && getViewport().getView() instanceof javax.swing.JTextArea area
                && area.getLineWrap() ? area : null;
    }

    @Override
    public Dimension getPreferredSize() {
        javax.swing.JTextArea wrapping = wrappingView();
        int wrapWidth = wrapping == null ? 0 : availableWidth();
        if (wrapWidth > 0) {
            Insets border = getInsets();
            int viewWidth = Math.max(1, wrapWidth - border.left - border.right);
            // Measure through the text view: resizing the component here would invalidate it on every layout pass.
            Insets text = wrapping.getInsets();
            javax.swing.text.View root = wrapping.getUI().getRootView(wrapping);
            root.setSize(Math.max(1, viewWidth - text.left - text.right), Short.MAX_VALUE);
            int textHeight = (int) Math.ceil(root.getPreferredSpan(javax.swing.text.View.Y_AXIS))
                    + text.top + text.bottom;
            return new Dimension(wrapWidth, textHeight + border.top + border.bottom);
        }
        Dimension size = contentSize();
        int available = availableWidth();
        if (available > 0 && size.width > available) {
            size.width = available;
            size.height += getHorizontalScrollBar().getPreferredSize().height;
        }
        return size;
    }

    @Override
    public void setBounds(int x, int y, int width, int height) {
        super.setBounds(x, y, width, height);
        boolean needsScrollbar = wrappingView() == null && width > 0 && width < contentSize().width;
        if (needsScrollbar != overflow) {
            overflow = needsScrollbar;
            revalidate();
        }
    }

    private Dimension contentSize() {
        if (getViewport() == null || getViewport().getView() == null) {
            return super.getPreferredSize();
        }
        Dimension size = getViewport().getView().getPreferredSize();
        Insets border = getInsets();
        Insets viewportBorder = getViewportBorder() == null ? new Insets(0, 0, 0, 0)
                : getViewportBorder().getBorderInsets(this);
        return new Dimension(size.width + border.left + border.right + viewportBorder.left + viewportBorder.right,
                size.height + border.top + border.bottom + viewportBorder.top + viewportBorder.bottom);
    }

    private int availableWidth() {
        int padding = 0;
        for (Container parent = getParent(); parent != null; parent = parent.getParent()) {
            Insets insets = parent.getInsets();
            padding += insets.left + insets.right;
            if (parent instanceof JTextPane && parent.getWidth() > 0) {
                return Math.max(1, parent.getWidth() - padding);
            }
        }
        return getWidth();
    }

    @Override
    protected void processMouseWheelEvent(MouseWheelEvent event) {
        if (!event.isShiftDown()) {
            JScrollPane outer = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, this);
            if (outer != null) {
                outer.dispatchEvent(SwingUtilities.convertMouseEvent(this, event, outer));
                event.consume();
                return;
            }
        }
        super.processMouseWheelEvent(event);
    }
}
