package org.qainsights.jmeter.ai.gui.ds;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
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
import javax.swing.JLabel;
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
    /** A renamed chat can hold any amount of text; the card shows enough to tell it apart. */
    static final int MAX_TITLE_LENGTH = 200;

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
        JTextArea title = new JTextArea(shorten(content.title()));
        title.setFont(UiTokens.body(content.font()));
        title.setForeground(ThemeColors.foreground());
        title.setOpaque(false);
        title.setEditable(false);
        title.setFocusable(false);
        title.setBorder(null);
        title.setMargin(new Insets(0, 0, 0, 0));
        title.setLineWrap(true);
        title.setWrapStyleWord(true);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        // One pixel more than the text, which would otherwise wrap its last letter on rounding.
        int oneLine = title.getFontMetrics(title.getFont()).stringWidth(title.getText()) + 1;
        title.setSize(Math.min(oneLine, width), Short.MAX_VALUE);
        title.setPreferredSize(new Dimension(Math.min(oneLine, width), title.getPreferredSize().height));
        title.setMaximumSize(title.getPreferredSize());
        add(title);
        for (String text : content.lines()) {
            JLabel line = new JLabel(text);
            line.putClientProperty("html.disable", Boolean.TRUE);
            line.setFont(UiTokens.caption(content.font()));
            line.setForeground(ThemeColors.secondaryText(ThemeColors.popupBackground()));
            line.setAlignmentX(Component.LEFT_ALIGNMENT);
            line.setPreferredSize(new Dimension(
                    Math.min(width, line.getPreferredSize().width), line.getPreferredSize().height));
            add(Box.createVerticalStrut(getComponentCount() == 1 ? UiTokens.SPACE_1 : 2));
            add(line);
        }
        if (!content.pills().isEmpty()) {
            JPanel tags = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            tags.setOpaque(false);
            tags.setAlignmentX(Component.LEFT_ALIGNMENT);
            for (DsPill pill : content.pills()) {
                if (tags.getComponentCount() > 0) {
                    tags.add(Box.createHorizontalStrut(UiTokens.SPACE_1));
                }
                tags.add(pill);
            }
            add(Box.createVerticalStrut(UiTokens.SPACE_1 + 2));
            add(tags);
        }
    }

    private static String shorten(String title) {
        int length = title.codePointCount(0, title.length());
        return length <= MAX_TITLE_LENGTH ? title
                : title.substring(0, title.offsetByCodePoints(0, MAX_TITLE_LENGTH)).stripTrailing() + "\u2026";
    }

    /** Right of the list, else left of it, else under or over the row, and always inside the window. */
    static Rectangle place(Rectangle row, Rectangle list, Dimension window, Dimension card) {
        int gap = UiTokens.SPACE_1;
        int margin = UiTokens.SPACE_2;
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
