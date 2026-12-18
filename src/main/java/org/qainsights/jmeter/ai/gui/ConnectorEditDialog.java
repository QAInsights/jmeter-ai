package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.util.ArrayList;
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
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import org.apache.jorphan.gui.JMeterUIDefaults;
import org.qainsights.jmeter.ai.connect.ConnectorConfig;
import org.qainsights.jmeter.ai.connect.ConnectorPreset;
import org.qainsights.jmeter.ai.connect.ConnectorSession;
import org.qainsights.jmeter.ai.connect.ConnectorTools;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsPill;
import org.qainsights.jmeter.ai.gui.ds.DsScrollPane;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.mcp.McpTool;

/**
 * Adds or edits one connector: its command and tokens, a connection test, and which of the server's tools
 * the Agent may use. Read-only tools start ticked; tools that change data start unticked.
 */
final class ConnectorEditDialog extends DsDialog {

    private static final int WIDTH = 560;
    private static final int HEIGHT = 620;

    private final ConnectorConfig existing;
    private final ConnectorPreset preset;
    private final Collection<String> takenIds;
    private final Function<ConnectorConfig, List<McpTool>> tester;

    private final PlaceholderTextField name = new PlaceholderTextField();
    private final PlaceholderTextField command = new PlaceholderTextField();
    private final Map<String, JTextField> variables = new LinkedHashMap<>();
    private final PlaceholderTextArea extra = new PlaceholderTextArea(3, 20);
    private final JTextArea status = ConnectorsDialog.wrappingText(" ");
    private final JPanel toolList = new JPanel();
    private final Map<String, DsCheckBox> toolBoxes = new LinkedHashMap<>();
    private final DsButton test = new DsButton("Test connection", DsButton.Kind.TONAL).compact();
    private final DsButton save = new DsButton("Save", DsButton.Kind.PRIMARY).compact();
    private ConnectorConfig result;

    ConnectorEditDialog(Window owner, ConnectorConfig existing, ConnectorPreset preset,
                        Collection<String> takenIds) {
        this(owner, existing, preset, takenIds, ConnectorEditDialog::discover);
    }

    ConnectorEditDialog(Window owner, ConnectorConfig existing, ConnectorPreset preset,
                        Collection<String> takenIds, Function<ConnectorConfig, List<McpTool>> tester) {
        super(owner, existing == null ? "Add " + article(preset) : "Edit " + existing.name(), preset.hint(),
                null, true, true);
        this.existing = existing;
        this.preset = preset;
        this.takenIds = takenIds;
        this.tester = tester;

        JPanel form = new JPanel();
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.setOpaque(false);

        name.setText(existing == null ? (preset == ConnectorPreset.CUSTOM ? "" : preset.name()) : existing.name());
        name.setPlaceholder("Name, for example Datadog");
        form.add(field("Name", name));
        command.setText(existing == null ? preset.command() : existing.command());
        command.setPlaceholder("Command that starts the MCP server, for example npx -y some-mcp-server");
        form.add(field("Command", command));

        Map<String, String> remaining = new LinkedHashMap<>(existing == null ? Map.of() : existing.environment());
        for (ConnectorPreset.Variable variable : preset.environment()) {
            JTextField input = variable.secret() ? new JPasswordField() : new PlaceholderTextField();
            if (input instanceof PlaceholderTextField plain) {
                plain.setPlaceholder(variable.placeholder());
            }
            String value = remaining.remove(variable.name());
            input.setText(value == null ? "" : value);
            variables.put(variable.name(), input);
            form.add(field(variable.name(), input));
        }
        StringBuilder lines = new StringBuilder();
        remaining.forEach((key, value) -> lines.append(key).append('=').append(value).append('\n'));
        extra.setText(lines.toString());
        extra.setPlaceholder("NAME=value, one per line");
        extra.setLineWrap(false);
        extra.setFont(UiTokens.mono(UIManager.getFont("Label.font")));
        extra.setForeground(ThemeColors.foreground());
        extra.setBackground(ThemeColors.surface());
        extra.getAccessibleContext().setAccessibleName("Environment variables");
        JScrollPane extraScroll = DsScrollPane.style(new JScrollPane(extra), true);
        extraScroll.setPreferredSize(new Dimension(10, UiTokens.CONTROL_HEIGHT * 2));
        form.add(labelled(preset.environment().isEmpty() ? "Environment variables (tokens go here)"
                : "Other environment variables", extraScroll));

        JPanel testRow = new JPanel(new BorderLayout(UiTokens.SPACE_2, 0));
        testRow.setOpaque(false);
        testRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        testRow.setBorder(BorderFactory.createEmptyBorder(UiTokens.SPACE_2, 0, UiTokens.SPACE_2, 0));
        testRow.add(test, BorderLayout.WEST);
        testRow.add(status, BorderLayout.CENTER);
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

        DsButton cancel = new DsButton("Cancel", DsButton.Kind.OUTLINED).compact();
        cancel.addActionListener(e -> dispose());
        save.addActionListener(e -> {
            ConnectorConfig built = build();
            if (built != null) {
                result = built;
                dispose();
            }
        });
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        footer.setOpaque(false);
        footer.add(cancel);
        footer.add(save);

        JPanel content = new JPanel(new BorderLayout(0, UiTokens.SPACE_2));
        content.setOpaque(false);
        content.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));
        content.add(form, BorderLayout.NORTH);
        content.add(labelled("Tools the agent may use", toolScroll), BorderLayout.CENTER);
        content.add(footer, BorderLayout.SOUTH);
        bodyPanel().add(content, BorderLayout.CENTER);

        float scale = JMeterUIDefaults.INSTANCE.getScale();
        setMinimumSize(new Dimension(420, 420));
        setSize(Math.round(WIDTH * scale), Math.round(HEIGHT * scale));
        setLocationRelativeTo(owner);
    }

    /** The connector to save, or null when the dialog was cancelled. */
    ConnectorConfig result() {
        return result;
    }

    void runTest() {
        ConnectorConfig candidate = build();
        if (candidate == null) {
            return;
        }
        test.setEnabled(false);
        setStatus("Starting " + candidate.name() + "...", false);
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
        toolList.add(Box.createVerticalStrut(UiTokens.SPACE_2));
        toolList.revalidate();
        toolList.repaint();
        setStatus("Server started. " + tools.size() + " tools, " + writes + " can change data and ask before "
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

    void setExtraEnvironment(String lines) {
        extra.setText(lines);
    }

    String statusText() {
        return status.getText();
    }

    ConnectorConfig build() {
        String commandLine = command.getText().strip();
        if (commandLine.isEmpty()) {
            setStatus("Enter the command that starts the server.", true);
            return null;
        }
        Map<String, String> environment = new LinkedHashMap<>();
        variables.forEach((key, input) -> {
            String value = input instanceof JPasswordField secret
                    ? new String(secret.getPassword()) : input.getText();
            if (!value.isBlank()) {
                environment.put(key, value.strip());
            }
        });
        for (String line : extra.getText().split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            int equals = line.indexOf('=');
            String key = equals < 0 ? "" : line.substring(0, equals).strip();
            if (!key.matches("[A-Za-z_][A-Za-z0-9_]*")) {
                setStatus("Environment variables must be NAME=value, one per line.", true);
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
        return new ConnectorConfig(id, label, commandLine, environment, existing == null || existing.enabled(),
                tools, always);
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

    private static String article(ConnectorPreset preset) {
        return preset == ConnectorPreset.CUSTOM ? "a connector" : preset.name();
    }
}
