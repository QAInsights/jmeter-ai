package org.qainsights.jmeter.ai.gui.ds;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JCheckBox;
import javax.swing.plaf.basic.BasicCheckBoxUI;
import javax.swing.plaf.basic.BasicGraphicsUtils;
import org.qainsights.jmeter.ai.gui.theme.TextRendering;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

public class DsCheckBox extends JCheckBox {

    private boolean keyboardFocus;

    public DsCheckBox() {
        super();
        installKeyboardFocusTracking();
    }

    public DsCheckBox(String text) {
        super(text);
        installKeyboardFocusTracking();
    }

    public DsCheckBox(String text, boolean selected) {
        super(text, selected);
        installKeyboardFocusTracking();
    }

    public boolean keyboardFocus() {
        return keyboardFocus;
    }

    static Color uncheckedBorder() {
        return ThemeColors.blend(ThemeColors.foreground(), ThemeColors.elevatedSurface(), 0.55f);
    }

    @Override
    public void updateUI() {
        setUI(new DsCheckBoxUI());
        setOpaque(false);
        setFocusPainted(false);
        setBorderPainted(false);
        setRolloverEnabled(true);
        setIconTextGap(UiTokens.SPACE_2);
        setForeground(ThemeColors.foreground());
        BoxIcon icon = new BoxIcon();
        setIcon(icon);
        setSelectedIcon(icon);
        setDisabledIcon(icon);
        setDisabledSelectedIcon(icon);
        setPressedIcon(icon);
        setRolloverIcon(icon);
        setRolloverSelectedIcon(icon);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        TextRendering.matchTextHints(this, graphics);
        super.paintComponent(graphics);
    }

    private void installKeyboardFocusTracking() {
        addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent event) {
                keyboardFocus = isKeyboardCause(event.getCause());
                repaint();
            }

            @Override
            public void focusLost(FocusEvent event) {
                keyboardFocus = false;
                repaint();
            }
        });
    }

    private static boolean isKeyboardCause(FocusEvent.Cause cause) {
        return cause == FocusEvent.Cause.TRAVERSAL
                || cause == FocusEvent.Cause.TRAVERSAL_UP
                || cause == FocusEvent.Cause.TRAVERSAL_DOWN
                || cause == FocusEvent.Cause.TRAVERSAL_FORWARD
                || cause == FocusEvent.Cause.TRAVERSAL_BACKWARD;
    }

    private static final class DsCheckBoxUI extends BasicCheckBoxUI {
        @Override
        protected void paintText(Graphics graphics, AbstractButton button, Rectangle textRect, String text) {
            if (text == null || text.isEmpty()) {
                return;
            }
            graphics.setColor(button.isEnabled()
                    ? button.getForeground()
                    : ThemeColors.blend(ThemeColors.foreground(), ThemeColors.canvas(), 0.5f));
            FontMetrics metrics = graphics.getFontMetrics(button.getFont());
            int baseline = textRect.y + metrics.getAscent();
            if (graphics instanceof Graphics2D graphics2D) {
                BasicGraphicsUtils.drawStringUnderlineCharAt(
                        button, graphics2D, text, button.getDisplayedMnemonicIndex(), textRect.x, baseline);
            } else {
                BasicGraphicsUtils.drawStringUnderlineCharAt(
                        graphics, text, button.getDisplayedMnemonicIndex(), textRect.x, baseline);
            }
        }

        @Override
        protected void paintFocus(
                Graphics graphics, Rectangle textRect, Dimension size) {
        }
    }

    private static final class BoxIcon implements Icon {
        private static int scaledSize() {
            return Math.round(UiTokens.CHECKBOX_SIZE * UiTokens.zoom());
        }

        @Override
        public void paintIcon(Component component, Graphics graphics, int x, int y) {
            int size = scaledSize();
            if (size <= 0 || !(graphics instanceof Graphics2D source)) {
                return;
            }
            Graphics2D g2 = (Graphics2D) source.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

                AbstractButton button = component instanceof AbstractButton abstractButton
                        ? abstractButton : null;
                boolean enabled = component.isEnabled();
                boolean selected = button != null && button.isSelected();
                boolean rollover = enabled && button != null && button.getModel().isRollover();

                Color fill = fillFor(enabled, selected, rollover);
                float arc = UiTokens.RADIUS_SMALL / 2f;
                g2.setColor(fill);
                g2.fill(new RoundRectangle2D.Float(x + 0.5f, y + 0.5f, size - 1f, size - 1f, arc, arc));

                Color border = borderFor(enabled, selected, rollover);
                if (border != null) {
                    g2.setColor(border);
                    g2.setStroke(new BasicStroke(1f));
                    g2.draw(new RoundRectangle2D.Float(x + 0.5f, y + 0.5f, size - 1f, size - 1f, arc, arc));
                }

                if (selected) {
                    float zoom = UiTokens.zoom();
                    float checkScale = size / 14f;
                    Path2D check = new Path2D.Float();
                    check.moveTo(x + 2.5f * checkScale, y + 7.5f * checkScale);
                    check.lineTo(x + 5.8f * checkScale, y + 10.5f * checkScale);
                    check.lineTo(x + 11.5f * checkScale, y + 3.8f * checkScale);
                    g2.setColor(ThemeColors.onAccent());
                    g2.setStroke(new BasicStroke(1.6f * zoom, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g2.draw(check);
                }

                if (component instanceof DsCheckBox checkBox
                        && checkBox.isFocusOwner() && checkBox.keyboardFocus()) {
                    g2.setColor(ThemeColors.focusRing());
                    g2.setStroke(new BasicStroke(1.6f));
                    g2.draw(new RoundRectangle2D.Float(
                            x - 1.5f, y - 1.5f, size + 3f, size + 3f, arc + 3f, arc + 3f));
                }
            } finally {
                g2.dispose();
            }
        }

        @Override
        public int getIconWidth() {
            return scaledSize();
        }

        @Override
        public int getIconHeight() {
            return scaledSize();
        }

        private static Color fillFor(boolean enabled, boolean selected, boolean rollover) {
            if (!enabled) {
                return selected
                        ? ThemeColors.blend(ThemeColors.accent(), ThemeColors.canvas(), 0.42f)
                        : ThemeColors.subtleSurface();
            }
            if (selected) {
                return rollover
                        ? ThemeColors.blend(ThemeColors.foreground(), ThemeColors.accent(), 0.07f)
                        : ThemeColors.accent();
            }
            return ThemeColors.elevatedSurface();
        }

        private static Color borderFor(boolean enabled, boolean selected, boolean rollover) {
            if (!enabled) {
                return ThemeColors.separator();
            }
            if (!selected) {
                return rollover ? ThemeColors.accent() : uncheckedBorder();
            }
            return null;
        }
    }
}
