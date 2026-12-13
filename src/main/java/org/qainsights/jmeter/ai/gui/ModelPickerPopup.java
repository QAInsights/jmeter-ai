package org.qainsights.jmeter.ai.gui;

import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.AWTEventListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowFocusListener;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ScrollPaneConstants;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import org.qainsights.jmeter.ai.cli.SubscriptionCliProvider;
import org.qainsights.jmeter.ai.gui.ds.DsPrompt;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.service.prefs.ModelSelectorPreferences;
import org.qainsights.jmeter.ai.service.reasoning.ModelCapabilityCatalog;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/**
 * Dropdown-style model picker docked to the selector button (opening upward
 * towards the chat when that side has more room - the button sits at the
 * bottom of the chat panel): a search field on top and a metadata-rich list
 * below (two-line rows via
 * {@link ModelPickerRenderer}). With an empty filter the list is ordered
 * pinned → recently used → featured → everything else; typing filters on
 * display name, provider, or raw id. Clicking a row's star zone toggles its
 * pin (persisted immediately); Enter or a single click on the model row confirms, Esc or
 * clicking elsewhere cancels. Implemented as an undecorated, non-modal
 * {@link JDialog} owned by the main window: a {@link JWindow} cannot take
 * keyboard focus on the JDK (probe-verified: {@code isFocusableWindow()} is
 * false even owned and showing), which would leave the search field untypable.
 */
class ModelPickerPopup extends JDialog {

    /** Width of the clickable star zone at the left of each row (pixels). */
    static final int STAR_ZONE_WIDTH = 26;

    private static final int MIN_WIDTH = 340;

    /** Desired popup height before capping to available space (visible for tests). */
    static final int HEIGHT = 360;

    private final List<String> allModels;
    private final List<String> featuredModels;
    private String pendingCustomModel;
    private final ModelSelectorPreferences prefs;
    private DefaultListModel<String> listModel = new DefaultListModel<>();
    private final JList<String> modelList;
    private final JScrollPane modelScroll;
    private final JPanel footerPanel;
    private final JTextField filterField;
    private final Consumer<List<String>> onModelsDiscovered;
    private final AWTEventListener outsideClickListener = this::handleAwtEvent;
    private Consumer<String> onSelect = model -> { };
    private boolean searchRecorded;
    private boolean outsideClickListenerInstalled;
    private Component placementAnchor;

    ModelPickerPopup(java.awt.Window owner, List<String> models, String currentModel,
                     ModelSelectorPreferences prefs, ModelCapabilityCatalog catalog) {
        this(owner, models, currentModel, prefs, catalog, List.of(), discovered -> { }, List.of());
    }

    /**
     * @param cliProviders subscription CLI providers (Codex, Claude Code) whose
     *                     sign-in state and actions are shown in the footer;
     *                     empty hides the footer entirely
     */
    ModelPickerPopup(java.awt.Window owner, List<String> models, String currentModel,
                     ModelSelectorPreferences prefs, ModelCapabilityCatalog catalog,
                     List<SubscriptionCliProvider> cliProviders) {
        this(owner, models, currentModel, prefs, catalog, cliProviders, discovered -> { }, List.of());
    }

    ModelPickerPopup(java.awt.Window owner, List<String> models, String currentModel,
                     ModelSelectorPreferences prefs, ModelCapabilityCatalog catalog,
                     List<SubscriptionCliProvider> cliProviders,
                     Consumer<List<String>> onModelsDiscovered) {
        this(owner, models, currentModel, prefs, catalog, cliProviders, onModelsDiscovered, List.of());
    }

    ModelPickerPopup(java.awt.Window owner, List<String> models, String currentModel,
                     ModelSelectorPreferences prefs, ModelCapabilityCatalog catalog,
                     List<SubscriptionCliProvider> cliProviders,
                     Consumer<List<String>> onModelsDiscovered,
                     List<String> featuredModels) {
        super(owner); // owned, so it stays out of the taskbar and shares the owner's focus cycle
        setUndecorated(true);
        setFocusableWindowState(true);
        this.allModels = new ArrayList<>(models);
        this.featuredModels = featuredModels == null ? List.of() : List.copyOf(featuredModels);
        this.prefs = prefs;
        this.onModelsDiscovered = onModelsDiscovered;

        PlaceholderTextField searchField = new PlaceholderTextField();
        searchField.setPlaceholder("Search models and providers");
        filterField = searchField;
        filterField.getAccessibleContext().setAccessibleName("Search models and providers");
        filterField.setToolTipText("Search models and providers (Ctrl/\u2318+P pins the highlighted model)");
        filterField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemeColors.separator(), 1, true),
                BorderFactory.createEmptyBorder(
                        UiTokens.SPACE_2, UiTokens.SPACE_3,
                        UiTokens.SPACE_2, UiTokens.SPACE_3)));
        filterField.getDocument().addDocumentListener(new DocumentListener() {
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
        filterField.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    confirm();
                } else if (e.getKeyCode() == KeyEvent.VK_DOWN && listModel.getSize() > 0) {
                    moveSelection(1);
                    e.consume();
                } else if (e.getKeyCode() == KeyEvent.VK_UP && listModel.getSize() > 0) {
                    moveSelection(-1);
                    e.consume();
                } else if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    dispose();
                }
            }
        });

        modelList = new JList<>(listModel) {
            @Override
            public boolean getScrollableTracksViewportWidth() {
                return true;
            }

            @Override
            protected void processMouseEvent(MouseEvent e) {
                if (e.getID() == MouseEvent.MOUSE_PRESSED && modelIndexAt(this, e.getPoint()) < 0) {
                    e.consume();
                    return;
                }
                super.processMouseEvent(e);
            }
        };
        modelList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        modelList.setSelectionBackground(ThemeColors.selectedBackground());
        modelList.setSelectionForeground(ThemeColors.foreground());
        ModelPickerRenderer renderer = new ModelPickerRenderer(prefs, catalog, this.featuredModels, currentModel);
        modelList.setCellRenderer(renderer);
        javax.swing.ToolTipManager.sharedInstance().registerComponent(modelList);
        modelList.setFixedCellHeight(renderer.rowHeight(modelList));
        modelList.setFixedCellWidth(MIN_WIDTH);
        modelList.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                int width = modelList.getWidth();
                if (width > 0 && modelList.getFixedCellWidth() != width) {
                    modelList.setFixedCellWidth(width);
                }
            }
        });
        modelList.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    confirm();
                } else if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    dispose();
                }
            }
        });
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(
                KeyStroke.getKeyStroke(KeyEvent.VK_P, Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()),
                "pin-highlighted-model");
        getRootPane().getActionMap().put("pin-highlighted-model", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                pinHighlightedModel();
            }
        });
        MouseAdapter listMouse = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int index = modelIndexAt(modelList, e.getPoint());
                if (index < 0) {
                    modelList.clearSelection();
                } else if (index != modelList.getSelectedIndex()) {
                    modelList.setSelectedIndex(index);
                }
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) {
                    return;
                }
                int index = modelIndexAt(modelList, e.getPoint());
                if (index < 0) {
                    return;
                }
                if (e.getX() <= STAR_ZONE_WIDTH) {
                    pinModel(listModel.get(index));
                } else if (e.getClickCount() == 1) {
                    modelList.setSelectedIndex(index);
                    confirm();
                }
            }
        };
        modelList.addMouseListener(listMouse);
        modelList.addMouseMotionListener(listMouse);

        getContentPane().setLayout(new BorderLayout(0, UiTokens.SPACE_2));
        getContentPane().setBackground(ThemeColors.elevatedSurface());
        getContentPane().add(filterField, BorderLayout.NORTH);
        modelScroll = new JScrollPane(modelList);
        modelScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        org.qainsights.jmeter.ai.gui.ds.DsScrollPane.thinBar(modelScroll.getVerticalScrollBar());
        modelScroll.setBorder(BorderFactory.createLineBorder(ThemeColors.separator()));
        modelScroll.getViewport().setBackground(ThemeColors.elevatedSurface());
        getContentPane().add(modelScroll, BorderLayout.CENTER);
        footerPanel = new JPanel();
        footerPanel.setLayout(new javax.swing.BoxLayout(footerPanel, javax.swing.BoxLayout.Y_AXIS));
        footerPanel.setOpaque(false);
        if (!cliProviders.isEmpty()) {
            footerPanel.add(new CliProviderStatusPanel(cliProviders, this::promptForCustomModel,
                    this::providerRefreshed));
        }
        getContentPane().add(footerPanel, BorderLayout.SOUTH);
        getRootPane().setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemeColors.separator()),
                BorderFactory.createEmptyBorder(
                        UiTokens.SPACE_2, UiTokens.SPACE_2,
                        UiTokens.SPACE_2, UiTokens.SPACE_2)));

        addWindowFocusListener(new WindowFocusListener() {
            @Override
            public void windowGainedFocus(WindowEvent e) {
            }

            @Override
            public void windowLostFocus(WindowEvent e) {
                SwingUtilities.invokeLater(() -> {
                    Window ownerWindow = getOwner();
                    if (isDisplayable() && !isActive()
                            && (ownerWindow == null || !ownerWindow.isActive())) {
                        dispose();
                    }
                });
            }
        });

        refresh();
        selectVisible(currentModel);
    }

    private void providerRefreshed(SubscriptionCliProvider provider) {
        List<String> discovered = new ArrayList<>();
        boolean changed = false;
        for (String model : provider.listModels()) {
            String selectorId = provider.modelPrefix() + model;
            discovered.add(selectorId);
            if (!allModels.contains(selectorId)) {
                allModels.add(selectorId);
                changed = true;
            }
        }
        if (changed) {
            refresh();
        }
        onModelsDiscovered.accept(discovered);
    }

    /**
     * Asks for a model id for {@code provider}. The prompt is parented on this
     * popup's owner and the popup is hidden first: a dialog owned by the popup
     * would be disposed together with it the moment it took focus, so the
     * dialog would never appear.
     */
    private void promptForCustomModel(SubscriptionCliProvider provider) {
        Window owner = getOwner();
        setVisible(false);
        String id = DsPrompt.text(owner, provider.displayName() + " custom model",
                "Model id to send to the " + provider.displayName() + " CLI", "");
        if (id == null || id.isBlank()) {
            dispose();
            return;
        }
        useCustomModel(provider.modelPrefix() + id.trim());
    }

    /**
     * Adopts a model id typed into the footer: it is remembered in the
     * preferences (so it survives restarts and shows up in the list next time)
     * and selected straight away.
     */
    void useCustomModel(String modelId) {
        prefs.addCustomModel(modelId);
        if (!allModels.contains(modelId)) {
            allModels.add(modelId);
        }
        pendingCustomModel = modelId;
        filterField.setText("");
        refresh();
        selectVisible(modelId);
        confirm();
    }

    /** The id adopted by the last "Custom model…" action (visible for tests). */
    String lastCustomModel() {
        return pendingCustomModel;
    }

    /**
     * Filters and orders the candidate models: pinned first (pin order), then
     * recently used (most-recent first), then featured in configured order,
     * then the rest alphabetically by display name. The filter matches the raw
     * id, the display name, or the provider (case-insensitive substring); an
     * empty filter keeps everything.
     */
    static List<String> filterAndSort(List<String> models, String filter,
                                      ModelSelectorPreferences prefs) {
        return filterAndSort(models, filter, prefs, List.of());
    }

    static List<String> filterAndSort(List<String> models, String filter,
                                      ModelSelectorPreferences prefs, List<String> featured) {
        String needle = filter == null ? "" : filter.trim().toLowerCase(java.util.Locale.ROOT);
        List<String> matches = new ArrayList<>();
        for (String model : models) {
            if (needle.isEmpty() || matches(model, needle)) {
                matches.add(model);
            }
        }
        List<String> pinned = prefs.pinned();
        List<String> recents = prefs.recents();
        List<String> featuredModels = featured == null ? List.of() : featured;
        matches.sort(curationOrder(pinned, recents, featuredModels));
        return matches;
    }

    /**
     * The product rule for row order: pinned first (pin order), then recently
     * used (most-recent first), then featured (configured order), then
     * everything else by display name.
     */
    private static Comparator<String> curationOrder(
            List<String> pinned, List<String> recents, List<String> featured) {
        return Comparator
                .comparingInt((String m) -> curationTier(m, pinned, recents, featured))
                .thenComparingInt(m -> positionIn(m, pinned, recents, featured))
                .thenComparing(m -> ModelDisplay.parse(m)[0], String.CASE_INSENSITIVE_ORDER);
    }

    private static int curationTier(
            String model, List<String> pinned, List<String> recents, List<String> featured) {
        if (pinned.contains(model)) {
            return 0;
        }
        if (recents.contains(model)) {
            return 1;
        }
        return featured.contains(model) ? 2 : 3;
    }

    private static int positionIn(
            String model, List<String> pinned, List<String> recents, List<String> featured) {
        int pin = pinned.indexOf(model);
        if (pin >= 0) {
            return pin;
        }
        int recent = recents.indexOf(model);
        if (recent >= 0) {
            return recent;
        }
        int featuredPosition = featured.indexOf(model);
        return featuredPosition >= 0 ? featuredPosition : 0;
    }

    private static boolean matches(String model, String needle) {
        String[] parts = ModelDisplay.parse(model);
        String friendly = ModelDisplay.friendlyName(model);
        return model.toLowerCase(java.util.Locale.ROOT).contains(needle)
                || parts[0].toLowerCase(java.util.Locale.ROOT).contains(needle)
                || parts[1].toLowerCase(java.util.Locale.ROOT).contains(needle)
                || friendly.toLowerCase(java.util.Locale.ROOT).contains(needle);
    }

    /** Where the popup lands relative to the anchor (visible for tests). */
    record Placement(int y, int height, boolean above) {
    }

    /**
     * Decides whether the popup opens above or below the anchor and how tall
     * it gets. The selector button sits at the bottom of the chat panel, so
     * opening upward (towards the transcript) is preferred; it only flips
     * downward when more room is available there. Height is capped to the
     * available space.
     */
    static Placement verticalPlacement(int anchorY, int anchorHeight, int desiredHeight,
                                       int screenTop, int screenBottom) {
        int spaceAbove = anchorY - screenTop;
        int spaceBelow = screenBottom - anchorY - anchorHeight;
        boolean above = spaceAbove >= spaceBelow;
        int height = Math.min(desiredHeight, Math.max(spaceAbove, spaceBelow));
        return above
                ? new Placement(anchorY - height, height, true)
                : new Placement(anchorY + anchorHeight, height, false);
    }

    static int popupWidth(int anchorWidth, int availableWidth) {
        return Math.min(Math.max(anchorWidth, MIN_WIDTH), Math.max(1, availableWidth));
    }

    /** Computes popup height sized to visible rows + chrome, capped at {@link #HEIGHT}. */
    int preferredContentHeight() {
        return preferredContentHeight(HEIGHT);
    }

    int chromeHeight() {
        int filterHeight = filterField.getPreferredSize().height;
        int footerHeight = footerPanel.getPreferredSize().height;
        java.awt.Insets rootInsets = getRootPane().getInsets();
        java.awt.Insets scrollInsets = modelScroll.getInsets();
        java.awt.Insets viewportInsets = modelScroll.getViewport().getInsets();
        return filterHeight + footerHeight
                + rootInsets.top + rootInsets.bottom
                + UiTokens.SPACE_2 * 2
                + scrollInsets.top + scrollInsets.bottom
                + viewportInsets.top + viewportInsets.bottom;
    }

    int preferredContentHeight(int maxHeight) {
        int rows = listModel.getSize();
        int chrome = chromeHeight();
        int availableHeight = Math.min(HEIGHT, Math.max(0, maxHeight));
        if (rows == 0) {
            return Math.min(availableHeight, Math.max(120, chrome + 56));
        }

        int rowHeight = Math.max(1, modelList.getFixedCellHeight());
        if (availableHeight < chrome + rowHeight) {
            return availableHeight;
        }
        int visibleRows = Math.min(rows, Math.max(1, (availableHeight - chrome) / rowHeight));
        int height = chrome + visibleRows * rowHeight;
        if (visibleRows == rows && height < 120 && availableHeight >= 120) {
            return 120;
        }
        return height;
    }

    /** Shows the popup docked to the anchor; {@code onSelect} fires on confirm. */
    void showFor(Component anchor, Consumer<String> onSelect) {
        this.onSelect = onSelect != null ? onSelect : model -> { };
        placementAnchor = anchor;
        searchRecorded = false;
        Telemetry.record(TelemetryFeature.PICKER_OPEN);
        reposition();
        setVisible(true);
        installOutsideClickListener();
        // after the showing event cycle completes, or the button that opened
        // us reclaims focus and typing goes to the main window
        SwingUtilities.invokeLater(() -> filterField.requestFocusInWindow());
    }

    private void reposition() {
        if (placementAnchor == null) {
            return;
        }
        Point location = placementAnchor.getLocationOnScreen();
        java.awt.GraphicsConfiguration gc = placementAnchor.getGraphicsConfiguration();
        java.awt.Rectangle screen = gc != null
                ? gc.getBounds()
                : new java.awt.Rectangle(0, 0, 1920, 1080);
        java.awt.Insets insets = gc != null
                ? java.awt.Toolkit.getDefaultToolkit().getScreenInsets(gc)
                : new java.awt.Insets(0, 0, 0, 0);
        int screenTop = screen.y + insets.top;
        int screenBottom = screen.y + screen.height - insets.bottom;
        int spaceAbove = location.y - screenTop;
        int spaceBelow = screenBottom - location.y - placementAnchor.getHeight();
        boolean above = spaceAbove >= spaceBelow;
        int height = preferredContentHeight(Math.max(spaceAbove, spaceBelow));
        int y = above ? location.y - height : location.y + placementAnchor.getHeight();
        int screenLeft = screen.x + insets.left;
        int screenRight = screen.x + screen.width - insets.right;
        int popupWidth = popupWidth(placementAnchor.getWidth(), screenRight - screenLeft);
        int popupX = Math.max(screenLeft, Math.min(location.x, screenRight - popupWidth));
        setBounds(popupX, y, popupWidth, height);
    }

    private void installOutsideClickListener() {
        if (!outsideClickListenerInstalled) {
            Toolkit.getDefaultToolkit().addAWTEventListener(
                    outsideClickListener, AWTEvent.MOUSE_EVENT_MASK);
            outsideClickListenerInstalled = true;
        }
    }

    private void uninstallOutsideClickListener() {
        if (outsideClickListenerInstalled) {
            Toolkit.getDefaultToolkit().removeAWTEventListener(outsideClickListener);
            outsideClickListenerInstalled = false;
        }
    }

    private void handleAwtEvent(AWTEvent event) {
        if (isShowing() && shouldDismissForMouseEvent(event, getRootPane())) {
            dispose();
        }
    }

    static int modelIndexAt(JList<?> list, Point point) {
        int index = list.locationToIndex(point);
        Rectangle bounds = index < 0 ? null : list.getCellBounds(index, index);
        return bounds != null && bounds.contains(point) ? index : -1;
    }

    static boolean shouldDismissForMouseEvent(AWTEvent event, Component popupRoot) {
        if (!(event instanceof MouseEvent mouseEvent)
                || mouseEvent.getID() != MouseEvent.MOUSE_PRESSED
                || !(mouseEvent.getSource() instanceof Component source)) {
            return false;
        }
        return source != popupRoot && !SwingUtilities.isDescendingFrom(source, popupRoot);
    }

    @Override
    public void dispose() {
        uninstallOutsideClickListener();
        super.dispose();
    }

    /** Number of models currently passing the filter (visible for tests). */
    int visibleModelCount() {
        return listModel.getSize();
    }

    /** The model currently highlighted in the list (visible for tests). */
    String selectedVisibleModel() {
        return modelList.getSelectedValue();
    }

    /** The text in the filter field (visible for tests). */
    String filterText() {
        return filterField.getText();
    }

    JTextField filterField() {
        return filterField;
    }

    void setFilterTextForTest(String text) {
        filterField.setText(text);
    }

    JList<String> modelList() {
        return modelList;
    }

    int horizontalScrollBarPolicy() {
        return modelScroll.getHorizontalScrollBarPolicy();
    }

    boolean modelListTracksViewportWidth() {
        return modelList.getScrollableTracksViewportWidth();
    }

    int modelListFixedCellHeight() {
        return modelList.getFixedCellHeight();
    }

    int modelViewportHeight() {
        return modelScroll.getViewport().getHeight();
    }

    private void refresh() {
        if (isVisible() && !searchRecorded && !filterField.getText().isBlank()) {
            searchRecorded = true;
            Telemetry.record(TelemetryFeature.PICKER_SEARCH);
        }
        String keep = modelList.getSelectedValue();
        List<String> visibleModels =
                filterAndSort(allModels, filterField.getText(), prefs, featuredModels);
        DefaultListModel<String> next = new DefaultListModel<>();
        next.addAll(visibleModels);
        listModel = next;
        modelList.setModel(next);
        modelScroll.setViewportView(visibleModels.isEmpty()
                ? emptyStateLabel(filterField.getText().isBlank() || allModels.isEmpty()) : modelList);
        if (!selectVisible(keep) && listModel.getSize() > 0) {
            modelList.setSelectedIndex(0);
        }
        if (isShowing()) {
            reposition();
        }
    }

    private void pinHighlightedModel() {
        int selected = modelList.getSelectedIndex();
        if (selected >= 0 && selected < listModel.getSize()) {
            pinModel(listModel.get(selected));
        }
    }

    private void pinModel(String model) {
        Component focused = getFocusOwner();
        Telemetry.record(TelemetryFeature.PICKER_PIN);
        prefs.togglePinned(model);
        refresh();
        if (!Objects.equals(model, modelList.getSelectedValue())) {
            selectVisible(model);
        }
        Runnable restoreFocus = () -> {
            if (focused != null && focused.isShowing() && focused != getFocusOwner()) {
                focused.requestFocusInWindow();
            }
        };
        restoreFocus.run();
        SwingUtilities.invokeLater(restoreFocus);
    }

    void setConnectProviderAction(Runnable action) {
        if (action == null) {
            return;
        }
        QuietButton link = new QuietButton("Connect a provider\u2026", QuietButton.Kind.GHOST).compact();
        link.setAlignmentX(Component.LEFT_ALIGNMENT);
        link.addActionListener(e -> {
            dispose();
            action.run();
        });
        footerPanel.add(link);
    }

    private void moveSelection(int delta) {
        int size = listModel.getSize();
        if (size == 0) {
            return;
        }
        int selected = modelList.getSelectedIndex();
        int next = selected < 0 ? (delta > 0 ? 0 : size - 1) : Math.floorMod(selected + delta, size);
        modelList.setSelectedIndex(next);
        modelList.ensureIndexIsVisible(next);
    }

    private static javax.swing.JLabel emptyStateLabel(boolean noModels) {
        javax.swing.JLabel label = new javax.swing.JLabel(
                noModels ? "No models available" : "No matching models", javax.swing.SwingConstants.CENTER);
        label.setForeground(ThemeColors.secondaryText());
        label.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4, UiTokens.SPACE_3));
        return label;
    }

    private boolean selectVisible(String model) {
        if (model == null) {
            return false;
        }
        int index = listModel.indexOf(model);
        if (index >= 0) {
            modelList.setSelectedIndex(index);
            modelList.ensureIndexIsVisible(index);
            return true;
        }
        return false;
    }

    private void confirm() {
        String value = modelList.getSelectedValue();
        if (value != null) {
            dispose();
            onSelect.accept(value);
        }
    }
}
