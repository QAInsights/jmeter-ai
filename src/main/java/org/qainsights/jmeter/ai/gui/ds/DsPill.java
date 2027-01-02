package org.qainsights.jmeter.ai.gui.ds;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import javax.accessibility.AccessibleRole;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import org.qainsights.jmeter.ai.gui.ActionIcons;
import org.qainsights.jmeter.ai.gui.theme.TextRendering;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Unified pill/chip/status badge component for Feather Wand.
 * <p>
 * Supports semantic tones ({@link Tone}), optional vector status dot (never
 * emoji), monospace rendering for keycaps/metrics, and optional click/keyboard
 * activation for follow-up chips and interactive tags.
 */
public class DsPill extends JLabel {

    public enum Tone {
        NEUTRAL,
        ACCENT,
        SUCCESS,
        WARNING,
        ERROR
    }

    private Tone tone;
    private boolean statusDot;
    private boolean monoFont;
    private Runnable onClick;
    private boolean hovered;
    private boolean pressed;
    private boolean keyboardFocus;

    public DsPill(String text) {
        this(text, Tone.NEUTRAL);
    }

    public DsPill(String text, Tone tone) {
        super(text, SwingConstants.CENTER);
        this.tone = tone == null ? Tone.NEUTRAL : tone;
        setOpaque(false);
        setIconTextGap(UiTokens.SPACE_1 + 2);
        configure();
    }

    public DsPill withStatusDot(boolean enabled) {
        this.statusDot = enabled;
        configure();
        return this;
    }

    public DsPill monoFont() {
        this.monoFont = true;
        configure();
        return this;
    }

    public DsPill setTone(Tone tone) {
        this.tone = tone == null ? Tone.NEUTRAL : tone;
        configure();
        repaint();
        return this;
    }

    public Tone tone() {
        return tone;
    }

    public DsPill onClick(Runnable action) {
        this.onClick = action;
        boolean clickable = action != null;
        setFocusable(clickable);
        setCursor(clickable
                ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                : Cursor.getDefaultCursor());
        if (clickable) {
            installInteraction();
        }
        return this;
    }

    public boolean isClickable() {
        return onClick != null;
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (tone != null) {
            configure();
        }
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension preferred = super.getPreferredSize();
        int width = preferred.width;
        if (paintsOwnText() && !isPreferredSizeSet()) {
            java.awt.Insets insets = getInsets();
            width = insets.left + insets.right + TextRendering.width(getText(), getFont());
        }
        return new Dimension(width, Math.max(UiTokens.PILL_HEIGHT, preferred.height));
    }

    // Swing's label UI reports minimum and maximum from its own text width, which layouts such as
    // BoxLayout then use to squeeze the pill below the width its tracked label needs.
    @Override
    public Dimension getMinimumSize() {
        Dimension minimum = super.getMinimumSize();
        if (paintsOwnText() && !isMinimumSizeSet()) {
            return new Dimension(Math.max(minimum.width, getPreferredSize().width), minimum.height);
        }
        return minimum;
    }

    @Override
    public Dimension getMaximumSize() {
        Dimension maximum = super.getMaximumSize();
        if (paintsOwnText() && !isMaximumSizeSet()) {
            return new Dimension(Math.max(maximum.width, getPreferredSize().width), maximum.height);
        }
        return maximum;
    }

    /**
     * Plain-text pills draw their label through {@link TextRendering}, with its letter spacing and
     * fractional metrics. Swing would place the tracked glyphs on whole pixels and open one gap more
     * than the others. Pills with an icon, monospaced, disabled or not centered pills stay with Swing.
     */
    private boolean paintsOwnText() {
        String text = getText();
        return !monoFont && getIcon() == null && isEnabled() && text != null && !text.isEmpty()
                && getHorizontalAlignment() == CENTER && getVerticalAlignment() == CENTER
                && getFont() != null && !javax.swing.plaf.basic.BasicHTML.isHTMLString(text);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g2 = (Graphics2D) graphics.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            float width = Math.max(0f, getWidth() - 1f);
            float height = Math.max(0f, getHeight() - 1f);
            if (width > 0f && height > 0f) {
                float arc = height;
                g2.setColor(fillColor());
                g2.fill(new RoundRectangle2D.Float(0.5f, 0.5f, width, height, arc, arc));
                Color border = borderColor();
                if (border != null) {
                    g2.setColor(border);
                    g2.setStroke(new BasicStroke(1f));
                    g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, width, height, arc, arc));
                }
                if (isFocusOwner() && keyboardFocus && width > 1f && height > 1f) {
                    g2.setColor(ThemeColors.focusRing());
                    g2.setStroke(new BasicStroke(1.6f));
                    g2.draw(new RoundRectangle2D.Float(1f, 1f, width - 1f, height - 1f, arc, arc));
                }
            }
        } finally {
            g2.dispose();
        }
        if (!paintsOwnText()) {
            super.paintComponent(graphics);
            return;
        }
        TextRendering.Line line = TextRendering.line(getText(), getFont(), getForeground());
        java.awt.Insets insets = getInsets();
        java.awt.FontMetrics metrics = getFontMetrics(getFont());
        int innerHeight = getHeight() - insets.top - insets.bottom;
        float x = insets.left + (getWidth() - insets.left - insets.right - line.advance()) / 2f;
        float baseline = insets.top + (innerHeight - metrics.getHeight()) / 2f + metrics.getAscent();
        line.draw((Graphics2D) graphics, x, baseline);
    }

    private void configure() {
        setBorder(BorderFactory.createEmptyBorder(2, UiTokens.SPACE_2 + 2, 2, UiTokens.SPACE_2 + 2));
        Font base = UIManager.getFont("Label.font");
        setFont(monoFont ? UiTokens.mono(base, -1f) : UiTokens.caption(base));
        setForeground(foregroundColor());
        if (statusDot) {
            Icon dot = ActionIcons.statusDot(6, this::dotColor);
            setIcon(dot);
        } else {
            setIcon(null);
        }
    }

    private boolean interactionInstalled;

    private void installInteraction() {
        if (interactionInstalled) {
            return;
        }
        interactionInstalled = true;
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                hovered = true;
                repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hovered = false;
                setPressed(false);
            }

            @Override
            public void mousePressed(MouseEvent e) {
                if (javax.swing.SwingUtilities.isLeftMouseButton(e) && isEnabled() && onClick != null) {
                    setPressed(true);
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                boolean shouldTrigger = javax.swing.SwingUtilities.isLeftMouseButton(e)
                        && pressed && hovered && isEnabled() && onClick != null;
                setPressed(false);
                if (shouldTrigger) {
                    onClick.run();
                }
            }
        });
        addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                keyboardFocus = e.getCause() == FocusEvent.Cause.TRAVERSAL
                        || e.getCause() == FocusEvent.Cause.TRAVERSAL_FORWARD
                        || e.getCause() == FocusEvent.Cause.TRAVERSAL_BACKWARD;
                repaint();
            }

            @Override
            public void focusLost(FocusEvent e) {
                keyboardFocus = false;
                repaint();
            }
        });
        AbstractAction activate = new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (isEnabled() && onClick != null) {
                    onClick.run();
                }
            }
        };
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "dsPillActivate");
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "dsPillActivate");
        getActionMap().put("dsPillActivate", activate);
    }

    private void setPressed(boolean pressed) {
        this.pressed = pressed;
        setForeground(foregroundColor());
        repaint();
    }

    private Color fillColor() {
        Color base = switch (tone) {
            case NEUTRAL -> ThemeColors.pillBackground();
            case ACCENT -> ThemeColors.accentSoft();
            case SUCCESS -> ThemeColors.successSoft();
            case WARNING -> ThemeColors.warningSoft();
            case ERROR -> ThemeColors.errorSoft();
        };
        if (onClick == null || !isEnabled()) {
            return base;
        }
        if (pressed) {
            return ThemeColors.blend(ThemeColors.foreground(), base, 0.12f);
        }
        if (hovered) {
            return tone == Tone.ACCENT ? ThemeColors.accentHover() : ThemeColors.hoverBackground();
        }
        return base;
    }

    private Color borderColor() {
        if (tone == Tone.NEUTRAL) {
            return hovered && onClick != null ? ThemeColors.border() : ThemeColors.separator();
        }
        return null;
    }

    private Color foregroundColor() {
        if (!isEnabled()) {
            return ThemeColors.secondaryText();
        }
        Color color = switch (tone) {
            case NEUTRAL -> ThemeColors.foreground();
            case ACCENT -> ThemeColors.accentText(ThemeColors.accentHover());
            case SUCCESS -> ThemeColors.readable(ThemeColors.success(), ThemeColors.successSoft());
            case WARNING -> ThemeColors.readable(ThemeColors.warning(), ThemeColors.warningSoft());
            case ERROR -> ThemeColors.readable(ThemeColors.error(), ThemeColors.errorSoft());
        };
        return pressed ? ThemeColors.readable(color, fillColor()) : color;
    }

    private Color dotColor() {
        return switch (tone) {
            case NEUTRAL -> ThemeColors.secondaryText();
            case ACCENT -> ThemeColors.accent();
            case SUCCESS -> ThemeColors.success();
            case WARNING -> ThemeColors.warning();
            case ERROR -> ThemeColors.error();
        };
    }

    @Override
    public javax.accessibility.AccessibleContext getAccessibleContext() {
        if (accessibleContext == null) {
            accessibleContext = new AccessibleDsPill();
        }
        return accessibleContext;
    }

    private final class AccessibleDsPill extends AccessibleJLabel
            implements javax.accessibility.AccessibleAction {

        @Override
        public AccessibleRole getAccessibleRole() {
            return onClick != null ? AccessibleRole.PUSH_BUTTON : AccessibleRole.LABEL;
        }

        @Override
        public javax.accessibility.AccessibleAction getAccessibleAction() {
            return onClick != null ? this : null;
        }

        @Override
        public int getAccessibleActionCount() {
            return onClick != null ? 1 : 0;
        }

        @Override
        public String getAccessibleActionDescription(int i) {
            return (onClick != null && i == 0) ? "Activate" : null;
        }

        @Override
        public boolean doAccessibleAction(int i) {
            if (onClick != null && i == 0 && isEnabled()) {
                onClick.run();
                return true;
            }
            return false;
        }
    }
}
