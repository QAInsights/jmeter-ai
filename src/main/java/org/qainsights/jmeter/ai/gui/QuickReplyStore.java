package org.qainsights.jmeter.ai.gui;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import org.slf4j.LoggerFactory;

/** Local to the user, alongside the prompt library. */
final class QuickReplyStore {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final Path path;

    QuickReplyStore(Path path) {
        this.path = path.toAbsolutePath();
    }

    record Settings(List<QuickReply> replies, boolean sendImmediately) {
        static final Settings DEFAULTS = new Settings(QuickReply.DEFAULTS, true);

        Settings {
            if (replies == null || replies.isEmpty() || replies.size() > QuickReply.LIMIT
                    || replies.stream().anyMatch(java.util.Objects::isNull)) {
                throw new IllegalArgumentException("Choose between one and seven quick replies.");
            }
            replies = List.copyOf(replies);
        }
    }

    Settings load() {
        if (Files.exists(path)) {
            try {
                var data = JSON.readTree(path.toFile());
                if (data.isArray()) {
                    // Earlier versions saved just the shortcuts and always sent on click.
                    return new Settings(java.util.Arrays.asList(JSON.treeToValue(data, QuickReply[].class)), true);
                }
                if (data.path("sendImmediately").isBoolean()) {
                    return JSON.treeToValue(data, Settings.class);
                }
            } catch (IOException | IllegalArgumentException e) {
                LoggerFactory.getLogger(QuickReplyStore.class).warn("Could not read quick replies, using defaults");
            }
        }
        return Settings.DEFAULTS;
    }

    void save(Settings settings) throws IOException {
        Files.createDirectories(path.getParent());
        Path tmp = Files.createTempFile(path.getParent(), "quick-replies-", ".tmp");
        try {
            JSON.writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), settings);
            try {
                Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
