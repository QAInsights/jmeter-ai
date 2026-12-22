package org.qainsights.jmeter.ai.service.session;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link ConversationStore}: atomic save/load round-trip,
 * most-recent selection, resilience to corrupt files, empty-session skip, and
 * directory pruning.
 */
class ConversationStoreTest {

    @TempDir
    Path tempDir;

    private Path sessionsDir() {
        return tempDir.resolve("sessions");
    }

    private static ConversationSession session(String id, long createdAt) {
        return ConversationSession.fromHistory(id, createdAt, "openai:gpt-5.1",
                List.of("hello " + id, "hi " + id), List.of(1L, 2L), List.of());
    }

    @Test
    void saveLoadRoundTrip() {
        ConversationStore store = new ConversationStore(sessionsDir());
        store.save(session("s1", 1000L));

        Optional<ConversationSession> loaded = store.loadMostRecent();
        assertTrue(loaded.isPresent());
        assertEquals("s1", loaded.get().id());
        assertEquals(1000L, loaded.get().createdAt());
        assertEquals("openai:gpt-5.1", loaded.get().model());
        assertEquals(List.of("hello s1", "hi s1"), loaded.get().toHistory());
        assertEquals(List.of(1L, 2L), loaded.get().turnTimestamps());
    }

    @Test
    void hidesLegacySuggestionsForDisplayButPreservesOriginalTextOnRename() {
        ConversationStore store = new ConversationStore(sessionsDir());
        String text = "Done.\n<next>Run it</next";
        store.save(ConversationSession.fromHistory("s1", 1000L, "", List.of(text, text), List.of(), List.of()));
        assertTrue(store.rename("s1", "Checkout"));
        ConversationSession restored = store.load("s1").orElseThrow();
        assertEquals(List.of(text, text), restored.toHistory());
        assertEquals(text, restored.displayTurns().get(0).text());
        assertEquals("Done.", restored.displayTurns().get(1).text());
    }

    @Test
    void nullUndoMarkerSavesAndReloadsAsAnOrdinaryTurn() {
        ConversationStore store = new ConversationStore(sessionsDir());
        var turn = new ConversationSession.Turn("user", "Ordinary message", 1L, null);
        store.save(new ConversationSession("s1", 1000L, "", List.of(turn), List.of()));

        var loaded = store.load("s1").orElseThrow();
        assertEquals(List.of(new ConversationSession.Turn("user", "Ordinary message", 1L)), loaded.displayTurns());
    }

    @Test
    void loadsLegacyTurnsWithoutRoleFields() throws Exception {
        Files.createDirectories(sessionsDir());
        Files.writeString(sessionsDir().resolve("legacy.json"), """
                {"id":"legacy","turns":[{"text":"question"},{"text":"reply"}]}
                """);
        var session = new ConversationStore(sessionsDir()).load("legacy").orElseThrow();
        assertEquals(List.of("user", "assistant"), session.turns().stream().map(ConversationSession.Turn::role).toList());
    }

    @Test
    void emptySessionIsNotSaved() {
        ConversationStore store = new ConversationStore(sessionsDir());
        store.save(ConversationSession.fromHistory("empty", 0L, "", List.of(), List.of(), List.of()));
        store.save(null);
        assertTrue(store.loadMostRecent().isEmpty());
        assertFalse(Files.exists(sessionsDir()));
    }

    @Test
    void mostRecentWins() throws Exception {
        ConversationStore store = new ConversationStore(sessionsDir());
        store.save(session("older", 1000L));
        store.save(session("newer", 2000L));
        // ensure a deterministic mtime ordering regardless of filesystem granularity
        Files.setLastModifiedTime(sessionsDir().resolve("older.json"),
                java.nio.file.attribute.FileTime.fromMillis(1000L));
        Files.setLastModifiedTime(sessionsDir().resolve("newer.json"),
                java.nio.file.attribute.FileTime.fromMillis(2000L));

        assertEquals("newer", store.loadMostRecent().orElseThrow().id());
    }

    @Test
    void reSaveKeepsSameFile() throws Exception {
        ConversationStore store = new ConversationStore(sessionsDir());
        store.save(session("s1", 1000L));
        store.save(ConversationSession.fromHistory("s1", 1000L, "openai:gpt-5.1",
                List.of("hello s1", "hi s1", "follow-up"), List.of(1L, 2L, 3L), List.of()));

        try (Stream<Path> files = Files.list(sessionsDir())) {
            assertEquals(1, files.filter(f -> f.toString().endsWith(".json")).count());
        }
        assertEquals(3, store.loadMostRecent().orElseThrow().turns().size());
    }

    @Test
    void corruptFilesAreSkipped() throws Exception {
        ConversationStore store = new ConversationStore(sessionsDir());
        store.save(session("good", 1000L));
        Files.writeString(sessionsDir().resolve("broken.json"), "{not json");

        Optional<ConversationSession> loaded = store.loadMostRecent();
        assertTrue(loaded.isPresent());
        assertEquals("good", loaded.get().id());
    }

    @Test
    void missingDirectoryYieldsEmpty() {
        ConversationStore store = new ConversationStore(tempDir.resolve("nope"));
        assertTrue(store.loadMostRecent().isEmpty());
    }

    @Test
    void attachmentsSurviveRoundTrip() {
        ConversationStore store = new ConversationStore(sessionsDir());
        ConversationSession original = new ConversationSession("s1", 1000L, "",
                List.of(new ConversationSession.Turn("user", "check [file:f1]", 5L)),
                List.of(new ConversationSession.AttachmentSnapshot("f1", "jmeter.log", "smart", "body")));
        store.save(original);

        ConversationSession loaded = store.loadMostRecent().orElseThrow();
        assertEquals(1, loaded.attachments().size());
        assertEquals("jmeter.log", loaded.attachments().get(0).fileName());
        assertEquals("smart", loaded.attachments().get(0).mode());
        assertEquals("body", loaded.attachments().get(0).content());
    }

    @Test
    void pruningKeepsOnlyMaxSessionsWhenConfigured() throws Exception {
        int cap = 5;
        ConversationStore store = new ConversationStore(sessionsDir(), cap);
        for (int i = 0; i < cap + 4; i++) {
            store.save(session(String.format("s%03d", i), i));
        }
        try (Stream<Path> files = Files.list(sessionsDir())) {
            assertEquals(cap, files.filter(f -> f.toString().endsWith(".json")).count());
        }
    }

    @Test
    void defaultRetentionIsUnlimited() {
        String previous = System.getProperty(ConversationStore.MAX_SESSIONS_PROPERTY);
        System.clearProperty(ConversationStore.MAX_SESSIONS_PROPERTY);
        try {
            ConversationStore store = new ConversationStore(sessionsDir());
            for (int i = 0; i < 25; i++) {
                store.save(session(String.format("u%03d", i), i));
            }
            assertEquals(25, store.listSummaries().size());
        } finally {
            if (previous != null) {
                System.setProperty(ConversationStore.MAX_SESSIONS_PROPERTY, previous);
            }
        }
    }

    @Test
    void unsafeSessionIdsAreNotSaved() {
        ConversationStore store = new ConversationStore(sessionsDir());
        store.save(session("../../evil", 1000L));
        store.save(session("..", 1000L));
        store.save(session("a/b", 1000L));

        assertTrue(store.loadMostRecent().isEmpty());
        assertFalse(Files.exists(sessionsDir()));
        assertFalse(Files.exists(tempDir.resolve("evil.json")));
    }

    @Test
    void craftedIdInJsonIsNeutralizedOnLoad() throws Exception {
        Files.createDirectories(sessionsDir());
        Files.writeString(sessionsDir().resolve("planted.json"), """
                {"id":"../../evil","createdAt":1,"model":"",
                 "turns":[{"role":"user","text":"hi","ts":1}],"attachments":[]}
                """);

        ConversationStore store = new ConversationStore(sessionsDir());
        ConversationSession loaded = store.loadMostRecent().orElseThrow();
        assertNotEquals("../../evil", loaded.id());
        assertTrue(ConversationStore.isValidSessionId(loaded.id()));
        // and the neutralized session can be saved safely inside the directory
        store.save(loaded);
        try (Stream<Path> files = Files.list(sessionsDir())) {
            assertTrue(files.anyMatch(f -> f.getFileName().toString().equals(loaded.id() + ".json")));
        }
        assertFalse(Files.exists(tempDir.resolve("evil.json")));
    }

    @Test
    void sessionIdValidation() {
        assertTrue(ConversationStore.isValidSessionId("20260806-143211-1a2b"));
        assertTrue(ConversationStore.isValidSessionId("session.backup-1"));
        assertFalse(ConversationStore.isValidSessionId("../escape"));
        assertFalse(ConversationStore.isValidSessionId(".."));
        assertFalse(ConversationStore.isValidSessionId("."));
        assertFalse(ConversationStore.isValidSessionId("a/b"));
        assertFalse(ConversationStore.isValidSessionId("a\\b"));
        assertFalse(ConversationStore.isValidSessionId(null));
        assertFalse(ConversationStore.isValidSessionId(""));
    }

    @Test
    void openHonoursDirPropertyOverride() {
        System.setProperty(ConversationStore.DIR_PROPERTY, sessionsDir().toString());
        try {
            ConversationStore store = ConversationStore.open();
            assertEquals(sessionsDir(), store.directory());
        } finally {
            System.clearProperty(ConversationStore.DIR_PROPERTY);
        }
    }

    @Test
    void newSessionIdsAreUnique() {
        assertNotEquals(ConversationStore.newSessionId(), ConversationStore.newSessionId());
    }

    @Test
    void pinRenameArchiveForkLinkAndTrashRecoveryRoundTrip() throws Exception {
        ConversationStore store = new ConversationStore(sessionsDir());
        ConversationSession s1 = new ConversationSession("s1", 1000L, 1000L, "openai:gpt-5.1",
                "Initial title", false, false, false, "/plans/checkout.jmx", "checkout.jmx",
                List.of(new ConversationSession.Turn("user", "@fix 500 error in checkout", 1000L)),
                List.of(new ConversationSession.AttachmentSnapshot("a1", "results.jtl", "smart", "csv")));
        ConversationSession s2 = new ConversationSession("s2", 2000L, 2000L, "openai:gpt-5.1",
                "Second chat", false, false, false, "", "",
                List.of(new ConversationSession.Turn("user", "@load 500 users", 2000L)), List.of());
        store.save(s1);
        store.save(s2);
        Files.setLastModifiedTime(sessionsDir().resolve("s1.json"),
                java.nio.file.attribute.FileTime.fromMillis(1000L));
        Files.setLastModifiedTime(sessionsDir().resolve("s2.json"),
                java.nio.file.attribute.FileTime.fromMillis(2000L));

        assertTrue(store.setPinned("s1", true));
        assertTrue(store.rename("s1", "Checkout perf tuning"));

        List<SessionSummary> summaries = store.listSummaries();
        assertEquals(2, summaries.size());
        assertEquals("s1", summaries.get(0).id());
        assertTrue(summaries.get(0).pinned());
        assertEquals("Checkout perf tuning", summaries.get(0).title());
        assertTrue(summaries.get(0).customTitle());
        assertEquals(List.of("JTL", "Fix"), summaries.get(0).tags());
        assertEquals(List.of("Load"), summaries.get(1).tags());

        // Archive / Done clears pinned and marks archived
        assertTrue(store.setArchived("s1", true));
        SessionSummary archived = store.listSummaries().stream()
                .filter(s -> "s1".equals(s.id())).findFirst().orElseThrow();
        assertTrue(archived.archived());
        assertFalse(archived.pinned());

        // Re-link s2 to checkout.jmx
        assertTrue(store.setTestPlan("s2", "/plans/checkout.jmx", "checkout.jmx"));
        ConversationSession relinked = store.load("s2").orElseThrow();
        assertEquals("/plans/checkout.jmx", relinked.testPlanKey());
        assertEquals("checkout.jmx", relinked.testPlanName());

        // Fork s2 creates an independent persisted copy with its turns intact
        ConversationSession forked = store.fork("s2").orElseThrow();
        assertNotEquals("s2", forked.id());
        ConversationSession reloadedFork = store.load(forked.id()).orElseThrow();
        assertEquals("Second chat (fork)", reloadedFork.title());
        assertEquals(List.of("@load 500 users"), reloadedFork.toHistory());

        // Soft delete moves to Trash and can be restored with original updatedAt mtime
        assertTrue(store.delete("s2"));
        assertTrue(store.load("s2").isEmpty());
        assertEquals(1, store.listTrash().size());
        assertEquals("s2", store.listTrash().get(0).id());
        assertTrue(store.listTrash().get(0).isTrashed());

        assertTrue(store.restoreFromTrash("s2"));
        assertTrue(store.load("s2").isPresent());
        assertTrue(store.listTrash().isEmpty());

        // Expired (> 30 days) trashed session cannot be restored
        assertTrue(store.delete("s2"));
        long expiredMillis = System.currentTimeMillis()
                - java.util.concurrent.TimeUnit.DAYS.toMillis(ConversationStore.TRASH_RETENTION_DAYS + 2);
        Files.setLastModifiedTime(store.trashDirectory().resolve("s2.json"),
                java.nio.file.attribute.FileTime.fromMillis(expiredMillis));
        assertFalse(store.restoreFromTrash("s2"));
        assertTrue(store.listTrash().isEmpty());

        // Soft delete forked + emptyTrash removes permanently
        assertTrue(store.delete(forked.id()));
        assertEquals(1, store.emptyTrash());
        assertTrue(store.listTrash().isEmpty());
        assertFalse(store.restoreFromTrash(forked.id()));
    }

    @Test
    void workflowTagsUseTokenBoundariesAndSeparateSla() {
        List<ConversationSession.Turn> turns = List.of(
                new ConversationSession.Turn("user", "email user@fixme.com and @sla p95 < 500ms", 1L));
        assertEquals(List.of("SLA"), SessionSummary.deriveWorkflowTags(turns, List.of()));
    }

    @Test
    void slashLoadAddsTheLoadWorkflowTag() {
        assertEquals(List.of("Load"), SessionSummary.deriveWorkflowTags(List.of(
                new ConversationSession.Turn("user", "/load 10 users", 1L)), List.of()));
        assertEquals(List.of(), SessionSummary.deriveWorkflowTags(List.of(
                new ConversationSession.Turn("user", "/load/file.jmx", 1L)), List.of()));
    }

    @Test
    void pruningNeverDeletesPinnedOrArchivedSessions() {
        int cap = 3;
        ConversationStore store = new ConversationStore(sessionsDir(), cap);
        store.save(session("pinned-oldest", 1L));
        store.save(session("archived-oldest", 2L));
        assertTrue(store.setPinned("pinned-oldest", true));
        assertTrue(store.setArchived("archived-oldest", true));

        for (int i = 0; i < cap + 3; i++) {
            store.save(session(String.format("u%03d", i), 100L + i));
        }

        assertTrue(store.load("pinned-oldest").isPresent());
        assertTrue(store.load("archived-oldest").isPresent());
        long prunableCount = store.listSummaries().stream()
                .filter(s -> !s.pinned() && !s.archived()).count();
        assertEquals(cap, prunableCount);

        // Unpinning immediately enforces the configured cap
        assertTrue(store.setPinned("pinned-oldest", false));
        long afterUnpin = store.listSummaries().stream()
                .filter(s -> !s.pinned() && !s.archived()).count();
        assertEquals(cap, afterUnpin);
    }

    @Test
    void listSummariesSkipsMismatchedIdFiles() throws Exception {
        ConversationStore store = new ConversationStore(sessionsDir());
        store.save(session("valid-1", 1000L));
        Files.writeString(sessionsDir().resolve("planted.json"), """
                {"id":"../../evil","createdAt":1,"model":"",
                 "turns":[{"role":"user","text":"hi","ts":1}],"attachments":[]}
                """);

        List<SessionSummary> summaries = store.listSummaries();
        assertEquals(1, summaries.size());
        assertEquals("valid-1", summaries.get(0).id());
    }

    @Test
    void readSummaryHandlesStructuredFieldValuesWithoutHanging() throws Exception {
        ConversationStore store = new ConversationStore(sessionsDir());
        Files.createDirectories(sessionsDir());
        Files.writeString(sessionsDir().resolve("weird.json"), """
                {"id":"weird","createdAt":100,"model":{"nested":true},
                 "turns":[{"role":"user","text":["not","scalar"],"ts":1}],
                 "attachments":[{"fileName":"[file:x].jtl","content":"data"}]}
                """);

        List<SessionSummary> summaries = store.listSummaries();
        assertEquals(1, summaries.size());
        assertEquals("weird", summaries.get(0).id());
        assertEquals("[file:x].jtl", summaries.get(0).title());
    }

    @Test
    void restoringFromDoneOrTrashIsProtectedFromImmediatePruning() throws Exception {
        ConversationStore store = new ConversationStore(sessionsDir(), 1);
        store.save(session("older", 1000L));
        // Two saves in the same millisecond tie on file time, and the cap may then prune either one.
        Files.setLastModifiedTime(sessionsDir().resolve("older.json"),
                java.nio.file.attribute.FileTime.fromMillis(1000L));
        store.save(session("newer", 2000L));
        Files.setLastModifiedTime(sessionsDir().resolve("newer.json"),
                java.nio.file.attribute.FileTime.fromMillis(2000L));

        // Archive newer, save an even newer session, then restore newer -> newer survives
        assertTrue(store.setArchived("newer", true));
        store.save(session("newest", 3000L));
        assertTrue(store.setArchived("newer", false));
        assertTrue(store.load("newer").isPresent());

        // Trash newer, save another, then restore newer from Trash -> newer survives
        assertTrue(store.delete("newer"));
        store.save(session("newest-2", 4000L));
        assertTrue(store.restoreFromTrash("newer"));
        assertTrue(store.load("newer").isPresent());
    }

    @Test
    void hasAnySavedSessionsIgnoresCorruptAndNonSessionJsonFiles() throws Exception {
        ConversationStore store = new ConversationStore(sessionsDir());
        assertFalse(store.hasAnySavedSessions());

        Files.createDirectories(sessionsDir());
        Files.writeString(sessionsDir().resolve("corrupt.json"), "{not-valid-json");
        Files.writeString(sessionsDir().resolve("notes.json"), "{\"id\":\"other-id\",\"turns\":[]}");
        assertFalse(store.hasAnySavedSessions());

        store.save(session("valid-session", 1000L));
        assertTrue(store.hasAnySavedSessions());
    }
}
