package org.qainsights.jmeter.ai.gui.desktop;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.function.Consumer;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.apache.jmeter.control.TransactionController;
import org.apache.jmeter.gui.action.ActionNames;
import org.apache.jmeter.gui.action.ActionRouter;
import org.apache.jmeter.gui.action.Clear;
import org.apache.jmeter.gui.action.Close;
import org.apache.jmeter.gui.action.Load;
import org.apache.jmeter.gui.action.Save;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.samplers.Sampler;
import org.qainsights.jmeter.ai.gui.AiMenuItem;
import org.qainsights.jmeter.ai.gui.BrandLogo;
import org.qainsights.jmeter.ai.gui.desktop.LastRunAccumulator.RowKind;
import org.qainsights.jmeter.ai.gui.desktop.LastRunAccumulator.RowView;
import org.qainsights.jmeter.ai.gui.desktop.LastRunAccumulator.RunPoint;
import org.qainsights.jmeter.ai.gui.desktop.LastRunAccumulator.Summary;
import org.qainsights.jmeter.ai.gui.desktop.LastRunAccumulator.TrendPoint;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.ds.DsTable;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.service.session.TestPlanContext;
import org.qainsights.jmeter.ai.smoke.SmokeRunEvents;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot;

/**
 * Enhanced UI footer showing results from the last run or aggregated across runs,
 * with Transaction Controller grouping, latency range bars, p95 sparklines,
 * run-over-run deltas, an overall trend strip, and row-level context actions.
 */
final class LastRunPanel extends JPanel {
    private static final int COL_NAME = 0;
    private static final int COL_SAMPLES = 1;
    private static final int COL_MEDIAN = 2;
    private static final int COL_P95 = 3;
    private static final int COL_P99 = 4;
    private static final int COL_MAX = 5;
    private static final int COL_RANGE = 6;
    private static final int COL_TREND = 7;
    private static final int COL_ERRORS = 8;

    private enum Scope {
        ALL,
        REQUESTS,
        TRANSACTIONS
    }

    private sealed interface TableEntry permits SectionEntry, DataEntry { }

    private record SectionEntry(String title, boolean transaction) implements TableEntry { }

    private record DataEntry(RowView row) implements TableEntry { }

    private final JTree tree;
    private final Consumer<Boolean> onModeChanged;
    private final LastRunAccumulator accumulator;

    private final JPanel headerLeft = new JPanel(new WrapFlowLayout(FlowLayout.LEFT, UiTokens.SPACE_2, UiTokens.SPACE_1));
    private final JPanel headerRight = new JPanel(new WrapFlowLayout(FlowLayout.LEFT, UiTokens.SPACE_1, UiTokens.SPACE_1));
    private final JPanel headerBar = new JPanel(new ResponsiveHeaderLayout(headerLeft, headerRight, UiTokens.SPACE_2, UiTokens.SPACE_1));

    private final DsButton toggleExpand = new DsButton("Last run", DsButton.Kind.GHOST).compact();
    private final DsPill runPill = new DsPill("Run #1", DsPill.Tone.NEUTRAL).monoFont();
    private final JLabel samplesLabel = new JLabel();
    private final DsPill txPill = new DsPill("0 tx", DsPill.Tone.WARNING).monoFont();
    private final JLabel p95Label = new JLabel();
    private final DsPill errorPill = new DsPill("0.00% errors", DsPill.Tone.SUCCESS).withStatusDot(true).monoFont();

    private final JPanel scopeGroup = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
    private final DsButton scopeAll = new DsButton("All", DsButton.Kind.TONAL).compact();
    private final DsButton scopeRequests = new DsButton("Requests", DsButton.Kind.GHOST).compact();
    private final DsButton scopeTransactions = new DsButton("Transactions", DsButton.Kind.GHOST).compact();

    private final JPanel modeGroup = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
    private final DsButton modeClear = new DsButton("Clear each run", DsButton.Kind.TONAL).compact();
    private final DsButton modeAggregate = new DsButton("Aggregate", DsButton.Kind.GHOST).compact();

    private final DsButton trendToggle = new DsButton("Trend", DsButton.Kind.GHOST).compact();
    private final DsButton clearButton = new DsButton("Clear", DsButton.Kind.OUTLINED).compact();

    private final TrendStripPanel trendStrip = new TrendStripPanel();
    private final ResultsTableModel tableModel = new ResultsTableModel();
    private final JTable table = new JTable(tableModel) {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            if (getParent() == null) {
                return true;
            }
            int minTotal = 0;
            for (int i = 0; i < getColumnModel().getColumnCount(); i++) {
                minTotal += getColumnModel().getColumn(i).getMinWidth();
            }
            return getParent().getWidth() >= minTotal;
        }
    };
    private final JScrollPane scroll = new JScrollPane(table,
            JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
            JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
    private final JPanel bodyPanel = new JPanel(new BorderLayout());

    private SmokeRunEvents.Subscription events;
    private ActionListener clearAllListener;
    private ActionListener planChangeListener;
    private ActionListener saveListener;
    private Appearance currentStyle;
    private Summary currentSummary = Summary.EMPTY;
    private Scope scope = Scope.ALL;
    private boolean expanded = true;
    private boolean trendVisible = true;
    private boolean hasEverShown;

    LastRunPanel(JTree tree, boolean initialAggregate, Consumer<Boolean> onModeChanged) {
        super(new BorderLayout());
        this.tree = tree;
        this.onModeChanged = onModeChanged;
        this.accumulator = new LastRunAccumulator(initialAggregate);
        setVisible(false);

        buildHeader();
        buildBody();

        add(headerBar, BorderLayout.NORTH);
        add(bodyPanel, BorderLayout.CENTER);

        events = SmokeRunEvents.subscribe(snapshot -> SwingUtilities.invokeLater(() -> {
            var completed = snapshot.afterFirstSave();
            if (events != null && completed.plan().matchesOpenPlan()) {
                accumulator.record(completed);
                hasEverShown = true;
                if (getParent() != null) {
                    render();
                }
            }
        }));

        clearAllListener = event -> {
            if (ActionNames.CLEAR_ALL.equals(event.getActionCommand())) {
                SwingUtilities.invokeLater(() -> {
                    if (hasEverShown || !currentSummary.isEmpty()) {
                        clearResults();
                    }
                });
            }
        };
        ActionRouter.getInstance().addPostActionListener(Clear.class, clearAllListener);

        planChangeListener = event -> SwingUtilities.invokeLater(this::clearIfPlanChanged);
        ActionRouter.getInstance().addPostActionListener(Load.class, planChangeListener);
        ActionRouter.getInstance().addPostActionListener(Close.class, planChangeListener);

        saveListener = event -> {
            TestPlanContext saved = TestPlanContext.currentForRun();
            if (SwingUtilities.isEventDispatchThread()) {
                accumulator.updateActivePlan(saved);
            } else {
                SwingUtilities.invokeLater(() -> accumulator.updateActivePlan(saved));
            }
        };
        ActionRouter.getInstance().addPostActionListener(Save.class, saveListener);
    }

    private void buildHeader() {
        headerBar.setOpaque(true);
        headerLeft.setOpaque(false);
        headerRight.setOpaque(false);
        scopeGroup.setOpaque(false);
        modeGroup.setOpaque(false);

        toggleExpand.addActionListener(e -> {
            expanded = !expanded;
            render();
        });

        headerLeft.add(toggleExpand);
        headerLeft.add(runPill);
        headerLeft.add(samplesLabel);
        headerLeft.add(txPill);
        headerLeft.add(p95Label);
        headerLeft.add(errorPill);

        scopeAll.addActionListener(e -> setScope(Scope.ALL));
        scopeRequests.addActionListener(e -> setScope(Scope.REQUESTS));
        scopeTransactions.addActionListener(e -> setScope(Scope.TRANSACTIONS));
        scopeGroup.add(scopeAll);
        scopeGroup.add(scopeRequests);
        scopeGroup.add(scopeTransactions);

        modeClear.addActionListener(e -> setAggregateMode(false, true));
        modeAggregate.addActionListener(e -> setAggregateMode(true, true));
        modeGroup.add(modeClear);
        modeGroup.add(modeAggregate);

        trendToggle.setToolTipText("Toggle overall p95 trend strip");
        trendToggle.addActionListener(e -> {
            trendVisible = !trendVisible;
            render();
        });

        clearButton.setToolTipText("Clear footer results (also synced with JMeter Clear All)");
        clearButton.addActionListener(e -> clearResults());

        headerRight.add(scopeGroup);
        headerRight.add(Box.createHorizontalStrut(UiTokens.SPACE_1));
        headerRight.add(modeGroup);
        headerRight.add(Box.createHorizontalStrut(UiTokens.SPACE_1));
        headerRight.add(trendToggle);
        headerRight.add(clearButton);

        headerBar.add(headerLeft);
        headerBar.add(headerRight);
        headerBar.addComponentListener(new ComponentAdapter() {
            private int lastPrefHeight = -1;

            @Override
            public void componentResized(ComponentEvent e) {
                int prefHeight = headerBar.getPreferredSize().height;
                if (prefHeight != lastPrefHeight) {
                    lastPrefHeight = prefHeight;
                    revalidate();
                }
            }
        });
    }

    private void buildBody() {
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
        table.getTableHeader().setReorderingAllowed(false);

        AbstractAction locateRowAction = new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int row = table.getSelectedRow();
                if (row >= 0 && tableModel.entryAt(row) instanceof DataEntry data) {
                    navigate(data.row());
                }
            }
        };
        AbstractAction openMenuAction = new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int row = table.getSelectedRow();
                if (row >= 0 && tableModel.entryAt(row) instanceof DataEntry data) {
                    Rectangle rect = table.getCellRect(row, COL_NAME, true);
                    showContextMenu(data.row(), rect.x + UiTokens.SPACE_4, rect.y + rect.height);
                }
            }
        };
        var inputMap = table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "locateSelectedRow");
        inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_F10, InputEvent.SHIFT_DOWN_MASK), "openRowContextMenu");
        inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_CONTEXT_MENU, 0), "openRowContextMenu");
        table.getActionMap().put("locateSelectedRow", locateRowAction);
        table.getActionMap().put("openRowContextMenu", openMenuAction);

        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                maybeShowPopup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                maybeShowPopup(e);
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && !e.isPopupTrigger() && e.getClickCount() == 1) {
                    int row = table.rowAtPoint(e.getPoint());
                    if (row >= 0 && tableModel.entryAt(row) instanceof DataEntry data) {
                        navigate(data.row());
                    }
                }
            }
        });

        scroll.setBorder(BorderFactory.createEmptyBorder());
        bodyPanel.setOpaque(false);
        bodyPanel.add(trendStrip, BorderLayout.NORTH);
        bodyPanel.add(scroll, BorderLayout.CENTER);
    }

    private void maybeShowPopup(MouseEvent e) {
        if (!e.isPopupTrigger()) {
            return;
        }
        int row = table.rowAtPoint(e.getPoint());
        if (row < 0) {
            return;
        }
        TableEntry entry = tableModel.entryAt(row);
        if (!(entry instanceof DataEntry data)) {
            return;
        }
        table.requestFocusInWindow();
        table.setRowSelectionInterval(row, row);
        showContextMenu(data.row(), e.getX(), e.getY());
    }

    private void showContextMenu(RowView row, int x, int y) {
        JPopupMenu menu = new JPopupMenu();
        boolean currentPlan = isPlanCurrent();

        String askTitle = row.errors() > 0
                ? String.format(Locale.US, "Diagnose %,d %s with Feather Wand",
                        row.errors(), row.errors() == 1 ? "failure" : "failures")
                : "Analyze latency with Feather Wand";
        JMenuItem askItem = new JMenuItem(askTitle);
        askItem.setEnabled(currentPlan);
        askItem.addActionListener(e -> AiMenuItem.prefillInChat(
                LastRunAccumulator.buildAskPrompt(row, currentSummary, accumulator.isAggregate())));
        menu.add(askItem);

        JMenuItem locateItem = new JMenuItem("Locate in Test Plan");
        locateItem.setEnabled(currentPlan);
        locateItem.addActionListener(e -> navigate(row));
        menu.add(locateItem);

        menu.addSeparator();

        JMenuItem copyRow = new JMenuItem("Copy row metrics");
        copyRow.addActionListener(e -> copyToClipboard(LastRunAccumulator.formatRowSummary(row)));
        menu.add(copyRow);

        JMenuItem copyMarkdown = new JMenuItem("Copy table as Markdown");
        copyMarkdown.addActionListener(e -> copyToClipboard(LastRunAccumulator.formatMarkdownTable(visibleRows())));
        menu.add(copyMarkdown);

        if (currentSummary.transactionCount() > 0) {
            menu.addSeparator();
            if (scope == Scope.ALL) {
                JMenuItem filterItem = new JMenuItem(row.isTransaction()
                        ? "Show only Transactions"
                        : "Show only Requests");
                filterItem.addActionListener(e -> setScope(row.isTransaction() ? Scope.TRANSACTIONS : Scope.REQUESTS));
                menu.add(filterItem);
            } else {
                JMenuItem showAll = new JMenuItem("Show all rows");
                showAll.addActionListener(e -> setScope(Scope.ALL));
                menu.add(showAll);
            }
        }

        menu.addSeparator();

        JMenuItem clearItem = new JMenuItem("Clear all results");
        clearItem.addActionListener(e -> clearResults());
        menu.add(clearItem);

        menu.show(table, x, y);
    }

    private List<RowView> visibleRows() {
        List<RowView> rows = new ArrayList<>();
        for (int i = 0; i < tableModel.getRowCount(); i++) {
            if (tableModel.entryAt(i) instanceof DataEntry data) {
                rows.add(data.row());
            }
        }
        return rows;
    }

    private static void copyToClipboard(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
    }

    void attach(Appearance style) {
        this.currentStyle = style;
        accumulator.setAggregate(style.lastRunAggregate());
        SwingUtilities.updateComponentTreeUI(this);
        applyTheme(style);
        if (hasEverShown || !accumulator.summary().isEmpty()) {
            render();
        }
    }

    void close() {
        if (events != null) {
            events.close();
            events = null;
        }
        if (clearAllListener != null) {
            ActionRouter.getInstance().removePostActionListener(Clear.class, clearAllListener);
            clearAllListener = null;
        }
        if (planChangeListener != null) {
            ActionRouter.getInstance().removePostActionListener(Load.class, planChangeListener);
            ActionRouter.getInstance().removePostActionListener(Close.class, planChangeListener);
            planChangeListener = null;
        }
        if (saveListener != null) {
            ActionRouter.getInstance().removePostActionListener(Save.class, saveListener);
            saveListener = null;
        }
    }

    private boolean isPlanCurrent() {
        var plan = accumulator.activePlan();
        return plan != null && (plan.matchesOpenPlan() || plan.matchesFirstSave());
    }

    private void clearIfPlanChanged() {
        if (!currentSummary.isEmpty() && !isPlanCurrent()) {
            clearResults();
        }
    }

    private void setScope(Scope next) {
        if (scope != next) {
            scope = next;
            render();
        }
    }

    private void setAggregateMode(boolean aggregate, boolean notifyOwner) {
        if (accumulator.isAggregate() == aggregate) {
            return;
        }
        accumulator.setAggregate(aggregate);
        if (notifyOwner && onModeChanged != null) {
            onModeChanged.accept(aggregate);
        }
        render();
    }

    private void clearResults() {
        accumulator.clear();
        scope = Scope.ALL;
        render();
    }

    private void applyTheme(Appearance style) {
        setBackground(ThemeColors.surface());
        setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, ThemeColors.separator()));

        headerBar.setBackground(ThemeColors.surface());
        headerBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(UiTokens.SPACE_1, UiTokens.SPACE_2, UiTokens.SPACE_1, UiTokens.SPACE_2)));

        Font base = UIManager.getFont("Label.font");
        Font labelFont = UiTokens.body(base);
        samplesLabel.setFont(labelFont);
        samplesLabel.setForeground(ThemeColors.secondaryText());
        p95Label.setFont(UiTokens.mono(base));
        p95Label.setForeground(ThemeColors.secondaryText());

        DsTable.style(table);
        int rowHeight = style != null
                ? style.scale(style.compact() ? 28 : 34)
                : UiTokens.TABLE_ROW_HEIGHT;
        table.setRowHeight(rowHeight);
        scroll.getViewport().setBackground(ThemeColors.canvas());

        configureColumns(style);
        trendStrip.setBackground(ThemeColors.surface());
        trendStrip.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeColors.separator()));
    }

    private void configureColumns(Appearance style) {
        if (table.getColumnModel().getColumnCount() == 0) {
            return;
        }
        Font mono = UiTokens.mono(UIManager.getFont("Label.font"));
        DefaultTableCellRenderer rightMono = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable tbl, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(tbl, value, isSelected, hasFocus, row, column);
                setHorizontalAlignment(SwingConstants.RIGHT);
                setFont(mono);
                TableEntry entry = tableModel.entryAt(row);
                if (entry instanceof SectionEntry) {
                    setText("");
                    setBackground(ThemeColors.surface());
                    setForeground(ThemeColors.secondaryText());
                } else {
                    setBackground(isSelected ? ThemeColors.selectedBackground() : ThemeColors.canvas());
                    setForeground(column == COL_SAMPLES ? ThemeColors.secondaryText(getBackground()) : ThemeColors.foreground());
                }
                return this;
            }
        };

        setCol(COL_NAME, style, 180, 260, new NameCellRenderer());
        setCol(COL_SAMPLES, style, 62, 74, rightMono);
        setCol(COL_MEDIAN, style, 68, 78, rightMono);
        setCol(COL_P95, style, 118, 136, new P95CellRenderer(mono));
        setCol(COL_P99, style, 68, 78, rightMono);
        setCol(COL_MAX, style, 68, 78, rightMono);
        setCol(COL_RANGE, style, 96, 118, new RangeCellRenderer());
        setCol(COL_TREND, style, 76, 86, new SparklineCellRenderer());
        setCol(COL_ERRORS, style, 62, 76, new ErrorsCellRenderer(mono));
    }

    private void setCol(int index, Appearance style, int minWidth, int prefWidth, TableCellRenderer renderer) {
        TableColumn col = table.getColumnModel().getColumn(index);
        col.setMinWidth(style != null ? style.scale(minWidth) : minWidth);
        col.setPreferredWidth(style != null ? style.scale(prefWidth) : prefWidth);
        col.setCellRenderer(renderer);
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension pref = super.getPreferredSize();
        Container parent = getParent();
        if (parent != null && parent.getHeight() > 0 && expanded) {
            int headerHeight = headerBar.getPreferredSize().height + getInsets().top + getInsets().bottom;
            int maxHeight = Math.max(headerHeight, (int) (parent.getHeight() * 0.55));
            if (pref.height > maxHeight) {
                return new Dimension(pref.width, maxHeight);
            }
        }
        return pref;
    }

    private void render() {
        currentSummary = accumulator.summary();
        if (!hasEverShown && currentSummary.isEmpty()) {
            setVisible(false);
            return;
        }
        if (currentSummary.transactionCount() == 0 && scope != Scope.ALL) {
            scope = Scope.ALL;
        }

        updateHeaderControls();
        rebuildTableRows();

        boolean showBody = expanded && !currentSummary.isEmpty();
        boolean showTrend = showBody && trendVisible && currentSummary.runHistory().size() >= 2;
        trendStrip.setVisible(showTrend);
        trendStrip.setHistory(currentSummary.runHistory());
        scroll.setVisible(showBody);
        bodyPanel.setVisible(showBody);

        if (showBody) {
            int visibleRows = Math.min(Math.max(1, tableModel.getRowCount()), 6);
            int headerHeight = table.getTableHeader() != null ? table.getTableHeader().getPreferredSize().height : 26;
            int height = headerHeight + visibleRows * table.getRowHeight() + 4;
            scroll.setPreferredSize(new Dimension(0, height));
        }

        setVisible(true);
        revalidate();
        repaint();
    }

    private void updateHeaderControls() {
        boolean agg = accumulator.isAggregate();
        boolean empty = currentSummary.isEmpty();

        String title = agg ? "Aggregated runs" : "Last run";
        toggleExpand.setText((expanded && !empty ? "▾ " : "▸ ") + title);
        toggleExpand.setEnabled(!empty);

        if (empty) {
            runPill.setVisible(false);
            samplesLabel.setText("No results — run a Thread Group");
            txPill.setVisible(false);
            p95Label.setVisible(false);
            errorPill.setVisible(false);
        } else {
            runPill.setVisible(true);
            if (agg) {
                runPill.setText(currentSummary.displayedRunCount() == 1
                        ? "1 run"
                        : currentSummary.displayedRunCount() + " runs");
                runPill.setTone(DsPill.Tone.ACCENT);
            } else {
                runPill.setText("Run #" + currentSummary.latestRunNumber());
                runPill.setTone(DsPill.Tone.NEUTRAL);
            }

            samplesLabel.setText(String.format(Locale.US, "%,d samples", currentSummary.totalSamples()));

            if (currentSummary.transactionCount() > 0) {
                txPill.setVisible(true);
                txPill.setText(currentSummary.transactionCount() + " tx");
            } else {
                txPill.setVisible(false);
            }

            if (currentSummary.overallP95Millis().isPresent()) {
                p95Label.setVisible(true);
                p95Label.setText("p95 " + LastRunAccumulator.formatMillis(currentSummary.overallP95Millis()));
            } else {
                p95Label.setVisible(false);
            }

            errorPill.setVisible(true);
            errorPill.setText(String.format(Locale.US, "%.2f%% errors", currentSummary.errorRatePct()));
            errorPill.setTone(currentSummary.totalErrors() > 0 ? DsPill.Tone.ERROR : DsPill.Tone.SUCCESS);
        }

        boolean hasTransactions = currentSummary.transactionCount() > 0;
        scopeGroup.setVisible(hasTransactions);
        if (hasTransactions) {
            scopeAll.setKind(scope == Scope.ALL ? DsButton.Kind.TONAL : DsButton.Kind.GHOST);
            scopeRequests.setKind(scope == Scope.REQUESTS ? DsButton.Kind.TONAL : DsButton.Kind.GHOST);
            scopeTransactions.setKind(scope == Scope.TRANSACTIONS ? DsButton.Kind.TONAL : DsButton.Kind.GHOST);
        }

        modeClear.setKind(!agg ? DsButton.Kind.TONAL : DsButton.Kind.GHOST);
        modeAggregate.setKind(agg ? DsButton.Kind.TONAL : DsButton.Kind.GHOST);

        boolean canShowTrend = currentSummary.runHistory().size() >= 2;
        trendToggle.setEnabled(canShowTrend);
        trendToggle.setKind(canShowTrend && trendVisible ? DsButton.Kind.TONAL : DsButton.Kind.GHOST);
        clearButton.setEnabled(!empty);
    }

    private void rebuildTableRows() {
        List<TableEntry> entries = new ArrayList<>();
        boolean showTx = scope == Scope.ALL || scope == Scope.TRANSACTIONS;
        boolean showReq = scope == Scope.ALL || scope == Scope.REQUESTS;
        boolean showDividers = scope == Scope.ALL
                && !currentSummary.transactions().isEmpty()
                && !currentSummary.requests().isEmpty();

        if (showTx && !currentSummary.transactions().isEmpty()) {
            if (showDividers) {
                entries.add(new SectionEntry("Transactions (" + currentSummary.transactions().size() + ")", true));
            }
            for (RowView tx : currentSummary.transactions()) {
                entries.add(new DataEntry(tx));
            }
        }
        if (showReq && !currentSummary.requests().isEmpty()) {
            if (showDividers) {
                entries.add(new SectionEntry("Requests (" + currentSummary.requests().size() + ")", false));
            }
            for (RowView req : currentSummary.requests()) {
                entries.add(new DataEntry(req));
            }
        }
        tableModel.setEntries(entries);
    }

    private void navigate(RowView row) {
        if (!isPlanCurrent()) {
            return;
        }
        var root = (DefaultMutableTreeNode) tree.getModel().getRoot();
        Enumeration<?> nodes = root.preorderEnumeration();
        TreePath match = null;
        while (nodes.hasMoreElements()) {
            if (nodes.nextElement() instanceof JMeterTreeNode node) {
                boolean typeMatch = row.isTransaction()
                        ? node.getTestElement() instanceof TransactionController
                        : node.getTestElement() instanceof Sampler;
                if (typeMatch && matchesLabel(row.label(), node.getName())) {
                    if (match != null) {
                        return;
                    }
                    match = new TreePath(node.getPath());
                }
            }
        }
        if (match != null) {
            tree.setSelectionPath(match);
            tree.scrollPathToVisible(match);
        }
    }

    private static boolean matchesLabel(String rowLabel, String nodeName) {
        return SmokeRunSnapshot.matchesLabel(rowLabel, nodeName);
    }

    private final class ResultsTableModel extends AbstractTableModel {
        private final String[] columns = {
                "Request / Transaction", "Samples", "Median", "p95", "p99", "Max", "Range", "Trend", "Errors"
        };
        private List<TableEntry> entries = List.of();

        void setEntries(List<TableEntry> next) {
            this.entries = next;
            fireTableDataChanged();
        }

        TableEntry entryAt(int row) {
            return row >= 0 && row < entries.size() ? entries.get(row) : null;
        }

        @Override
        public int getRowCount() {
            return entries.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(int column) {
            return columns[column];
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            TableEntry entry = entries.get(rowIndex);
            if (entry instanceof SectionEntry section) {
                return columnIndex == COL_NAME ? section.title() : "";
            }
            RowView row = ((DataEntry) entry).row();
            return switch (columnIndex) {
                case COL_NAME -> row.label();
                case COL_SAMPLES -> String.format(Locale.US, "%,d", row.samples());
                case COL_MEDIAN -> LastRunAccumulator.formatMillis(row.medianMillis());
                case COL_P95 -> LastRunAccumulator.formatMillis(row.p95Millis());
                case COL_P99 -> LastRunAccumulator.formatMillis(row.p99Millis());
                case COL_MAX -> LastRunAccumulator.formatMillis(row.maxMillis());
                case COL_RANGE, COL_TREND -> row;
                case COL_ERRORS -> row.errors();
                default -> "";
            };
        }
    }

    private final class NameCellRenderer extends JPanel implements TableCellRenderer {
        private final JLabel textLabel = new JLabel();
        private final JLabel txBadge = new JLabel("TX");
        private boolean isSection;
        private boolean isTransaction;

        NameCellRenderer() {
            setLayout(new BoxLayout(this, BoxLayout.X_AXIS));
            setOpaque(true);
            textLabel.setOpaque(false);
            txBadge.setOpaque(false);
            txBadge.setHorizontalAlignment(SwingConstants.CENTER);
            add(Box.createHorizontalStrut(UiTokens.SPACE_2));
            add(textLabel);
            add(Box.createHorizontalStrut(UiTokens.SPACE_1));
            add(txBadge);
            add(Box.createHorizontalGlue());
        }

        @Override
        public Component getTableCellRendererComponent(JTable tbl, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            TableEntry entry = tableModel.entryAt(row);
            Font base = UIManager.getFont("Label.font");
            if (entry instanceof SectionEntry section) {
                isSection = true;
                isTransaction = section.transaction();
                setBackground(ThemeColors.surface());
                textLabel.setIcon(null);
                textLabel.setFont(UiTokens.label(base).deriveFont(Font.BOLD));
                textLabel.setForeground(section.transaction() ? ThemeColors.warning() : ThemeColors.secondaryText());
                textLabel.setText(section.title());
                txBadge.setVisible(false);
                setToolTipText(null);
                return this;
            }
            isSection = false;
            RowView data = ((DataEntry) entry).row();
            isTransaction = data.isTransaction();
            setBackground(isSelected ? ThemeColors.selectedBackground() : ThemeColors.canvas());
            textLabel.setFont(UiTokens.body(base).deriveFont(isTransaction ? Font.BOLD : Font.PLAIN));
            textLabel.setForeground(ThemeColors.foreground());
            textLabel.setText(data.label());
            if (isTransaction) {
                Icon clock = BrandLogo.workspaceIcon("clock", 13, ThemeColors.warning());
                textLabel.setIcon(clock);
                textLabel.setIconTextGap(6);
                txBadge.setVisible(true);
                txBadge.setFont(UiTokens.mono(base).deriveFont(Font.BOLD, Math.max(10f, base.getSize2D() - 3f)));
                txBadge.setForeground(ThemeColors.readable(ThemeColors.warning(), ThemeColors.warningSoft()));
                txBadge.setBorder(BorderFactory.createEmptyBorder(1, 5, 1, 5));
            } else {
                textLabel.setIcon(null);
                txBadge.setVisible(false);
            }
            setToolTipText(data.failureHint() != null ? data.label() + " — " + data.failureHint() : data.label());
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                if (!isSection && isTransaction) {
                    g2.setColor(ThemeColors.warning());
                    g2.fillRect(0, 2, 2, getHeight() - 4);
                }
                if (txBadge.isVisible()) {
                    var b = txBadge.getBounds();
                    g2.setColor(ThemeColors.warningSoft());
                    g2.fill(new RoundRectangle2D.Float(b.x, b.y, b.width, b.height, 6, 6));
                }
            } finally {
                g2.dispose();
            }
        }
    }

    private final class P95CellRenderer extends JPanel implements TableCellRenderer {
        private final Font mono;
        private String valueText = "";
        private OptionalLong delta = OptionalLong.empty();
        private boolean isSection;

        P95CellRenderer(Font mono) {
            this.mono = mono;
            setOpaque(true);
        }

        @Override
        public Component getTableCellRendererComponent(JTable tbl, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            TableEntry entry = tableModel.entryAt(row);
            if (entry instanceof SectionEntry) {
                isSection = true;
                valueText = "";
                delta = OptionalLong.empty();
                setBackground(ThemeColors.surface());
                return this;
            }
            isSection = false;
            RowView data = ((DataEntry) entry).row();
            valueText = LastRunAccumulator.formatMillis(data.p95Millis());
            delta = data.deltaPct();
            setBackground(isSelected ? ThemeColors.selectedBackground() : ThemeColors.canvas());
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (isSection) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

                int right = getWidth() - UiTokens.SPACE_2;
                int cy = getHeight() / 2;

                if (delta.isPresent()) {
                    long d = delta.getAsLong();
                    String badge = d > 0 ? "↑" + d + "%" : (d < 0 ? "↓" + Math.abs(d) + "%" : "0%");
                    Font badgeFont = mono.deriveFont(Font.BOLD, Math.max(10f, mono.getSize2D() - 2.5f));
                    g2.setFont(badgeFont);
                    FontMetrics bfm = g2.getFontMetrics();
                    int bw = bfm.stringWidth(badge) + 8;
                    int bh = bfm.getAscent() + 4;
                    int bx = right - bw;
                    int by = cy - bh / 2;

                    Color bg = d > 5 ? ThemeColors.errorSoft()
                            : (d < -5 ? ThemeColors.successSoft() : ThemeColors.elevatedSurface());
                    Color fg = ThemeColors.readable(d > 5 ? ThemeColors.error()
                            : (d < -5 ? ThemeColors.success() : ThemeColors.secondaryText()), bg);
                    g2.setColor(bg);
                    g2.fill(new RoundRectangle2D.Float(bx, by, bw, bh, 6, 6));
                    g2.setColor(fg);
                    g2.drawString(badge, bx + 4, by + bfm.getAscent() + 1);
                    right = bx - 6;
                }

                g2.setFont(mono);
                FontMetrics fm = g2.getFontMetrics();
                g2.setColor(ThemeColors.foreground());
                int textX = right - fm.stringWidth(valueText);
                int textY = cy + (fm.getAscent() - fm.getDescent()) / 2;
                g2.drawString(valueText, textX, textY);
            } finally {
                g2.dispose();
            }
        }
    }

    private final class RangeCellRenderer extends JPanel implements TableCellRenderer {
        private RowView row;
        private boolean isSection;

        RangeCellRenderer() {
            setOpaque(true);
        }

        @Override
        public Component getTableCellRendererComponent(JTable tbl, Object value, boolean isSelected,
                                                       boolean hasFocus, int rowIndex, int column) {
            TableEntry entry = tableModel.entryAt(rowIndex);
            if (entry instanceof SectionEntry) {
                isSection = true;
                row = null;
                setBackground(ThemeColors.surface());
                setToolTipText(null);
                return this;
            }
            isSection = false;
            row = ((DataEntry) entry).row();
            setBackground(isSelected ? ThemeColors.selectedBackground() : ThemeColors.canvas());
            setToolTipText("Med " + LastRunAccumulator.formatMillis(row.medianMillis())
                    + " · p95 " + LastRunAccumulator.formatMillis(row.p95Millis())
                    + " · Max " + LastRunAccumulator.formatMillis(row.maxMillis()));
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (isSection || row == null || row.maxMillis().isEmpty()) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int pad = 8;
                int trackW = Math.max(12, getWidth() - pad * 2);
                int trackH = 6;
                int y = (getHeight() - trackH) / 2;

                g2.setColor(ThemeColors.elevatedSurface());
                g2.fill(new RoundRectangle2D.Float(pad, y, trackW, trackH, trackH, trackH));

                long scale = row.isTransaction()
                        ? currentSummary.transactionScaleMax()
                        : currentSummary.requestScaleMax();
                scale = Math.max(1L, scale);

                long p95 = row.p95Millis().orElse(row.medianMillis().orElse(0));
                long med = row.medianMillis().orElse(0);
                long max = row.maxMillis().orElse(p95);

                int p95W = Math.max(3, (int) Math.round((Math.min(p95, scale) * (double) trackW) / scale));
                int medX = pad + (int) Math.round((Math.min(med, scale) * (double) trackW) / scale);
                int maxX = pad + (int) Math.round((Math.min(max, scale) * (double) trackW) / scale);

                Color fill = row.errors() > 0
                        ? ThemeColors.error()
                        : (row.isTransaction() ? ThemeColors.warning() : ThemeColors.accent());
                g2.setColor(fill);
                g2.fill(new RoundRectangle2D.Float(pad, y, p95W, trackH, trackH, trackH));

                // Max whisker tick
                g2.setColor(ThemeColors.secondaryText());
                g2.drawLine(maxX, y - 2, maxX, y + trackH + 1);

                // Median marker
                g2.setColor(ThemeColors.foreground());
                g2.fillRect(Math.max(pad, medX - 1), y - 2, 2, trackH + 4);
            } finally {
                g2.dispose();
            }
        }
    }

    private final class SparklineCellRenderer extends JPanel implements TableCellRenderer {
        private RowView row;
        private boolean isSection;

        SparklineCellRenderer() {
            setOpaque(true);
        }

        @Override
        public Component getTableCellRendererComponent(JTable tbl, Object value, boolean isSelected,
                                                       boolean hasFocus, int rowIndex, int column) {
            TableEntry entry = tableModel.entryAt(rowIndex);
            if (entry instanceof SectionEntry) {
                isSection = true;
                row = null;
                setBackground(ThemeColors.surface());
                setToolTipText(null);
                return this;
            }
            isSection = false;
            row = ((DataEntry) entry).row();
            setBackground(isSelected ? ThemeColors.selectedBackground() : ThemeColors.canvas());
            setToolTipText(row.trend().size() < 2
                    ? "Run again to see p95 trend"
                    : "p95 across last " + row.trend().size() + " runs");
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (isSection || row == null || row.trend().isEmpty()) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                List<TrendPoint> pts = row.trend();
                int padX = 8;
                int padY = 5;
                int w = Math.max(8, getWidth() - padX * 2);
                int h = Math.max(6, getHeight() - padY * 2);

                Color stroke = row.isTransaction() ? ThemeColors.warning() : ThemeColors.accent();
                if (pts.size() == 1) {
                    int cx = padX + w / 2;
                    int cy = padY + h / 2;
                    g2.setColor(pts.get(0).hadErrors() ? ThemeColors.error() : stroke);
                    g2.fillOval(cx - 2, cy - 2, 5, 5);
                    return;
                }

                long min = Long.MAX_VALUE;
                long max = Long.MIN_VALUE;
                for (TrendPoint pt : pts) {
                    min = Math.min(min, pt.p95Millis());
                    max = Math.max(max, pt.p95Millis());
                }
                long span = Math.max(1L, max - min);

                Path2D.Float path = new Path2D.Float();
                float[] xs = new float[pts.size()];
                float[] ys = new float[pts.size()];
                for (int i = 0; i < pts.size(); i++) {
                    xs[i] = padX + (w * (float) i) / (pts.size() - 1);
                    float norm = max == min ? 0.5f : (pts.get(i).p95Millis() - min) / (float) span;
                    ys[i] = padY + h - norm * h;
                    if (i == 0) {
                        path.moveTo(xs[i], ys[i]);
                    } else {
                        path.lineTo(xs[i], ys[i]);
                    }
                }

                g2.setColor(stroke);
                g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.draw(path);

                for (int i = 0; i < pts.size(); i++) {
                    if (pts.get(i).hadErrors()) {
                        g2.setColor(ThemeColors.error());
                        g2.fillOval(Math.round(xs[i]) - 2, Math.round(ys[i]) - 2, 5, 5);
                    } else if (i == pts.size() - 1) {
                        g2.setColor(stroke);
                        g2.fillOval(Math.round(xs[i]) - 2, Math.round(ys[i]) - 2, 5, 5);
                    }
                }
            } finally {
                g2.dispose();
            }
        }
    }

    private final class ErrorsCellRenderer extends JPanel implements TableCellRenderer {
        private final Font mono;
        private long errors;
        private boolean isSection;

        ErrorsCellRenderer(Font mono) {
            this.mono = mono;
            setOpaque(true);
        }

        @Override
        public Component getTableCellRendererComponent(JTable tbl, Object value, boolean isSelected,
                                                       boolean hasFocus, int rowIndex, int column) {
            TableEntry entry = tableModel.entryAt(rowIndex);
            if (entry instanceof SectionEntry) {
                isSection = true;
                errors = 0;
                setBackground(ThemeColors.surface());
                setToolTipText(null);
                return this;
            }
            isSection = false;
            RowView data = ((DataEntry) entry).row();
            errors = data.errors();
            setBackground(isSelected ? ThemeColors.selectedBackground() : ThemeColors.canvas());
            setToolTipText(data.failureHint());
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (isSection) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                String text = String.format(Locale.US, "%,d", errors);
                g2.setFont(errors > 0 ? mono.deriveFont(Font.BOLD) : mono);
                FontMetrics fm = g2.getFontMetrics();
                int right = getWidth() - UiTokens.SPACE_2;
                int cy = getHeight() / 2;

                if (errors > 0) {
                    int pw = fm.stringWidth(text) + 12;
                    int ph = fm.getAscent() + 6;
                    int px = right - pw;
                    int py = cy - ph / 2;
                    g2.setColor(ThemeColors.errorSoft());
                    g2.fill(new RoundRectangle2D.Float(px, py, pw, ph, ph, ph));
                    g2.setColor(ThemeColors.readable(ThemeColors.error(), ThemeColors.errorSoft()));
                    g2.drawString(text, px + 6, py + fm.getAscent() + 2);
                } else {
                    g2.setColor(ThemeColors.secondaryText(getBackground()));
                    g2.drawString(text, right - fm.stringWidth(text), cy + (fm.getAscent() - fm.getDescent()) / 2);
                }
            } finally {
                g2.dispose();
            }
        }
    }

    private static final class TrendStripPanel extends JPanel {
        private List<RunPoint> history = List.of();

        TrendStripPanel() {
            setPreferredSize(new Dimension(0, 40));
            setOpaque(true);
        }

        void setHistory(List<RunPoint> next) {
            this.history = next == null ? List.of() : next;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (history.size() < 2) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

                Font base = UIManager.getFont("Label.font");
                Font titleFont = UiTokens.label(base).deriveFont(Font.BOLD);
                Font subFont = UiTokens.mono(base).deriveFont(Math.max(10f, base.getSize2D() - 2f));

                long min = Long.MAX_VALUE;
                long max = Long.MIN_VALUE;
                for (RunPoint pt : history) {
                    min = Math.min(min, pt.overallP95Millis());
                    max = Math.max(max, pt.overallP95Millis());
                }
                long span = Math.max(1L, max - min);

                int leftPad = UiTokens.SPACE_3;
                g2.setFont(titleFont);
                g2.setColor(ThemeColors.foreground());
                g2.drawString("Overall p95 across runs", leftPad, 16);

                String subtitle = String.format(Locale.US, "Runs #%d–#%d · %s–%s",
                        history.get(0).runNumber(),
                        history.get(history.size() - 1).runNumber(),
                        LastRunAccumulator.formatMillis(OptionalLong.of(min)),
                        LastRunAccumulator.formatMillis(OptionalLong.of(max)));
                g2.setFont(subFont);
                g2.setColor(ThemeColors.secondaryText());
                g2.drawString(subtitle, leftPad, 31);

                int chartX = Math.max(210, leftPad + g2.getFontMetrics(titleFont).stringWidth("Overall p95 across runs") + 32);
                int chartW = Math.max(60, getWidth() - chartX - UiTokens.SPACE_3);
                int chartY = 8;
                int chartH = getHeight() - 16;

                Path2D.Float path = new Path2D.Float();
                float[] xs = new float[history.size()];
                float[] ys = new float[history.size()];
                for (int i = 0; i < history.size(); i++) {
                    xs[i] = chartX + (chartW * (float) i) / (history.size() - 1);
                    float norm = max == min ? 0.5f : (history.get(i).overallP95Millis() - min) / (float) span;
                    ys[i] = chartY + chartH - norm * chartH;
                    if (i == 0) {
                        path.moveTo(xs[i], ys[i]);
                    } else {
                        path.lineTo(xs[i], ys[i]);
                    }
                }

                g2.setColor(ThemeColors.accent());
                g2.setStroke(new BasicStroke(1.75f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.draw(path);

                for (int i = 0; i < history.size(); i++) {
                    boolean hasErr = history.get(i).errors() > 0;
                    g2.setColor(hasErr ? ThemeColors.error() : ThemeColors.accent());
                    g2.fillOval(Math.round(xs[i]) - 3, Math.round(ys[i]) - 3, 6, 6);
                }
            } finally {
                g2.dispose();
            }
        }
    }

    /**
     * Places the left summary group and right controls on a single row when both fit,
     * and stacks them cleanly into two non-overlapping rows when the footer narrows
     * (e.g., when the Feather Wand sidebar is open).
     */
    private static final class ResponsiveHeaderLayout implements LayoutManager {
        private final Component left;
        private final Component right;
        private final int hgap;
        private final int vgap;

        private ResponsiveHeaderLayout(Component left, Component right, int hgap, int vgap) {
            this.left = left;
            this.right = right;
            this.hgap = hgap;
            this.vgap = vgap;
        }

        @Override
        public void addLayoutComponent(String name, Component comp) {
        }

        @Override
        public void removeLayoutComponent(Component comp) {
        }

        @Override
        public Dimension preferredLayoutSize(Container parent) {
            Insets in = parent.getInsets();
            int availWidth = parent.getWidth() - in.left - in.right;
            Dimension leftSingle = singleRowPreferred(left);
            Dimension rightSingle = singleRowPreferred(right);

            if (availWidth <= 0 || availWidth >= leftSingle.width + hgap + rightSingle.width) {
                int width = leftSingle.width + hgap + rightSingle.width + in.left + in.right;
                int height = Math.max(leftSingle.height, rightSingle.height) + in.top + in.bottom;
                return new Dimension(width, height);
            }

            int leftH = wrappedHeight(left, availWidth);
            int rightH = wrappedHeight(right, availWidth);
            int totalHeight = leftH + vgap + rightH + in.top + in.bottom;
            return new Dimension(availWidth + in.left + in.right, totalHeight);
        }

        @Override
        public Dimension minimumLayoutSize(Container parent) {
            Insets in = parent.getInsets();
            return new Dimension(in.left + in.right + 120, in.top + in.bottom + 28);
        }

        @Override
        public void layoutContainer(Container parent) {
            Insets in = parent.getInsets();
            int x = in.left;
            int y = in.top;
            int availWidth = Math.max(0, parent.getWidth() - in.left - in.right);
            int availHeight = Math.max(0, parent.getHeight() - in.top - in.bottom);

            Dimension leftSingle = singleRowPreferred(left);
            Dimension rightSingle = singleRowPreferred(right);

            if (availWidth >= leftSingle.width + hgap + rightSingle.width) {
                int leftY = y + Math.max(0, (availHeight - leftSingle.height) / 2);
                int rightY = y + Math.max(0, (availHeight - rightSingle.height) / 2);
                left.setBounds(x, leftY, leftSingle.width, leftSingle.height);
                right.setBounds(x + availWidth - rightSingle.width, rightY, rightSingle.width, rightSingle.height);
            } else {
                int leftH = wrappedHeight(left, availWidth);
                int rightH = wrappedHeight(right, availWidth);
                left.setBounds(x, y, availWidth, leftH);
                right.setBounds(x, y + leftH + vgap, availWidth, rightH);
            }
        }

        private static Dimension singleRowPreferred(Component comp) {
            if (comp instanceof Container c && c.getLayout() instanceof WrapFlowLayout wrap) {
                return wrap.singleRowSize(c);
            }
            return comp.getPreferredSize();
        }

        private static int wrappedHeight(Component comp, int width) {
            if (comp instanceof Container c && c.getLayout() instanceof WrapFlowLayout wrap) {
                return wrap.layoutSizeForWidth(c, width).height;
            }
            return comp.getPreferredSize().height;
        }
    }

    /**
     * FlowLayout that computes its wrapped preferred height for a given container width
     * so header pills and buttons never overlap or clip on narrow viewports.
     */
    private static final class WrapFlowLayout extends FlowLayout {
        private WrapFlowLayout(int align, int hgap, int vgap) {
            super(align, hgap, vgap);
        }

        Dimension singleRowSize(Container target) {
            synchronized (target.getTreeLock()) {
                Insets in = target.getInsets();
                int hgap = getHgap();
                int vgap = getVgap();
                int width = 0;
                int height = 0;
                int visibleCount = 0;
                for (int i = 0; i < target.getComponentCount(); i++) {
                    Component c = target.getComponent(i);
                    if (!c.isVisible()) {
                        continue;
                    }
                    Dimension d = c.getPreferredSize();
                    if (visibleCount > 0) {
                        width += hgap;
                    }
                    width += d.width;
                    height = Math.max(height, d.height);
                    visibleCount++;
                }
                return new Dimension(width + in.left + in.right + hgap * 2,
                        height + in.top + in.bottom + vgap * 2);
            }
        }

        Dimension layoutSizeForWidth(Container target, int targetWidth) {
            synchronized (target.getTreeLock()) {
                Insets in = target.getInsets();
                int hgap = getHgap();
                int vgap = getVgap();
                int maxWidth = Math.max(1, targetWidth - in.left - in.right - hgap * 2);
                int rowWidth = 0;
                int rowHeight = 0;
                int totalWidth = 0;
                int totalHeight = in.top + in.bottom + vgap * 2;

                for (int i = 0; i < target.getComponentCount(); i++) {
                    Component c = target.getComponent(i);
                    if (!c.isVisible()) {
                        continue;
                    }
                    Dimension d = c.getPreferredSize();
                    if (rowWidth > 0 && rowWidth + hgap + d.width > maxWidth) {
                        totalWidth = Math.max(totalWidth, rowWidth);
                        totalHeight += rowHeight + vgap;
                        rowWidth = d.width;
                        rowHeight = d.height;
                    } else {
                        if (rowWidth > 0) {
                            rowWidth += hgap;
                        }
                        rowWidth += d.width;
                        rowHeight = Math.max(rowHeight, d.height);
                    }
                }
                totalWidth = Math.max(totalWidth, rowWidth);
                totalHeight += rowHeight;
                return new Dimension(totalWidth + in.left + in.right + hgap * 2, totalHeight);
            }
        }

        @Override
        public Dimension preferredLayoutSize(Container target) {
            int width = target.getWidth();
            if (width <= 0) {
                return singleRowSize(target);
            }
            return layoutSizeForWidth(target, width);
        }
    }
}
