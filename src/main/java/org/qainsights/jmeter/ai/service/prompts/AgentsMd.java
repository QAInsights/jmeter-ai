package org.qainsights.jmeter.ai.service.prompts;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The user's global AGENTS.md: free-form instructions appended to the agent
 * system prompt on every run. The markdown file on disk is the source of
 * truth, editable in any text editor or in the settings dialog. Defaults to
 * {@code ~/.jmeter-ai/AGENTS.md} (OS agnostic via {@code user.home}), with a
 * system-property override for tests and portable installs, following the
 * one-file-per-owner pattern set by {@link PromptLibrary}.
 */
public final class AgentsMd {

    /**
     * System property overriding the file location (used by tests and
     * portable installs): {@code jmeter.ai.agents.file}.
     */
    public static final String PATH_PROPERTY = "jmeter.ai.agents.file";

    /** Prompt budget for the instructions; longer files are truncated in the prompt only. */
    public static final int MAX_CHARS = 16_384;

    /**
     * Starter shown in the editor when the file is empty: example conventions
     * plus reference sites. Persisted only if the user saves it; never loaded
     * into the prompt on its own.
     */
    public static final String STARTER_TEMPLATE = """
            # My JMeter conventions
            - Name thread groups "<scenario>-<users>u" and samplers "<METHOD> <path>".
            - Keep hosts, ports and credentials in variables or properties, never hardcoded.
            - Add a response assertion (status plus one body check) to every sampler.
            - Default think time: 300 ms between requests unless I say otherwise.

            # References
            Point me to these when I ask how to do something in JMeter:
            - JMeter docs: https://docs.jmeter.ai
            - JMeter plugins: https://plugins.jmeter.ai
            - Performance testing: https://p95.qainsights.com
            - JMeter performance: https://perf.jmeter.ai
            - Tutorials: https://qainsights.com
            - Video tutorials: https://youtube.com/qainsights
            """;

    private static final Logger log = LoggerFactory.getLogger(AgentsMd.class);

    private AgentsMd() {
    }

    /** The resolved AGENTS.md location: the override property, or {@code ~/.jmeter-ai/AGENTS.md}. */
    public static Path path() {
        String override = System.getProperty(PATH_PROPERTY);
        return override != null && !override.isEmpty()
                ? Paths.get(override)
                : Paths.get(System.getProperty("user.home"), ".jmeter-ai", "AGENTS.md");
    }

    /** The file content, or an empty string when missing, blank or unreadable. */
    public static String load() {
        Path path = path();
        if (!Files.isRegularFile(path)) {
            return "";
        }
        try {
            return Files.readString(path);
        } catch (Exception e) {
            log.warn("Could not read AGENTS.md at {} - continuing without custom instructions", path);
            return "";
        }
    }

    /**
     * Writes the instructions back to disk (temp file + atomic move where
     * supported). Blank content removes the file. Returns false when the
     * write fails, leaving any previous file untouched.
     */
    public static boolean save(String content) {
        Path path = path();
        try {
            if (content == null || content.isBlank()) {
                Files.deleteIfExists(path);
                return true;
            }
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }
            Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(tmp, content);
            moveReplacing(tmp, path);
            return true;
        } catch (IOException e) {
            log.warn("Could not save AGENTS.md to {}", path, e);
            return false;
        }
    }

    /**
     * The system-prompt block for the current instructions, or an empty
     * string when there are none. Operating rules keep precedence over the
     * user's preferences; content beyond {@link #MAX_CHARS} is truncated.
     */
    public static String promptBlock() {
        String content = load().strip();
        if (content.isEmpty()) {
            return "";
        }
        if (content.length() > MAX_CHARS) {
            log.warn("AGENTS.md at {} exceeds {} characters - truncating for the prompt", path(), MAX_CHARS);
            content = content.substring(0, MAX_CHARS)
                    + "\n[Truncated: AGENTS.md exceeds " + MAX_CHARS + " characters.]";
        }
        return "\n\nAdditional instructions from the user's AGENTS.md file. Follow them for all work "
                + "unless they conflict with the operating rules above:\n" + content;
    }

    /** Appends {@link #promptBlock()} to a system prompt; a no-op when there are no instructions. */
    public static String appendTo(String systemPrompt) {
        return systemPrompt + promptBlock();
    }

    /** Atomic move where supported, plain replace otherwise (Windows / cross-volume). */
    private static void moveReplacing(Path tmp, Path target) throws IOException {
        try {
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}