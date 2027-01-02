package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.AbstractAction;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsPopup;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Responsive row of configurable header shortcuts. Tools that do not fit move into
 * a More menu instead of being clipped past the edge of the window.
 */
final class HeaderShortcutBar extends javax.swing.JPanel {
    private final Consumer<HeaderShortcut> action;
    private final Map<HeaderShortcut, DsButton> buttons = new EnumMap<>(HeaderShortcut.class);
    private final DsButton moreButton;
    private final JPopupMenu moreMenu = new JPopupMenu();
    private HeaderShortcut.State state;
    private List<HeaderShortcut> overflow = List.of();
    private int lastAvailableWidth = Integer.MAX_VALUE;
    private int appliedVisibleCount = -1;
    private boolean appliedShowMore;
    /** The one button that Tab reaches. Arrow keys move along the row. */
    private DsButton tabStop;

    HeaderShortcutBar(Consumer<HeaderShortcut> action) {
        this(action, HeaderShortcut.load());
    }

    HeaderShortcutBar(Consumer<HeaderShortcut> action, HeaderShortcut.State state) {
        super(new FlowLayout(FlowLayout.RIGHT, UiTokens.HEADER_ACTION_GAP, 0));
        this.action = action == null ? shortcut -> { } : action;
        this.state = state == null ? HeaderShortcut.State.defaults() : state;
        setOpaque(false);
        moreMenu.putClientProperty(DsPopup.ACCENT_SELECTION, true);

        moreButton = new DsButton("", DsButton.Kind.GHOST);
        moreButton.addActionListener(event -> {
            focusFollowsClick(moreButton);
            showOverflow();
        });
        bindArrowKeys(moreButton);
        rebuildButtons();
        refreshTheme();
        fitToWidth(Integer.MAX_VALUE);
    }

    /** Re-reads user.properties after Settings changes the layout. */
    void refreshFromPreferences() {
        state = HeaderShortcut.load();
        rebuildButtons();
        refreshTheme();
        fitToWidth(lastAvailableWidth);
    }

    /** Width reserved when the menu bar has room for only the overflow button. */
    int minimumWidth() {
        return state.visible().isEmpty() ? 0 : widthFor(0, true);
    }

    int visibleShortcutCount() {
        int count = 0;
        for (DsButton button : buttons.values()) {
            if (button.isVisible()) {
                count++;
            }
        }
        return count;
    }

    int overflowCount() {
        return overflow.size();
    }

    boolean moreButtonVisible() {
        return moreButton.isVisible();
    }

    javax.swing.Icon iconFor(HeaderShortcut shortcut) {
        DsButton button = buttons.get(shortcut);
        return button == null ? null : button.getIcon();
    }

    @Override public Dimension getPreferredSize() {
        return new Dimension(widthFor(state.visible().size(), false), controlSize());
    }

    @Override public Dimension getMinimumSize() {
        return new Dimension(minimumWidth(), controlSize());
    }

    @Override public Dimension getMaximumSize() {
        return getPreferredSize();
    }

    /** Refits whenever the menu bar gives this group less than its preferred width. */
    @Override public void doLayout() {
        fitToWidth(getWidth());
        super.doLayout();
    }

    /** Fits as many configured tools as possible; the rest stay reachable in More. */
    void fitToWidth(int availableWidth) {
        lastAvailableWidth = Math.max(0, availableWidth);
        List<HeaderShortcut> visible = state.visible();
        if (visible.isEmpty()) {
            overflow = List.of();
            setVisible(false);
            for (DsButton button : buttons.values()) {
                button.setVisible(false);
            }
            moreButton.setVisible(false);
            appliedVisibleCount = 0;
            appliedShowMore = false;
            return;
        }

        setVisible(true);
        int count = visible.size();
        if (widthFor(count, false) <= lastAvailableWidth) {
            show(count, false, visible);
            return;
        }

        int fitting = 0;
        for (int candidate = 0; candidate < count; candidate++) {
            if (widthFor(candidate, true) <= lastAvailableWidth) {
                fitting = candidate;
            }
        }
        show(fitting, true, visible);
    }

    private void show(int visibleCount, boolean showMore, List<HeaderShortcut> visible) {
        if (appliedVisibleCount == visibleCount && appliedShowMore == showMore) {
            return;
        }
        appliedVisibleCount = visibleCount;
        appliedShowMore = showMore;
        // Asked first, because Swing moves the focus out of the bar as soon as its button is hidden.
        boolean focused = holdsFocus();
        DsButton previous = tabStop;
        for (HeaderShortcut shortcut : HeaderShortcut.values()) {
            DsButton button = buttons.get(shortcut);
            if (button == null) {
                continue;
            }
            int index = visible.indexOf(shortcut);
            button.setVisible(index >= 0 && index < visibleCount);
        }
        overflow = showMore ? List.copyOf(visible.subList(visibleCount, visible.size())) : List.of();
        moreButton.setVisible(showMore);
        moreButton.setToolTipText(showMore && !overflow.isEmpty()
                ? "More header shortcuts (" + overflow.size() + ")"
                : "More header shortcuts");
        moreButton.getAccessibleContext().setAccessibleName(showMore && !overflow.isEmpty()
                ? "More header shortcuts, " + overflow.size() + " hidden"
                : "More header shortcuts");
        rebuildMoreMenu();
        updateTabStop();
        if (focused && tabStop != previous) {
            tabStop.requestFocusInWindow(FocusEvent.Cause.TRAVERSAL);
        }
        revalidate();
        repaint();
    }

    /** On the button itself, because JMeter's look and feel has its own use for arrow keys on buttons. */
    private void bindArrowKeys(DsButton button) {
        bindKey(button, KeyEvent.VK_LEFT, -1);
        bindKey(button, KeyEvent.VK_RIGHT, 1);
    }

    private void bindKey(DsButton button, int key, int step) {
        String name = "move" + step;
        button.getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key, 0), name);
        button.getActionMap().put(name, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) {
                moveFocus(step);
            }
        });
    }

    void moveFocus(int step) {
        List<DsButton> row = shownButtons();
        int next = row.indexOf(tabStop) + step;
        if (next < 0 || next >= row.size()) {
            return;
        }
        moveTo(row.get(next), FocusEvent.Cause.TRAVERSAL);
    }

    private boolean holdsFocus() {
        Window window = SwingUtilities.getWindowAncestor(this);
        return window != null && tabStop != null && window.getMostRecentFocusOwner() == tabStop;
    }

    /** Only when the focus is in the row already, so a click never takes it from the test plan. */
    private void focusFollowsClick(DsButton clicked) {
        if (clicked != tabStop && holdsFocus()) {
            moveTo(clicked, FocusEvent.Cause.MOUSE_EVENT);
        }
    }

    /** With the keyboard as the cause, the focus ring shows. */
    private void moveTo(DsButton next, FocusEvent.Cause cause) {
        DsButton previous = tabStop;
        tabStop = next;
        next.setFocusable(true);
        next.requestFocusInWindow(cause);
        previous.setFocusable(false);
    }

    private List<DsButton> shownButtons() {
        List<DsButton> shown = new ArrayList<>();
        for (Component child : getComponents()) {
            if (child instanceof DsButton button && button.isVisible()) {
                shown.add(button);
            }
        }
        return shown;
    }

    private void updateTabStop() {
        List<DsButton> row = shownButtons();
        if (!row.contains(tabStop)) {
            tabStop = row.isEmpty() ? null : row.get(0);
        }
        for (DsButton button : row) {
            button.setFocusable(button == tabStop);
        }
    }

    private static int controlSize() {
        return Math.round(UiTokens.HEADER_CONTROL_HEIGHT * UiTokens.zoom());
    }

    private static int widthFor(int iconCount, boolean withMore) {
        int cells = iconCount + (withMore ? 1 : 0);
        if (cells == 0) {
            return 0;
        }
        return cells * controlSize()
                + (cells - 1) * UiTokens.HEADER_ACTION_GAP
                + 2 * UiTokens.HEADER_ACTION_GAP;
    }

    private void rebuildButtons() {
        removeAll();
        buttons.clear();
        appliedVisibleCount = -1;
        int side = controlSize();
        for (HeaderShortcut shortcut : state.visible()) {
            DsButton button = new DsButton("", DsButton.Kind.GHOST);
            button.iconOnly(side);
            button.addActionListener(event -> {
                focusFollowsClick(button);
                activate(shortcut);
            });
            bindArrowKeys(button);
            buttons.put(shortcut, button);
            add(button);
        }
        moreButton.iconOnly(side);
        add(moreButton);
    }

    /** A native look-and-feel change reaches this group only here; its icons carry theme colors. */
    @Override public void updateUI() {
        super.updateUI();
        // The superclass constructor calls this before the buttons exist.
        if (buttons != null) {
            refreshTheme();
        }
    }

    /** Refreshes icons, accessible names and state colors after a theme or zoom change. */
    void refreshTheme() {
        int side = controlSize();
        for (Map.Entry<HeaderShortcut, DsButton> entry : buttons.entrySet()) {
            HeaderShortcut shortcut = entry.getKey();
            DsButton button = entry.getValue();
            button.iconOnly(side);
            button.setIcon(shortcut.icon(HeaderShortcut.ICON_SIZE));
            button.setToolTipText(shortcut.tooltip());
            button.getAccessibleContext().setAccessibleName(shortcut.tooltip());
        }
        moreButton.iconOnly(side);
        moreButton.setIcon(ActionIcons.more(Math.max(1,
                Math.round(HeaderShortcut.ICON_SIZE * UiTokens.zoom()))));
        rebuildMoreMenu();
        fitToWidth(lastAvailableWidth);
        revalidate();
        repaint();
    }

    private void rebuildMoreMenu() {
        moreMenu.removeAll();
        for (HeaderShortcut shortcut : overflow) {
            JMenuItem item = new JMenuItem(shortcut.title(), shortcut.icon(HeaderShortcut.ICON_SIZE));
            item.getAccessibleContext().setAccessibleName(shortcut.tooltip());
            item.addActionListener(event -> activate(shortcut));
            moreMenu.add(item);
        }
    }

    private void showOverflow() {
        if (overflow.isEmpty()) {
            return;
        }
        rebuildMoreMenu();
        DsPopup.styleMenu(moreMenu);
        int x = SessionMenuButton.menuX(moreButton.getWidth(),
                moreMenu.getPreferredSize().width, leftRoom());
        moreMenu.show(moreButton, x, moreButton.getHeight());
    }

    private int leftRoom() {
        Window window = SwingUtilities.getWindowAncestor(this);
        if (window == null) {
            return Integer.MAX_VALUE;
        }
        return SwingUtilities.convertPoint(moreButton, 0, 0, window).x - window.getInsets().left;
    }

    private void activate(HeaderShortcut shortcut) {
        action.accept(shortcut);
    }
}
