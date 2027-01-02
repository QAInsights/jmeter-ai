package org.qainsights.jmeter.ai.gui;

import java.awt.BasicStroke;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * A vertical list whose rows can be dragged into a new order. While dragging, a copy of the row
 * floats under the pointer and a labelled slot shows where it will land. Releasing drops it into
 * that slot; Escape puts everything back.
 */
final class HeaderShortcutDragList extends JPanel {

    /** What a row must offer to be draggable. */
    interface Row {
        HeaderShortcut shortcut();

        /** Shows an empty drop slot carrying {@code label}; {@code null} restores the row. */
        void setPlaceholder(String label);
    }

    private final Consumer<List<HeaderShortcut>> onPreview;
    private final Consumer<List<HeaderShortcut>> onDrop;
    private final KeyEventDispatcher escape = this::cancelOnEscape;

    private JComponent source;
    private Point pressed;
    private BufferedImage ghost;
    private int ghostY;
    private int startIndex;

    HeaderShortcutDragList(Consumer<List<HeaderShortcut>> onPreview,
                           Consumer<List<HeaderShortcut>> onDrop) {
        this.onPreview = onPreview;
        this.onDrop = onDrop;
        setOpaque(false);
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
    }

    /** Arranges the rows without removing them, so keyboard focus survives a reorder. */
    void arrange(List<? extends JComponent> rows) {
        for (int index = 0; index < rows.size(); index++) {
            JComponent row = rows.get(index);
            if (row.getParent() != this) {
                add(row);
            }
            setComponentZOrder(row, index);
        }
        revalidate();
        repaint();
    }

    boolean isDragging() {
        return ghost != null;
    }

    void press(JComponent row, Point at) {
        source = row;
        pressed = at;
    }

    void drag(Point at) {
        if (source == null) {
            return;
        }
        if (ghost == null) {
            if (Math.abs(at.y - pressed.y) < UiTokens.SPACE_1) {
                return;
            }
            lift();
        }
        int grabOffset = pressed.y - rowTop(startIndex);
        ghostY = Math.max(0, Math.min(at.y - grabOffset, getHeight() - source.getHeight()));
        int target = slotFor(ghostY);
        if (target != getComponentZOrder(source)) {
            setComponentZOrder(source, target);
            revalidate();
            validate();
            onPreview.accept(order());
        }
        ((Row) source).setPlaceholder(slotLabel(target));
        scrollRectToVisible(new Rectangle(0, ghostY, 1, source.getHeight()));
        repaint();
    }

    void release() {
        boolean dragged = ghost != null;
        List<HeaderShortcut> dropped = dragged ? order() : null;
        finish();
        if (dragged) {
            onDrop.accept(dropped);
        }
    }

    void cancel() {
        if (ghost != null) {
            setComponentZOrder(source, startIndex);
            revalidate();
            onPreview.accept(order());
        }
        finish();
    }

    private void lift() {
        startIndex = getComponentZOrder(source);
        ghost = snapshot(source);
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(escape);
    }

    private void finish() {
        if (ghost != null) {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(escape);
            ((Row) source).setPlaceholder(null);
        }
        ghost = null;
        source = null;
        pressed = null;
        repaint();
    }

    private boolean cancelOnEscape(KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.VK_ESCAPE) {
            return false;
        }
        if (event.getID() == KeyEvent.KEY_PRESSED) {
            cancel();
        }
        return true;
    }

    /** Where the row at {@code index} started, measured before any live reordering. */
    private int rowTop(int index) {
        int top = 0;
        int seen = 0;
        for (int i = 0; i < getComponentCount() && seen < index; i++) {
            if (getComponent(i) != source) {
                top += getComponent(i).getHeight();
                seen++;
            }
        }
        return top;
    }

    /**
     * The slot nearest to a floating row whose top is {@code rowTop}: the row moves on once it is past
     * half of its neighbour. Based on the other rows only, so the answer cannot oscillate.
     */
    private int slotFor(int rowTop) {
        int top = 0;
        int slot = 0;
        for (int i = 0; i < getComponentCount(); i++) {
            if (getComponent(i) == source) {
                continue;
            }
            int height = getComponent(i).getHeight();
            if (rowTop <= top + height / 2) {
                break;
            }
            top += height;
            slot++;
        }
        return slot;
    }

    private String slotLabel(int index) {
        return "Drop " + ((Row) source).shortcut().title() + " here \u00b7 position "
                + (index + 1) + " of " + getComponentCount();
    }

    private List<HeaderShortcut> order() {
        List<HeaderShortcut> order = new ArrayList<>();
        for (int i = 0; i < getComponentCount(); i++) {
            order.add(((Row) getComponent(i)).shortcut());
        }
        return order;
    }

    private BufferedImage snapshot(JComponent row) {
        GraphicsConfiguration configuration = getGraphicsConfiguration();
        double scale = configuration == null ? 1 : configuration.getDefaultTransform().getScaleX();
        BufferedImage image = new BufferedImage(
                Math.max(1, (int) Math.ceil(row.getWidth() * scale)),
                Math.max(1, (int) Math.ceil(row.getHeight() * scale)),
                BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.scale(scale, scale);
            g.setColor(ThemeColors.elevatedSurface());
            g.fillRect(0, 0, row.getWidth(), row.getHeight());
            row.paint(g);
        } finally {
            g.dispose();
        }
        return image;
    }

    @Override protected void paintChildren(Graphics graphics) {
        super.paintChildren(graphics);
        if (ghost == null) {
            return;
        }
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int width = source.getWidth();
            int height = source.getHeight();
            int arc = UiTokens.RADIUS_SMALL * 2;
            g.setColor(ThemeColors.shadow());
            g.fillRoundRect(2, ghostY + UiTokens.SPACE_1, width - 4, height, arc, arc);
            g.drawImage(ghost, 0, ghostY, width, height, null);
            g.setColor(ThemeColors.accent());
            g.setStroke(new BasicStroke(2f));
            g.drawRoundRect(1, ghostY + 1, width - 2, height - 2, arc, arc);
        } finally {
            g.dispose();
        }
    }

    @Override public void removeNotify() {
        cancel();
        super.removeNotify();
    }
}
