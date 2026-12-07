package org.qainsights.jmeter.ai.gui;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.KeyboardFocusManager;
import java.awt.RenderingHints;
import java.beans.PropertyChangeListener;

import javax.swing.BorderFactory;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.UIManager;

import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

final class FieldShell extends JPanel {

    private final JComponent control;
    private final JComponent trailing;
    private final int controlHeight;
    private final PropertyChangeListener focusListener = event -> refreshFocus();
    private boolean focused;
    private boolean invalid;

    FieldShell(JComponent control) {
        this(control, null, UiTokens.CONTROL_HEIGHT);
    }

    FieldShell(JComponent control, String suffix) {
        this(control, suffix == null || suffix.isBlank() ? null : suffixLabel(suffix),
                UiTokens.CONTROL_HEIGHT);
    }

    FieldShell(JComponent control, JComponent trailing) {
        this(control, trailing, UiTokens.CONTROL_HEIGHT);
    }

    FieldShell(JComponent control, JComponent trailing, int controlHeight) {
        super(new BorderLayout(UiTokens.SPACE_2, 0));
        this.control = control;
        this.trailing = trailing;
        this.controlHeight = Math.max(UiTokens.CONTROL_HEIGHT, controlHeight);
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(0, UiTokens.SPACE_2, 0, UiTokens.SPACE_2));
        prepareControl(control);
        add(control, BorderLayout.CENTER);
        if (trailing != null) {
            JPanel trailingSlot = new CenteredSlot(trailing);
            add(trailingSlot, BorderLayout.EAST);
        }
    }

    private static final class CenteredSlot extends JPanel {

        private final JComponent content;
        private final int rightInset;

        private CenteredSlot(JComponent content) {
            super(new GridBagLayout());
            this.content = content;
            rightInset = content instanceof SegmentedControl<?> ? UiTokens.SPACE_2 : 0;
            content.setOpaque(false);
            setOpaque(false);
            GridBagConstraints constraints = new GridBagConstraints();
            constraints.anchor = GridBagConstraints.CENTER;
            constraints.insets = new Insets(0, 0, 0, rightInset);
            add(content, constraints);
        }

        @Override
        public Dimension getMinimumSize() {
            return preferredSizeWithInset();
        }

        @Override
        public Dimension getPreferredSize() {
            return preferredSizeWithInset();
        }

        private Dimension preferredSizeWithInset() {
            Dimension preferred = content.getPreferredSize();
            return new Dimension(preferred.width + rightInset, preferred.height);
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
        } else if (control instanceof JTextArea area) {
            area.setBorder(BorderFactory.createEmptyBorder());
            area.setOpaque(false);
        } else if (control instanceof JComboBox<?> combo) {
            combo.setBorder(BorderFactory.createEmptyBorder());
            combo.setOpaque(false);
        }
    }

    void refreshTheme() {
        prepareControl(control);
        if (trailing instanceof JLabel label) {
            label.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
            label.setForeground(ThemeColors.secondaryText());
        }
        refreshFocus();
    }

    void setInvalid(boolean invalid) {
        if (this.invalid != invalid) {
            this.invalid = invalid;
            repaint();
        }
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension preferred = super.getPreferredSize();
        return new Dimension(preferred.width, Math.max(controlHeight, preferred.height));
    }

    @Override
    public Dimension getMinimumSize() {
        return PreferredHeightMinimum.preserve(super.getMinimumSize(), getPreferredSize());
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
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            float width = Math.max(0f, getWidth() - 1f);
            float height = Math.max(0f, getHeight() - 1f);
            if (width <= 0f || height <= 0f) {
                return;
            }
            Color background = ThemeColors.surface();
            if (!isEnabled()) {
                background = ThemeColors.blend(background, ThemeColors.canvas(), 0.55f);
            }
            float arc = UiTokens.RADIUS_SMALL;
            g.setColor(background);
            g.fill(new java.awt.geom.RoundRectangle2D.Float(0.5f, 0.5f, width, height, arc, arc));
            boolean highlighted = invalid || focused;
            g.setColor(invalid ? ThemeColors.error()
                    : focused ? ThemeColors.focusRing() : ThemeColors.border());
            g.setStroke(new BasicStroke(highlighted ? 1.6f : 1f));
            float inset = highlighted ? 1f : 0.5f;
            float span = highlighted ? 2f : 1f;
            g.draw(new java.awt.geom.RoundRectangle2D.Float(
                    inset, inset, Math.max(0f, getWidth() - span), Math.max(0f, getHeight() - span), arc, arc));
        } finally {
            g.dispose();
        }
    }

    private void refreshFocus() {
        java.awt.Component focusOwner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        boolean within = focusOwner != null
                && (focusOwner == this || javax.swing.SwingUtilities.isDescendingFrom(focusOwner, this));
        if (focused != within) {
            focused = within;
            repaint();
        }
    }
}
