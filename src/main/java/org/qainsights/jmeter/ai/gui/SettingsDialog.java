package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JCheckBox;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.Scrollable;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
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
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Searchable list of Feather Wand preferences. Each change is saved to {@code user.properties} at once.
 * <p>
 * Rows are built from the same menu items {@link PreferencesMenuBuilder} creates, so saving, telemetry and
 * the revert on a failed save stay in one place.
 */
final class SettingsDialog extends DsDialog {

    /**
     * One preference row. {@code keywords} adds searchable text that is not shown, such as choice labels.
     * Rows with a {@code group} sit under a collapsed heading at the end of the list.
     */
    record Setting(String title, String description, String keywords, JComponent control,
                   Icon icon, String group, JComponent footer) {
        Setting(String title, String description, String keywords, JComponent control, Icon icon) {
            this(title, description, keywords, control, icon, null, null);
        }

        boolean matches(String query) {
            String haystack = (title + ' ' + description + ' ' + keywords).toLowerCase(Locale.ROOT);
            for (String word : query.toLowerCase(Locale.ROOT).strip().split("\\s+")) {
                if (!haystack.contains(word)) {
                    return false;
                }
            }
            return true;
        }
    }

    static final String PRIVACY_GROUP = "Privacy";

    private static final int WIDTH = 520;
    private static final int HEIGHT = 620;

    /** A collapsed heading and the rows under it. */
    private static final class Group {
        final QuietButton header;
        final JPanel body = new JPanel();
        final List<Integer> rowIndexes = new ArrayList<>();
        boolean expanded;
        /** Closed by the user while a search had opened it; reset when the search is cleared. */
        boolean closedInSearch;

        Group(String name) {
            // Darklaf skips the button's own icon and text if it has child components.
            header = new QuietButton(name, QuietButton.Kind.GHOST) {
                @Override protected void paintComponent(Graphics graphics) {
                    super.paintComponent(graphics);
                    Icon chevron = isSelected() ? SettingsIcon.EXPANDED : SettingsIcon.COLLAPSED;
                    chevron.paintIcon(this, graphics, getWidth() - getInsets().right - chevron.getIconWidth(),
                            (getHeight() - chevron.getIconHeight()) / 2);
                }
            };
            header.setIcon(PRIVACY_GROUP.equals(name) ? SettingsIcon.PRIVACY : SettingsIcon.WALLET);
            header.setIconTextGap(UiTokens.SPACE_3);
            header.setHorizontalAlignment(JLabel.LEADING);
            body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
            body.setOpaque(false);
            body.setAlignmentX(Component.LEFT_ALIGNMENT);
            body.setVisible(false);
        }
    }

    private final List<Setting> settings;
    private final List<JComponent> rows = new ArrayList<>();
    private final java.util.Map<String, Group> groups = new java.util.LinkedHashMap<>();
    private final PlaceholderTextField search = new PlaceholderTextField();
    private final JLabel empty = new JLabel("No matching setting");

    SettingsDialog(Window owner, List<Setting> settings) {
        this(owner, parent -> settings);
    }

    /** {@code source} receives this dialog, so a notice about a failed save shows on it and not behind it. */
    SettingsDialog(Window owner, Function<Component, List<Setting>> source) {
        super(owner, "Settings", "Changes are saved to user.properties as you make them",
                null, false, false);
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
        for (Setting setting : this.settings) {
            JComponent row = row(setting);
            rows.add(row);
            if (setting.group() == null) {
                list.add(row);
            } else {
                groups.computeIfAbsent(setting.group(), Group::new).rowIndexes.add(rows.size() - 1);
            }
        }
        groups.forEach((name, group) -> {
            group.rowIndexes.forEach(index -> group.body.add(rows.get(index)));
            group.header.setAlignmentX(Component.LEFT_ALIGNMENT);
            group.header.getAccessibleContext().setAccessibleName(name);
            group.header.addActionListener(e -> {
                boolean open = !group.body.isVisible();
                group.expanded = open;
                group.closedInSearch = !open;
                applyFilter();
                if (open) {
                    SwingUtilities.invokeLater(() -> group.body.scrollRectToVisible(
                            new Rectangle(0, 0, group.body.getWidth(), group.body.getHeight())));
                }
            });
            JPanel heading = new JPanel(new BorderLayout());
            heading.setOpaque(false);
            heading.setAlignmentX(Component.LEFT_ALIGNMENT);
            heading.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_1, 0, UiTokens.SPACE_1, 0));
            heading.add(group.header);
            list.add(heading);
            list.add(group.body);
        });
        empty.setFont(UiTokens.body(empty.getFont()));
        empty.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
        empty.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_3, 0, 0, 0));
        empty.setAlignmentX(Component.LEFT_ALIGNMENT);
        empty.setVisible(false);
        list.add(empty);
        list.add(Box.createVerticalGlue());

        JPanel top = new ViewportWidthPanel();
        top.setOpaque(false);
        top.add(list, BorderLayout.NORTH);
        JScrollPane scroll = DsScrollPane.style(new JScrollPane(top), false);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent event) {
                SwingUtilities.invokeLater(() -> scroll.getViewport().setViewPosition(new Point(0, 0)));
            }
        });

        DsButton close = new DsButton("Close", DsButton.Kind.PRIMARY).compact();
        close.addActionListener(e -> dispose());
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        footer.setOpaque(false);
        footer.add(close);

        JPanel content = new JPanel(new BorderLayout(0, UiTokens.SPACE_3));
        content.setOpaque(false);
        content.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));
        DsField searchBox = new DsField(search);
        searchBox.add(new JLabel(SettingsIcon.SEARCH), BorderLayout.WEST);
        content.add(searchBox, BorderLayout.NORTH);
        content.add(scroll, BorderLayout.CENTER);
        content.add(footer, BorderLayout.SOUTH);
        bodyPanel().add(content, BorderLayout.CENTER);

        setMinimumSize(new Dimension(380, 320));
        Rectangle usable = usableBounds(owner);
        setSize(sizeFor(UiTokens.zoom(), usable));
        growToFit(scroll, usable);
        setLocationRelativeTo(owner);
        setLocation(locationWithin(getBounds(), usable));
        SwingUtilities.invokeLater(search::requestFocusInWindow);
    }

    /** Grows the dialog so the list needs no scroll bar, as far as the screen allows. */
    private void growToFit(JScrollPane scroll, Rectangle usable) {
        // Lay out for real, as pack() would; two passes because wrapped descriptions only know their
        // height once they know their width.
        if (!isDisplayable()) {
            addNotify();
        }
        validate();
        for (int pass = 0; pass < 2; pass++) {
            scroll.getViewport().getView().invalidate();
            validate();
            int missing = scroll.getViewport().getView().getPreferredSize().height
                    - scroll.getViewport().getExtentSize().height;
            if (missing <= 0) {
                return;
            }
            int height = getHeight() + missing;
            setSize(getWidth(), usable == null ? height : Math.min(height, usable.height));
        }
        validate();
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
                out.add(toggle(item));
            }
        }
        if (telemetry != null) {
            Setting row = toggle(telemetry);
            out.add(new Setting(row.title(), row.description(), row.keywords(), row.control(),
                    SettingsIcon.PRIVACY, PRIVACY_GROUP, null));
        }
        return out;
    }

    private static final String PROMPTICON_URL =
            "https://chromewebstore.google.com/detail/prompticon/niofgdlmoogjllonnpdhmajdginmcnke";

    static Setting quickReplies(Runnable edit) {
        DsButton customize = accentButton("Customize…", SettingsIcon.EDIT);
        customize.addActionListener(event -> edit.run());

        DsCard card = new DsCard().setRadius(UiTokens.RADIUS_SMALL);
        card.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_3, UiTokens.SPACE_1, UiTokens.SPACE_3));
        card.setBodyLayout(new BorderLayout(UiTokens.SPACE_2, 0));
        card.body().add(new JLabel(BrandLogo.icon("prompticon",
                Math.round(UiTokens.COMPACT_CONTROL_HEIGHT * UiTokens.zoom()))), BorderLayout.WEST);

        JPanel details = new JPanel(new BorderLayout());
        details.setOpaque(false);
        details.add(description("Want quick replies in your favorite AI chat?"), BorderLayout.CENTER);
        DsButton install = accentButton("Install Prompticon", SettingsIcon.EXTERNAL).compact();
        install.setHorizontalTextPosition(JLabel.LEADING);
        install.setToolTipText(PROMPTICON_URL);
        install.addActionListener(event -> MarkdownLinkSupport.openUrl(PROMPTICON_URL));
        JPanel links = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        links.setOpaque(false);
        links.add(install);
        details.add(links, BorderLayout.SOUTH);
        card.body().add(details, BorderLayout.CENTER);
        return new Setting("Quick replies", "Choose up to seven shortcuts and whether to send immediately.",
                "message prompt icon hover shortcuts draft edit send immediately install prompticon favorite AI chat",
                customize, SettingsIcon.REPLIES, null, card);
    }

    /** Row for the global AGENTS.md instructions; {@code edit} opens the editor dialog. */
    static Setting customInstructions(Runnable edit) {
        DsButton customize = accentButton("Edit…", SettingsIcon.EDIT);
        customize.addActionListener(event -> edit.run());
        return new Setting("Custom instructions (AGENTS.md)",
                "Extra instructions the agent follows in every conversation. Edit here or in any text editor.",
                "agents md markdown instructions customize rules preferences persona style",
                customize, SettingsIcon.MARKDOWN);
    }

    /** Row for Agent Mode skills (SKILL.md); {@code manage} opens the manager dialog. */
    static Setting skills(Runnable manage) {
        DsButton button = accentButton("Manage…", SettingsIcon.EDIT);
        button.addActionListener(event -> manage.run());
        return new Setting("Skills (SKILL.md)",
                "On-demand playbooks the agent loads when relevant. Manage built-in and custom skills.",
                "skills skill md playbook instructions references workflow @skills",
                button, SettingsIcon.BOOK);
    }

    /** Row for the unified Command Center (Super Key) with live enable toggle and Pro dialog style selector. */
    static Setting commandCenter(Component dialogParent, java.nio.file.Path propertiesPath) {
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.TRAILING, UiTokens.SPACE_2, 0));
        controls.setOpaque(false);

        CommandCenterConfig.DialogStyle[] styles = CommandCenterConfig.DialogStyle.values();
        FieldComboBox<CommandCenterConfig.DialogStyle> styleCombo =
                new FieldComboBox<>(styles, style -> style.label);
        styleCombo.setSelectedItem(CommandCenterConfig.dialogStyle());
        styleCombo.getAccessibleContext().setAccessibleName("Command center style");
        DsField styleField = new DsField(styleCombo);

        boolean initialEnabled = CommandCenterConfig.isEnabled();
        JCheckBox enabledBox = new DsCheckBox();
        enabledBox.setSelected(initialEnabled);
        enabledBox.getAccessibleContext().setAccessibleName("Command center (Super Key)");
        styleCombo.setEnabled(initialEnabled);

        boolean[] syncing = {false};
        styleCombo.addActionListener(event -> {
            if (syncing[0]) {
                return;
            }
            if (!(styleCombo.getSelectedItem() instanceof CommandCenterConfig.DialogStyle chosen)) {
                return;
            }
            CommandCenterConfig.DialogStyle previous = CommandCenterConfig.dialogStyle();
            if (chosen == previous) {
                return;
            }
            java.util.LinkedHashMap<String, String> values = new java.util.LinkedHashMap<>();
            values.put(CommandCenterConfig.STYLE_KEY, chosen.value);
            try {
                org.qainsights.jmeter.ai.utils.UserPropertiesWriter.apply(propertiesPath, values);
            } catch (java.io.IOException ex) {
                org.apache.jmeter.util.JMeterUtils.setProperty(CommandCenterConfig.STYLE_KEY, previous.value);
                syncing[0] = true;
                try {
                    styleCombo.setSelectedItem(previous);
                } finally {
                    syncing[0] = false;
                }
                org.qainsights.jmeter.ai.gui.ds.DsToast.error(dialogParent,
                        "Could not save preference to user.properties:\n" + ex.getMessage());
            }
        });

        enabledBox.addActionListener(event -> {
            boolean enabled = enabledBox.isSelected();
            java.util.LinkedHashMap<String, String> values = new java.util.LinkedHashMap<>();
            values.put(CommandCenterConfig.ENABLED_KEY, Boolean.toString(enabled));
            try {
                org.qainsights.jmeter.ai.utils.UserPropertiesWriter.apply(propertiesPath, values);
                styleCombo.setEnabled(enabled);
                CommandCenterController controller = CommandCenterController.current();
                if (controller != null) {
                    controller.setEnabled(enabled);
                }
                org.qainsights.jmeter.ai.telemetry.Telemetry.record(enabled
                        ? org.qainsights.jmeter.ai.telemetry.TelemetryFeature.PREF_COMMAND_CENTER_ON
                        : org.qainsights.jmeter.ai.telemetry.TelemetryFeature.PREF_COMMAND_CENTER_OFF);
            } catch (java.io.IOException ex) {
                enabledBox.setSelected(!enabled);
                styleCombo.setEnabled(!enabled);
                org.qainsights.jmeter.ai.gui.ds.DsToast.error(dialogParent,
                        "Could not save preference to user.properties:\n" + ex.getMessage());
            }
        });

        controls.add(styleField);
        controls.add(enabledBox);
        return new Setting(
                "Command center (Super Key)",
                "Search and add any JMeter element, run JMeter actions, Git commands, and Feather Wand tools from anywhere ("
                        + CommandCenterConfig.shortcutHint() + ").",
                "superkey super key command center palette spotlight shortcut ctrl+k cmd+k elements actions git sharp pill floating shadow",
                controls,
                SettingsIcon.SEARCH);
    }

    private static DsButton accentButton(String text, Icon icon) {
        DsButton button = new DsButton(text, DsButton.Kind.GHOST) {
            @Override public Color getForeground() {
                return ThemeColors.readable(ThemeColors.accent(), ThemeColors.surface());
            }
        };
        button.setIcon(icon);
        return button;
    }

    static final String SPEND_GROUP = "Spend limits";

    /** Rows for the estimated-spend limits in USD; an empty field turns that limit off. */
    static List<Setting> spendLimits(Component dialogParent, java.nio.file.Path propertiesPath) {
        return List.of(
                spendLimit(dialogParent, propertiesPath, "Limit per conversation (USD)",
                        org.qainsights.jmeter.ai.service.usage.SpendGuard.CONVERSATION_LIMIT_KEY,
                        "Estimated spend allowed in one conversation. Leave empty for no limit."),
                spendLimit(dialogParent, propertiesPath, "Limit per day (USD)",
                        org.qainsights.jmeter.ai.service.usage.SpendGuard.DAY_LIMIT_KEY,
                        "Estimated spend allowed per day across all conversations. At the limit, requests "
                                + "stop until you choose to continue."),
                spendLimit(dialogParent, propertiesPath, "Limit per month (USD)",
                        org.qainsights.jmeter.ai.service.usage.SpendGuard.MONTH_LIMIT_KEY,
                        "Estimated spend allowed per calendar month. Spend is priced at list prices and "
                                + "can differ from your provider's bill."));
    }

    private static Setting spendLimit(Component dialogParent, java.nio.file.Path propertiesPath,
                                      String title, String key, String description) {
        javax.swing.JTextField field = new javax.swing.JTextField(6);
        field.setText(org.qainsights.jmeter.ai.utils.AiConfig.getProperty(key, "").trim());
        field.getAccessibleContext().setAccessibleName(title);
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
        return new Setting(title, description, "spend budget cost limit cap dollars", new DsField(field),
                SettingsIcon.WALLET, SPEND_GROUP, null);
    }

    private static Setting toggle(JCheckBoxMenuItem item) {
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
        return new Setting(item.getText(), text(item.getToolTipText()), "", box, item.getIcon());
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
            if (combo.getSelectedItem() instanceof JMenuItem chosen && !chosen.isSelected()) {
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
        return new Setting(choices.getText(), text(choices.getToolTipText()), keywords.toString(),
                new DsField(combo), choices.getIcon());
    }

    private static void selectCurrent(FieldComboBox<JMenuItem> combo, List<JMenuItem> options) {
        options.stream().filter(JMenuItem::isSelected).findFirst().ifPresent(combo::setSelectedItem);
    }

    private static String text(String value) {
        return value == null ? "" : value.strip();
    }

    private static DsDescription description(String text) {
        DsDescription description = new DsDescription(text);
        // BoxLayout caches row heights. Recalculate after the text wraps at a new width.
        description.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent event) {
                description.revalidate();
            }
        });
        return description;
    }

    private static JComponent row(Setting setting) {
        JLabel title = new JLabel(setting.title()) {
            @Override public void updateUI() {
                super.updateUI();
                setFont(UiTokens.button(UIManager.getFont("Label.font")));
                setForeground(ThemeColors.foreground());
            }
        };

        JPanel words = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        words.setOpaque(false);
        words.add(title, BorderLayout.NORTH);
        if (!setting.description().isEmpty()) {
            words.add(description(setting.description()), BorderLayout.CENTER);
        }

        JPanel control = new JPanel(new BorderLayout());
        control.setOpaque(false);
        control.add(setting.control(), BorderLayout.NORTH);

        JPanel row = new JPanel(new BorderLayout(UiTokens.SPACE_3, 0)) {
            @Override public void updateUI() {
                super.updateUI();
                setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeColors.separator()),
                        BorderFactory.createEmptyBorder(UiTokens.SPACE_3, 0, UiTokens.SPACE_3, 0)));
            }
        };
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel symbol = new JLabel(setting.icon());
        symbol.setVerticalAlignment(JLabel.TOP);
        row.add(symbol, BorderLayout.WEST);
        JPanel content = new JPanel(new BorderLayout(UiTokens.SPACE_3, UiTokens.SPACE_2));
        content.setOpaque(false);
        // Stack the control below the description when zoom or a narrow window would clip the title.
        BorderLayout preferenceLayout = new BorderLayout(UiTokens.SPACE_3, UiTokens.SPACE_2);
        JPanel preference = new JPanel(preferenceLayout) {
            @Override public void doLayout() {
                int required = title.getPreferredSize().width + preferenceLayout.getHgap()
                        + control.getPreferredSize().width;
                String position = getWidth() < required ? BorderLayout.SOUTH : BorderLayout.EAST;
                if (!position.equals(preferenceLayout.getConstraints(control))) {
                    preferenceLayout.removeLayoutComponent(control);
                    preferenceLayout.addLayoutComponent(control, position);
                    revalidate();
                }
                super.doLayout();
            }
        };
        preference.setOpaque(false);
        preference.add(words, BorderLayout.CENTER);
        preference.add(control, BorderLayout.EAST);
        content.add(preference, BorderLayout.CENTER);
        if (setting.footer() != null) {
            content.add(setting.footer(), BorderLayout.SOUTH);
        }
        row.add(content, BorderLayout.CENTER);
        return row;
    }

    private void applyFilter() {
        String query = search.getText();
        boolean searching = !query.isBlank();
        boolean any = false;
        for (int i = 0; i < rows.size(); i++) {
            boolean visible = settings.get(i).matches(query);
            rows.get(i).setVisible(visible);
            any |= visible && settings.get(i).group() == null;
        }
        for (Group group : groups.values()) {
            boolean match = group.rowIndexes.stream().anyMatch(index -> rows.get(index).isVisible());
            group.header.getParent().setVisible(!searching || match);
            if (!searching) {
                group.closedInSearch = false;
            }
            // A search opens the group so its matches show; clearing the search restores the user's choice.
            boolean open = searching ? match && !group.closedInSearch : group.expanded;
            group.body.setVisible(open);
            group.header.setSelected(open);
            group.header.getAccessibleContext().setAccessibleDescription(open ? "Expanded" : "Collapsed");
            any |= searching && match;
        }
        empty.setVisible(!any);
        bodyPanel().revalidate();
        bodyPanel().repaint();
    }

    PlaceholderTextField searchField() {
        return search;
    }

    List<String> visibleTitles() {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            String group = settings.get(i).group();
            if (rows.get(i).isVisible() && (group == null || groups.get(group).body.isVisible())) {
                out.add(settings.get(i).title());
            }
        }
        return out;
    }

    DsButton groupHeader(String name) {
        return groups.get(name).header;
    }

    boolean needsScrolling() {
        JScrollPane scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, rows.get(0));
        return scroll.getViewport().getView().getPreferredSize().height > scroll.getViewport().getExtentSize().height;
    }

    boolean isEmptyStateVisible() {
        return empty.isVisible();
    }
}
