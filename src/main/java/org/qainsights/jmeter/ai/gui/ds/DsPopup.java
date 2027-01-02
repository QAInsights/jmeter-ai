package org.qainsights.jmeter.ai.gui.ds;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.ButtonModel;
import javax.swing.Icon;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JSeparator;
import javax.swing.UIManager;
import javax.swing.plaf.basic.BasicCheckBoxMenuItemUI;
import javax.swing.plaf.basic.BasicMenuItemUI;
import javax.swing.plaf.basic.BasicMenuUI;
import javax.swing.plaf.basic.BasicRadioButtonMenuItemUI;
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
        DsMnemonics.installMenu(menu);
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
            subMenu.setUI(new MenuUi());
            styleItem(subMenu, body);
            styleMenu(subMenu.getPopupMenu());
        } else if (component instanceof JMenuItem item) {
            if (item instanceof JRadioButtonMenuItem) {
                item.setUI(new RadioItemUi());
            } else if (item instanceof JCheckBoxMenuItem) {
                item.setUI(new CheckItemUi());
            } else if (item.getClass() == JMenuItem.class || !(item.getUI() instanceof ItemUi)) {
                item.setUI(new ItemUi());
            }
            styleItem(item, body);
        } else if (component instanceof JSeparator separator) {
            separator.setForeground(ThemeColors.separator());
            separator.setBackground(ThemeColors.popupBackground());
        }
    }

    private static void styleItem(JMenuItem item, Font body) {
        item.setOpaque(false);
        item.setFont(body);
        item.setForeground(ThemeColors.foreground());
        item.setBackground(ThemeColors.popupBackground());
        item.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_1 + 2, UiTokens.SPACE_2, UiTokens.SPACE_1 + 2, UiTokens.SPACE_3));
    }

    /** Opt in to an accent-tinted selection for the entire popup. */
    public static final String ACCENT_SELECTION = "FeatherWand.accentSelection";

    private static boolean accentSelection(JMenuItem item) {
        return item.getParent() instanceof JPopupMenu popup
                && Boolean.TRUE.equals(popup.getClientProperty(ACCENT_SELECTION));
    }

    /** The highlight behind an active item in a Feather Wand menu, or null when the look and feel paints it. */
    public static Color highlightOf(JMenuItem item) {
        boolean styled = item.getUI() instanceof ItemUi || item.getUI() instanceof MenuUi
                || item.getUI() instanceof CheckItemUi || item.getUI() instanceof RadioItemUi;
        if (!styled) {
            return null;
        }
        return accentSelection(item) ? ThemeColors.accentSoft() : ThemeColors.hoverBackground();
    }

    private static void paintRow(Graphics graphics, JMenuItem item) {
        ButtonModel model = item.getModel();
        boolean active = item.isEnabled()
                && (model.isArmed() || (item instanceof JMenu && model.isSelected()));
        if (!active) {
            return;
        }
        Graphics2D g2 = (Graphics2D) graphics.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(highlightOf(item));
            g2.fillRoundRect(0, 0, item.getWidth(), item.getHeight(),
                    UiTokens.RADIUS_SMALL, UiTokens.RADIUS_SMALL);
        } finally {
            g2.dispose();
        }
    }

    private static final class ItemUi extends BasicMenuItemUI {
        @Override
        protected void installDefaults() {
            super.installDefaults();
            if (accentSelection(menuItem)) {
                selectionForeground = ThemeColors.readable(ThemeColors.accent(), ThemeColors.accentSoft());
                defaultTextIconGap = UiTokens.SPACE_2;
            } else {
                selectionForeground = ThemeColors.foreground();
            }
            disabledForeground = ThemeColors.secondaryText(ThemeColors.popupBackground());
        }

        @Override
        protected void paintBackground(Graphics graphics, JMenuItem item, Color background) {
            paintRow(graphics, item);
        }
    }

    private static final class MenuUi extends BasicMenuUI {
        @Override
        protected void installDefaults() {
            super.installDefaults();
            if (accentSelection(menuItem)) {
                selectionForeground = ThemeColors.readable(ThemeColors.accent(), ThemeColors.accentSoft());
                defaultTextIconGap = UiTokens.SPACE_2;
            } else {
                selectionForeground = ThemeColors.foreground();
            }
            arrowIcon = new StateIcon(StateIcon.Kind.ARROW);
        }

        @Override
        protected void paintBackground(Graphics graphics, JMenuItem item, Color background) {
            paintRow(graphics, item);
        }
    }

    private static final class CheckItemUi extends BasicCheckBoxMenuItemUI {
        @Override
        protected void installDefaults() {
            super.installDefaults();
            selectionForeground = ThemeColors.foreground();
            disabledForeground = ThemeColors.secondaryText(ThemeColors.popupBackground());
            checkIcon = new StateIcon(StateIcon.Kind.CHECK);
        }

        @Override
        protected void paintBackground(Graphics graphics, JMenuItem item, Color background) {
            paintRow(graphics, item);
        }
    }

    private static final class RadioItemUi extends BasicRadioButtonMenuItemUI {
        @Override
        protected void installDefaults() {
            super.installDefaults();
            selectionForeground = ThemeColors.foreground();
            disabledForeground = ThemeColors.secondaryText(ThemeColors.popupBackground());
            checkIcon = new StateIcon(StateIcon.Kind.CHECK);
        }

        @Override
        protected void paintBackground(Graphics graphics, JMenuItem item, Color background) {
            paintRow(graphics, item);
        }
    }

    /** Vector check mark (selected state only) and submenu arrow, drawn in theme colors. */
    private static final class StateIcon implements Icon {
        enum Kind { CHECK, ARROW }

        private static final int SIZE = 14;
        private final Kind kind;

        StateIcon(Kind kind) {
            this.kind = kind;
        }

        @Override
        public void paintIcon(Component component, Graphics graphics, int x, int y) {
            boolean enabled = component.isEnabled();
            if (kind == Kind.CHECK
                    && !(component instanceof AbstractButton button && button.isSelected())) {
                return;
            }
            Graphics2D g2 = (Graphics2D) graphics.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                Path2D path = new Path2D.Float();
                if (kind == Kind.CHECK) {
                    g2.setColor(enabled ? ThemeColors.accent()
                            : ThemeColors.secondaryText(ThemeColors.popupBackground()));
                    path.moveTo(x + 2.5, y + 7.5);
                    path.lineTo(x + 5.8, y + 10.5);
                    path.lineTo(x + 11.5, y + 3.8);
                } else {
                    g2.setColor(ThemeColors.secondaryText(ThemeColors.popupBackground()));
                    path.moveTo(x + 5, y + 3.5);
                    path.lineTo(x + 9, y + 7);
                    path.lineTo(x + 5, y + 10.5);
                }
                g2.draw(path);
            } finally {
                g2.dispose();
            }
        }

        @Override
        public int getIconWidth() {
            return SIZE;
        }

        @Override
        public int getIconHeight() {
            return SIZE;
        }
    }
}
