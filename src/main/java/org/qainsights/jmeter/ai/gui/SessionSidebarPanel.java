package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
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
import java.util.Set;
import java.util.concurrent.TimeUnit;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.ds.DsPopup;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.service.session.SessionSummary;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/**
 * First-class collapsible Sessions sidebar for Feather Wand.
 * <p>
 * Displays persisted chat sessions grouped by Pinned and JMeter test plan,
 * with live search, pin/unpin, inline rename, and delete. Built on the shared
 * H3 design system ({@link ThemeColors}, {@link UiTokens}, {@code gui/ds/*}).
 */
final class SessionSidebarPanel extends JPanel {

    static final int PREFERRED_WIDTH = 232;
    static final int MIN_WIDTH = 196;

    private static final DateTimeFormatter SHORT_DATE =
            DateTimeFormatter.ofPattern("MMM d").withZone(ZoneId.systemDefault());

    enum Scope {
        ALL("All"),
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
        void onCollapseSidebar();
    }

    private final Callbacks callbacks;
    private final java.util.function.Supplier<String> livePlanKeySupplier;
    private final JLabel headingLabel;
    private final QuietButton newChatButton;
    private final QuietButton collapseButton;
    private final PlaceholderTextField searchField;
    private final QuietButton clearSearchButton;
    private final DsField searchShell;
    private final JComboBox<Scope> scopeCombo;
    private final SegmentedControl<Scope> scopeControl;
    private final JPanel scopeWrapper;
    private final ScrollableListPanel listContent;
    private final JScrollPane listScrollPane;

    private List<SessionSummary> allSessions = List.of();
    private String activeSessionId = "";
    private String currentTestPlanKey = "";
    private final Set<String> collapsedGroups = new HashSet<>();
    private String renamingSessionId;
    private float zoomScale = 1.0f;
    private boolean searchTelemetrySent;

    SessionSidebarPanel(Callbacks callbacks) {
        this(callbacks, null);
    }

    SessionSidebarPanel(Callbacks callbacks, java.util.function.Supplier<String> livePlanKeySupplier) {
        super(new BorderLayout());
        this.callbacks = callbacks;
        this.livePlanKeySupplier = livePlanKeySupplier;

        setPreferredSize(new Dimension(PREFERRED_WIDTH, 0));
        setMinimumSize(new Dimension(MIN_WIDTH, 0));
        setBackground(ThemeColors.surface());
        setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, ThemeColors.separator()));

        // Top section: heading + controls + search + scope toggle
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

        collapseButton = new QuietButton("");
        collapseButton.iconOnly(UiTokens.COMPACT_CONTROL_HEIGHT);
        collapseButton.setIcon(ActionIcons.sidebar(14));
        collapseButton.setToolTipText("Hide sessions sidebar");
        collapseButton.getAccessibleContext().setAccessibleName("Hide sessions sidebar");
        collapseButton.addActionListener(e -> {
            if (callbacks != null) {
                callbacks.onCollapseSidebar();
            }
        });
        titleActions.add(collapseButton);
        titleBar.add(titleActions, BorderLayout.EAST);

        topPanel.add(titleBar);
        topPanel.add(Box.createRigidArea(new Dimension(0, UiTokens.SPACE_2)));

        searchField = new PlaceholderTextField();
        searchField.setPlaceholder("Search chats\u2026");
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
            @Override
            public void insertUpdate(DocumentEvent e) {
                onSearchChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                onSearchChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                onSearchChanged();
            }
        });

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
        scopeWrapper.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_2, 0, 0, 0));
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

        rebuildList();
    }

    /** Updates the session list, active session highlight, and currently open test plan key. */
    void setSessions(List<SessionSummary> sessions, String activeId, String testPlanKey) {
        this.allSessions = sessions == null ? List.of() : List.copyOf(sessions);
        this.activeSessionId = activeId == null ? "" : activeId;
        this.currentTestPlanKey = testPlanKey == null ? "" : testPlanKey.trim();
        boolean hasPlan = !this.currentTestPlanKey.isEmpty();
        scopeWrapper.setVisible(hasPlan);
        if (!hasPlan && scopeCombo.getSelectedItem() == Scope.CURRENT_PLAN) {
            scopeCombo.setSelectedItem(Scope.ALL);
        }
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

    /** Updates the active test plan key (for grouping and "This plan" scope). */
    void setCurrentTestPlanKey(String testPlanKey) {
        String normalized = testPlanKey == null ? "" : testPlanKey.trim();
        if (!normalized.equals(this.currentTestPlanKey)) {
            this.currentTestPlanKey = normalized;
            boolean hasPlan = !this.currentTestPlanKey.isEmpty();
            scopeWrapper.setVisible(hasPlan);
            if (!hasPlan && scopeCombo.getSelectedItem() == Scope.CURRENT_PLAN) {
                scopeCombo.setSelectedItem(Scope.ALL);
            }
            rebuildList();
        }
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
            if (c instanceof SessionRowPanel) {
                count++;
            }
        }
        return count;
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

    /** Re-applies active Look & Feel colors across the sidebar. */
    void applyTheme() {
        Color surface = ThemeColors.surface();
        setBackground(surface);
        setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, ThemeColors.separator()));
        headingLabel.setForeground(ThemeColors.secondaryText(surface));
        searchShell.refreshTheme();
        scopeControl.refreshTheme();
        listContent.setBackground(surface);
        listScrollPane.setBackground(surface);
        listScrollPane.getViewport().setBackground(surface);
        rebuildList();
        repaint();
    }

    /** Updates fonts when JMeter's zoom scale changes. */
    void applyZoom(float scale) {
        this.zoomScale = Math.max(0.75f, scale);
        Font base = scaledBaseFont();
        headingLabel.setFont(UiTokens.label(base));
        searchField.setFont(UiTokens.body(base));
        scopeControl.refreshFonts();
        rebuildList();
        revalidate();
        repaint();
    }

    private Font scaledBaseFont() {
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
        listContent.removeAll();
        String query = searchField.getText();
        boolean currentOnly = isCurrentPlanOnly();
        List<SessionGrouper.SessionGroup> groups = SessionGrouper.group(
                allSessions, query, currentTestPlanKey, currentOnly);

        if (groups.isEmpty()) {
            listContent.add(createEmptyState(query, currentOnly));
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
                        listContent.add(new SessionRowPanel(
                                summary,
                                summary.id().equals(activeSessionId),
                                summary.id().equals(renamingSessionId)));
                    }
                }
            }
        }
        listContent.add(Box.createVerticalGlue());
        listContent.revalidate();
        listContent.repaint();
    }

    private JPanel createEmptyState(String query, boolean currentOnly) {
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

    private void syncLivePlanKey() {
        if (livePlanKeySupplier == null) {
            return;
        }
        String live = livePlanKeySupplier.get();
        String normalized = live == null ? "" : live.trim();
        if (!normalized.equals(this.currentTestPlanKey)) {
            this.currentTestPlanKey = normalized;
            boolean hasPlan = !this.currentTestPlanKey.isEmpty();
            scopeWrapper.setVisible(hasPlan);
            if (!hasPlan && scopeCombo.getSelectedItem() == Scope.CURRENT_PLAN) {
                scopeCombo.setSelectedItem(Scope.ALL);
            }
        }
    }

    private static void disableHtml(javax.swing.JComponent component) {
        component.putClientProperty("html.disable", Boolean.TRUE);
    }

    private static void installMouseRecursive(Component component, MouseAdapter listener) {
        component.addMouseListener(listener);
        if (component instanceof java.awt.Container container) {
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

    private final class SessionRowPanel extends JPanel {
        private final SessionSummary summary;
        private final boolean active;
        private final QuietButton menuButton;
        private boolean hovered;
        private boolean focused;

        SessionRowPanel(SessionSummary summary, boolean active, boolean renaming) {
            super(new BorderLayout(UiTokens.SPACE_1, 0));
            this.summary = summary;
            this.active = active;
            setOpaque(false);
            setFocusable(!renaming);
            disableHtml(this);
            setAlignmentX(Component.LEFT_ALIGNMENT);
            setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_1 + 2, UiTokens.SPACE_2, UiTokens.SPACE_1 + 2, UiTokens.SPACE_1));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            getAccessibleContext().setAccessibleName(summary.title());

            StringBuilder tooltip = new StringBuilder(summary.title());
            if (!summary.testPlanName().isEmpty()) {
                tooltip.append(" \u2014 ").append(summary.testPlanName());
            }
            setToolTipText(tooltip.toString());

            Font base = scaledBaseFont();
            Color rowBg = active ? ThemeColors.selectedBackground() : ThemeColors.surface();
            JPanel textStack = new JPanel();
            textStack.setLayout(new BoxLayout(textStack, BoxLayout.Y_AXIS));
            textStack.setOpaque(false);

            if (renaming) {
                JTextField renameField = createInlineRenameField(summary, base);
                DsField renameShell = new DsField(renameField, null, UiTokens.COMPACT_CONTROL_HEIGHT);
                renameShell.setAlignmentX(Component.LEFT_ALIGNMENT);
                renameShell.setMaximumSize(new Dimension(Integer.MAX_VALUE, UiTokens.COMPACT_CONTROL_HEIGHT + 2));
                textStack.add(renameShell);
                SwingUtilities.invokeLater(() -> {
                    renameField.requestFocusInWindow();
                    renameField.selectAll();
                });
            } else {
                JLabel titleLabel = new JLabel(summary.title());
                disableHtml(titleLabel);
                titleLabel.setFont(active ? UiTokens.body(base).deriveFont(Font.BOLD) : UiTokens.body(base));
                titleLabel.setForeground(ThemeColors.foreground());
                titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
                textStack.add(titleLabel);
            }

            String rel = formatRelativeTime(summary.updatedAt(), System.currentTimeMillis());
            String turnsText = summary.turnCount() + (summary.turnCount() == 1 ? " msg" : " msgs");
            String meta = rel.isEmpty() ? turnsText : rel + " \u00B7 " + turnsText;
            JLabel metaLabel = new JLabel(meta);
            disableHtml(metaLabel);
            metaLabel.setFont(UiTokens.caption(base));
            metaLabel.setForeground(ThemeColors.secondaryText(rowBg));
            metaLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
            textStack.add(Box.createRigidArea(new Dimension(0, 1)));
            textStack.add(metaLabel);

            add(textStack, BorderLayout.CENTER);

            menuButton = new QuietButton("");
            menuButton.iconOnly(22);
            menuButton.setIcon(ActionIcons.more(13));
            menuButton.setToolTipText("Chat actions");
            menuButton.getAccessibleContext().setAccessibleName("Chat actions for " + summary.title());
            menuButton.setVisible(active);
            menuButton.addActionListener(e -> showRowMenu(menuButton, 0, menuButton.getHeight()));
            add(menuButton, BorderLayout.EAST);

            setMaximumSize(new Dimension(Integer.MAX_VALUE, Math.max(46, getPreferredSize().height)));

            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    setHovered(true);
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    if (!contains(SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), SessionRowPanel.this))) {
                        setHovered(false);
                    }
                }

                @Override
                public void mousePressed(MouseEvent e) {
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
            addMouseListener(mouse);
            textStack.addMouseListener(mouse);
            for (Component child : textStack.getComponents()) {
                if (!(child instanceof DsField)) {
                    child.addMouseListener(mouse);
                }
            }
            menuButton.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    setHovered(true);
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    if (!contains(SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), SessionRowPanel.this))) {
                        setHovered(false);
                    }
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
                        menuButton.setVisible(active || hovered);
                        repaint();
                    }
                });
            }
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

        private void setHovered(boolean value) {
            if (hovered != value) {
                hovered = value;
                menuButton.setVisible(active || hovered || focused);
                repaint();
            }
        }

        private void showRowMenu(Component invoker, int x, int y) {
            JPopupMenu popup = new JPopupMenu();
            JMenuItem pinItem = new JMenuItem(summary.pinned() ? "Unpin chat" : "Pin chat");
            pinItem.addActionListener(e -> {
                if (callbacks != null) {
                    Telemetry.record(TelemetryFeature.SESSION_PIN);
                    callbacks.onTogglePin(summary.id(), !summary.pinned());
                }
            });
            popup.add(pinItem);

            JMenuItem renameItem = new JMenuItem("Rename");
            renameItem.addActionListener(e -> beginInlineRename(summary.id()));
            popup.add(renameItem);

            popup.addSeparator();

            JMenuItem deleteItem = new JMenuItem("Delete");
            deleteItem.addActionListener(e -> confirmAndDelete(summary));
            popup.add(deleteItem);

            DsPopup.styleMenu(popup);
            deleteItem.setForeground(ThemeColors.danger());
            popup.show(invoker, x, y);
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

    private void confirmAndDelete(SessionSummary summary) {
        java.awt.Window owner = SwingUtilities.getWindowAncestor(this);
        org.qainsights.jmeter.ai.gui.ds.DsDialog dialog = new org.qainsights.jmeter.ai.gui.ds.DsDialog(
                owner,
                "Delete chat",
                "This action cannot be undone",
                BrandLogo.icon("featherwand", 18),
                true,
                false);
        JPanel content = new JPanel(new BorderLayout(0, UiTokens.SPACE_4));
        content.setOpaque(false);
        content.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));

        JLabel message = new JLabel("<html>Delete <b>" + escapeHtml(summary.title()) + "</b>?</html>");
        message.setFont(UiTokens.body(scaledBaseFont()));
        message.setForeground(ThemeColors.foreground());
        content.add(message, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        footer.setOpaque(false);
        DsButton cancel = new DsButton("Cancel", DsButton.Kind.OUTLINED).compact();
        DsButton delete = new DsButton("Delete", DsButton.Kind.DANGER).compact();
        final boolean[] confirmed = {false};
        cancel.addActionListener(e -> dialog.dispose());
        delete.addActionListener(e -> {
            confirmed[0] = true;
            dialog.dispose();
        });
        footer.add(cancel);
        footer.add(delete);
        content.add(footer, BorderLayout.SOUTH);

        dialog.bodyPanel().add(content, BorderLayout.CENTER);
        dialog.getRootPane().setDefaultButton(delete);
        dialog.pack();
        int width = Math.max(360, dialog.getWidth());
        dialog.setMinimumSize(new Dimension(360, dialog.getPreferredSize().height));
        dialog.setSize(width, dialog.getHeight());
        dialog.setLocationRelativeTo(owner != null ? owner : this);
        dialog.setVisible(true);

        if (confirmed[0] && callbacks != null) {
            Telemetry.record(TelemetryFeature.SESSION_DELETE);
            callbacks.onDeleteSession(summary.id());
        }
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
