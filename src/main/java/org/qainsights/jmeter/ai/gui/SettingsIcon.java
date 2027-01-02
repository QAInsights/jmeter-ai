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
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.UIManager;
import org.qainsights.jmeter.ai.gui.ds.DsPopup;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * The Feather Wand icon set: one 20-unit grid, one rounded 1.6-unit stroke, theme-colored structure and
 * one accent-colored focal detail. Colors and scale resolve at paint time, so a theme, accent or zoom
 * change needs no reload. A tool keeps the same icon in menus, toolbars, the header, Settings and Super Key.
 */
public enum SettingsIcon implements Icon {
    /** Feather Wand itself, where its full-color logo would fight the surrounding icons. */
    FEATHER(path(5.6, 14.4, CURVE_TO, 3.2, 8.6, 8.5, 2.6, 17.5, 2.5, CURVE_TO, 17.5, 5.5, 16.8, 8, 15.6, 10,
            MOVE_TO, 13.6, 12.6, CURVE_TO, 11.4, 14.8, 8.4, 15.5, 5.6, 14.4),
            path(2, 18, 12.5, 7.5, MOVE_TO, 9.8, 10.2, 15.5, 10.2)),
    AGENT_VIEW(join(rect(1.5, 2.5, 17, 12), path(7, 17.7, 13, 17.7)),
            path(7.4, 7.2, 7.4, 9.8, MOVE_TO, 12.6, 7.2, 12.6, 9.8)),
    SUPER_KEY(rect(2, 2, 16, 16), path(7.6, 6, 7.6, 14, MOVE_TO, 12.6, 6, 7.6, 11, MOVE_TO, 9.5, 9.3, 12.8, 14)),
    /** Ramp-up, hold and ramp-down over time. */
    WORKLOAD(path(2.5, 2.5, 2.5, 15, QUAD_TO, 2.5, 17.5, 5, 17.5, 17.5, 17.5),
            path(5.8, 13.8, 9, 6, 13.8, 6, 17, 13.8)),
    /** A value in one response linked to the request that reuses it. */
    CORRELATION(path(11.7, 8.3, CURVE_TO, 10.1, 6.7, 7.7, 6.7, 6.1, 8.3, 3.4, 11,
            CURVE_TO, 1.8, 12.6, 1.8, 15, 3.4, 16.6, CURVE_TO, 5, 18.2, 7.4, 18.2, 9, 16.6, 10.2, 15.4),
            path(8.3, 11.7, CURVE_TO, 9.9, 13.3, 12.3, 13.3, 13.9, 11.7, 16.6, 9,
                    CURVE_TO, 18.2, 7.4, 18.2, 5, 16.6, 3.4, CURVE_TO, 15, 1.8, 12.6, 1.8, 11, 3.4, 9.8, 4.6)),
    PARAMETERIZE(path(6, 3, QUAD_TO, 3.5, 3, 3.5, 5.5, 3.5, 8, QUAD_TO, 3.5, 10, 1.8, 10,
            QUAD_TO, 3.5, 10, 3.5, 12, 3.5, 14.5, QUAD_TO, 3.5, 17, 6, 17, MOVE_TO, 14, 3,
            QUAD_TO, 16.5, 3, 16.5, 5.5, 16.5, 8, QUAD_TO, 16.5, 10, 18.2, 10,
            QUAD_TO, 16.5, 10, 16.5, 12, 16.5, 14.5, QUAD_TO, 16.5, 17, 14, 17),
            path(7.8, 7.6, 12.2, 12.4, MOVE_TO, 12.2, 7.6, 7.8, 12.4)),
    /** A fault injected into a running service. */
    CHAOS(path(8, 2.6, QUAD_TO, 10, 1.4, 12, 2.6, 15.7, 4.7, QUAD_TO, 17.6, 5.8, 17.6, 8, 17.6, 12,
            QUAD_TO, 17.6, 14.2, 15.7, 15.3, 12, 17.4, QUAD_TO, 10, 18.6, 8, 17.4, 4.3, 15.3,
            QUAD_TO, 2.4, 14.2, 2.4, 12, 2.4, 8, QUAD_TO, 2.4, 5.8, 4.3, 4.7, CLOSE_PATH),
            path(11, 5.5, 7.5, 10.5, 12.5, 10.5, 9, 14.8)),
    ENHANCED_UI(path(10.5, 2.5, 5, 2.5, QUAD_TO, 2, 2.5, 2, 5.5, 2, 14.5, QUAD_TO, 2, 17.5, 5, 17.5, 14.5, 17.5,
            QUAD_TO, 17.5, 17.5, 17.5, 14.5, 17.5, 10, MOVE_TO, 7.5, 2.5, 7.5, 17.5), null,
            spark(15.2, 4.8, 3.9)),
    APPEARANCE(path(10, 1.8, CURVE_TO, 5.2, 1.8, 1.7, 5.4, 1.7, 10, CURVE_TO, 1.7, 14.6, 5.4, 18.2, 9.6, 18.2,
            CURVE_TO, 11.2, 18.2, 11.8, 17, 11.4, 15.8, CURVE_TO, 10.9, 14.2, 11.9, 13.2, 13.3, 13.2, 15.2, 13.2,
            CURVE_TO, 17.3, 13.2, 18.3, 11.9, 18.3, 9.6, CURVE_TO, 18.3, 5.2, 14.7, 1.8, 10, 1.8, CLOSE_PATH), null,
            join(circle(5.5, 10, 1.15), circle(7.5, 6.1, 1.15), circle(12, 5.4, 1.15), circle(14.9, 8.7, 1.15))),
    LIGHT_MODE(circle(10, 10, 3.8), path(10, 1.5, 10, 2.8, MOVE_TO, 10, 17.2, 10, 18.5, MOVE_TO, 1.5, 10, 2.8, 10,
            MOVE_TO, 17.2, 10, 18.5, 10, MOVE_TO, 4, 4, 4.9, 4.9, MOVE_TO, 15.1, 15.1, 16, 16,
            MOVE_TO, 16, 4, 15.1, 4.9, MOVE_TO, 4.9, 15.1, 4, 16)),
    DARK_MODE(path(17.6, 11.8, CURVE_TO, 16.5, 15.6, 13.5, 18, 9.9, 18, CURVE_TO, 5.4, 18, 2, 14.6, 2, 10.1,
            CURVE_TO, 2, 6.5, 4.4, 3.5, 8.2, 2.4, CURVE_TO, 7.3, 8.2, 11.8, 12.7, 17.6, 11.8, CLOSE_PATH), null,
            spark(14.4, 5, 2.9)),
    FIRST_RUN(path(5, 2, 5, 18), path(5, 3.6, CURVE_TO, 8.5, 1.8, 12, 5.6, 16.8, 3.8, 16.8, 11,
            CURVE_TO, 12, 12.8, 8.5, 9, 5, 10.8)),
    HEADER_BAR(join(rect(1.5, 2.5, 17, 15), path(1.5, 8, 18.5, 8)), null,
            join(circle(8.6, 5.3, 1), circle(12, 5.3, 1), circle(15.4, 5.3, 1))),
    STATS(path(4.2, 16.2, CURVE_TO, 0, 12, 1.2, 3.5, 10, 3.5, CURVE_TO, 18.8, 3.5, 20, 12, 15.8, 16.2),
            path(10, 12, 13.5, 7.5), circle(10, 12, 1.5)),
    PEEK_PLAN(join(rect(1.8, 2, 6.5, 5, 2.6),
            path(5, 7, 5, 13, QUAD_TO, 5, 15.5, 7.5, 15.5, 10.5, 15.5, MOVE_TO, 5, 9.8, 10.5, 9.8)),
            join(rect(10.5, 7.5, 7.7, 4.6, 2.4), rect(10.5, 13.3, 7.7, 4.6, 2.4))),
    DOCK(path(9, 3, 5, 3, QUAD_TO, 3, 3, 3, 5, 3, 15, QUAD_TO, 3, 17, 5, 17, 15, 17, QUAD_TO, 17, 17, 17, 15, 17, 11),
            path(17.5, 2.5, 10.5, 9.5, MOVE_TO, 10.5, 4.2, 10.5, 9.5, 15.8, 9.5)),
    HELP(circle(10, 10, 8), path(7.7, 7.8, CURVE_TO, 7.9, 5, 12.3, 5.2, 12.3, 7.9,
            CURVE_TO, 12.3, 9.7, 10, 9.8, 10, 11.6), circle(10, 14.2, 1)),
    NEW_CHAT(path(17.5, 10, 17.5, 13, QUAD_TO, 17.5, 15, 15.5, 15, 6.5, 15, 2.5, 18, 2.5, 5,
            QUAD_TO, 2.5, 3, 4.5, 3, 10, 3), path(15, 1.5, 15, 7.5, MOVE_TO, 12, 4.5, 18, 4.5)),
    SIDEBAR(rect(1.5, 3, 17, 14), path(7, 3, 7, 17)),
    MODEL(path(2, 10, 10, 14, 18, 10, MOVE_TO, 2, 14, 10, 18, 18, 14),
            path(2, 6, 10, 2, 18, 6, 10, 10, CLOSE_PATH)),
    POP_OUT(path(9, 3, 5, 3, QUAD_TO, 3, 3, 3, 5, 3, 15, QUAD_TO, 3, 17, 5, 17, 15, 17, QUAD_TO, 17, 17, 17, 15, 17, 11),
            path(10.5, 9.5, 17.5, 2.5, MOVE_TO, 12.2, 2.5, 17.5, 2.5, 17.5, 7.8)),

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
    SERVER(join(rect(2, 2, 16, 5.5), rect(2, 8.5, 16, 5.5)),
            path(10, 14, 10, 17.8, MOVE_TO, 4, 17.8, 16, 17.8), join(circle(5.3, 4.75, 1), circle(5.3, 11.25, 1))),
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
    RECORD(circle(10, 10, 8), null, circle(10, 10, 3.6)),
    REMOVE(path(3, 5, 17, 5, MOVE_TO, 7.5, 5, 7.5, 2.5, 12.5, 2.5, 12.5, 5, MOVE_TO, 5, 5, 6, 17,
            14, 17, 15, 5, MOVE_TO, 8.5, 8.5, 8.5, 14, MOVE_TO, 11.5, 8.5, 11.5, 14), null),
    PIN(tilt(path(7, 2.5, 13, 2.5, 12.3, 8, 15, 11.5, 5, 11.5, 7.7, 8, CLOSE_PATH)),
            tilt(path(10, 11.5, 10, 18))),
    RENAME(path(3, 17, 4, 13, 13.5, 3.5, 16.5, 6.5, 7, 16, CLOSE_PATH), path(11.5, 5.5, 14.5, 8.5)),
    FORK(path(4, 3, 10, 3, QUAD_TO, 13, 3, 13, 6, 13, 10, QUAD_TO, 13, 13, 16, 13, MOVE_TO, 10, 3, 10, 17),
            join(circle(4, 3, 2), circle(16, 13, 2), circle(10, 17, 2)));

    private static final float STROKE = 1.6f;
    /** Graphics need 3:1 against their background (WCAG 1.4.11), less than the 4.5:1 text needs. */
    private static final double MIN_CONTRAST = 3;

    private final Shape outline;
    private final Shape detail;
    /** Filled in the detail color, for dots and sparks too small to read as outlines. */
    private final Shape solid;

    SettingsIcon(Shape outline, Shape detail) {
        this(outline, detail, null);
    }

    SettingsIcon(Shape outline, Shape detail, Shape solid) {
        this.outline = outline;
        this.detail = detail;
        this.solid = solid;
    }

    private static Shape path(double... points) {
        return createPath(false, points);
    }

    private static Shape tilt(Shape shape) {
        return AffineTransform.getRotateInstance(Math.PI / 4, 10, 10).createTransformedShape(shape);
    }

    private static Shape rect(double x, double y, double width, double height) {
        return rect(x, y, width, height, 3.5);
    }

    private static Shape rect(double x, double y, double width, double height, double arc) {
        return new RoundRectangle2D.Double(x, y, width, height, arc, arc);
    }

    /** A four-point spark with concave sides. */
    private static Shape spark(double x, double y, double radius) {
        double waist = radius * 0.16;
        return path(x, y - radius, QUAD_TO, x + waist, y - waist, x + radius, y,
                QUAD_TO, x + waist, y + waist, x, y + radius, QUAD_TO, x - waist, y + waist, x - radius, y,
                QUAD_TO, x - waist, y - waist, x, y - radius, CLOSE_PATH);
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
        paint(component, graphics, x, y, getIconWidth(), false);
    }

    /** This icon at a fixed pixel size, for rows and toolbars that do their own zooming. */
    public Icon at(int size) {
        return new Sized(this, Math.max(1, size), false, false);
    }

    /** The 16 px size for menu rows and the panel header. It grows with zoom, like the text beside it. */
    public Icon small() {
        return new Sized(this, UiTokens.SPACE_4, false, true);
    }

    /** The on state, for a toggle that is not a selected button: an accent icon over a soft accent fill. */
    public Icon on(int size) {
        return new Sized(this, Math.max(1, size), true, false);
    }

    /** Equal icons compare equal, so a refresh that changes nothing does not repaint its button. */
    public record Sized(SettingsIcon icon, int size, boolean on, boolean zoomed) implements Icon {
        @Override public int getIconWidth() {
            return zoomed ? Math.round(size * UiTokens.zoom()) : size;
        }

        @Override public int getIconHeight() {
            return getIconWidth();
        }

        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            icon.paint(component, graphics, x, y, getIconWidth(), on);
        }
    }

    private void paint(Component component, Graphics graphics, int x, int y, int size, boolean on) {
        boolean active = on || (component instanceof AbstractButton button
                && !(component instanceof JMenuItem) && button.isSelected());
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.translate(x, y);
            double scale = size / 20.0;
            g.scale(scale, scale);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setStroke(new BasicStroke(STROKE, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            Inks inks = inks(component, active);
            if (active && outline != null) {
                g.setColor(ThemeColors.accentSoft());
                g.fill(outline);
            }
            if (outline != null) {
                g.setColor(inks.structure());
                g.draw(outline);
            }
            g.setColor(inks.detail());
            if (detail != null) {
                g.draw(detail);
            }
            if (solid != null) {
                g.fill(solid);
            }
        } finally {
            g.dispose();
        }
    }

    private record Inks(Color structure, Color detail) {
    }

    private Inks inks(Component component, boolean on) {
        if (component != null && !component.isEnabled()) {
            Color muted = ThemeColors.blend(ThemeColors.secondaryText(), ThemeColors.surface(), 0.6f);
            return new Inks(muted, muted);
        }
        if (component instanceof JMenuItem item && isHighlighted(item)) {
            return highlighted(item);
        }
        Color background = ThemeColors.canvas();
        Color detail = visible(ThemeColors.accent(), background);
        if (this == REMOVE) {
            return new Inks(ThemeColors.error(), ThemeColors.error());
        }
        if (this == RECORD && on) {
            detail = visible(ThemeColors.error(), background);
        }
        if (on) {
            return new Inks(detail, detail);
        }
        boolean lifted = component instanceof AbstractButton button && button.getModel().isRollover();
        Color structure = lifted ? ThemeColors.foreground()
                : ThemeColors.blend(ThemeColors.foreground(), background, 0.85f);
        return new Inks(structure, detail);
    }

    private static boolean isHighlighted(JMenuItem item) {
        return item.getModel().isArmed() || (item instanceof JMenu && item.getModel().isSelected());
    }

    /** JMeter's own menus highlight with a solid color, where an accent detail could disappear. */
    private Inks highlighted(JMenuItem item) {
        Color background = DsPopup.highlightOf(item);
        Color structure = ThemeColors.foreground();
        if (background == null) {
            background = firstColor("MenuItem.selectionBackground", ThemeColors.hoverBackground());
            structure = firstColor("MenuItem.selectionForeground", structure);
        }
        structure = visible(structure, background);
        Color preferred = this == REMOVE ? ThemeColors.error() : ThemeColors.accent();
        return new Inks(structure,
                ThemeColors.contrastRatio(preferred, background) >= MIN_CONTRAST ? preferred : structure);
    }

    private static Color firstColor(String key, Color fallback) {
        Color color = UIManager.getColor(key);
        return color == null ? fallback : color;
    }

    private static Color visible(Color preferred, Color background) {
        return ThemeColors.contrastRatio(preferred, background) >= MIN_CONTRAST
                ? preferred : ThemeColors.readable(preferred, background);
    }
}
