package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.ScrollPaneConstants;
import javax.swing.UIManager;
import org.apache.jorphan.gui.JMeterUIDefaults;
import org.qainsights.jmeter.ai.connect.ConnectorConfig;
import org.qainsights.jmeter.ai.connect.ConnectorManager;
import org.qainsights.jmeter.ai.connect.ConnectorPreset;
import org.qainsights.jmeter.ai.connect.ConnectorStore;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsConfirm;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.mcp.McpTool;

/**
 * The Connectors window: every connector in a list on the left and the selected one's settings on the
 * right, the same layout as Connect a provider.
 */
final class ConnectorsDialog extends DsDialog {

    private static final int WIDTH = 850;
    private static final int HEIGHT = 580;

    /** One list entry: a named connector, a saved custom server, or the entry that adds a custom server. */
    private record Entry(ConnectorPreset preset, String connectorId) {
    }

    private final ConnectorStore store;
    private final Function<ConnectorConfig, List<McpTool>> tester;
    private final JPanel rows = new JPanel();
    private final JPanel detail = new JPanel(new BorderLayout());
    private final DsButton save = new DsButton("Save", DsButton.Kind.PRIMARY).compact();
    private final DsButton remove = new DsButton("Remove", DsButton.Kind.OUTLINED).compact();
    private final List<Entry> entries = new ArrayList<>();
    private final List<ConnectorRow> rowViews = new ArrayList<>();
    private Entry selected;
    private ConnectorPane pane;

    ConnectorsDialog(Window owner) {
        this(owner, ConnectorStore.user(), null);
    }

    ConnectorsDialog(Window owner, ConnectorStore store, Function<ConnectorConfig, List<McpTool>> tester) {
        super(owner, "Connectors", "External systems the agent can use in Agent mode", null, true, true);
        this.store = store;
        this.tester = tester;

        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        rows.setOpaque(false);
        JPanel rowsTop = new JPanel(new BorderLayout());
        rowsTop.setOpaque(false);
        rowsTop.add(rows, BorderLayout.NORTH);
        JScrollPane navigation = DsScrollPane.style(new JScrollPane(rowsTop), false);
        navigation.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        navigation.setOpaque(false);
        navigation.getViewport().setOpaque(false);

        detail.setOpaque(false);
        detail.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 1, 0, 0, ThemeColors.separator()),
                BorderFactory.createEmptyBorder(0, UiTokens.SPACE_4, 0, 0)));

        JPanel body = new JPanel(new BorderLayout(UiTokens.SPACE_4, 0));
        body.setOpaque(false);
        body.add(navigation, BorderLayout.WEST);
        body.add(detail, BorderLayout.CENTER);

        DsButton close = new DsButton("Close", DsButton.Kind.GHOST).compact();
        close.addActionListener(e -> dispose());
        save.addActionListener(e -> save());
        remove.addActionListener(e -> {
            if (pane != null && pane.existing() != null && DsConfirm.ask(this, "Remove connector", "Remove "
                    + pane.existing().name() + " and its saved token from user.properties?", "Remove",
                    "Cancel", true)) {
                remove();
            }
        });
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        left.setOpaque(false);
        left.add(remove);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        right.setOpaque(false);
        right.add(close);
        right.add(save);
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        footer.add(left, BorderLayout.WEST);
        footer.add(right, BorderLayout.EAST);

        JPanel content = new JPanel(new BorderLayout(0, UiTokens.SPACE_3));
        content.setOpaque(false);
        content.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));
        content.add(body, BorderLayout.CENTER);
        content.add(footer, BorderLayout.SOUTH);
        bodyPanel().add(content, BorderLayout.CENTER);

        reload(new Entry(ConnectorPreset.GRAFANA, ConnectorPreset.GRAFANA.id()));
        float scale = JMeterUIDefaults.INSTANCE.getScale();
        java.awt.Rectangle screen =
                java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setMinimumSize(new Dimension(Math.min(640, screen.width), Math.min(480, screen.height)));
        setSize(Math.min(Math.round(WIDTH * scale), screen.width),
                Math.min(Math.round(HEIGHT * scale), screen.height));
        setLocationRelativeTo(owner);
    }

    /** Titles of the list entries, in order (for tests). */
    List<String> rowTitles() {
        return rowViews.stream().map(ConnectorRow::title).toList();
    }

    ConnectorRow row(String title) {
        return rowViews.stream().filter(row -> row.title().equals(title)).findFirst().orElse(null);
    }

    /** The settings pane of the selected connector, or null for one that is not available yet. */
    ConnectorPane pane() {
        return pane;
    }

    boolean canSave() {
        return save.isEnabled();
    }

    boolean canRemove() {
        return remove.isVisible();
    }

    void select(String title) {
        int index = rowTitles().indexOf(title);
        if (index >= 0) {
            show(entries.get(index));
        }
    }

    void save() {
        if (pane == null) {
            return;
        }
        ConnectorConfig built = pane.build();
        if (built == null) {
            return;
        }
        try {
            store.save(built);
        } catch (IOException error) {
            pane.showStatus("Couldn't save to user.properties: " + error.getMessage(), true);
            return;
        }
        ConnectorManager.get().restart(built.id());
        reload(new Entry(selected.preset(), built.id()));
        pane.showStatus("Saved.", false);
    }

    void remove() {
        String id = pane.existing().id();
        try {
            store.remove(id);
        } catch (IOException error) {
            pane.showStatus("Couldn't save to user.properties: " + error.getMessage(), true);
            return;
        }
        ConnectorManager.get().restart(id);
        reload(new Entry(selected.preset(), selected.preset() == ConnectorPreset.CUSTOM ? null : id));
    }

    private void reload(Entry select) {
        entries.clear();
        rowViews.clear();
        rows.removeAll();
        List<ConnectorConfig> saved = store.load();
        for (ConnectorPreset preset : ConnectorPreset.named()) {
            ConnectorConfig connector = find(saved, preset.id());
            add(new Entry(preset, preset.id()), preset.name(),
                    preset.available() ? preset.summary() : "Not available yet",
                    connector == null || !preset.available() ? null : connector.enabled());
        }
        for (ConnectorConfig connector : saved) {
            if (ConnectorPreset.named().stream().noneMatch(preset -> preset.id().equals(connector.id()))) {
                add(new Entry(ConnectorPreset.CUSTOM, connector.id()), connector.name(), "Custom MCP server",
                        connector.enabled());
            }
        }
        add(new Entry(ConnectorPreset.CUSTOM, null), "Add custom server", ConnectorPreset.CUSTOM.summary(), null);
        rows.revalidate();
        rows.repaint();
        show(entries.contains(select) ? select : entries.get(0));
    }

    private void add(Entry entry, String title, String hint, Boolean on) {
        ConnectorRow row = new ConnectorRow(title, hint, entry.preset());
        row.setState(on);
        row.onActivate(() -> open(entry));
        entries.add(entry);
        rowViews.add(row);
        rows.add(row);
    }

    /** Opens another connector; unsaved changes to the current one are only dropped after asking. */
    private void open(Entry entry) {
        if (entry.equals(selected) || (pane != null && pane.isDirty() && !DsConfirm.ask(this,
                "Discard changes", "Changes to this connector are not saved. Discard them?", "Discard",
                "Keep editing", true))) {
            return;
        }
        show(entry);
    }

    private void show(Entry entry) {
        selected = entry;
        for (int i = 0; i < entries.size(); i++) {
            rowViews.get(i).setSelected(entries.get(i).equals(entry));
        }
        List<ConnectorConfig> saved = store.load();
        ConnectorConfig existing = entry.connectorId() == null ? null : find(saved, entry.connectorId());
        detail.removeAll();
        if (entry.preset().available()) {
            // A custom server never takes the id of a named connector, or it would show up as that one.
            List<String> taken = new ArrayList<>(saved.stream().map(ConnectorConfig::id).toList());
            if (entry.preset() == ConnectorPreset.CUSTOM) {
                ConnectorPreset.named().forEach(preset -> taken.add(preset.id()));
            }
            pane = tester == null ? new ConnectorPane(existing, entry.preset(), taken)
                    : new ConnectorPane(existing, entry.preset(), taken, tester);
            detail.add(pane, BorderLayout.CENTER);
        } else {
            pane = null;
            detail.add(unavailable(entry.preset()), BorderLayout.CENTER);
        }
        save.setEnabled(pane != null);
        remove.setVisible(existing != null && pane != null);
        detail.revalidate();
        detail.repaint();
    }

    private static JComponent unavailable(ConnectorPreset preset) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        panel.add(ConnectorPane.heading(preset.name(), preset), BorderLayout.NORTH);
        JTextArea note = wrappingText(preset.summary() + ". This connector is planned. Until it is here, a "
                + "server for it that runs as a local command or is reached by URL can be added under Add custom "
                + "server.");
        note.setFont(UiTokens.body(UIManager.getFont("Label.font")));
        panel.add(note, BorderLayout.CENTER);
        return panel;
    }

    private static ConnectorConfig find(List<ConnectorConfig> connectors, String id) {
        return connectors.stream().filter(c -> c.id().equals(id)).findFirst().orElse(null);
    }

    /** Read-only caption text that wraps instead of being cut off. */
    static JTextArea wrappingText(String text) {
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setFocusable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setBorder(BorderFactory.createEmptyBorder());
        area.setMargin(new java.awt.Insets(0, 0, 0, 0));
        area.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
        area.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
        return area;
    }
}
