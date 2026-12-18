package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.io.IOException;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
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
import org.qainsights.jmeter.ai.gui.ds.DsCard;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsConfirm;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsMessage;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

/** The Connectors screen: the external MCP servers the Agent may use, with add, edit, remove and on/off. */
final class ConnectorsDialog extends DsDialog {

    private static final int WIDTH = 520;
    private static final int HEIGHT = 460;

    private final ConnectorStore store;
    private final JPanel list = new JPanel();

    ConnectorsDialog(Window owner) {
        this(owner, ConnectorStore.user());
    }

    ConnectorsDialog(Window owner, ConnectorStore store) {
        super(owner, "Connectors", "External systems the agent can use in Agent mode", null, true, true);
        this.store = store;
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        list.setOpaque(false);

        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(list, BorderLayout.NORTH);
        JScrollPane scroll = DsScrollPane.style(new JScrollPane(top), false);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        footer.setOpaque(false);
        for (ConnectorPreset preset : ConnectorPreset.all()) {
            DsButton add = new DsButton(preset == ConnectorPreset.CUSTOM ? "Add custom" : "Add " + preset.name(),
                    DsButton.Kind.OUTLINED).compact();
            add.addActionListener(e -> edit(null, preset));
            footer.add(add);
        }
        DsButton close = new DsButton("Close", DsButton.Kind.PRIMARY).compact();
        close.addActionListener(e -> dispose());
        footer.add(close);

        JPanel content = new JPanel(new BorderLayout(0, UiTokens.SPACE_3));
        content.setOpaque(false);
        content.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));
        content.add(scroll, BorderLayout.CENTER);
        content.add(footer, BorderLayout.SOUTH);
        bodyPanel().add(content, BorderLayout.CENTER);

        refresh();
        float scale = JMeterUIDefaults.INSTANCE.getScale();
        setMinimumSize(new Dimension(380, 280));
        setSize(Math.round(WIDTH * scale), Math.round(HEIGHT * scale));
        setLocationRelativeTo(owner);
    }

    /** Number of connector cards shown (for tests). */
    int connectorCount() {
        return (int) java.util.Arrays.stream(list.getComponents()).filter(DsCard.class::isInstance).count();
    }

    void refresh() {
        list.removeAll();
        List<ConnectorConfig> connectors = store.load();
        if (connectors.isEmpty()) {
            JTextArea empty = wrappingText("No connectors yet. Add Grafana to let the agent read server "
                    + "metrics for a test run.");
            empty.setFont(UiTokens.body(UIManager.getFont("Label.font")));
            empty.setAlignmentX(Component.LEFT_ALIGNMENT);
            list.add(empty);
        }
        for (ConnectorConfig connector : connectors) {
            list.add(card(connector));
            list.add(Box.createVerticalStrut(UiTokens.SPACE_2));
        }
        list.revalidate();
        list.repaint();
    }

    private DsCard card(ConnectorConfig connector) {
        DsCard card = new DsCard(DsCard.Variant.SUBTLE, connector.name(), summary(connector));
        card.titleLabel().putClientProperty("html.disable", Boolean.TRUE);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);

        DsCheckBox enabled = new DsCheckBox("On", connector.enabled());
        enabled.getAccessibleContext().setAccessibleName("Use " + connector.name() + " in Agent mode");
        enabled.addActionListener(e -> {
            ConnectorConfig current = store.find(connector.id());
            if (current != null && save(current.withEnabled(enabled.isSelected()))) {
                refresh();
            }
        });
        DsButton edit = new DsButton("Edit", DsButton.Kind.GHOST).compact();
        edit.getAccessibleContext().setAccessibleName("Edit " + connector.name());
        edit.addActionListener(e -> edit(store.find(connector.id()), presetFor(connector)));
        DsButton remove = new DsButton("Remove", DsButton.Kind.GHOST).compact();
        remove.getAccessibleContext().setAccessibleName("Remove " + connector.name());
        remove.addActionListener(e -> {
            if (DsConfirm.ask(this, "Remove connector", "Remove " + connector.name()
                    + " and its saved token from user.properties?", "Remove", "Cancel", true)) {
                try {
                    store.remove(connector.id());
                } catch (IOException error) {
                    DsMessage.show(this, "Connectors", "Couldn't save to user.properties: " + error.getMessage());
                }
                refresh();
            }
        });
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_1, 0));
        actions.setOpaque(false);
        actions.add(enabled);
        actions.add(edit);
        actions.add(remove);
        card.setHeaderTrailing(actions);
        return card;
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
        area.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
        area.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
        return area;
    }

    static String summary(ConnectorConfig connector) {
        String tools = connector.allowedTools() == null ? "read-only tools"
                : connector.allowedTools().size() + (connector.allowedTools().size() == 1 ? " tool" : " tools");
        return (connector.enabled() ? "On" : "Off") + ", " + tools
                + (connector.alwaysAllowed().isEmpty() ? "" : ", " + connector.alwaysAllowed().size()
                        + " always allowed");
    }

    private static ConnectorPreset presetFor(ConnectorConfig connector) {
        return ConnectorPreset.all().stream().filter(preset -> preset.id().equals(connector.id()))
                .findFirst().orElse(ConnectorPreset.CUSTOM);
    }

    private void edit(ConnectorConfig existing, ConnectorPreset preset) {
        ConnectorConfig start = existing;
        if (start == null && !preset.id().isEmpty()) {
            start = store.find(preset.id());
        }
        ConnectorEditDialog dialog = new ConnectorEditDialog(this, start, preset,
                store.load().stream().map(ConnectorConfig::id).toList());
        dialog.setVisible(true);
        ConnectorConfig result = dialog.result();
        if (result != null && save(result)) {
            ConnectorManager.get().restart(result.id());
            refresh();
        }
    }

    private boolean save(ConnectorConfig connector) {
        try {
            store.save(connector);
            return true;
        } catch (IOException error) {
            DsMessage.show(this, "Connectors", "Couldn't save to user.properties: " + error.getMessage());
            return false;
        }
    }
}
