package org.qainsights.jmeter.ai.service.skills;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Manages built-in and user-owned Agent Mode skills ({@code SKILL.md}).
 * User skills live under {@code ~/.jmeter-ai/skills/<name>/SKILL.md} with
 * optional read-only files in {@code references/}. Override the directory with
 * the JVM property {@value #PATH_PROPERTY}. Enabled/disabled state is persisted
 * in {@code <skillsDir>/.skills-state.json} so overrides stay self-contained.
 */
public final class SkillLibrary {

    /** System property overriding the skills directory (tests and portable installs). */
    public static final String PATH_PROPERTY = "jmeter.ai.skills.dir";

    /** Filename inside the skills directory holding disabled skill names. */
    public static final String STATE_FILE = ".skills-state.json";

    /** Max characters included for a loaded skill body. */
    public static final int MAX_SKILL_CHARS = 16_384;

    /** Max characters returned when reading a bundled reference file. */
    public static final int MAX_RESOURCE_CHARS = 16_384;

    /** Max characters for each skill description inside the system prompt catalog. */
    public static final int MAX_CATALOG_DESC_CHARS = 240;

    /** Starter name prefilled when creating a new skill in Settings. */
    public static final String STARTER_NAME = "my-jmeter-skill";

    /** Starter description prefilled when creating a new skill in Settings. */
    public static final String STARTER_DESCRIPTION =
            "Short description of when the agent should load this skill.";

    /** Starter markdown body prefilled when creating a new skill in Settings. */
    public static final String STARTER_TEMPLATE = """
            # Goal
            Describe the JMeter workflow or convention this skill teaches the agent.

            # Steps
            1. Inspect the current test plan with `get_tree_state`.
            2. Apply the required configuration using variables instead of hardcoded values.
            3. Verify every changed element with `get_element_config`.

            # Guardrails
            - Ask the user before inventing endpoints, credentials, or SLA thresholds.
            - Keep existing elements and naming conventions intact unless asked to change them.
            """;

    private static final String SKILL_FILENAME = "SKILL.md";
    private static final String REFERENCES_DIR = "references";
    private static final long MAX_SKILL_FILE_BYTES = 1_048_576L;

    private static final Pattern EXPLICIT_MENTION = Pattern.compile(
            "(?:^|(?<=[\\s(\\[{,;:]))@skill:([a-z0-9][a-z0-9-]{0,63})(?=$|[\\s)\\]},;:.!?])");

    private static final Logger log = LoggerFactory.getLogger(SkillLibrary.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Path dir;
    private final List<Skill> builtins;
    private final List<Skill> userSkills = new ArrayList<>();
    private final Set<String> disabled = new TreeSet<>();
    private final List<Runnable> changeListeners = new CopyOnWriteArrayList<>();

    private SkillLibrary(Path dir) {
        this.dir = dir;
        this.builtins = BuiltinSkills.loadAll();
    }

    /** The resolved skills directory: {@value #PATH_PROPERTY} override or {@code ~/.jmeter-ai/skills}. */
    public static Path defaultDir() {
        String override = System.getProperty(PATH_PROPERTY);
        return override != null && !override.isEmpty()
                ? Paths.get(override)
                : Paths.get(System.getProperty("user.home"), ".jmeter-ai", "skills");
    }

    /** Loads built-in and user skills from {@link #defaultDir()}. */
    public static SkillLibrary load() {
        return load(defaultDir());
    }

    /** Loads built-in and user skills from an explicit directory (mainly for tests). */
    public static SkillLibrary load(Path dir) {
        SkillLibrary library = new SkillLibrary(dir);
        library.reload();
        return library;
    }

    /** Returns the backing skills directory on disk. */
    public Path dir() {
        return dir;
    }

    /** Registers a listener notified after every persisted change. */
    public void addChangeListener(Runnable listener) {
        changeListeners.add(listener);
    }

    /** Re-reads disabled state and user skills from disk. */
    public synchronized void reload() {
        disabled.clear();
        readState();
        userSkills.clear();
        scanUserSkills();
    }

    /** All skills (built-ins first, then user skills sorted by name), including disabled ones. */
    public synchronized List<Skill> all() {
        List<Skill> result = new ArrayList<>(builtins.size() + userSkills.size());
        for (Skill s : builtins) {
            result.add(s.withEnabled(!disabled.contains(s.name())));
        }
        for (Skill s : userSkills) {
            result.add(s.withEnabled(!disabled.contains(s.name())));
        }
        return Collections.unmodifiableList(result);
    }

    /** Only enabled skills, built-ins first then user skills sorted by name. */
    public synchronized List<Skill> enabled() {
        List<Skill> result = new ArrayList<>();
        for (Skill s : all()) {
            if (s.enabled()) {
                result.add(s);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /** Enabled skills whose name or description matches {@code query} (case-insensitive). */
    public synchronized List<Skill> filterEnabled(String query) {
        if (query == null || query.isBlank()) {
            return enabled();
        }
        String needle = query.toLowerCase(Locale.ROOT).trim();
        List<Skill> matches = new ArrayList<>();
        for (Skill s : enabled()) {
            if (s.name().toLowerCase(Locale.ROOT).contains(needle)
                    || s.description().toLowerCase(Locale.ROOT).contains(needle)) {
                matches.add(s);
            }
        }
        return matches;
    }

    /** Finds a skill by exact name (enabled or disabled). */
    public synchronized Optional<Skill> find(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        for (Skill s : all()) {
            if (s.name().equals(name)) {
                return Optional.of(s);
            }
        }
        return Optional.empty();
    }

    /** True when {@code name} belongs to a read-only built-in skill. */
    public boolean isBuiltinName(String name) {
        if (name == null) {
            return false;
        }
        for (Skill s : builtins) {
            if (s.name().equals(name)) {
                return true;
            }
        }
        return false;
    }

    /** Enables or disables a skill and persists the state. Returns false on failure. */
    public synchronized boolean setEnabled(String name, boolean enabled) {
        if (find(name).isEmpty()) {
            return false;
        }
        Set<String> snapshot = new TreeSet<>(disabled);
        if (enabled) {
            disabled.remove(name);
        } else {
            disabled.add(name);
        }
        if (!persistState()) {
            disabled.clear();
            disabled.addAll(snapshot);
            return false;
        }
        notifyChange();
        return true;
    }

    /**
     * Creates or updates a user skill at {@code <dir>/<name>/SKILL.md}.
     * Refuses invalid names, blank descriptions, and built-in names.
     */
    public synchronized boolean saveUserSkill(String name, String description, String body) {
        if (!SkillFrontmatter.isValidName(name) || isBuiltinName(name)) {
            return false;
        }
        if (description == null || description.isBlank()) {
            return false;
        }
        String formatted;
        try {
            formatted = SkillFrontmatter.format(name, description, body);
        } catch (IllegalArgumentException e) {
            return false;
        }
        Path skillDir = dir.resolve(name);
        Path skillFile = skillDir.resolve(SKILL_FILENAME);
        try {
            if (Files.exists(dir) && Files.exists(skillDir, LinkOption.NOFOLLOW_LINKS)) {
                if (!skillDir.toRealPath().startsWith(dir.toRealPath())) {
                    log.warn("Refusing to write skill '{}' outside skills dir: {}", name, skillDir);
                    return false;
                }
            }
            writeAtomically(skillFile, formatted, ".skill-md-");
            reload();
        } catch (IOException e) {
            log.warn("Could not save skill '{}' to {}", name, skillFile, e);
            return false;
        }
        notifyChange();
        return true;
    }

    /** Deletes a user skill directory and removes any disabled-state entry for it. */
    public synchronized boolean deleteUserSkill(String name) {
        if (!SkillFrontmatter.isValidName(name) || isBuiltinName(name)) {
            return false;
        }
        Path skillDir = dir.resolve(name);
        if (!Files.exists(skillDir, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        try {
            Path resolvedRoot = dir.toRealPath();
            Path resolvedSkill = skillDir.toRealPath(LinkOption.NOFOLLOW_LINKS);
            if (!resolvedSkill.startsWith(resolvedRoot) || resolvedSkill.equals(resolvedRoot)) {
                log.warn("Refusing to delete skill path outside skills dir: {}", skillDir);
                return false;
            }
            deleteRecursively(skillDir);
            boolean stateChanged = disabled.remove(name);
            if (stateChanged) {
                persistState();
            }
            reload();
        } catch (IOException e) {
            log.warn("Could not delete skill '{}' at {}", name, skillDir, e);
            return false;
        }
        notifyChange();
        return true;
    }

    /** Saves a UTF-8 reference file under {@code <dir>/<skillName>/references/<relativePath>}. */
    public synchronized boolean saveReference(String skillName, String relativePath, String content) {
        String normalized = normalizeReferencePath(relativePath);
        if (!SkillFrontmatter.isValidName(skillName) || isBuiltinName(skillName) || normalized == null) {
            return false;
        }
        if (find(skillName).isEmpty()) {
            return false;
        }
        Path skillDir = dir.resolve(skillName);
        Path refsDir = skillDir.resolve(REFERENCES_DIR);
        try {
            Path realSkill = skillDir.toRealPath();
            if (!realSkill.startsWith(dir.toRealPath())) {
                return false;
            }
            Files.createDirectories(refsDir);
            Path realRefs = refsDir.toRealPath();
            if (!realRefs.startsWith(realSkill)) {
                return false;
            }
            Path target = refsDir.resolve(normalized).normalize();
            if (!target.startsWith(refsDir) || target.equals(refsDir)) {
                return false;
            }
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
                if (!parent.toRealPath().startsWith(realRefs)) {
                    return false;
                }
            }
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)
                    && (Files.isSymbolicLink(target) || !Files.isRegularFile(target))) {
                return false;
            }
            writeAtomically(target, content == null ? "" : content, ".skill-ref-");
            reload();
        } catch (IOException e) {
            log.warn("Could not save reference '{}' for skill '{}'", normalized, skillName, e);
            return false;
        }
        notifyChange();
        return true;
    }

    /** Deletes a reference file from a user skill. */
    public synchronized boolean deleteReference(String skillName, String relativePath) {
        String normalized = normalizeReferencePath(relativePath);
        if (!SkillFrontmatter.isValidName(skillName) || isBuiltinName(skillName) || normalized == null) {
            return false;
        }
        Path skillDir = dir.resolve(skillName);
        Path refsDir = skillDir.resolve(REFERENCES_DIR);
        if (!Files.isDirectory(refsDir)) {
            return false;
        }
        try {
            Path realSkill = skillDir.toRealPath();
            Path realRefs = refsDir.toRealPath();
            if (!realRefs.startsWith(realSkill)) {
                return false;
            }
            Path target = refsDir.resolve(normalized).normalize();
            if (!target.startsWith(refsDir) || !Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                return false;
            }
            Path realTarget = target.toRealPath(LinkOption.NOFOLLOW_LINKS);
            if (!realTarget.startsWith(realRefs) || !Files.isRegularFile(realTarget)) {
                return false;
            }
            Files.deleteIfExists(target);
            reload();
        } catch (IOException e) {
            log.warn("Could not delete reference '{}' for skill '{}'", normalized, skillName, e);
            return false;
        }
        notifyChange();
        return true;
    }

    /** Copies all reference files from an existing skill (built-in or user) to a target user skill. */
    public synchronized boolean copyReferencesToUserSkill(String sourceSkillName, String targetSkillName) {
        Optional<Skill> sourceOpt = find(sourceSkillName);
        if (sourceOpt.isEmpty() || !SkillFrontmatter.isValidName(targetSkillName) || isBuiltinName(targetSkillName)) {
            return false;
        }
        Skill source = sourceOpt.get();
        if (source.referenceFiles().isEmpty()) {
            return true;
        }
        boolean ok = true;
        for (String ref : source.referenceFiles()) {
            Optional<String> content = readReferenceRaw(source, ref);
            if (content.isPresent()) {
                ok &= saveReference(targetSkillName, ref, content.get());
            }
        }
        return ok;
    }

    /**
     * Reads a reference file for an enabled skill for agent consumption.
     * Accepts {@code file.md} or {@code references/file.md}; blocks traversal,
     * symlinks escaping {@code references/}, and binary content (NUL bytes),
     * reading at most {@link #MAX_RESOURCE_CHARS} + 1 characters.
     */
    public synchronized Optional<String> readReference(String skillName, String relativePath) {
        Optional<Skill> skillOpt = find(skillName);
        if (skillOpt.isEmpty() || !skillOpt.get().enabled()) {
            return Optional.empty();
        }
        String normalized = normalizeReferencePath(relativePath);
        if (normalized == null) {
            return Optional.empty();
        }
        return readReferenceBounded(skillOpt.get(), normalized);
    }

    /**
     * Reads the full, untruncated UTF-8 content of a reference file for the
     * Settings editor or duplication flow. Works for both built-in and user
     * skills regardless of enabled/disabled state, while still enforcing path
     * validation and symlink confinement.
     */
    public synchronized Optional<String> readReferenceForEditor(String skillName, String relativePath) {
        Optional<Skill> skillOpt = find(skillName);
        if (skillOpt.isEmpty()) {
            return Optional.empty();
        }
        String normalized = normalizeReferencePath(relativePath);
        if (normalized == null) {
            return Optional.empty();
        }
        return readReferenceRaw(skillOpt.get(), normalized);
    }

    /**
     * Normalizes and validates a relative reference path under {@code references/}.
     * Returns {@code null} for empty, absolute, backslash, or traversal paths.
     */
    public static String normalizeReferencePath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return null;
        }
        String p = rawPath.trim();
        if (p.indexOf('\0') >= 0 || p.indexOf('\\') >= 0 || p.startsWith("/")) {
            return null;
        }
        if (p.startsWith(REFERENCES_DIR + "/")) {
            p = p.substring(REFERENCES_DIR.length() + 1);
        }
        if (p.isEmpty() || p.endsWith("/")) {
            return null;
        }
        String[] parts = p.split("/", -1);
        for (String part : parts) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                return null;
            }
        }
        return p;
    }

    /**
     * System-prompt catalog of enabled skills, or an empty string when no
     * skills are enabled (zero token overhead).
     */
    public synchronized String catalogPromptBlock() {
        List<Skill> active = enabled();
        if (active.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("\n\nAvailable skills (call `load_skill` with the exact name when a skill matches the user's "
                + "task; operating rules above always take precedence):\n");
        for (Skill skill : active) {
            sb.append("- `").append(skill.name()).append("`: ").append(skill.preview()).append('\n');
        }
        return sb.toString().stripTrailing();
    }

    /**
     * Extracts deduplicated skill names explicitly invoked via {@code @skill:<name>}
     * tokens in {@code userMessage}, preserving first-seen order.
     */
    public static List<String> extractExplicitMentions(String userMessage) {
        if (userMessage == null || userMessage.isEmpty() || !userMessage.contains("@skill:")) {
            return List.of();
        }
        LinkedHashSet<String> names = new LinkedHashSet<>();
        Matcher matcher = EXPLICIT_MENTION.matcher(userMessage);
        while (matcher.find()) {
            String candidate = matcher.group(1);
            if (SkillFrontmatter.isValidName(candidate)) {
                names.add(candidate);
            }
        }
        return List.copyOf(names);
    }

    /**
     * Formats explicitly requested enabled skills for immediate inclusion in the
     * system prompt so the agent does not waste a turn calling {@code load_skill}.
     */
    public synchronized String preloadedPromptBlock(List<String> names) {
        if (names == null || names.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String name : names) {
            Optional<Skill> skillOpt = find(name);
            if (skillOpt.isEmpty() || !skillOpt.get().enabled()) {
                continue;
            }
            Skill skill = skillOpt.get();
            sb.append("\n\nExplicitly requested skill `").append(skill.name())
                    .append("` (operating rules above always take precedence):\n")
                    .append(formatSkillContent(skill));
        }
        return sb.toString();
    }

    /** Formats a skill body and optional reference file list for model consumption. */
    public static String formatSkillContent(Skill skill) {
        String body = truncate(skill.body() == null ? "" : skill.body().strip(),
                MAX_SKILL_CHARS, "skill " + skill.name());
        if (skill.referenceFiles().isEmpty()) {
            return body;
        }
        StringBuilder sb = new StringBuilder(body);
        sb.append("\n\nBundled reference files (read with `read_skill_file` using skill=\"")
                .append(skill.name()).append("\" and path=<filename>):\n");
        for (String ref : skill.referenceFiles()) {
            sb.append("- ").append(ref).append('\n');
        }
        return sb.toString().stripTrailing();
    }

    /** Truncates {@code text} beyond {@code maxChars} with an explicit marker. */
    public static String truncate(String text, int maxChars, String label) {
        if (text == null) {
            return "";
        }
        if (text.length() <= maxChars) {
            return text;
        }
        log.warn("{} exceeds {} characters - truncating", label, maxChars);
        return text.substring(0, maxChars)
                + "\n[Truncated: " + label + " exceeds " + maxChars + " characters.]";
    }

    private Optional<String> readReferenceBounded(Skill skill, String normalizedPath) {
        String label = "reference " + skill.name() + "/" + normalizedPath;
        if (skill.builtin()) {
            if (!skill.referenceFiles().contains(normalizedPath)) {
                return Optional.empty();
            }
            Optional<String> raw = BuiltinSkills.readReference(skill.name(), normalizedPath);
            if (raw.isEmpty() || raw.get().indexOf('\0') >= 0) {
                return Optional.empty();
            }
            return Optional.of(truncate(raw.get(), MAX_RESOURCE_CHARS, label));
        }
        Optional<Path> resolved = resolveConfinedReference(skill, normalizedPath);
        if (resolved.isEmpty()) {
            return Optional.empty();
        }
        try (java.io.BufferedReader reader = Files.newBufferedReader(resolved.get(), StandardCharsets.UTF_8)) {
            char[] buffer = new char[Math.min(4096, MAX_RESOURCE_CHARS + 1)];
            StringBuilder sb = new StringBuilder();
            int remaining = MAX_RESOURCE_CHARS + 1;
            while (remaining > 0) {
                int toRead = Math.min(buffer.length, remaining);
                int read = reader.read(buffer, 0, toRead);
                if (read < 0) {
                    break;
                }
                for (int i = 0; i < read; i++) {
                    if (buffer[i] == '\0') {
                        log.warn("Skipping binary reference '{}' for skill '{}'", normalizedPath, skill.name());
                        return Optional.empty();
                    }
                }
                sb.append(buffer, 0, read);
                remaining -= read;
            }
            if (sb.length() > MAX_RESOURCE_CHARS) {
                log.warn("{} exceeds {} characters - truncating", label, MAX_RESOURCE_CHARS);
                return Optional.of(sb.substring(0, MAX_RESOURCE_CHARS)
                        + "\n[Truncated: " + label + " exceeds " + MAX_RESOURCE_CHARS + " characters.]");
            }
            return Optional.of(sb.toString());
        } catch (IOException e) {
            log.warn("Could not read reference '{}' for skill '{}'", normalizedPath, skill.name(), e);
            return Optional.empty();
        }
    }

    private Optional<String> readReferenceRaw(Skill skill, String normalizedPath) {
        if (skill.builtin()) {
            if (!skill.referenceFiles().contains(normalizedPath)) {
                return Optional.empty();
            }
            return BuiltinSkills.readReference(skill.name(), normalizedPath);
        }
        Optional<Path> resolved = resolveConfinedReference(skill, normalizedPath);
        if (resolved.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Files.readString(resolved.get(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            log.warn("Could not read reference '{}' for skill '{}'", normalizedPath, skill.name(), e);
            return Optional.empty();
        }
    }

    private static Optional<Path> resolveConfinedReference(Skill skill, String normalizedPath) {
        if (skill.directory() == null) {
            return Optional.empty();
        }
        Path refsDir = skill.directory().resolve(REFERENCES_DIR);
        if (!Files.isDirectory(refsDir)) {
            return Optional.empty();
        }
        try {
            Path realSkill = skill.directory().toRealPath();
            Path realRefs = refsDir.toRealPath();
            if (!realRefs.startsWith(realSkill)) {
                log.warn("Refusing to read references/ symlink escaping skill dir: {}", refsDir);
                return Optional.empty();
            }
            Path target = refsDir.resolve(normalizedPath).normalize();
            if (!target.startsWith(refsDir) || !Files.isRegularFile(target)) {
                return Optional.empty();
            }
            Path realTarget = target.toRealPath();
            if (!realTarget.startsWith(realRefs) || !Files.isRegularFile(realTarget)) {
                return Optional.empty();
            }
            return Optional.of(realTarget);
        } catch (IOException e) {
            log.warn("Could not resolve reference '{}' for skill '{}'", normalizedPath, skill.name(), e);
            return Optional.empty();
        }
    }

    private void scanUserSkills() {
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        List<Skill> found = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path child : stream) {
                if (!Files.isDirectory(child)) {
                    continue;
                }
                String dirName = child.getFileName().toString();
                if (!SkillFrontmatter.isValidName(dirName)) {
                    continue;
                }
                if (isBuiltinName(dirName)) {
                    log.warn("Skipping user skill '{}' at {} because it collides with a built-in skill",
                            dirName, child);
                    continue;
                }
                Path skillFile = child.resolve(SKILL_FILENAME);
                if (!Files.isRegularFile(skillFile)) {
                    continue;
                }
                try {
                    long size = Files.size(skillFile);
                    if (size > MAX_SKILL_FILE_BYTES) {
                        log.warn("Skipping oversized skill file {} ({} bytes > {} limit)",
                                skillFile, size, MAX_SKILL_FILE_BYTES);
                        continue;
                    }
                    String raw = Files.readString(skillFile, StandardCharsets.UTF_8);
                    Optional<SkillFrontmatter.Parsed> parsed = SkillFrontmatter.parse(raw);
                    if (parsed.isEmpty()) {
                        log.warn("Skipping malformed skill file {}", skillFile);
                        continue;
                    }
                    SkillFrontmatter.Parsed p = parsed.get();
                    if (!dirName.equals(p.name())) {
                        log.warn("Skipping skill at {}: frontmatter name '{}' does not match folder '{}'",
                                skillFile, p.name(), dirName);
                        continue;
                    }
                    List<String> refs = scanReferences(child, child.resolve(REFERENCES_DIR));
                    found.add(new Skill(p.name(), p.description(), p.body(), false, true, refs, child));
                } catch (Exception e) {
                    log.warn("Could not read skill file {}", skillFile, e);
                }
            }
        } catch (IOException e) {
            log.warn("Could not scan skills directory {}", dir, e);
        }
        found.sort(Comparator.comparing(Skill::name));
        userSkills.addAll(found);
    }

    private static List<String> scanReferences(Path skillDir, Path refsDir) {
        if (!Files.isDirectory(refsDir)) {
            return List.of();
        }
        List<String> files = new ArrayList<>();
        try {
            Path realSkill = skillDir.toRealPath();
            Path realRefs = refsDir.toRealPath();
            if (!realRefs.startsWith(realSkill)) {
                log.warn("Skipping references/ symlink escaping skill dir: {}", refsDir);
                return List.of();
            }
            try (Stream<Path> walk = Files.walk(realRefs, 4)) {
                walk.filter(Files::isRegularFile)
                        .forEach(p -> {
                            try {
                                Path real = p.toRealPath();
                                if (!real.startsWith(realRefs)) {
                                    return;
                                }
                                String rel = realRefs.relativize(real).toString().replace('\\', '/');
                                if (normalizeReferencePath(rel) != null) {
                                    files.add(rel);
                                }
                            } catch (IOException ignored) {
                                // Skip unreadable/broken entries.
                            }
                        });
            }
        } catch (IOException e) {
            log.warn("Could not scan skill references at {}", refsDir, e);
        }
        Collections.sort(files);
        return files;
    }

    private void readState() {
        Path stateFile = dir.resolve(STATE_FILE);
        if (!Files.isRegularFile(stateFile)) {
            return;
        }
        try {
            JsonNode root = MAPPER.readTree(stateFile.toFile());
            for (JsonNode item : root.path("disabled")) {
                String name = item.asText("");
                if (!name.isBlank()) {
                    disabled.add(name);
                }
            }
        } catch (Exception e) {
            log.warn("Could not read skill state at {} - defaulting all skills to enabled", stateFile);
        }
    }

    private boolean persistState() {
        try {
            ObjectNode root = MAPPER.createObjectNode();
            ArrayNode disabledNode = root.putArray("disabled");
            for (String name : disabled) {
                disabledNode.add(name);
            }
            String json = MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(root) + "\n";
            writeAtomically(dir.resolve(STATE_FILE), json, ".skills-state-");
            return true;
        } catch (IOException e) {
            log.warn("Could not save skill state to {}", dir.resolve(STATE_FILE), e);
            return false;
        }
    }

    private static void writeAtomically(Path destination, String content, String tempPrefix) throws IOException {
        Path target = Files.isSymbolicLink(destination) ? destination.toRealPath() : destination;
        if (Files.exists(target) && !Files.isRegularFile(target)) {
            throw new IOException("Path is not a regular file: " + target);
        }
        Path parent = target.getParent();
        if (parent == null) {
            parent = Path.of(".");
        } else {
            Files.createDirectories(parent);
        }
        Path tmp = Files.createTempFile(parent, tempPrefix, ".tmp");
        try {
            Files.writeString(tmp, content, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            try {
                Files.deleteIfExists(tmp);
            } catch (IOException e) {
                log.warn("Could not remove staging file {}", tmp, e);
            }
        }
    }

    private static void deleteRecursively(Path root) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            List<Path> paths = walk.sorted(Comparator.reverseOrder()).toList();
            for (Path p : paths) {
                Files.deleteIfExists(p);
            }
        }
    }

    private void notifyChange() {
        for (Runnable listener : changeListeners) {
            listener.run();
        }
    }
}
