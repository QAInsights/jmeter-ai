package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.accessibility.AccessibleAction;
import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.UIManager;
import org.qainsights.jmeter.ai.connect.ConnectorPreset;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** One entry in the Connectors list: logo, name, a short hint and, once set up, whether it is on. */
final class ConnectorRow extends JPanel {

    private static final int WIDTH = 226;

    private final String title;
    private final JLabel hint;
    private final JLabel state = new JLabel();
    private boolean selected;
    private boolean rollover;
    private Runnable activation = () -> { };

    ConnectorRow(String title, String hintText, ConnectorPreset preset) {
        super(new BorderLayout(UiTokens.SPACE_2, 0));
        this.title = title;
        setOpaque(false);
        setFocusable(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setAlignmentX(Component.LEFT_ALIGNMENT);
        setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2));
        JPanel logoSlot = new JPanel(new BorderLayout());
        logoSlot.setOpaque(false);
        logoSlot.add(new JLabel(icon(preset, 28, 18)), BorderLayout.NORTH);
        add(logoSlot, BorderLayout.WEST);

        JLabel name = LabelUtils.plain(title);
        name.setFont(UiTokens.label(UIManager.getFont("Label.font")));
        name.setForeground(ThemeColors.foreground());
        hint = LabelUtils.plain(hintText);
        hint.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
        hint.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
        state.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
        state.setVisible(false);
        JPanel copy = new JPanel();
        copy.setOpaque(false);
        copy.setLayout(new BoxLayout(copy, BoxLayout.Y_AXIS));
        copy.add(name);
        copy.add(Box.createVerticalStrut(UiTokens.SPACE_1));
        copy.add(hint);
        copy.add(state);
        add(copy, BorderLayout.CENTER);

        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent event) {
                setRollover(true);
            }

            @Override
            public void mouseExited(MouseEvent event) {
                setRollover(false);
            }

            @Override
            public void mouseClicked(MouseEvent event) {
                if (event.getButton() == MouseEvent.BUTTON1) {
                    requestFocusInWindow();
                    activation.run();
                }
            }
        };
        install(this, mouse);
        bind(KeyEvent.VK_SPACE, "activate");
        bind(KeyEvent.VK_ENTER, "activate");
        addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent event) {
                repaint();
            }

            @Override
            public void focusLost(FocusEvent event) {
                repaint();
            }
        });
        describe();
    }

    /** The connector's logo on a tile, or a generic mark for a custom server. */
    static Icon icon(ConnectorPreset preset, int tileSize, int logoSize) {
        return preset.logo() == null ? BrandLogo.actionTile("workflow", tileSize, logoSize)
                : BrandLogo.tile(preset.logo(), tileSize, logoSize);
    }

    void onActivate(Runnable action) {
        activation = action == null ? () -> { } : action;
    }

    /** Shows "On" or "Off" under the hint, or nothing when the connector is not set up. */
    void setState(Boolean on) {
        state.setVisible(on != null);
        if (on != null) {
            state.setText(on ? "On" : "Off");
            state.setForeground(on ? ThemeColors.success() : ThemeColors.secondaryText(ThemeColors.surface()));
        }
        describe();
        revalidate();
        repaint();
    }

    String title() {
        return title;
    }

    String stateText() {
        return state.isVisible() ? state.getText() : "";
    }

    boolean isSelected() {
        return selected;
    }

    void setSelected(boolean value) {
        if (selected != value) {
            selected = value;
            repaint();
        }
    }

    private void setRollover(boolean value) {
        if (rollover != value) {
            rollover = value;
            repaint();
        }
    }

    private void describe() {
        getAccessibleContext().setAccessibleName(title + ", " + hint.getText()
                + (state.isVisible() ? ", " + state.getText() : ""));
    }

    private void bind(int keyCode, String action) {
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(keyCode, 0), action);
        getActionMap().put(action, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                activation.run();
            }
        });
    }

    private static void install(Component component, MouseAdapter mouse) {
        component.addMouseListener(mouse);
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                install(child, mouse);
            }
        }
    }

    @Override
    public Dimension getPreferredSize() {
        // A fixed width: a long connector name is cut with an ellipsis instead of widening the list.
        return new Dimension(WIDTH, super.getPreferredSize().height);
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g2 = (Graphics2D) graphics.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(selected ? ThemeColors.accentSoft()
                    : rollover ? ThemeColors.hoverBackground() : ThemeColors.surface());
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), UiTokens.RADIUS_MEDIUM, UiTokens.RADIUS_MEDIUM);
            if (selected) {
                g2.setColor(ThemeColors.accent());
                g2.fillRoundRect(0, 0, UiTokens.SPACE_1, getHeight(), UiTokens.SPACE_1, UiTokens.SPACE_1);
            }
            if (isFocusOwner()) {
                g2.setColor(ThemeColors.focusRing());
                g2.drawRoundRect(1, 1, Math.max(0, getWidth() - 3), Math.max(0, getHeight() - 3),
                        UiTokens.RADIUS_MEDIUM, UiTokens.RADIUS_MEDIUM);
            }
        } finally {
            g2.dispose();
        }
        super.paintComponent(graphics);
    }

    @Override
    public AccessibleContext getAccessibleContext() {
        if (accessibleContext == null) {
            accessibleContext = new AccessibleRow();
        }
        return accessibleContext;
    }

    /** Announced as a button that assistive technology can press. */
    private final class AccessibleRow extends AccessibleJPanel implements AccessibleAction {
        @Override
        public AccessibleRole getAccessibleRole() {
            return AccessibleRole.PUSH_BUTTON;
        }

        @Override
        public AccessibleAction getAccessibleAction() {
            return this;
        }

        @Override
        public int getAccessibleActionCount() {
            return 1;
        }

        @Override
        public String getAccessibleActionDescription(int index) {
            return index == 0 ? "click" : null;
        }

        @Override
        public boolean doAccessibleAction(int index) {
            if (index != 0) {
                return false;
            }
            activation.run();
            return true;
        }
    }
}
