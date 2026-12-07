package org.qainsights.jmeter.ai.gui.ds;

import java.awt.Dimension;
import java.awt.Font;
import javax.swing.BorderFactory;
import javax.swing.JTable;
import javax.swing.UIManager;
import javax.swing.table.JTableHeader;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Lightweight styling helper for {@link JTable} instances so tables in
 * Correlation Studio, Workload Designer, and future views share consistent
 * row height, hairline header borders, and theme-aware selection colors.
 */
public final class DsTable {

    private DsTable() {
    }

    public static JTable style(JTable table) {
        if (table == null) {
            return null;
        }
        Font base = UIManager.getFont("Label.font");
        table.setFont(UiTokens.body(base));
        table.setRowHeight(UiTokens.TABLE_ROW_HEIGHT);
        table.setShowGrid(false);
        table.setShowHorizontalLines(true);
        table.setGridColor(ThemeColors.separator());
        table.setIntercellSpacing(new Dimension(UiTokens.SPACE_2, 1));
        table.setFillsViewportHeight(true);
        table.setBackground(ThemeColors.canvas());
        table.setForeground(ThemeColors.foreground());
        table.setSelectionBackground(ThemeColors.selectedBackground());
        table.setSelectionForeground(ThemeColors.foreground());

        JTableHeader header = table.getTableHeader();
        if (header != null) {
            header.setFont(UiTokens.label(base));
            header.setBackground(ThemeColors.surface());
            header.setForeground(ThemeColors.secondaryText());
            header.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeColors.separator()));
            header.setReorderingAllowed(false);
        }
        return table;
    }
}
