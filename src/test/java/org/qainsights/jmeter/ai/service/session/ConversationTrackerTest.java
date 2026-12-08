package org.qainsights.jmeter.ai.service.session;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link ConversationTracker}: autosave per turn, snapshot
 * consistency, session rotation, adoption of a restored session, and thread
 * safety across mixed EDT/worker callers.
 */
class ConversationTrackerTest {
    @Test
    void defaultTrackerLinksUntitledChatAndDoesNotRelinkItToAnotherPlan() {
        var gui = mock(GuiPackage.class);
        var model = new JMeterTreeModel();
        ((JMeterTreeNode) model.getTestPlan().getArray()[0]).setName("Test Plan");
        when(gui.getTreeModel()).thenReturn(model);
        try (var lookup = mockStatic(GuiPackage.class)) {
            lookup.when(GuiPackage::getInstance).thenReturn(gui);
            var untitled = TestPlanContext.currentForRun();
            assertFalse(TestPlanContext.current().isPresent());
            var tracker = new ConversationTracker(new ConversationStore(tempDir.resolve("sessions")));
            tracker.addTurn("user", "Inspect this plan", "m", List.of());
            assertEquals(untitled.key(), tracker.testPlanKey());

            when(gui.getTreeModel()).thenReturn(new JMeterTreeModel());
            when(gui.getTestPlanFile()).thenReturn("another.jmx");
            tracker.addTurn("assistant", "The original plan had one sampler.", "m", List.of());
            assertEquals(untitled.key(), tracker.testPlanKey());
            assertFalse(TestPlanContext.currentForRun().matchesChatPlan(tracker.testPlanKey()));
        }
    }
    @TempDir
    Path tempDir;

    private ConversationTracker tracker() {
        return new ConversationTracker(new ConversationStore(tempDir.resolve("sessions")));
    }

    @Test
    void addTurnAutosavesSession() throws Exception {
        ConversationTracker tracker = tracker();
        String id = tracker.sessionId();
        tracker.addTurn("user", "hello", "openai:gpt-5.1", List.of());
        tracker.addTurn("assistant", "hi there", "openai:gpt-5.1", List.of());

        Path file = tempDir.resolve("sessions").resolve(id + ".json");
        assertTrue(Files.exists(file));
        String json = Files.readString(file);
        assertTrue(json.contains("hello"));
        assertTrue(json.contains("openai:gpt-5.1"));
    }

    @Test
    void snapshotPairsHistoryWithTimestamps() {
        ConversationTracker tracker = tracker();
        tracker.addTurn("user", "one", "", List.of());
        tracker.addTurn("assistant", "two", "", List.of());

        ConversationSession session = tracker.snapshot("m", List.of());
        assertEquals(tracker.sessionId(), session.id());
        assertEquals(List.of("one", "two"), session.toHistory());
        assertEquals(2, session.turnTimestamps().size());
        assertTrue(session.turnTimestamps().stream().allMatch(ts -> ts > 0));
    }

    @Test
    void providerHistoryPreservesRolesAfterAnUnpairedCommand() {
        ConversationTracker tracker = tracker();
        tracker.addTurn("user", "@load", "", List.of());
        tracker.addTurn("user", "question", "", List.of());
        String noReply = org.qainsights.jmeter.ai.service.HistoryWindow.FAILED_REPLY;
        assertEquals(List.of("@load", noReply, "question"), tracker.providerHistory(false));
        assertEquals(List.of("@load", noReply), tracker.providerHistory(true));
        tracker.addTurn("assistant", "response", "", List.of());
        assertEquals(List.of("@load", noReply, "question", "response"), tracker.providerHistory(false));
        assertEquals(List.of("@load", "question", "response"), tracker.historyCopy());
    }

    @Test
    void revertingAgentRunReplacesOnlyItsRepliesAndPersistsTheReminder() {
        var store = new ConversationStore(tempDir.resolve("sessions"));
        var tracker = new ConversationTracker(store);
        tracker.addTurn("user", "Earlier request", "", List.of());
        tracker.addTurn("assistant", "Earlier reply", "", List.of());
        tracker.addTurn("user", "Rename Group C", "", List.of());
        int requestIndex = tracker.currentUserTurnIndex();
        tracker.addTurn("tool", "Changed Group C", "", List.of());
        tracker.addTurn("assistant", "Renamed Group C", "", List.of());
        tracker.addTurn("user", "Later request", "", List.of());
        tracker.addTurn("assistant", "Later reply", "", List.of());

        tracker.revertAgentRun(requestIndex, "", List.of());

        var restored = new ConversationTracker(store);
        restored.adopt(store.load(tracker.sessionId()).orElseThrow());
        String note = restored.agentUndoReminder();
        assertTrue(note.contains("The plan was restored to its pre-run state."));
        assertEquals(List.of("Earlier request", "Earlier reply",
                "[Reverted by user via Undo — do not reapply]\n\nRename Group C", note,
                "Later request", "Later reply"), restored.providerHistory(false));
        assertEquals(tracker.historyCopy(), restored.historyCopy());
        restored.rotate("", List.of());
        assertTrue(restored.agentUndoReminder().isEmpty());
    }

    @Test
    void rotateArchivesAndStartsFresh() {
        ConversationTracker tracker = tracker();
        tracker.addTurn("user", "old", "", List.of());
        String oldId = tracker.sessionId();

        tracker.rotate("", List.of());

        assertNotEquals(oldId, tracker.sessionId());
        assertTrue(tracker.history().isEmpty());
        assertTrue(Files.exists(tempDir.resolve("sessions").resolve(oldId + ".json")));
        // the fresh session writes nothing until its first turn
        assertFalse(Files.exists(tempDir.resolve("sessions").resolve(tracker.sessionId() + ".json")));
    }

    @Test
    void adoptCarriesIdHistoryAndTimestamps() {
        ConversationTracker tracker = tracker();
        ConversationSession loaded = new ConversationSession("restored-1", 1234L, "openai:gpt-4o",
                List.of(new ConversationSession.Turn("user", "hi", 10L),
                        new ConversationSession.Turn("assistant", "hello", 20L)),
                List.of());

        tracker.adopt(loaded);

        assertEquals("restored-1", tracker.sessionId());
        assertEquals(List.of("hi", "hello"), tracker.history());
        ConversationSession session = tracker.snapshot("", List.of());
        assertEquals(1234L, session.createdAt());
        assertEquals(List.of(10L, 20L), session.turnTimestamps());
    }

    @Test
    void concurrentTurnsNeverLoseEntriesOrCorruptSnapshots() throws Exception {
        ConversationTracker tracker = tracker();
        int threads = 4, turnsPerThread = 25;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        for (int t = 0; t < threads; t++) {
            int thread = t;
            pool.submit(() -> {
                try {
                    start.await();
                    for (int i = 0; i < turnsPerThread; i++) {
                        tracker.addTurn("user", "t" + thread + "-" + i, "m", List.of());
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        start.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS));

        assertEquals(threads * turnsPerThread, tracker.history().size());
        ConversationSession session = tracker.snapshot("m", List.of());
        // turns and timestamps stay the same length even under interleaved saves
        assertEquals(session.turns().size(), session.turnTimestamps().size());
    }

    @Test
    void autoTitlesOnFirstUserTurnCapturesTestPlanAndSyncsMetadata() {
        var store = new ConversationStore(tempDir.resolve("sessions"));
        var ctx = new TestPlanContext("/plans/checkout.jmx", "checkout.jmx");
        var changes = new java.util.concurrent.atomic.AtomicInteger();
        var tracker = new ConversationTracker(store, () -> ctx);
        tracker.setOnChange(changes::incrementAndGet);

        tracker.addTurn("user", "Build a checkout load test", "openai:gpt-5.1", List.of());
        var snap = tracker.snapshot("openai:gpt-5.1", List.of());
        assertEquals("Build a checkout load test", snap.title());
        assertFalse(snap.customTitle());
        assertEquals("/plans/checkout.jmx", snap.testPlanKey());
        assertEquals("checkout.jmx", snap.testPlanName());
        assertEquals(1, changes.get());

        // Custom rename and pin synced into tracker survive subsequent turns
        tracker.syncTitleIfActive(tracker.sessionId(), "My custom title");
        tracker.syncPinnedIfActive(tracker.sessionId(), true);
        tracker.addTurn("assistant", "Done!", "openai:gpt-5.1", List.of());

        var loaded = store.load(tracker.sessionId()).orElseThrow();
        assertEquals("My custom title", loaded.title());
        assertTrue(loaded.customTitle());
        assertTrue(loaded.pinned());
        assertEquals(2, changes.get());
    }

    @Test
    void resolvesPlanOnFirstTurnAfterPlanSwitchAndPreservesLegacyAdoptTitle() {
        var store = new ConversationStore(tempDir.resolve("sessions"));
        var activePlan = new java.util.concurrent.atomic.AtomicReference<>(
                new TestPlanContext("/plans/checkout.jmx", "checkout.jmx"));
        var tracker = new ConversationTracker(store, activePlan::get);

        // User switches plans before sending the first message
        activePlan.set(new TestPlanContext("/plans/login.jmx", "login.jmx"));
        tracker.addTurn("user", "Test login endpoint", "openai:gpt-5.1", List.of());
        var snap = tracker.snapshot("openai:gpt-5.1", List.of());
        assertEquals("/plans/login.jmx", snap.testPlanKey());
        assertEquals("login.jmx", snap.testPlanName());

        // Adopting a legacy session without a stored title preserves its original first-turn title
        ConversationSession legacy = new ConversationSession("legacy-1", 100L, "openai:gpt-4o",
                List.of(new ConversationSession.Turn("user", "Original legacy prompt", 100L)), List.of());
        tracker.adopt(legacy);
        tracker.addTurn("user", "Follow-up prompt", "openai:gpt-4o", List.of());
        assertEquals("Original legacy prompt", tracker.snapshot("openai:gpt-4o", List.of()).title());
    }
}
