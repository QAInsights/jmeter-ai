package org.qainsights.jmeter.ai.service.firstrun;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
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
        Properties props = load();
        String raw = props.getProperty(KEY_STATUS, Status.PENDING.name());
        try {
            return Status.valueOf(raw.trim());
        } catch (IllegalArgumentException e) {
            return Status.PENDING;
        }
    }

    public synchronized boolean isStarterAgentRunUsed() {
        return Boolean.parseBoolean(load().getProperty(KEY_STARTER_AGENT_USED, "false"));
    }

    public synchronized void markCompleted() {
        update(Status.COMPLETED, null);
    }

    public synchronized void markDismissed() {
        update(Status.DISMISSED, null);
    }

    public synchronized void markStarterAgentRunUsed() {
        update(null, true);
    }

    public boolean shouldAutoShow(boolean hasPriorSessions, boolean providerReady) {
        return status() == Status.PENDING && (!hasPriorSessions || !providerReady);
    }

    private void update(Status nextStatus, Boolean starterUsed) {
        Properties props = load();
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
        save(props);
    }

    private Properties load() {
        Properties props = new Properties();
        if (stateFile == null || !Files.isRegularFile(stateFile)) {
            return props;
        }
        try (InputStream in = Files.newInputStream(stateFile)) {
            props.load(in);
        } catch (IOException | IllegalArgumentException e) {
            log.debug("Could not read first-run state from {}", stateFile, e);
        }
        return props;
    }

    private void save(Properties props) {
        if (stateFile == null) {
            return;
        }
        try {
            Path parent = stateFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            try (OutputStream out = Files.newOutputStream(stateFile)) {
                props.store(out, "Feather Wand H1 first-run state");
            }
        } catch (IOException | RuntimeException e) {
            log.debug("Could not save first-run state to {}", stateFile, e);
        }
    }
}
