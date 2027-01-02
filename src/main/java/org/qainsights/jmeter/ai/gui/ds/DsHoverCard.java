package org.qainsights.jmeter.ai.gui.ds;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.HierarchyBoundsListener;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.JRootPane;
import javax.swing.JTextArea;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiElevation;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Small read-only card with the details of a one-line row, shown beside the list that holds the row.
 * <p>
 * Call {@link #offer} when the mouse enters a row or the keyboard focuses it, and {@link #leave} when
 * either goes away. The card opens after a short pause, then follows the pointer from row to row
 * without one. It closes by itself when its row scrolls, moves or disappears, and it never takes
 * mouse events, so it cannot get in the way of the surface under it.
 * <p>
 * The card is for sighted users. Give the row the same details as its accessible description.
 */
public final class DsHoverCard extends JPanel {

    /**
     * What a card says.
     *
     * @param font  the zoomed base font of the surface that owns the row
     * @param title the full text that the row cuts short
     * @param lines one caption each, in order
     * @param pills tags and states, or an empty list
     */
    public record Details(Font font, String title, List<String> lines, List<DsPill> pills) {
    }

    static final int SHOW_DELAY_MILLIS = 400;
    /** Moving to another row within this time opens its card at once. */
    static final int SWITCH_MILLIS = 300;
    static final int MAX_WIDTH = 320;
    /**
     * A renamed chat can hold any amount of text. The card shows enough to tell it apart; the row's
     * accessible name and the rename field hold all of it.
     */
    static final int MAX_TEXT_LENGTH = 200;

    private final JComponent list;
    private final Timer delay;
    private final HierarchyListener hidden = event -> {
        if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && !event.getComponent().isShowing()) {
            dismiss();
        }
    };
    private final HierarchyBoundsListener moved = new HierarchyBoundsListener() {
        @Override
        public void ancestorMoved(HierarchyEvent event) {
            dismissIfDisplaced();
        }

        @Override
        public void ancestorResized(HierarchyEvent event) {
            dismissIfDisplaced();
        }
    };
    private JComponent row;
    private List<Rectangle> offeredAt;
    private Supplier<Details> details;
    private JLayeredPane host;
    private long leftAt;
    private boolean browsing;

    /** @param list the surface the card opens beside, such as a sidebar */
    public DsHoverCard(JComponent list) {
        this.list = list;
        setOpaque(false);
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_3, UiTokens.SPACE_2, UiTokens.SPACE_3));
        delay = new Timer(SHOW_DELAY_MILLIS, event -> open());
        delay.setRepeats(false);
    }

    /** Opens the card for a row after a short pause, or at once while the user moves along the rows. */
    public void offer(JComponent row, Supplier<Details> details) {
        boolean atOnce = isOpen() || browsing
                && System.nanoTime() - leftAt < TimeUnit.MILLISECONDS.toNanos(SWITCH_MILLIS);
        dismiss();
        this.row = row;
        this.details = details;
        offeredAt = placeInWindow();
        row.addHierarchyListener(hidden);
        row.addHierarchyBoundsListener(moved);
        if (atOnce) {
            open();
        } else {
            delay.restart();
        }
    }

    /** Closes the card, or cancels it, if it belongs to this row. */
    public void leave(JComponent row) {
        if (this.row == row) {
            boolean wasOpen = isOpen();
            dismiss();
            browsing = wasOpen;
            leftAt = System.nanoTime();
        }
    }

    /** Closes the card, whichever row it belongs to. */
    public void dismiss() {
        delay.stop();
        browsing = false;
        if (row != null) {
            row.removeHierarchyListener(hidden);
            row.removeHierarchyBoundsListener(moved);
            row = null;
            details = null;
        }
        if (host != null) {
            JLayeredPane current = host;
            host = null;
            Rectangle bounds = getBounds();
            current.remove(this);
            current.repaint(bounds);
        }
    }

    /** Swing reports a move in a later event, so a scroll that came before the offer must not close the card. */
    private void dismissIfDisplaced() {
        if (row != null && !placeInWindow().equals(offeredAt)) {
            dismiss();
        }
    }

    private List<Rectangle> placeInWindow() {
        JRootPane root = SwingUtilities.getRootPane(row);
        return root == null ? List.of() : List.of(
                SwingUtilities.convertRectangle(row, new Rectangle(row.getSize()), root),
                SwingUtilities.convertRectangle(list, new Rectangle(list.getSize()), root),
                new Rectangle(root.getSize()));
    }

    public boolean isOpen() {
        return host != null;
    }

    /** Whether the card is open, or about to open, for this row. */
    public boolean isOfferedFor(JComponent row) {
        return this.row == row;
    }

    /** Whether the card is open for this row. */
    public boolean isOpenFor(JComponent row) {
        return isOpen() && this.row == row;
    }

    /** Opens the card for the offered row now. */
    void open() {
        delay.stop();
        JRootPane root = row == null ? null : SwingUtilities.getRootPane(row);
        boolean menuOpen = MenuSelectionManager.defaultManager().getSelectedPath().length > 0;
        if (root == null || menuOpen || !row.isShowing() || row.getVisibleRect().isEmpty()) {
            dismiss();
            return;
        }
        JLayeredPane layer = root.getLayeredPane();
        int margin = UiTokens.SPACE_2;
        Insets insets = getInsets();
        int textWidth = Math.min(Math.round(MAX_WIDTH * UiTokens.zoom()), layer.getWidth() - 2 * margin)
                - insets.left - insets.right;
        fill(details.get(), Math.max(1, textWidth));
        Rectangle beside = SwingUtilities.convertRectangle(list.getParent(), list.getBounds(), layer);
        Rectangle anchor = SwingUtilities.convertRectangle(row, row.getVisibleRect(), layer);
        setBounds(place(anchor, beside, layer.getSize(), getPreferredSize()));
        host = layer;
        layer.add(this, JLayeredPane.POPUP_LAYER);
        validate();
        repaint();
    }

    private void fill(Details content, int width) {
        removeAll();
        add(text(content.title(), UiTokens.body(content.font()), ThemeColors.foreground(), width));
        Color muted = ThemeColors.secondaryText(ThemeColors.popupBackground());
        for (String line : content.lines()) {
            add(Box.createVerticalStrut(getComponentCount() == 1 ? UiTokens.SPACE_1 : 2));
            add(text(line, UiTokens.caption(content.font()), muted, width));
        }
        addPills(content.pills(), width);
    }

    /** Pills side by side, on as many rows as the width needs. */
    private void addPills(List<DsPill> pills, int width) {
        JPanel line = null;
        int used = 0;
        for (DsPill pill : pills) {
            int needed = UiTokens.SPACE_1 + pill.getPreferredSize().width;
            if (line == null || used + needed > width) {
                add(Box.createVerticalStrut(line == null ? UiTokens.SPACE_1 + 2 : UiTokens.SPACE_1));
                line = new JPanel();
                line.setLayout(new BoxLayout(line, BoxLayout.X_AXIS));
                line.setOpaque(false);
                line.setAlignmentX(Component.LEFT_ALIGNMENT);
                add(line);
                used = needed - UiTokens.SPACE_1;
            } else {
                line.add(Box.createHorizontalStrut(UiTokens.SPACE_1));
                used += needed;
            }
            line.add(pill);
        }
    }

    /** Plain text as wide as it needs, wrapped once it reaches the width of the card. */
    private static JTextArea text(String content, Font font, Color color, int width) {
        JTextArea text = new JTextArea(shorten(content));
        text.setFont(font);
        text.setForeground(color);
        text.setOpaque(false);
        text.setEditable(false);
        text.setFocusable(false);
        text.setBorder(null);
        text.setMargin(new Insets(0, 0, 0, 0));
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setAlignmentX(Component.LEFT_ALIGNMENT);
        // One pixel more than the text, which would otherwise wrap its last letter on rounding.
        int needed = Math.min(text.getFontMetrics(font).stringWidth(text.getText()) + 1, width);
        text.setSize(needed, Short.MAX_VALUE);
        text.setPreferredSize(new Dimension(needed, text.getPreferredSize().height));
        text.setMaximumSize(text.getPreferredSize());
        return text;
    }

    private static String shorten(String text) {
        int length = text.codePointCount(0, text.length());
        return length <= MAX_TEXT_LENGTH ? text
                : text.substring(0, text.offsetByCodePoints(0, MAX_TEXT_LENGTH)).stripTrailing() + "\u2026";
    }

    /** Right of the list, else left of it, else under or over the row, and always inside the window. */
    static Rectangle place(Rectangle row, Rectangle list, Dimension window, Dimension preferred) {
        int gap = UiTokens.SPACE_1;
        int margin = UiTokens.SPACE_2;
        Dimension card = new Dimension(
                Math.max(0, Math.min(preferred.width, window.width - 2 * margin)),
                Math.max(0, Math.min(preferred.height, window.height - 2 * margin)));
        int right = list.x + list.width + gap;
        int left = list.x - gap - card.width;
        int x = right;
        int y = row.y;
        if (right + card.width + margin > window.width) {
            x = left;
            if (left < margin) {
                x = Math.max(margin, Math.min(row.x, window.width - margin - card.width));
                int under = row.y + row.height + gap;
                y = under + card.height + margin <= window.height ? under : row.y - gap - card.height;
            }
        }
        y = Math.max(margin, Math.min(y, window.height - margin - card.height));
        return new Rectangle(x, y, card.width, card.height);
    }

    /** Lets every mouse event through to what is under the card. */
    @Override
    public boolean contains(int x, int y) {
        return false;
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        UiElevation.POPUP.paintSurface((Graphics2D) graphics, getWidth(), getHeight(), UiTokens.RADIUS_MEDIUM);
    }
}
