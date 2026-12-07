package org.qainsights.jmeter.ai.gui.ds;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import javax.swing.BorderFactory;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JSeparator;
import javax.swing.UIManager;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiElevation;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Shared floating popup container and context-menu styling helpers.
 * <p>
 * Use {@code new DsPopup()} as the root content panel for undecorated popup
 * dialogs (such as Model Picker and IntelliSense), and {@link #styleMenu(JPopupMenu)}
 * to bring Swing context menus onto the same surface palette and spacing.
 */
public class DsPopup extends JPanel {

    private int radius = UiTokens.RADIUS_SMALL;

    public DsPopup() {
        super(new BorderLayout());
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_1, UiTokens.SPACE_1, UiTokens.SPACE_1, UiTokens.SPACE_1));
    }

    public DsPopup setRadius(int radius) {
        this.radius = Math.max(0, radius);
        repaint();
        return this;
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        UiElevation.POPUP.paintSurface((Graphics2D) graphics, getWidth(), getHeight(), radius);
    }

    /** Applies consistent Feather Wand surface, border, and item spacing to a {@link JPopupMenu}. */
    public static JPopupMenu styleMenu(JPopupMenu menu) {
        if (menu == null) {
            return null;
        }
        menu.setBackground(ThemeColors.popupBackground());
        menu.setForeground(ThemeColors.foreground());
        menu.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemeColors.border(), 1),
                BorderFactory.createEmptyBorder(
                        UiTokens.SPACE_1, UiTokens.SPACE_1, UiTokens.SPACE_1, UiTokens.SPACE_1)));
        Font body = UiTokens.body(UIManager.getFont("MenuItem.font"));
        for (Component child : menu.getComponents()) {
            styleComponent(child, body);
        }
        return menu;
    }

    /** Applies consistent typography, colors, and insets to a single menu item. */
    public static void styleMenuItem(JMenuItem item) {
        if (item == null) {
            return;
        }
        Font body = UiTokens.body(UIManager.getFont("MenuItem.font"));
        styleComponent(item, body);
    }

    private static void styleComponent(Component component, Font body) {
        if (component instanceof JMenu subMenu) {
            subMenu.setFont(body);
            subMenu.setForeground(ThemeColors.foreground());
            subMenu.setBackground(ThemeColors.popupBackground());
            subMenu.setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_1 + 1, UiTokens.SPACE_2, UiTokens.SPACE_1 + 1, UiTokens.SPACE_2));
            styleMenu(subMenu.getPopupMenu());
        } else if (component instanceof JMenuItem item) {
            item.setFont(body);
            item.setForeground(item.isEnabled() ? ThemeColors.foreground() : ThemeColors.secondaryText());
            item.setBackground(ThemeColors.popupBackground());
            item.setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_1 + 1, UiTokens.SPACE_2, UiTokens.SPACE_1 + 1, UiTokens.SPACE_2));
        } else if (component instanceof JSeparator separator) {
            separator.setForeground(ThemeColors.separator());
            separator.setBackground(ThemeColors.popupBackground());
        }
    }
}
