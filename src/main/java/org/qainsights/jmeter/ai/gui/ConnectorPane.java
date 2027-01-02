package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ScrollPaneConstants;
import javax.swing.Scrollable;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import org.qainsights.jmeter.ai.connect.ConnectorConfig;
import org.qainsights.jmeter.ai.connect.ConnectorPreset;
import org.qainsights.jmeter.ai.connect.ConnectorSession;
import org.qainsights.jmeter.ai.connect.ConnectorTools;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.mcp.McpTool;

/**
 * The settings of one connector, shown on the right of the Connectors window: its command and tokens, a
 * connection test, and which of the server's tools the Agent may use. Read-only tools start ticked; tools
 * that change data start unticked.
 */
final class ConnectorPane extends JPanel {

    private final ConnectorConfig existing;
    private final ConnectorPreset preset;
    private final Collection<String> takenIds;
    private final Function<ConnectorConfig, List<McpTool>> tester;

    private final PlaceholderTextField name = new PlaceholderTextField();
    private final PlaceholderTextField command = new PlaceholderTextField();
    private final Map<String, JTextField> variables = new LinkedHashMap<>();
    private final Map<String, String> prefixes = new LinkedHashMap<>();
    /** The user-name field of a value sent as HTTP Basic credentials, by variable name. */
    private final Map<String, JTextField> users = new LinkedHashMap<>();
    private final PlaceholderTextArea extra = new PlaceholderTextArea(3, 20);
    private final JTextArea status = ConnectorsDialog.wrappingText(" ");
    private final JPanel toolList = new JPanel();
    private final Map<String, DsCheckBox> toolBoxes = new LinkedHashMap<>();
    private final DsButton test = new DsButton("Test connection", DsButton.Kind.TONAL).compact();
    private final DsCheckBox enabled = new DsCheckBox("Use in Agent mode", true);
    private List<String> openedFields = List.of();
    private List<String> openedTicks = List.of();
    private boolean ticksEdited;

    ConnectorPane(ConnectorConfig existing, ConnectorPreset preset, Collection<String> takenIds) {
        this(existing, preset, takenIds, ConnectorPane::discover);
    }

    ConnectorPane(ConnectorConfig existing, ConnectorPreset preset, Collection<String> takenIds,
                  Function<ConnectorConfig, List<McpTool>> tester) {
        super(new BorderLayout(0, UiTokens.SPACE_2));
        setOpaque(false);
        this.existing = existing;
        this.preset = preset;
        this.takenIds = takenIds;
        this.tester = tester;

        JPanel form = new JPanel();
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.setOpaque(false);
        form.add(heading(existing == null ? preset.name() : existing.name(), preset));

        name.setText(existing == null ? (preset == ConnectorPreset.CUSTOM ? "" : preset.name()) : existing.name());
        name.setPlaceholder("Name, for example Datadog");
        form.add(field("Name", name));
        command.setText(existing == null ? preset.command() : existing.command());
        command.setPlaceholder("npx -y some-mcp-server, or https://example.com/mcp");
        form.add(field("Command or URL", command));

        Map<String, String> remaining = new LinkedHashMap<>(existing == null ? Map.of() : existing.environment());
        for (ConnectorPreset.Variable variable : preset.environment()) {
            JTextField input = variable.secret() ? new JPasswordField() : new PlaceholderTextField();
            if (input instanceof PlaceholderTextField plain) {
                plain.setPlaceholder(variable.placeholder());
            }
            String value = remaining.remove(variable.name());
            if (variable.userLabel() != null) {
                PlaceholderTextField user = new PlaceholderTextField();
                String[] credentials = basicCredentials(value);
                if (credentials != null) {
                    user.setText(credentials[0]);
                    value = credentials[1];
                }
                users.put(variable.name(), user);
                form.add(field(variable.userLabel(), user));
            }
            if (value != null && !variable.prefix().isEmpty() && value.startsWith(variable.prefix())) {
                value = value.substring(variable.prefix().length());
            }
            prefixes.put(variable.name(), variable.prefix());
            input.setText(value == null ? "" : value);
            variables.put(variable.name(), input);
            form.add(field(variable.label(), input));
        }
        StringBuilder lines = new StringBuilder();
        remaining.forEach((key, value) -> lines.append(key).append('=').append(value).append('\n'));
        extra.setText(lines.toString());
        extra.setPlaceholder("NAME=value, one per line. Sent as request headers when the server is a URL.");
        extra.setLineWrap(false);
        extra.setFont(UiTokens.mono(UIManager.getFont("Label.font")));
        extra.setForeground(ThemeColors.foreground());
        extra.setBackground(ThemeColors.surface());
        extra.getAccessibleContext().setAccessibleName("Environment variables");
        JScrollPane extraScroll = DsScrollPane.style(new JScrollPane(extra), true);
        extraScroll.setPreferredSize(new Dimension(10, UiTokens.CONTROL_HEIGHT * 2));
        form.add(labelled(preset.environment().isEmpty() ? "Environment variables or headers (tokens go here)"
                : "Other environment variables or headers", extraScroll));

        enabled.setSelected(existing == null || existing.enabled());
        enabled.setAlignmentX(Component.LEFT_ALIGNMENT);
        form.add(enabled);

        // A fixed two-line status: a long server error scrolls here instead of pushing the tool list away.
        status.setRows(2);
        JScrollPane statusScroll = DsScrollPane.style(new JScrollPane(status), false);
        statusScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        statusScroll.setOpaque(false);
        statusScroll.getViewport().setOpaque(false);
        JPanel testRow = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        testRow.setOpaque(false);
        testRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        testRow.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_2, 0, UiTokens.SPACE_2, 0));
        JPanel testSlot = new JPanel(new BorderLayout());
        testSlot.setOpaque(false);
        testSlot.add(test, BorderLayout.NORTH);
        testRow.add(testSlot, BorderLayout.WEST);
        testRow.add(statusScroll, BorderLayout.CENTER);
        form.add(testRow);
        test.addActionListener(e -> runTest());

        toolList.setLayout(new BoxLayout(toolList, BoxLayout.Y_AXIS));
        toolList.setOpaque(false);
        JPanel toolTop = new JPanel(new BorderLayout());
        toolTop.setOpaque(false);
        toolTop.add(toolList, BorderLayout.NORTH);
        JScrollPane toolScroll = DsScrollPane.style(new JScrollPane(toolTop), true);
        toolScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        toolScroll.getViewport().setOpaque(false);
        toolScroll.setOpaque(false);
        showToolHint();

        // The tool list keeps a usable height; in a short window the whole pane scrolls instead.
        toolScroll.setPreferredSize(new Dimension(10, UiTokens.CONTROL_HEIGHT * 5));
        JPanel content = new FillingPanel();
        content.add(form, BorderLayout.NORTH);
        content.add(labelled("Tools the agent may use", toolScroll), BorderLayout.CENTER);
        JScrollPane scroll = DsScrollPane.style(new JScrollPane(content), false);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        add(scroll, BorderLayout.CENTER);
        openedFields = fields();
    }

    /** Fills the viewport when there is room and scrolls vertically when there is not. */
    private static final class FillingPanel extends JPanel implements Scrollable {
        FillingPanel() {
            super(new BorderLayout(0, UiTokens.SPACE_2));
            setOpaque(false);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
            return UiTokens.CONTROL_HEIGHT;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return Math.max(UiTokens.CONTROL_HEIGHT, visible.height - UiTokens.CONTROL_HEIGHT);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return getParent() != null && getParent().getHeight() > getPreferredSize().height;
        }
    }

    /** The heading of a connector's pane: its logo, name and a line on what it needs. */
    static JComponent heading(String title, ConnectorPreset preset) {
        JLabel logo = new JLabel(ConnectorRow.icon(preset, 36, 24));
        JLabel name = LabelUtils.plain(title);
        name.setFont(UiTokens.heading(UIManager.getFont("Label.font")));
        name.setForeground(ThemeColors.foreground());
        JTextArea hint = ConnectorsDialog.wrappingText(preset.hint());
        JPanel copy = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        copy.setOpaque(false);
        copy.add(name, BorderLayout.NORTH);
        copy.add(hint, BorderLayout.CENTER);
        if (preset.helpUrl() != null) {
            copy.add(helpLink(preset), BorderLayout.SOUTH);
        }
        JPanel logoSlot = new JPanel(new BorderLayout());
        logoSlot.setOpaque(false);
        logoSlot.add(logo, BorderLayout.NORTH);
        JPanel heading = new JPanel(new BorderLayout(UiTokens.SPACE_3, 0));
        heading.setOpaque(false);
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        heading.setBorder(BorderFactory.createEmptyBorder(0, 0, UiTokens.SPACE_3, 0));
        heading.add(logoSlot, BorderLayout.WEST);
        heading.add(copy, BorderLayout.CENTER);
        return heading;
    }

    private static JComponent helpLink(ConnectorPreset preset) {
        javax.swing.JButton link = new javax.swing.JButton(preset.helpLabel());
        link.setBorderPainted(false);
        link.setContentAreaFilled(false);
        link.setFocusPainted(false);
        link.setMargin(new java.awt.Insets(0, 0, 0, 0));
        link.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
        link.setForeground(ThemeColors.accentText());
        link.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        link.setToolTipText(preset.helpUrl());
        link.addActionListener(event -> {
            try {
                java.awt.Desktop.getDesktop().browse(java.net.URI.create(preset.helpUrl()));
            } catch (Exception error) {
                org.qainsights.jmeter.ai.gui.ds.DsToast.error(link, "Could not open a browser. The guide is at " + preset.helpUrl());
            }
        });
        JPanel row = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0));
        row.setOpaque(false);
        row.add(link);
        return row;
    }

    /** True when a field or a tool tick differs from what the pane opened with. */
    boolean isDirty() {
        return ticksEdited || !fields().equals(openedFields) || !ticked().equals(openedTicks);
    }

    private List<String> fields() {
        List<String> values = new ArrayList<>(List.of(name.getText(), command.getText(), extra.getText(),
                String.valueOf(enabled.isSelected())));
        variables.values().forEach(input -> values.add(input.getText()));
        users.values().forEach(input -> values.add(input.getText()));
        return values;
    }

    private List<String> ticked() {
        return toolBoxes.entrySet().stream().filter(entry -> entry.getValue().isSelected())
                .map(Map.Entry::getKey).toList();
    }

    ConnectorConfig existing() {
        return existing;
    }

    void showStatus(String text, boolean error) {
        setStatus(text, error);
    }

    void runTest() {
        ConnectorConfig candidate = build();
        if (candidate == null) {
            return;
        }
        test.setEnabled(false);
        setStatus((candidate.remote() ? "Connecting to " : "Starting ") + candidate.name() + "...", false);
        new SwingWorker<List<McpTool>, Void>() {
            @Override
            protected List<McpTool> doInBackground() {
                return tester.apply(candidate);
            }

            @Override
            protected void done() {
                test.setEnabled(true);
                try {
                    showTools(get(), candidate);
                } catch (Exception error) {
                    Throwable cause = error.getCause() == null ? error : error.getCause();
                    setStatus(String.valueOf(cause.getMessage()), true);
                }
            }
        }.execute();
    }

    void showTools(List<McpTool> tools, ConnectorConfig connector) {
        // Ticks changed before a retest stay unsaved changes after it.
        ticksEdited |= !ticked().equals(openedTicks);
        toolBoxes.clear();
        toolList.removeAll();
        int writes = 0;
        for (McpTool tool : tools) {
            boolean readOnly = ConnectorTools.readOnly(tool);
            writes += readOnly ? 0 : 1;
            DsCheckBox box = new DsCheckBox(tool.name(), connector.allows(tool.name(), readOnly));
            box.putClientProperty("html.disable", Boolean.TRUE);
            box.setToolTipText(null);
            box.getAccessibleContext().setAccessibleDescription(
                    (readOnly ? "Reads only. " : "Changes data. ") + tool.description());
            toolBoxes.put(tool.name(), box);
            JPanel row = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
            row.setOpaque(false);
            row.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_1, UiTokens.SPACE_2, 0, UiTokens.SPACE_2));
            row.add(box, BorderLayout.CENTER);
            if (!readOnly) {
                row.add(new DsPill("Changes data", DsPill.Tone.WARNING), BorderLayout.EAST);
            }
            toolList.add(row);
        }
        openedTicks = ticked();
        toolList.add(Box.createVerticalStrut(UiTokens.SPACE_2));
        toolList.revalidate();
        toolList.repaint();
        setStatus(connector.remote()
                ? "Connected. " + tools.size() + " tools, " + writes + " can change data and ask before they run."
                : "Server started. " + tools.size() + " tools, " + writes + " can change data and ask before "
                        + "they run. The URL and token are checked when the agent first uses a tool.", false);
    }

    /** Names of the ticked tools, or null when the tool list has not been loaded. */
    Set<String> selectedTools() {
        if (toolBoxes.isEmpty()) {
            return null;
        }
        Set<String> selected = new LinkedHashSet<>();
        toolBoxes.forEach((tool, box) -> {
            if (box.isSelected()) {
                selected.add(tool);
            }
        });
        return selected;
    }

    DsCheckBox toolBox(String tool) {
        return toolBoxes.get(tool);
    }

    /** The user name and secret of a stored {@code Basic} header value, or null when it is not one. */
    private static String[] basicCredentials(String value) {
        if (value == null || !value.startsWith("Basic ")) {
            return null;
        }
        try {
            String decoded = new String(Base64.getDecoder().decode(value.substring(6).strip()),
                    StandardCharsets.UTF_8);
            int colon = decoded.indexOf(':');
            return colon < 0 ? null : new String[] {decoded.substring(0, colon), decoded.substring(colon + 1)};
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    void setUser(String name, String value) {
        users.get(name).setText(value);
    }

    String user(String name) {
        return users.get(name).getText();
    }

    void setVariable(String name, String value) {
        variables.get(name).setText(value);
    }

    String variable(String name) {
        JTextField input = variables.get(name);
        return input instanceof JPasswordField secret ? new String(secret.getPassword()) : input.getText();
    }

    void setUsed(boolean value) {
        enabled.setSelected(value);
    }

    void setCommand(String value) {
        command.setText(value);
    }

    void setExtraEnvironment(String lines) {
        extra.setText(lines);
    }

    String statusText() {
        return status.getText();
    }

    ConnectorConfig build() {
        String commandLine = command.getText().strip();
        if (commandLine.isEmpty()) {
            setStatus("Enter the command that starts the server, or its URL.", true);
            return null;
        }
        boolean remoteServer = commandLine.regionMatches(true, 0, "https://", 0, 8)
                || commandLine.regionMatches(true, 0, "http://", 0, 7);
        for (Map.Entry<String, JTextField> user : users.entrySet()) {
            if (!user.getValue().getText().isBlank() && variable(user.getKey()).isBlank()) {
                setStatus("Enter the token that goes with " + user.getValue().getText().strip() + ".", true);
                return null;
            }
        }
        Map<String, String> environment = new LinkedHashMap<>();
        variables.forEach((key, input) -> {
            String value = input instanceof JPasswordField secret
                    ? new String(secret.getPassword()) : input.getText();
            JTextField user = users.get(key);
            if (!value.isBlank() && user != null && !user.getText().isBlank()) {
                environment.put(key, "Basic " + Base64.getEncoder().encodeToString(
                        (user.getText().strip() + ":" + value.strip()).getBytes(StandardCharsets.UTF_8)));
            } else if (!value.isBlank()) {
                String prefix = prefixes.getOrDefault(key, "");
                String typed = value.strip();
                environment.put(key, typed.startsWith(prefix) ? typed : prefix + typed);
            }
        });
        for (String line : extra.getText().split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            int equals = line.indexOf('=');
            String key = equals < 0 ? "" : line.substring(0, equals).strip();
            // A URL server takes these as request headers, whose names may contain hyphens.
            if (!key.matches(remoteServer ? "[A-Za-z0-9_][A-Za-z0-9_-]*" : "[A-Za-z_][A-Za-z0-9_]*")) {
                setStatus("Environment variables and headers must be NAME=value, one per line.", true);
                return null;
            }
            String value = line.substring(equals + 1).strip();
            if (!value.isEmpty()) {
                environment.put(key, value);
            }
        }
        String label = name.getText().isBlank() ? preset.name() : name.getText().strip();
        String id = existing != null ? existing.id() : newId(preset.id().isEmpty() ? label : preset.id(), takenIds);
        Set<String> tools = selectedTools();
        if (tools == null && existing != null) {
            tools = existing.allowedTools();
        }
        // An always-allow choice was made for one server; it does not carry over to a different one.
        boolean sameServer = existing != null && existing.command().equals(commandLine)
                && existing.environment().equals(environment);
        Set<String> always = new LinkedHashSet<>(sameServer ? existing.alwaysAllowed() : Set.of());
        if (tools != null) {
            always.retainAll(tools);
        }
        return new ConnectorConfig(id, label, commandLine, environment, enabled.isSelected(), tools, always);
    }

    static String newId(String label, Collection<String> taken) {
        String base = label.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        base = base.isEmpty() ? "connector" : base.substring(0, Math.min(base.length(), 20));
        String id = base;
        for (int n = 2; taken.contains(id); n++) {
            id = base + n;
        }
        return id;
    }

    private static List<McpTool> discover(ConnectorConfig connector) {
        try (ConnectorSession session = ConnectorSession.start(connector)) {
            return new ArrayList<>(session.tools());
        }
    }

    private void showToolHint() {
        JLabel hint = LabelUtils.plain(existing == null || existing.allowedTools() == null
                ? "Test the connection to list the tools. Until then the agent gets the read-only ones."
                : "Test the connection to list the tools and change which ones the agent may use.");
        hint.setFont(UiTokens.caption(UIManager.getFont("Label.font")));
        hint.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
        hint.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2));
        toolList.add(hint);
    }

    private void setStatus(String text, boolean error) {
        status.setText(text == null || text.isBlank() ? " " : text);
        status.setCaretPosition(0);
        status.setForeground(error ? ThemeColors.error() : ThemeColors.secondaryText(ThemeColors.surface()));
        status.getAccessibleContext().setAccessibleName(status.getText());
    }

    private static JComponent field(String label, JTextField input) {
        input.getAccessibleContext().setAccessibleName(label);
        return labelled(label, new DsField(input));
    }

    private static JComponent labelled(String label, JComponent control) {
        JLabel caption = LabelUtils.plain(label);
        caption.setFont(UiTokens.label(UIManager.getFont("Label.font")));
        caption.setForeground(ThemeColors.secondaryText(ThemeColors.surface()));
        caption.setLabelFor(control);
        JPanel panel = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        panel.setOpaque(false);
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.setBorder(BorderFactory.createEmptyBorder(0, 0, UiTokens.SPACE_2, 0));
        panel.add(caption, BorderLayout.NORTH);
        panel.add(control, BorderLayout.CENTER);
        return panel;
    }
}
