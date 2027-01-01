package org.qainsights.jmeter.ai.gui;

import java.awt.FlowLayout;
import java.awt.Window;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsPopup;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * The configurable group of tool buttons in the main window's top-right menu bar.
 * Buttons keep the user's order; tools that do not fit move into a More menu
 * instead of pushing the JMeter menus off screen.
 */
final class HeaderShortcutBar extends javax.swing.JPanel {
    private static final int ICON_SIZE = HeaderShortcut.ICON_SIZE;

    private final Consumer<HeaderShortcut> action;
    private final Map<HeaderShortcut, DsButton> buttons = new EnumMap<>(HeaderShortcut.class);
    private final DsButton moreButton;
    private final JPopupMenu moreMenu = new JPopupMenu();
    private HeaderShortcut.State state;
    private List<HeaderShortcut> overflow = List.of();
    private int lastAvailableWidth;

    HeaderShortcutBar(Consumer<HeaderShortcut> action) {
        this(action, HeaderShortcut.load());
    }

    HeaderShortcutBar(Consumer<HeaderShortcut> action, HeaderShortcut.State state) {
        super(new FlowLayout(FlowLayout.RIGHT, UiTokens.HEADER_ACTION_GAP, 0));
        this.action = action == null ? shortcut -> { } : action;
        setOpaque(false);
        moreMenu.putClientProperty(DsPopup.ACCENT_SELECTION, true);

        moreButton = new DsButton("", DsButton.Kind.GHOST);
        moreButton.iconOnly(UiTokens.HEADER_CONTROL_HEIGHT);
        moreButton.setIcon(ActionIcons.more(ICON_SIZE));
        moreButton.setToolTipText("More header shortcuts");
        moreButton.getAccessibleContext().setAccessibleName("More header shortcuts");
        moreButton.addActionListener(event -> showOverflow());

        this.state = state;
        rebuildButtons();
        refreshTheme();
        showOnlyOverflow();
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
        return state.visible().isEmpty() ? 0 : UiTokens.HEADER_CONTROL_HEIGHT;
    }

    int lastAvailableWidth() {
        return lastAvailableWidth;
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

    javax.swing.Icon iconFor(HeaderShortcut shortcut) {
        DsButton button = buttons.get(shortcut);
        return button == null ? null : button.getIcon();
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
        for (HeaderShortcut shortcut : HeaderShortcut.values()) {
            DsButton button = buttons.get(shortcut);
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
        revalidate();
        repaint();
    }

    private void showOnlyOverflow() {
        List<HeaderShortcut> visible = state.visible();
        for (DsButton button : buttons.values()) {
            button.setVisible(false);
        }
        overflow = visible;
        moreButton.setVisible(!visible.isEmpty());
        moreButton.setToolTipText(visible.isEmpty() ? "More header shortcuts"
                : "More header shortcuts (" + visible.size() + ")");
        moreButton.getAccessibleContext().setAccessibleName(visible.isEmpty()
                ? "More header shortcuts" : "More header shortcuts, " + visible.size() + " hidden");
        setVisible(!visible.isEmpty());
        rebuildMoreMenu();
    }

    private static int widthFor(int iconCount, boolean withMore) {
        int cells = iconCount + (withMore ? 1 : 0);
        if (cells == 0) {
            return 0;
        }
        return cells * UiTokens.HEADER_CONTROL_HEIGHT
                + (cells - 1) * UiTokens.HEADER_ACTION_GAP;
    }

    private void rebuildButtons() {
        removeAll();
        buttons.clear();
        for (HeaderShortcut shortcut : state.order()) {
            DsButton button = new DsButton("", DsButton.Kind.GHOST);
            button.iconOnly(UiTokens.HEADER_CONTROL_HEIGHT);
            button.addActionListener(event -> activate(shortcut));
            buttons.put(shortcut, button);
            add(button);
        }
        add(moreButton);
        refreshTheme();
    }

    /** Refreshes icons, accessible names and state colors after a theme change. */
    void refreshTheme() {
        for (HeaderShortcut shortcut : HeaderShortcut.values()) {
            DsButton button = buttons.get(shortcut);
            if (button == null) {
                continue;
            }
            button.setIcon(shortcut.icon(ICON_SIZE));
            button.setToolTipText(shortcut.tooltip());
            button.getAccessibleContext().setAccessibleName(shortcut.tooltip());
        }
        moreButton.setIcon(ActionIcons.more(ICON_SIZE));
        rebuildMoreMenu();
        revalidate();
        repaint();
    }

    private void rebuildMoreMenu() {
        moreMenu.removeAll();
        for (HeaderShortcut shortcut : overflow) {
            JMenuItem item = new JMenuItem(shortcut.title(), shortcut.icon(ICON_SIZE));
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
        int leftRoom = leftRoom();
        int x = SessionMenuButton.menuX(moreButton.getWidth(),
                moreMenu.getPreferredSize().width, leftRoom);
        moreMenu.show(moreButton, x, moreButton.getHeight());
    }

    private int leftRoom() {
        Window window = SwingUtilities.getWindowAncestor(this);
        if (window == null) {
            return Integer.MAX_VALUE;
        }
        return SwingUtilities.convertPoint(this, 0, 0, window).x - window.getInsets().left;
    }

    private void activate(HeaderShortcut shortcut) {
        action.accept(shortcut);
    }
}
