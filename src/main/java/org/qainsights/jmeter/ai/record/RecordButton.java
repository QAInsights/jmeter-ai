package org.qainsights.jmeter.ai.record;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import javax.swing.BorderFactory;
import javax.swing.JToggleButton;
import javax.swing.UIManager;
import javax.swing.plaf.basic.BasicToggleButtonUI;
import org.qainsights.jmeter.ai.gui.ActionIcons;
import org.qainsights.jmeter.ai.gui.ZoomIcon;
import org.qainsights.jmeter.ai.gui.theme.HeaderButtonSizing;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** The same compact Record pill opens setup in both discovery and recording modes. */
final class RecordButton extends JToggleButton {
    RecordButton() {
        super("Record", new ZoomIcon(ActionIcons.recordIcon()));
        setIconTextGap(UiTokens.BUTTON_COMPACT_HORIZONTAL_INSET);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        HeaderButtonSizing.apply(this);
    }

    @Override public void updateUI() {
        // Keep Swing's toggle model and keyboard bindings while owning the entire pill surface.
        setUI(new BasicToggleButtonUI());
        setOpaque(false);
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setRolloverEnabled(true);
        setBorder(BorderFactory.createEmptyBorder(0, UiTokens.SPACE_3, 0, UiTokens.SPACE_3));
        setFont(UiTokens.body(UIManager.getFont("ToggleButton.font")));
        setForeground(ThemeColors.foreground());
    }

    @Override protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            boolean active = isSelected() || getModel().isPressed();
            boolean hover = getModel().isRollover();
            Color background = active ? ThemeColors.accentHover()
                    : hover ? ThemeColors.accentSoft() : ThemeColors.elevatedSurface();
            Color border = active || hover ? ThemeColors.accent()
                    : ThemeColors.blend(ThemeColors.accent(), background, 0.58f);
            int height = getHeight();
            var pill = new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1, height - 1, height, height);
            g.setColor(background);
            g.fill(pill);
            g.setColor(border);
            g.draw(pill);
            if (hasFocus()) {
                g.setColor(ThemeColors.focusRing());
                g.draw(new RoundRectangle2D.Float(2.5f, 2.5f, getWidth() - 5, height - 5, height, height));
            }
        } finally {
            g.dispose();
        }
        super.paintComponent(graphics);
    }
}
