package org.qainsights.jmeter.ai.gui.ds;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.geom.RoundRectangle2D;
import javax.swing.BorderFactory;
import javax.swing.ButtonModel;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.UIManager;
import org.qainsights.jmeter.ai.gui.theme.TextRendering;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Shared design-system button for all Feather Wand surfaces.
 * <p>
 * Supports five visual kinds ({@link Kind#GHOST}, {@link Kind#OUTLINED},
 * {@link Kind#TONAL}, {@link Kind#PRIMARY}, {@link Kind#DANGER}), HiDPI-safe
 * rounded strokes, keyboard-only focus rings, and dynamic theme refreshes via
 * {@link #updateUI()}.
 */
public class DsButton extends JButton {

    public enum Kind {
        GHOST,
        OUTLINED,
        TONAL,
        PRIMARY,
        DANGER
    }

    private Kind kind;
    private boolean compact;
    private boolean bodyFont;
    private boolean iconOnly;
    private boolean round;
    private int iconButtonSize = UiTokens.ICON_BUTTON_SIZE;
    private boolean keyboardFocus;

    public DsButton(String text) {
        this(text, Kind.GHOST);
    }

    public DsButton(String text, Kind kind) {
        super(text);
        this.kind = kind == null ? Kind.GHOST : kind;
        configure();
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

    public DsButton(Icon icon, String accessibleName) {
        this("", Kind.GHOST);
        setIcon(icon);
        if (accessibleName != null && !accessibleName.isBlank()) {
            setToolTipText(accessibleName);
            getAccessibleContext().setAccessibleName(accessibleName);
        }
        iconOnly();
    }

    public DsButton compact() {
        compact = true;
        configure();
        return this;
    }

    public DsButton bodyFont() {
        bodyFont = true;
        configure();
        return this;
    }

    /** Use a circular background and focus ring for a square icon button. */
    public void round() {
        round = true;
        repaint();
    }

    public DsButton iconOnly() {
        return iconOnly(UiTokens.ICON_BUTTON_SIZE);
    }

    public DsButton iconOnly(int size) {
        iconOnly = true;
        iconButtonSize = size;
        configure();
        Dimension dimension = new Dimension(size, size);
        setPreferredSize(dimension);
        setMinimumSize(dimension);
        setMaximumSize(dimension);
        return this;
    }

    public Kind kind() {
        return kind;
    }

    public DsButton setKind(Kind kind) {
        Kind next = kind == null ? Kind.GHOST : kind;
        if (this.kind != next) {
            this.kind = next;
            configure();
            repaint();
        }
        return this;
    }

    public boolean isCompact() {
        return compact;
    }

    public boolean keyboardFocus() {
        return keyboardFocus;
    }

    @Override
    public boolean isDefaultButton() {
        return false;
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (kind != null) {
            configure();
        }
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension preferred = super.getPreferredSize();
        if (iconOnly) {
            return new Dimension(iconButtonSize, iconButtonSize);
        }
        int minHeight = compact ? UiTokens.COMPACT_CONTROL_HEIGHT : UiTokens.CONTROL_HEIGHT;
        return new Dimension(preferred.width, Math.max(minHeight, preferred.height));
    }

    @Override
    public Dimension getMinimumSize() {
        Dimension preferred = getPreferredSize();
        return new Dimension(preferred.width, preferred.height);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g2 = (Graphics2D) graphics.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            ButtonModel model = getModel();
            Color fill = fillFor(model);
            float inset = 0.5f;
            float width = Math.max(0f, getWidth() - 1f);
            float height = Math.max(0f, getHeight() - 1f);
            float arc = round ? Math.min(width, height) : UiTokens.RADIUS_SMALL;
            if (fill != null && width > 0f && height > 0f) {
                g2.setColor(fill);
                g2.fill(new RoundRectangle2D.Float(inset, inset, width, height, arc, arc));
            }
            Color strokeColor = borderFor(model);
            if (strokeColor != null && width > 0f && height > 0f) {
                g2.setColor(strokeColor);
                g2.setStroke(new BasicStroke(1f));
                g2.draw(new RoundRectangle2D.Float(inset, inset, width, height, arc, arc));
            }
            if (isFocusOwner() && keyboardFocus && width > 1f && height > 1f) {
                g2.setColor(ThemeColors.focusRing());
                g2.setStroke(new BasicStroke(1.6f));
                g2.draw(new RoundRectangle2D.Float(1f, 1f, width - 1f, height - 1f, arc, arc));
            }
        } finally {
            g2.dispose();
        }
        TextRendering.matchTextHints(this, graphics);
        super.paintComponent(graphics);
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (kind != null) {
            setForeground(foregroundFor());
        }
    }

    private void configure() {
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setOpaque(false);
        setRolloverEnabled(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        int horizontalInset = iconOnly
                ? 0
                : compact ? UiTokens.BUTTON_COMPACT_HORIZONTAL_INSET
                          : UiTokens.BUTTON_STANDARD_HORIZONTAL_INSET;
        int verticalInset = iconOnly ? 0 : UiTokens.BUTTON_STANDARD_VERTICAL_INSET;
        setMargin(new Insets(0, 0, 0, 0));
        setBorder(BorderFactory.createEmptyBorder(
                verticalInset, horizontalInset, verticalInset, horizontalInset));
        Font base = UIManager.getFont("Button.font");
        Font resolved = base != null ? base : getFont();
        setFont(bodyFont
                ? UiTokens.body(resolved)
                : compact ? UiTokens.compactButton(resolved) : UiTokens.button(resolved));
        setForeground(foregroundFor());
    }

    private static boolean isKeyboardCause(FocusEvent.Cause cause) {
        return cause == FocusEvent.Cause.TRAVERSAL
                || cause == FocusEvent.Cause.TRAVERSAL_UP
                || cause == FocusEvent.Cause.TRAVERSAL_DOWN
                || cause == FocusEvent.Cause.TRAVERSAL_FORWARD
                || cause == FocusEvent.Cause.TRAVERSAL_BACKWARD;
    }

    private Color borderFor(ButtonModel model) {
        if (!isEnabled()) {
            return null;
        }
        if (kind == Kind.OUTLINED) {
            return ThemeColors.separator();
        }
        if (kind == Kind.TONAL) {
            return ThemeColors.blend(ThemeColors.accent(), ThemeColors.separator(), 0.22f);
        }
        if (kind == Kind.DANGER && (model.isRollover() || model.isPressed())) {
            return ThemeColors.danger();
        }
        return null;
    }

    private Color fillFor(ButtonModel model) {
        Color fill = null;
        if (kind == Kind.PRIMARY) {
            fill = ThemeColors.accent();
        } else if (kind == Kind.TONAL) {
            fill = ThemeColors.accentSoft();
        } else if (kind == Kind.OUTLINED) {
            fill = ThemeColors.elevatedSurface();
        } else if (kind == Kind.DANGER) {
            fill = ThemeColors.errorSoft();
        } else if (model.isRollover() || model.isPressed()) {
            fill = ThemeColors.hoverBackground();
        }
        if (fill == null) {
            return null;
        }
        if (!isEnabled()) {
            if (round) {
                return ThemeColors.blend(ThemeColors.secondaryText(), ThemeColors.elevatedSurface(), 0.12f);
            }
            return kind == Kind.PRIMARY ? ThemeColors.elevatedSurface() : disabledBackground(fill);
        }
        if (model.isPressed()) {
            return pressed(fill);
        }
        if (model.isRollover()) {
            if (kind == Kind.PRIMARY) {
                return ThemeColors.blend(ThemeColors.foreground(), fill, 0.07f);
            }
            if (kind == Kind.TONAL) {
                return ThemeColors.accentHover();
            }
            if (kind == Kind.DANGER) {
                return ThemeColors.dangerHover();
            }
            return ThemeColors.hoverBackground();
        }
        return fill;
    }

    private Color foregroundFor() {
        if (!isEnabled()) {
            if (kind == Kind.PRIMARY) {
                return ThemeColors.secondaryText(ThemeColors.elevatedSurface());
            }
            return ThemeColors.secondaryText();
        }
        if (kind == Kind.PRIMARY) {
            return ThemeColors.onAccent();
        }
        if (kind == Kind.TONAL) {
            return readableInEveryState(ThemeColors.accent(), ThemeColors.accentSoft(), ThemeColors.accentHover());
        }
        if (kind == Kind.DANGER) {
            return readableInEveryState(ThemeColors.danger(), ThemeColors.errorSoft(), ThemeColors.dangerHover());
        }
        return ThemeColors.foreground();
    }

    /** One label color for the button at rest, under the mouse and pressed, so it doesn't flicker. */
    private static Color readableInEveryState(Color preferred, Color fill, Color hover) {
        return ThemeColors.readable(ThemeColors.readable(preferred, hover), pressed(fill));
    }

    private static Color pressed(Color fill) {
        return ThemeColors.blend(ThemeColors.foreground(), fill, 0.10f);
    }

    private Color disabledBackground(Color fill) {
        return ThemeColors.blend(fill, ThemeColors.canvas(), 0.42f);
    }
}
