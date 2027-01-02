package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics2D;
import java.awt.Graphics;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JCheckBox;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.ScrollPaneConstants;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.ToolTipManager;
import javax.swing.text.JTextComponent;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCard;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsDescription;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.theme.MotionTokens;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.UserPropertiesWriter;

/**
 * Feather Wand preferences, one section at a time; search looks across all sections. Each change is saved to
 * {@code user.properties} at once.
 * <p>
 * Rows are built from the same menu items {@link PreferencesMenuBuilder} creates, so saving, telemetry and
 * the revert on a failed save stay in one place.
 */
final class SettingsDialog extends DsDialog {

    /** The sections, in the order the list shows them. */
    enum Section {
        INTERFACE("Interface", SettingsIcon.SCREEN, ""),
        HEADER_SHORTCUTS("Header shortcuts", SettingsIcon.HEADER_BAR,
                "Choose which tools appear at the top right of the JMeter window and set their order. "
                        + "Narrow windows move trailing tools into More."),
        CHAT("Chat", SettingsIcon.CHAT, ""),
        AGENT("Agent", SettingsIcon.AGENT, ""),
        CORRELATION("Correlation Studio", SettingsIcon.CORRELATION,
                "Apply from the next recording or replay run."),
        CLI_TERMINAL("AI CLI Terminal", SettingsIcon.TERMINAL, ""),
        RECORDING("Recording", SettingsIcon.RECORD,
                "Record Mode is read when the chat panel opens, so enabling it applies after a JMeter restart."),
        CHAOS("Chaos Test", SettingsIcon.CHAOS, ""),
        MCP_SERVER("MCP Server", SettingsIcon.SERVER, ""),
        SPEND("Spend limits", SettingsIcon.WALLET,
                "Estimates use list prices and can differ from your provider\u2019s bill. "
                        + "At a limit, requests stop until you choose to continue."),
        PRIVACY("Privacy", SettingsIcon.PRIVACY, "");

        final String title;
        final Icon icon;
        final String note;

        Section(String title, Icon icon, String note) {
            this.title = title;
            this.icon = icon;
            this.note = note;
        }

        @Override public String toString() {
            return title;
        }
    }

    /** One preference row. {@code keywords} adds searchable text that is not shown, such as choice labels. */
    record Setting(Section section, String title, String description, String keywords, JComponent control,
                   JComponent footer) {
        Setting(Section section, String title, String description, String keywords, JComponent control) {
            this(section, title, description, keywords, control, null);
        }

        boolean matches(String query) {
            String haystack = (section.title + ' ' + title + ' ' + description + ' ' + keywords).toLowerCase(Locale.ROOT);
            for (String word : query.toLowerCase(Locale.ROOT).strip().split("\\s+")) {
                if (!haystack.contains(word)) {
                    return false;
                }
            }
            return true;
        }
    }

    /** Client property on a row's control marking the row as having only a footer. */
    static final String NO_CONTROL = "FeatherWand.settings.noControl";

    private static final int WIDTH = 780;
    private static final int HEIGHT = 560;
    private static final int SECTION_LIST_WIDTH = 200;
    private static final int SEARCH_WIDTH = 280;

    static final String SIDEBAR_WIDTH_KEY = "jmeter.ai.ui.settings.sidebar.width";
    static final String SIDEBAR_COLLAPSED_KEY = "jmeter.ai.ui.settings.sidebar.collapsed";
    static final int SIDEBAR_MIN_WIDTH = 140;
    static final int SIDEBAR_MAX_WIDTH = 360;
    static final int SIDEBAR_COLLAPSED_WIDTH = 46;

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(SettingsDialog.class);

    private final List<Setting> settings;
    private final List<Row> rows = new ArrayList<>();
    private final Map<Section, JComponent> panels = new EnumMap<>(Section.class);
    private final SectionList sections;
    private final JScrollPane scroll;
    private Section current;
    private final PlaceholderTextField search = new PlaceholderTextField();
    private final JLabel empty = new JLabel("No matching setting");
    private int sidebarWidth;
    private boolean sidebarCollapsed;
    private DsButton sidebarToggle;
    private Timer sidebarAnimation;
    /** A drag or width transition already has a layout waiting, so later pixels reuse it. */
    private boolean sidebarLayoutQueued;
    /** Wrapping text already asked for one follow-up pass, so each row does not schedule its own. */
    private boolean contentReflowQueued;

    SettingsDialog(Window owner, List<Setting> settings) {
        this(owner, parent -> settings);
    }

    /** {@code source} receives this dialog, so a notice about a failed save shows on it and not behind it. */
    SettingsDialog(Window owner, Function<Component, List<Setting>> source) {
        super(owner, "Settings", null, null, false, false);
        dialogHeader().setIcon(null);
        this.settings = List.copyOf(source.apply(this));

        search.setPlaceholder("Search settings");
        search.getAccessibleContext().setAccessibleName("Search settings");
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                applyFilter();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                applyFilter();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                applyFilter();
            }
        });

        JPanel list = new JPanel();
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        list.setOpaque(false);
        list.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_5, UiTokens.SPACE_6, UiTokens.SPACE_1, UiTokens.SPACE_5));
        Map<Section, DsCard> cards = new EnumMap<>(Section.class);
        for (Setting setting : this.settings) {
            Row row = new Row(setting);
            rows.add(row);
            cards.computeIfAbsent(setting.section(), section -> card()).body().add(row);
        }
        cards.forEach((section, card) -> {
            JComponent panel = sectionPanel(section, card);
            panels.put(section, panel);
            list.add(panel);
        });
        empty.setFont(UiTokens.body(empty.getFont()));
        empty.setForeground(ThemeColors.secondaryText(ThemeColors.canvas()));
        empty.setAlignmentX(Component.LEFT_ALIGNMENT);
        empty.setVisible(false);
        list.add(empty);

        JPanel top = new ViewportWidthPanel();
        top.setOpaque(false);
        top.add(list, BorderLayout.NORTH);
        scroll = DsScrollPane.style(new JScrollPane(top), false);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        sidebarWidth = clampedWidth(loadSidebarWidth());
        sidebarCollapsed = Boolean.parseBoolean(AiConfig.getProperty(SIDEBAR_COLLAPSED_KEY, "false"));
        sections = new SectionList(cards.keySet().toArray(Section[]::new));
        sections.expandedWidth = sidebarWidth;
        sections.collapsed = sidebarCollapsed;
        sections.addListSelectionListener(event -> {
            if (sections.getSelectedValue() != null) {
                current = sections.getSelectedValue();
                // A blank search restores the selection from inside its own document event, where edits are rejected.
                if (!search.getText().isBlank()) {
                    search.setText("");
                }
                applyFilter();
            }
        });
        installSidebarResizer();
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent event) {
                SwingUtilities.invokeLater(() -> scroll.getViewport().setViewPosition(new Point(0, 0)));
            }
        });

        DsButton close = new DsButton("Close", DsButton.Kind.PRIMARY);
        close.addActionListener(e -> dispose());
        JLabel saved = new JLabel("Changes are saved as you make them") {
            @Override public void updateUI() {
                super.updateUI();
                setFont(UiTokens.caption(UIManager.getFont("Label.font")));
                setForeground(ThemeColors.secondaryText(ThemeColors.canvas()));
            }
        };
        JPanel footer = new JPanel(new BorderLayout()) {
            @Override public void updateUI() {
                super.updateUI();
                setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(1, 0, 0, 0, ThemeColors.separator()),
                        BorderFactory.createEmptyBorder(
                                UiTokens.SPACE_2, UiTokens.SPACE_4, UiTokens.SPACE_2, UiTokens.SPACE_4)));
            }
        };
        footer.setOpaque(false);
        footer.add(saved, BorderLayout.CENTER);
        footer.add(close, BorderLayout.EAST);

        DsField searchBox = new DsField(search) {
            @Override public Dimension getPreferredSize() {
                return new Dimension(Math.round(SEARCH_WIDTH * UiTokens.zoom()), super.getPreferredSize().height);
            }
        };
        searchBox.add(new JLabel(SettingsIcon.SEARCH), BorderLayout.WEST);
        dialogHeader().addTrailingAction(searchBox);
        bodyPanel().add(sidebar(), BorderLayout.WEST);
        bodyPanel().add(scroll, BorderLayout.CENTER);
        bodyPanel().add(footer, BorderLayout.SOUTH);

        setMinimumSize(new Dimension(560, 320));
        Rectangle usable = usableBounds(owner);
        setSize(sizeFor(UiTokens.zoom(), usable));
        growToFit(usable);
        setLocationRelativeTo(owner);
        setLocation(locationWithin(getBounds(), usable));
        SwingUtilities.invokeLater(search::requestFocusInWindow);
    }

    /** The section list with a collapse toggle underneath; the list's east edge drags to resize. */
    private JComponent sidebar() {
        JPanel sidebar = new JPanel(new BorderLayout()) {
            @Override public void updateUI() {
                super.updateUI();
                setBackground(ThemeColors.subtleSurface());
            }
        };
        sidebar.add(sections, BorderLayout.CENTER);

        sidebarToggle = new DsButton("", DsButton.Kind.GHOST).iconOnly(24);
        sidebarToggle.setIcon(SettingsIcon.SIDEBAR);
        updateSidebarToggleText();
        sidebarToggle.addActionListener(event -> setSidebarCollapsed(!sidebarCollapsed));
        JPanel strip = new JPanel(new FlowLayout(FlowLayout.LEADING, UiTokens.SPACE_2, 0));
        strip.setOpaque(false);
        strip.add(sidebarToggle);
        sidebar.add(strip, BorderLayout.SOUTH);
        return sidebar;
    }

    private void updateSidebarToggleText() {
        // The label names the action the button performs, not the current state.
        String text = sidebarCollapsed ? "Expand sidebar" : "Collapse sidebar";
        sidebarToggle.setToolTipText(text);
        sidebarToggle.getAccessibleContext().setAccessibleName(text);
    }

    /** Dragging within a few pixels of the list's east edge resizes the sidebar. */
    private void installSidebarResizer() {
        MouseAdapter resizer = new MouseAdapter() {
            private int startX;
            private int startWidth;
            private boolean dragging;

            private boolean nearEdge(MouseEvent event) {
                int grab = Math.round(UiTokens.SPACE_2 * UiTokens.zoom());
                return event.getX() >= sections.getWidth() - grab;
            }

            @Override public void mouseMoved(MouseEvent event) {
                int cursor = !sidebarCollapsed && nearEdge(event) ? Cursor.E_RESIZE_CURSOR : Cursor.DEFAULT_CURSOR;
                if (sections.getCursor().getType() != cursor) {
                    sections.setCursor(Cursor.getPredefinedCursor(cursor));
                }
            }

            @Override public void mouseExited(MouseEvent event) {
                if (!dragging) {
                    sections.setCursor(Cursor.getDefaultCursor());
                }
            }

            @Override public void mousePressed(MouseEvent event) {
                if (!sidebarCollapsed && nearEdge(event)) {
                    dragging = true;
                    startX = event.getXOnScreen();
                    startWidth = sidebarWidth;
                }
            }

            @Override public void mouseDragged(MouseEvent event) {
                if (!dragging) {
                    return;
                }
                int delta = Math.round((event.getXOnScreen() - startX) / UiTokens.zoom());
                int width = clampedWidth(startWidth + delta);
                if (width != sidebarWidth) {
                    sidebarWidth = width;
                    sections.expandedWidth = width;
                    scheduleSidebarLayout();
                }
            }

            @Override public void mouseReleased(MouseEvent event) {
                if (dragging) {
                    dragging = false;
                    persistSidebar();
                }
            }
        };
        sections.addMouseListener(resizer);
        sections.addMouseMotionListener(resizer);
    }

    /** Collapses the sidebar to an icon rail or expands it back, with a brief width transition. */
    void setSidebarCollapsed(boolean collapsed) {
        if (collapsed == sidebarCollapsed) {
            return;
        }
        sidebarCollapsed = collapsed;
        if (sidebarAnimation != null && sidebarAnimation.isRunning()) {
            sidebarAnimation.stop();
        }
        int from = sections.displayWidth();
        int to = collapsed ? SIDEBAR_COLLAPSED_WIDTH : sidebarWidth;
        // Collapsing hides the labels at once; expanding shows them only once there is room.
        if (collapsed) {
            sections.collapsed = true;
        }
        int duration = MotionTokens.duration(MotionTokens.TRANSITION_MILLIS);
        if (duration == 0 || from == to) {
            sections.expandedWidth = sidebarWidth;
            sections.collapsed = collapsed;
            sections.animatedWidth = null;
            sections.revalidate();
            persistSidebar();
        } else {
            long start = System.nanoTime();
            sidebarAnimation = new Timer(15, event -> {
                float fraction = Math.min(1f, (System.nanoTime() - start) / (duration * 1_000_000f));
                sections.animatedWidth = Math.round(from + (to - from) * fraction);
                if (fraction >= 1f) {
                    sidebarAnimation.stop();
                    sections.animatedWidth = null;
                    sections.collapsed = collapsed;
                    persistSidebar();
                }
                scheduleSidebarLayout();
            });
            sidebarAnimation.start();
        }
        updateSidebarToggleText();
    }

    /** Lays the sidebar out once per event batch, so a drag does not reflow the form on every pixel. */
    private void scheduleSidebarLayout() {
        if (sidebarLayoutQueued) {
            return;
        }
        sidebarLayoutQueued = true;
        SwingUtilities.invokeLater(() -> {
            sidebarLayoutQueued = false;
            if (isDisplayable()) {
                sections.revalidate();
            }
        });
    }

    /** One follow-up pass after wrapping text or a stacked control changes height. */
    private void scheduleContentReflow() {
        if (contentReflowQueued) {
            return;
        }
        contentReflowQueued = true;
        SwingUtilities.invokeLater(() -> {
            contentReflowQueued = false;
            if (isDisplayable()) {
                scroll.revalidate();
            }
        });
    }

    private static void queueContentReflow(Component component) {
        if (SwingUtilities.getAncestorOfClass(SettingsDialog.class, component) instanceof SettingsDialog dialog) {
            dialog.scheduleContentReflow();
        }
    }

    /**
     * Every close path (Close, header close, Escape, launcher replacement) lands here, so a
     * collapse still mid-animation is flushed before a reopened dialog reads the preference.
     */
    @Override
    public void dispose() {
        if (sidebarAnimation != null) {
            sidebarAnimation.stop();
        }
        persistSidebar();
        super.dispose();
    }

    private void persistSidebar() {
        java.util.LinkedHashMap<String, String> values = new java.util.LinkedHashMap<>();
        values.put(SIDEBAR_WIDTH_KEY, Integer.toString(sidebarWidth));
        values.put(SIDEBAR_COLLAPSED_KEY, Boolean.toString(sidebarCollapsed));
        try {
            UserPropertiesWriter.apply(UserPropertiesWriter.resolve(), values);
        } catch (Exception ex) {
            UserPropertiesWriter.applyInMemory(values);
            log.warn("Could not save the settings sidebar preference", ex);
        }
    }

    /**
     * Gives an unnamed checkbox, combo or text control the row title, so a screen reader can
     * tell rows apart when the visible title is a separate label.
     */
    private static boolean nameControl(Component component, String title) {
        if (!(component instanceof JComponent widget) || title == null || title.isBlank()) {
            return false;
        }
        if (widget instanceof JCheckBox || widget instanceof JComboBox<?> || widget instanceof JTextComponent) {
            String current = widget.getAccessibleContext().getAccessibleName();
            String ownText = widget instanceof JCheckBox box ? box.getText()
                    : widget instanceof JComboBox<?> combo && combo.getSelectedItem() != null
                    ? String.valueOf(combo.getSelectedItem())
                    : null;
            if (current == null || current.isBlank() || current.equals(ownText)) {
                widget.getAccessibleContext().setAccessibleName(title);
            }
            return true;
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                if (nameControl(child, title)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int loadSidebarWidth() {
        try {
            return Integer.parseInt(AiConfig.getProperty(SIDEBAR_WIDTH_KEY, "").trim());
        } catch (NumberFormatException ex) {
            return SECTION_LIST_WIDTH;
        }
    }

    static int clampedWidth(int width) {
        return Math.max(SIDEBAR_MIN_WIDTH, Math.min(SIDEBAR_MAX_WIDTH, width));
    }

    boolean sidebarCollapsed() {
        return sidebarCollapsed;
    }

    /** Grows the dialog so the longest section needs no scroll bar, as far as the screen allows. */
    private void growToFit(Rectangle usable) {
        // Lay out for real, as pack() would.
        if (!isDisplayable()) {
            addNotify();
        }
        for (Section section : panels.keySet()) {
            sections.setSelectedValue(section, false);
            int missing = scroll.getViewport().getView().getPreferredSize().height
                    - scroll.getViewport().getExtentSize().height;
            if (missing > 0) {
                int height = getHeight() + missing;
                setSize(getWidth(), usable == null ? height : Math.min(height, usable.height));
            }
        }
        sections.setSelectedIndex(0);
    }

    /** Wrapped descriptions only know their height once they know their width, so lay out until both agree. */
    private void settle() {
        for (int pass = 0; pass < 2; pass++) {
            validate();
            invalidateAll(scroll);
        }
        validate();
    }

    private static void invalidateAll(Component component) {
        component.invalidate();
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                invalidateAll(child);
            }
        }
    }

    static Dimension sizeFor(float scale, Rectangle usable) {
        Dimension size = new Dimension(Math.round(WIDTH * scale), Math.round(HEIGHT * scale));
        if (usable == null) {
            return size;
        }
        return new Dimension(Math.min(size.width, usable.width), Math.min(size.height, usable.height));
    }

    /** Keeps the dialog, and so its footer, off the taskbar and other reserved screen edges. */
    static Point locationWithin(Rectangle dialog, Rectangle usable) {
        if (usable == null) {
            return dialog.getLocation();
        }
        int x = Math.max(usable.x, Math.min(dialog.x, usable.x + usable.width - dialog.width));
        int y = Math.max(usable.y, Math.min(dialog.y, usable.y + usable.height - dialog.height));
        return new Point(x, y);
    }

    /** The usable area of the screen {@code window} is on. */
    private static Rectangle usableBounds(Window window) {
        if (window == null || GraphicsEnvironment.isHeadless()) {
            return null;
        }
        GraphicsConfiguration configuration = window.getGraphicsConfiguration();
        if (configuration == null) {
            return null;
        }
        Rectangle bounds = configuration.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration);
        return new Rectangle(
                bounds.x + insets.left,
                bounds.y + insets.top,
                Math.max(0, bounds.width - insets.left - insets.right),
                Math.max(0, bounds.height - insets.top - insets.bottom));
    }

    /** Keeps rows as wide as the viewport, so a control never sits outside it when text grows with zoom. */
    private static final class ViewportWidthPanel extends JPanel implements Scrollable {
        ViewportWidthPanel() {
            super(new BorderLayout());
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
            return UiTokens.SPACE_4;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return Math.max(UiTokens.SPACE_4, visible.height - UiTokens.SPACE_4);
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

    /** Builds the rows from the Preferences menu and, when given, the telemetry toggle. */
    static List<Setting> fromMenu(JMenu preferences, JCheckBoxMenuItem telemetry) {
        List<Setting> out = new ArrayList<>();
        for (Component component : preferences.getMenuComponents()) {
            if (component instanceof JMenu choices) {
                out.add(choice(choices));
            } else if (component instanceof JCheckBoxMenuItem item) {
                out.add(toggle(item, item.getIcon() == SettingsIcon.MOTION ? Section.INTERFACE : Section.CHAT));
            }
        }
        if (telemetry != null) {
            out.add(toggle(telemetry, Section.PRIVACY));
        }
        return out;
    }

    private static final String PROMPTICON_URL =
            "https://chromewebstore.google.com/detail/prompticon/niofgdlmoogjllonnpdhmajdginmcnke";

    static Setting quickReplies(Runnable edit) {
        DsButton install = new DsButton("Get Prompticon for browser chats", DsButton.Kind.GHOST) {
            @Override public Color getForeground() {
                return ThemeColors.readable(ThemeColors.accent(), ThemeColors.surface());
            }

            @Override public Insets getInsets() {
                Insets insets = super.getInsets();
                insets.left = 0;
                return insets;
            }
        }.compact();
        install.setIcon(SettingsIcon.EXTERNAL);
        install.setHorizontalTextPosition(JLabel.LEADING);
        install.setToolTipText(PROMPTICON_URL);
        install.addActionListener(event -> MarkdownLinkSupport.openUrl(PROMPTICON_URL));
        JPanel links = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        links.setOpaque(false);
        links.add(install);
        return new Setting(Section.CHAT, "Quick replies",
                "Choose up to seven shortcuts and whether to send immediately.",
                "message prompt icon hover shortcuts draft edit send immediately install prompticon favorite AI chat",
                button("Customize…", edit), links);
    }

    /** Row for the global AGENTS.md instructions; {@code edit} opens the editor dialog. */
    static Setting customInstructions(Runnable edit) {
        return new Setting(Section.AGENT, "Custom instructions (AGENTS.md)",
                "Extra instructions the agent follows in every conversation.",
                "agents md markdown instructions customize rules preferences persona style",
                button("Edit…", edit));
    }

    /** Row for Agent Mode skills (SKILL.md); {@code manage} opens the manager dialog. */
    static Setting skills(Runnable manage) {
        return new Setting(Section.AGENT, "Skills (SKILL.md)",
                "Playbooks the agent loads when relevant.",
                "skills skill md playbook instructions references workflow @skills",
                button("Manage…", manage));
    }

    /** Row for Super Key with Customize… dialog and live enable toggle. */
    static Setting commandCenter(Component dialogParent, java.nio.file.Path propertiesPath) {
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
        controls.setOpaque(false);

        boolean initialEnabled = CommandCenterConfig.isEnabled();
        DsButton customize = new DsButton("Customize\u2026", DsButton.Kind.OUTLINED);
        customize.setEnabled(initialEnabled);
        customize.addActionListener(event -> {
            Window owner = dialogParent instanceof Window w
                    ? w
                    : SwingUtilities.getWindowAncestor(customize);
            new CommandCenterSettingsDialog(owner, propertiesPath).setVisible(true);
        });

        JCheckBox enabledBox = new DsCheckBox();
        enabledBox.setSelected(initialEnabled);
        enabledBox.getAccessibleContext().setAccessibleName("Super Key");
        enabledBox.addActionListener(event -> {
            boolean enabled = enabledBox.isSelected();
            String previous = CommandCenterConfig.runtimeProperty(CommandCenterConfig.ENABLED_KEY);
            java.util.LinkedHashMap<String, String> values = new java.util.LinkedHashMap<>();
            values.put(CommandCenterConfig.ENABLED_KEY, Boolean.toString(enabled));
            try {
                org.qainsights.jmeter.ai.utils.UserPropertiesWriter.apply(propertiesPath, values);
                customize.setEnabled(enabled);
                CommandCenterController controller = CommandCenterController.current();
                if (controller != null) {
                    controller.setEnabled(enabled);
                }
                org.qainsights.jmeter.ai.telemetry.Telemetry.record(enabled
                        ? org.qainsights.jmeter.ai.telemetry.TelemetryFeature.PREF_COMMAND_CENTER_ON
                        : org.qainsights.jmeter.ai.telemetry.TelemetryFeature.PREF_COMMAND_CENTER_OFF);
            } catch (java.io.IOException ex) {
                CommandCenterConfig.restoreRuntimeProperty(CommandCenterConfig.ENABLED_KEY, previous);
                enabledBox.setSelected(!enabled);
                customize.setEnabled(!enabled);
                org.qainsights.jmeter.ai.gui.ds.DsToast.error(dialogParent,
                        "Could not save preference to user.properties:\n" + ex.getMessage());
            }
        });

        controls.add(customize);
        controls.add(Box.createHorizontalStrut(UiTokens.SPACE_3));
        controls.add(enabledBox);
        return new Setting(
                Section.INTERFACE,
                "Super Key",
                "Search and add elements, run actions and Git commands ("
                        + CommandCenterConfig.shortcutHint() + ").",
                "superkey super key command center palette spotlight shortcut ctrl+k cmd+k elements actions git sharp pill floating shadow blank recent expanded",
                controls);
    }

    static DsButton button(String text, Runnable action) {
        DsButton button = new DsButton(text, DsButton.Kind.OUTLINED);
        button.addActionListener(event -> action.run());
        return button;
    }

    /**
     * A button that leaves Settings for a tool window: the dialog closes first, then the tool
     * opens, so the two never overlap and the tool keeps the focus. Every control in Settings
     * saves on edit, so closing loses nothing. Small child dialogs such as MCP client setup
     * should use {@link #button(String, Runnable)} instead.
     */
    static DsButton navigationButton(String text, Component dialog, Runnable openTool) {
        return button(text, () -> {
            Window window = dialog instanceof Window owned ? owned : SwingUtilities.getWindowAncestor(dialog);
            if (window != null) {
                window.dispose();
            }
            openTool.run();
        });
    }

    /** Rows for the estimated-spend limits in USD; an empty field turns that limit off. */
    static List<Setting> spendLimits(Component dialogParent, java.nio.file.Path propertiesPath) {
        return List.of(
                spendLimit(dialogParent, propertiesPath, "Per conversation",
                        org.qainsights.jmeter.ai.service.usage.SpendGuard.CONVERSATION_LIMIT_KEY, ""),
                spendLimit(dialogParent, propertiesPath, "Per day",
                        org.qainsights.jmeter.ai.service.usage.SpendGuard.DAY_LIMIT_KEY,
                        "Across all conversations."),
                spendLimit(dialogParent, propertiesPath, "Per month",
                        org.qainsights.jmeter.ai.service.usage.SpendGuard.MONTH_LIMIT_KEY,
                        "Calendar month."));
    }

    private static Setting spendLimit(Component dialogParent, java.nio.file.Path propertiesPath,
                                      String title, String key, String description) {
        PlaceholderTextField field = new PlaceholderTextField();
        field.setColumns(7);
        field.setPlaceholder("No limit");
        field.setText(org.qainsights.jmeter.ai.utils.AiConfig.getProperty(key, "").trim());
        field.getAccessibleContext().setAccessibleName("Limit " + title.toLowerCase(Locale.ROOT) + " in USD");
        Runnable save = () -> {
            String previous = org.qainsights.jmeter.ai.utils.AiConfig.getProperty(key, "").trim();
            String value = field.getText().trim();
            if (value.equals(previous)) {
                return;
            }
            if (!value.isEmpty()) {
                try {
                    double amount = Double.parseDouble(value);
                    if (!(amount > 0) || Double.isInfinite(amount)) {
                        throw new NumberFormatException(value);
                    }
                } catch (NumberFormatException e) {
                    field.setText(previous);
                    org.qainsights.jmeter.ai.gui.ds.DsToast.error(dialogParent, "Enter an amount in USD greater than 0, or leave it empty.");
                    return;
                }
            }
            java.util.LinkedHashMap<String, String> settings = new java.util.LinkedHashMap<>();
            settings.put(key, value);
            try {
                org.qainsights.jmeter.ai.utils.UserPropertiesWriter.apply(propertiesPath, settings);
            } catch (java.io.IOException e) {
                org.apache.jmeter.util.JMeterUtils.setProperty(key, previous);
                field.setText(previous);
                org.qainsights.jmeter.ai.gui.ds.DsToast.error(dialogParent,
                        "Could not save preference to user.properties:\n" + e.getMessage());
            }
        };
        field.addActionListener(e -> save.run());
        field.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                save.run();
            }
        });
        DsField box = new DsField(field);
        box.add(new JLabel("$"), BorderLayout.WEST);
        return new Setting(Section.SPEND, title, description, "budget cost cap dollars USD", box);
    }

    private static Setting toggle(JCheckBoxMenuItem item, Section section) {
        JCheckBox box = new DsCheckBox();
        box.setSelected(item.isSelected());
        box.setEnabled(item.isEnabled());
        box.getAccessibleContext().setAccessibleName(item.getText());
        box.addActionListener(e -> {
            if (box.isSelected() != item.isSelected()) {
                item.doClick(0);
            }
            // A failed save reverts the item, so read the result back.
            box.setSelected(item.isSelected());
        });
        return new Setting(section, item.getText(), sentence(item.getToolTipText()), "", box);
    }

    private static Setting choice(JMenu choices) {
        List<JMenuItem> options = new ArrayList<>();
        for (Component component : choices.getMenuComponents()) {
            if (component instanceof JMenuItem option) {
                options.add(option);
            }
        }
        FieldComboBox<JMenuItem> combo = new FieldComboBox<>(options.toArray(JMenuItem[]::new), JMenuItem::getText);
        combo.getAccessibleContext().setAccessibleName(choices.getText());
        selectCurrent(combo, options);
        boolean[] syncing = {false};
        combo.addActionListener(e -> {
            if (syncing[0]) {
                return;
            }
            if (combo.getSelectedItem() instanceof JMenuItem chosen && (!chosen.isSelected()
                    || Boolean.TRUE.equals(chosen.getClientProperty(PreferencesMenuBuilder.RUN_ON_RESELECT)))) {
                chosen.doClick(0);
            }
            syncing[0] = true;
            try {
                selectCurrent(combo, options);
            } finally {
                syncing[0] = false;
            }
        });
        StringBuilder keywords = new StringBuilder();
        options.forEach(option -> keywords.append(option.getText()).append(' '));
        Section section = choices.getIcon() == SettingsIcon.AGENT ? Section.AGENT
                : choices.getIcon() == SettingsIcon.SCREEN ? Section.INTERFACE : Section.CHAT;
        return new Setting(section, choices.getText(), sentence(choices.getToolTipText()),
                keywords.toString(), new DsField(combo));
    }

    private static void selectCurrent(FieldComboBox<JMenuItem> combo, List<JMenuItem> options) {
        options.stream().filter(JMenuItem::isSelected).findFirst().ifPresent(combo::setSelectedItem);
    }

    /** Menu tooltips have no final period; descriptions here do. */
    private static String sentence(String value) {
        String text = value == null ? "" : value.strip();
        return text.isEmpty() || text.endsWith(".") ? text : text + '.';
    }

    private static DsDescription description(String text) {
        DsDescription description = new DsDescription(text);
        // BoxLayout caches row heights. One shared pass runs after the text wraps at a new width.
        description.addComponentListener(new ComponentAdapter() {
            private int laidOutWidth = -1;

            @Override public void componentResized(ComponentEvent event) {
                int width = description.getWidth();
                if (width <= 0 || width == laidOutWidth) {
                    return;
                }
                laidOutWidth = width;
                if (description.getPreferredSize().height != description.getHeight()) {
                    queueContentReflow(description);
                }
            }
        });
        return description;
    }

    private static DsCard card() {
        DsCard card = new DsCard();
        card.setBorder(BorderFactory.createEmptyBorder(1, UiTokens.SPACE_4, 1, UiTokens.SPACE_4));
        card.body().setLayout(new BoxLayout(card.body(), BoxLayout.Y_AXIS));
        return card;
    }

    private static JComponent sectionPanel(Section section, DsCard card) {
        JLabel title = new JLabel(section.title) {
            @Override public void updateUI() {
                super.updateUI();
                setFont(UiTokens.heading(UIManager.getFont("Label.font")));
                setForeground(ThemeColors.foreground());
            }
        };
        JPanel heading = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        heading.setOpaque(false);
        heading.add(title, BorderLayout.NORTH);
        if (!section.note.isEmpty()) {
            heading.add(description(section.note), BorderLayout.CENTER);
        }
        JPanel panel = new JPanel(new BorderLayout(0, UiTokens.SPACE_3));
        panel.setOpaque(false);
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.setBorder(BorderFactory.createEmptyBorder(0, 0, UiTokens.SPACE_4, 0));
        panel.add(heading, BorderLayout.NORTH);
        panel.add(card, BorderLayout.CENTER);
        return panel;
    }

    private static final class Row extends JPanel {
        final Setting setting;
        private boolean divided;

        Row(Setting setting) {
            super(new BorderLayout(0, 0));
            this.setting = setting;
            setOpaque(false);
            setAlignmentX(Component.LEFT_ALIGNMENT);
            JLabel title = new JLabel(setting.title()) {
                @Override public void updateUI() {
                    super.updateUI();
                    setFont(UiTokens.button(UIManager.getFont("Label.font")));
                    setForeground(ThemeColors.foreground());
                }
            };
            JPanel words = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
            words.setOpaque(false);
            words.add(title, setting.description().isEmpty() ? BorderLayout.CENTER : BorderLayout.NORTH);
            if (!setting.description().isEmpty()) {
                words.add(description(setting.description()), BorderLayout.CENTER);
            }
            if (setting.footer() != null) {
                words.add(setting.footer(), BorderLayout.SOUTH);
            }

            JPanel control = new JPanel(new GridBagLayout());
            control.setOpaque(false);
            GridBagConstraints leading = new GridBagConstraints();
            leading.weightx = 1;
            leading.anchor = GridBagConstraints.LINE_START;
            control.add(setting.control(), leading);
            // A footer-only row hides the column, so the footer gets the full width.
            control.setVisible(!Boolean.TRUE.equals(setting.control().getClientProperty(NO_CONTROL)));

            // Stack the control below the description when zoom or a narrow window would clip the title.
            BorderLayout layout = new BorderLayout(UiTokens.SPACE_6, UiTokens.SPACE_2);
            JPanel preference = new JPanel(layout) {
                @Override public void doLayout() {
                    int required = title.getPreferredSize().width + layout.getHgap()
                            + control.getPreferredSize().width;
                    String position = getWidth() < required ? BorderLayout.SOUTH : BorderLayout.EAST;
                    if (!position.equals(layout.getConstraints(control))) {
                        layout.removeLayoutComponent(control);
                        layout.addLayoutComponent(control, position);
                        // Stacking makes the row taller; invalidate it so the card's BoxLayout
                        // re-measures before the shared scroll reflow, or the row clips.
                        Row.this.revalidate();
                        queueContentReflow(this);
                    }
                    super.doLayout();
                }
            };
            preference.setOpaque(false);
            preference.add(words, BorderLayout.CENTER);
            nameControl(setting.control(), setting.title());
            preference.add(control, BorderLayout.EAST);
            add(preference, BorderLayout.CENTER);
        }

        /** Every visible row but the first in its card has a line above it. */
        void setDivided(boolean divided) {
            this.divided = divided;
            updateDivider();
        }

        private void updateDivider() {
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(divided ? 1 : 0, 0, 0, 0, ThemeColors.separator()),
                    BorderFactory.createEmptyBorder(UiTokens.SPACE_3, 0, UiTokens.SPACE_3, 0)));
        }

        @Override public void updateUI() {
            super.updateUI();
            updateDivider();
        }
    }

    /** The section names at the left. A list gives arrow keys, Home, End and typing to select. */
    private static final class SectionList extends JList<Section> {
        private int hovered = -1;
        /** Unscaled width when expanded; dragged wider or narrower. */
        int expandedWidth = SECTION_LIST_WIDTH;
        /** Icon-only rail; labels hide and the width locks to the rail. */
        boolean collapsed;
        /** Width while a collapse or expand transition runs; null at rest. */
        Integer animatedWidth;

        SectionList(Section[] values) {
            super(values);
            setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            getAccessibleContext().setAccessibleName("Settings sections");
            setCellRenderer(new SectionRenderer());
            ToolTipManager.sharedInstance().registerComponent(this);
            MouseAdapter hover = new MouseAdapter() {
                @Override public void mouseMoved(MouseEvent event) {
                    int index = locationToIndex(event.getPoint());
                    hover(index >= 0 && getCellBounds(index, index).contains(event.getPoint()) ? index : -1);
                }

                @Override public void mouseExited(MouseEvent event) {
                    hover(-1);
                }
            };
            addMouseListener(hover);
            addMouseMotionListener(hover);
        }

        private void hover(int index) {
            if (hovered == index) {
                return;
            }
            int previous = hovered;
            hovered = index;
            repaintIndex(previous);
            repaintIndex(index);
        }

        private void repaintIndex(int index) {
            if (index < 0) {
                return;
            }
            Rectangle bounds = getCellBounds(index, index);
            if (bounds != null) {
                repaint(bounds);
            }
        }

        @Override public void updateUI() {
            // JMeter's list UI also paints the renderer into the strip beside the cells, which shows as dots.
            setUI(new javax.swing.plaf.basic.BasicListUI());
            setBackground(ThemeColors.subtleSurface());
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 0, 1, ThemeColors.separator()),
                    BorderFactory.createEmptyBorder(
                            UiTokens.SPACE_3, UiTokens.SPACE_2, UiTokens.SPACE_3, UiTokens.SPACE_2)));
        }

        /** The logical width the list is showing, before zoom scaling. */
        int displayWidth() {
            return animatedWidth != null ? animatedWidth : collapsed ? SIDEBAR_COLLAPSED_WIDTH : expandedWidth;
        }

        /** Collapsed cells are icons only, so the section name shows as a tooltip instead. */
        @Override public String getToolTipText(MouseEvent event) {
            if (!collapsed || event == null) {
                return null;
            }
            int index = locationToIndex(event.getPoint());
            return index >= 0 && index < getModel().getSize() ? getModel().getElementAt(index).title : null;
        }

        @Override public Dimension getPreferredSize() {
            Dimension size = super.getPreferredSize();
            return new Dimension(Math.round(displayWidth() * UiTokens.zoom()), size.height);
        }
    }

    private static final class SectionRenderer extends JLabel implements ListCellRenderer<Section> {
        private Color fill;
        private boolean focused;

        SectionRenderer() {
            setIconTextGap(UiTokens.SPACE_3);
            setBorder(BorderFactory.createEmptyBorder(
                    UiTokens.SPACE_2 + 1, UiTokens.SPACE_3, UiTokens.SPACE_2 + 1, UiTokens.SPACE_3));
        }

        @Override public Component getListCellRendererComponent(
                JList<? extends Section> list, Section value, int index, boolean selected, boolean focus) {
            boolean collapsed = ((SectionList) list).collapsed;
            setText(collapsed ? "" : value.title);
            setToolTipText(collapsed ? value.title : null);
            // Collapsed cells hide the label, so the name must come from the accessible context.
            getAccessibleContext().setAccessibleName(value.title);
            setHorizontalAlignment(collapsed ? SwingConstants.CENTER : SwingConstants.LEADING);
            setIcon(value.icon);
            fill = selected ? ThemeColors.accentSoft()
                    : ((SectionList) list).hovered == index ? ThemeColors.hoverBackground() : null;
            focused = selected && focus;
            Color background = fill == null ? list.getBackground() : fill;
            setForeground(ThemeColors.readable(
                    selected ? ThemeColors.accent() : ThemeColors.foreground(), background));
            java.awt.Font base = UIManager.getFont("Label.font");
            setFont(selected ? UiTokens.button(base) : UiTokens.body(base));
            return this;
        }

        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int arc = UiTokens.RADIUS_SMALL;
            if (fill != null) {
                g.setColor(fill);
                g.fillRoundRect(0, 1, getWidth(), getHeight() - 2, arc, arc);
            }
            if (focused) {
                g.setColor(ThemeColors.focusRing());
                g.drawRoundRect(0, 1, getWidth() - 1, getHeight() - 3, arc, arc);
            }
            g.dispose();
            super.paintComponent(graphics);
        }
    }

    /** Shows the selected section, or every match while searching. */
    private void applyFilter() {
        String query = search.getText();
        boolean searching = !query.isBlank();
        if (searching) {
            sections.clearSelection();
        } else if (sections.getSelectedValue() != current) {
            sections.setSelectedValue(current, true);
            return;
        }
        Set<Section> shown = EnumSet.noneOf(Section.class);
        for (Row row : rows) {
            boolean visible = searching ? row.setting.matches(query) : row.setting.section() == current;
            row.setVisible(visible);
            if (visible) {
                row.setDivided(!shown.add(row.setting.section()));
            }
        }
        panels.forEach((section, panel) -> panel.setVisible(shown.contains(section)));
        empty.setVisible(shown.isEmpty());
        settle();
        scroll.getViewport().setViewPosition(new Point(0, 0));
        bodyPanel().repaint();
    }

    /** Selects a section, for callers that open Settings straight at it. No-op when it has no rows. */
    void selectSection(Section section) {
        if (!panels.containsKey(section)) {
            return;
        }
        if (!search.getText().isBlank()) {
            search.setText("");
        }
        sections.setSelectedValue(section, false);
        current = section;
        applyFilter();
    }

    PlaceholderTextField searchField() {
        return search;
    }

    List<String> visibleTitles() {
        return rows.stream().filter(Component::isVisible).map(row -> row.setting.title()).toList();
    }

    JList<Section> sectionList() {
        return sections;
    }

    boolean needsScrolling() {
        return scroll.getViewport().getView().getPreferredSize().height > scroll.getViewport().getExtentSize().height;
    }

    boolean isEmptyStateVisible() {
        return empty.isVisible();
    }
}
