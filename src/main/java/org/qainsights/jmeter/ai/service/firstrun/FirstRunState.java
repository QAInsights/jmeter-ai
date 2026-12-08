package org.qainsights.jmeter.ai.service.firstrun;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Persists first-run onboarding state ({@link Status}) and whether the user's
 * single Free Agent Mode run has been consumed.
 */
public final class FirstRunState {

    public static final String STATE_FILE_PROPERTY = "jmeter.ai.firstRun.stateFile";

    private static final Logger log = LoggerFactory.getLogger(FirstRunState.class);
    private static final String KEY_STATUS = "status";
    private static final String KEY_STARTER_AGENT_USED = "starter_agent_used";

    public enum Status {
        PENDING,
        COMPLETED,
        DISMISSED
    }

    private final Path stateFile;
    private volatile boolean starterAgentRunUsedInMemory;
    private volatile Status fallbackStatusInMemory;

    public FirstRunState() {
        this(resolveDefaultPath());
    }

    public FirstRunState(Path stateFile) {
        this.stateFile = stateFile;
    }

    private static Path resolveDefaultPath() {
        String override = System.getProperty(STATE_FILE_PROPERTY);
        if (override != null && !override.isBlank()) {
            return Path.of(override.trim());
        }
        return Path.of(System.getProperty("user.home"), ".jmeter-ai", "first-run-state");
    }

    public synchronized Status status() {
        Properties props = loadOrDefaults();
        String raw = props.getProperty(KEY_STATUS, Status.PENDING.name());
        Status diskStatus;
        try {
            diskStatus = Status.valueOf(raw.trim());
        } catch (IllegalArgumentException e) {
            diskStatus = Status.PENDING;
        }
        if (diskStatus == Status.PENDING && fallbackStatusInMemory != null) {
            return fallbackStatusInMemory;
        }
        return diskStatus;
    }

    public synchronized boolean isStarterAgentRunUsed() {
        return starterAgentRunUsedInMemory
                || Boolean.parseBoolean(loadOrDefaults().getProperty(KEY_STARTER_AGENT_USED, "false"));
    }

    public synchronized boolean markCompleted() {
        if (!update(Status.COMPLETED, null)) {
            fallbackStatusInMemory = Status.COMPLETED;
            return false;
        }
        fallbackStatusInMemory = null;
        return true;
    }

    public synchronized boolean markDismissed() {
        if (!update(Status.DISMISSED, null)) {
            fallbackStatusInMemory = Status.DISMISSED;
            return false;
        }
        fallbackStatusInMemory = null;
        return true;
    }

    public synchronized boolean markStarterAgentRunUsed() {
        starterAgentRunUsedInMemory = true;
        return update(null, true);
    }

    public boolean shouldAutoShow(boolean hasPriorSessions, boolean providerReady) {
        return status() == Status.PENDING && (!hasPriorSessions || !providerReady);
    }

    private boolean update(Status nextStatus, Boolean starterUsed) {
        Properties props;
        try {
            props = loadStrict();
        } catch (IOException | IllegalArgumentException e) {
            log.warn("Skipping first-run state update because existing state file {} could not be read",
                    stateFile, e);
            return false;
        }
        if (nextStatus != null) {
            props.setProperty(KEY_STATUS, nextStatus.name());
        } else if (!props.containsKey(KEY_STATUS)) {
            props.setProperty(KEY_STATUS, Status.PENDING.name());
        }
        if (starterUsed != null) {
            props.setProperty(KEY_STARTER_AGENT_USED, String.valueOf(starterUsed));
        } else if (!props.containsKey(KEY_STARTER_AGENT_USED)) {
            props.setProperty(KEY_STARTER_AGENT_USED, "false");
        }
        return save(props);
    }

    private Properties loadOrDefaults() {
        try {
            return loadStrict();
        } catch (IOException | IllegalArgumentException e) {
            log.warn("Could not read first-run state from {}", stateFile, e);
            return new Properties();
        }
    }

    private Properties loadStrict() throws IOException {
        Properties props = new Properties();
        if (stateFile == null || !Files.exists(stateFile)) {
            return props;
        }
        if (!Files.isRegularFile(stateFile)) {
            throw new IOException("First-run state path is not a regular file: " + stateFile);
        }
        try (InputStream in = Files.newInputStream(stateFile)) {
            props.load(in);
        }
        return props;
    }

    private boolean save(Properties props) {
        if (stateFile == null) {
            return false;
        }
        Path tmp = null;
        try {
            Path parent = stateFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tempDir = parent != null ? parent : Path.of(".");
            tmp = Files.createTempFile(tempDir, ".first-run-state-", ".tmp");
            try (OutputStream out = Files.newOutputStream(tmp)) {
                props.store(out, "Feather Wand H1 first-run state");
            }
            try {
                Files.move(tmp, stateFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, stateFile, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException | RuntimeException e) {
            log.warn("Could not save first-run state to {}", stateFile, e);
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                }
            }
            return false;
        }
    }
}
