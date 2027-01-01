package org.qainsights.jmeter.ai.record;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import org.qainsights.jmeter.ai.utils.AiConfig;

/**
 * Manages the persistence, path safety, and lifecycle cleanup of recording session artifacts.
 */
public final class RecordingArtifactStore {

    private final Path rootDirectory;
    private final int retentionDays;
    /** When true, each cleanup reads the current retention property instead of the constructor value. */
    private final boolean followConfiguration;

    private static final int DEFAULT_RETENTION_DAYS = 7;

    public RecordingArtifactStore() {
        this(
            AiConfig.getProperty("jmeter.ai.record.artifacts.dir", ""),
            retentionDays(),
            true
        );
    }

    /**
     * {@code AiConfig.getProperty} returns null rather than the supplied default when the
     * properties have not been loaded, so the default is applied here instead.
     */
    private static int retentionDays() {
        String configured = AiConfig.getProperty("jmeter.ai.record.retention.days", "7");
        if (configured == null || configured.trim().isEmpty()) {
            return DEFAULT_RETENTION_DAYS;
        }
        try {
            return Integer.parseInt(configured.trim());
        } catch (NumberFormatException e) {
            return DEFAULT_RETENTION_DAYS;
        }
    }

    public RecordingArtifactStore(String rootDirStr, int retentionDays) {
        this(rootDirStr, retentionDays, false);
    }

    private RecordingArtifactStore(String rootDirStr, int retentionDays, boolean followConfiguration) {
        if (rootDirStr == null || rootDirStr.trim().isEmpty()) {
            this.rootDirectory = Paths.get(System.getProperty("java.io.tmpdir"), "jmeter-ai-recordings");
        } else {
            this.rootDirectory = Paths.get(rootDirStr);
        }
        this.retentionDays = retentionDays;
        this.followConfiguration = followConfiguration;
    }

    public Path getRootDirectory() {
        return rootDirectory;
    }

    public Path getSessionDirectory(String sessionId) throws IOException {
        Path sessionDir = rootDirectory.resolve(sessionId);
        checkContainment(sessionDir);
        if (!Files.exists(sessionDir)) {
            Files.createDirectories(sessionDir);
        }
        return sessionDir;
    }

    public void checkContainment(Path path) {
        Path rootAbsolute = rootDirectory.toAbsolutePath().normalize();
        Path targetAbsolute = path.toAbsolutePath().normalize();
        if (!targetAbsolute.startsWith(rootAbsolute) && !targetAbsolute.equals(rootAbsolute)) {
            throw new SecurityException("Path traversal attempt detected: " + path);
        }
    }

    public void writeSessionMetadata(String sessionId, String json) throws IOException {
        Path sessionDir = getSessionDirectory(sessionId);
        Path tempFile = Files.createTempFile(sessionDir, "session", ".tmp");
        try {
            Files.writeString(tempFile, json);
            Path targetFile = sessionDir.resolve("session.json");
            Files.move(tempFile, targetFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    public void deleteSessionDirectory(String sessionId) throws IOException {
        Path sessionDir = rootDirectory.resolve(sessionId);
        checkContainment(sessionDir);
        if (Files.exists(sessionDir)) {
            deleteDirectoryRecursively(sessionDir);
        }
    }

    public void cleanExpiredArtifacts() throws IOException {
        if (!Files.exists(rootDirectory)) {
            return;
        }
        int days = followConfiguration ? retentionDays() : retentionDays;
        long cutoff = System.currentTimeMillis() - ((long) days * 24 * 60 * 60 * 1000);
        try (var stream = Files.list(rootDirectory)) {
            for (Path path : stream.toList()) {
                if (Files.isDirectory(path) && Files.getLastModifiedTime(path).toMillis() < cutoff) {
                    deleteDirectoryRecursively(path);
                }
            }
        }
    }

    private void deleteDirectoryRecursively(Path dir) throws IOException {
        try (var stream = Files.walk(dir)) {
            var paths = stream.sorted(Comparator.reverseOrder()).toList();
            for (Path p : paths) {
                Files.delete(p);
            }
        }
    }
}
