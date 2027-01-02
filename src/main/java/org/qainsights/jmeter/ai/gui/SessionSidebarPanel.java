package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import javax.accessibility.AccessibleContext;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsHoverCard;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.ds.DsPopup;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.service.session.ConversationExporter;
import org.qainsights.jmeter.ai.service.session.SessionSummary;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/**
 * First-class collapsible Sessions sidebar for Feather Wand.
 * <p>
 * Displays persisted chat sessions grouped by Pinned and JMeter test plan,
 * with live search, workflow badges ({@code Fix}, {@code Load}, {@code SLA},
 * {@code Correlate}, {@code Lint}, {@code JTL}), Done/Archive queue, 30-day
 * soft-delete Trash recovery with inline Undo, Fork/Duplicate,
 * Link-to-current-plan, and 1-click row export. Each chat takes one line; its
 * time, message count and badges are in a card beside the row under the mouse or
 * the keyboard focus. Built strictly on the H3 design system.
 */
final class SessionSidebarPanel extends JPanel {

    static final int PREFERRED_WIDTH = 216;
    static final int MIN_WIDTH = 188;
    static final int MAX_WIDTH = 420;
    private static final int RESIZE_HANDLE_WIDTH = 6;
    static final int KEYBOARD_RESIZE_STEP = 10;
    private static final int UNDO_BANNER_TIMEOUT_MS = 8000;

    private static final DateTimeFormatter SHORT_DATE =
            DateTimeFormatter.ofPattern("MMM d").withZone(ZoneId.systemDefault());

    enum ViewMode {
        ACTIVE("Active"),
        DONE("Done"),
        TRASH("Trash");

        private final String label;

        ViewMode(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }

    enum Scope {
        ALL("All plans"),
        CURRENT_PLAN("This plan");

        private final String label;

        Scope(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }

    interface Callbacks {
        void onSelectSession(String sessionId);
        void onNewChat();
        void onTogglePin(String sessionId, boolean pinned);
        void onRenameSession(String sessionId, String newTitle);
        void onDeleteSession(String sessionId);
        default void onToggleArchive(String sessionId, boolean archived) {}
        default void onForkSession(String sessionId) {}
        default void onLinkToCurrentPlan(String sessionId) {}
        default void onExportSession(String sessionId, ConversationExporter.Format format) {}
        default void onRestoreFromTrash(String sessionId) {}
        default void onDeletePermanently(String sessionId) {}
        default void onEmptyTrash(List<String> confirmedIds) {}
    }

    /** Receives live width changes and a final notification when a drag ends. */
    interface ResizeListener {
        void sidebarResized(int width, boolean finished);
    }

    private final Callbacks callbacks;
    private final Supplier<String> livePlanKeySupplier;
    private final JLabel headingLabel;
    private final QuietButton newChatButton;
    private final PlaceholderTextField searchField;
    private final QuietButton clearSearchButton;
    private final DsField searchShell;
    private final JComboBox<ViewMode> viewCombo;
    private final SegmentedControl<ViewMode> viewControl;
    private final JComboBox<Scope> scopeCombo;
    private final SegmentedControl<Scope> scopeControl;
    private final JPanel scopeWrapper;
    private final ScrollableListPanel listContent;
    private final JScrollPane listScrollPane;
    private final JPanel undoBanner;
    private final JLabel undoLabel;
    private final Timer undoTimer;
    private final SidebarResizeHandle resizeHandle;
    private final DsHoverCard detailsCard = new DsHoverCard(this);
    private ResizeListener resizeListener;

    private List<SessionSummary> allSessions = List.of();
    private List<SessionSummary> trashedSessions = List.of();
    private String activeSessionId = "";
    private String runningSessionId = "";
    private boolean runningNeedsInput;
    private String currentTestPlanKey = "";
    private final Set<String> collapsedGroups = new HashSet<>();
    private String renamingSessionId;
    private String lastTrashedSessionId;
    private float zoomScale = 1.0f;
    private boolean searchTelemetrySent;

    SessionSidebarPanel(Callbacks callbacks) {
        this(callbacks, null);
    }

    SessionSidebarPanel(Callbacks callbacks, Supplier<String> livePlanKeySupplier) {
        super(new BorderLayout());
        this.callbacks = callbacks;
        this.livePlanKeySupplier = livePlanKeySupplier;

        setPreferredSize(new Dimension(PREFERRED_WIDTH, 0));
        setMinimumSize(new Dimension(MIN_WIDTH, 0));
        setBackground(ThemeColors.surface());
        setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, ThemeColors.separator()));

        resizeHandle = new SidebarResizeHandle();
        add(resizeHandle, BorderLayout.EAST);

        // Top section: heading + controls + search + view tabs + scope toggle
        JPanel topPanel = new JPanel();
        topPanel.setLayout(new BoxLayout(topPanel, BoxLayout.Y_AXIS));
        topPanel.setOpaque(false);
        topPanel.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2));

        JPanel titleBar = new JPanel(new BorderLayout(UiTokens.SPACE_1, 0));
        titleBar.setOpaque(false);
        titleBar.setAlignmentX(Component.LEFT_ALIGNMENT);
        titleBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, UiTokens.HEADER_CONTROL_HEIGHT));

        headingLabel = new JLabel("Chats");
        headingLabel.setFont(UiTokens.label(headingLabel.getFont()));
        headingLabel.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
        headingLabel.setBorder(BorderFactory.createEmptyBorder(0, UiTokens.SPACE_1, 0, 0));
        titleBar.add(headingLabel, BorderLayout.WEST);

        JPanel titleActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        titleActions.setOpaque(false);

        newChatButton = new QuietButton("");
        newChatButton.iconOnly(UiTokens.COMPACT_CONTROL_HEIGHT);
        newChatButton.setIcon(ActionIcons.plus(14));
        newChatButton.setToolTipText("New chat");
        newChatButton.getAccessibleContext().setAccessibleName("New chat");
        newChatButton.addActionListener(e -> {
            if (callbacks != null) {
                callbacks.onNewChat();
            }
        });
        titleActions.add(newChatButton);

        titleBar.add(titleActions, BorderLayout.EAST);

        topPanel.add(titleBar);
        topPanel.add(Box.createRigidArea(new Dimension(0, UiTokens.SPACE_2)));

        searchField = new PlaceholderTextField();
        searchField.setPlaceholder("Search chats, plans, tags\u2026");
        searchField.setFont(UiTokens.body(searchField.getFont()));
        searchField.getAccessibleContext().setAccessibleName("Search chats");
        searchField.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ESCAPE && !searchField.getText().isEmpty()) {
                    searchField.setText("");
                    e.consume();
                }
            }
        });

        clearSearchButton = new QuietButton("");
        clearSearchButton.iconOnly(20);
        clearSearchButton.setIcon(ActionIcons.close(11));
        clearSearchButton.setToolTipText("Clear search");
        clearSearchButton.getAccessibleContext().setAccessibleName("Clear search");
        clearSearchButton.setVisible(false);
        clearSearchButton.addActionListener(e -> {
            searchField.setText("");
            searchField.requestFocusInWindow();
        });

        searchShell = new DsField(searchField, clearSearchButton, UiTokens.COMPACT_CONTROL_HEIGHT);
        searchShell.setAlignmentX(Component.LEFT_ALIGNMENT);
        searchShell.setMaximumSize(new Dimension(Integer.MAX_VALUE, UiTokens.COMPACT_CONTROL_HEIGHT + 2));
        topPanel.add(searchShell);

        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { onSearchChanged(); }
            @Override public void removeUpdate(DocumentEvent e) { onSearchChanged(); }
            @Override public void changedUpdate(DocumentEvent e) { onSearchChanged(); }
        });

        viewCombo = new JComboBox<>(ViewMode.values());
        viewControl = new SegmentedControl<>(viewCombo, ViewMode::label,
                FlowLayout.LEFT, UiTokens.SPACE_2, 3, 24);
        viewCombo.addActionListener(e -> {
            syncLivePlanKey();
            updateScopeVisibility();
            rebuildList();
        });
        JPanel viewWrapper = new JPanel(new BorderLayout());
        viewWrapper.setOpaque(false);
        viewWrapper.setAlignmentX(Component.LEFT_ALIGNMENT);
        viewWrapper.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_2, 0, 0, 0));
        viewWrapper.add(viewControl, BorderLayout.WEST);
        topPanel.add(viewWrapper);

        scopeCombo = new JComboBox<>(Scope.values());
        scopeControl = new SegmentedControl<>(scopeCombo, Scope::label,
                FlowLayout.LEFT, UiTokens.SPACE_2, 3, 24);
        scopeCombo.addActionListener(e -> {
            syncLivePlanKey();
            rebuildList();
        });
        scopeWrapper = new JPanel(new BorderLayout());
        scopeWrapper.setOpaque(false);
        scopeWrapper.setAlignmentX(Component.LEFT_ALIGNMENT);
        scopeWrapper.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_1, 0, 0, 0));
        scopeWrapper.add(scopeControl, BorderLayout.WEST);
        scopeWrapper.setVisible(false);
        topPanel.add(scopeWrapper);

        add(topPanel, BorderLayout.NORTH);

        listContent = new ScrollableListPanel();
        listContent.setLayout(new BoxLayout(listContent, BoxLayout.Y_AXIS));
        listContent.setOpaque(true);
        listContent.setBackground(ThemeColors.surface());
        listContent.setBorder(BorderFactory.createEmptyBorder(
                0, UiTokens.SPACE_1, UiTokens.SPACE_2, UiTokens.SPACE_1));

        listScrollPane = new JScrollPane(listContent,
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        DsScrollPane.style(listScrollPane, false);
        listScrollPane.setBackground(ThemeColors.surface());
        listScrollPane.getViewport().setBackground(ThemeColors.surface());
        add(listScrollPane, BorderLayout.CENTER);

        // Inline undo banner for soft-deleted chats
        undoBanner = new JPanel(new BorderLayout(UiTokens.SPACE_1, 0));
        undoBanner.setOpaque(true);
        undoBanner.setBackground(ThemeColors.elevatedSurface());
        undoBanner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(
                        UiTokens.SPACE_1 + 2, UiTokens.SPACE_2, UiTokens.SPACE_1 + 2, UiTokens.SPACE_2)));
        undoLabel = new JLabel("Moved to Trash");
        undoLabel.setFont(UiTokens.caption(undoLabel.getFont()));
        undoLabel.setForeground(ThemeColors.foreground());
        undoBanner.add(undoLabel, BorderLayout.CENTER);

        DsButton undoBtn = new DsButton("Undo", DsButton.Kind.TONAL).compact();
        undoBtn.addActionListener(e -> {
            String restoreId = lastTrashedSessionId;
            hideUndoBanner();
            if (restoreId != null && callbacks != null) {
                Telemetry.record(TelemetryFeature.SESSION_RESTORE);
                callbacks.onRestoreFromTrash(restoreId);
            }
        });
        undoBanner.add(undoBtn, BorderLayout.EAST);
        undoBanner.setVisible(false);
        add(undoBanner, BorderLayout.SOUTH);

        undoTimer = new Timer(UNDO_BANNER_TIMEOUT_MS, e -> hideUndoBanner());
        undoTimer.setRepeats(false);

        rebuildList();
    }

    void setResizeListener(ResizeListener resizeListener) {
        this.resizeListener = resizeListener;
    }

    /** Sets the width without treating it as a user drag. */
    void setPreferredWidth(int width) {
        applyWidth(width, false);
    }

    private void applyWidth(int width, boolean finished) {
        int clamped = clampWidth(width);
        if (getPreferredSize().width != clamped) {
            setPreferredSize(new Dimension(clamped, 0));
            revalidate();
            repaint();
        }
        if (resizeListener != null) {
            resizeListener.sidebarResized(clamped, finished);
        }
    }

    static int clampWidth(int width) {
        return Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, width));
    }

    /** A narrow drag target on the sidebar's east edge. */
    private final class SidebarResizeHandle extends JComponent {
        private int startX;
        private int startWidth;
        private boolean dragging;
        private boolean hovered;

        SidebarResizeHandle() {
            setPreferredSize(new Dimension(RESIZE_HANDLE_WIDTH, 0));
            setFocusable(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR));
            setToolTipText("Drag or use arrow keys to resize Chats sidebar");
            getAccessibleContext().setAccessibleName("Resize Chats sidebar");
            installKeyboardResize();
            MouseAdapter mouse = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent event) { beginDrag(event); }
                @Override public void mouseDragged(MouseEvent event) { drag(event); }
                @Override public void mouseReleased(MouseEvent event) { finishDrag(event); }
                @Override public void mouseEntered(MouseEvent event) { setHovered(true); }
                @Override public void mouseExited(MouseEvent event) { setHovered(false); }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        private void installKeyboardResize() {
            bindResizeKey(KeyEvent.VK_LEFT, -KEYBOARD_RESIZE_STEP);
            bindResizeKey(KeyEvent.VK_RIGHT, KEYBOARD_RESIZE_STEP);
        }

        private void bindResizeKey(int keyCode, int delta) {
            String action = "resize" + delta;
            getInputMap().put(KeyStroke.getKeyStroke(keyCode, 0), action);
            getActionMap().put(action, new javax.swing.AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent event) {
                    int width = SessionSidebarPanel.this.getPreferredSize().width + delta;
                    applyWidth(width, true);
                }
            });
        }

        private void beginDrag(MouseEvent event) {
            if (!SwingUtilities.isLeftMouseButton(event)) {
                return;
            }
            dragging = true;
            startX = event.getXOnScreen();
            startWidth = SessionSidebarPanel.this.getPreferredSize().width;
        }

        private void drag(MouseEvent event) {
            if (dragging) {
                applyWidth(dragWidth(event), false);
            }
        }

        private void finishDrag(MouseEvent event) {
            if (!dragging) {
                return;
            }
            dragging = false;
            applyWidth(dragWidth(event), true);
            repaint();
        }

        private int dragWidth(MouseEvent event) {
            int delta = Math.round((event.getXOnScreen() - startX) / UiTokens.zoom());
            return startWidth + delta;
        }

        private void setHovered(boolean hovered) {
            if (this.hovered != hovered) {
                this.hovered = hovered;
                repaint();
            }
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (hovered || dragging) {
                graphics.setColor(ThemeColors.accent());
                graphics.fillRect(getWidth() - 2, 0, 2, getHeight());
            }
            if (isFocusOwner()) {
                graphics.setColor(ThemeColors.focusRing());
                graphics.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
            }
        }

        @Override
        public javax.accessibility.AccessibleContext getAccessibleContext() {
            if (accessibleContext == null) {
                accessibleContext = new AccessibleSidebarResizeHandle();
            }
            return accessibleContext;
        }

        private final class AccessibleSidebarResizeHandle
                extends javax.swing.JComponent.AccessibleJComponent
                implements javax.accessibility.AccessibleValue {
            @Override
            public javax.accessibility.AccessibleRole getAccessibleRole() {
                return javax.accessibility.AccessibleRole.SLIDER;
            }

            @Override
            public javax.accessibility.AccessibleValue getAccessibleValue() {
                return this;
            }

            @Override
            public Number getCurrentAccessibleValue() {
                return SessionSidebarPanel.this.getPreferredSize().width;
            }

            @Override
            public boolean setCurrentAccessibleValue(Number value) {
                if (value == null) {
                    return false;
                }
                applyWidth(value.intValue(), true);
                return true;
            }

            @Override
            public Number getMinimumAccessibleValue() {
                return MIN_WIDTH;
            }

            @Override
            public Number getMaximumAccessibleValue() {
                return MAX_WIDTH;
            }
        }
    }

    @Override
    public void removeNotify() {
        hideUndoBanner();
        detailsCard.dismiss();
        super.removeNotify();
    }

    /** Updates active/archived sessions, active highlight, and open test plan key. */
    void setSessions(List<SessionSummary> sessions, String activeId, String testPlanKey) {
        setSessions(sessions, this.trashedSessions, activeId, testPlanKey);
    }

    /** Updates active/archived sessions, trashed sessions, active highlight, and open test plan key. */
    void setSessions(List<SessionSummary> sessions, List<SessionSummary> trash,
            String activeId, String testPlanKey) {
        this.allSessions = sessions == null ? List.of() : List.copyOf(sessions);
        this.trashedSessions = trash == null ? List.of() : List.copyOf(trash);
        this.activeSessionId = activeId == null ? "" : activeId;
        this.currentTestPlanKey = testPlanKey == null ? "" : testPlanKey.trim();
        updateScopeVisibility();
        rebuildList();
    }

    /** Updates only the active session highlight without reloading from disk. */
    void setActiveSessionId(String activeId) {
        String normalized = activeId == null ? "" : activeId;
        if (!normalized.equals(this.activeSessionId)) {
            this.activeSessionId = normalized;
            rebuildList();
        }
    }

    /** Marks the session with an active background/foreground run (or clears it when null/empty). */
    void setRunningSession(String sessionId, boolean needsInput) {
        String normalized = sessionId == null ? "" : sessionId;
        if (!normalized.equals(this.runningSessionId) || needsInput != this.runningNeedsInput) {
            this.runningSessionId = normalized;
            this.runningNeedsInput = !normalized.isEmpty() && needsInput;
            rebuildList();
        }
    }

    String runningSessionId() {
        return runningSessionId;
    }

    /** Updates the active test plan key (for grouping and "This plan" scope). */
    void setCurrentTestPlanKey(String testPlanKey) {
        String normalized = testPlanKey == null ? "" : testPlanKey.trim();
        if (!normalized.equals(this.currentTestPlanKey)) {
            this.currentTestPlanKey = normalized;
            updateScopeVisibility();
            rebuildList();
        }
    }

    private void updateScopeVisibility() {
        boolean hasPlan = !this.currentTestPlanKey.isEmpty();
        boolean showScope = hasPlan && viewMode() != ViewMode.TRASH;
        scopeWrapper.setVisible(showScope);
        if (!hasPlan && scopeCombo.getSelectedItem() == Scope.CURRENT_PLAN) {
            scopeCombo.setSelectedItem(Scope.ALL);
        }
    }

    void setViewMode(ViewMode mode) {
        viewCombo.setSelectedItem(mode == null ? ViewMode.ACTIVE : mode);
    }

    ViewMode viewMode() {
        ViewMode selected = (ViewMode) viewCombo.getSelectedItem();
        return selected == null ? ViewMode.ACTIVE : selected;
    }

    /** Focuses the search field (useful when opening the sidebar via shortcut). */
    void focusSearch() {
        SwingUtilities.invokeLater(() -> {
            if (searchField.isShowing()) {
                searchField.requestFocusInWindow();
            }
        });
    }

    void setSearchText(String query) {
        searchField.setText(query == null ? "" : query);
    }

    String searchText() {
        return searchField.getText();
    }

    void setCurrentPlanOnly(boolean currentPlanOnly) {
        scopeCombo.setSelectedItem(currentPlanOnly ? Scope.CURRENT_PLAN : Scope.ALL);
    }

    boolean isCurrentPlanOnly() {
        return scopeCombo.getSelectedItem() == Scope.CURRENT_PLAN;
    }

    /** Number of rendered session rows (package-private for tests). */
    int visibleSessionCount() {
        int count = 0;
        for (Component c : listContent.getComponents()) {
            if (c instanceof SessionRowPanel || c instanceof TrashRowPanel) {
                count++;
            }
        }
        return count;
    }

    /** Ordered titles of rendered session rows (package-private for tests). */
    List<String> visibleSessionTitles() {
        List<String> titles = new ArrayList<>();
        for (Component c : listContent.getComponents()) {
            if (c instanceof SessionRowPanel row) {
                titles.add(row.summary.title());
            } else if (c instanceof TrashRowPanel row) {
                titles.add(row.summary.title());
            }
        }
        return titles;
    }

    /** Ordered list of rendered group labels (package-private for tests). */
    List<String> visibleGroupLabels() {
        List<String> labels = new ArrayList<>();
        for (Component c : listContent.getComponents()) {
            if (c instanceof GroupHeaderPanel header) {
                labels.add(header.labelText());
            }
        }
        return labels;
    }

    /** Triggers inline rename on a specific session row (package-private for tests). */
    void beginInlineRename(String sessionId) {
        this.renamingSessionId = sessionId;
        rebuildList();
    }

    void showUndoTrashBanner(String sessionId) {
        this.lastTrashedSessionId = sessionId;
        undoBanner.setVisible(true);
        undoTimer.restart();
        revalidate();
        repaint();
    }

    private void hideUndoBanner() {
        undoTimer.stop();
        lastTrashedSessionId = null;
        undoBanner.setVisible(false);
        revalidate();
        repaint();
    }

    /** Re-applies active Look & Feel colors across the sidebar. */
    void applyTheme() {
        Color surface = ThemeColors.surface();
        setBackground(surface);
        setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, ThemeColors.separator()));
        headingLabel.setForeground(ThemeColors.secondaryText(surface));
        searchShell.refreshTheme();
        viewControl.refreshTheme();
        scopeControl.refreshTheme();
        listContent.setBackground(surface);
        listScrollPane.setBackground(surface);
        listScrollPane.getViewport().setBackground(surface);
        undoBanner.setBackground(ThemeColors.elevatedSurface());
        undoBanner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(
                        UiTokens.SPACE_1 + 2, UiTokens.SPACE_2, UiTokens.SPACE_1 + 2, UiTokens.SPACE_2)));
        undoLabel.setForeground(ThemeColors.foreground());
        rebuildList();
        repaint();
    }

    /** Updates fonts when JMeter's zoom scale changes. */
    void applyZoom(float scale) {
        this.zoomScale = Math.max(0.75f, scale);
        Font base = scaledBaseFont();
        headingLabel.setFont(UiTokens.label(base));
        searchField.setFont(UiTokens.body(base));
        undoLabel.setFont(UiTokens.caption(base));
        viewControl.refreshFonts();
        scopeControl.refreshFonts();
        rebuildList();
        revalidate();
        repaint();
    }

    private Font scaledBaseFont() {
        // Enhanced UI already applied the current zoom to the font.
        Font enhanced = UiTokens.interfaceFont();
        if (enhanced != null) return enhanced;
        Font ui = UIManager.getFont("Label.font");
        if (ui == null) {
            ui = new Font(Font.DIALOG, Font.PLAIN, 12);
        }
        return ui.deriveFont(Math.max(10f, ui.getSize2D() * zoomScale));
    }

    private void onSearchChanged() {
        String text = searchField.getText();
        boolean hasQuery = text != null && !text.isBlank();
        clearSearchButton.setVisible(text != null && !text.isEmpty());
        if (hasQuery && !searchTelemetrySent) {
            searchTelemetrySent = true;
            Telemetry.record(TelemetryFeature.SESSION_SEARCH);
        } else if (!hasQuery) {
            searchTelemetrySent = false;
        }
        rebuildList();
    }

    private void rebuildList() {
        detailsCard.dismiss();
        listContent.removeAll();
        String query = searchField.getText();
        ViewMode mode = viewMode();

        if (mode == ViewMode.TRASH) {
            rebuildTrashList(query);
        } else {
            boolean currentOnly = isCurrentPlanOnly();
            boolean archivedOnly = mode == ViewMode.DONE;
            List<SessionGrouper.SessionGroup> groups = SessionGrouper.group(
                    allSessions, query, currentTestPlanKey, currentOnly, archivedOnly);

            if (groups.isEmpty()) {
                listContent.add(createEmptyState(query, currentOnly, mode));
            } else {
                boolean searching = query != null && !query.isBlank();
                for (int g = 0; g < groups.size(); g++) {
                    SessionGrouper.SessionGroup group = groups.get(g);
                    if (g > 0) {
                        listContent.add(Box.createRigidArea(new Dimension(0, UiTokens.SPACE_2)));
                    }
                    boolean collapsed = !searching && collapsedGroups.contains(group.key());
                    listContent.add(new GroupHeaderPanel(group, collapsed));
                    if (!collapsed) {
                        for (SessionSummary summary : group.sessions()) {
                            boolean running = !runningSessionId.isEmpty() && summary.id().equals(runningSessionId);
                            listContent.add(new SessionRowPanel(
                                    summary,
                                    group.pinnedGroup(),
                                    summary.id().equals(activeSessionId),
                                    summary.id().equals(renamingSessionId),
                                    running,
                                    running && runningNeedsInput));
                        }
                    }
                }
            }
        }
        listContent.add(Box.createVerticalGlue());
        listContent.revalidate();
        listContent.repaint();
    }

    private void rebuildTrashList(String query) {
        List<SessionSummary> matching = trashedSessions.stream()
                .filter(s -> s.matches(query))
                .toList();
        if (matching.isEmpty()) {
            listContent.add(createEmptyState(query, false, ViewMode.TRASH));
            return;
        }
        JPanel trashHeader = new JPanel(new BorderLayout(UiTokens.SPACE_1, 0));
        trashHeader.setOpaque(false);
        trashHeader.setAlignmentX(Component.LEFT_ALIGNMENT);
        trashHeader.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_1, UiTokens.SPACE_1, UiTokens.SPACE_2, UiTokens.SPACE_1));
        JLabel note = new JLabel("Kept for 30 days");
        note.setFont(UiTokens.caption(scaledBaseFont()));
        note.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
        trashHeader.add(note, BorderLayout.WEST);

        DsButton emptyBtn = new DsButton("Empty", DsButton.Kind.DANGER).compact();
        emptyBtn.addActionListener(e -> confirmAndEmptyTrash());
        trashHeader.add(emptyBtn, BorderLayout.EAST);
        trashHeader.setMaximumSize(new Dimension(Integer.MAX_VALUE, trashHeader.getPreferredSize().height));
        listContent.add(trashHeader);

        for (SessionSummary summary : matching) {
            listContent.add(new TrashRowPanel(summary));
        }
    }

    private JPanel createEmptyState(String query, boolean currentOnly, ViewMode mode) {
        JPanel empty = new JPanel();
        empty.setLayout(new BoxLayout(empty, BoxLayout.Y_AXIS));
        empty.setOpaque(false);
        empty.setAlignmentX(Component.LEFT_ALIGNMENT);
        empty.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_6, UiTokens.SPACE_3, UiTokens.SPACE_4, UiTokens.SPACE_3));

        Font base = scaledBaseFont();
        boolean hasQuery = query != null && !query.isBlank();
        String message;
        if (hasQuery) {
            message = "<html><center>No chats match \"" + escapeHtml(query.trim()) + "\"</center></html>";
        } else if (mode == ViewMode.TRASH) {
            message = "<html><center>Trash is empty.<br>Deleted chats stay recoverable for 30 days.</center></html>";
        } else if (mode == ViewMode.DONE) {
            message = "<html><center>No completed chats yet.<br>Mark finished chats as done to keep them archived here.</center></html>";
        } else if (currentOnly) {
            message = "<html><center>No chats for this test plan yet.</center></html>";
        } else {
            message = "<html><center>No saved chats yet.<br>Send a message to start one.</center></html>";
        }

        JLabel label = new JLabel(message, SwingConstants.CENTER);
        label.setFont(UiTokens.caption(base));
        label.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
        label.setAlignmentX(Component.CENTER_ALIGNMENT);
        empty.add(label);

        if (hasQuery || currentOnly) {
            empty.add(Box.createRigidArea(new Dimension(0, UiTokens.SPACE_2)));
            DsButton resetBtn = new DsButton(
                    hasQuery ? "Clear search" : "Show all chats",
                    DsButton.Kind.GHOST).compact();
            resetBtn.setAlignmentX(Component.CENTER_ALIGNMENT);
            resetBtn.addActionListener(e -> {
                if (hasQuery) {
                    searchField.setText("");
                } else {
                    scopeCombo.setSelectedItem(Scope.ALL);
                }
            });
            empty.add(resetBtn);
        }
        return empty;
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static String formatRelativeTime(long epochMillis, long nowMillis) {
        if (epochMillis <= 0) {
            return "";
        }
        long diff = Math.max(0L, nowMillis - epochMillis);
        if (diff < TimeUnit.MINUTES.toMillis(1)) {
            return "Just now";
        }
        if (diff < TimeUnit.HOURS.toMillis(1)) {
            return TimeUnit.MILLISECONDS.toMinutes(diff) + "m ago";
        }
        if (diff < TimeUnit.DAYS.toMillis(1)) {
            return TimeUnit.MILLISECONDS.toHours(diff) + "h ago";
        }
        if (diff < TimeUnit.DAYS.toMillis(2)) {
            return "Yesterday";
        }
        if (diff < TimeUnit.DAYS.toMillis(7)) {
            return TimeUnit.MILLISECONDS.toDays(diff) + "d ago";
        }
        return SHORT_DATE.format(Instant.ofEpochMilli(epochMillis));
    }

    private static DsPill.Tone toneForTag(String tag) {
        return switch (tag) {
            case "Fix" -> DsPill.Tone.WARNING;
            case "Load" -> DsPill.Tone.ACCENT;
            case "JTL" -> DsPill.Tone.SUCCESS;
            default -> DsPill.Tone.NEUTRAL;
        };
    }

    private void syncLivePlanKey() {
        if (livePlanKeySupplier == null) {
            return;
        }
        String live = livePlanKeySupplier.get();
        String normalized = live == null ? "" : live.trim();
        if (!normalized.equals(this.currentTestPlanKey)) {
            this.currentTestPlanKey = normalized;
            updateScopeVisibility();
        }
    }

    private static void disableHtml(JComponent component) {
        component.putClientProperty("html.disable", Boolean.TRUE);
    }

    private static void installMouseRecursive(Component component, MouseAdapter listener) {
        component.addMouseListener(listener);
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                installMouseRecursive(child, listener);
            }
        }
    }

    private final class GroupHeaderPanel extends JPanel {
        private final String labelText;
        private boolean focused;

        GroupHeaderPanel(SessionGrouper.SessionGroup group, boolean collapsed) {
            super(new BorderLayout(UiTokens.SPACE_1, 0));
            this.labelText = group.label();
            setOpaque(false);
            setFocusable(true);
            disableHtml(this);
            setAlignmentX(Component.LEFT_ALIGNMENT);
            setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_1, UiTokens.SPACE_1, UiTokens.SPACE_1, UiTokens.SPACE_1));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            getAccessibleContext().setAccessibleName(group.label() + " group");
            if (group.tooltip() != null && !group.tooltip().isEmpty()) {
                setToolTipText(group.tooltip());
            }

            Font base = scaledBaseFont();
            Color muted = ThemeColors.secondaryText(ThemeColors.surface());
            JPanel left = new JPanel();
            left.setLayout(new BoxLayout(left, BoxLayout.X_AXIS));
            left.setOpaque(false);

            JLabel chevron = new JLabel(collapsed ? ActionIcons.chevronRight(11) : ActionIcons.chevronDown(11));
            chevron.setForeground(muted);
            left.add(chevron);
            left.add(Box.createRigidArea(new Dimension(UiTokens.SPACE_1, 0)));

            if (group.pinnedGroup()) {
                JLabel pinIcon = new JLabel(ActionIcons.pinFilled(11));
                pinIcon.setForeground(ThemeColors.accent());
                left.add(pinIcon);
                left.add(Box.createRigidArea(new Dimension(UiTokens.SPACE_1, 0)));
            }

            JLabel name = new JLabel(group.label());
            disableHtml(name);
            name.setFont(UiTokens.label(base));
            name.setForeground(muted);
            left.add(name);

            if (group.currentPlan()) {
                left.add(Box.createRigidArea(new Dimension(UiTokens.SPACE_1, 0)));
                DsPill currentBadge = new DsPill("Current", DsPill.Tone.ACCENT);
                left.add(currentBadge);
            }
            add(left, BorderLayout.CENTER);

            JLabel count = new JLabel(String.valueOf(group.sessions().size()));
            count.setFont(UiTokens.caption(base));
            count.setForeground(muted);
            add(count, BorderLayout.EAST);

            setMaximumSize(new Dimension(Integer.MAX_VALUE, getPreferredSize().height));

            Runnable toggleCollapse = () -> {
                if (collapsedGroups.contains(group.key())) {
                    collapsedGroups.remove(group.key());
                } else {
                    collapsedGroups.add(group.key());
                }
                rebuildList();
            };

            installMouseRecursive(this, new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) {
                        toggleCollapse.run();
                    }
                }
            });

            addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    if (e.getKeyCode() == KeyEvent.VK_ENTER || e.getKeyCode() == KeyEvent.VK_SPACE) {
                        toggleCollapse.run();
                        e.consume();
                    }
                }
            });
            addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent e) {
                    focused = true;
                    repaint();
                }

                @Override
                public void focusLost(FocusEvent e) {
                    focused = false;
                    repaint();
                }
            });
        }

        String labelText() {
            return labelText;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (!focused) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(ThemeColors.focusRing());
                g2.draw(new RoundRectangle2D.Float(
                        1.5f, 1f, Math.max(0f, getWidth() - 3f), Math.max(0f, getHeight() - 2f),
                        UiTokens.RADIUS_SMALL, UiTokens.RADIUS_SMALL));
            } finally {
                g2.dispose();
            }
        }
    }

    /** One chat on one line. Everything but the title is in the details card and the accessible description. */
    private abstract class ChatRow extends JPanel {
        final SessionSummary summary;
        /** False when the list already names the chat's test plan above the row. */
        private final boolean namePlan;
        boolean hovered;
        /** A click, a menu or Escape closed the card, so it stays closed until the mouse comes back. */
        private boolean cardDeclined;

        ChatRow(SessionSummary summary, boolean namePlan) {
            super(new BorderLayout());
            this.summary = summary;
            this.namePlan = namePlan;
            setOpaque(false);
            disableHtml(this);
            setAlignmentX(Component.LEFT_ALIGNMENT);
            setBorder(BorderFactory.createEmptyBorder(2, UiTokens.SPACE_2, 2, UiTokens.SPACE_1));
            addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent e) {
                    if (e.getCause() == FocusEvent.Cause.TRAVERSAL_FORWARD
                            || e.getCause() == FocusEvent.Cause.TRAVERSAL_BACKWARD) {
                        scrollRectToVisible(new Rectangle(getSize()));
                        showDetails();
                    }
                }

                @Override
                public void focusLost(FocusEvent e) {
                    hideDetails();
                }
            });
            addMouseMotionListener(new MouseAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    // A short scroll closes the card but can leave the mouse on the same row.
                    if (hovered && !cardDeclined && isFocusable() && !detailsCard.isOfferedFor(ChatRow.this)) {
                        showDetails();
                    }
                }
            });
            getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "hideDetails");
            getActionMap().put("hideDetails", new AbstractAction() {
                @Override
                public boolean isEnabled() {
                    return detailsCard.isOpenFor(ChatRow.this);
                }

                @Override
                public void actionPerformed(ActionEvent event) {
                    hideDetails();
                }
            });
        }

        /** When the chat was last used, and how much is in it. Worked out on each call, so it stays current. */
        abstract String when();

        final JLabel titleLabel(Font font) {
            JLabel label = new JLabel(summary.title());
            disableHtml(label);
            label.setFont(font);
            label.setForeground(ThemeColors.foreground());
            return label;
        }

        /** Keeps the row at one height whether or not its button and badge are showing. */
        final void fixHeight() {
            int height = Math.max(UiTokens.COMPACT_CONTROL_HEIGHT, getPreferredSize().height);
            setPreferredSize(new Dimension(getPreferredSize().width, height));
            setMinimumSize(new Dimension(0, height));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
        }

        void setHovered(boolean value) {
            if (hovered == value) {
                return;
            }
            hovered = value;
            // A row that is being renamed takes no focus and already shows its whole title.
            if (hovered && isFocusable()) {
                showDetails();
            } else {
                hideDetails();
            }
            repaint();
        }

        /** Ends the hover unless the mouse only moved onto the row's own button. */
        final void mouseLeft(MouseEvent event) {
            if (!contains(SwingUtilities.convertPoint(event.getComponent(), event.getPoint(), this))) {
                setHovered(false);
            }
        }

        final void showMenu(JPopupMenu menu, Component invoker, int x, int y) {
            hideDetails();
            menu.addPopupMenuListener(new PopupMenuListener() {
                @Override
                public void popupMenuWillBecomeVisible(PopupMenuEvent event) {
                }

                @Override
                public void popupMenuWillBecomeInvisible(PopupMenuEvent event) {
                    // The menu covered the row, so the row was not told that the mouse left it.
                    SwingUtilities.invokeLater(() -> setHovered(getMousePosition(true) != null));
                }

                @Override
                public void popupMenuCanceled(PopupMenuEvent event) {
                }
            });
            menu.show(invoker, x, y);
        }

        final void showDetails() {
            cardDeclined = false;
            detailsCard.offer(this, this::details);
        }

        final void hideDetails() {
            cardDeclined = hovered;
            detailsCard.leave(this);
        }

        private DsHoverCard.Details details() {
            List<String> lines = new ArrayList<>(List.of(when()));
            if (namePlan && !summary.testPlanName().isEmpty()) {
                lines.add(summary.testPlanName());
            }
            List<DsPill> pills = new ArrayList<>();
            if (summary.archived()) {
                pills.add(new DsPill("Done", DsPill.Tone.SUCCESS));
            }
            for (String tag : summary.tags()) {
                pills.add(new DsPill(tag, toneForTag(tag)));
            }
            return new DsHoverCard.Details(scaledBaseFont(), summary.title(), lines, pills);
        }

        private String spokenDetails() {
            List<String> parts = new ArrayList<>(List.of(when().replace(" \u00B7 ", ", ")));
            if (summary.archived()) {
                parts.add("Done");
            }
            parts.addAll(summary.tags());
            if (!summary.testPlanName().isEmpty()) {
                parts.add(summary.testPlanName());
            }
            return String.join(", ", parts);
        }

        @Override
        public AccessibleContext getAccessibleContext() {
            if (accessibleContext == null) {
                accessibleContext = new AccessibleJPanel() {
                    @Override
                    public String getAccessibleDescription() {
                        return spokenDetails();
                    }
                };
            }
            return accessibleContext;
        }
    }

    private static String messageCount(SessionSummary summary) {
        return summary.turnCount() + (summary.turnCount() == 1 ? " msg" : " msgs");
    }

    /** The badge that explains why a chat is among the search results, or null when its title already does. */
    private String tagMatchingSearch(SessionSummary summary) {
        String query = searchField.getText().trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty() || summary.title().toLowerCase(Locale.ROOT).contains(query)) {
            return null;
        }
        return summary.tags().stream()
                .filter(tag -> tag.toLowerCase(Locale.ROOT).contains(query))
                .findFirst().orElse(null);
    }

    private final class SessionRowPanel extends ChatRow {
        private final boolean active;
        private final QuietButton menuButton;
        private boolean focused;

        SessionRowPanel(SessionSummary summary, boolean namePlan, boolean active, boolean renaming,
                boolean running, boolean needsInput) {
            super(summary, namePlan);
            this.active = active;
            setFocusable(!renaming);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            getAccessibleContext().setAccessibleName(
                    running ? summary.title() + (needsInput ? " (needs input)" : " (running)") : summary.title());

            Font base = scaledBaseFont();
            JComponent title;
            if (renaming) {
                JTextField renameField = createInlineRenameField(summary, base);
                title = new DsField(renameField, null, UiTokens.COMPACT_CONTROL_HEIGHT);
                // The field has a border of its own and fills the row, so the list does not shift.
                setBorder(BorderFactory.createEmptyBorder(0, UiTokens.SPACE_2, 0, UiTokens.SPACE_1));
                SwingUtilities.invokeLater(() -> {
                    renameField.requestFocusInWindow();
                    renameField.selectAll();
                });
            } else {
                title = titleLabel(active ? UiTokens.body(base).deriveFont(Font.BOLD) : UiTokens.body(base));
            }
            add(title, BorderLayout.CENTER);

            JPanel trailing = new JPanel();
            trailing.setLayout(new BoxLayout(trailing, BoxLayout.X_AXIS));
            trailing.setOpaque(false);
            DsPill badge = badge(running, needsInput);
            if (badge != null) {
                trailing.add(Box.createHorizontalStrut(UiTokens.SPACE_1));
                trailing.add(badge);
            }

            menuButton = new QuietButton("");
            menuButton.iconOnly(22);
            menuButton.setIcon(ActionIcons.more(13));
            menuButton.setToolTipText("Chat actions");
            menuButton.getAccessibleContext().setAccessibleName("Chat actions for " + summary.title());
            menuButton.addActionListener(e -> showRowMenu(menuButton, 0, menuButton.getHeight()));
            trailing.add(menuButton);
            add(trailing, BorderLayout.EAST);
            fixHeight();
            menuButton.setVisible(active);

            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    setHovered(true);
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    mouseLeft(e);
                }

                @Override
                public void mousePressed(MouseEvent e) {
                    hideDetails();
                    if (e.isPopupTrigger()) {
                        showRowMenu(e.getComponent(), e.getX(), e.getY());
                    }
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (e.isPopupTrigger()) {
                        showRowMenu(e.getComponent(), e.getX(), e.getY());
                    }
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e) || renaming) {
                        return;
                    }
                    if (e.getClickCount() == 2) {
                        beginInlineRename(summary.id());
                    } else if (e.getClickCount() == 1 && callbacks != null) {
                        Telemetry.record(TelemetryFeature.SESSION_OPEN);
                        callbacks.onSelectSession(summary.id());
                    }
                }
            };
            // The title and badge have no listeners of their own, so their mouse events arrive here.
            addMouseListener(mouse);
            menuButton.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    setHovered(true);
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    mouseLeft(e);
                }
            });

            menuButton.addFocusListener(new FocusAdapter() {
                @Override
                public void focusLost(FocusEvent e) {
                    menuButton.setVisible(active || hovered || focused || e.isTemporary());
                }
            });

            if (!renaming) {
                addKeyListener(new KeyAdapter() {
                    @Override
                    public void keyPressed(KeyEvent e) {
                        if (e.getKeyCode() == KeyEvent.VK_ENTER || e.getKeyCode() == KeyEvent.VK_SPACE) {
                            if (callbacks != null) {
                                Telemetry.record(TelemetryFeature.SESSION_OPEN);
                                callbacks.onSelectSession(summary.id());
                            }
                            e.consume();
                        } else if (e.getKeyCode() == KeyEvent.VK_F2) {
                            beginInlineRename(summary.id());
                            e.consume();
                        } else if (e.getKeyCode() == KeyEvent.VK_CONTEXT_MENU
                                || (e.getKeyCode() == KeyEvent.VK_F10 && e.isShiftDown())) {
                            showRowMenu(SessionRowPanel.this, getWidth() - UiTokens.SPACE_4, getHeight() / 2);
                            e.consume();
                        }
                    }
                });
                addFocusListener(new FocusAdapter() {
                    @Override
                    public void focusGained(FocusEvent e) {
                        focused = true;
                        menuButton.setVisible(true);
                        repaint();
                    }

                    @Override
                    public void focusLost(FocusEvent e) {
                        focused = false;
                        // Hiding the button as Tab moves to it would send the focus straight back here.
                        menuButton.setVisible(active || hovered || e.getOppositeComponent() == menuButton);
                        repaint();
                    }
                });
            }
        }

        /** The one badge a row keeps: a run in progress, or the tag that a search found. */
        private DsPill badge(boolean running, boolean needsInput) {
            if (running) {
                return needsInput
                        ? new DsPill("Needs input", DsPill.Tone.WARNING)
                        : new DsPill("Running", DsPill.Tone.ACCENT);
            }
            String tag = tagMatchingSearch(summary);
            return tag == null ? null : new DsPill(tag, toneForTag(tag));
        }

        private JTextField createInlineRenameField(SessionSummary target, Font base) {
            JTextField field = new JTextField(target.title());
            field.setFont(UiTokens.body(base));
            field.setForeground(ThemeColors.foreground());
            field.setCaretColor(ThemeColors.foreground());

            final boolean[] finished = {false};
            Runnable commit = () -> {
                if (finished[0]) {
                    return;
                }
                finished[0] = true;
                String trimmed = field.getText().trim();
                renamingSessionId = null;
                if (!trimmed.isEmpty() && !trimmed.equals(target.title()) && callbacks != null) {
                    Telemetry.record(TelemetryFeature.SESSION_RENAME);
                    callbacks.onRenameSession(target.id(), trimmed);
                } else {
                    rebuildList();
                }
            };
            Runnable cancel = () -> {
                if (finished[0]) {
                    return;
                }
                finished[0] = true;
                renamingSessionId = null;
                rebuildList();
            };
            field.addActionListener((ActionEvent e) -> commit.run());
            field.addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                        cancel.run();
                        e.consume();
                    }
                }
            });
            field.addFocusListener(new FocusAdapter() {
                @Override
                public void focusLost(FocusEvent e) {
                    commit.run();
                }
            });
            return field;
        }

        @Override
        String when() {
            String rel = formatRelativeTime(summary.updatedAt(), System.currentTimeMillis());
            return rel.isEmpty() ? messageCount(summary) : rel + " \u00B7 " + messageCount(summary);
        }

        @Override
        void setHovered(boolean value) {
            super.setHovered(value);
            menuButton.setVisible(active || hovered || focused || menuButton.isFocusOwner());
        }

        private void showRowMenu(Component invoker, int x, int y) {
            syncLivePlanKey();
            JPopupMenu popup = new JPopupMenu();

            if (!summary.archived()) {
                JMenuItem pinItem = new JMenuItem(summary.pinned() ? "Unpin chat" : "Pin chat",
                        SettingsIcon.PIN);
                pinItem.addActionListener(e -> {
                    if (callbacks != null) {
                        Telemetry.record(TelemetryFeature.SESSION_PIN);
                        callbacks.onTogglePin(summary.id(), !summary.pinned());
                    }
                });
                popup.add(pinItem);
            }

            JMenuItem archiveItem = new JMenuItem(summary.archived() ? "Restore to active" : "Mark as done",
                    SettingsIcon.RESTORE);
            archiveItem.addActionListener(e -> {
                if (callbacks != null) {
                    Telemetry.record(TelemetryFeature.SESSION_ARCHIVE);
                    callbacks.onToggleArchive(summary.id(), !summary.archived());
                }
            });
            popup.add(archiveItem);

            JMenuItem renameItem = new JMenuItem("Rename", SettingsIcon.RENAME);
            renameItem.addActionListener(e -> beginInlineRename(summary.id()));
            popup.add(renameItem);

            JMenuItem forkItem = new JMenuItem("Fork / Duplicate", SettingsIcon.FORK);
            forkItem.addActionListener(e -> {
                if (callbacks != null) {
                    Telemetry.record(TelemetryFeature.SESSION_FORK);
                    callbacks.onForkSession(summary.id());
                }
            });
            popup.add(forkItem);

            if (!currentTestPlanKey.isEmpty() && !currentTestPlanKey.equals(summary.testPlanKey())) {
                JMenuItem linkPlanItem = new JMenuItem("Link to current plan", SettingsIcon.LINK);
                linkPlanItem.addActionListener(e -> {
                    if (callbacks != null) {
                        callbacks.onLinkToCurrentPlan(summary.id());
                    }
                });
                popup.add(linkPlanItem);
            }

            popup.addSeparator();

            JMenuItem exportMd = new JMenuItem("Export as Markdown\u2026", SettingsIcon.MARKDOWN);
            exportMd.addActionListener(e -> {
                if (callbacks != null) {
                    callbacks.onExportSession(summary.id(), ConversationExporter.Format.MARKDOWN);
                }
            });
            popup.add(exportMd);

            JMenuItem exportHtml = new JMenuItem("Export as HTML\u2026", SettingsIcon.HTML);
            exportHtml.addActionListener(e -> {
                if (callbacks != null) {
                    callbacks.onExportSession(summary.id(), ConversationExporter.Format.HTML);
                }
            });
            popup.add(exportHtml);

            popup.addSeparator();

            JMenuItem deleteItem = new JMenuItem("Move to Trash", SettingsIcon.REMOVE);
            deleteItem.addActionListener(e -> {
                if (callbacks != null) {
                    Telemetry.record(TelemetryFeature.SESSION_DELETE);
                    callbacks.onDeleteSession(summary.id());
                }
            });
            popup.add(deleteItem);

            DsPopup.styleMenu(popup);
            deleteItem.setForeground(ThemeColors.danger());
            showMenu(popup, invoker, x, y);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (!active && !hovered && !focused) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                if (active || hovered) {
                    Color fill = active ? ThemeColors.selectedBackground() : ThemeColors.hoverBackground();
                    g2.setColor(fill);
                    g2.fill(new RoundRectangle2D.Float(
                            2f, 1f, Math.max(0f, getWidth() - 4f), Math.max(0f, getHeight() - 2f),
                            UiTokens.RADIUS_SMALL, UiTokens.RADIUS_SMALL));
                }
                if (focused) {
                    g2.setColor(ThemeColors.focusRing());
                    g2.draw(new RoundRectangle2D.Float(
                            2f, 1f, Math.max(0f, getWidth() - 4f), Math.max(0f, getHeight() - 2f),
                            UiTokens.RADIUS_SMALL, UiTokens.RADIUS_SMALL));
                }
            } finally {
                g2.dispose();
            }
        }
    }

    private final class TrashRowPanel extends ChatRow {
        private boolean focused;

        TrashRowPanel(SessionSummary summary) {
            super(summary, true);
            setFocusable(true);
            getAccessibleContext().setAccessibleName("Trashed chat " + summary.title());
            add(titleLabel(UiTokens.body(scaledBaseFont())), BorderLayout.CENTER);

            QuietButton moreBtn = new QuietButton("");
            moreBtn.iconOnly(22);
            moreBtn.setIcon(ActionIcons.more(13));
            moreBtn.setToolTipText("Trash actions");
            moreBtn.getAccessibleContext().setAccessibleName("Trash actions for " + summary.title());
            moreBtn.addActionListener(e -> showTrashMenu(summary, moreBtn, 0, moreBtn.getHeight()));
            add(moreBtn, BorderLayout.EAST);
            fixHeight();

            MouseAdapter mouse = new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { setHovered(true); }
                @Override public void mouseExited(MouseEvent e) { mouseLeft(e); }
                @Override public void mousePressed(MouseEvent e) {
                    hideDetails();
                    if (e.isPopupTrigger()) {
                        showTrashMenu(summary, e.getComponent(), e.getX(), e.getY());
                    }
                }
                @Override public void mouseReleased(MouseEvent e) {
                    if (e.isPopupTrigger()) {
                        showTrashMenu(summary, e.getComponent(), e.getX(), e.getY());
                    }
                }
            };
            addMouseListener(mouse);
            moreBtn.addMouseListener(mouse);
            addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    if (e.getKeyCode() == KeyEvent.VK_ENTER || e.getKeyCode() == KeyEvent.VK_SPACE) {
                        if (callbacks != null) {
                            Telemetry.record(TelemetryFeature.SESSION_RESTORE);
                            callbacks.onRestoreFromTrash(summary.id());
                        }
                        e.consume();
                    }
                }
            });
            addFocusListener(new FocusAdapter() {
                @Override public void focusGained(FocusEvent e) { focused = true; repaint(); }
                @Override public void focusLost(FocusEvent e) { focused = false; repaint(); }
            });
        }

        @Override
        String when() {
            String rel = formatRelativeTime(summary.deletedAt(), System.currentTimeMillis());
            return (rel.isEmpty() ? "Deleted" : "Deleted " + rel) + " \u00B7 " + messageCount(summary);
        }

        private void showTrashMenu(SessionSummary summary, Component invoker, int x, int y) {
            JPopupMenu popup = new JPopupMenu();
            JMenuItem restoreItem = new JMenuItem("Restore chat");
            restoreItem.addActionListener(e -> {
                if (callbacks != null) {
                    Telemetry.record(TelemetryFeature.SESSION_RESTORE);
                    callbacks.onRestoreFromTrash(summary.id());
                }
            });
            popup.add(restoreItem);

            popup.addSeparator();

            JMenuItem deleteForever = new JMenuItem("Delete permanently");
            deleteForever.addActionListener(e -> confirmPermanentDelete(summary));
            popup.add(deleteForever);

            DsPopup.styleMenu(popup);
            deleteForever.setForeground(ThemeColors.danger());
            showMenu(popup, invoker, x, y);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (!hovered && !focused) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                if (hovered) {
                    g2.setColor(ThemeColors.hoverBackground());
                    g2.fill(new RoundRectangle2D.Float(
                            2f, 1f, Math.max(0f, getWidth() - 4f), Math.max(0f, getHeight() - 2f),
                            UiTokens.RADIUS_SMALL, UiTokens.RADIUS_SMALL));
                }
                if (focused) {
                    g2.setColor(ThemeColors.focusRing());
                    g2.draw(new RoundRectangle2D.Float(
                            2f, 1f, Math.max(0f, getWidth() - 4f), Math.max(0f, getHeight() - 2f),
                            UiTokens.RADIUS_SMALL, UiTokens.RADIUS_SMALL));
                }
            } finally {
                g2.dispose();
            }
        }
    }

    private void confirmPermanentDelete(SessionSummary summary) {
        if (confirmDangerDialog("Delete permanently",
                "This chat cannot be recovered once deleted.",
                "Permanently delete <b>" + escapeHtml(summary.title()) + "</b>?",
                "Delete forever")) {
            if (callbacks != null) {
                callbacks.onDeletePermanently(summary.id());
            }
        }
    }

    private void confirmAndEmptyTrash() {
        List<String> confirmedIds = trashedSessions.stream()
                .map(SessionSummary::id)
                .toList();
        int count = confirmedIds.size();
        if (count == 0) {
            return;
        }
        String noun = count == 1 ? "1 trashed chat" : count + " trashed chats";
        if (confirmDangerDialog("Empty Trash",
                "This action cannot be undone.",
                "Permanently delete " + noun + "?",
                "Empty Trash")) {
            if (callbacks != null) {
                callbacks.onEmptyTrash(confirmedIds);
            }
        }
    }

    private boolean confirmDangerDialog(String title, String subtitle, String htmlBody, String confirmLabel) {
        Window owner = SwingUtilities.getWindowAncestor(this);
        DsDialog dialog = new DsDialog(
                owner, title, subtitle, null, true, false);
        JPanel content = new JPanel(new BorderLayout(0, UiTokens.SPACE_4));
        content.setOpaque(false);
        content.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));

        JLabel message = new JLabel("<html>" + htmlBody + "</html>");
        message.setFont(UiTokens.body(scaledBaseFont()));
        message.setForeground(ThemeColors.foreground());
        content.add(message, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        footer.setOpaque(false);
        DsButton cancel = new DsButton("Cancel", DsButton.Kind.OUTLINED).compact();
        DsButton confirm = new DsButton(confirmLabel, DsButton.Kind.DANGER).compact();
        final boolean[] confirmed = {false};
        cancel.addActionListener(e -> dialog.dispose());
        confirm.addActionListener(e -> {
            confirmed[0] = true;
            dialog.dispose();
        });
        footer.add(cancel);
        footer.add(confirm);
        content.add(footer, BorderLayout.SOUTH);

        dialog.bodyPanel().add(content, BorderLayout.CENTER);
        dialog.getRootPane().setDefaultButton(confirm);
        dialog.pack();
        int width = Math.max(360, dialog.getWidth());
        dialog.setMinimumSize(new Dimension(360, dialog.getPreferredSize().height));
        dialog.setSize(width, dialog.getHeight());
        dialog.setLocationRelativeTo(owner != null ? owner : this);
        dialog.setVisible(true);
        return confirmed[0];
    }

    private static final class ScrollableListPanel extends JPanel implements Scrollable {
        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 24;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return Math.max(24, visibleRect.height - 24);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }
}
