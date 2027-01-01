package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Window;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.UIManager;
import org.qainsights.jmeter.ai.correlation.CorrelationConfig;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.utils.AiConfig;

/**
 * Editor for the lists Correlation Studio matches on: known token names, values to ignore and
 * custom {@code name::regex} patterns. Custom regexes are compiled before they are saved, so a
 * broken pattern never reaches the engine.
 */
final class CorrelationListsDialog extends DsDialog {

    private final Path propertiesPath;
    private final JTextArea tokens;
    private final JTextArea excluded;
    private final JTextArea customs;

    CorrelationListsDialog(Window owner, Path propertiesPath) {
        super(owner, "Token and pattern lists",
                "Correlation Studio reads these on the next run.", null, true, true);
        this.propertiesPath = propertiesPath;
        tokens = area(5, readRaw(CorrelationConfig.KNOWN_TOKENS_KEY, CorrelationConfig.DEFAULT_KNOWN_TOKENS));
        excluded = area(4, readRaw(CorrelationConfig.EXCLUDE_VALUES_KEY, CorrelationConfig.DEFAULT_EXCLUDE_VALUES));
        customs = area(6, loadCustoms());
        customs.setFont(UiTokens.mono(UIManager.getFont("Label.font")));

        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setOpaque(false);
        content.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_4, UiTokens.SPACE_4, UiTokens.SPACE_3, UiTokens.SPACE_4));
        content.add(section("Known tokens",
                "Parameter and JSON key names that always count as dynamic. Comma separated.", tokens));
        content.add(Box.createVerticalStrut(UiTokens.SPACE_3));
        content.add(section("Values to ignore",
                "Never treated as dynamic. Comma separated.", excluded));
        content.add(Box.createVerticalStrut(UiTokens.SPACE_3));
        content.add(section("Custom patterns",
                "One per line, as name::regex, for example orderRef::ORD-[0-9]+.", customs));

        DsButton reset = new DsButton("Reset to defaults", DsButton.Kind.GHOST).compact();
        reset.addActionListener(event -> {
            tokens.setText(CorrelationConfig.DEFAULT_KNOWN_TOKENS);
            excluded.setText(CorrelationConfig.DEFAULT_EXCLUDE_VALUES);
            customs.setText("");
        });
        DsButton cancel = new DsButton("Cancel", DsButton.Kind.OUTLINED).compact();
        cancel.addActionListener(event -> dispose());
        DsButton save = new DsButton("Save", DsButton.Kind.PRIMARY).compact();
        save.addActionListener(event -> saveAndClose());

        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        footer.setAlignmentX(Component.LEFT_ALIGNMENT);
        footer.add(reset, BorderLayout.WEST);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, UiTokens.SPACE_2, 0));
        right.setOpaque(false);
        right.add(cancel);
        right.add(save);
        footer.add(right, BorderLayout.EAST);
        content.add(Box.createVerticalStrut(UiTokens.SPACE_3));
        content.add(footer);

        bodyPanel().add(content, BorderLayout.CENTER);
        getRootPane().setDefaultButton(save);
        pack();
        setSize(Math.max(getWidth(), 520), getHeight());
        setMinimumSize(getSize());
        setLocationRelativeTo(owner);
    }

    private static JTextArea area(int rows, String text) {
        JTextArea area = new JTextArea(text, rows, 40);
        area.setFont(UiTokens.body(area.getFont()));
        area.setForeground(ThemeColors.foreground());
        area.setCaretColor(ThemeColors.foreground());
        area.setBackground(ThemeColors.elevatedSurface());
        area.setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2, UiTokens.SPACE_2));
        return area;
    }

    private static JComponent section(String title, String hint, JTextArea area) {
        area.getAccessibleContext().setAccessibleName(title);
        JPanel panel = new JPanel(new BorderLayout(0, UiTokens.SPACE_1));
        panel.setOpaque(false);
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel heading = new JLabel(title);
        heading.setFont(UiTokens.button(heading.getFont()));
        heading.setForeground(ThemeColors.foreground());
        JLabel caption = new JLabel(hint);
        caption.setFont(UiTokens.caption(caption.getFont()));
        caption.setForeground(ThemeColors.secondaryText());
        JPanel words = new JPanel(new BorderLayout(0, 2));
        words.setOpaque(false);
        words.add(heading, BorderLayout.NORTH);
        words.add(caption, BorderLayout.CENTER);
        panel.add(words, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(area);
        scroll.setBorder(BorderFactory.createLineBorder(ThemeColors.separator(), 1, true));
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    private static String readRaw(String key, String defaultValue) {
        String value = AiConfig.getProperty(key, null);
        return value == null ? defaultValue : value;
    }

    /** The configured custom patterns as {@code name::regex} lines. */
    static String loadCustoms() {
        StringBuilder lines = new StringBuilder();
        for (int i = 1; i <= CorrelationConfig.MAX_CUSTOM_PATTERNS; i++) {
            String raw = AiConfig.getProperty(CorrelationConfig.CUSTOM_PATTERN_PREFIX + i, null);
            if (raw == null || raw.isBlank()) {
                continue;
            }
            if (lines.length() > 0) {
                lines.append('\n');
            }
            lines.append(raw.trim());
        }
        return lines.toString();
    }

    /** Commas and line breaks both separate entries; order is kept, duplicates collapse. */
    static String normalizeList(String text) {
        LinkedHashSet<String> items = new LinkedHashSet<>();
        for (String entry : text.split("[,\\r\\n]+")) {
            String trimmed = entry.trim();
            if (!trimmed.isEmpty()) {
                items.add(trimmed);
            }
        }
        return String.join(",", items);
    }

    record CustomLine(String name, String regex) {
    }

    /** Parses {@code name::regex} lines. Returns an error message, or null when every line is valid. */
    static String validateCustoms(String text, List<CustomLine> out) {
        out.clear();
        int lineNumber = 0;
        Set<String> names = new HashSet<>();
        for (String raw : text.split("\\r?\\n")) {
            lineNumber++;
            String line = raw.trim();
            if (line.isEmpty()) {
                continue;
            }
            String[] parts = line.split("::", 2);
            if (parts.length != 2 || parts[0].trim().isEmpty() || parts[1].trim().isEmpty()) {
                return "Line " + lineNumber + ": write custom patterns as name::regex, "
                        + "for example orderRef::ORD-[0-9]+.";
            }
            String name = parts[0].trim();
            if (!names.add(name.toLowerCase(Locale.ROOT))) {
                return "Line " + lineNumber + ": \"" + name + "\" is already used. Each pattern needs its own name.";
            }
            try {
                Pattern.compile(parts[1].trim());
            } catch (PatternSyntaxException ex) {
                return "Line " + lineNumber + ": the regex does not compile: " + ex.getDescription();
            }
            out.add(new CustomLine(name, parts[1].trim()));
        }
        if (out.size() > CorrelationConfig.MAX_CUSTOM_PATTERNS) {
            return "At most " + CorrelationConfig.MAX_CUSTOM_PATTERNS + " custom patterns are kept.";
        }
        return null;
    }

    private void saveAndClose() {
        List<CustomLine> patterns = new ArrayList<>();
        String error = validateCustoms(customs.getText(), patterns);
        if (error != null) {
            DsToast.error(this, error);
            return;
        }
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        values.put(CorrelationConfig.KNOWN_TOKENS_KEY, normalizeList(tokens.getText()));
        values.put(CorrelationConfig.EXCLUDE_VALUES_KEY, normalizeList(excluded.getText()));
        for (int i = 0; i < patterns.size(); i++) {
            CustomLine line = patterns.get(i);
            values.put(CorrelationConfig.CUSTOM_PATTERN_PREFIX + (i + 1), line.name() + "::" + line.regex());
        }
        // Blank out previously used slots beyond the new list, so removed patterns disappear.
        for (int i = patterns.size() + 1; i <= CorrelationConfig.MAX_CUSTOM_PATTERNS; i++) {
            if (AiConfig.getProperty(CorrelationConfig.CUSTOM_PATTERN_PREFIX + i, null) != null) {
                values.put(CorrelationConfig.CUSTOM_PATTERN_PREFIX + i, "");
            }
        }
        if (SettingsControls.save(this, propertiesPath, values)) {
            dispose();
        }
    }
}
