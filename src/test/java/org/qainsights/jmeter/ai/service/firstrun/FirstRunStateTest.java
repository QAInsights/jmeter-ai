package org.qainsights.jmeter.ai.service.firstrun;

import java.nio.file.Path;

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
    void persistsCompletedDismissedAndStarterUsageAcrossInstances() {
        Path file = tempDir.resolve("nested/first-run-state");
        FirstRunState state = new FirstRunState(file);

        state.markStarterAgentRunUsed();
        assertTrue(state.isStarterAgentRunUsed());
        assertEquals(FirstRunState.Status.PENDING, state.status());

        state.markDismissed();
        FirstRunState reloaded = new FirstRunState(file);
        assertEquals(FirstRunState.Status.DISMISSED, reloaded.status());
        assertTrue(reloaded.isStarterAgentRunUsed());
        assertFalse(reloaded.shouldAutoShow(false, false));

        reloaded.markCompleted();
        FirstRunState afterComplete = new FirstRunState(file);
        assertEquals(FirstRunState.Status.COMPLETED, afterComplete.status());
        assertTrue(afterComplete.isStarterAgentRunUsed());
        assertFalse(afterComplete.shouldAutoShow(false, false));
    }

    @Test
    void respectsSystemPropertyOverrideForDefaultPath() {
        Path file = tempDir.resolve("prop-state");
        String prev = System.getProperty(FirstRunState.STATE_FILE_PROPERTY);
        System.setProperty(FirstRunState.STATE_FILE_PROPERTY, file.toString());
        try {
            new FirstRunState().markCompleted();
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
