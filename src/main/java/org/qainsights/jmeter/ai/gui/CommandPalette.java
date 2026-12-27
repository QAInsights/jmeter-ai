package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Window;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.awt.event.WindowFocusListener;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.Icon;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JTextField;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.MenuElement;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import org.apache.jorphan.gui.JMeterUIDefaults;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/**
 * Searchable list of every Feather Wand action, opened from the keyboard.
 * <p>
 * Type to filter, Up/Down to move, Enter to run, Esc to close. Commands are collected each time the
 * palette opens, so toggles show their current state.
 */
final class CommandPalette extends JDialog {

    /** One runnable entry. {@code shortcut} is display text and may be empty. */
    record Command(String title, String shortcut, Icon icon, Runnable action) {
        Command {
            title = title == null ? "" : title.strip();
            shortcut = shortcut == null ? "" : shortcut;
        }
    }

    private static final int WIDTH = 460;
    private static final int MAX_VISIBLE_ROWS = 9;

    private final List<Command> commands;
    private final JTextField search;
    private final DefaultListModel<Match> model = new DefaultListModel<>();
    private final JList<Match> list = new JList<>(model) {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }
    };
    private final JLabel empty = new JLabel("No matching command");

    CommandPalette(Window owner, List<Command> commands) {
        super(owner);
        setUndecorated(true);
        this.commands = List.copyOf(commands);

        PlaceholderTextField field = new PlaceholderTextField();
        field.setPlaceholder("Search commands");
        search = field;
        search.getAccessibleContext().setAccessibleName("Search commands");
        search.setFont(UiTokens.body(search.getFont()));
        search.setBorder(BorderFactory.createEmptyBorder());
        JPanel searchBar = new JPanel(new BorderLayout(UiTokens.SPACE_3, 0));
        searchBar.setOpaque(false);
        searchBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(
                        UiTokens.SPACE_3, UiTokens.SPACE_3, UiTokens.SPACE_3, UiTokens.SPACE_3)));
        search.setBackground(ThemeColors.popupBackground());
        searchBar.add(new JLabel(SettingsIcon.SEARCH), BorderLayout.WEST);
        searchBar.add(search, BorderLayout.CENTER);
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
        search.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                switch (e.getKeyCode()) {
                    case KeyEvent.VK_ENTER -> runSelected();
                    case KeyEvent.VK_ESCAPE -> dispose();
                    case KeyEvent.VK_DOWN -> move(1);
                    case KeyEvent.VK_UP -> move(-1);
                    case KeyEvent.VK_PAGE_DOWN -> move(MAX_VISIBLE_ROWS);
                    case KeyEvent.VK_PAGE_UP -> move(-MAX_VISIBLE_ROWS);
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
        list.setCellRenderer(new Row());
        list.getAccessibleContext().setAccessibleName("Commands");
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int index = list.locationToIndex(e.getPoint());
                if (SwingUtilities.isLeftMouseButton(e) && index >= 0 && list.getCellBounds(index, index).contains(e.getPoint())) {
                    list.setSelectedIndex(index);
                    runSelected();
                }
            }
        });

        empty.setFont(UiTokens.body(empty.getFont()));
        empty.setForeground(ThemeColors.secondaryText(ThemeColors.popupBackground()));
        empty.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_3, UiTokens.SPACE_3, UiTokens.SPACE_3, UiTokens.SPACE_3));

        JPanel content = new JPanel(new BorderLayout());
        content.setBackground(ThemeColors.popupBackground());
        content.setBorder(BorderFactory.createLineBorder(ThemeColors.border()));
        content.add(searchBar, BorderLayout.NORTH);
        javax.swing.JScrollPane scroll = DsScrollPane.style(new javax.swing.JScrollPane(list), false);
        scroll.setHorizontalScrollBarPolicy(javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_1, 0, UiTokens.SPACE_1, 0));
        scroll.getViewport().setBackground(ThemeColors.popupBackground());
        content.add(scroll, BorderLayout.CENTER);
        content.add(empty, BorderLayout.SOUTH);
        setContentPane(content);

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

    /** Opens the palette near the top of {@code anchor}, the way editors place theirs. */
    static CommandPalette open(Component anchor, List<Command> commands) {
        Window owner = anchor instanceof Window window ? window : SwingUtilities.getWindowAncestor(anchor);
        CommandPalette palette = new CommandPalette(owner, commands);
        java.awt.Point origin = anchor.isShowing() ? anchor.getLocationOnScreen() : new java.awt.Point();
        int scaledWidth = Math.round(WIDTH * JMeterUIDefaults.INSTANCE.getScale());
        int width = Math.min(scaledWidth, Math.max(260, anchor.getWidth() - 2 * UiTokens.SPACE_3));
        palette.setSize(width, palette.getPreferredSize().height);
        palette.setLocation(origin.x + (anchor.getWidth() - width) / 2, origin.y + UiTokens.SPACE_8 * 2);
        palette.setVisible(true);
        palette.search.requestFocusInWindow();
        return palette;
    }

    /**
     * Ranks commands for a query: title prefix, then word prefix, then substring, then letters in
     * order. Ties keep the original order. A blank query returns everything.
     */
    static List<Command> filter(List<Command> commands, String query) {
        return matches(commands, query).stream().map(Match::command).toList();
    }

    private record Match(Command command, int score, BitSet positions) {
        String displayTitle() {
            String title = command.title();
            if (positions.isEmpty()) {
                return title;
            }
            StringBuilder html = new StringBuilder("<html>");
            int start = 0;
            for (int i = positions.nextSetBit(0); i >= 0; i = positions.nextSetBit(start)) {
                html.append(WelcomeCardSpec.escapeHtml(title.substring(start, i)));
                start = positions.nextClearBit(i);
                html.append("<b><u>").append(WelcomeCardSpec.escapeHtml(title.substring(i, start)))
                        .append("</u></b>");
            }
            html.append(WelcomeCardSpec.escapeHtml(title.substring(start)));
            return html.append("</html>").toString().replace(" ", "&nbsp;");
        }
    }

    private static List<Match> matches(List<Command> commands, String query) {
        String needle = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        List<Match> scored = new ArrayList<>();
        for (Command command : commands) {
            String title = command.title().toLowerCase(Locale.ROOT);
            BitSet positions = new BitSet();
            int score = score(title, needle, positions);
            if (score < Integer.MAX_VALUE) {
                // Case conversion can expand a character, invalidating offsets in the original.
                if (title.length() != command.title().length()) {
                    positions.clear();
                }
                scored.add(new Match(command, score, positions));
            }
        }
        scored.sort(Comparator.comparingInt(Match::score));
        return scored;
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
        int next = 0;
        for (int i = 0; i < title.length() && next < needle.length(); i++) {
            if (title.charAt(i) == needle.charAt(next)) {
                positions.set(i);
                next++;
            }
        }
        return next == needle.length() ? 3 : Integer.MAX_VALUE;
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
            // Choices such as agent mode use their submenu's icon.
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

    private void refresh() {
        model.clear();
        matches(commands, search.getText()).forEach(model::addElement);
        empty.setVisible(model.isEmpty());
        list.setVisibleRowCount(Math.max(1, Math.min(MAX_VISIBLE_ROWS, model.size())));
        if (!model.isEmpty()) {
            list.setSelectedIndex(0);
            list.ensureIndexIsVisible(0);
        }
        if (isDisplayable()) {
            setSize(getWidth(), getPreferredSize().height);
            validate();
        }
    }

    private void move(int delta) {
        if (model.isEmpty()) {
            return;
        }
        int index = Math.max(0, Math.min(model.size() - 1, list.getSelectedIndex() + delta));
        list.setSelectedIndex(index);
        list.ensureIndexIsVisible(index);
    }

    private void runSelected() {
        Match selected = list.getSelectedValue();
        if (selected == null) {
            return;
        }
        Command command = selected.command();
        dispose();
        if (command.action() != null) {
            // After the palette is gone, so focus returns to the owner before the action opens anything.
            SwingUtilities.invokeLater(command.action());
        }
    }

    List<Command> visibleCommands() {
        List<Command> out = new ArrayList<>();
        for (int i = 0; i < model.size(); i++) {
            out.add(model.get(i).command());
        }
        return out;
    }

    JTextField searchField() {
        return search;
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension size = super.getPreferredSize();
        int scaledWidth = Math.round(WIDTH * JMeterUIDefaults.INSTANCE.getScale());
        return new Dimension(isDisplayable() && getWidth() > 0 ? getWidth() : scaledWidth, size.height);
    }

    private static final class Row extends JPanel implements ListCellRenderer<Match> {
        private final JLabel title = new JLabel();
        private final DsPill keycap = new DsPill("", DsPill.Tone.NEUTRAL).monoFont();

        Row() {
            super(new BorderLayout(UiTokens.SPACE_3, 0));
            setBorder(BorderFactory.createEmptyBorder(0, UiTokens.SPACE_3, 0, UiTokens.SPACE_3));
            title.setFont(UiTokens.body(title.getFont()));
            title.setIconTextGap(UiTokens.SPACE_3);
            add(title, BorderLayout.CENTER);
            JPanel trailing = new JPanel(new java.awt.GridBagLayout());
            trailing.setOpaque(false);
            trailing.add(keycap);
            add(trailing, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(
                JList<? extends Match> list, Match match, int index, boolean selected, boolean focused) {
            Command value = match.command();
            title.setIcon(value.icon());
            title.setText(match.displayTitle());
            title.setForeground(ThemeColors.foreground());
            keycap.setText(value.shortcut());
            keycap.setVisible(!value.shortcut().isEmpty());
            // HTML highlights can wrap in a narrow, fixed-height row. Let Swing
            // ellipsize the plain title when the highlighted version won't fit.
            if (!match.positions().isEmpty() && list.getWidth() > 0 && getPreferredSize().width > list.getWidth()) {
                title.setText(value.title());
            }
            getAccessibleContext().setAccessibleName(
                    value.shortcut().isEmpty() ? value.title() : value.title() + ", " + value.shortcut());
            setBackground(selected ? ThemeColors.selectedBackground() : ThemeColors.popupBackground());
            return this;
        }
    }
}
