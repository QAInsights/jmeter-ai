package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.InputMap;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JTextField;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.JTextArea;
import javax.swing.JTree;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.TextUI;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.TreeModelEvent;
import javax.swing.event.TreeModelListener;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreeCellRenderer;
import javax.swing.tree.TreePath;
import javax.swing.JTextPane;
import javax.swing.plaf.basic.BasicTreeUI;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import javax.swing.text.View;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.JMeterGUIComponent;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.samplers.Sampler;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.ds.DsPopup;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Kind;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeChange;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.PathEntry;
import org.qainsights.jmeter.ai.agent.jmeter.PlanPreview;

final class PlanPeekPanel extends JPanel {
    private static final int MIN_WIDTH = 200;
    private static final int PREFERRED_MIN_WIDTH = 240;
    private static final int MAX_WIDTH = 380;
    private static final int MARKER_WIDTH = UiTokens.SPACE_4;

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
    private final DetailsContentPanel details = new DetailsContentPanel();
    private final JPanel content = new JPanel();
    private final DsPill changesPill = new DsPill("", DsPill.Tone.WARNING);
    private final DetailRow reviewNoticeRow = new DetailRow("Review");
    private final ChangesDetailRow changesRow = new ChangesDetailRow();
    private final DetailRow movedToRow = new DetailRow("Moved to");
    private final DetailRow typeRow = new DetailRow("Type");
    private final RequestDetailRow requestRow = new RequestDetailRow();
    private final DetailRow assertionsRow = new DetailRow("Assertions");
    private final VariablesDetailRow variablesRow = new VariablesDetailRow();
    private JScrollPane detailsScroll;
    private final QuietButton pinButton = new QuietButton("").iconOnly(UiTokens.ICON_BUTTON_SIZE);
    private final QuietButton closeButton = new QuietButton("").iconOnly(UiTokens.ICON_BUTTON_SIZE);
    private final DsButton editButton = new DsButton("Edit in IDE", DsButton.Kind.OUTLINED).compact();

    private final JTextField searchField = new JTextField();
    private final JLabel searchIcon = new JLabel(ActionIcons.search(UiTokens.MESSAGE_ACTION_ICON_SIZE));
    private final JLabel matchCount = new JLabel();
    private final QuietButton prevMatchButton = iconButton("Previous match (Shift+Enter)", ActionIcons.chevronUp(UiTokens.MESSAGE_ACTION_ICON_SIZE));
    private final QuietButton nextMatchButton = iconButton("Next match (Enter)", ActionIcons.chevronDown(UiTokens.MESSAGE_ACTION_ICON_SIZE));
    private final QuietButton clearSearchButton = iconButton("Clear search (Esc)", ActionIcons.close(UiTokens.MESSAGE_ACTION_ICON_SIZE));
    private final QuietButton expandAllButton = iconButton("Expand all", ActionIcons.expandAll(UiTokens.MESSAGE_ACTION_ICON_SIZE));
    private final QuietButton collapseAllButton = iconButton("Collapse all", ActionIcons.collapseAll(UiTokens.MESSAGE_ACTION_ICON_SIZE));
    private final DsPill allChip = new DsPill("All", DsPill.Tone.ACCENT);
    private final DsPill requestsChip = new DsPill("Requests", DsPill.Tone.NEUTRAL);
    private final DsPill warningsChip = new DsPill("Warnings", DsPill.Tone.NEUTRAL).withStatusDot(true);
    private final DsPill changesChip = new DsPill("Changes", DsPill.Tone.NEUTRAL).withStatusDot(true);
    private final JLabel censusLabel = new JLabel("");
    private final DsPill warningFooter = new DsPill("", DsPill.Tone.WARNING).withStatusDot(true);

    private final DetailRow sectionsRow = new DetailRow("Details");
    private final DetailRow headersRow = new DetailRow("Headers");
    private final DetailRow parametersRow = new DetailRow("Parameters");
    private final DetailRow bodyRow = new DetailRow("Body");
    private final DetailRow codeRow = new DetailRow("Script / expression");
    private final DetailRow extractorsRow = new DetailRow("Extractors");
    private final DetailRow definesRow = new DetailRow("Defines variables");

    private String searchQuery = "";
    private String activeFilter = "all";
    private final List<TreePath> matchPaths = new ArrayList<>();
    private int matchCursor = -1;
    private TreePath hoverPath;
    private Consumer<String> mentionHandler;
    private int userWidth;
    private boolean resizingWidth;
    private int dragStartX;
    private int dragStartWidth;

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
    private Container widthParent;
    private boolean pinned;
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
        return value != null && BasicHTML.isHTMLString(value) ? "​" + value : value;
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
        add(createResizeHandle(), BorderLayout.WEST);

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
        tree.addTreeSelectionListener(event -> refreshSelection());
        MouseAdapter rowMouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent event) {
                TreePath path = pathForFullRow(event.getX(), event.getY());
                if (path != null && SwingUtilities.isLeftMouseButton(event)) {
                    tree.setSelectionPath(path);
                }
                if (event.isPopupTrigger()) {
                    showTreeMenu(event);
                }
            }

            @Override
            public void mouseClicked(MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event) && event.getClickCount() == 2) {
                    TreePath path = pathForFullRow(event.getX(), event.getY());
                    if (path != null) {
                        tree.setSelectionPath(path);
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

            @Override
            public void mouseDragged(MouseEvent event) {
                if (resizingWidth) {
                    int delta = dragStartX - event.getXOnScreen();
                    int available = getParent() == null ? 560
                            : Math.max(240, getParent().getWidth() - reservedWidth.getAsInt());
                    userWidth = Math.max(240, Math.min(560, Math.min(available, dragStartWidth + delta)));
                    revalidate();
                    repaint();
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
            public void actionPerformed(java.awt.event.ActionEvent event) {
                editSelectedNode();
            }
        });

        JScrollPane treeScroll = DsScrollPane.style(new JScrollPane(tree));
        treeScroll.setBorder(BorderFactory.createEmptyBorder());
        treeScroll.setOpaque(false);
        treeScroll.getViewport().setOpaque(false);
        treeScroll.getViewport().addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                tree.repaint();
            }
        });
        details.setLayout(new BoxLayout(details, BoxLayout.Y_AXIS));
        details.setOpaque(false);
        placeholder.setFont(UiTokens.body(placeholder.getFont()));
        details.add(placeholder);
        setDetailsOrder(null);
        detailsScroll = new JScrollPane(
                details, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        DsScrollPane.style(detailsScroll, false);
        detailsScroll.setOpaque(false);
        detailsScroll.getViewport().setOpaque(false);
        content.setLayout(new DetailsLayout(treeScroll, detailsScroll, details));
        content.add(treeScroll);
        content.add(detailsScroll);
        content.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                revalidateDetailsAtCurrentWidth();
            }
        });
        add(content, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout());
        footer.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2));
        footer.setOpaque(false);
        editButton.setEnabled(false);
        editButton.getAccessibleContext().setAccessibleName("Edit in IDE");
        editButton.addActionListener(event -> editSelectedNode());
        livePlan.setFont(UiTokens.caption(livePlan.getFont()));
        livePlan.setForeground(ThemeColors.secondaryText());
        footer.add(livePlan, BorderLayout.WEST);

        censusLabel.setFont(UiTokens.caption(censusLabel.getFont()));
        censusLabel.setForeground(ThemeColors.secondaryText());
        warningFooter.setVisible(false);
        warningFooter.onClick(() -> setActiveFilter("warnings"));
        QuietButton mentionButton = iconButton("Mention in chat (@)", ActionIcons.mention(UiTokens.MESSAGE_ACTION_ICON_SIZE));
        QuietButton copyButton = iconButton("Copy URL or element path", ActionIcons.copy(UiTokens.MESSAGE_ACTION_ICON_SIZE));
        mentionButton.addActionListener(event -> mentionSelected());
        copyButton.addActionListener(event -> copySelectedPath());
        JPanel footerActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
        footerActions.setOpaque(false);
        footerActions.add(censusLabel);
        footerActions.add(warningFooter);
        footerActions.add(mentionButton);
        footerActions.add(copyButton);
        footer.add(footerActions, BorderLayout.EAST);
        add(footer, BorderLayout.SOUTH);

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
            public void actionPerformed(java.awt.event.ActionEvent event) {
                if (isSearchActive()) {
                    clearSearch();
                    return;
                }
                PlanPeekPanel.this.closeAction.run();
            }
        });
        getActionMap().put("focusPeekSearch", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) {
                searchField.requestFocusInWindow();
                searchField.selectAll();
            }
        });
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0) {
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
        UIManager.addPropertyChangeListener(themeListener);
        if (isShowing()) {
            bindModel();
        }
    }

    @Override
    public void removeNotify() {
        UIManager.removePropertyChangeListener(themeListener);
        unbindModel();
        super.removeNotify();
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (tree != null) {
            refreshTheme();
        }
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
        if (boundModel != null) {
            boundModel.removeTreeModelListener(modelListener);
        }
        boundModel = null;
        rootNode = null;
        selectedNode = null;
        selectedRow = null;
        overlayModel = null;
        tree.clearSelection();
        tree.setModel(emptyTreeModel());
        refreshDetails(null, null);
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
            tree.setModel(boundModel);
            overlayModel = null;
            expandPlanAndThreadGroups();
            refreshSelection();
        } else {
            rebuildOverlay();
        }
    }

    void showChanges(PlanPreview nextPreview) {
        preview = Objects.requireNonNull(nextPreview);
        int count = preview.changes().groups().stream().mapToInt(group -> group.nodes().size()).sum();
        changesPill.setText(count + " changes · not applied");
        changesPill.setVisible(true);
        if (isShowing() && boundModel != null) {
            rebuildOverlay();
        }
    }

    void clearChanges(PlanPreview settledPreview) {
        if (preview != settledPreview) {
            return;
        }
        preview = null;
        overlayModel = null;
        changesPill.setVisible(false);
        if (boundModel != null) {
            JMeterTreeNode selected = selectedNode;
            tree.setModel(boundModel);
            expandPlanAndThreadGroups();
            if (selected != null && isInBoundModel(selected)) {
                tree.setSelectionPath(new TreePath(selected.getPath()));
            } else {
                tree.clearSelection();
            }
        }
        refreshSelection();
    }

    private void refreshFromLiveModel() {
        if (preview != null && boundModel != null) {
            rebuildOverlay();
        } else {
            refreshSelection();
        }
    }

    private void rebuildOverlay() {
        if (boundModel == null || rootNode == null || preview == null) {
            return;
        }
        JMeterTreeNode liveSelection = selectedNode;
        PlanPeekChanges.PeekRow selectedBefore = selectedRow;
        var selectedId = selectedBefore == null || selectedBefore.change == null
                ? null : selectedBefore.change.id();
        overlayModel = PlanPeekChanges.build(rootNode, preview);
        tree.setModel(overlayModel);
        expandPlanAndThreadGroups();
        PlanPeekChanges.PeekRow target = findRow(
                (PlanPeekChanges.PeekRow) overlayModel.getRoot(), liveSelection, selectedId);
        if (target != null) {
            tree.setSelectionPath(new TreePath(target.getPath()));
        } else {
            tree.clearSelection();
        }
        refreshSelection();
    }

    private static PlanPeekChanges.PeekRow findRow(
            PlanPeekChanges.PeekRow root, JMeterTreeNode live, PlanChangeSet.NodeId id) {
        Enumeration<?> rows = root.preorderEnumeration();
        while (rows.hasMoreElements()) {
            PlanPeekChanges.PeekRow row = (PlanPeekChanges.PeekRow) rows.nextElement();
            if (live != null && row.live == live
                    || id != null && row.change != null && id.equals(row.change.id())) {
                return row;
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
                    Object[] path = row.getPath();
                    for (int i = 1; i < path.length - 1; i++) {
                        tree.expandPath(new TreePath(Arrays.copyOf(path, i + 1)));
                    }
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

    private void refreshSelection() {
        Object selected = tree.getLastSelectedPathComponent();
        if (selected instanceof PlanPeekChanges.PeekRow row) {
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
        editButton.setEnabled(selectedNode != null && switchWorkspaceView != null);
        editButton.setToolTipText(selectedRow != null && selectedRow.marker == Kind.ADDED
                ? "Not in the plan until you accept." : null);
        updateCensus();
    }

    private void refreshDetails(JMeterTreeNode node, PlanPeekChanges.PeekRow row) {
        if (node == null || rootNode == null) {
            if (row == null) {
                placeholder.setVisible(true);
                typeRow.setValue("");
                reviewNoticeRow.setValue("");
                changesRow.setChanges(null, false);
                movedToRow.setValue("");
                requestRow.setRequest("", "");
                assertionsRow.setValue("");
                variablesRow.setVariables(List.of());
                clearExtras();
                setDetailsOrder(null);
            } else {
                refreshAddedDetails(row);
            }
        } else {
            placeholder.setVisible(false);
            reviewNoticeRow.setValue("");
            changesRow.setChanges(row == null ? null : row.change, false);
            movedToRow.setValue("");
            PlanPeekDetails.Details selected = PlanPeekDetails.of(node, rootNode);
            typeRow.setValue(selected.type());
            requestRow.setRequest(selected.method(), selected.url());
            assertionsRow.setValue(String.join("\n", selected.assertions()));
            variablesRow.setVariables(selected.variables());
            PlanPeekDetails.Inspection inspection = PlanPeekDetails.inspect(node, rootNode);
            sectionsRow.setValue(formatSections(inspection.sections()));
            headersRow.setValue(formatEntries(inspection.headers()));
            parametersRow.setValue(formatEntries(inspection.parameters()));
            bodyRow.setValue(inspection.body());
            codeRow.setValue(formatCodeBlocks(inspection.codeBlocks()));
            extractorsRow.setValue(formatExtractors(inspection.extractors()));
            definesRow.setValue(inspection.definedVariables().isEmpty()
                    ? "" : String.join(", ", inspection.definedVariables().stream().map(name -> "${" + name + "}").toList()));
            if (row != null && row.change != null) {
                if (row.marker == Kind.REMOVED) {
                    reviewNoticeRow.setValue("Removed by this review, not applied yet.");
                }
                if (row.change.kinds().contains(Kind.MOVED)) {
                    movedToRow.setValue(PlanReviewCard.position(
                            displayPath(row.change.afterPath()), row.change.after().index()));
                }
            }
            setDetailsOrder(row);
        }
        refreshDetailSpacing();
        details.revalidate();
        details.repaint();
        revalidateDetailsAtCurrentWidth();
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
        typeRow.setValue(type);
        reviewNoticeRow.setValue("Added by this review, not applied yet.");
        changesRow.setChanges(change, true);
        movedToRow.setValue("");
        requestRow.setRequest("", "");
        assertionsRow.setValue("");
        variablesRow.setVariables(List.of());
        clearExtras();
        setDetailsOrder(row);
    }

    private void setDetailsOrder(PlanPeekChanges.PeekRow row) {
        details.removeAll();
        details.add(placeholder);
        List<Component> rows = new ArrayList<>();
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
        rows.add(sectionsRow);
        rows.add(headersRow);
        rows.add(parametersRow);
        rows.add(bodyRow);
        rows.add(codeRow);
        rows.add(assertionsRow);
        rows.add(extractorsRow);
        rows.add(definesRow);
        rows.add(variablesRow);
        for (int i = 0; i < rows.size(); i++) {
            if (i > 0) {
                details.add(Box.createVerticalStrut(UiTokens.SPACE_2));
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
        // Force a selection event even when the node was already selected before Agent view.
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
        setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, ThemeColors.separator()));
        tree.setBackground(ThemeColors.canvas());
        tree.setForeground(ThemeColors.foreground());
        title.setForeground(ThemeColors.foreground());
        livePlan.setForeground(ThemeColors.secondaryText());
        placeholder.setForeground(ThemeColors.secondaryText());
        typeRow.refreshTheme();
        reviewNoticeRow.refreshTheme();
        changesRow.refreshTheme();
        movedToRow.refreshTheme();
        requestRow.refreshTheme();
        assertionsRow.refreshTheme();
        variablesRow.refreshTheme();
        sectionsRow.refreshTheme();
        headersRow.refreshTheme();
        parametersRow.refreshTheme();
        bodyRow.refreshTheme();
        codeRow.refreshTheme();
        extractorsRow.refreshTheme();
        definesRow.refreshTheme();
        searchField.setForeground(ThemeColors.foreground());
        searchField.setCaretColor(ThemeColors.foreground());
        searchIcon.setForeground(ThemeColors.secondaryText());
        matchCount.setForeground(ThemeColors.secondaryText());
        censusLabel.setForeground(ThemeColors.secondaryText());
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
        clearSearchButton.setVisible(false);
        searchIcon.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, UiTokens.SPACE_1));

        JPanel trailing = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
        trailing.setOpaque(false);
        trailing.add(matchCount);
        trailing.add(prevMatchButton);
        trailing.add(nextMatchButton);
        trailing.add(clearSearchButton);
        DsField field = new DsField(searchField, trailing);
        searchField.setToolTipText("Search elements, URLs, variables…");
        searchField.getAccessibleContext().setAccessibleName("Search elements");

        JPanel searchRow = new JPanel(new BorderLayout(UiTokens.SPACE_1, 0));
        searchRow.setOpaque(false);
        searchRow.add(searchIcon, BorderLayout.WEST);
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
        prevMatchButton.addActionListener(event -> stepMatch(-1));
        nextMatchButton.addActionListener(event -> stepMatch(1));
        clearSearchButton.addActionListener(event -> clearSearch());
        return bar;
    }

    private JComponent createResizeHandle() {
        JPanel handle = new JPanel();
        handle.setOpaque(true);
        handle.setBackground(ThemeColors.separator());
        handle.setPreferredSize(new Dimension(5, 0));
        handle.setCursor(Cursor.getPredefinedCursor(Cursor.W_RESIZE_CURSOR));
        handle.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent event) {
                resizingWidth = true;
                dragStartX = event.getXOnScreen();
                dragStartWidth = getWidth();
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                resizingWidth = false;
            }
        });
        handle.addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseDragged(MouseEvent event) {
                if (!resizingWidth) {
                    return;
                }
                int delta = dragStartX - event.getXOnScreen();
                int available = getParent() == null
                        ? 560 : Math.max(240, getParent().getWidth() - reservedWidth.getAsInt());
                userWidth = Math.max(240, Math.min(560, Math.min(available, dragStartWidth + delta)));
                revalidate();
                repaint();
            }
        });
        return handle;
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
        JPopupMenu menu = new JPopupMenu();
        JMenuItem edit = new JMenuItem("Edit in IDE");
        edit.addActionListener(ev -> editSelectedNode());
        JMenuItem mention = new JMenuItem("Mention in chat");
        mention.addActionListener(ev -> mentionSelected());
        JMenuItem copy = new JMenuItem("Copy URL / path");
        copy.addActionListener(ev -> copySelectedPath());
        menu.add(edit);
        menu.add(mention);
        menu.add(new JSeparator());
        menu.add(copy);
        DsPopup.styleMenu(menu);
        menu.show(event.getComponent(), event.getX(), event.getY());
    }

    private void onSearchChanged() {
        searchQuery = searchField.getText() == null ? "" : searchField.getText();
        matchCursor = 0;
        recomputeMatches();
        if (!matchPaths.isEmpty()) {
            TreePath first = matchPaths.get(0);
            tree.setSelectionPath(first);
            tree.scrollPathToVisible(first);
        }
        updateMatchCount();
    }

    private void recomputeMatches() {
        matchPaths.clear();
        var model = tree.getModel();
        Object root = model == null ? null : model.getRoot();
        if (root instanceof DefaultMutableTreeNode modelRoot) {
            JMeterTreeNode liveRoot = this.rootNode;
            Set<JMeterTreeNode> warnings = "warnings".equals(activeFilter) && liveRoot != null
                    ? PlanPeekDetails.warningNodes(liveRoot) : Set.of();
            String q = searchQuery == null ? "" : searchQuery.trim().toLowerCase(java.util.Locale.ROOT);
            Enumeration<?> enumeration = modelRoot.preorderEnumeration();
            while (enumeration.hasMoreElements()) {
                Object element = enumeration.nextElement();
                if (element == root) {
                    continue;
                }
                if (nodeMatches(element, q, warnings)) {
                    matchPaths.add(new TreePath(((DefaultMutableTreeNode) element).getPath()));
                }
            }
        }
        if (matchCursor < 0 || matchCursor >= matchPaths.size()) {
            matchCursor = matchPaths.isEmpty() ? -1 : 0;
        }
        updateMatchCount();
    }

    private boolean nodeMatches(Object treeNode, String q, Set<JMeterTreeNode> warnings) {
        JMeterTreeNode live = null;
        PlanPeekChanges.PeekRow row = null;
        if (treeNode instanceof PlanPeekChanges.PeekRow peekRow) {
            row = peekRow;
            live = peekRow.live;
        } else if (treeNode instanceof JMeterTreeNode jmeterNode) {
            live = jmeterNode;
        } else {
            return false;
        }
        boolean category = switch (activeFilter) {
            case "requests" -> live != null && live.getTestElement() instanceof Sampler;
            case "warnings" -> live != null && warnings.contains(live);
            case "changes" -> row != null && row.marker != null;
            default -> true;
        };
        if (!category) {
            return false;
        }
        if (q.isEmpty()) {
            return true;
        }
        if (live != null) {
            return PlanPeekDetails.searchableText(live, rootNode).toLowerCase(java.util.Locale.ROOT).contains(q);
        }
        if (row != null && row.change != null) {
            StringBuilder haystack = new StringBuilder();
            haystack.append(row.change.name()).append(' ').append(row.change.className());
            for (PathEntry entry : row.change.afterPath()) {
                haystack.append(' ').append(entry.name());
            }
            return haystack.toString().toLowerCase(java.util.Locale.ROOT).contains(q);
        }
        return false;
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
        recomputeMatches();
        if (!matchPaths.isEmpty()) {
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
        activeFilter = "all";
        updateChipTones();
        searchField.setText("");
        searchQuery = "";
        matchCursor = 0;
        recomputeMatches();
        updateMatchCount();
        searchField.requestFocusInWindow();
    }

    private void updateMatchCount() {
        boolean searching = isSearchActive();
        matchCount.setVisible(searching);
        clearSearchButton.setVisible(searching);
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

    private void mentionSelected() {
        if (mentionHandler == null || selectedNode == null) {
            return;
        }
        String name = selectedNode.getName();
        if (name == null || name.isBlank()) {
            name = selectedNode.getStaticLabel();
        }
        mentionHandler.accept("[" + name + "] ");
    }

    private void copySelectedPath() {
        if (selectedNode == null) {
            return;
        }
        PlanPeekDetails.Details details = PlanPeekDetails.of(selectedNode, rootNode);
        String text = details.url();
        boolean url = text != null && !text.isBlank();
        if (!url) {
            StringBuilder path = new StringBuilder();
            Object[] nodes = selectedNode.getPath();
            for (int i = 1; i < nodes.length; i++) {
                if (path.length() > 0) {
                    path.append(" / ");
                }
                path.append(nodes[i] instanceof JMeterTreeNode node ? node.getName() : String.valueOf(nodes[i]));
            }
            text = path.toString();
        }
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
        DsToast.success(this, url ? "Copied URL" : "Copied element path");
    }

    private void updateCensus() {
        PlanPeekDetails.Census census = rootNode == null
                ? new PlanPeekDetails.Census(0, 0, 0) : PlanPeekDetails.census(rootNode);
        censusLabel.setText(census.threadGroups() + " groups · " + census.requests() + " requests");
        warningFooter.setText(census.warnings() + " undefined var" + (census.warnings() == 1 ? "" : "s"));
        warningFooter.setVisible(census.warnings() > 0);
        updateChipTones();
    }

    private void clearExtras() {
        sectionsRow.setValue("");
        headersRow.setValue("");
        parametersRow.setValue("");
        bodyRow.setValue("");
        codeRow.setValue("");
        extractorsRow.setValue("");
        definesRow.setValue("");
    }

    private static String formatSections(List<PlanPeekDetails.Section> sections) {
        if (sections == null || sections.isEmpty()) {
            return "";
        }
        StringBuilder result = new StringBuilder();
        for (PlanPeekDetails.Section section : sections) {
            if (result.length() > 0) {
                result.append("\n\n");
            }
            result.append(section.title()).append('\n');
            for (PlanPeekDetails.Entry entry : section.entries()) {
                String value = entry.value() == null ? "" : entry.value();
                if (entry.masked()) {
                    value = PlanPeekDetails.maskSecret(value);
                }
                result.append(entry.label()).append(": ").append(value).append('\n');
            }
        }
        return result.toString().trim();
    }

    private static String formatEntries(List<PlanPeekDetails.Entry> entries) {
        if (entries == null || entries.isEmpty()) {
            return "";
        }
        StringBuilder result = new StringBuilder();
        for (PlanPeekDetails.Entry entry : entries) {
            if (result.length() > 0) {
                result.append('\n');
            }
            String value = entry.value() == null ? "" : entry.value();
            if (entry.masked()) {
                value = PlanPeekDetails.maskSecret(value);
            }
            result.append(entry.label()).append(": ").append(value);
        }
        return result.toString();
    }

    private static String formatCodeBlocks(List<PlanPeekDetails.CodeBlock> blocks) {
        if (blocks == null || blocks.isEmpty()) {
            return "";
        }
        StringBuilder result = new StringBuilder();
        for (PlanPeekDetails.CodeBlock block : blocks) {
            if (result.length() > 0) {
                result.append("\n\n");
            }
            result.append(block.label());
            if (block.language() != null && !block.language().isBlank()) {
                result.append(" (").append(block.language()).append(')');
            }
            result.append(":\n").append(block.code() == null ? "" : block.code());
        }
        return result.toString();
    }

    private static String formatExtractors(List<PlanPeekDetails.ExtractorUse> extractors) {
        if (extractors == null || extractors.isEmpty()) {
            return "";
        }
        StringBuilder result = new StringBuilder();
        for (PlanPeekDetails.ExtractorUse extractor : extractors) {
            if (result.length() > 0) {
                result.append('\n');
            }
            result.append("${").append(extractor.variable()).append("} ← ")
                    .append(extractor.expression() == null ? "" : extractor.expression());
        }
        return result.toString();
    }

    private static DefaultTreeModel emptyTreeModel() {
        return new DefaultTreeModel(new DefaultMutableTreeNode());
    }

    private static final class DetailsLayout implements LayoutManager {
        private final JScrollPane treeScroll;
        private final JScrollPane detailsScroll;
        private final DetailsContentPanel details;

        DetailsLayout(JScrollPane treeScroll, JScrollPane detailsScroll, DetailsContentPanel details) {
            this.treeScroll = treeScroll;
            this.detailsScroll = detailsScroll;
            this.details = details;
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
                Dimension treeSize = treeScroll.getPreferredSize();
                Dimension detailsSize = detailsScroll.getPreferredSize();
                int width = Math.max(treeSize.width, Math.min(MAX_WIDTH, detailsSize.width));
                int height = treeSize.height + detailsSize.height;
                return new Dimension(
                        width + insets.left + insets.right,
                        height + insets.top + insets.bottom);
            }
        }

        @Override
        public Dimension minimumLayoutSize(Container parent) {
            synchronized (parent.getTreeLock()) {
                Insets insets = parent.getInsets();
                Dimension treeSize = treeScroll.getMinimumSize();
                Dimension detailsSize = detailsScroll.getMinimumSize();
                return new Dimension(
                        Math.max(treeSize.width, detailsSize.width) + insets.left + insets.right,
                        treeSize.height + detailsSize.height + insets.top + insets.bottom);
            }
        }

        @Override
        public void layoutContainer(Container parent) {
            synchronized (parent.getTreeLock()) {
                Insets insets = parent.getInsets();
                int width = Math.max(0, parent.getWidth() - insets.left - insets.right);
                int height = Math.max(0, parent.getHeight() - insets.top - insets.bottom);
                if (width == 0 || height == 0) {
                    treeScroll.setBounds(insets.left, insets.top, width, height);
                    detailsScroll.setBounds(insets.left, insets.top + height, width, 0);
                    return;
                }

                int maxDetailsHeight = (int) Math.round(height * 0.45d);
                int viewportWidth = viewportWidth(width, false);
                int naturalHeight = details.preferredHeightAtWidth(viewportWidth) + detailsScrollVerticalInsets();
                if (naturalHeight > maxDetailsHeight) {
                    viewportWidth = viewportWidth(width, true);
                    naturalHeight = details.preferredHeightAtWidth(viewportWidth) + detailsScrollVerticalInsets();
                }
                int detailsHeight = Math.min(naturalHeight, maxDetailsHeight);
                treeScroll.setBounds(insets.left, insets.top, width, height - detailsHeight);
                detailsScroll.setBounds(insets.left, insets.top + height - detailsHeight, width, detailsHeight);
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

        @Override
        public void setBackground(Color background) {
            super.setBackground(rowMarker != null && !rowSelected ? markerTint(rowMarker) : background);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            if (rowMarker != null && !rowSelected) {
                Graphics tintGraphics = graphics.create();
                try {
                    tintGraphics.setColor(getBackground());
                    tintGraphics.fillRect(0, 0, getWidth(), getHeight());
                } finally {
                    tintGraphics.dispose();
                }
            }
            super.paintComponent(graphics);
        }

        @Override
        public java.awt.Component getTreeCellRendererComponent(
                JTree source, Object value, boolean selected, boolean expanded, boolean leaf, int row, boolean hasFocus) {
            if (value instanceof JMeterTreeNode || value instanceof PlanPeekChanges.PeekRow) {
                PlanPeekChanges.PeekRow peekRow = value instanceof PlanPeekChanges.PeekRow rowValue
                        ? rowValue : null;
                JMeterTreeNode node = peekRow == null
                        ? (JMeterTreeNode) value : peekRow.live;
                NodeChange change = peekRow == null ? null : peekRow.change;
                rowMarker = peekRow == null ? null : peekRow.marker;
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
                markerGlyph.setText(markerGlyphText(rowMarker));
                boolean showMarkers = preview != null;
                markerGlyph.setVisible(showMarkers);
                markerGap.setVisible(showMarkers);
                summary.setFullText(rowSummary);
                summary.setVisible(!rowSummary.isBlank());
                name.setText(nodeName);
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
            Color foreground = marker == Kind.REMOVED || node != null && !node.isEnabled()
                    ? ThemeColors.secondaryText() : ThemeColors.foreground();
            name.setForeground(foreground);
            summary.setForeground(ThemeColors.secondaryText());
            markerGlyph.setForeground(markerColor(marker));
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

    static final class StrikeLabel extends JLabel {
        private boolean strikethrough;

        void setStrikethrough(boolean value) {
            strikethrough = value;
            repaint();
        }

        boolean isStrikethrough() {
            return strikethrough;
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (strikethrough && getText() != null && !getText().isEmpty()) {
                Graphics2D line = (Graphics2D) graphics.create();
                try {
                    line.setColor(getForeground());
                    Insets insets = getInsets();
                    FontMetrics metrics = line.getFontMetrics(getFont());
                    int y = (getHeight() - metrics.getHeight()) / 2
                            + metrics.getAscent() - metrics.getDescent() / 3;
                    line.drawLine(insets.left, y,
                            insets.left + metrics.stringWidth(getText()), y);
                } finally {
                    line.dispose();
                }
            }
        }
    }

    private static final class EllipsizedLabel extends JLabel {
        private String fullText = "";

        void setFullText(String text) {
            fullText = plainText(text == null ? "" : text);
            super.setText(fullText);
            setToolTipText(fullText.isBlank() ? null : plainText(fullText));
            repaint();
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension preferred = super.getPreferredSize();
            return new Dimension(preferred.width, preferred.height);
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
                FontMetrics metrics = g2.getFontMetrics(getFont());
                int availableWidth = Math.max(0, getWidth() - insets.left - insets.right);
                String display = ellipsize(fullText, metrics, availableWidth);
                int baseline = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
                g2.setColor(getForeground());
                g2.setFont(getFont());
                g2.drawString(display, insets.left, baseline);
            } finally {
                g2.dispose();
            }
        }

        private static String ellipsize(String text, FontMetrics metrics, int availableWidth) {
            if (text.isEmpty() || availableWidth <= 0) {
                return "";
            }
            if (metrics.stringWidth(text) <= availableWidth) {
                return text;
            }
            String ellipsis = "…";
            if (metrics.stringWidth(ellipsis) > availableWidth) {
                return "";
            }
            int low = 0;
            int high = text.length();
            while (low < high) {
                int middle = (low + high + 1) / 2;
                if (metrics.stringWidth(text.substring(0, middle) + ellipsis) <= availableWidth) {
                    low = middle;
                } else {
                    high = middle - 1;
                }
            }
            return text.substring(0, low) + ellipsis;
        }
    }

    private static final class RequestDetailRow extends JPanel {
        private final JLabel label = new JLabel("Request");
        private final JLabel method = new JLabel();
        private final JTextArea url = new JTextArea(1, 1);
        private final JPanel request = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));

        RequestDetailRow() {
            super(new BorderLayout(0, UiTokens.SPACE_1));
            setOpaque(false);
            method.putClientProperty("html.disable", Boolean.TRUE);
            label.setFont(UiTokens.caption(label.getFont()));
            method.setFont(UiTokens.body(method.getFont()).deriveFont(Font.BOLD));
            url.setEditable(false);
            url.setFocusable(false);
            url.setLineWrap(true);
            url.setWrapStyleWord(true);
            url.setOpaque(false);
            url.setBorder(BorderFactory.createEmptyBorder());
            url.setFont(UiTokens.body(url.getFont()));
            url.setMinimumSize(new Dimension(0, 0));
            request.setOpaque(false);
            request.add(method, BorderLayout.WEST);
            request.add(url, BorderLayout.CENTER);
            add(label, BorderLayout.NORTH);
            add(request, BorderLayout.CENTER);
            setRequest("", "");
        }

        void setRequest(String methodValue, String urlValue) {
            method.setText(plainText(methodValue == null ? "" : methodValue));
            url.setText(plainText(urlValue == null ? "" : urlValue));
            method.setVisible(methodValue != null && !methodValue.isBlank());
            setVisible((methodValue != null && !methodValue.isBlank())
                    || (urlValue != null && !urlValue.isBlank()));
        }

        int preferredHeightAtWidth(int width) {
            Insets insets = getInsets();
            Insets requestInsets = request.getInsets();
            BorderLayout rowLayout = (BorderLayout) getLayout();
            BorderLayout requestLayout = (BorderLayout) request.getLayout();
            int requestWidth = width - insets.left - insets.right
                    - requestInsets.left - requestInsets.right;
            if (method.isVisible()) {
                requestWidth -= method.getPreferredSize().width + requestLayout.getHgap();
            }
            int requestHeight = wrappedTextHeight(url, requestWidth);
            if (method.isVisible()) {
                requestHeight = Math.max(requestHeight, method.getPreferredSize().height);
            }
            return insets.top + insets.bottom
                    + label.getPreferredSize().height + rowLayout.getVgap() + requestHeight;
        }

        void refreshTheme() {
            label.setForeground(ThemeColors.secondaryText());
            method.setForeground(ThemeColors.foreground());
            url.setForeground(ThemeColors.foreground());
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
                if (child instanceof RequestDetailRow row) {
                    height += row.preferredHeightAtWidth(childWidth);
                } else if (child instanceof ChangesDetailRow row) {
                    height += row.preferredHeightAtWidth(childWidth);
                } else if (child instanceof DetailRow row) {
                    height += row.preferredHeightAtWidth(childWidth);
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

    private static final class ChangesDetailRow extends JPanel {
        private final JLabel label = new JLabel("Changes");
        private final JPanel entries = new JPanel();

        ChangesDetailRow() {
            super(new BorderLayout(0, UiTokens.SPACE_1));
            setOpaque(false);
            label.setFont(UiTokens.caption(label.getFont()));
            entries.setLayout(new BoxLayout(entries, BoxLayout.Y_AXIS));
            entries.setOpaque(false);
            add(label, BorderLayout.NORTH);
            add(entries, BorderLayout.CENTER);
            setChanges(null, false);
        }

        void setChanges(NodeChange change, boolean added) {
            entries.removeAll();
            if (change != null) {
                change.properties().forEach(property -> {
                    entries.add(new ChangeDetailEntry(property, added));
                    entries.add(Box.createVerticalStrut(UiTokens.SPACE_1));
                });
                if (!change.deferredJavaClients().isEmpty()) {
                    entries.add(new ChangeDetailEntry(
                            PlanReviewCard.JAVA_REQUEST_PARAMETERS_LABEL,
                            PlanReviewCard.JAVA_REQUEST_PARAMETERS_NOTICE));
                    entries.add(Box.createVerticalStrut(UiTokens.SPACE_1));
                }
            }
            setVisible(change != null
                    && (!change.properties().isEmpty() || !change.deferredJavaClients().isEmpty()));
            revalidate();
            repaint();
        }

        int preferredHeightAtWidth(int width) {
            Insets insets = getInsets();
            BorderLayout layout = (BorderLayout) getLayout();
            int childWidth = Math.max(0, width - insets.left - insets.right);
            int height = insets.top + insets.bottom + label.getPreferredSize().height + layout.getVgap();
            for (Component child : entries.getComponents()) {
                if (child.isVisible()) {
                    height += child instanceof ChangeDetailEntry entry
                            ? entry.preferredHeightAtWidth(childWidth) : child.getPreferredSize().height;
                }
            }
            return height;
        }

        void refreshTheme() {
            label.setForeground(ThemeColors.secondaryText());
            for (Component child : entries.getComponents()) {
                if (child instanceof ChangeDetailEntry entry) {
                    entry.refreshTheme();
                }
            }
        }
    }

    private static final class ChangeDetailEntry extends JPanel {
        private final JLabel label = new JLabel();
        private final JTextPane value = new JTextPane();
        private final boolean plainSecondary;
        private int separatorStart = -1;
        private int separatorEnd = -1;

        ChangeDetailEntry(PlanChangeSet.PropertyChange change, boolean added) {
            this(PlanReviewCard.propertyLabel(change.name()), false);
            renderValues(change, added);
            refreshTheme();
        }

        ChangeDetailEntry(String labelText, String secondaryText) {
            this(labelText, true);
            value.setText(plainText(secondaryText));
            refreshTheme();
        }

        private ChangeDetailEntry(String labelText, boolean plainSecondary) {
            super(new BorderLayout(0, UiTokens.SPACE_1));
            setOpaque(false);
            this.plainSecondary = plainSecondary;
            label.setText(plainText(labelText));
            label.setFont(UiTokens.body(label.getFont()));
            value.putClientProperty("html.disable", Boolean.TRUE);
            value.setEditable(false);
            value.setFocusable(false);
            value.setOpaque(false);
            value.setBorder(BorderFactory.createEmptyBorder());
            value.setFont(UiTokens.body(value.getFont()));
            value.setMinimumSize(new Dimension(0, 0));
            add(label, BorderLayout.NORTH);
            add(value, BorderLayout.CENTER);
        }

        private void renderValues(PlanChangeSet.PropertyChange change, boolean added) {
            StyledDocument document = value.getStyledDocument();
            try {
                if (!added) {
                    append(document, displayChangeValue(change.displayBefore()), ThemeColors.error(), true);
                    separatorStart = document.getLength();
                    append(document, " → ", ThemeColors.secondaryText(), false);
                    separatorEnd = document.getLength();
                }
                append(document, displayChangeValue(change.displayAfter()), ThemeColors.success(), false);
            } catch (javax.swing.text.BadLocationException impossible) {
                throw new IllegalStateException(impossible);
            }
        }

        int preferredHeightAtWidth(int width) {
            Insets insets = getInsets();
            BorderLayout layout = (BorderLayout) getLayout();
            int valueWidth = Math.max(0, width - insets.left - insets.right);
            return insets.top + insets.bottom + label.getPreferredSize().height + layout.getVgap()
                    + wrappedTextHeight(value, valueWidth);
        }

        void refreshTheme() {
            label.setForeground(ThemeColors.secondaryText());
            if (plainSecondary) {
                value.setForeground(ThemeColors.secondaryText());
            } else {
                renderValuesForeground();
            }
        }

        private void renderValuesForeground() {
            StyledDocument document = value.getStyledDocument();
            int length = document.getLength();
            for (int i = 0; i < length; i++) {
                var attributes = document.getCharacterElement(i).getAttributes();
                boolean before = StyleConstants.isStrikeThrough(attributes);
                SimpleAttributeSet update = new SimpleAttributeSet();
                Color foreground = before ? ThemeColors.error()
                        : i >= separatorStart && i < separatorEnd
                                ? ThemeColors.secondaryText() : ThemeColors.success();
                StyleConstants.setForeground(update, foreground);
                document.setCharacterAttributes(i, 1, update, false);
            }
        }

        private static void append(StyledDocument document, String text, Color color, boolean strike)
                throws javax.swing.text.BadLocationException {
            SimpleAttributeSet style = new SimpleAttributeSet();
            StyleConstants.setForeground(style, color);
            StyleConstants.setStrikeThrough(style, strike);
            document.insertString(document.getLength(), plainText(text), style);
        }

        private static String displayChangeValue(String text) {
            if (text == null) {
                return "(none)";
            }
            return text.length() > 240 ? text.substring(0, 240) + "…" : text;
        }
    }

    private static final class VariablesDetailRow extends JPanel {
        private final JLabel label = new JLabel("Variables");
        private final JPanel entries = new JPanel();

        VariablesDetailRow() {
            super(new BorderLayout(0, UiTokens.SPACE_1));
            setOpaque(false);
            label.setFont(UiTokens.caption(label.getFont()));
            entries.setLayout(new BoxLayout(entries, BoxLayout.Y_AXIS));
            entries.setOpaque(false);
            add(label, BorderLayout.NORTH);
            add(entries, BorderLayout.CENTER);
            setVariables(List.of());
        }

        void setVariables(List<PlanPeekDetails.VariableUse> variables) {
            entries.removeAll();
            for (PlanPeekDetails.VariableUse variable : variables) {
                entries.add(new VariableLine(variable));
            }
            setVisible(!variables.isEmpty());
            revalidate();
            repaint();
        }

        void refreshTheme() {
            label.setForeground(ThemeColors.secondaryText());
            for (java.awt.Component component : entries.getComponents()) {
                if (component instanceof VariableLine line) {
                    line.refreshTheme();
                }
            }
        }
    }

    private static final class VariableLine extends JPanel {
        private final JLabel name;
        private final JLabel arrow = new JLabel(" ← ");
        private final EllipsizedLabel source = new EllipsizedLabel();
        private final boolean undefined;
        private final boolean possible;

        VariableLine(PlanPeekDetails.VariableUse variable) {
            super(new BorderLayout());
            setOpaque(false);
            undefined = variable.confidence() == PlanPeekDetails.Confidence.UNDEFINED;
            possible = variable.confidence() == PlanPeekDetails.Confidence.POSSIBLE;
            name = new JLabel();
            name.putClientProperty("html.disable", Boolean.TRUE);
            source.putClientProperty("html.disable", Boolean.TRUE);
            name.setText(plainText(variable.name()));
            String sourceText = undefined ? "not defined in this plan"
                    : possible ? "possibly from " + variable.source() + " header" : variable.source();
            source.setFullText(sourceText);
            name.setFont(UiTokens.body(name.getFont()));
            arrow.setFont(UiTokens.body(arrow.getFont()));
            source.setFont(UiTokens.body(source.getFont()));
            JPanel prefix = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            prefix.setOpaque(false);
            prefix.add(name);
            prefix.add(arrow);
            add(prefix, BorderLayout.WEST);
            add(source, BorderLayout.CENTER);
            refreshTheme();
        }

        void refreshTheme() {
            name.setForeground(ThemeColors.foreground());
            arrow.setForeground(ThemeColors.secondaryText());
            source.setForeground(undefined || possible ? ThemeColors.warning() : ThemeColors.secondaryText());
        }
    }

    private static final class DetailRow extends JPanel {
        private final JLabel label = new JLabel();
        private final JTextArea value = new JTextArea(1, 1);

        DetailRow(String title) {
            super(new BorderLayout(0, UiTokens.SPACE_1));
            setOpaque(false);
            label.setText(title);
            label.setFont(UiTokens.caption(label.getFont()));
            value.setEditable(false);
            value.setFocusable(false);
            value.setLineWrap(true);
            value.setWrapStyleWord(true);
            value.setOpaque(false);
            value.setBorder(BorderFactory.createEmptyBorder());
            value.setFont(UiTokens.body(value.getFont()));
            value.setMinimumSize(new Dimension(0, 0));
            add(label, BorderLayout.NORTH);
            add(value, BorderLayout.CENTER);
            setValue("");
        }

        void setValue(String text) {
            value.setText(plainText(text == null ? "" : text));
            setVisible(text != null && !text.isBlank());
        }

        int preferredHeightAtWidth(int width) {
            Insets insets = getInsets();
            BorderLayout layout = (BorderLayout) getLayout();
            int valueWidth = width - insets.left - insets.right;
            return insets.top + insets.bottom
                    + label.getPreferredSize().height
                    + layout.getVgap()
                    + wrappedTextHeight(value, valueWidth);
        }

        void refreshTheme() {
            label.setForeground(ThemeColors.secondaryText());
            value.setForeground(ThemeColors.foreground());
        }
    }

    private static int wrappedTextHeight(JTextArea area, int width) {
        Insets insets = area.getInsets();
        int textWidth = Math.max(1, width - insets.left - insets.right);
        TextUI ui = area.getUI();
        View root = ui.getRootView(area);
        root.setSize(textWidth, Integer.MAX_VALUE);
        return (int) Math.ceil(root.getPreferredSpan(View.Y_AXIS)) + insets.top + insets.bottom;
    }

    private static int wrappedTextHeight(JTextPane pane, int width) {
        Insets insets = pane.getInsets();
        int textWidth = Math.max(1, width - insets.left - insets.right);
        TextUI ui = pane.getUI();
        View root = ui.getRootView(pane);
        root.setSize(textWidth, Integer.MAX_VALUE);
        return (int) Math.ceil(root.getPreferredSpan(View.Y_AXIS)) + insets.top + insets.bottom;
    }
}
