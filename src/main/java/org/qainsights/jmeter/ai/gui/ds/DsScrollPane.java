package org.qainsights.jmeter.ai.gui.ds;

import javax.swing.BorderFactory;
import javax.swing.JScrollPane;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;

/**
 * Lightweight styling helper for {@link JScrollPane} containers to remove
 * etched Swing borders and match the active Feather Wand theme canvas.
 */
public final class DsScrollPane {

    private DsScrollPane() {
    }

    /** Styles a scroll pane with a calm 1px hairline border and smooth scrolling. */
    public static JScrollPane style(JScrollPane scrollPane) {
        return style(scrollPane, true);
    }

    /** Styles a scroll pane with an optional 1px hairline border. */
    public static JScrollPane style(JScrollPane scrollPane, boolean bordered) {
        if (scrollPane == null) {
            return null;
        }
        scrollPane.setBorder(bordered
                ? BorderFactory.createLineBorder(ThemeColors.separator(), 1)
                : BorderFactory.createEmptyBorder());
        scrollPane.setBackground(ThemeColors.canvas());
        if (scrollPane.getViewport() != null) {
            scrollPane.getViewport().setBackground(ThemeColors.canvas());
        }
        if (scrollPane.getVerticalScrollBar() != null) {
            scrollPane.getVerticalScrollBar().setUnitIncrement(16);
        }
        if (scrollPane.getHorizontalScrollBar() != null) {
            scrollPane.getHorizontalScrollBar().setUnitIncrement(16);
        }
        return scrollPane;
    }
}
