package org.qainsights.jmeter.ai.service.skills;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * Parses and formats {@code SKILL.md} files using YAML frontmatter delimited by
 * {@code ---} lines. Uses SnakeYAML {@link SafeConstructor} (already relocated
 * in the shaded plugin JAR) to avoid executing arbitrary YAML tags.
 */
public final class SkillFrontmatter {

    /** Allowed skill names: lowercase letters, digits and hyphens, 1-64 chars. */
    public static final Pattern NAME_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9-]{0,63}$");

    private static final int MAX_YAML_BYTES = 16_384;

    private SkillFrontmatter() {
    }

    /** Parsed frontmatter fields (including preserved extra top-level keys) and markdown body. */
    public record Parsed(String name, String description, String body, Map<String, Object> extraFields) {
        public Parsed {
            if (extraFields == null || extraFields.isEmpty()) {
                extraFields = Map.of();
            } else {
                extraFields = Collections.unmodifiableMap(new LinkedHashMap<>(extraFields));
            }
        }

        public Parsed(String name, String description, String body) {
            this(name, description, body, Map.of());
        }
    }

    /** True when {@code name} is a safe, valid skill identifier. */
    public static boolean isValidName(String name) {
        return name != null && NAME_PATTERN.matcher(name).matches();
    }

    /**
     * Parses a {@code SKILL.md} document. Returns empty when frontmatter is
     * missing, empty, malformed, missing required {@code name}/{@code description},
     * or when {@code name} fails {@link #isValidName(String)}.
     */
    public static Optional<Parsed> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String text = raw.startsWith("\uFEFF") ? raw.substring(1) : raw;
        text = text.replace("\r\n", "\n").replace('\r', '\n');
        int firstNewline = text.indexOf('\n');
        if (firstNewline < 0) {
            return Optional.empty();
        }
        String firstLine = stripTrailingHorizontalWhitespace(text.substring(0, firstNewline));
        if (!"---".equals(firstLine)) {
            return Optional.empty();
        }
        int closeIdx = findClosingFence(text, firstNewline);
        if (closeIdx <= firstNewline) {
            return Optional.empty();
        }
        String yamlBlock = text.substring(firstNewline + 1, closeIdx);
        if (yamlBlock.length() > MAX_YAML_BYTES) {
            return Optional.empty();
        }
        int closingEnd = text.indexOf('\n', closeIdx + 1);
        int bodyStart = closingEnd < 0 ? text.length() : closingEnd + 1;
        String body = stripLeadingBlankLines(text.substring(bodyStart));

        Object loaded;
        try {
            LoaderOptions options = new LoaderOptions();
            options.setAllowDuplicateKeys(false);
            options.setMaxAliasesForCollections(10);
            options.setCodePointLimit(MAX_YAML_BYTES);
            loaded = new Yaml(new SafeConstructor(options)).load(yamlBlock);
        } catch (RuntimeException e) {
            return Optional.empty();
        }
        if (!(loaded instanceof Map<?, ?> map)) {
            return Optional.empty();
        }
        String name = stringField(map.get("name"));
        String description = stringField(map.get("description"));
        if (!isValidName(name) || description == null || description.isBlank()) {
            return Optional.empty();
        }
        Map<String, Object> extra = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() instanceof String key && !"name".equals(key) && !"description".equals(key)) {
                extra.put(key, entry.getValue());
            }
        }
        return Optional.of(new Parsed(name, description.trim(), body, extra));
    }

    /** Serializes a skill back into standard {@code SKILL.md} format. */
    public static String format(String name, String description, String body) {
        return format(name, description, body, Map.of());
    }

    /**
     * Serializes a skill into standard {@code SKILL.md} format, preserving any
     * additional top-level frontmatter keys (such as {@code license},
     * {@code compatibility}, {@code allowed-tools}, or {@code metadata}).
     */
    public static String format(String name, String description, String body, Map<String, Object> extraFields) {
        if (!isValidName(name)) {
            throw new IllegalArgumentException("Invalid skill name: " + name);
        }
        String cleanDescription = description == null ? "" : description.trim();
        if (cleanDescription.isEmpty()) {
            throw new IllegalArgumentException("Skill description must not be blank");
        }
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("name", name);
        fields.put("description", cleanDescription);
        if (extraFields != null) {
            for (Map.Entry<String, Object> entry : extraFields.entrySet()) {
                String key = entry.getKey();
                if (key != null && !"name".equals(key) && !"description".equals(key)) {
                    fields.put(key, entry.getValue());
                }
            }
        }

        DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setPrettyFlow(false);
        options.setLineBreak(DumperOptions.LineBreak.UNIX);
        options.setWidth(120);
        String yaml = new Yaml(options).dump(fields).stripTrailing();

        String cleanBody = body == null
                ? ""
                : stripLeadingBlankLines(body.replace("\r\n", "\n").replace('\r', '\n'));
        StringBuilder out = new StringBuilder();
        out.append("---\n").append(yaml).append("\n---\n\n");
        if (!cleanBody.isEmpty()) {
            out.append(cleanBody);
            if (!cleanBody.endsWith("\n")) {
                out.append('\n');
            }
        }
        return out.toString();
    }

    /**
     * Removes leading blank lines (lines containing only spaces or tabs) while
     * preserving indentation on the first non-blank content line.
     */
    public static String stripLeadingBlankLines(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        int start = 0;
        int len = text.length();
        while (start < len) {
            int lineEnd = text.indexOf('\n', start);
            int checkEnd = lineEnd < 0 ? len : lineEnd;
            boolean blank = true;
            for (int i = start; i < checkEnd; i++) {
                char c = text.charAt(i);
                if (c != ' ' && c != '\t') {
                    blank = false;
                    break;
                }
            }
            if (!blank) {
                return text.substring(start);
            }
            if (lineEnd < 0) {
                return "";
            }
            start = lineEnd + 1;
        }
        return "";
    }

    private static int findClosingFence(String text, int startNewline) {
        int idx = startNewline;
        while (idx >= 0 && idx < text.length()) {
            int lineStart = idx + 1;
            int lineEnd = text.indexOf('\n', lineStart);
            String line = stripTrailingHorizontalWhitespace(
                    lineEnd < 0 ? text.substring(lineStart) : text.substring(lineStart, lineEnd));
            if (line.equals("---") || line.equals("...")) {
                return idx;
            }
            idx = lineEnd;
        }
        return -1;
    }

    private static String stripTrailingHorizontalWhitespace(String line) {
        int end = line.length();
        while (end > 0 && (line.charAt(end - 1) == ' ' || line.charAt(end - 1) == '\t')) {
            end--;
        }
        return end == line.length() ? line : line.substring(0, end);
    }

    private static String stringField(Object value) {
        if (value instanceof String s) {
            return s.trim();
        }
        return null;
    }
}
