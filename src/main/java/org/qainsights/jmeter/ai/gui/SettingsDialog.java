package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.Scrollable;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import org.apache.jorphan.gui.JMeterUIDefaults;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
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

    /** One preference row. {@code keywords} adds searchable text that is not shown, such as choice labels. */
    record Setting(String title, String description, String keywords, JComponent control) {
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

    private static final int WIDTH = 520;
    private static final int HEIGHT = 620;

    private final List<Setting> settings;
    private final List<JComponent> rows = new ArrayList<>();
    private final PlaceholderTextField search = new PlaceholderTextField();
    private final JLabel empty = new JLabel("No matching setting");

    SettingsDialog(Window owner, List<Setting> settings) {
        this(owner, parent -> settings);
    }

    /** {@code source} receives this dialog, so a notice about a failed save shows on it and not behind it. */
    SettingsDialog(Window owner, Function<Component, List<Setting>> source) {
        super(owner, "Settings", "Changes are saved to user.properties as you make them",
                BrandLogo.icon("featherwand", 20), false, false);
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
            list.add(row);
        }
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
        content.add(new DsField(search), BorderLayout.NORTH);
        content.add(scroll, BorderLayout.CENTER);
        content.add(footer, BorderLayout.SOUTH);
        bodyPanel().add(content, BorderLayout.CENTER);

        setMinimumSize(new Dimension(380, 320));
        Rectangle usable = usableBounds(owner);
        setSize(sizeFor(JMeterUIDefaults.INSTANCE.getScale(), usable));
        setLocationRelativeTo(owner);
        setLocation(locationWithin(getBounds(), usable));
        SwingUtilities.invokeLater(search::requestFocusInWindow);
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

    private static Rectangle usableBounds(Window owner) {
        if (owner == null || GraphicsEnvironment.isHeadless()) {
            return null;
        }
        GraphicsConfiguration configuration = owner.getGraphicsConfiguration();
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
            out.add(toggle(telemetry));
        }
        return out;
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
        return new Setting(item.getText(), text(item.getToolTipText()), "", box);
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
                new DsField(combo));
    }

    private static void selectCurrent(FieldComboBox<JMenuItem> combo, List<JMenuItem> options) {
        options.stream().filter(JMenuItem::isSelected).findFirst().ifPresent(combo::setSelectedItem);
    }

    private static String text(String value) {
        return value == null ? "" : value.strip();
    }

    private static JComponent row(Setting setting) {
        JLabel title = new JLabel(setting.title());
        title.setFont(UiTokens.body(title.getFont()));
        title.setForeground(ThemeColors.foreground());

        JPanel words = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        words.setOpaque(false);
        words.add(title, BorderLayout.NORTH);
        if (!setting.description().isEmpty()) {
            JTextArea description = new JTextArea(setting.description());
            description.setEditable(false);
            description.setFocusable(false);
            description.setOpaque(false);
            description.setLineWrap(true);
            description.setWrapStyleWord(true);
            description.setBorder(null);
            description.setMargin(new java.awt.Insets(0, 0, 0, 0));
            // A moving caret would scroll the list to the last description when the dialog opens.
            ((javax.swing.text.DefaultCaret) description.getCaret())
                    .setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
            description.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
            description.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
            words.add(description, BorderLayout.CENTER);
        }

        JPanel control = new JPanel(new BorderLayout());
        control.setOpaque(false);
        control.add(setting.control(), BorderLayout.NORTH);

        JPanel row = new JPanel(new BorderLayout(UiTokens.SPACE_4, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(UiTokens.SPACE_3, 0, UiTokens.SPACE_3, 0)));
        row.add(words, BorderLayout.CENTER);
        row.add(control, BorderLayout.EAST);
        return row;
    }

    private void applyFilter() {
        String query = search.getText();
        boolean any = false;
        for (int i = 0; i < rows.size(); i++) {
            boolean visible = settings.get(i).matches(query);
            rows.get(i).setVisible(visible);
            any |= visible;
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
            if (rows.get(i).isVisible()) {
                out.add(settings.get(i).title());
            }
        }
        return out;
    }

    boolean isEmptyStateVisible() {
        return empty.isVisible();
    }
}
