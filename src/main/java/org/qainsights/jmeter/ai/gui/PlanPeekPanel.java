package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.CardLayout;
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
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.awt.geom.RoundRectangle2D;
import java.beans.PropertyChangeListener;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.InputMap;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.TreeModelEvent;
import javax.swing.event.TreeModelListener;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.plaf.basic.BasicTreeUI;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreeCellRenderer;
import javax.swing.tree.TreePath;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.JMeterGUIComponent;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.qainsights.jmeter.ai.agent.jmeter.JMeterTreeMutator;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Kind;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeChange;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.PathEntry;
import org.qainsights.jmeter.ai.agent.jmeter.PlanPreview;
import org.qainsights.jmeter.ai.gui.PlanPeekInspectorCards.ChangesDetailRow;
import org.qainsights.jmeter.ai.gui.PlanPeekInspectorCards.CodeBlockCard;
import org.qainsights.jmeter.ai.gui.PlanPeekInspectorCards.DefinesCard;
import org.qainsights.jmeter.ai.gui.PlanPeekInspectorCards.DetailRow;
import org.qainsights.jmeter.ai.gui.PlanPeekInspectorCards.ExtractorsCard;
import org.qainsights.jmeter.ai.gui.PlanPeekInspectorCards.InspectorHeaderCard;
import org.qainsights.jmeter.ai.gui.PlanPeekInspectorCards.KeyValueCard;
import org.qainsights.jmeter.ai.gui.PlanPeekInspectorCards.MeasurableCard;
import org.qainsights.jmeter.ai.gui.PlanPeekInspectorCards.RequestDetailRow;
import org.qainsights.jmeter.ai.gui.PlanPeekInspectorCards.VariablesDetailRow;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCard;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.ds.DsPopup;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.gui.theme.TextRendering;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.intellisense.ElementMention;
import org.qainsights.jmeter.ai.intellisense.JMeterElementIntellisenseProvider;

final class PlanPeekPanel extends JPanel {
    private static final int MIN_WIDTH = 200;
    private static final int PREFERRED_MIN_WIDTH = 240;
    private static final int MAX_WIDTH = 380;
    private static final int MAX_RESIZE_WIDTH = 560;
    private static final int MARKER_WIDTH = UiTokens.SPACE_4;
    private static final int SPLITTER_HEIGHT = 6;
    private static final int MIN_DETAILS_HEIGHT = 96;
    private static final int MIN_TREE_HEIGHT = 120;
    private static final int MAX_NAV_HISTORY = 16;
    private static final String CARD_TREE = "tree";
    private static final String CARD_EMPTY = "empty";

    private final Runnable closeAction;
    private final Runnable switchWorkspaceView;
    private final Runnable focusComposer;
    private final IntSupplier reservedWidth;
    private final JTree tree = new JTree(emptyTreeModel()) {
        @Override
        public void updateUI() {
            super.updateUI();
            if (getUI() instanceof BasicTreeUI treeUI) {
                treeUI.setLeftChildIndent(UiTokens.SPACE_2);
                treeUI.setRightChildIndent(UiTokens.SPACE_2);
            }
        }
    };
    private final EllipsizedLabel title = new EllipsizedLabel();
    private final JLabel livePlan = new JLabel("Live plan · includes unsaved edits");
    private final JLabel placeholder = new JLabel("Select an element to view details.");
    private final JLabel emptyLabel = new JLabel("No matching elements");
    private final DsButton emptyClearButton = new DsButton("Clear search", DsButton.Kind.GHOST).compact();
    private final CardLayout treeCards = new CardLayout();
    private final JPanel treeArea = new JPanel(treeCards);
    private final VerticalSplitter verticalSplitter = new VerticalSplitter();
    private final DetailsContentPanel details = new DetailsContentPanel();
    private final JPanel content = new JPanel();
    private final DsPill changesPill = new DsPill("", DsPill.Tone.WARNING);
    private final InspectorHeaderCard inspectorHeader =
            new InspectorHeaderCard(this::navigateBack, this::copyableAllProperties);
    private final DetailRow reviewNoticeRow = new DetailRow("Review");
    private final ChangesDetailRow changesRow = new ChangesDetailRow();
    private final DetailRow movedToRow = new DetailRow("Moved to");
    private final DetailRow typeRow = new DetailRow("Type");
    private final RequestDetailRow requestRow = new RequestDetailRow();
    private final DetailRow assertionsRow = new DetailRow("Assertions");
    private final ExtractorsCard extractorsRow = new ExtractorsCard();
    private final DefinesCard definesRow = new DefinesCard();
    private final VariablesDetailRow variablesRow = new VariablesDetailRow();
    private final List<MeasurableCard> dynamicCards = new ArrayList<>();
    private final JScrollPane detailsScroll;
    private final QuietButton pinButton = new QuietButton("").iconOnly(UiTokens.ICON_BUTTON_SIZE);
    private final QuietButton searchButton = new QuietButton("").iconOnly(UiTokens.ICON_BUTTON_SIZE);
    private final QuietButton closeButton = new QuietButton("").iconOnly(UiTokens.ICON_BUTTON_SIZE);
    private final DsButton editButton = new DsButton("Edit in IDE", DsButton.Kind.OUTLINED).compact();
    private final CopyButton footerCopyButton = CopyButton.compactIcon(
            UiTokens.MESSAGE_ACTION_SIZE,
            UiTokens.MESSAGE_ACTION_ICON_SIZE,
            "Copy URL or element path",
            "Copy URL or element path",
            this::selectedCopyText);

    private final JTextField searchField = new JTextField();
    private final JLabel matchCount = new JLabel();
    private final QuietButton prevMatchButton =
            iconButton("Previous match (Shift+Enter)", ActionIcons.chevronUp(UiTokens.MESSAGE_ACTION_ICON_SIZE));
    private final QuietButton nextMatchButton =
            iconButton("Next match (Enter)", ActionIcons.chevronDown(UiTokens.MESSAGE_ACTION_ICON_SIZE));
    private final QuietButton clearSearchButton =
            iconButton("Close search (Esc)", ActionIcons.close(UiTokens.MESSAGE_ACTION_ICON_SIZE));
    private final QuietButton expandAllButton =
            iconButton("Expand all", ActionIcons.expandAll(UiTokens.MESSAGE_ACTION_ICON_SIZE));
    private final QuietButton collapseAllButton =
            iconButton("Collapse all", ActionIcons.collapseAll(UiTokens.MESSAGE_ACTION_ICON_SIZE));
    private final DsPill allChip = new DsPill("All", DsPill.Tone.ACCENT);
    private final DsPill requestsChip = new DsPill("Requests", DsPill.Tone.NEUTRAL);
    private final DsPill warningsChip = new DsPill("Warnings", DsPill.Tone.NEUTRAL).withStatusDot(true);
    private final DsPill changesChip = new DsPill("Changes", DsPill.Tone.NEUTRAL).withStatusDot(true);
    private final JLabel censusLabel = new JLabel("");
    private final DsPill warningFooter = new DsPill("", DsPill.Tone.WARNING).withStatusDot(true);
    private final WidthResizeHandle resizeHandle = new WidthResizeHandle();

    private final Deque<JMeterTreeNode> navHistory = new ArrayDeque<>();
    private final List<TreePath> matchPaths = new ArrayList<>();
    private final Set<Object> savedExpandedNodes = Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean hasSavedExpansion;
    private String searchQuery = "";
    private String activeFilter = "all";
    private int matchCursor = -1;
    private TreePath hoverPath;
    private Consumer<String> mentionHandler;
    private Consumer<ElementMention> elementMentionHandler;
    private int userWidth;
    private int userDetailsHeight;
    private Font currentBaseFont;

    private JMeterTreeNode activeAgentNode;
    private float activityPulsePhase;
    private final Timer activityTimer = new Timer(50, event -> {
        activityPulsePhase = (activityPulsePhase + 0.14f) % (float) (Math.PI * 2.0);
        if (activeAgentNode != null) {
            tree.repaint();
        }
    });

    private final TreeModelListener modelListener = new TreeModelListener() {
        @Override
        public void treeNodesChanged(TreeModelEvent event) {
            refreshFromLiveModel();
        }

        @Override
        public void treeNodesInserted(TreeModelEvent event) {
            refreshFromLiveModel();
        }

        @Override
        public void treeNodesRemoved(TreeModelEvent event) {
            refreshFromLiveModel();
        }

        @Override
        public void treeStructureChanged(TreeModelEvent event) {
            rootNode = boundModel.getRoot() instanceof JMeterTreeNode root ? root : null;
            refreshFromLiveModel();
        }
    };
    private final PropertyChangeListener themeListener = event -> SwingUtilities.invokeLater(this::refreshTheme);

    private JMeterTreeModel boundModel;
    private JMeterTreeNode rootNode;
    private JMeterTreeNode selectedNode;
    private PlanPeekChanges.PeekRow selectedRow;
    private PlanPreview preview;
    private DefaultTreeModel overlayModel;
    private DefaultTreeModel filteredModel;
    private Container widthParent;
    private boolean pinned;
    private List<Object> appliedTheme;
    private JPanel searchRow;
    private boolean applyingModel;
    private final ComponentAdapter parentResizeListener = new ComponentAdapter() {
        @Override
        public void componentResized(ComponentEvent event) {
            revalidate();
            repaint();
            if (isCollapsed() && tree.isFocusOwner()) {
                focusComposer.run();
            }
        }
    };

    static String plainText(String value) {
        return value != null && BasicHTML.isHTMLString(value) ? "\u200B" + value : value;
    }

    private static QuietButton iconButton(String name, Icon icon) {
        QuietButton button = new QuietButton("").iconOnly(UiTokens.PILL_HEIGHT);
        button.setIcon(icon);
        button.setToolTipText(name);
        button.getAccessibleContext().setAccessibleName(name);
        return button;
    }

    PlanPeekPanel(Runnable closeAction, Runnable switchWorkspaceView, IntSupplier reservedWidth) {
        this(closeAction, switchWorkspaceView, reservedWidth, () -> { });
    }

    PlanPeekPanel(
            Runnable closeAction,
            Runnable switchWorkspaceView,
            IntSupplier reservedWidth,
            Runnable focusComposer) {
        super(new BorderLayout());
        this.closeAction = Objects.requireNonNull(closeAction);
        this.switchWorkspaceView = switchWorkspaceView;
        this.reservedWidth = Objects.requireNonNull(reservedWidth);
        this.focusComposer = Objects.requireNonNull(focusComposer);
        setOpaque(true);
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.PARENT_CHANGED) != 0) {
                observeParentWidth();
            }
        });

        JPanel northStack = new JPanel();
        northStack.setOpaque(false);
        northStack.setLayout(new BoxLayout(northStack, BoxLayout.Y_AXIS));
        northStack.add(createHeader());
        northStack.add(createSearchBar());
        add(northStack, BorderLayout.NORTH);
        add(resizeHandle, BorderLayout.WEST);

        content.setOpaque(false);
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setEditable(false);
        tree.setToggleClickCount(0);
        tree.setRowHeight(UiTokens.TABLE_ROW_HEIGHT);
        tree.setLargeModel(true);
        tree.setCellRenderer(new PlanTreeRenderer());
        tree.setBorder(BorderFactory.createEmptyBorder());
        tree.getAccessibleContext().setAccessibleName("Test plan elements");
        tree.addTreeSelectionListener(event -> {
            if (!applyingModel) {
                refreshSelection();
            }
        });
        installTreeListeners();

        JScrollPane treeScroll = DsScrollPane.style(new JScrollPane(tree));
        treeScroll.setBorder(BorderFactory.createEmptyBorder());
        treeScroll.setOpaque(false);
        treeScroll.getViewport().setOpaque(false);
        treeScroll.getViewport().addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                tree.revalidate();
                tree.repaint();
            }
        });

        JPanel emptyState = createEmptyState();
        treeArea.setOpaque(false);
        treeArea.add(treeScroll, CARD_TREE);
        treeArea.add(emptyState, CARD_EMPTY);
        treeCards.show(treeArea, CARD_TREE);

        details.setLayout(new BoxLayout(details, BoxLayout.Y_AXIS));
        details.setOpaque(false);
        details.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_1, UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2));
        placeholder.setFont(UiTokens.body(placeholder.getFont()));
        placeholder.setAlignmentX(Component.LEFT_ALIGNMENT);
        details.add(placeholder);
        setDetailsOrder(null);

        detailsScroll = new JScrollPane(
                details, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        DsScrollPane.style(detailsScroll, false);
        detailsScroll.setOpaque(false);
        detailsScroll.getViewport().setOpaque(false);

        content.setLayout(new DetailsLayout(treeArea, verticalSplitter, detailsScroll, details,
                () -> userDetailsHeight));
        content.add(treeArea);
        content.add(verticalSplitter);
        content.add(detailsScroll);
        content.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                revalidateDetailsAtCurrentWidth();
            }
        });
        add(content, BorderLayout.CENTER);

        add(createFooter(), BorderLayout.SOUTH);

        searchButton.setIcon(ActionIcons.search(UiTokens.DIALOG_HEADER_ICON_SIZE));
        searchButton.setToolTipText("Search plan (Ctrl+F)");
        searchButton.getAccessibleContext().setAccessibleName("Search plan");
        searchButton.addActionListener(event -> {
            if (searchRow.isVisible()) {
                closeSearch();
            } else {
                openSearch();
            }
        });
        pinButton.setToolTipText("Keep open after sending");
        pinButton.getAccessibleContext().setAccessibleName("Keep open after sending");
        pinButton.addActionListener(event -> setPinned(!pinned));
        closeButton.setIcon(ActionIcons.close(UiTokens.DIALOG_HEADER_ICON_SIZE));
        closeButton.setToolTipText("Close (Esc)");
        closeButton.getAccessibleContext().setAccessibleName("Close plan peek");
        closeButton.addActionListener(event -> this.closeAction.run());

        InputMap inputMap = getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        inputMap.put(KeyStroke.getKeyStroke("ESCAPE"), "closePlanPeek");
        inputMap.put(KeyStroke.getKeyStroke("ctrl F"), "focusPeekSearch");
        inputMap.put(KeyStroke.getKeyStroke("meta F"), "focusPeekSearch");
        getActionMap().put("closePlanPeek", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                if (searchRow.isVisible()) {
                    closeSearch();
                    return;
                }
                if (isSearchActive()) {
                    clearSearch();
                    return;
                }
                PlanPeekPanel.this.closeAction.run();
            }
        });
        getActionMap().put("focusPeekSearch", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                openSearch();
            }
        });
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                if (isShowing()) {
                    bindModel();
                } else {
                    unbindModel();
                }
            }
        });
        updatePinButton();
        refreshSelection();
        refreshTheme();
        appliedTheme = currentTheme();
    }

    private void installTreeListeners() {
        MouseAdapter rowMouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent event) {
                TreePath path = pathForFullRow(event.getX(), event.getY());
                if (path != null && SwingUtilities.isLeftMouseButton(event)) {
                    tree.setSelectionPath(path);
                    if (event.getClickCount() == 2) {
                        editSelectedNode();
                    }
                }
                if (event.isPopupTrigger()) {
                    showTreeMenu(event);
                }
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                if (event.isPopupTrigger()) {
                    showTreeMenu(event);
                }
            }
        };
        tree.addMouseListener(rowMouse);
        tree.addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseMoved(MouseEvent event) {
                TreePath path = pathForFullRow(event.getX(), event.getY());
                if (!Objects.equals(hoverPath, path)) {
                    hoverPath = path;
                    tree.repaint();
                }
            }
        });
        tree.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseExited(MouseEvent event) {
                if (hoverPath != null) {
                    hoverPath = null;
                    tree.repaint();
                }
            }
        });
        tree.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ENTER"), "peekEditSelected");
        tree.getActionMap().put("peekEditSelected", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                editSelectedNode();
            }
        });
    }

    private JPanel createEmptyState() {
        JPanel outer = new JPanel(new BorderLayout());
        outer.setOpaque(false);
        JPanel stack = new JPanel();
        stack.setOpaque(false);
        stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
        emptyLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        emptyLabel.setFont(UiTokens.body(emptyLabel.getFont()));
        emptyClearButton.setAlignmentX(Component.CENTER_ALIGNMENT);
        emptyClearButton.addActionListener(event -> clearSearch());
        stack.add(Box.createVerticalGlue());
        stack.add(emptyLabel);
        stack.add(Box.createVerticalStrut(UiTokens.SPACE_2));
        stack.add(emptyClearButton);
        stack.add(Box.createVerticalGlue());
        outer.add(stack, BorderLayout.CENTER);
        return outer;
    }

    private JPanel createFooter() {
        JPanel footer = new JPanel();
        footer.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_1, UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2));
        footer.setOpaque(false);
        editButton.setEnabled(false);
        editButton.getAccessibleContext().setAccessibleName("Edit in IDE");
        editButton.addActionListener(event -> editSelectedNode());
        livePlan.setFont(UiTokens.caption(livePlan.getFont()));
        livePlan.setForeground(ThemeColors.secondaryText());

        censusLabel.setFont(UiTokens.caption(censusLabel.getFont()));
        censusLabel.setForeground(ThemeColors.secondaryText());
        warningFooter.setVisible(false);
        warningFooter.onClick(() -> setActiveFilter("warnings"));
        QuietButton mentionButton =
                iconButton("Mention in chat (@)", ActionIcons.mention(UiTokens.MESSAGE_ACTION_ICON_SIZE));
        mentionButton.addActionListener(event -> mentionSelected());
        JPanel footerActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
        footerActions.setOpaque(false);
        footerActions.add(censusLabel);
        footerActions.add(warningFooter);
        footerActions.add(mentionButton);
        footerActions.add(footerCopyButton);
        footer.setLayout(new FooterLayout(livePlan, footerActions));
        footer.add(livePlan);
        footer.add(footerActions);
        return footer;
    }

    private static final class FooterLayout implements LayoutManager {
        private final Component left;
        private final Component right;

        FooterLayout(Component left, Component right) {
            this.left = left;
            this.right = right;
        }

        @Override
        public void addLayoutComponent(String name, Component component) {
        }

        @Override
        public void removeLayoutComponent(Component component) {
        }

        @Override
        public Dimension preferredLayoutSize(Container parent) {
            synchronized (parent.getTreeLock()) {
                Insets insets = parent.getInsets();
                Dimension leftSize = left.getPreferredSize();
                Dimension rightSize = right.getPreferredSize();
                int width = (parent.getParent() != null && parent.getParent().getWidth() > 0)
                        ? parent.getParent().getWidth()
                        : parent.getWidth();
                int available = width > 0 ? Math.max(0, width - insets.left - insets.right) : Integer.MAX_VALUE;
                boolean wrap = leftSize.width + UiTokens.SPACE_2 + rightSize.width > available;
                int rightHeight = (wrap && right instanceof Container container && available < Integer.MAX_VALUE)
                        ? HeaderLayout.wrappedHeight(container, available)
                        : rightSize.height;
                int totalHeight = wrap
                        ? leftSize.height + UiTokens.SPACE_1 + rightHeight
                        : Math.max(leftSize.height, rightSize.height);
                int totalWidth = leftSize.width + UiTokens.SPACE_2 + rightSize.width;
                return new Dimension(totalWidth + insets.left + insets.right, totalHeight + insets.top + insets.bottom);
            }
        }

        @Override
        public Dimension minimumLayoutSize(Container parent) {
            Dimension preferred = preferredLayoutSize(parent);
            return new Dimension(0, preferred.height);
        }

        @Override
        public void layoutContainer(Container parent) {
            synchronized (parent.getTreeLock()) {
                Insets insets = parent.getInsets();
                int availableWidth = Math.max(0, parent.getWidth() - insets.left - insets.right);
                int availableHeight = Math.max(0, parent.getHeight() - insets.top - insets.bottom);
                Dimension leftSize = left.getPreferredSize();
                Dimension rightSize = right.getPreferredSize();
                boolean wrap = leftSize.width + UiTokens.SPACE_2 + rightSize.width > availableWidth;
                if (wrap) {
                    int measuredRightHeight = right instanceof Container container
                            ? HeaderLayout.wrappedHeight(container, availableWidth)
                            : rightSize.height;
                    int rightHeight = Math.min(availableHeight, measuredRightHeight);
                    int leftHeight = Math.max(0, Math.min(leftSize.height, availableHeight - rightHeight - UiTokens.SPACE_1));
                    left.setBounds(insets.left, insets.top, availableWidth, leftHeight);
                    right.setBounds(insets.left, insets.top + leftHeight + UiTokens.SPACE_1,
                            availableWidth, rightHeight);
                } else {
                    int leftY = insets.top + Math.max(0, (availableHeight - leftSize.height) / 2);
                    int rightY = insets.top + Math.max(0, (availableHeight - rightSize.height) / 2);
                    left.setBounds(insets.left, leftY, leftSize.width, leftSize.height);
                    right.setBounds(insets.left + availableWidth - rightSize.width, rightY,
                            rightSize.width, rightSize.height);
                }
            }
        }
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension preferred = super.getPreferredSize();
        int parentWidth = getParent() == null ? 0 : getParent().getWidth();
        int availableWidth = Math.max(0, parentWidth - reservedWidth.getAsInt());
        int autoWidth = Math.min(
                Math.min(MAX_WIDTH, Math.max(PREFERRED_MIN_WIDTH, parentWidth / 3)),
                availableWidth);
        int width;
        if (availableWidth < MIN_WIDTH) {
            width = 0;
        } else if (userWidth >= MIN_WIDTH) {
            width = Math.min(userWidth, availableWidth);
        } else {
            width = autoWidth < MIN_WIDTH ? 0 : autoWidth;
        }
        return new Dimension(width, preferred.height);
    }

    private boolean isCollapsed() {
        return getPreferredSize().width < MIN_WIDTH;
    }

    private void observeParentWidth() {
        Container parent = getParent();
        if (widthParent == parent) {
            return;
        }
        if (widthParent != null) {
            widthParent.removeComponentListener(parentResizeListener);
        }
        widthParent = parent;
        if (widthParent != null) {
            widthParent.addComponentListener(parentResizeListener);
        }
    }

    @Override
    public void addNotify() {
        super.addNotify();
        catchUpWithTheme();
        UIManager.addPropertyChangeListener(themeListener);
        if (isShowing()) {
            bindModel();
        }
    }

    @Override
    public void removeNotify() {
        activityTimer.stop();
        UIManager.removePropertyChangeListener(themeListener);
        unbindModel();
        super.removeNotify();
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (tree != null) {
            refreshTheme();
            appliedTheme = currentTheme();
        }
    }

    private static List<Object> currentTheme() {
        return List.of(UIManager.getLookAndFeel(), ThemeColors.canvas(), ThemeColors.foreground(), ThemeColors.accent());
    }

    /** JMeter only re-themes attached components, so a peek that was closed during a theme change is stale. */
    private void catchUpWithTheme() {
        if (currentTheme().equals(appliedTheme)) {
            return;
        }
        SwingUtilities.updateComponentTreeUI(this);
        if (currentBaseFont != null) {
            applyFont(currentBaseFont);
        }
        refreshTheme();
    }

    boolean isPinned() {
        return pinned;
    }

    PlanPreview preview() {
        return preview;
    }

    void open() {
        if (isShowing()) {
            bindModel();
        }
        if (isCollapsed()) {
            focusComposer.run();
        } else {
            SwingUtilities.invokeLater(() -> {
                if (isCollapsed()) {
                    focusComposer.run();
                } else {
                    tree.requestFocusInWindow();
                }
            });
        }
    }

    void unbindModel() {
        activityTimer.stop();
        activeAgentNode = null;
        if (boundModel != null) {
            boundModel.removeTreeModelListener(modelListener);
        }
        boundModel = null;
        rootNode = null;
        selectedNode = null;
        selectedRow = null;
        overlayModel = null;
        filteredModel = null;
        hasSavedExpansion = false;
        savedExpandedNodes.clear();
        navHistory.clear();
        tree.clearSelection();
        tree.setModel(emptyTreeModel());
        treeCards.show(treeArea, CARD_TREE);
        refreshDetails(null, null);
    }

    void applyFont(Font baseFont) {
        currentBaseFont = baseFont;
        Font heading = UiTokens.heading(baseFont);
        Font body = UiTokens.body(baseFont);
        Font caption = UiTokens.caption(baseFont);
        title.setFont(heading);
        livePlan.setFont(caption);
        placeholder.setFont(body);
        emptyLabel.setFont(body);
        searchField.setFont(body);
        matchCount.setFont(caption);
        censusLabel.setFont(caption);
        allChip.setFont(caption);
        requestsChip.setFont(caption);
        warningsChip.setFont(caption);
        changesChip.setFont(caption);
        warningFooter.setFont(caption);
        int scaledRowHeight = Math.max(UiTokens.TABLE_ROW_HEIGHT,
                getFontMetrics(body).getHeight() + UiTokens.SPACE_2 + 2);
        tree.setRowHeight(scaledRowHeight);
        inspectorHeader.applyFont(baseFont);
        reviewNoticeRow.applyFont(baseFont);
        changesRow.applyFont(baseFont);
        movedToRow.applyFont(baseFont);
        typeRow.applyFont(baseFont);
        requestRow.applyFont(baseFont);
        assertionsRow.applyFont(baseFont);
        extractorsRow.applyFont(baseFont);
        definesRow.applyFont(baseFont);
        variablesRow.applyFont(baseFont);
        for (MeasurableCard card : dynamicCards) {
            card.applyFont(baseFont);
        }
        footerCopyButton.applyFont(baseFont);
        alignKeyValueCards();
        if (tree.getCellRenderer() instanceof PlanTreeRenderer renderer) {
            renderer.applyFont(baseFont);
        }
        revalidateDetailsAtCurrentWidth();
        repaint();
    }

    void highlightAgentActivity(JMeterTreeNode node) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> highlightAgentActivity(node));
            return;
        }
        activeAgentNode = node;
        if (node == null) {
            activityTimer.stop();
            tree.repaint();
            return;
        }
        boolean reduceMotion = MotionPreference.isReduceMotionEnabled();
        if (reduceMotion) {
            activityTimer.stop();
        } else if (!activityTimer.isRunning() && isShowing()) {
            activityTimer.start();
        }
        if (isShowing() && isInBoundModel(node)) {
            TreePath path = findPathForLiveNode(node);
            if (path != null) {
                expandAncestors(path);
                if (!searchField.isFocusOwner()) {
                    tree.scrollPathToVisible(path);
                }
            }
        }
        tree.repaint();
    }

    boolean isActivityTimerRunning() {
        return activityTimer.isRunning();
    }

    JMeterTreeNode activeAgentNode() {
        return activeAgentNode;
    }

    int detailsHeightForTest() {
        return detailsScroll.getHeight();
    }

    private JPanel createHeader() {
        title.setFullText("Test plan");
        JPanel header = new JPanel();
        header.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2));
        header.setOpaque(false);
        title.setFont(UiTokens.heading(title.getFont()));
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
        actions.setOpaque(false);
        changesPill.setVisible(false);
        actions.add(changesPill);
        actions.add(editButton);
        actions.add(searchButton);
        actions.add(pinButton);
        actions.add(closeButton);
        header.setLayout(new HeaderLayout(title, actions));
        header.add(title);
        header.add(actions);
        return header;
    }

    private static final class HeaderLayout implements LayoutManager {
        private final JComponent title;
        private final Container actions;

        HeaderLayout(JComponent title, Container actions) {
            this.title = title;
            this.actions = actions;
        }

        @Override
        public void addLayoutComponent(String name, Component component) {
        }

        @Override
        public void removeLayoutComponent(Component component) {
        }

        @Override
        public Dimension preferredLayoutSize(Container parent) {
            synchronized (parent.getTreeLock()) {
                Insets insets = parent.getInsets();
                Dimension titleSize = title.getPreferredSize();
                Dimension actionsSize = actions.getPreferredSize();
                int availableWidth = availableWidth(parent);
                int actionsWidth = availableWidth < 0
                        ? actionsSize.width : Math.min(availableWidth, actionsSize.width);
                int height = Math.max(titleSize.height, wrappedHeight(actions, actionsWidth));
                int width = insets.left + insets.right + titleSize.width
                        + UiTokens.SPACE_2 + actionsSize.width;
                return new Dimension(width, height + insets.top + insets.bottom);
            }
        }

        @Override
        public Dimension minimumLayoutSize(Container parent) {
            Dimension preferred = preferredLayoutSize(parent);
            return new Dimension(0, preferred.height);
        }

        @Override
        public void layoutContainer(Container parent) {
            synchronized (parent.getTreeLock()) {
                Insets insets = parent.getInsets();
                int availableWidth = Math.max(0, parent.getWidth() - insets.left - insets.right);
                int availableHeight = Math.max(0, parent.getHeight() - insets.top - insets.bottom);
                Dimension titleSize = title.getPreferredSize();
                Dimension actionsSize = actions.getPreferredSize();
                int actionsWidth = Math.min(availableWidth, actionsSize.width);
                int titleWidth = actionsSize.width > availableWidth
                        ? 0
                        : Math.max(0, availableWidth - actionsWidth - UiTokens.SPACE_2);
                int actionsHeight = Math.min(availableHeight, wrappedHeight(actions, actionsWidth));
                int titleHeight = Math.min(availableHeight, titleSize.height);
                int titleY = insets.top + Math.max(0, (availableHeight - titleHeight) / 2);
                int actionsY = insets.top + Math.max(0, (availableHeight - actionsHeight) / 2);
                title.setBounds(insets.left, titleY, titleWidth, titleHeight);
                actions.setBounds(
                        insets.left + titleWidth + (titleWidth == 0 ? 0 : UiTokens.SPACE_2),
                        actionsY,
                        actionsWidth,
                        actionsHeight);
            }
        }

        private static int availableWidth(Container parent) {
            int width = parent.getWidth();
            if (width <= 0 && parent.getParent() != null) {
                width = parent.getParent().getWidth();
            }
            if (width <= 0) {
                return -1;
            }
            Insets insets = parent.getInsets();
            return Math.max(0, width - insets.left - insets.right);
        }

        private static int wrappedHeight(Container container, int width) {
            if (!(container.getLayout() instanceof FlowLayout flow)) {
                return container.getPreferredSize().height;
            }
            Insets insets = container.getInsets();
            int rowWidth = 0;
            int rowHeight = 0;
            int totalHeight = 0;
            int rows = 0;
            int availableWidth = Math.max(
                    0, width - insets.left - insets.right - 2 * flow.getHgap());
            for (Component component : container.getComponents()) {
                if (!component.isVisible()) {
                    continue;
                }
                Dimension size = component.getPreferredSize();
                int gap = rowWidth == 0 ? 0 : flow.getHgap();
                if (rowWidth > 0 && rowWidth + gap + size.width > availableWidth) {
                    totalHeight += rowHeight;
                    rows++;
                    rowWidth = 0;
                    rowHeight = 0;
                    gap = 0;
                }
                rowWidth += gap + size.width;
                rowHeight = Math.max(rowHeight, size.height);
            }
            if (rowHeight > 0) {
                totalHeight += rowHeight;
                rows++;
            }
            return insets.top + insets.bottom + totalHeight + Math.max(0, rows - 1) * flow.getVgap();
        }
    }

    void bindModel() {
        if (!isShowing()) {
            return;
        }
        GuiPackage guiPackage = GuiPackage.getInstance();
        JMeterTreeModel model = guiPackage == null ? null : guiPackage.getTreeModel();
        if (model == null) {
            unbindModel();
            return;
        }
        if (boundModel == model) {
            return;
        }
        unbindModel();
        boundModel = model;
        boundModel.addTreeModelListener(modelListener);
        rootNode = boundModel.getRoot() instanceof JMeterTreeNode root ? root : null;
        if (preview == null) {
            overlayModel = null;
            applyActiveModel(selectedNode, null);
        } else {
            rebuildOverlay();
        }
    }

    void showChanges(PlanPreview nextPreview) {
        preview = Objects.requireNonNull(nextPreview);
        int count = preview.changes().groups().stream().mapToInt(group -> group.nodes().size()).sum();
        changesPill.setText(count + " changes · not applied");
        changesPill.setVisible(true);
        updateChipTones();
        if (isShowing() && boundModel != null) {
            rebuildOverlay();
        }
    }

    void clearChanges(PlanPreview settledPreview) {
        if (preview != settledPreview) {
            return;
        }
        JMeterTreeNode selected = selectedNode;
        preview = null;
        overlayModel = null;
        changesPill.setVisible(false);
        if ("changes".equals(activeFilter)) {
            activeFilter = "all";
        }
        updateChipTones();
        if (boundModel != null) {
            applyActiveModel(selected, null);
        } else {
            refreshSelection();
        }
    }

    private void refreshFromLiveModel() {
        if (boundModel == null) {
            return;
        }
        if (preview != null) {
            rebuildOverlay();
        } else if (isSearchActive()) {
            applyActiveModel(selectedNode, selectedRowId());
        } else {
            refreshSelection();
        }
    }

    private void rebuildOverlay() {
        if (boundModel == null || rootNode == null || preview == null) {
            return;
        }
        JMeterTreeNode liveSelection = selectedNode;
        PlanChangeSet.NodeId selectedId = selectedRowId();
        overlayModel = PlanPeekChanges.build(rootNode, preview);
        applyActiveModel(liveSelection, selectedId);
    }

    private PlanChangeSet.NodeId selectedRowId() {
        return selectedRow == null || selectedRow.change == null ? null : selectedRow.change.id();
    }

    private void applyActiveModel(JMeterTreeNode liveSelection, PlanChangeSet.NodeId selectedId) {
        Object baseModel = overlayModel != null ? overlayModel : boundModel;
        if (baseModel == null || rootNode == null) {
            return;
        }
        Object baseRoot = baseModel instanceof DefaultTreeModel model ? model.getRoot() : null;
        applyingModel = true;
        try {
            if (isSearchActive() && baseRoot != null) {
                captureExpansionIfUnfiltered();
                Set<JMeterTreeNode> warnings = "warnings".equals(activeFilter)
                        ? PlanPeekDetails.warningNodes(rootNode) : Set.of();
                PlanPeekFilter.Result result = PlanPeekFilter.build(
                        baseRoot, rootNode, searchQuery, activeFilter, warnings);
                filteredModel = result.model();
                matchPaths.clear();
                matchPaths.addAll(result.matchPaths());
                if (matchCursor < 0 || matchCursor >= matchPaths.size()) {
                    matchCursor = matchPaths.isEmpty() ? -1 : 0;
                }
                tree.setModel(filteredModel);
                expandAllInCurrentModel();
                treeCards.show(treeArea, matchPaths.isEmpty() ? CARD_EMPTY : CARD_TREE);
                TreePath restored = findPathInModel(filteredModel.getRoot(), liveSelection, selectedId);
                if (restored != null) {
                    tree.setSelectionPath(restored);
                } else {
                    tree.clearSelection();
                }
            } else {
                filteredModel = null;
                matchPaths.clear();
                matchCursor = -1;
                treeCards.show(treeArea, CARD_TREE);
                tree.setModel((DefaultTreeModel) baseModel);
                if (hasSavedExpansion) {
                    restoreExpansion((DefaultTreeModel) baseModel);
                } else {
                    expandPlanAndThreadGroups();
                }
                TreePath restored = findPathInModel(baseRoot, liveSelection, selectedId);
                if (restored != null) {
                    tree.setSelectionPath(restored);
                } else {
                    tree.clearSelection();
                }
            }
        } finally {
            applyingModel = false;
        }
        updateMatchCount();
        refreshSelection();
    }

    private void captureExpansionIfUnfiltered() {
        if (hasSavedExpansion || filteredModel != null) {
            return;
        }
        Object currentRoot = tree.getModel() == null ? null : tree.getModel().getRoot();
        if (!(currentRoot instanceof DefaultMutableTreeNode root)) {
            return;
        }
        savedExpandedNodes.clear();
        Enumeration<?> rows = root.preorderEnumeration();
        while (rows.hasMoreElements()) {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) rows.nextElement();
            if (tree.isExpanded(new TreePath(node.getPath()))) {
                Object key = unwrapExpansionKey(node);
                if (key != null) {
                    savedExpandedNodes.add(key);
                }
            }
        }
        hasSavedExpansion = true;
    }

    private void restoreExpansion(DefaultTreeModel model) {
        Object rootObj = model.getRoot();
        if (!(rootObj instanceof DefaultMutableTreeNode root)) {
            hasSavedExpansion = false;
            savedExpandedNodes.clear();
            return;
        }
        Enumeration<?> rows = root.preorderEnumeration();
        while (rows.hasMoreElements()) {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) rows.nextElement();
            Object key = unwrapExpansionKey(node);
            if (key != null && savedExpandedNodes.contains(key)) {
                tree.expandPath(new TreePath(node.getPath()));
            }
        }
        hasSavedExpansion = false;
        savedExpandedNodes.clear();
    }

    private static Object unwrapExpansionKey(Object node) {
        if (node instanceof PlanPeekFilter.FilteredRow filtered) {
            return filtered.live != null ? filtered.live
                    : filtered.peekRow != null ? filtered.peekRow.change : filtered.source;
        }
        if (node instanceof PlanPeekChanges.PeekRow peekRow) {
            return peekRow.live != null ? peekRow.live : peekRow.change;
        }
        return node;
    }

    private TreePath findPathForLiveNode(JMeterTreeNode target) {
        Object root = tree.getModel() == null ? null : tree.getModel().getRoot();
        return findPathInModel(root, target, null);
    }

    private static TreePath findPathInModel(
            Object rootObj, JMeterTreeNode live, PlanChangeSet.NodeId id) {
        if (!(rootObj instanceof DefaultMutableTreeNode root)) {
            return null;
        }
        Enumeration<?> rows = root.preorderEnumeration();
        while (rows.hasMoreElements()) {
            Object current = rows.nextElement();
            if (current instanceof PlanPeekFilter.FilteredRow filtered) {
                if (live != null && filtered.live == live
                        || id != null && filtered.peekRow != null
                        && filtered.peekRow.change != null && id.equals(filtered.peekRow.change.id())) {
                    return new TreePath(filtered.getPath());
                }
            } else if (current instanceof PlanPeekChanges.PeekRow row) {
                if (live != null && row.live == live
                        || id != null && row.change != null && id.equals(row.change.id())) {
                    return new TreePath(row.getPath());
                }
            } else if (current instanceof JMeterTreeNode node && live != null && node == live) {
                return new TreePath(node.getPath());
            }
        }
        return null;
    }

    private void expandPlanAndThreadGroups() {
        if (rootNode == null) {
            return;
        }
        if (overlayModel != null) {
            PlanPeekChanges.PeekRow root = (PlanPeekChanges.PeekRow) overlayModel.getRoot();
            Enumeration<?> nodes = root.preorderEnumeration();
            while (nodes.hasMoreElements()) {
                PlanPeekChanges.PeekRow row = (PlanPeekChanges.PeekRow) nodes.nextElement();
                if (row.live != null && (row.live.getTestElement() instanceof TestPlan
                        || row.live.getTestElement() instanceof AbstractThreadGroup)) {
                    tree.expandPath(new TreePath(row.getPath()));
                }
                if (row.marker != null) {
                    expandAncestors(new TreePath(row.getPath()));
                }
            }
        } else {
            Enumeration<?> nodes = rootNode.preorderEnumeration();
            while (nodes.hasMoreElements()) {
                JMeterTreeNode node = (JMeterTreeNode) nodes.nextElement();
                if (node.getTestElement() instanceof TestPlan
                        || node.getTestElement() instanceof AbstractThreadGroup) {
                    tree.expandPath(new TreePath(node.getPath()));
                }
            }
        }
    }

    private void expandAncestors(TreePath treePath) {
        Object[] path = treePath.getPath();
        for (int i = 1; i < path.length - 1; i++) {
            tree.expandPath(new TreePath(Arrays.copyOf(path, i + 1)));
        }
    }

    private void refreshSelection() {
        Object selected = tree.getLastSelectedPathComponent();
        if (selected instanceof PlanPeekFilter.FilteredRow filtered) {
            selectedRow = filtered.peekRow;
            selectedNode = filtered.live != null && isInBoundModel(filtered.live) ? filtered.live : null;
        } else if (selected instanceof PlanPeekChanges.PeekRow row) {
            selectedRow = row;
            selectedNode = row.live != null && isInBoundModel(row.live) ? row.live : null;
        } else if (selected instanceof JMeterTreeNode node && isInBoundModel(node)) {
            selectedRow = null;
            selectedNode = node;
        } else {
            selectedRow = null;
            selectedNode = null;
        }
        refreshDetails(selectedNode, selectedRow);
        footerCopyButton.clearFeedback();
        editButton.setEnabled(selectedNode != null && switchWorkspaceView != null);
        editButton.setToolTipText(selectedRow != null && selectedRow.marker == Kind.ADDED
                ? "Not in the plan until you accept." : null);
        updateCensus();
    }

    private void refreshDetails(JMeterTreeNode node, PlanPeekChanges.PeekRow row) {
        dynamicCards.clear();
        if (node == null || rootNode == null) {
            if (row == null) {
                placeholder.setVisible(true);
                inspectorHeader.setElement(null, "", "", false, false, null);
                typeRow.setValue("");
                reviewNoticeRow.setValue("");
                changesRow.setChanges(null, false);
                movedToRow.setValue("");
                requestRow.setRequest("", "", null);
                assertionsRow.setValue("");
                extractorsRow.setExtractors(List.of());
                definesRow.setVariables(List.of());
                variablesRow.setVariables(List.of(), null, null, null);
                setDetailsOrder(null);
            } else {
                refreshAddedDetails(row);
            }
        } else {
            placeholder.setVisible(false);
            Kind marker = row == null ? null : row.marker;
            Icon nodeIcon = node.getIcon();
            Icon displayIcon = node.isEnabled() || nodeIcon == null ? nodeIcon : ActionIcons.mutedIcon(nodeIcon);
            String elementName = node.getName();
            if (elementName == null || elementName.isBlank()) {
                elementName = node.getStaticLabel();
            }
            String crumb = breadcrumbText(node);
            inspectorHeader.setElement(displayIcon, elementName, crumb, !navHistory.isEmpty(),
                    !node.isEnabled(), marker);

            reviewNoticeRow.setValue("");
            changesRow.setChanges(row == null ? null : row.change, false);
            movedToRow.setValue("");
            PlanPeekDetails.Details selected = PlanPeekDetails.of(node, rootNode);
            PlanPeekDetails.Inspection inspection = PlanPeekDetails.inspect(node, rootNode);
            typeRow.setValue(selected.type());
            requestRow.setRequest(selected.method(), selected.url(), inspection.inheritedDefaults());
            assertionsRow.setValue(String.join("\n", selected.assertions()));
            extractorsRow.setExtractors(inspection.extractors());
            definesRow.setVariables(inspection.definedVariables());
            variablesRow.setVariables(selected.variables(), node, rootNode, this::jumpToNode);

            JMeterTreeNode moduleTarget = PlanPeekDetails.resolveModuleTarget(node, rootNode);
            for (PlanPeekDetails.Section section : inspection.sections()) {
                if (section.entries().isEmpty()) {
                    continue;
                }
                KeyValueCard card = new KeyValueCard(
                        section.title(),
                        section.entries(),
                        entry -> moduleTarget != null && "Module path".equals(entry.label()) ? moduleTarget : null,
                        this::jumpToNode);
                if (currentBaseFont != null) {
                    card.applyFont(currentBaseFont);
                }
                dynamicCards.add(card);
            }
            if (!inspection.headers().isEmpty()) {
                KeyValueCard headersCard = new KeyValueCard(
                        "Headers (" + inspection.headers().size() + ")",
                        inspection.headers(), null, null);
                if (currentBaseFont != null) {
                    headersCard.applyFont(currentBaseFont);
                }
                dynamicCards.add(headersCard);
            }
            if (!inspection.parameters().isEmpty()) {
                KeyValueCard paramsCard = new KeyValueCard(
                        "Parameters (" + inspection.parameters().size() + ")",
                        inspection.parameters(), null, null);
                if (currentBaseFont != null) {
                    paramsCard.applyFont(currentBaseFont);
                }
                dynamicCards.add(paramsCard);
            }
            if (inspection.body() != null && !inspection.body().isBlank()) {
                CodeBlockCard bodyCard = new CodeBlockCard("Body", null, inspection.body());
                if (currentBaseFont != null) {
                    bodyCard.applyFont(currentBaseFont);
                }
                dynamicCards.add(bodyCard);
            }
            for (PlanPeekDetails.CodeBlock block : inspection.codeBlocks()) {
                if (block.code() == null || block.code().isBlank()) {
                    continue;
                }
                CodeBlockCard codeCard = new CodeBlockCard(block.label(), block.language(), block.code());
                if (currentBaseFont != null) {
                    codeCard.applyFont(currentBaseFont);
                }
                dynamicCards.add(codeCard);
            }

            if (row != null && row.change != null) {
                if (row.marker == Kind.REMOVED) {
                    reviewNoticeRow.setNoticeVariant(DsCard.Variant.ERROR);
                    reviewNoticeRow.setValue("Removed by this review, not applied yet.");
                }
                if (row.change.kinds().contains(Kind.MOVED)) {
                    movedToRow.setValue(PlanReviewCard.position(
                            displayPath(row.change.afterPath()), row.change.after().index()));
                }
            }
            alignKeyValueCards();
            setDetailsOrder(row);
        }
        refreshDetailSpacing();
        details.revalidate();
        details.repaint();
        revalidateDetailsAtCurrentWidth();
    }

    private void alignKeyValueCards() {
        int maxKeyWidth = 0;
        for (MeasurableCard card : dynamicCards) {
            if (card instanceof KeyValueCard keyValueCard) {
                maxKeyWidth = Math.max(maxKeyWidth, keyValueCard.maxNaturalKeyWidth());
            }
        }
        if (maxKeyWidth <= 0) {
            return;
        }
        int shared = Math.max(76, Math.min(132, maxKeyWidth));
        for (MeasurableCard card : dynamicCards) {
            if (card instanceof KeyValueCard keyValueCard) {
                keyValueCard.setSharedKeyWidth(shared);
            }
        }
    }

    private void jumpToNode(JMeterTreeNode target) {
        if (target == null || !isInBoundModel(target)) {
            return;
        }
        if (selectedNode != null && selectedNode != target) {
            navHistory.push(selectedNode);
            while (navHistory.size() > MAX_NAV_HISTORY) {
                navHistory.removeLast();
            }
        }
        selectLiveNodeInTree(target);
    }

    private void navigateBack() {
        while (!navHistory.isEmpty()) {
            JMeterTreeNode previous = navHistory.pop();
            if (isInBoundModel(previous)) {
                selectLiveNodeInTree(previous);
                return;
            }
        }
        refreshSelection();
    }

    private void selectLiveNodeInTree(JMeterTreeNode target) {
        TreePath path = findPathForLiveNode(target);
        if (path == null && isSearchActive()) {
            boolean hadText = searchField.getText() != null && !searchField.getText().isEmpty();
            activeFilter = "all";
            searchQuery = "";
            updateChipTones();
            if (hadText) {
                searchField.setText("");
            } else {
                applyActiveModel(target, null);
            }
            path = findPathForLiveNode(target);
        }
        if (path != null) {
            expandAncestors(path);
            tree.setSelectionPath(path);
            tree.scrollPathToVisible(path);
        }
    }

    private String breadcrumbText(JMeterTreeNode node) {
        Object[] path = node.getPath();
        if (path.length <= 2) {
            return "";
        }
        StringBuilder crumb = new StringBuilder();
        for (int i = 1; i < path.length - 1; i++) {
            if (crumb.length() > 0) {
                crumb.append(" › ");
            }
            Object part = path[i];
            String partName = part instanceof JMeterTreeNode treeNode ? treeNode.getName() : String.valueOf(part);
            crumb.append(partName == null ? "" : partName);
        }
        return crumb.toString();
    }

    private List<PathEntry> displayPath(List<PathEntry> path) {
        if (preview == null || rootNode == null || path.isEmpty()
                || preview.liveNodes().get(path.get(0).id()) != rootNode) {
            return path;
        }
        return path.subList(1, path.size());
    }

    private void refreshAddedDetails(PlanPeekChanges.PeekRow row) {
        placeholder.setVisible(false);
        PlanChangeSet.NodeChange change = row.change;
        String type = addedStaticLabel(change);
        PathEntry last = change.afterPath().isEmpty()
                ? null : change.afterPath().get(change.afterPath().size() - 1);
        Icon icon = last == null ? null : PlanReviewCard.icon(last);
        inspectorHeader.setElement(icon, addedName(change), "", !navHistory.isEmpty(), false, Kind.ADDED);
        typeRow.setValue(type);
        reviewNoticeRow.setNoticeVariant(DsCard.Variant.SUCCESS);
        reviewNoticeRow.setValue("Added by this review, not applied yet.");
        changesRow.setChanges(change, true);
        movedToRow.setValue("");
        requestRow.setRequest("", "", null);
        assertionsRow.setValue("");
        extractorsRow.setExtractors(List.of());
        definesRow.setVariables(List.of());
        variablesRow.setVariables(List.of(), null, null, null);
        setDetailsOrder(row);
    }

    private void setDetailsOrder(PlanPeekChanges.PeekRow row) {
        details.removeAll();
        details.add(placeholder);
        List<Component> rows = new ArrayList<>();
        rows.add(inspectorHeader);
        if (row != null && row.marker == Kind.ADDED) {
            rows.add(typeRow);
            rows.add(reviewNoticeRow);
            rows.add(changesRow);
        } else if (row != null && row.change != null
                && row.change.kinds().contains(Kind.CHANGED)) {
            rows.add(changesRow);
            rows.add(movedToRow);
            rows.add(reviewNoticeRow);
            rows.add(typeRow);
        } else if (row != null && row.marker == Kind.MOVED) {
            rows.add(movedToRow);
            rows.add(reviewNoticeRow);
            rows.add(typeRow);
        } else {
            rows.add(reviewNoticeRow);
            rows.add(movedToRow);
            rows.add(typeRow);
        }
        rows.add(requestRow);
        for (MeasurableCard card : dynamicCards) {
            rows.add((Component) card);
        }
        rows.add(assertionsRow);
        rows.add(extractorsRow);
        rows.add(definesRow);
        rows.add(variablesRow);
        for (int i = 0; i < rows.size(); i++) {
            if (i > 0) {
                details.add(Box.createVerticalStrut(UiTokens.SPACE_1));
            }
            details.add(rows.get(i));
        }
    }

    private void refreshDetailSpacing() {
        Component[] rows = details.getComponents();
        for (int i = 2; i < rows.length - 1; i++) {
            if (rows[i] instanceof Box.Filler) {
                rows[i].setVisible(rows[i - 1].isVisible() && rows[i + 1].isVisible());
            }
        }
    }

    private static String addedStaticLabel(NodeChange change) {
        PathEntry path = change.afterPath().isEmpty()
                ? null : change.afterPath().get(change.afterPath().size() - 1);
        if (path != null && !path.guiClass().isBlank()) {
            try {
                Object gui = Class.forName(path.guiClass(), false, PlanPeekPanel.class.getClassLoader())
                        .getDeclaredConstructor().newInstance();
                if (gui instanceof JMeterGUIComponent component) {
                    String label = component.getStaticLabel();
                    if (label != null && !label.isBlank()) {
                        return plainText(label);
                    }
                }
            } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
                return simpleClassName(change.className());
            }
        }
        return simpleClassName(change.className());
    }

    private static String simpleClassName(String className) {
        className = className == null ? "" : className;
        int separator = className.lastIndexOf('.');
        String simpleName = separator < 0 ? className : className.substring(separator + 1);
        return plainText(simpleName);
    }

    private static String addedName(NodeChange change) {
        String name = change.name();
        return name != null && !name.isBlank() ? plainText(name) : addedStaticLabel(change);
    }

    private void revalidateDetailsAtCurrentWidth() {
        details.revalidate();
        detailsScroll.revalidate();
        content.revalidate();
        content.repaint();
    }

    private void editSelectedNode() {
        JMeterTreeNode target = selectedNode;
        if (target == null || switchWorkspaceView == null || !isInBoundModel(target)) {
            return;
        }
        switchWorkspaceView.run();
        SwingUtilities.invokeLater(() -> selectInMainTree(target));
    }

    private static void selectInMainTree(JMeterTreeNode target) {
        GuiPackage guiPackage = GuiPackage.getInstance();
        if (guiPackage == null || guiPackage.getTreeModel() == null
                || target.getRoot() != guiPackage.getTreeModel().getRoot()) {
            return;
        }
        if (guiPackage.getTreeListener() == null || guiPackage.getTreeListener().getJTree() == null) {
            return;
        }
        JTree mainTree = guiPackage.getTreeListener().getJTree();
        Object[] path = target.getPath();
        for (int i = 1; i < path.length - 1; i++) {
            mainTree.expandPath(new TreePath(Arrays.copyOf(path, i + 1)));
        }
        TreePath treePath = new TreePath(path);
        mainTree.clearSelection();
        mainTree.setSelectionPath(treePath);
        mainTree.scrollPathToVisible(treePath);
        try {
            guiPackage.updateCurrentGui();
        } catch (RuntimeException ignored) {
            // Editor sync is best-effort; the tree selection and scroll still apply.
        }
        SwingUtilities.invokeLater(() -> {
            mainTree.scrollPathToVisible(treePath);
            mainTree.requestFocusInWindow();
            try {
                guiPackage.updateCurrentGui();
            } catch (RuntimeException ignored) {
                // Best-effort editor refresh after the split-pane layout settles.
            }
        });
    }

    private boolean isInBoundModel(JMeterTreeNode node) {
        return rootNode != null && node.getRoot() == rootNode;
    }

    private void setPinned(boolean pinned) {
        this.pinned = pinned;
        updatePinButton();
    }

    private void updatePinButton() {
        int size = UiTokens.DIALOG_HEADER_ICON_SIZE;
        pinButton.setIcon(pinned ? ActionIcons.pinFilled(size) : ActionIcons.pin(size));
        pinButton.setSelected(pinned);
        pinButton.getAccessibleContext().setAccessibleDescription(
                pinned ? "Peek stays open after sending." : "Keep this peek open after sending.");
    }

    private void refreshTheme() {
        setBackground(ThemeColors.canvas());
        setBorder(BorderFactory.createEmptyBorder());
        tree.setBackground(ThemeColors.canvas());
        tree.setForeground(ThemeColors.foreground());
        title.setForeground(ThemeColors.foreground());
        livePlan.setForeground(ThemeColors.secondaryText());
        placeholder.setForeground(ThemeColors.secondaryText());
        emptyLabel.setForeground(ThemeColors.secondaryText());
        inspectorHeader.refreshTheme();
        typeRow.refreshTheme();
        reviewNoticeRow.refreshTheme();
        changesRow.refreshTheme();
        movedToRow.refreshTheme();
        requestRow.refreshTheme();
        assertionsRow.refreshTheme();
        extractorsRow.refreshTheme();
        definesRow.refreshTheme();
        variablesRow.refreshTheme();
        for (MeasurableCard card : dynamicCards) {
            card.refreshTheme();
        }
        searchField.setForeground(ThemeColors.foreground());
        searchField.setCaretColor(ThemeColors.foreground());
        matchCount.setForeground(ThemeColors.secondaryText());
        censusLabel.setForeground(ThemeColors.secondaryText());
        resizeHandle.repaint();
        verticalSplitter.repaint();
        updateChipTones();
        if (tree.getCellRenderer() instanceof PlanTreeRenderer renderer) {
            renderer.refreshTheme();
        }
        revalidate();
        repaint();
    }

    private JComponent createSearchBar() {
        JPanel bar = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        bar.setOpaque(false);
        bar.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_1, UiTokens.SPACE_2));

        matchCount.setFont(UiTokens.caption(matchCount.getFont()));
        matchCount.setForeground(ThemeColors.secondaryText());
        matchCount.setVisible(false);
        prevMatchButton.setVisible(false);
        nextMatchButton.setVisible(false);

        JPanel trailing = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
        trailing.setOpaque(false);
        trailing.add(matchCount);
        trailing.add(prevMatchButton);
        trailing.add(nextMatchButton);
        trailing.add(clearSearchButton);
        DsField field = new DsField(searchField, trailing);
        searchField.setToolTipText("Search elements, URLs, variables…");
        searchField.getAccessibleContext().setAccessibleName("Search elements");

        searchRow = new JPanel(new BorderLayout(UiTokens.SPACE_1, 0));
        searchRow.setVisible(false);
        searchRow.setOpaque(false);
        searchRow.add(field, BorderLayout.CENTER);

        allChip.onClick(() -> setActiveFilter("all"));
        requestsChip.onClick(() -> setActiveFilter("requests"));
        warningsChip.onClick(() -> setActiveFilter("warnings"));
        changesChip.onClick(() -> setActiveFilter("changes"));
        changesChip.setVisible(false);
        JPanel chips = new JPanel(new FlowLayout(FlowLayout.LEFT, UiTokens.SPACE_1, 0));
        chips.setOpaque(false);
        chips.add(allChip);
        chips.add(requestsChip);
        chips.add(warningsChip);
        chips.add(changesChip);

        expandAllButton.addActionListener(event -> expandAll());
        collapseAllButton.addActionListener(event -> collapseAll());
        JPanel expand = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
        expand.setOpaque(false);
        expand.add(expandAllButton);
        expand.add(collapseAllButton);

        JPanel chipsRow = new JPanel(new BorderLayout());
        chipsRow.setOpaque(false);
        chipsRow.add(chips, BorderLayout.WEST);
        chipsRow.add(expand, BorderLayout.EAST);

        bar.add(searchRow, BorderLayout.NORTH);
        bar.add(chipsRow, BorderLayout.SOUTH);

        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                onSearchChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                onSearchChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                onSearchChanged();
            }
        });
        searchField.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent event) {
                if (event.getKeyCode() == KeyEvent.VK_ENTER && !matchPaths.isEmpty()) {
                    event.consume();
                    stepMatch(event.isShiftDown() ? -1 : 1);
                }
            }
        });
        prevMatchButton.addActionListener(event -> stepMatch(-1));
        nextMatchButton.addActionListener(event -> stepMatch(1));
        clearSearchButton.addActionListener(event -> closeSearch());
        return bar;
    }

    private TreePath pathForFullRow(int x, int y) {
        int row = tree.getClosestRowForLocation(x, y);
        if (row < 0) {
            return null;
        }
        Rectangle bounds = tree.getRowBounds(row);
        if (bounds == null || y < bounds.y || y > bounds.y + bounds.height) {
            return null;
        }
        TreePath path = tree.getPathForRow(row);
        if (path == null) {
            return null;
        }
        Object node = path.getLastPathComponent();
        if (node instanceof DefaultMutableTreeNode treeNode && !treeNode.isLeaf()
                && isInDisclosureStrip(path, x)) {
            return null;
        }
        return path;
    }

    private boolean isInDisclosureStrip(TreePath path, int x) {
        if (!(tree.getUI() instanceof BasicTreeUI ui)) {
            return false;
        }
        int depth = path.getPathCount() - 1;
        int depthOffset = (tree.isRootVisible() ? 0 : -1) + (tree.getShowsRootHandles() ? 1 : 0);
        int indent = ui.getLeftChildIndent() + ui.getRightChildIndent();
        int rowX = tree.getInsets().left + indent * (depth + depthOffset);
        return x <= rowX + 2;
    }

    private void showTreeMenu(MouseEvent event) {
        TreePath path = pathForFullRow(event.getX(), event.getY());
        if (path == null) {
            return;
        }
        tree.setSelectionPath(path);
        JPopupMenu menu = buildTreeContextMenu(path);
        menu.show(event.getComponent(), event.getX(), event.getY());
    }

    JPopupMenu buildTreeContextMenu(TreePath path) {
        JPopupMenu menu = new JPopupMenu();
        boolean isPendingAdded = selectedRow != null && selectedRow.marker == Kind.ADDED;
        boolean canToggle = selectedNode != null && boundModel != null
                && !isPendingAdded && !(selectedNode.getTestElement() instanceof TestPlan);

        JMenuItem edit = new JMenuItem("Edit in IDE");
        edit.setEnabled(selectedNode != null && switchWorkspaceView != null && !isPendingAdded);
        edit.addActionListener(ev -> editSelectedNode());
        menu.add(edit);

        JMenuItem mention = new JMenuItem("Mention in chat");
        mention.setEnabled(selectedNode != null);
        mention.addActionListener(ev -> mentionSelected());
        menu.add(mention);

        JMenuItem toggle = new JMenuItem(
                selectedNode != null && !selectedNode.isEnabled() ? "Enable element" : "Disable element");
        toggle.setEnabled(canToggle);
        toggle.addActionListener(ev -> toggleSelectedEnabled());
        menu.add(toggle);

        menu.add(new JSeparator());

        JMenuItem copy = new JMenuItem("Copy URL / path");
        copy.setEnabled(selectedNode != null);
        copy.addActionListener(ev -> copySelectedPath());
        menu.add(copy);

        if (path != null && path.getLastPathComponent() instanceof DefaultMutableTreeNode node && !node.isLeaf()) {
            menu.add(new JSeparator());
            JMenuItem expand = new JMenuItem("Expand subtree");
            expand.addActionListener(ev -> expandSubtree(path));
            JMenuItem collapse = new JMenuItem("Collapse subtree");
            collapse.addActionListener(ev -> collapseSubtree(path));
            menu.add(expand);
            menu.add(collapse);
        }

        DsPopup.styleMenu(menu);
        return menu;
    }

    void toggleSelectedEnabled() {
        JMeterTreeNode target = selectedNode;
        if (target == null || boundModel == null || !isInBoundModel(target)
                || target.getTestElement() instanceof TestPlan
                || (selectedRow != null && selectedRow.marker == Kind.ADDED)) {
            return;
        }
        boolean next = !target.isEnabled();
        boolean updated = new JMeterTreeMutator().setEnabled(boundModel, target, next);
        if (!updated) {
            target.setEnabled(next);
            boundModel.nodeChanged(target);
        }
        GuiPackage gui = GuiPackage.getInstance();
        if (gui != null) {
            try {
                gui.setDirty(true);
            } catch (RuntimeException ignored) {
                // Best-effort dirty flag update.
            }
            try {
                gui.updateCurrentGui();
            } catch (RuntimeException ignored) {
                // Best-effort GUI refresh.
            }
        }
        refreshFromLiveModel();
        updateCensus();
        tree.repaint();
        String name = target.getName() == null || target.getName().isBlank() ? "element" : target.getName();
        DsToast.success(this, (next ? "Enabled " : "Disabled ") + name);
    }

    private void expandSubtree(TreePath path) {
        if (path.getLastPathComponent() instanceof DefaultMutableTreeNode root) {
            Enumeration<?> enumeration = root.preorderEnumeration();
            while (enumeration.hasMoreElements()) {
                DefaultMutableTreeNode current = (DefaultMutableTreeNode) enumeration.nextElement();
                if (!current.isLeaf()) {
                    tree.expandPath(new TreePath(current.getPath()));
                }
            }
        }
    }

    private void collapseSubtree(TreePath path) {
        if (path.getLastPathComponent() instanceof DefaultMutableTreeNode root) {
            List<TreePath> paths = new ArrayList<>();
            Enumeration<?> enumeration = root.preorderEnumeration();
            while (enumeration.hasMoreElements()) {
                DefaultMutableTreeNode current = (DefaultMutableTreeNode) enumeration.nextElement();
                if (!current.isLeaf()) {
                    paths.add(new TreePath(current.getPath()));
                }
            }
            for (int i = paths.size() - 1; i >= 0; i--) {
                tree.collapsePath(paths.get(i));
            }
        }
    }

    private void onSearchChanged() {
        searchQuery = searchField.getText() == null ? "" : searchField.getText();
        matchCursor = 0;
        applyActiveModel(selectedNode, selectedRowId());
        if (isSearchActive() && !matchPaths.isEmpty()) {
            TreePath first = matchPaths.get(0);
            tree.setSelectionPath(first);
            tree.scrollPathToVisible(first);
        }
        updateMatchCount();
    }

    private void stepMatch(int delta) {
        if (matchPaths.isEmpty()) {
            return;
        }
        int size = matchPaths.size();
        matchCursor = (matchCursor + delta + size) % size;
        TreePath path = matchPaths.get(matchCursor);
        tree.setSelectionPath(path);
        tree.scrollPathToVisible(path);
        updateMatchCount();
    }

    private void setActiveFilter(String filter) {
        activeFilter = filter == null ? "all" : filter;
        updateChipTones();
        matchCursor = 0;
        applyActiveModel(selectedNode, selectedRowId());
        if (isSearchActive() && !matchPaths.isEmpty()) {
            TreePath path = matchPaths.get(0);
            tree.setSelectionPath(path);
            tree.scrollPathToVisible(path);
        }
        updateMatchCount();
    }

    private void updateChipTones() {
        allChip.setTone("all".equals(activeFilter) ? DsPill.Tone.ACCENT : DsPill.Tone.NEUTRAL);
        requestsChip.setTone("requests".equals(activeFilter) ? DsPill.Tone.ACCENT : DsPill.Tone.NEUTRAL);
        warningsChip.setTone("warnings".equals(activeFilter) ? DsPill.Tone.ACCENT : DsPill.Tone.NEUTRAL);
        changesChip.setTone("changes".equals(activeFilter) ? DsPill.Tone.ACCENT : DsPill.Tone.NEUTRAL);
        changesChip.setVisible(preview != null);
    }

    private boolean isSearchActive() {
        return (searchQuery != null && !searchQuery.trim().isEmpty()) || !"all".equals(activeFilter);
    }

    private void clearSearch() {
        boolean hadText = searchField.getText() != null && !searchField.getText().isEmpty();
        boolean hadFilter = !"all".equals(activeFilter);
        activeFilter = "all";
        updateChipTones();
        searchQuery = "";
        matchCursor = 0;
        if (hadText) {
            searchField.setText("");
        } else if (hadFilter) {
            applyActiveModel(selectedNode, selectedRowId());
        }
        updateMatchCount();
        setSearchVisible(false);
        tree.requestFocusInWindow();
    }

    private void openSearch() {
        setSearchVisible(true);
        searchField.requestFocusInWindow();
        searchField.selectAll();
    }

    private void closeSearch() {
        if (!searchField.getText().isEmpty()) {
            searchField.setText("");
        }
        setSearchVisible(false);
        tree.requestFocusInWindow();
    }

    private void setSearchVisible(boolean visible) {
        searchRow.setVisible(visible);
        searchButton.setSelected(visible);
        revalidate();
        repaint();
    }

    private void updateMatchCount() {
        boolean searching = isSearchActive();
        matchCount.setVisible(searching);
        boolean many = matchPaths.size() > 1;
        prevMatchButton.setVisible(many);
        nextMatchButton.setVisible(many);
        if (!searching) {
            matchCount.setText("");
        } else if (matchPaths.isEmpty()) {
            matchCount.setText("0 matches");
        } else {
            matchCount.setText((matchCursor + 1) + "/" + matchPaths.size());
        }
    }

    private void expandAll() {
        expandAllInCurrentModel();
    }

    private void expandAllInCurrentModel() {
        var model = tree.getModel();
        Object root = model == null ? null : model.getRoot();
        if (root instanceof DefaultMutableTreeNode node) {
            Enumeration<?> enumeration = node.preorderEnumeration();
            while (enumeration.hasMoreElements()) {
                DefaultMutableTreeNode current = (DefaultMutableTreeNode) enumeration.nextElement();
                if (!current.isLeaf()) {
                    tree.expandPath(new TreePath(current.getPath()));
                }
            }
        }
    }

    private void collapseAll() {
        for (int i = tree.getRowCount() - 1; i >= 0; i--) {
            tree.collapseRow(i);
        }
        if (tree.getRowCount() > 0) {
            tree.expandRow(0);
        }
    }

    void setMentionHandler(Consumer<String> handler) {
        this.mentionHandler = handler;
    }

    void setElementMentionHandler(Consumer<ElementMention> handler) {
        this.elementMentionHandler = handler;
    }

    private void mentionSelected() {
        if (selectedNode == null) {
            return;
        }
        if (elementMentionHandler != null) {
            ElementMention mention = JMeterElementIntellisenseProvider.mentionFor(selectedNode);
            if (mention != null) {
                elementMentionHandler.accept(mention);
                return;
            }
        }
        if (mentionHandler == null) {
            return;
        }
        String name = selectedNode.getName();
        if (name == null || name.isBlank()) {
            name = selectedNode.getStaticLabel();
        }
        mentionHandler.accept("[" + name + "] ");
    }

    private String selectedCopyText() {
        if (selectedNode == null) {
            return "";
        }
        PlanPeekDetails.Details info = PlanPeekDetails.of(selectedNode, rootNode);
        String text = info.url();
        if (text != null && !text.isBlank()) {
            return text;
        }
        StringBuilder path = new StringBuilder();
        Object[] nodes = selectedNode.getPath();
        for (int i = 1; i < nodes.length; i++) {
            if (path.length() > 0) {
                path.append(" / ");
            }
            path.append(nodes[i] instanceof JMeterTreeNode node ? node.getName() : String.valueOf(nodes[i]));
        }
        return path.toString();
    }

    private void copySelectedPath() {
        footerCopyButton.triggerCopy();
    }

    private String copyableAllProperties() {
        StringBuilder out = new StringBuilder();
        if (selectedNode != null) {
            String name = selectedNode.getName();
            if (name == null || name.isBlank()) {
                name = selectedNode.getStaticLabel();
            }
            if (name != null && !name.isBlank()) {
                out.append(name);
            }
            String crumb = breadcrumbText(selectedNode);
            if (!crumb.isBlank()) {
                out.append(out.length() > 0 ? "\n" : "").append(crumb);
            }
        } else if (selectedRow != null && selectedRow.change != null) {
            String name = addedName(selectedRow.change);
            if (!name.isBlank()) {
                out.append(name);
            }
        }
        for (Component child : details.getComponents()) {
            if (!child.isVisible() || !(child instanceof MeasurableCard card)) {
                continue;
            }
            String text = card.copyableText();
            if (text == null || text.isBlank()) {
                continue;
            }
            String sectionTitle = card.copyableTitle();
            if (out.length() > 0) {
                out.append("\n\n");
            }
            if (sectionTitle != null && !sectionTitle.isBlank()) {
                if (text.contains("\n")) {
                    out.append(sectionTitle).append(":\n").append(text);
                } else {
                    out.append(sectionTitle).append(": ").append(text);
                }
            } else {
                out.append(text);
            }
        }
        return out.toString();
    }

    private void updateCensus() {
        PlanPeekDetails.Census census = rootNode == null
                ? new PlanPeekDetails.Census(0, 0, 0) : PlanPeekDetails.census(rootNode);
        censusLabel.setText(census.threadGroups() + " groups · " + census.requests() + " requests");
        warningFooter.setText(census.warnings() + " undefined var" + (census.warnings() == 1 ? "" : "s"));
        warningFooter.setVisible(census.warnings() > 0);
        updateChipTones();
    }

    private static DefaultTreeModel emptyTreeModel() {
        return new DefaultTreeModel(new DefaultMutableTreeNode());
    }

    private final class WidthResizeHandle extends JPanel {
        private boolean hovered;
        private boolean dragging;
        private int dragStartX;
        private int dragStartWidth;

        WidthResizeHandle() {
            setOpaque(false);
            setPreferredSize(new Dimension(5, 0));
            setCursor(Cursor.getPredefinedCursor(Cursor.W_RESIZE_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent event) {
                    hovered = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent event) {
                    hovered = false;
                    repaint();
                }

                @Override
                public void mousePressed(MouseEvent event) {
                    dragging = true;
                    dragStartX = event.getXOnScreen();
                    dragStartWidth = PlanPeekPanel.this.getWidth();
                    repaint();
                }

                @Override
                public void mouseReleased(MouseEvent event) {
                    dragging = false;
                    repaint();
                }
            });
            addMouseMotionListener(new MouseMotionAdapter() {
                @Override
                public void mouseDragged(MouseEvent event) {
                    if (!dragging) {
                        return;
                    }
                    int delta = dragStartX - event.getXOnScreen();
                    int available = PlanPeekPanel.this.getParent() == null
                            ? MAX_RESIZE_WIDTH
                            : Math.max(PREFERRED_MIN_WIDTH,
                                    PlanPeekPanel.this.getParent().getWidth() - reservedWidth.getAsInt());
                    userWidth = Math.max(PREFERRED_MIN_WIDTH,
                            Math.min(MAX_RESIZE_WIDTH, Math.min(available, dragStartWidth + delta)));
                    PlanPeekPanel.this.revalidate();
                    tree.revalidate();
                    tree.repaint();
                    PlanPeekPanel.this.repaint();
                }
            });
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g2 = (Graphics2D) graphics.create();
            try {
                boolean active = hovered || dragging;
                g2.setColor(active ? ThemeColors.accent() : ThemeColors.separator());
                g2.fillRect(0, 0, active ? 2 : 1, getHeight());
            } finally {
                g2.dispose();
            }
        }
    }

    final class VerticalSplitter extends JPanel {
        private boolean hovered;
        private boolean dragging;
        private int dragStartY;
        private int dragStartHeight;

        VerticalSplitter() {
            setOpaque(false);
            setFocusable(true);
            setPreferredSize(new Dimension(0, SPLITTER_HEIGHT));
            setMinimumSize(new Dimension(0, SPLITTER_HEIGHT));
            setCursor(Cursor.getPredefinedCursor(Cursor.N_RESIZE_CURSOR));
            getAccessibleContext().setAccessibleName("Resize properties inspector");
            addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent event) {
                    repaint();
                }

                @Override
                public void focusLost(FocusEvent event) {
                    repaint();
                }
            });
            addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent event) {
                    if (event.getKeyCode() == KeyEvent.VK_UP) {
                        setDetailsHeight(currentDetailsHeight() + 16);
                        event.consume();
                    } else if (event.getKeyCode() == KeyEvent.VK_DOWN) {
                        setDetailsHeight(currentDetailsHeight() - 16);
                        event.consume();
                    }
                }
            });
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent event) {
                    hovered = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent event) {
                    hovered = false;
                    repaint();
                }

                @Override
                public void mousePressed(MouseEvent event) {
                    if (event.getClickCount() == 2) {
                        userDetailsHeight = 0;
                        revalidateDetailsAtCurrentWidth();
                        return;
                    }
                    dragging = true;
                    dragStartY = event.getYOnScreen();
                    dragStartHeight = currentDetailsHeight();
                    repaint();
                }

                @Override
                public void mouseReleased(MouseEvent event) {
                    dragging = false;
                    repaint();
                }
            });
            addMouseMotionListener(new MouseMotionAdapter() {
                @Override
                public void mouseDragged(MouseEvent event) {
                    if (!dragging) {
                        return;
                    }
                    int delta = dragStartY - event.getYOnScreen();
                    setDetailsHeight(dragStartHeight + delta);
                }
            });
        }

        private int currentDetailsHeight() {
            return userDetailsHeight > 0 ? userDetailsHeight : detailsScroll.getHeight();
        }

        void setDetailsHeight(int requested) {
            int contentHeight = content.getHeight();
            int max = Math.max(MIN_DETAILS_HEIGHT, contentHeight - SPLITTER_HEIGHT - MIN_TREE_HEIGHT);
            userDetailsHeight = Math.max(MIN_DETAILS_HEIGHT, Math.min(max, requested));
            revalidateDetailsAtCurrentWidth();
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g2 = (Graphics2D) graphics.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(ThemeColors.separator());
                g2.fillRect(0, 0, getWidth(), 1);
                boolean active = hovered || dragging || isFocusOwner();
                g2.setColor(active ? ThemeColors.accent() : ThemeColors.border());
                int gripWidth = 28;
                int gripHeight = 2;
                int x = Math.max(0, (getWidth() - gripWidth) / 2);
                int y = Math.max(1, (getHeight() - gripHeight) / 2);
                g2.fill(new RoundRectangle2D.Float(x, y, gripWidth, gripHeight, 2, 2));
            } finally {
                g2.dispose();
            }
        }
    }

    private static final class DetailsLayout implements LayoutManager {
        private final Component treeArea;
        private final Component splitter;
        private final JScrollPane detailsScroll;
        private final DetailsContentPanel details;
        private final IntSupplier manualDetailsHeight;

        DetailsLayout(
                Component treeArea,
                Component splitter,
                JScrollPane detailsScroll,
                DetailsContentPanel details,
                IntSupplier manualDetailsHeight) {
            this.treeArea = treeArea;
            this.splitter = splitter;
            this.detailsScroll = detailsScroll;
            this.details = details;
            this.manualDetailsHeight = manualDetailsHeight;
        }

        @Override
        public void addLayoutComponent(String name, Component component) {
        }

        @Override
        public void removeLayoutComponent(Component component) {
        }

        @Override
        public Dimension preferredLayoutSize(Container parent) {
            synchronized (parent.getTreeLock()) {
                Insets insets = parent.getInsets();
                Dimension treeSize = treeArea.getPreferredSize();
                Dimension detailsSize = detailsScroll.getPreferredSize();
                int width = Math.max(treeSize.width, Math.min(MAX_WIDTH, detailsSize.width));
                int height = treeSize.height + SPLITTER_HEIGHT + detailsSize.height;
                return new Dimension(
                        width + insets.left + insets.right,
                        height + insets.top + insets.bottom);
            }
        }

        @Override
        public Dimension minimumLayoutSize(Container parent) {
            synchronized (parent.getTreeLock()) {
                Insets insets = parent.getInsets();
                Dimension treeSize = treeArea.getMinimumSize();
                Dimension detailsSize = detailsScroll.getMinimumSize();
                return new Dimension(
                        Math.max(treeSize.width, detailsSize.width) + insets.left + insets.right,
                        treeSize.height + SPLITTER_HEIGHT + detailsSize.height + insets.top + insets.bottom);
            }
        }

        @Override
        public void layoutContainer(Container parent) {
            synchronized (parent.getTreeLock()) {
                Insets insets = parent.getInsets();
                int width = Math.max(0, parent.getWidth() - insets.left - insets.right);
                int height = Math.max(0, parent.getHeight() - insets.top - insets.bottom);
                if (width == 0 || height == 0) {
                    treeArea.setBounds(insets.left, insets.top, width, height);
                    splitter.setBounds(insets.left, insets.top + height, width, 0);
                    detailsScroll.setBounds(insets.left, insets.top + height, width, 0);
                    return;
                }

                int splitterHeight = Math.min(SPLITTER_HEIGHT, height);
                int usableHeight = height - splitterHeight;
                int manual = manualDetailsHeight.getAsInt();
                int detailsHeight;
                if (manual > 0) {
                    int maxManual = Math.max(MIN_DETAILS_HEIGHT, usableHeight - MIN_TREE_HEIGHT);
                    detailsHeight = Math.max(0, Math.min(usableHeight, Math.min(maxManual, Math.max(MIN_DETAILS_HEIGHT, manual))));
                } else {
                    int maxDetailsHeight = (int) Math.round(height * 0.45d);
                    int viewportWidth = viewportWidth(width, false);
                    int naturalHeight = details.preferredHeightAtWidth(viewportWidth) + detailsScrollVerticalInsets();
                    if (naturalHeight > maxDetailsHeight) {
                        viewportWidth = viewportWidth(width, true);
                        naturalHeight = details.preferredHeightAtWidth(viewportWidth) + detailsScrollVerticalInsets();
                    }
                    detailsHeight = Math.min(naturalHeight, maxDetailsHeight);
                }
                int treeHeight = Math.max(0, usableHeight - detailsHeight);
                treeArea.setBounds(insets.left, insets.top, width, treeHeight);
                splitter.setBounds(insets.left, insets.top + treeHeight, width, splitterHeight);
                detailsScroll.setBounds(insets.left, insets.top + treeHeight + splitterHeight, width, detailsHeight);
            }
        }

        private int viewportWidth(int scrollWidth, boolean reserveVerticalScrollbar) {
            Insets scrollInsets = detailsScroll.getInsets();
            Insets viewportInsets = detailsScroll.getViewport().getInsets();
            int width = scrollWidth
                    - scrollInsets.left - scrollInsets.right
                    - viewportInsets.left - viewportInsets.right;
            if (reserveVerticalScrollbar) {
                width -= detailsScroll.getVerticalScrollBar().getPreferredSize().width;
            }
            return Math.max(0, width);
        }

        private int detailsScrollVerticalInsets() {
            Insets scrollInsets = detailsScroll.getInsets();
            Insets viewportInsets = detailsScroll.getViewport().getInsets();
            return scrollInsets.top + scrollInsets.bottom + viewportInsets.top + viewportInsets.bottom;
        }
    }

    private final class PlanTreeRenderer extends JPanel implements TreeCellRenderer {
        private final JLabel icon = new JLabel();
        private final StrikeLabel name = new StrikeLabel();
        private final EllipsizedLabel summary = new EllipsizedLabel();
        private final JLabel markerGlyph = new JLabel("", SwingConstants.CENTER);
        private final Component markerGap = Box.createHorizontalStrut(UiTokens.SPACE_1);
        private final JPanel prefix = new JPanel();
        private JMeterTreeNode rowNode;
        private Kind rowMarker;
        private boolean rowSelected;
        private boolean rowHover;
        private boolean rowAncestorOnly;
        private boolean rowAgentActive;
        private JTree rowTree;
        private TreePath rowPath;

        PlanTreeRenderer() {
            setLayout(new BorderLayout(UiTokens.SPACE_1, 0));
            setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_1,
                    UiTokens.SPACE_1, UiTokens.SPACE_1, UiTokens.SPACE_2));
            name.putClientProperty("html.disable", Boolean.TRUE);
            summary.putClientProperty("html.disable", Boolean.TRUE);
            JPanel labels = new JPanel();
            labels.setOpaque(false);
            labels.setLayout(new BorderLayout(UiTokens.SPACE_2, 0));
            labels.add(name, BorderLayout.WEST);
            labels.add(summary, BorderLayout.CENTER);
            prefix.setLayout(new BoxLayout(prefix, BoxLayout.X_AXIS));
            prefix.setOpaque(false);
            markerGlyph.setPreferredSize(new Dimension(MARKER_WIDTH, UiTokens.TABLE_ROW_HEIGHT));
            markerGlyph.setMinimumSize(new Dimension(MARKER_WIDTH, 0));
            markerGlyph.setMaximumSize(new Dimension(MARKER_WIDTH, Integer.MAX_VALUE));
            markerGlyph.setFont(UiTokens.body(markerGlyph.getFont()).deriveFont(Font.BOLD));
            markerGlyph.putClientProperty("html.disable", Boolean.TRUE);
            markerGlyph.setVisible(false);
            markerGap.setVisible(false);
            prefix.add(markerGlyph);
            prefix.add(markerGap);
            prefix.add(icon);
            add(prefix, BorderLayout.WEST);
            add(labels, BorderLayout.CENTER);
            name.setFont(UiTokens.body(name.getFont()));
            summary.setFont(UiTokens.caption(summary.getFont()));
        }

        void applyFont(Font baseFont) {
            name.setFont(UiTokens.body(baseFont));
            summary.setFont(UiTokens.caption(baseFont));
            markerGlyph.setFont(UiTokens.body(baseFont).deriveFont(Font.BOLD));
        }

        @Override
        public void setBackground(Color background) {
            super.setBackground(rowMarker != null && !rowSelected ? markerTint(rowMarker) : background);
            // The look and feel swaps in its own selection color after applyRowStyle.
            if (rowSelected && background != null) {
                name.setForeground(ThemeColors.readable(name.getForeground(), background));
                summary.setForeground(ThemeColors.readable(summary.getForeground(), background));
            }
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            if ((rowMarker != null && !rowSelected) || rowAgentActive) {
                Graphics2D tintGraphics = (Graphics2D) graphics.create();
                try {
                    if (rowMarker != null && !rowSelected) {
                        tintGraphics.setColor(getBackground());
                        tintGraphics.fillRect(0, 0, getWidth(), getHeight());
                    } else if (rowAgentActive) {
                        tintGraphics.setColor(agentActivityTint());
                        tintGraphics.fillRect(0, 0, getWidth(), getHeight());
                    }
                    if (rowAgentActive) {
                        tintGraphics.setColor(ThemeColors.accent());
                        tintGraphics.fillRect(0, 2, 2, Math.max(0, getHeight() - 4));
                    }
                } finally {
                    tintGraphics.dispose();
                }
            }
            super.paintComponent(graphics);
        }

        private Color agentActivityTint() {
            if (MotionPreference.isReduceMotionEnabled()) {
                return ThemeColors.accentSoft();
            }
            float pulse = (float) ((Math.sin(activityPulsePhase) + 1.0) * 0.5);
            float ratio = (ThemeColors.isDark() ? 0.14f : 0.08f) + pulse * 0.10f;
            return ThemeColors.blend(ThemeColors.accent(), ThemeColors.canvas(), ratio);
        }

        @Override
        public Component getTreeCellRendererComponent(
                JTree source, Object value, boolean selected, boolean expanded, boolean leaf, int row, boolean hasFocus) {
            PlanPeekFilter.FilteredRow filtered = value instanceof PlanPeekFilter.FilteredRow f ? f : null;
            Object unwrapped = filtered != null ? filtered.source : value;
            if (unwrapped instanceof JMeterTreeNode || unwrapped instanceof PlanPeekChanges.PeekRow) {
                PlanPeekChanges.PeekRow peekRow = unwrapped instanceof PlanPeekChanges.PeekRow rowValue
                        ? rowValue : null;
                JMeterTreeNode node = peekRow == null
                        ? (JMeterTreeNode) unwrapped : peekRow.live;
                NodeChange change = peekRow == null ? null : peekRow.change;
                rowMarker = peekRow == null ? null : peekRow.marker;
                rowAncestorOnly = filtered != null && !filtered.directMatch;
                rowAgentActive = node != null && node == activeAgentNode;
                rowTree = source;
                rowPath = source.getPathForRow(row);
                String nodeName;
                String rowSummary;
                if (node == null && change != null && rowMarker == Kind.ADDED) {
                    PathEntry path = change.afterPath().isEmpty()
                            ? null : change.afterPath().get(change.afterPath().size() - 1);
                    icon.setIcon(path == null ? null : PlanReviewCard.icon(path));
                    nodeName = addedName(change);
                    rowSummary = "";
                } else {
                    Icon nodeIcon = node.getIcon();
                    icon.setIcon(node.isEnabled() || nodeIcon == null ? nodeIcon : ActionIcons.mutedIcon(nodeIcon));
                    String liveName = node.getName();
                    nodeName = plainText(liveName == null || liveName.isBlank()
                            ? node.getStaticLabel() : liveName);
                    rowSummary = PlanPeekDetails.summary(node.getTestElement());
                    if (!node.isEnabled()) {
                        rowSummary = rowSummary.isBlank() ? "disabled" : rowSummary + " · disabled";
                    }
                }
                String highlight = searchQuery == null ? "" : searchQuery.trim();
                markerGlyph.setText(markerGlyphText(rowMarker));
                boolean showMarkers = preview != null;
                markerGlyph.setVisible(showMarkers);
                markerGap.setVisible(showMarkers);
                summary.setFullText(rowSummary);
                summary.setHighlightQuery(highlight);
                summary.setVisible(!rowSummary.isBlank());
                name.setText(nodeName);
                name.setHighlightQuery(highlight);
                name.setStrikethrough(rowMarker == Kind.REMOVED);
                rowNode = node;
                rowSelected = selected;
                rowHover = !selected && rowPath != null && rowPath.equals(hoverPath);
                applyRowStyle(node, rowMarker, selected);
            }
            return this;
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension natural = super.getPreferredSize();
            if (rowTree == null || rowPath == null || !(rowTree.getUI() instanceof BasicTreeUI treeUI)) {
                return natural;
            }
            JViewport viewport = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, rowTree);
            int extentWidth = viewport == null ? rowTree.getWidth() : viewport.getExtentSize().width;
            if (extentWidth <= 0) {
                return natural;
            }
            int depth = rowPath.getPathCount() - 1;
            int depthOffset = (rowTree.isRootVisible() ? 0 : -1) + (rowTree.getShowsRootHandles() ? 1 : 0);
            int rowX = rowTree.getInsets().left
                    + (treeUI.getLeftChildIndent() + treeUI.getRightChildIndent()) * (depth + depthOffset);
            Insets insets = getInsets();
            int iconWidth = icon.getIcon() == null ? 0 : icon.getPreferredSize().width;
            int labelGap = summary.isVisible() ? UiTokens.SPACE_2 : 0;
            int markerSpacing = markerGlyph.isVisible() ? MARKER_WIDTH + UiTokens.SPACE_1 : 0;
            int minimumWidth = insets.left + insets.right + markerSpacing + iconWidth + UiTokens.SPACE_1
                    + labelGap + name.getPreferredSize().width;
            int availableWidth = extentWidth - rowX - insets.right;
            int rowWidth = rowMarker != null && !rowSelected
                    ? availableWidth : Math.min(natural.width, availableWidth);
            return new Dimension(Math.max(minimumWidth, rowWidth), natural.height);
        }

        private void applyRowStyle(JMeterTreeNode node, Kind marker, boolean selected) {
            boolean muted = rowAncestorOnly || marker == Kind.REMOVED || (node != null && !node.isEnabled());
            Color background;
            if (selected) {
                background = ThemeColors.selectedBackground();
            } else if (marker != null) {
                background = markerTint(marker);
            } else if (rowHover) {
                background = ThemeColors.hoverBackground();
            } else {
                background = ThemeColors.canvas();
            }
            name.setForeground(muted ? ThemeColors.secondaryText(background) : ThemeColors.foreground());
            summary.setForeground(ThemeColors.secondaryText(background));
            markerGlyph.setForeground(ThemeColors.readable(markerColor(marker), background));
            setBackground(background);
            setOpaque(selected || marker != null || rowHover);
        }

        void refreshTheme() {
            if (rowTree != null) {
                applyRowStyle(rowNode, rowMarker, rowSelected);
            }
        }
    }

    private static String markerGlyphText(Kind marker) {
        if (marker == null) {
            return "";
        }
        return switch (marker) {
            case ADDED -> "+";
            case CHANGED -> "~";
            case REMOVED -> "−";
            case MOVED -> "↕";
        };
    }

    private static Color markerColor(Kind marker) {
        if (marker == null) {
            return ThemeColors.secondaryText();
        }
        return switch (marker) {
            case ADDED -> ThemeColors.success();
            case CHANGED -> ThemeColors.warning();
            case REMOVED -> ThemeColors.error();
            case MOVED -> ThemeColors.accent();
        };
    }

    private static Color markerTint(Kind marker) {
        return ThemeColors.blend(markerColor(marker), ThemeColors.canvas(), ThemeColors.isDark() ? 0.22f : 0.16f);
    }

    private static Color matchHighlightColor() {
        return ThemeColors.isDark()
                ? ThemeColors.blend(ThemeColors.warning(), ThemeColors.canvas(), 0.90f)
                : ThemeColors.blend(ThemeColors.warning(), ThemeColors.canvas(), 0.24f);
    }

    private static Color matchHighlightForeground() {
        return ThemeColors.codeBackground();
    }

    static List<int[]> findMatchSpans(String text, String query, int offset) {
        if (text == null || text.isEmpty() || query == null || query.isBlank() || offset >= text.length()) {
            return List.of();
        }
        String q = query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            return List.of();
        }
        int safeOffset = Math.max(0, offset);
        StringBuilder folded = new StringBuilder(text.length() - safeOffset);
        List<Integer> origStarts = new ArrayList<>(text.length() - safeOffset);
        List<Integer> origEnds = new ArrayList<>(text.length() - safeOffset);
        int pos = safeOffset;
        while (pos < text.length()) {
            int cp = text.codePointAt(pos);
            int charCount = Character.charCount(cp);
            String lowerCp = new String(Character.toChars(cp)).toLowerCase(Locale.ROOT);
            for (int k = 0; k < lowerCp.length(); k++) {
                folded.append(lowerCp.charAt(k));
                origStarts.add(pos);
                origEnds.add(pos + charCount);
            }
            pos += charCount;
        }
        String lower = folded.toString();
        List<int[]> spans = new ArrayList<>();
        int from = 0;
        while (from < lower.length()) {
            int idx = lower.indexOf(q, from);
            if (idx < 0) {
                break;
            }
            int endIdx = idx + q.length() - 1;
            int start = Math.max(safeOffset, Math.min(text.length(), origStarts.get(idx)));
            int end = Math.max(start, Math.min(text.length(), origEnds.get(endIdx)));
            if (end > start) {
                spans.add(new int[] {start, end});
            }
            from = idx + q.length();
        }
        return spans;
    }

    /**
     * Paints one line with its search matches boxed. Text, boxes and matched-letter colors all come
     * from one layout, so a box always sits on its letters and matched letters are drawn once (they
     * used to be measured and drawn again on top, which drifted at Windows display scaling).
     *
     * @return the painted width
     */
    private static float paintHighlightedLine(
            Graphics2D g2, String text, String query, Font font, Color foreground, int x, int height) {
        if (text == null || text.isEmpty() || font == null) {
            return 0f;
        }
        int offset = text.startsWith("\u200b") ? 1 : 0;
        List<int[]> spans = query == null || query.isBlank() ? List.of() : findMatchSpans(text, query, offset);
        java.util.BitSet matched = new java.util.BitSet();
        for (int[] span : spans) {
            matched.set(span[0], span[1]);
        }
        // Matched letters only change color, never font, so the line measures the same with or
        // without a search and the boxes below sit on the same letters that get recolored.
        Color matchedForeground = ThemeColors.isDark() ? matchHighlightForeground() : foreground;
        TextRendering.Line line = TextRendering.line(text, font, foreground, matched, font, matchedForeground);
        if (line == null) {
            return 0f;
        }
        FontMetrics metrics = g2.getFontMetrics(font);
        int boxY = Math.max(0, (height - metrics.getHeight()) / 2);
        if (!spans.isEmpty()) {
            Graphics2D boxes = (Graphics2D) g2.create();
            try {
                boxes.setColor(matchHighlightColor());
                boxes.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                for (int[] span : spans) {
                    // Mixed-direction text can split one match into separate pieces on screen.
                    for (java.awt.geom.Rectangle2D box : line.visualBoxes(span[0], span[1])) {
                        if (box.getWidth() > 0) {
                            boxes.fill(new RoundRectangle2D.Float((float) (x + box.getX()) - 1f, boxY,
                                    (float) box.getWidth() + 2f, Math.max(1, metrics.getHeight()), 4f, 4f));
                        }
                    }
                }
            } finally {
                boxes.dispose();
            }
        }
        line.draw(g2, x, (height - metrics.getHeight()) / 2f + metrics.getAscent());
        return line.advance();
    }

    static final class StrikeLabel extends JLabel {
        private boolean strikethrough;
        private String highlightQuery = "";

        void setStrikethrough(boolean value) {
            strikethrough = value;
            repaint();
        }

        boolean isStrikethrough() {
            return strikethrough;
        }

        void setHighlightQuery(String query) {
            String next = query == null ? "" : query.trim();
            if (!next.equals(highlightQuery)) {
                highlightQuery = next;
                repaint();
            }
        }

        String highlightQuery() {
            return highlightQuery;
        }

        /**
         * Sized for the width {@link #paintHighlightedLine} paints, which every name uses, with or
         * without a search, so the name keeps its ending and does not shift as the query changes.
         */
        @Override
        public Dimension getPreferredSize() {
            Dimension base = super.getPreferredSize();
            String text = getText();
            if (isPreferredSizeSet() || text == null || text.isEmpty() || getFont() == null) {
                return base;
            }
            int swingWidth = SwingUtilities.computeStringWidth(getFontMetrics(getFont()), text);
            int layoutWidth = TextRendering.width(text, getFont());
            return new Dimension(Math.max(0, base.width - swingWidth + layoutWidth), base.height);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            String text = getText();
            if (text == null || text.isEmpty()) {
                super.paintComponent(graphics);
                return;
            }
            Graphics2D g2 = (Graphics2D) graphics.create();
            try {
                Insets insets = getInsets();
                // Paint the line once from a single layout (see paintHighlightedLine), search or not.
                if (isOpaque()) {
                    g2.setColor(getBackground());
                    g2.fillRect(0, 0, getWidth(), getHeight());
                }
                float width = paintHighlightedLine(g2, text, highlightQuery, getFont(), getForeground(),
                        insets.left, getHeight());
                if (strikethrough) {
                    g2.setColor(getForeground());
                    FontMetrics metrics = g2.getFontMetrics(getFont());
                    int y = (getHeight() - metrics.getHeight()) / 2
                            + metrics.getAscent() - metrics.getDescent() / 3;
                    g2.drawLine(insets.left, y, insets.left + Math.round(width), y);
                }
            } finally {
                g2.dispose();
            }
        }
    }

    static final class EllipsizedLabel extends JLabel {
        private String fullText = "";
        private String highlightQuery = "";
        private boolean underline;

        void setFullText(String text) {
            fullText = plainText(text == null ? "" : text);
            super.setText(fullText);
            setToolTipText(fullText.isBlank() ? null : plainText(fullText));
            repaint();
        }

        void setHighlightQuery(String query) {
            String next = query == null ? "" : query.trim();
            if (!next.equals(highlightQuery)) {
                highlightQuery = next;
                repaint();
            }
        }

        void setUnderline(boolean underline) {
            if (this.underline != underline) {
                this.underline = underline;
                repaint();
            }
        }

        String highlightQuery() {
            return highlightQuery;
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension preferred = super.getPreferredSize();
            if (isPreferredSizeSet() || fullText.isEmpty() || getFont() == null) {
                return preferred;
            }
            // Reserve the width paintHighlightedLine paints, so a summary that fits is not ellipsized.
            int swingWidth = SwingUtilities.computeStringWidth(getFontMetrics(getFont()), fullText);
            int layoutWidth = TextRendering.width(fullText, getFont());
            return new Dimension(Math.max(0, preferred.width - swingWidth + layoutWidth), preferred.height);
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, super.getMinimumSize().height);
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, super.getPreferredSize().height);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g2 = (Graphics2D) graphics.create();
            try {
                Insets insets = getInsets();
                int availableWidth = Math.max(0, getWidth() - insets.left - insets.right);
                String display = ellipsize(fullText, getFont(), availableWidth);
                float width = paintHighlightedLine(g2, display, highlightQuery, getFont(), getForeground(),
                        insets.left, getHeight());
                if (underline && !display.isEmpty()) {
                    FontMetrics metrics = g2.getFontMetrics(getFont());
                    int underlineY = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent() + 1;
                    g2.setColor(getForeground());
                    g2.drawLine(insets.left, underlineY, insets.left + Math.round(width), underlineY);
                }
            } finally {
                g2.dispose();
            }
        }

        /** Cuts the text to fit, measured the way {@link #paintHighlightedLine} paints it. */
        private static String ellipsize(String text, Font font, int availableWidth) {
            if (text.isEmpty() || availableWidth <= 0) {
                return "";
            }
            if (TextRendering.width(text, font) <= availableWidth) {
                return text;
            }
            String ellipsis = "\u2026";
            if (TextRendering.width(ellipsis, font) > availableWidth) {
                return "";
            }
            int low = 0;
            int high = text.length();
            while (low < high) {
                int middle = (low + high + 1) / 2;
                if (TextRendering.width(text.substring(0, middle) + ellipsis, font) <= availableWidth) {
                    low = middle;
                } else {
                    high = middle - 1;
                }
            }
            return text.substring(0, low) + ellipsis;
        }
    }

    private static final class DetailsContentPanel extends JPanel implements Scrollable {
        @Override
        public Dimension getPreferredSize() {
            int width = getParent() instanceof JViewport viewport
                    ? viewport.getExtentSize().width : getWidth();
            if (width <= 0) {
                Dimension preferred = super.getPreferredSize();
                width = preferred.width;
                if (width <= 0) {
                    return preferred;
                }
            }
            return new Dimension(width, preferredHeightAtWidth(width));
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        int preferredHeightAtWidth(int width) {
            Insets insets = getInsets();
            int childWidth = Math.max(0, width - insets.left - insets.right);
            int height = insets.top + insets.bottom;
            for (Component child : getComponents()) {
                if (!child.isVisible()) {
                    continue;
                }
                if (child instanceof MeasurableCard card) {
                    height += card.preferredHeightAtWidth(childWidth);
                } else {
                    height += child.getPreferredSize().height;
                }
            }
            return height;
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return Math.max(1, orientation == SwingConstants.VERTICAL ? visibleRect.height : visibleRect.width);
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
