package org.qainsights.jmeter.ai.gui;

import static com.formdev.flatlaf.ui.FlatUIUtils.CLOSE_PATH;
import static com.formdev.flatlaf.ui.FlatUIUtils.CURVE_TO;
import static com.formdev.flatlaf.ui.FlatUIUtils.MOVE_TO;
import static com.formdev.flatlaf.ui.FlatUIUtils.QUAD_TO;
import static com.formdev.flatlaf.ui.FlatUIUtils.createPath;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import javax.swing.Icon;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** Two stroke layers on a 20-unit grid. Share the geometry, resolve colors and scale at paint time. */
enum SettingsIcon implements Icon {
    NEW_CHAT(path(17.5, 10, 17.5, 13, QUAD_TO, 17.5, 15, 15.5, 15, 6.5, 15, 2.5, 18, 2.5, 5,
            QUAD_TO, 2.5, 3, 4.5, 3, 10, 3), path(15, 1.5, 15, 7.5, MOVE_TO, 12, 4.5, 18, 4.5)),
    SIDEBAR(rect(1.5, 3, 17, 14), path(7, 3, 7, 17)),
    MODEL(path(2, 10, 10, 14, 18, 10, MOVE_TO, 2, 14, 10, 18, 18, 14),
            path(2, 6, 10, 2, 18, 6, 10, 10, CLOSE_PATH)),
    POP_OUT(path(9, 3, 3, 3, 3, 17, 17, 17, 17, 11),
            path(9, 11, 17.5, 2.5, MOVE_TO, 12, 2.5, 17.5, 2.5, 17.5, 8)),

    PROVIDER(path(2.5, 17.5, 6.5, 13.5, MOVE_TO, 10, 5, 4.5, 10.5, 9.5, 15.5, 15, 10),
            path(9.5, 5.5, 14.5, 10.5, MOVE_TO, 11, 7, 15, 3, MOVE_TO, 13, 9, 17, 5)),
    MARKDOWN(join(rect(1, 3.5, 18, 13), path(4, 12.5, 4, 7.5, 7, 10.5, 10, 7.5, 10, 12.5)),
            path(14.5, 7, 14.5, 13, MOVE_TO, 12.5, 11, 14.5, 13, 16.5, 11)),
    HTML(path(5.5, 5.7, 1.5, 10, 5.5, 14.3, MOVE_TO, 14.5, 5.7, 18.5, 10, 14.5, 14.3),
            path(11.6, 3.3, 8.3, 16.7)),
    CONNECTORS(join(rect(2, 2, 6, 6), rect(2, 12, 6, 6), rect(12, 12, 6, 6)),
            path(15, 2, 15, 8, MOVE_TO, 12, 5, 18, 5)),
    SETTINGS(path(8.3, 1.5, 11.7, 1.5, 12.4, 3.7, 14.2, 4.7, 16.4, 4.2, 18.1, 7.2, 16.5, 9, 16.5, 11,
            18.1, 12.8, 16.4, 15.8, 14.2, 15.3, 12.4, 16.3, 11.7, 18.5, 8.3, 18.5, 7.6, 16.3, 5.8, 15.3,
            3.6, 15.8, 1.9, 12.8, 3.5, 11, 3.5, 9, 1.9, 7.2, 3.6, 4.2, 5.8, 4.7, 7.6, 3.7, CLOSE_PATH),
            circle(10, 10, 3)),
    RUN(circle(10, 10, 8), path(8.2, 6.5, 13.6, 10, 8.2, 13.5, CLOSE_PATH)),
    SERVER(join(rect(2, 3, 16, 6), rect(2, 11, 16, 6), path(12, 6, 15, 6, MOVE_TO, 12, 14, 15, 14)),
            path(5, 6, 6, 6, MOVE_TO, 5, 14, 6, 14)),
    BOOK(path(10, 5, QUAD_TO, 6, 2, 1.5, 3.5, 1.5, 16, QUAD_TO, 6, 14.5, 10, 17.4,
            QUAD_TO, 14, 14.5, 18.5, 16, 18.5, 3.5, QUAD_TO, 14, 2, 10, 5), path(10, 5, 10, 17)),
    KEYBOARD(keyboard(), path(7, 13, 13, 13)),
    NEWS(path(3, 10, 3, 7, QUAD_TO, 9, 7, 15.3, 2.4, 15.3, 14.4, QUAD_TO, 10, 10.5, 3, 10.5,
            CLOSE_PATH, MOVE_TO, 5.3, 11, 6.5, 17, 9.6, 17, 8.4, 11.6), path(18.3, 7, 18.3, 10)),
    QUOTE(path(6.5, 15, 2.5, 18, 2.5, 5, QUAD_TO, 2.5, 2.5, 5, 2.5, 15, 2.5,
            QUAD_TO, 17.5, 2.5, 17.5, 5, 17.5, 12.5, QUAD_TO, 17.5, 15, 15, 15, CLOSE_PATH),
            path(7.8, 7, 7.8, 9, QUAD_TO, 7.8, 10.5, 6.5, 11, MOVE_TO, 12.5, 7, 12.5, 9,
                    QUAD_TO, 12.5, 10.5, 11.2, 11)),
    HEART(path(10, 17, CURVE_TO, 7, 15, 2, 11, 2, 7, CURVE_TO, 2, 3, 7, 1, 10, 5,
            CURVE_TO, 13, 1, 18, 3, 18, 7, CURVE_TO, 18, 11, 13, 15, 10, 17, CLOSE_PATH), null),
    INFO(circle(10, 10, 8), path(10, 6, 10, 6.5, MOVE_TO, 9, 9, 10, 9, 10, 14)),
    TEAM(join(circle(7.3, 6.4, 3.2), path(1.7, 17, QUAD_TO, 1.7, 12, 7.3, 12, QUAD_TO, 13, 12, 13, 17)),
            path(13, 3.6, CURVE_TO, 16.5, 4, 16.5, 9, 13, 9.5, MOVE_TO, 14.6, 12.5, QUAD_TO, 18, 13, 18, 17)),
    UPDATE(path(2, 13, 2, 17, 18, 17, 18, 13), path(10, 2, 10, 13, MOVE_TO, 6, 9, 10, 13, 14, 9)),

    SEARCH(join(circle(8.7, 8.7, 6.3), path(13.5, 13.5, 18, 18)), null),
    CHAT(path(6.5, 15, 2.5, 18, 2.5, 5, QUAD_TO, 2.5, 2.5, 5, 2.5, 15, 2.5, QUAD_TO, 17.5, 2.5, 17.5, 5,
            17.5, 12.5, QUAD_TO, 17.5, 15, 15, 15, CLOSE_PATH), null),
    SCREEN(join(rect(1.5, 2.5, 17, 12), path(10, 14.5, 10, 17.5, MOVE_TO, 6.5, 17.5, 13.5, 17.5)),
            path(5, 6, 9, 6, MOVE_TO, 5, 9, 13, 9)),
    STREAM(path(2, 9, 2, 11, MOVE_TO, 6, 5, 6, 15, MOVE_TO, 14, 6, 14, 14, MOVE_TO, 18, 9, 18, 11),
            path(10, 2, 10, 18)),
    AGENT(join(rect(2, 6, 16, 11), path(10, 6, 10, 2, 8, 2)), path(7, 10, 7, 12, MOVE_TO, 13, 10, 13, 12)),
    RESTORE(path(2, 3.5, 2, 8, 6.5, 8, MOVE_TO, 2.4, 7.5, CURVE_TO, 5, -1, 18, 1, 18, 10,
            CURVE_TO, 18, 19, 5.6, 21, 2.6, 13), path(10, 6, 10, 10, 13, 12)),
    CHIME(path(3, 14, QUAD_TO, 5, 12, 5, 8, QUAD_TO, 5, 3, 10, 3, QUAD_TO, 15, 3, 15, 8,
            QUAD_TO, 15, 12, 17, 14, CLOSE_PATH, MOVE_TO, 10, 1.5, 10, 3), path(8, 17, QUAD_TO, 10, 19, 12, 17)),
    SUGGEST(path(9, 3, 5, 3, QUAD_TO, 2, 3, 2, 6, 2, 18, 6.5, 15, 14, 15, QUAD_TO, 17, 15, 17, 12,
            17, 11, MOVE_TO, 6, 10, 11, 10), path(15, 1, QUAD_TO, 15.5, 4.3, 19, 5, QUAD_TO, 15.5, 5.7, 15, 9,
            QUAD_TO, 14.5, 5.7, 11, 5, QUAD_TO, 14.5, 4.3, 15, 1)),
    MOTION(path(3, 5, 8, 5, MOVE_TO, 1.5, 10, 6, 10, MOVE_TO, 3, 15, 8, 15), circle(13, 10, 5.3)),
    SEND(path(2, 8.5, 18, 2, 11.5, 18, 8.8, 11.2, CLOSE_PATH), path(9, 11, 17.5, 2.5)),
    PRIVACY(path(10, 1.5, QUAD_TO, 13.5, 4, 17, 4, 17, 9, QUAD_TO, 17, 15, 10, 18.5,
            QUAD_TO, 3, 15, 3, 9, 3, 4, QUAD_TO, 6.5, 4, 10, 1.5), path(7, 9.6, 9, 11.6, 13, 7.6)),
    WALLET(path(17, 8, 17, 5.5, 4, 5.5, QUAD_TO, 2, 5.5, 2, 4, QUAD_TO, 2, 2.5, 4, 2.5, 14, 2.5,
            MOVE_TO, 2, 4, 2, 15, QUAD_TO, 2, 17.5, 5, 17.5, 17, 17.5, 17, 14),
            join(rect(11.5, 9, 6.5, 5), path(14, 11.5, 14.3, 11.5))),
    COLLAPSED(path(7, 4, 13, 10, 7, 16), null),
    EXPANDED(path(4, 7, 10, 13, 16, 7), null),
    EXTERNAL(null, path(5, 15, 15, 5, MOVE_TO, 6, 5, 15, 5, 15, 14)),
    EARLIER(path(8, 5, 3, 10, 8, 15, MOVE_TO, 3, 10, 17, 10), null),
    LATER(path(12, 5, 17, 10, 12, 15, MOVE_TO, 3, 10, 17, 10), null),
    TERMINAL(rect(1.5, 2.5, 17, 15), join(path(5, 7, 8.5, 10, 5, 13), path(11, 13, 15, 13))),
    LINK(join(circle(7, 10, 4.5), circle(13, 10, 4.5)), path(8.5, 10, 11.5, 10)),
    BOLT(path(11, 1.5, 4.5, 11, 9, 11, 8, 18.5, 15.5, 8, 10.5, 8, CLOSE_PATH), null),
    RECORD(circle(10, 10, 7.5), circle(10, 10, 3)),
    REMOVE(path(3, 5, 17, 5, MOVE_TO, 7.5, 5, 7.5, 2.5, 12.5, 2.5, 12.5, 5, MOVE_TO, 5, 5, 6, 17,
            14, 17, 15, 5, MOVE_TO, 8.5, 8.5, 8.5, 14, MOVE_TO, 11.5, 8.5, 11.5, 14), null),
    PIN(tilt(path(7, 2.5, 13, 2.5, 12.3, 8, 15, 11.5, 5, 11.5, 7.7, 8, CLOSE_PATH)),
            tilt(path(10, 11.5, 10, 18))),
    RENAME(path(3, 17, 4, 13, 13.5, 3.5, 16.5, 6.5, 7, 16, CLOSE_PATH), path(11.5, 5.5, 14.5, 8.5)),
    FORK(path(4, 3, 10, 3, QUAD_TO, 13, 3, 13, 6, 13, 10, QUAD_TO, 13, 13, 16, 13, MOVE_TO, 10, 3, 10, 17),
            join(circle(4, 3, 2), circle(16, 13, 2), circle(10, 17, 2)));

    private final Shape outline;
    private final Shape detail;

    SettingsIcon(Shape outline, Shape detail) {
        this.outline = outline;
        this.detail = detail;
    }

    private static Shape path(double... points) {
        return createPath(false, points);
    }

    private static Shape tilt(Shape shape) {
        return AffineTransform.getRotateInstance(Math.PI / 4, 10, 10).createTransformedShape(shape);
    }

    private static Shape rect(double x, double y, double width, double height) {
        return new RoundRectangle2D.Double(x, y, width, height, 3.5, 3.5);
    }

    private static Shape circle(double x, double y, double radius) {
        return new Ellipse2D.Double(x - radius, y - radius, 2 * radius, 2 * radius);
    }

    private static Path2D join(Shape... shapes) {
        Path2D result = new Path2D.Double();
        for (Shape shape : shapes) {
            result.append(shape, false);
        }
        return result;
    }

    private static Shape keyboard() {
        Path2D keys = join(rect(1, 4, 18, 12));
        for (int x = 4; x <= 16; x += 3) {
            for (int y = 7; y <= 10; y += 3) {
                keys.moveTo(x, y);
                keys.lineTo(x + 0.1, y);
            }
        }
        return keys;
    }

    @Override public int getIconWidth() {
        return Math.round(UiTokens.COMPOSER_TOOL_ICON * UiTokens.zoom());
    }

    @Override public int getIconHeight() {
        return getIconWidth();
    }

    @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.translate(x, y);
            double scale = getIconWidth() / 20.0;
            g.scale(scale, scale);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            if (outline != null) {
                Color ink = ThemeColors.blend(ThemeColors.foreground(), ThemeColors.canvas(), 0.83f);
                if (component != null && !component.isEnabled()) {
                    ink = ThemeColors.secondaryText();
                } else if (this == REMOVE) {
                    ink = ThemeColors.error();
                }
                g.setColor(ink);
                g.draw(outline);
            }
            if (detail != null) {
                g.setColor(ThemeColors.accent());
                g.draw(detail);
            }
        } finally {
            g.dispose();
        }
    }
}
