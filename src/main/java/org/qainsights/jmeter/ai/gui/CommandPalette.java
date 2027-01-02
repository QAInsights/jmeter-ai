package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Point;
import java.awt.Window;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.awt.event.WindowEvent;
import java.awt.event.WindowFocusListener;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntUnaryOperator;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.Icon;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.MenuElement;
import javax.swing.ScrollPaneConstants;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/**
 * Unified searchable Command Center for Feather Wand and Apache JMeter.
 * <p>
 * Combines Feather Wand chat/settings/tool actions with SuperKey Pro capabilities:
 * JMeter element injection (with count multiplier and multi-element selection basket),
 * native JMeter GUI actions, Test Plan node navigation ({@code @}), inline {@code git ...}
 * commands with history, prefix filters ({@code +}, {@code >}, {@code @}), draggable floating
 * window with Design System dialog styles, and an opening accent border animation.
 */
final class CommandPalette extends JDialog {

    private static final Set<String> GIT_TEMPLATE_TOKENS = Set.of("<name>", "<branch>");

    enum Kind {
        FEATHER_WAND,
        JMETER_ELEMENT,
        JMETER_ACTION,
        PLAN_NODE,
        GIT,
        ASK_AI
    }

    /**
     * One runnable entry in the Command Center.
     * {@code shortcut} and {@code category} are display text and may be empty.
     */
    record Command(
            String title,
            String shortcut,
            Icon icon,
            Runnable action,
            Kind kind,
            String category,
            String aliases,
            String elementClassName,
            IntUnaryOperator elementAction,
            List<String> primaryAliases) {

        Command {
            title = title == null ? "" : title.strip();
            shortcut = shortcut == null ? "" : shortcut;
            kind = kind == null ? Kind.FEATHER_WAND : kind;
            category = category == null ? "" : category.strip();
            aliases = aliases == null ? "" : aliases.strip();
            elementClassName = elementClassName == null ? "" : elementClassName.strip();
            primaryAliases = primaryAliases == null ? List.of() : primaryAliases.stream()
                    .filter(alias -> alias != null && !alias.isBlank())
                    .map(alias -> alias.strip().toLowerCase(Locale.ROOT))
                    .toList();
        }

        Command(String title, String shortcut, Icon icon, Runnable action) {
            this(title, shortcut, icon, action, Kind.FEATHER_WAND, "", "", "", null, List.of());
        }

        static Command featherWand(String title, String shortcut, String category, String aliases,
                                   Icon icon, Runnable action) {
            return new Command(title, shortcut, icon, action, Kind.FEATHER_WAND, category, aliases, "", null,
                    List.of());
        }

        static Command element(String title, String category, String className, String aliases,
                               Icon icon, IntConsumer insertWithCount) {
            return element(title, category, className, aliases, icon, insertWithCount, List.of());
        }

        static Command element(String title, String category, String className, String aliases,
                               Icon icon, IntConsumer insertWithCount, List<String> primaryAliases) {
            IntUnaryOperator counting = insertWithCount == null ? null : count -> {
                insertWithCount.accept(count);
                return count;
            };
            return elementWithCount(title, category, className, aliases, icon, counting, primaryAliases);
        }

        static Command elementWithCount(String title, String category, String className, String aliases,
                                        Icon icon, IntUnaryOperator insertWithCount, List<String> primaryAliases) {
            Runnable defaultRun = insertWithCount == null ? null : () -> insertWithCount.applyAsInt(1);
            return new Command(title, "", icon, defaultRun, Kind.JMETER_ELEMENT, category,
                    aliases, className, insertWithCount, primaryAliases);
        }

        static Command jmeterAction(String title, String shortcut, String actionCommand,
                                    Icon icon, Runnable action) {
            return new Command(title, shortcut, icon, action, Kind.JMETER_ACTION, "JMeter",
                    actionCommand == null ? "" : actionCommand, "", null, List.of());
        }

        static Command planNode(String title, String category, String aliases, Icon icon, Runnable action) {
            return planNode(title, category, aliases, icon, action, "");
        }

        static Command planNode(String title, String category, String aliases, Icon icon, Runnable action,
                                String nodeIdentity) {
            return new Command(title, "", icon, action, Kind.PLAN_NODE, category, aliases,
                    nodeIdentity == null ? "" : nodeIdentity, null, List.of());
        }

        static Command git(String title, String description, Icon icon, Runnable action) {
            return new Command(title, "", icon, action, Kind.GIT, "Git", description, "", null, List.of());
        }

        static Command askAi(String query, Icon icon, Runnable action) {
            return new Command("Ask Feather Wand: \"" + query + "\"", "", icon, action,
                    Kind.ASK_AI, "AI", query, "", null, List.of());
        }

        boolean isElement() {
            return kind == Kind.JMETER_ELEMENT && !elementClassName.isEmpty();
        }
    }

    // The plain palette used when Super Key is off. Super Key's own width comes from
    // CommandCenterConfig.SuperKeyWidth.
    private static final int PLAIN_PALETTE_WIDTH = 440;
    private static final int MAX_VISIBLE_ROWS = 9;
    private static final int MAX_RECENT = 8;

    private static final java.util.Deque<String> RECENT_TITLES = new java.util.ArrayDeque<>();

    private record IndexedCommand(Command command, String titleLower, String aliasesLower) { }

    /** Single-event list model: swaps the entire filtered list in O(1) without N Swing relayouts. */
    private static final class FastListModel extends javax.swing.AbstractListModel<Match> {
        private List<Match> items = List.of();

        void setItems(List<Match> next) {
            int oldSize = items.size();
            int newSize = next.size();
            this.items = next;
            if (oldSize > 0) {
                fireIntervalRemoved(this, 0, oldSize - 1);
            }
            if (newSize > 0) {
                fireIntervalAdded(this, 0, newSize - 1);
            }
        }

        boolean isEmpty() {
            return items.isEmpty();
        }

        @Override
        public int getSize() {
            return items.size();
        }

        @Override
        public Match getElementAt(int index) {
            return items.get(index);
        }
    }

    private final List<Command> commands;
    private final List<IndexedCommand> indexedCommands;
    private final boolean unifiedMode;
    // Read on every open so a changed setting applies the next time Super Key opens.
    private final CommandCenterConfig.SuperKeyWidth superKeyWidth;
    private final CommandCenterConfig.OpenMode openMode;
    private final Consumer<String> askAiHandler;
    private final CommandCenterBorder rootSurface;
    private final JTextField search;
    private final JSpinner countSpinner;
    private final DsPill basketPill;
    private final Set<Command> selectedBasket = new LinkedHashSet<>();
    private final FastListModel model = new FastListModel();
    private final JList<Match> list = new JList<>(model) {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }
    };
    private final JScrollPane scroll;
    private final JLabel empty = new JLabel("No matching command");
    private final JLabel footerHint = new JLabel();
    private DsPill statsPill;

    private int lastAppliedHeight = -1;
    private Point dragOffset;
    private List<String> gitHistory;
    private int gitHistoryIndex = -1;
    private String gitDraft = "";
    private boolean explicitSelection;
    private final long openedAtNanos = System.nanoTime();

    CommandPalette(Window owner, List<Command> commands) {
        this(owner, commands, false, CommandCenterConfig.DialogStyle.SHARP,
                CommandCenterConfig.OpenMode.EXPANDED, false, null);
    }

    CommandPalette(
            Window owner,
            List<Command> commands,
            boolean unifiedMode,
            CommandCenterConfig.DialogStyle style,
            CommandCenterConfig.OpenMode openMode,
            boolean animateBorder,
            Consumer<String> askAiHandler) {
        super(owner);
        setUndecorated(true);
        this.commands = List.copyOf(commands);
        this.indexedCommands = index(this.commands);
        this.unifiedMode = unifiedMode;
        this.superKeyWidth = unifiedMode ? CommandCenterConfig.superKeyWidth() : null;
        this.openMode = openMode == null ? CommandCenterConfig.OpenMode.BLANK : openMode;
        this.askAiHandler = askAiHandler;
        this.rootSurface = new CommandCenterBorder(style, animateBorder);

        PlaceholderTextField field = new PlaceholderTextField();
        field.setPlaceholder(unifiedMode
                ? "Search elements, actions, git, or AI (+, >, @)"
                : "Search commands");
        search = field;
        search.getAccessibleContext().setAccessibleName("Search commands");
        search.setFont(UiTokens.body(search.getFont()));
        search.setBorder(BorderFactory.createEmptyBorder());
        search.setBackground(ThemeColors.popupBackground());
        search.setForeground(ThemeColors.foreground());
        search.setCaretColor(ThemeColors.accent());

        basketPill = new DsPill("", DsPill.Tone.ACCENT);
        basketPill.setVisible(false);

        countSpinner = new JSpinner(new SpinnerNumberModel(1, 1, 100, 1));
        countSpinner.setFont(UiTokens.mono(countSpinner.getFont()));
        String altHint = FeatherWandToolbar.isMac() ? "\u2325" : "Alt";
        countSpinner.setToolTipText("Copies to insert (" + altHint + "+\u2191/\u2193 or Shift+Tab)");
        countSpinner.getAccessibleContext().setAccessibleName("Copies to insert");
        Dimension spinnerSize = new Dimension(
                Math.max(76, Math.round(76 * UiTokens.zoom())), UiTokens.COMPACT_CONTROL_HEIGHT);
        countSpinner.setPreferredSize(spinnerSize);
        countSpinner.setMinimumSize(spinnerSize);
        countSpinner.setVisible(hasElements());
        if (countSpinner.getEditor() instanceof JSpinner.DefaultEditor editor) {
            javax.swing.JFormattedTextField tf = editor.getTextField();
            tf.setFont(UiTokens.mono(tf.getFont()));
            tf.setColumns(3);
            tf.setHorizontalAlignment(JTextField.CENTER);
            tf.setFocusTraversalKeysEnabled(false);
            tf.addFocusListener(new java.awt.event.FocusAdapter() {
                @Override
                public void focusGained(java.awt.event.FocusEvent e) {
                    // Defer selectAll until after JFormattedTextField's internal focus-gained reformat.
                    SwingUtilities.invokeLater(tf::selectAll);
                }
            });
            tf.addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    switch (e.getKeyCode()) {
                        case KeyEvent.VK_UP -> {
                            adjustCount(1);
                            SwingUtilities.invokeLater(tf::selectAll);
                            e.consume();
                        }
                        case KeyEvent.VK_DOWN -> {
                            adjustCount(-1);
                            SwingUtilities.invokeLater(tf::selectAll);
                            e.consume();
                        }
                        case KeyEvent.VK_ENTER -> {
                            try {
                                countSpinner.commitEdit();
                            } catch (java.text.ParseException ignored) {
                                // Keep last valid value.
                            }
                            runSelected();
                            e.consume();
                        }
                        case KeyEvent.VK_ESCAPE -> {
                            dispose();
                            e.consume();
                        }
                        case KeyEvent.VK_TAB -> {
                            if (e.isShiftDown() && focusStatsPill()) {
                                // Shift+Tab from quantity editor advances focus to the footer stats pill.
                            } else {
                                search.requestFocusInWindow();
                            }
                            e.consume();
                        }
                        default -> {
                            // Let digits/backspace edit the number normally.
                        }
                    }
                }
            });
        }

        JPanel trailingControls = new JPanel(new java.awt.GridBagLayout());
        trailingControls.setOpaque(false);
        java.awt.GridBagConstraints tc = new java.awt.GridBagConstraints();
        tc.gridy = 0;
        tc.anchor = java.awt.GridBagConstraints.CENTER;
        tc.insets = new java.awt.Insets(0, UiTokens.SPACE_2, 0, 0);
        trailingControls.add(basketPill, tc);
        if (hasElements()) {
            trailingControls.add(countSpinner, tc);
        }

        JPanel searchBar = new JPanel(new BorderLayout(UiTokens.SPACE_3, 0));
        searchBar.setOpaque(false);
        searchBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(
                        UiTokens.SPACE_3, UiTokens.SPACE_3, UiTokens.SPACE_3, UiTokens.SPACE_3)));
        searchBar.add(new JLabel(SettingsIcon.SEARCH), BorderLayout.WEST);
        searchBar.add(search, BorderLayout.CENTER);
        if (hasElements()) {
            searchBar.add(trailingControls, BorderLayout.EAST);
        }
        installDrag(searchBar);

        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                refresh();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                refresh();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                refresh();
            }
        });
        if (unifiedMode) {
            // Allow Tab to toggle multi-select basket items; Shift+Tab focuses the copies spinner.
            search.setFocusTraversalKeysEnabled(false);
            installQuantityShortcuts(search);
        }
        search.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                boolean modifier = e.isControlDown() || e.isMetaDown() || e.isAltDown();
                switch (e.getKeyCode()) {
                    case KeyEvent.VK_ENTER -> runSelected();
                    case KeyEvent.VK_ESCAPE -> dispose();
                    case KeyEvent.VK_DOWN -> {
                        if (unifiedMode && modifier && adjustCount(-1)) {
                            // Adjusted copies count via Alt/Ctrl/Cmd+Down.
                        } else if (unifiedMode && gitHistoryIndex >= 0) {
                            navigateGitHistory(false);
                        } else {
                            move(1);
                        }
                    }
                    case KeyEvent.VK_UP -> {
                        if (unifiedMode && modifier && adjustCount(1)) {
                            // Adjusted copies count via Alt/Ctrl/Cmd+Up.
                        } else if (unifiedMode && (CommandCenterGitRunner.isGitQuery(search.getText())
                                || gitHistoryIndex >= 0) && list.getSelectedIndex() <= 0) {
                            navigateGitHistory(true);
                        } else {
                            move(-1);
                        }
                    }
                    case KeyEvent.VK_EQUALS, KeyEvent.VK_PLUS, KeyEvent.VK_ADD -> {
                        if (!(unifiedMode && modifier && adjustCount(1))) {
                            return;
                        }
                    }
                    case KeyEvent.VK_MINUS, KeyEvent.VK_SUBTRACT -> {
                        if (!(unifiedMode && modifier && adjustCount(-1))) {
                            return;
                        }
                    }
                    case KeyEvent.VK_PAGE_DOWN -> move(MAX_VISIBLE_ROWS);
                    case KeyEvent.VK_PAGE_UP -> move(-MAX_VISIBLE_ROWS);
                    case KeyEvent.VK_TAB -> {
                        if (!unifiedMode) {
                            return;
                        }
                        if (e.isShiftDown()) {
                            if (!focusCountSpinner() && !focusStatsPill()) {
                                search.transferFocusBackward();
                            }
                        } else if (!toggleSelectedInBasket()) {
                            if (!focusCountSpinner() && !focusStatsPill()) {
                                search.transferFocus();
                            }
                        }
                    }
                    default -> {
                        return;
                    }
                }
                e.consume();
            }
        });

        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setFocusable(false);
        list.setBackground(ThemeColors.popupBackground());
        list.setFixedCellHeight(UiTokens.CONTROL_HEIGHT + UiTokens.SPACE_1);
        // Rows stretch to the viewport; a fixed width stops Swing measuring every match.
        list.setFixedCellWidth(1);
        list.setCellRenderer(new Row(selectedBasket));
        list.getAccessibleContext().setAccessibleName("Commands");
        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                updateElementControls();
            }
        });
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int index = list.locationToIndex(e.getPoint());
                if (SwingUtilities.isLeftMouseButton(e) && index >= 0
                        && list.getCellBounds(index, index).contains(e.getPoint())) {
                    list.setSelectedIndex(index);
                    if (unifiedMode && (e.isControlDown() || e.isMetaDown())) {
                        toggleSelectedInBasket();
                    } else {
                        explicitSelection = true;
                        runSelected();
                    }
                }
            }
        });

        empty.setFont(UiTokens.body(empty.getFont()));
        empty.setForeground(ThemeColors.secondaryText(ThemeColors.popupBackground()));
        empty.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_3, UiTokens.SPACE_3, UiTokens.SPACE_3, UiTokens.SPACE_3));

        scroll = DsScrollPane.style(new JScrollPane(list), false);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_1, 0, UiTokens.SPACE_1, 0));
        scroll.getViewport().setBackground(ThemeColors.popupBackground());

        JPanel south = new JPanel(new BorderLayout());
        south.setOpaque(false);
        south.add(empty, BorderLayout.NORTH);
        if (unifiedMode) {
            footerHint.setFont(UiTokens.caption(footerHint.getFont()));
            footerHint.setForeground(ThemeColors.secondaryText(ThemeColors.popupBackground()));
            String badge = CommandCenterStats.shared().snapshot().footerBadgeText();
            boolean showStats = !badge.isEmpty();
            footerHint.setText(showStats
                    ? "\u2191\u2193 Move \u00B7 Enter \u00B7 Tab Multi \u00B7 Esc"
                    : "\u2191\u2193 Move  \u00B7  Enter Run  \u00B7  Tab Multi  \u00B7  Shift+Tab Qty  \u00B7  Esc Close");

            JPanel footerBar = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
            footerBar.setOpaque(false);
            footerBar.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(1, 0, 0, 0, ThemeColors.separator()),
                    BorderFactory.createEmptyBorder(
                            UiTokens.SPACE_1 + 2, UiTokens.SPACE_3, UiTokens.SPACE_1 + 2, UiTokens.SPACE_3)));
            footerBar.add(footerHint, BorderLayout.CENTER);
            if (showStats) {
                statsPill = new DsPill(badge, DsPill.Tone.ACCENT);
                statsPill.setToolTipText("View Super Key time-saved stats");
                statsPill.setFocusTraversalKeysEnabled(false);
                statsPill.onClick(() -> {
                    Window ownerWindow = getOwner();
                    dispose();
                    SwingUtilities.invokeLater(() -> new CommandCenterStatsDialog(ownerWindow).setVisible(true));
                });
                statsPill.addKeyListener(new KeyAdapter() {
                    @Override
                    public void keyPressed(KeyEvent e) {
                        if (e.getKeyCode() == KeyEvent.VK_TAB) {
                            if (e.isShiftDown() && focusCountSpinner()) {
                                // Shift+Tab returns to quantity editor when active.
                            } else {
                                search.requestFocusInWindow();
                            }
                            e.consume();
                        } else if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                            dispose();
                            e.consume();
                        }
                    }
                });
                footerBar.add(statsPill, BorderLayout.EAST);
            }
            installDrag(footerBar);
            south.add(footerBar, BorderLayout.SOUTH);
        }

        rootSurface.add(searchBar, BorderLayout.NORTH);
        rootSurface.add(scroll, BorderLayout.CENTER);
        rootSurface.add(south, BorderLayout.SOUTH);
        setContentPane(rootSurface);

        if (rootSurface.requiresTransparentWindow()) {
            try {
                setBackground(new Color(0, 0, 0, 0));
            } catch (UnsupportedOperationException ignored) {
                // Per-pixel translucency unavailable on this display; keep opaque fallback.
            }
        }

        addWindowFocusListener(new WindowFocusListener() {
            @Override
            public void windowGainedFocus(WindowEvent e) {
            }

            @Override
            public void windowLostFocus(WindowEvent e) {
                dispose();
            }
        });
        refresh();
    }

    private static List<IndexedCommand> index(List<Command> cmds) {
        List<IndexedCommand> out = new ArrayList<>(cmds.size());
        for (Command c : cmds) {
            out.add(new IndexedCommand(
                    c,
                    c.title().toLowerCase(Locale.ROOT),
                    c.aliases().toLowerCase(Locale.ROOT)));
        }
        return out;
    }

    static synchronized void recordRecent(String title) {
        if (title == null || title.isBlank()) {
            return;
        }
        RECENT_TITLES.remove(title);
        RECENT_TITLES.addFirst(title);
        trimRecents();
    }

    static synchronized void recordRecent(Command command) {
        if (command == null || command.title().isBlank()) {
            return;
        }
        String key = recentKey(command);
        RECENT_TITLES.remove(key);
        RECENT_TITLES.addFirst(key);
        trimRecents();
    }

    private static void trimRecents() {
        while (RECENT_TITLES.size() > MAX_RECENT) {
            RECENT_TITLES.removeLast();
        }
    }

    private static String recentKey(Command command) {
        return command.kind() + "\u001f" + command.elementClassName()
                + "\u001f" + command.aliases() + "\u001f" + command.title();
    }

    private static boolean matchesRecentKey(String stored, Command command) {
        return stored.indexOf('\u001f') >= 0
                ? stored.equals(recentKey(command))
                : command.title().equals(stored);
    }

    static synchronized List<String> recentTitles() {
        return new ArrayList<>(RECENT_TITLES);
    }

    static synchronized void clearRecent() {
        RECENT_TITLES.clear();
    }

    /** Opens the plain palette near the top of {@code anchor}, used when Command Center is disabled. */
    static CommandPalette open(Component anchor, List<Command> commands) {
        return openUnified(anchor, commands, false, CommandCenterConfig.DialogStyle.SHARP,
                CommandCenterConfig.OpenMode.EXPANDED, false, null);
    }

    /** Opens the unified Command Center centered in JMeter with Design System styling and Pro features. */
    static CommandPalette openUnified(
            Component anchor,
            List<Command> commands,
            boolean unifiedMode,
            CommandCenterConfig.DialogStyle style,
            CommandCenterConfig.OpenMode openMode,
            boolean animateBorder,
            Consumer<String> askAiHandler) {
        Window owner = anchor instanceof Window window ? window : SwingUtilities.getWindowAncestor(anchor);
        CommandPalette palette = new CommandPalette(
                owner, commands, unifiedMode, style, openMode, animateBorder, askAiHandler);
        // Super Key sits in the middle of the JMeter window wherever it is opened from (the chat side
        // panel opens it too). The plain palette keeps following the component that opened it.
        Component placeOn = unifiedMode && owner != null ? owner : anchor;
        Point origin = placeOn != null && placeOn.isShowing() ? placeOn.getLocationOnScreen() : new Point();
        int knownPlaceWidth = placeOn != null && placeOn.getWidth() > 0 ? placeOn.getWidth() : 0;
        int width = paletteWidth(palette.superKeyWidth, UiTokens.zoom(), palette.rootSurface.extraPadding(), knownPlaceWidth);
        int anchorWidth = knownPlaceWidth > 0 ? knownPlaceWidth : width + 40;
        int anchorHeight = placeOn != null && placeOn.getHeight() > 0 ? placeOn.getHeight() : 720;
        int height = palette.getPreferredSize().height;
        palette.setSize(width, height);
        palette.lastAppliedHeight = height;
        palette.applyWindowClip();
        int x = origin.x + (anchorWidth - width) / 2;
        int y = unifiedMode
                ? origin.y + Math.max(UiTokens.SPACE_6, (anchorHeight - height) / 2)
                : origin.y + UiTokens.SPACE_8 * 2;
        palette.setLocation(x, y);
        palette.setVisible(true);
        palette.search.requestFocusInWindow();
        if (unifiedMode) {
            Telemetry.record(TelemetryFeature.COMMAND_CENTER_OPEN);
        }
        return palette;
    }

    private boolean hasElements() {
        return unifiedMode && commands.stream().anyMatch(Command::isElement);
    }

    private void installDrag(JComponent handle) {
        handle.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                dragOffset = SwingUtilities.convertPoint(handle, e.getPoint(), CommandPalette.this);
            }
        });
        handle.addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseDragged(MouseEvent e) {
                if (dragOffset == null) {
                    return;
                }
                Point screen = e.getLocationOnScreen();
                setLocation(screen.x - dragOffset.x, screen.y - dragOffset.y);
            }
        });
    }

    private void applyWindowClip() {
        if (!rootSurface.requiresTransparentWindow()) {
            return;
        }
        try {
            setShape(rootSurface.windowClip(getWidth(), getHeight()));
        } catch (UnsupportedOperationException ignored) {
            // Window shaping not supported on this graphics device.
        }
    }

    /**
     * Ranks commands for a query: title prefix, then word prefix, then substring, then alias match,
     * then letters in order. Supports prefix filters ({@code +}, {@code >}, {@code @}).
     * Ties keep the original order. A blank query returns everything.
     */
    static List<Command> filter(List<Command> commands, String query) {
        return matchesIndexed(index(commands), query).stream().map(Match::command).toList();
    }

    private record Match(Command command, int score, BitSet positions) {
    }

    private static List<Match> matchesIndexed(List<IndexedCommand> indexed, String query) {
        String raw = query == null ? "" : query.strip();
        KindScope scope = KindScope.ALL;
        if (raw.startsWith("+")) {
            scope = KindScope.ELEMENTS;
            raw = raw.substring(1).strip();
        } else if (raw.startsWith(">")) {
            scope = KindScope.ACTIONS;
            raw = raw.substring(1).strip();
        } else if (raw.startsWith("@")) {
            scope = KindScope.PLAN_AND_AT;
            raw = raw.substring(1).strip();
        }

        String needle = raw.toLowerCase(Locale.ROOT);
        List<Match> scored = new ArrayList<>();
        for (IndexedCommand entry : indexed) {
            Command command = entry.command();
            if (!scope.accepts(command)) {
                continue;
            }
            if (needle.isEmpty()) {
                scored.add(new Match(command, 0, new BitSet()));
                continue;
            }
            String title = entry.titleLower();
            BitSet positions = new BitSet();
            int score = score(title, needle, positions);
            boolean exactAlias = !entry.aliasesLower().isEmpty()
                    && containsExactToken(entry.aliasesLower(), needle);
            boolean primaryAlias = command.primaryAliases().contains(needle);
            if (title.equals(needle)) {
                score = -3;
            } else if (primaryAlias) {
                // Exact shorthand targets (for example http -> HTTP Request) outrank broader
                // title-prefix siblings such as GraphQL HTTP Request or HTTP Authorization Manager.
                score = -2;
                if (score(title, needle, new BitSet()) == 3) {
                    positions.clear();
                }
            } else if (score == Integer.MAX_VALUE && exactAlias) {
                // Broad shorthand matches (for example setUp Thread Group for tg) remain searchable
                // but must not outrank exact element names or plain title matches.
                score = 1;
                positions.clear();
            } else if (score == Integer.MAX_VALUE && !entry.aliasesLower().isEmpty()) {
                BitSet aliasBits = new BitSet();
                int aliasScore = score(entry.aliasesLower(), needle, aliasBits);
                if (aliasScore <= 2) {
                    score = aliasScore == 0 ? 1 : 2;
                    positions.clear();
                }
            }
            if (score < Integer.MAX_VALUE) {
                if (title.length() != command.title().length()) {
                    positions.clear();
                }
                scored.add(new Match(command, score, positions));
            }
        }
        scored.sort(Comparator.comparingInt(Match::score));
        return scored;
    }

    private static boolean containsExactToken(String text, String needle) {
        if (text == null || needle == null || needle.isEmpty()) {
            return false;
        }
        int at = text.indexOf(needle);
        while (at >= 0) {
            int end = at + needle.length();
            boolean startBoundary = at == 0 || !Character.isLetterOrDigit(text.charAt(at - 1));
            boolean endBoundary = end == text.length() || !Character.isLetterOrDigit(text.charAt(end));
            if (startBoundary && endBoundary) {
                return true;
            }
            at = text.indexOf(needle, at + 1);
        }
        return false;
    }

    private enum KindScope {
        ALL,
        ELEMENTS,
        ACTIONS,
        PLAN_AND_AT;

        boolean accepts(Command cmd) {
            return switch (this) {
                case ALL -> true;
                case ELEMENTS -> cmd.kind() == Kind.JMETER_ELEMENT;
                case ACTIONS -> cmd.kind() == Kind.FEATHER_WAND || cmd.kind() == Kind.JMETER_ACTION;
                case PLAN_AND_AT -> cmd.kind() == Kind.PLAN_NODE
                        || (cmd.kind() == Kind.FEATHER_WAND && cmd.title().startsWith("@"));
            };
        }
    }

    private static int score(String title, String needle, BitSet positions) {
        if (title.startsWith(needle)) {
            positions.set(0, needle.length());
            return 0;
        }
        int first = title.indexOf(needle);
        for (int at = first; at > 0; at = title.indexOf(needle, at + 1)) {
            if (!Character.isLetterOrDigit(title.charAt(at - 1))) {
                positions.set(at, at + needle.length());
                return 1;
            }
        }
        if (first >= 0) {
            positions.set(first, first + needle.length());
            return 2;
        }
        return fuzzyPositions(title, needle, positions) ? 3 : Integer.MAX_VALUE;
    }

    /**
     * Letters-in-order match: every query letter, spaces included, appears in the title in order.
     * Which titles match is decided by that plain left-to-right scan. The highlight then prefers
     * letters that start words or continue the previous match, so "http r" marks the R of a later
     * word instead of one buried mid-word when both work. Spaces are never highlighted.
     */
    private static boolean fuzzyPositions(String title, String needle, BitSet positions) {
        BitSet greedy = new BitSet();
        int next = 0;
        for (int i = 0; i < title.length() && next < needle.length(); i++) {
            if (title.charAt(i) == needle.charAt(next)) {
                greedy.set(i);
                next++;
            }
        }
        if (next < needle.length()) {
            return false;
        }
        BitSet preferred = preferredPositions(title, needle);
        positions.or(preferred != null ? preferred : greedy);
        for (int i = positions.nextSetBit(0); i >= 0; i = positions.nextSetBit(i + 1)) {
            if (Character.isWhitespace(title.charAt(i))) {
                positions.clear(i);
            }
        }
        return true;
    }

    /** Query words in order, each at a word start, as a run, or letter by letter; null if that fails. */
    private static BitSet preferredPositions(String title, String needle) {
        BitSet found = new BitSet();
        int from = 0;
        for (String word : needle.trim().split("\\s+")) {
            if (word.isEmpty()) {
                continue;
            }
            int at = wordStart(title, word, from);
            if (at < 0) {
                at = title.indexOf(word, from);
            }
            if (at >= 0) {
                found.set(at, at + word.length());
                from = at + word.length();
                continue;
            }
            int last = -2;
            for (int k = 0; k < word.length(); k++) {
                char c = word.charAt(k);
                int pick = -1;
                if (from < title.length() && title.charAt(from) == c && from == last + 1) {
                    pick = from;
                }
                if (pick < 0) {
                    pick = wordStart(title, String.valueOf(c), from);
                }
                if (pick < 0) {
                    pick = title.indexOf(c, from);
                }
                if (pick < 0) {
                    return null;
                }
                found.set(pick);
                last = pick;
                from = pick + 1;
            }
        }
        return found.isEmpty() ? null : found;
    }

    private static int wordStart(String title, String word, int from) {
        for (int at = title.indexOf(word, from); at >= 0; at = title.indexOf(word, at + 1)) {
            if (at == 0 || !Character.isLetterOrDigit(title.charAt(at - 1))) {
                return at;
            }
        }
        return -1;
    }

    /**
     * Turns a menu into commands so the palette always matches it. Submenu items are prefixed with the
     * submenu name, toggles and choices show their state, and disabled items are left out.
     */
    static List<Command> fromMenu(JPopupMenu menu) {
        List<Command> out = new ArrayList<>();
        collect(menu, "", null, out);
        return out;
    }

    private static void collect(MenuElement parent, String prefix, Icon parentIcon, List<Command> out) {
        for (MenuElement element : parent.getSubElements()) {
            if (element instanceof JPopupMenu nested) {
                collect(nested, prefix, parentIcon, out);
            }
            if (!(element instanceof JMenuItem item) || !item.isEnabled()) {
                continue;
            }
            Icon icon = item.getIcon() != null ? item.getIcon() : parentIcon;
            if (item instanceof JMenu submenu) {
                collect(submenu.getPopupMenu(), prefix + clean(submenu.getText()) + ": ", icon, out);
            } else if (item.getText() != null && !item.getText().isBlank()) {
                String title = prefix + clean(item.getText());
                if (item instanceof JCheckBoxMenuItem) {
                    title += item.isSelected() ? " (on)" : " (off)";
                } else if (item instanceof JRadioButtonMenuItem && item.isSelected()) {
                    title += " (current)";
                }
                out.add(new Command(title, "", icon, () -> item.doClick(0)));
            }
        }
    }

    private static String clean(String text) {
        String stripped = text == null ? "" : text.strip();
        return stripped.endsWith("\u2026") ? stripped.substring(0, stripped.length() - 1) : stripped;
    }

    private List<Match> recentMatches() {
        List<String> recent = recentTitles();
        if (recent.isEmpty()) {
            return List.of();
        }
        List<Match> out = new ArrayList<>();
        for (String recentKey : recent) {
            for (Command cmd : commands) {
                if (matchesRecentKey(recentKey, cmd)) {
                    out.add(new Match(cmd, 0, new BitSet()));
                    break;
                }
            }
        }
        return out;
    }

    private void refresh() {
        explicitSelection = false;
        String raw = search.getText();
        String trimmed = raw == null ? "" : raw.strip();
        List<Match> next = List.of();
        boolean collapsedLauncher = false;

        if (unifiedMode && trimmed.isEmpty()) {
            switch (openMode) {
                case BLANK -> {
                    next = List.of();
                    collapsedLauncher = true;
                }
                case RECENT -> {
                    next = recentMatches();
                    collapsedLauncher = next.isEmpty();
                }
                case EXPANDED -> next = matchesIndexed(indexedCommands, "");
            }
        } else if (unifiedMode && CommandCenterGitRunner.isGitQuery(trimmed)) {
            next = new ArrayList<>();
            for (CommandCenterGitRunner.GitSuggestion s : CommandCenterGitRunner.suggestionsFor(trimmed)) {
                Command gitCmd = Command.git(s.displayText(), s.command(), SettingsIcon.FORK,
                        () -> CommandCenterGitRunner.runAsync(getOwner(), s.command()));
                next.add(new Match(gitCmd, 0, new BitSet()));
            }
        } else {
            List<Match> results = matchesIndexed(indexedCommands, raw);
            if (unifiedMode && askAiHandler != null && trimmed.length() >= 3
                    && !trimmed.startsWith("+") && !trimmed.startsWith(">") && !trimmed.startsWith("@")
                    && (results.isEmpty() || results.size() < 4)) {
                next = new ArrayList<>(results);
                next.add(new Match(Command.askAi(trimmed, SettingsIcon.AGENT, () -> askAiHandler.accept(trimmed)),
                        10, new BitSet()));
            } else {
                next = results;
            }
        }

        model.setItems(next);
        scroll.setVisible(!collapsedLauncher);
        empty.setVisible(!collapsedLauncher && model.isEmpty());
        if (!collapsedLauncher) {
            list.setVisibleRowCount(Math.max(1, Math.min(MAX_VISIBLE_ROWS, model.getSize())));
            if (!model.isEmpty()) {
                list.setSelectedIndex(0);
                list.ensureIndexIsVisible(0);
            }
        }
        updateElementControls();
        if (isDisplayable()) {
            int nextHeight = getPreferredSize().height;
            if (nextHeight != lastAppliedHeight) {
                lastAppliedHeight = nextHeight;
                setSize(getWidth(), nextHeight);
                applyWindowClip();
            }
            validate();
        }
    }

    private void installQuantityShortcuts(JComponent target) {
        javax.swing.InputMap im = target.getInputMap(JComponent.WHEN_FOCUSED);
        javax.swing.ActionMap am = target.getActionMap();
        javax.swing.Action inc = new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                adjustCount(1);
            }
        };
        javax.swing.Action dec = new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                adjustCount(-1);
            }
        };
        javax.swing.Action focusQty = new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                focusCountSpinner();
            }
        };
        am.put("superkey.qty.inc", inc);
        am.put("superkey.qty.dec", dec);
        am.put("superkey.qty.focus", focusQty);

        int[] mods = {
                java.awt.event.InputEvent.ALT_DOWN_MASK,
                java.awt.event.InputEvent.CTRL_DOWN_MASK,
                java.awt.event.InputEvent.META_DOWN_MASK
        };
        for (int mod : mods) {
            im.put(javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_UP, mod), "superkey.qty.inc");
            im.put(javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, mod), "superkey.qty.dec");
            im.put(javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, mod), "superkey.qty.inc");
            im.put(javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, mod), "superkey.qty.dec");
        }
        im.put(javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_TAB, java.awt.event.InputEvent.SHIFT_DOWN_MASK),
                "superkey.qty.focus");
    }

    private void commitCountEdit() {
        try {
            countSpinner.commitEdit();
        } catch (java.text.ParseException ignored) {
            // Keep the last valid value when the editor text cannot be parsed.
        }
    }

    private boolean adjustCount(int delta) {
        if (!countSpinner.isVisible() || !countSpinner.isEnabled()) {
            return false;
        }
        commitCountEdit();
        int current = ((Number) countSpinner.getValue()).intValue();
        int next = Math.max(1, Math.min(100, current + delta));
        countSpinner.setValue(next);
        return true;
    }

    private boolean focusCountSpinner() {
        if (!countSpinner.isVisible() || !countSpinner.isEnabled()) {
            return false;
        }
        if (countSpinner.getEditor() instanceof JSpinner.DefaultEditor editor) {
            javax.swing.JFormattedTextField tf = editor.getTextField();
            tf.requestFocusInWindow();
            SwingUtilities.invokeLater(tf::selectAll);
            return true;
        }
        countSpinner.requestFocusInWindow();
        return true;
    }

    private boolean toggleSelectedInBasket() {
        Match match = list.getSelectedValue();
        if (match == null || !match.command().isElement()) {
            return false;
        }
        Command cmd = match.command();
        if (!selectedBasket.remove(cmd)) {
            selectedBasket.add(cmd);
        }
        updateElementControls();
        list.repaint();
        return true;
    }

    private void updateElementControls() {
        if (!hasElements()) {
            return;
        }
        int basketCount = selectedBasket.size();
        if (basketCount > 0) {
            basketPill.setText(basketCount + " selected");
            basketPill.setVisible(true);
            countSpinner.setEnabled(true);
            return;
        }
        basketPill.setVisible(false);
        Match selected = list.getSelectedValue();
        countSpinner.setEnabled(selected != null && selected.command().isElement());
    }

    private void navigateGitHistory(boolean older) {
        if (gitHistory == null) {
            gitHistory = CommandCenterGitRunner.history();
            if (gitHistory.isEmpty()) {
                return;
            }
            gitHistoryIndex = -1;
            gitDraft = search.getText();
        }
        if (older) {
            if (gitHistoryIndex < gitHistory.size() - 1) {
                gitHistoryIndex++;
                search.setText(gitHistory.get(gitHistoryIndex));
            }
        } else if (gitHistoryIndex > 0) {
            gitHistoryIndex--;
            search.setText(gitHistory.get(gitHistoryIndex));
        } else if (gitHistoryIndex == 0) {
            gitHistoryIndex = -1;
            search.setText(gitDraft);
            gitHistory = null;
        }
    }

    private void move(int delta) {
        if (model.isEmpty()) {
            return;
        }
        int index = Math.max(0, Math.min(model.getSize() - 1, list.getSelectedIndex() + delta));
        list.setSelectedIndex(index);
        list.ensureIndexIsVisible(index);
        explicitSelection = true;
    }

    /**
     * Resolves what to do when activating a Git suggestion row:
     * returns the concrete command to run, or {@code null} if the suggestion is a template with
     * placeholders that should be inserted into the search box for editing.
     */
    static String resolveGitCommand(String typed, Command selectedCommand) {
        return resolveGitCommand(typed, selectedCommand, false);
    }

    static String resolveGitCommand(String typed, Command selectedCommand, boolean explicitChoice) {
        if (selectedCommand != null && selectedCommand.kind() == Kind.GIT) {
            String candidate = selectedCommand.aliases();
            if (explicitChoice) {
                if (isGitTemplate(candidate)) {
                    return null;
                }
                if (!candidate.isEmpty()) {
                    return candidate;
                }
            } else if (!candidate.isEmpty()) {
                List<String> typedTokens = CommandCenterGitRunner.tokenize(typed);
                List<String> candTokens = CommandCenterGitRunner.tokenize(candidate);
                if (typedTokens.size() == 1) {
                    return isGitTemplate(candidate) ? null : candidate;
                }
                if (typedTokens.size() == 2 && candTokens.size() >= 2) {
                    String typedSub = typedTokens.get(1).toLowerCase(Locale.ROOT);
                    String candSub = candTokens.get(1).toLowerCase(Locale.ROOT);
                    if (isGitTemplate(candidate) && candSub.startsWith(typedSub)) {
                        return null;
                    }
                    if (candSub.startsWith(typedSub) && candSub.length() > typedSub.length()) {
                        return candidate;
                    }
                }
            }
        }
        if (isGitTemplate(typed)) {
            return null;
        }
        return typed;
    }

    static boolean isGitTemplate(String command) {
        if (command == null) {
            return false;
        }
        for (String token : CommandCenterGitRunner.tokenize(command)) {
            if (GIT_TEMPLATE_TOKENS.contains(token)) {
                return true;
            }
        }
        return command.contains("\"message\"");
    }

    private void runSelected() {
        commitCountEdit();
        int copies = ((Number) countSpinner.getValue()).intValue();
        long elapsedMs = Math.max(1L, (System.nanoTime() - openedAtNanos) / 1_000_000L);
        String typed = search.getText() == null ? "" : search.getText().strip();
        Match selected = list.getSelectedValue();

        // Git command execution: run concrete selected suggestion, or insert template for editing.
        if (unifiedMode && CommandCenterGitRunner.isGitQuery(typed)) {
            Command selectedCmd = selected != null ? selected.command() : null;
            String toRun = resolveGitCommand(typed, selectedCmd, explicitSelection);
            if (toRun == null && selectedCmd != null) {
                search.setText(selectedCmd.aliases());
                search.setCaretPosition(search.getText().length());
                search.requestFocusInWindow();
                return;
            }
            if (toRun != null && toRun.toLowerCase(Locale.ROOT).startsWith("git ") && toRun.length() > 4) {
                dispose();
                SwingUtilities.invokeLater(() -> CommandCenterGitRunner.runAsync(
                        getOwner(),
                        toRun,
                        result -> {
                            if (result != null && result.success()) {
                                CommandCenterStats.shared().record(
                                        CommandCenterStats.Category.GIT, 1, elapsedMs);
                            }
                        }));
                return;
            }
        }

        // Pro multi-element basket insertion
        if (shouldInsertBasket(unifiedMode, selectedBasket.size(),
                selected != null ? selected.command() : null)) {
            selectedBasket.forEach(CommandPalette::recordRecent);
            List<String> classNames = selectedBasket.stream()
                    .map(Command::elementClassName)
                    .filter(s -> !s.isEmpty())
                    .toList();
            dispose();
            if (!classNames.isEmpty()) {
                SwingUtilities.invokeLater(() -> {
                    int inserted = CommandCenterInjector.injectBatchCount(classNames, copies);
                    if (inserted > 0) {
                        CommandCenterStats.shared().record(
                                CommandCenterStats.Category.ELEMENTS, inserted, elapsedMs);
                    }
                });
            }
            return;
        }

        if (selected == null) {
            return;
        }
        Command command = selected.command();
        if (unifiedMode && command.kind() != Kind.ASK_AI) {
            recordRecent(command);
        }
        dispose();
        if (command.isElement() && command.elementAction() != null) {
            SwingUtilities.invokeLater(() -> {
                int inserted = command.elementAction().applyAsInt(copies);
                if (unifiedMode && inserted > 0) {
                    CommandCenterStats.shared().record(
                            CommandCenterStats.Category.ELEMENTS, inserted, elapsedMs);
                }
            });
        } else if (command.action() != null) {
            if (unifiedMode && !"Super Key: Time Saved Stats".equals(command.title())) {
                CommandCenterStats.shared().record(
                        CommandCenterStats.Category.fromKind(command.kind()), 1, elapsedMs);
            }
            if (unifiedMode && command.kind() == Kind.JMETER_ACTION) {
                Telemetry.record(TelemetryFeature.COMMAND_CENTER_RUN_ACTION);
            }
            SwingUtilities.invokeLater(command.action());
        }
    }

    static boolean shouldInsertBasket(boolean unifiedMode, int basketSize, Command selected) {
        return unifiedMode && basketSize > 0 && (selected == null || selected.isElement());
    }

    List<Command> visibleCommands() {
        List<Command> out = new ArrayList<>();
        for (int i = 0; i < model.getSize(); i++) {
            out.add(model.getElementAt(i).command());
        }
        return out;
    }

    Set<Command> selectedBasket() {
        return Set.copyOf(selectedBasket);
    }

    JSpinner countSpinner() {
        return countSpinner;
    }

    JTextField searchField() {
        return search;
    }

    DsPill statsPill() {
        return statsPill;
    }

    private boolean focusStatsPill() {
        if (statsPill != null && statsPill.isVisible() && statsPill.isFocusable()) {
            statsPill.requestFocusInWindow();
            return true;
        }
        return false;
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension size = super.getPreferredSize();
        int width = isDisplayable() && getWidth() > 0
                ? getWidth()
                : paletteWidth(superKeyWidth, UiTokens.zoom(), rootSurface.extraPadding(), 0);
        return new Dimension(width, size.height);
    }

    /**
     * Window width for the palette: the base width scaled by the interface zoom, held to the
     * size's own limit for Super Key, and kept {@code UiTokens.SPACE_4} inside each side of the
     * JMeter window (never below 300 px). A {@code null} size means the plain palette, and an
     * {@code anchorWidth} of 0 means the window is unknown.
     */
    static int paletteWidth(CommandCenterConfig.SuperKeyWidth size, float zoom, int extraPadding, int anchorWidth) {
        int base = size != null ? size.basePixels : PLAIN_PALETTE_WIDTH;
        int width = Math.round(base * zoom) + extraPadding;
        if (size != null) {
            width = Math.min(width, size.maxPixels() + extraPadding);
        }
        if (anchorWidth > 0) {
            width = Math.min(width, Math.max(300, anchorWidth - 2 * UiTokens.SPACE_4));
        }
        return width;
    }

    /**
     * Row title that paints the whole line as one laid-out line (TextRendering.Line), with matched
     * letters in bold accent. Painting the highlighted and plain parts separately, each at a width
     * measured beforehand, put every later part in the wrong place (spaces vanished and gaps opened
     * after highlights), so the width used for layout is now the width that gets painted.
     */
    static final class HighlightedLabel extends JLabel {
        private BitSet highlightPositions = new BitSet();
        private org.qainsights.jmeter.ai.gui.theme.TextRendering.Line cachedLayout;
        private String cachedText;
        private java.awt.Font cachedFont;
        private Color cachedForeground;
        private Color cachedAccent;
        private BitSet cachedPositions;
        private Object cachedAntialiasing;

        HighlightedLabel() {
            // Never parse HTML in row titles (prevents BasicHTML glyph overlap and XSS on untrusted plan names).
            putClientProperty("html.disable", Boolean.TRUE);
        }

        void setHighlightPositions(BitSet positions) {
            BitSet next = positions == null ? new BitSet() : (BitSet) positions.clone();
            String text = getText();
            if (text != null) {
                // Spaces carry no match, and a bold space only changes the word gap.
                for (int i = next.nextSetBit(0); i >= 0 && i < text.length(); i = next.nextSetBit(i + 1)) {
                    if (Character.isWhitespace(text.charAt(i))) {
                        next.clear(i);
                    }
                }
            }
            this.highlightPositions = next;
        }

        BitSet highlightPositions() {
            return (BitSet) highlightPositions.clone();
        }

        /** The laid-out title, or {@code null} for an empty one. Shared by sizing and painting. */
        org.qainsights.jmeter.ai.gui.theme.TextRendering.Line titleLayout() {
            String text = getText();
            if (text == null || text.isEmpty() || getFont() == null) {
                return null;
            }
            java.awt.Font font = getFont();
            Color foreground = getForeground();
            Color accent = ThemeColors.accentText(getParent() == null
                    ? ThemeColors.popupBackground() : getParent().getBackground());
            Object antialiasing = org.qainsights.jmeter.ai.gui.theme.TextRendering.desktopTextAntialiasing();
            if (cachedLayout != null && text.equals(cachedText) && font.equals(cachedFont)
                    && java.util.Objects.equals(foreground, cachedForeground)
                    && java.util.Objects.equals(accent, cachedAccent)
                    && highlightPositions.equals(cachedPositions) && antialiasing == cachedAntialiasing) {
                return cachedLayout;
            }
            java.awt.Font bold = font.deriveFont(java.awt.Font.BOLD);
            cachedLayout = org.qainsights.jmeter.ai.gui.theme.TextRendering.line(
                    text, font, foreground, highlightPositions, bold, accent);
            cachedText = text;
            cachedFont = font;
            cachedForeground = foreground;
            cachedAccent = accent;
            cachedPositions = (BitSet) highlightPositions.clone();
            cachedAntialiasing = antialiasing;
            return cachedLayout;
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension base = super.getPreferredSize();
            if (isPreferredSizeSet()) {
                return base;
            }
            String text = getText();
            org.qainsights.jmeter.ai.gui.theme.TextRendering.Line layout = titleLayout();
            if (layout == null) {
                return base;
            }
            // Swap Swing's plain text width for the width that is actually painted.
            int swingWidth = SwingUtilities.computeStringWidth(getFontMetrics(getFont()), text);
            int paintedWidth = (int) Math.ceil(layout.advance());
            return new Dimension(Math.max(0, base.width - swingWidth + paintedWidth), base.height);
        }

        @Override
        protected void paintComponent(java.awt.Graphics g) {
            String text = getText();
            org.qainsights.jmeter.ai.gui.theme.TextRendering.Line layout = titleLayout();
            if (layout == null || getHorizontalAlignment() == CENTER || getHorizontalAlignment() == RIGHT
                    || getHorizontalAlignment() == TRAILING) {
                super.paintComponent(g);
                return;
            }
            java.awt.Insets insets = getInsets();
            java.awt.Rectangle viewR = new java.awt.Rectangle(
                    insets.left, insets.top,
                    Math.max(0, getWidth() - insets.left - insets.right),
                    Math.max(0, getHeight() - insets.top - insets.bottom));
            java.awt.Rectangle iconR = new java.awt.Rectangle();
            java.awt.Rectangle textR = new java.awt.Rectangle();
            java.awt.FontMetrics fm = getFontMetrics(getFont());
            SwingUtilities.layoutCompoundLabel(
                    this, fm, text, getIcon(),
                    getVerticalAlignment(), getHorizontalAlignment(),
                    getVerticalTextPosition(), getHorizontalTextPosition(),
                    viewR, iconR, textR, getIconTextGap());

            // Too long for the row: let Swing draw its single-line ellipsis instead.
            float available = viewR.x + viewR.width - textR.x;
            if (layout.advance() > available + 0.5f) {
                super.paintComponent(g);
                return;
            }

            java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
            try {
                if (isOpaque()) {
                    g2.setColor(getBackground());
                    g2.fillRect(0, 0, getWidth(), getHeight());
                }
                if (getIcon() != null) {
                    getIcon().paintIcon(this, g2, iconR.x, iconR.y);
                }
                // Same baseline Swing uses for plain labels, so highlighted and plain rows line up.
                layout.draw(g2, textR.x, textR.y + fm.getAscent());
            } finally {
                g2.dispose();
            }
        }
    }

    private static final class Row extends JPanel implements ListCellRenderer<Match> {
        private final HighlightedLabel title = new HighlightedLabel();
        private final DsPill keycap = new DsPill("", DsPill.Tone.NEUTRAL).monoFont();
        private final DsPill categoryPill = new DsPill("", DsPill.Tone.NEUTRAL);
        private final Set<Command> basket;

        Row(Set<Command> basket) {
            super(new BorderLayout(UiTokens.SPACE_3, 0));
            this.basket = basket;
            setBorder(BorderFactory.createEmptyBorder(0, UiTokens.SPACE_3, 0, UiTokens.SPACE_3));
            title.setFont(UiTokens.body(title.getFont()));
            title.setIconTextGap(UiTokens.SPACE_3);
            add(title, BorderLayout.CENTER);

            // GridBagLayout vertically centers both pills cleanly in every row, with keycap left of category.
            JPanel trailing = new JPanel(new java.awt.GridBagLayout());
            trailing.setOpaque(false);
            java.awt.GridBagConstraints gbc = new java.awt.GridBagConstraints();
            gbc.gridy = 0;
            gbc.anchor = java.awt.GridBagConstraints.CENTER;
            gbc.insets = new java.awt.Insets(0, UiTokens.SPACE_2, 0, 0);
            trailing.add(keycap, gbc);
            trailing.add(categoryPill, gbc);
            add(trailing, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(
                JList<? extends Match> list, Match match, int index, boolean selected, boolean focused) {
            Command value = match.command();
            boolean inBasket = basket.contains(value);
            title.setIcon(value.icon());
            title.setText(inBasket ? "\u2713 " + value.title() : value.title());
            Color background = selected ? ThemeColors.selectedBackground() : ThemeColors.popupBackground();
            title.setForeground(inBasket ? ThemeColors.accentText(background) : ThemeColors.foreground());

            boolean useHighlight = !inBasket && !match.positions().isEmpty();
            title.setHighlightPositions(useHighlight ? match.positions() : null);

            keycap.setText(value.shortcut());
            keycap.setVisible(!value.shortcut().isEmpty());

            boolean showCategory = !value.category().isEmpty();
            categoryPill.setText(value.category());
            categoryPill.setTone(toneFor(value.kind()));
            categoryPill.setVisible(showCategory);

            if (useHighlight && list.getWidth() > 0 && getPreferredSize().width > list.getWidth()) {
                title.setHighlightPositions(null);
            }
            getAccessibleContext().setAccessibleName(
                    value.shortcut().isEmpty() ? value.title() : value.title() + ", " + value.shortcut());
            setBackground(background);
            return this;
        }

        private static DsPill.Tone toneFor(Kind kind) {
            return switch (kind) {
                case JMETER_ELEMENT -> DsPill.Tone.SUCCESS;
                case JMETER_ACTION -> DsPill.Tone.NEUTRAL;
                case PLAN_NODE -> DsPill.Tone.WARNING;
                case GIT, ASK_AI -> DsPill.Tone.ACCENT;
                case FEATHER_WAND -> DsPill.Tone.NEUTRAL;
            };
        }
    }
}
