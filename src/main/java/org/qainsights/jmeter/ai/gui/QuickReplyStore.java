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

    List<QuickReply> load() {
        if (Files.exists(path)) {
            try {
                QuickReply[] replies = JSON.readValue(path.toFile(), QuickReply[].class);
                if (replies != null && replies.length > 0 && replies.length <= QuickReply.LIMIT
                        && java.util.Arrays.stream(replies).allMatch(java.util.Objects::nonNull)) {
                    return List.of(replies);
                }
            } catch (IOException e) {
                LoggerFactory.getLogger(QuickReplyStore.class).warn("Could not read quick replies, using defaults");
            }
        }
        return QuickReply.DEFAULTS;
    }

    void save(List<QuickReply> replies) throws IOException {
        if (replies.isEmpty() || replies.size() > QuickReply.LIMIT) {
            throw new IllegalArgumentException("Choose between one and seven quick replies.");
        }
        Files.createDirectories(path.getParent());
        Path tmp = Files.createTempFile(path.getParent(), "quick-replies-", ".tmp");
        try {
            JSON.writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), List.copyOf(replies));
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
