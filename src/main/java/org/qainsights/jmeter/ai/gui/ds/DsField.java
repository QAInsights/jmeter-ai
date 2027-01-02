package org.qainsights.jmeter.ai.gui.ds;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.KeyboardFocusManager;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.beans.PropertyChangeListener;
import javax.swing.BorderFactory;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Shared input-field chrome wrapping a text field, password field, text area,
 * or combo box with a unified HiDPI rounded border, focus ring, invalid error
 * state, and optional suffix or trailing action slot.
 */
public class DsField extends JPanel {

    /** Room for the outline, which is thickest with the focus ring. */
    private static final int OUTLINE = 2;

    private final JComponent control;
    private final JComponent trailing;
    private final JLabel suffixLabel;
    private final int controlHeight;
    private final PropertyChangeListener focusListener = event -> refreshFocus();
    private boolean focused;
    private boolean invalid;

    public DsField(JComponent control) {
        this(control, (JComponent) null, null, UiTokens.CONTROL_HEIGHT);
    }

    public DsField(JComponent control, String suffix) {
        this(control, suffix == null || suffix.isBlank() ? null : suffixLabel(suffix));
    }

    private DsField(JComponent control, JLabel suffixLabel) {
        this(control, suffixLabel, suffixLabel, UiTokens.CONTROL_HEIGHT);
    }

    public DsField(JComponent control, JComponent trailing) {
        this(control, trailing, null, UiTokens.CONTROL_HEIGHT);
    }

    public DsField(JComponent control, JComponent trailing, int controlHeight) {
        this(control, trailing, null, controlHeight);
    }

    private DsField(JComponent control, JComponent trailing, JLabel suffixLabel, int controlHeight) {
        super(new BorderLayout(UiTokens.SPACE_2, 0));
        this.control = control;
        this.trailing = trailing;
        this.suffixLabel = suffixLabel;
        this.controlHeight = Math.max(UiTokens.COMPACT_CONTROL_HEIGHT, controlHeight);
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(0, UiTokens.SPACE_2, 0, UiTokens.SPACE_2));
        prepareControl(control);
        add(control, BorderLayout.CENTER);
        if (trailing != null) {
            JPanel slot = new JPanel(new GridBagLayout());
            slot.setOpaque(false);
            trailing.setOpaque(false);
            slot.add(trailing, new GridBagConstraints());
            add(slot, BorderLayout.EAST);
        }
    }

    public JComponent control() {
        return control;
    }

    public boolean isInvalid() {
        return invalid;
    }

    public void setInvalid(boolean invalid) {
        if (this.invalid != invalid) {
            this.invalid = invalid;
            repaint();
        }
    }

    public boolean isFieldFocused() {
        return focused;
    }

    public void refreshTheme() {
        if (control != null) {
            prepareControl(control);
        }
        if (suffixLabel != null) {
            suffixLabel.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
            suffixLabel.setForeground(ThemeColors.secondaryText());
        }
        refreshFocus();
        repaint();
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (control != null) {
            refreshTheme();
        }
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension preferred = super.getPreferredSize();
        return new Dimension(preferred.width, Math.max(controlHeight, preferred.height));
    }

    @Override
    public Dimension getMinimumSize() {
        Dimension min = super.getMinimumSize();
        Dimension pref = getPreferredSize();
        return new Dimension(min.width, Math.max(min.height, pref.height));
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (control != null) {
            control.setEnabled(enabled);
        }
        if (trailing != null) {
            trailing.setEnabled(enabled);
        }
        repaint();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        KeyboardFocusManager.getCurrentKeyboardFocusManager()
                .addPropertyChangeListener("focusOwner", focusListener);
        refreshFocus();
    }

    @Override
    public void removeNotify() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager()
                .removePropertyChangeListener("focusOwner", focusListener);
        super.removeNotify();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        paintFieldChrome(graphics, getWidth(), getHeight(), isEnabled(), focused, invalid, ThemeColors.canvas());
    }

    /** A control that fills its own background, like a standard dropdown, must not cover the outline. */
    @Override
    protected void paintChildren(Graphics graphics) {
        Graphics inside = graphics.create();
        try {
            inside.clipRect(OUTLINE, OUTLINE, getWidth() - 2 * OUTLINE, getHeight() - 2 * OUTLINE);
            super.paintChildren(inside);
        } finally {
            inside.dispose();
        }
    }

    /** Paints the shared HiDPI-safe rounded input chrome used by {@link DsField} and legacy field shells. */
    public static void paintFieldChrome(
            Graphics graphics,
            int componentWidth,
            int componentHeight,
            boolean enabled,
            boolean focused,
            boolean invalid,
            Color baseBackground) {
        Graphics2D g2 = (Graphics2D) graphics.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            float width = Math.max(0f, componentWidth - 1f);
            float height = Math.max(0f, componentHeight - 1f);
            if (width <= 0f || height <= 0f) {
                return;
            }
            Color background = baseBackground != null ? baseBackground : ThemeColors.canvas();
            if (!enabled) {
                background = ThemeColors.blend(ThemeColors.surface(), ThemeColors.canvas(), 0.55f);
            }
            float arc = UiTokens.RADIUS_SMALL;
            g2.setColor(background);
            g2.fill(new RoundRectangle2D.Float(0.5f, 0.5f, width, height, arc, arc));
            boolean highlighted = invalid || focused;
            g2.setColor(invalid ? ThemeColors.error()
                    : focused ? ThemeColors.focusRing() : ThemeColors.border());
            g2.setStroke(new BasicStroke(highlighted ? 1.6f : 1f));
            float inset = highlighted ? 1f : 0.5f;
            float span = highlighted ? 2f : 1f;
            g2.draw(new RoundRectangle2D.Float(
                    inset, inset, Math.max(0f, componentWidth - span),
                    Math.max(0f, componentHeight - span), arc, arc));
        } finally {
            g2.dispose();
        }
    }

    private void refreshFocus() {
        Component focusOwner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        boolean within = focusOwner != null
                && (focusOwner == this || SwingUtilities.isDescendingFrom(focusOwner, this));
        if (focused != within) {
            focused = within;
            repaint();
        }
    }

    private static JLabel suffixLabel(String suffix) {
        JLabel label = new JLabel(suffix);
        label.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
        label.setForeground(ThemeColors.secondaryText());
        return label;
    }

    private static void prepareControl(JComponent control) {
        if (control instanceof JTextField field) {
            field.setBorder(BorderFactory.createEmptyBorder());
            field.setOpaque(false);
            field.setForeground(ThemeColors.foreground());
            field.setCaretColor(ThemeColors.foreground());
        } else if (control instanceof JTextArea area) {
            area.setBorder(BorderFactory.createEmptyBorder());
            area.setOpaque(false);
            area.setForeground(ThemeColors.foreground());
            area.setCaretColor(ThemeColors.foreground());
        } else if (control instanceof JComboBox<?> combo) {
            combo.setBorder(BorderFactory.createEmptyBorder());
            combo.setOpaque(false);
            combo.setBackground(ThemeColors.canvas());
            combo.setForeground(ThemeColors.foreground());
        }
    }
}
