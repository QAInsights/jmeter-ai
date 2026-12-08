package org.qainsights.jmeter.ai.service.firstrun;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class FirstRunStateTest {

    @TempDir
    Path tempDir;

    @Test
    void defaultsToPendingAndUnused() {
        FirstRunState state = new FirstRunState(tempDir.resolve("missing-state"));

        assertEquals(FirstRunState.Status.PENDING, state.status());
        assertFalse(state.isStarterAgentRunUsed());
        assertTrue(state.shouldAutoShow(false, false));
        assertTrue(state.shouldAutoShow(false, true));
        assertTrue(state.shouldAutoShow(true, false));
        assertFalse(state.shouldAutoShow(true, true));
    }

    @Test
    void persistsCompletedDismissedAndStarterUsageAcrossInstances() throws Exception {
        Path file = tempDir.resolve("nested/first-run-state");
        FirstRunState state = new FirstRunState(file);

        assertTrue(state.markStarterAgentRunUsed());
        assertTrue(state.isStarterAgentRunUsed());
        assertEquals(FirstRunState.Status.PENDING, state.status());

        assertTrue(state.markDismissed());
        FirstRunState reloaded = new FirstRunState(file);
        assertEquals(FirstRunState.Status.DISMISSED, reloaded.status());
        assertTrue(reloaded.isStarterAgentRunUsed());
        assertFalse(reloaded.shouldAutoShow(false, false));

        assertTrue(reloaded.markCompleted());
        FirstRunState afterComplete = new FirstRunState(file);
        assertEquals(FirstRunState.Status.COMPLETED, afterComplete.status());
        assertTrue(afterComplete.isStarterAgentRunUsed());
        assertFalse(afterComplete.shouldAutoShow(false, false));

        try (Stream<Path> entries = Files.list(file.getParent())) {
            assertEquals(List.of(file), entries.toList());
        }
    }

    @Test
    void doesNotOverwriteUnreadableStatePath() throws Exception {
        Path dirAsFile = tempDir.resolve("unreadable-state-dir");
        Files.createDirectories(dirAsFile);
        FirstRunState state = new FirstRunState(dirAsFile);

        assertFalse(state.markDismissed());
        assertEquals(FirstRunState.Status.DISMISSED, state.status());
        assertFalse(state.markStarterAgentRunUsed());
        // In-memory starter guard still prevents re-using Free run in the same instance
        assertTrue(state.isStarterAgentRunUsed());
        assertTrue(Files.isDirectory(dirAsFile));
    }

    @Test
    void respectsSystemPropertyOverrideForDefaultPath() {
        Path file = tempDir.resolve("prop-state");
        String prev = System.getProperty(FirstRunState.STATE_FILE_PROPERTY);
        System.setProperty(FirstRunState.STATE_FILE_PROPERTY, file.toString());
        try {
            assertTrue(new FirstRunState().markCompleted());
            assertEquals(FirstRunState.Status.COMPLETED, new FirstRunState().status());
        } finally {
            if (prev == null) {
                System.clearProperty(FirstRunState.STATE_FILE_PROPERTY);
            } else {
                System.setProperty(FirstRunState.STATE_FILE_PROPERTY, prev);
            }
        }
    }
}
