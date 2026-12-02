package org.qainsights.jmeter.ai.claudecode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;

record SessionPromptFile(Path path, Object fileKey, String generatedText, boolean privateFile) {
    static SessionPromptFile createPrivate(String prompt) throws IOException {
        Path file = Files.createTempFile("feather-wand-context-", ".md");
        try {
            Files.writeString(file, prompt);
            return new SessionPromptFile(file, null, prompt, true);
        } catch (IOException ex) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException cleanup) {
                ex.addSuppressed(cleanup);
            }
            throw ex;
        }
    }

    static SessionPromptFile createProjectFallback(Path directory, String prompt) throws IOException {
        Path file = directory.resolve("CLAUDE.md");
        Files.writeString(file, prompt, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        return new SessionPromptFile(file, identity(file), prompt, false);
    }

    void cleanup() throws IOException {
        if (privateFile || (fileKey != null
                && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                && Objects.equals(fileKey, identity(path))
                && generatedText.equals(Files.readString(path))
                && Objects.equals(fileKey, identity(path)))) {
            Files.deleteIfExists(path);
        }
    }

    private static Object identity(Path file) throws IOException {
        return Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).fileKey();
    }
}
