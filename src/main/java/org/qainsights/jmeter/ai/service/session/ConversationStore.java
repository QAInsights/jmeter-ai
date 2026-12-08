package org.qainsights.jmeter.ai.service.session;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Persists chat conversations as JSON files under
 * {@code ~/.jmeter-ai/sessions/} - one file per session, following the
 * one-file-per-owner pattern set by {@code ModelSelectorPreferences}. Writes
 * go through a temp file + atomic move; a missing or corrupt file is skipped
 * on read. The directory is pruned to {@link #MAX_SESSIONS} files (oldest
 * first) on every save so long-lived installs don't accumulate history
 * forever.
 * <p>
 * The panel autosaves after every turn, so "archive on new conversation" is
 * simply: the old session's file is already on disk and a fresh id starts.
 */
public final class ConversationStore {

    /**
     * System property overriding the sessions directory (used by tests and
     * portable installs): {@code jmeter.ai.session.dir}.
     */
    public static final String DIR_PROPERTY = "jmeter.ai.session.dir";

    /** Property enabling auto-restore of the last session on panel open. */
    public static final String RESTORE_PROPERTY = "jmeter.ai.session.restore";

    /** How many unpinned session files are kept; older unpinned ones are pruned on save. */
    static final int MAX_SESSIONS = 100;

    private static final Logger log = LoggerFactory.getLogger(ConversationStore.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final DateTimeFormatter ID_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final Path dir;

    public ConversationStore(Path dir) {
        this.dir = dir;
    }

    /** Opens the default store ({@code ~/.jmeter-ai/sessions} or the {@link #DIR_PROPERTY} override). */
    public static ConversationStore open() {
        String override = System.getProperty(DIR_PROPERTY);
        Path dir = override != null && !override.isEmpty()
                ? Paths.get(override)
                : Paths.get(System.getProperty("user.home"), ".jmeter-ai", "sessions");
        return new ConversationStore(dir);
    }

    /** Generates a unique, human-sortable session id. */
    public static String newSessionId() {
        return ID_FORMAT.format(LocalDateTime.now())
                + "-" + Integer.toHexString(new java.util.Random().nextInt());
    }

    /**
     * True when the id is safe to use as a file name segment. Session ids come
     * back from persisted JSON on restore, so a crafted id must never be able
     * to traverse out of the sessions directory.
     */
    public static boolean isValidSessionId(String id) {
        return id != null && id.matches("[A-Za-z0-9._-]+") && !id.equals(".") && !id.equals("..");
    }

    public Path directory() {
        return dir;
    }

    /** Persists the session atomically and prunes old unpinned sessions. No-op for empty sessions or unsafe ids. */
    public synchronized void save(ConversationSession session) {
        if (session == null || session.turns().isEmpty()) {
            return;
        }
        if (!isValidSessionId(session.id())) {
            log.warn("Refusing to save session with unsafe id {}", session.id());
            return;
        }
        try {
            writeAtomic(session, System.currentTimeMillis());
            prune();
        } catch (IOException e) {
            log.warn("Could not save conversation session {} to {}", session.id(), dir, e);
        }
    }

    private void writeAtomic(ConversationSession session, long updatedAt) throws IOException {
        Files.createDirectories(dir);
        Path target = dir.resolve(session.id() + ".json");
        Path tmp = dir.resolve(session.id() + ".tmp");
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), toJson(session, updatedAt));
        moveReplacing(tmp, target);
    }

    /** Atomic move where supported, plain replace otherwise (Windows / cross-volume). */
    private static void moveReplacing(Path tmp, Path target) throws IOException {
        try {
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** The most recently updated readable session, or empty when none exists. */
    public synchronized Optional<ConversationSession> loadMostRecent() {
        return loadAll().stream().max(Comparator.comparingLong(SessionFile::updatedAt).thenComparing(f -> f.session.id()))
                .map(SessionFile::session);
    }

    public synchronized Optional<ConversationSession> load(String id) {
        if (!isValidSessionId(id)) {
            return Optional.empty();
        }
        Path file = dir.resolve(id + ".json");
        try {
            ConversationSession session = fromJson(MAPPER.readTree(file.toFile()));
            return id.equals(session.id()) ? Optional.of(session) : Optional.empty();
        } catch (Exception e) {
            log.debug("Could not read session {}", id, e);
            return Optional.empty();
        }
    }

    /** Up to {@code limit} most recently updated sessions, newest first. */
    public synchronized List<ConversationSession> loadRecent(int limit) {
        if (limit <= 0) {
            return List.of();
        }
        return loadAll().stream()
                .sorted(Comparator.comparingLong(SessionFile::updatedAt)
                        .thenComparing(f -> f.session.id()).reversed())
                .limit(limit)
                .map(SessionFile::session)
                .toList();
    }

    /**
     * Lightweight summaries for the sessions sidebar, ordered with pinned
     * sessions first and then by most recently updated descending.
     * Uses a streaming parser that skips attachment payloads and verifies
     * that each file's JSON {@code id} matches its filename stem.
     */
    public synchronized List<SessionSummary> listSummaries() {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<SessionSummary> summaries = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.filter(f -> f.getFileName().toString().endsWith(".json")).toList()) {
                try {
                    SessionSummary summary = readSummary(file);
                    if (summary != null) {
                        summaries.add(summary);
                    }
                } catch (Exception e) {
                    log.warn("Skipping unreadable session file {}", file);
                }
            }
        } catch (IOException e) {
            log.warn("Could not list sessions in {}", dir, e);
        }
        summaries.sort(Comparator.comparing(SessionSummary::pinned).reversed()
                .thenComparing(Comparator.comparingLong(SessionSummary::updatedAt).reversed())
                .thenComparing(Comparator.comparing(SessionSummary::id).reversed()));
        return List.copyOf(summaries);
    }

    private static SessionSummary readSummary(Path file) throws IOException {
        String fileName = file.getFileName().toString();
        String expectedId = fileName.substring(0, fileName.length() - ".json".length());
        if (!isValidSessionId(expectedId)) {
            return null;
        }
        long fileMtime = Files.getLastModifiedTime(file).toMillis();
        String id = "";
        long createdAt = 0L;
        String model = "";
        String title = "";
        boolean customTitle = false;
        boolean pinned = false;
        String testPlanKey = "";
        String testPlanName = "";
        List<ConversationSession.Turn> displayTurns = new ArrayList<>();
        String firstAttachmentName = "";
        int turnIndex = 0;

        try (com.fasterxml.jackson.core.JsonParser parser = MAPPER.getFactory().createParser(file.toFile())) {
            if (parser.nextToken() != com.fasterxml.jackson.core.JsonToken.START_OBJECT) {
                return null;
            }
            while (parser.nextToken() != com.fasterxml.jackson.core.JsonToken.END_OBJECT) {
                String field = parser.currentName();
                parser.nextToken();
                if (field == null) {
                    parser.skipChildren();
                    continue;
                }
                switch (field) {
                    case "id" -> id = parser.getValueAsString("");
                    case "createdAt" -> createdAt = parser.getValueAsLong(0L);
                    case "model" -> model = parser.getValueAsString("");
                    case "title" -> title = parser.getValueAsString("");
                    case "customTitle" -> customTitle = parser.getValueAsBoolean(false);
                    case "pinned" -> pinned = parser.getValueAsBoolean(false);
                    case "testPlanKey" -> testPlanKey = parser.getValueAsString("");
                    case "testPlanName" -> testPlanName = parser.getValueAsString("");
                    case "turns" -> {
                        if (parser.currentToken() == com.fasterxml.jackson.core.JsonToken.START_ARRAY) {
                            while (parser.nextToken() != com.fasterxml.jackson.core.JsonToken.END_ARRAY) {
                                if (parser.currentToken() != com.fasterxml.jackson.core.JsonToken.START_OBJECT) {
                                    parser.skipChildren();
                                    continue;
                                }
                                String role = null;
                                String text = "";
                                long ts = 0L;
                                String marker = "";
                                while (parser.nextToken() != com.fasterxml.jackson.core.JsonToken.END_OBJECT) {
                                    String tf = parser.currentName();
                                    parser.nextToken();
                                    if ("role".equals(tf)) {
                                        role = parser.getValueAsString(null);
                                    } else if ("text".equals(tf)) {
                                        text = parser.getValueAsString("");
                                    } else if ("ts".equals(tf)) {
                                        ts = parser.getValueAsLong(0L);
                                    } else if ("undoMarker".equals(tf)) {
                                        marker = parser.getValueAsString("");
                                    } else {
                                        parser.skipChildren();
                                    }
                                }
                                if (role == null) {
                                    role = turnIndex % 2 == 0 ? "user" : "assistant";
                                }
                                turnIndex++;
                                if ("UNDO_NOTE".equals(marker)) {
                                    continue;
                                }
                                if ("REVERTED_REQUEST".equals(marker)
                                        && text.startsWith(ConversationTracker.REVERTED_REQUEST_PREFIX)) {
                                    text = text.substring(ConversationTracker.REVERTED_REQUEST_PREFIX.length());
                                }
                                displayTurns.add(new ConversationSession.Turn(role, text, ts));
                            }
                        } else {
                            parser.skipChildren();
                        }
                    }
                    case "attachments" -> {
                        // Skip large attachment content payloads; only capture the first fileName for fallback titling.
                        if (parser.currentToken() == com.fasterxml.jackson.core.JsonToken.START_ARRAY) {
                            while (parser.nextToken() != com.fasterxml.jackson.core.JsonToken.END_ARRAY) {
                                if (firstAttachmentName.isEmpty()
                                        && parser.currentToken() == com.fasterxml.jackson.core.JsonToken.START_OBJECT) {
                                    while (parser.nextToken() != com.fasterxml.jackson.core.JsonToken.END_OBJECT) {
                                        String af = parser.currentName();
                                        parser.nextToken();
                                        if ("fileName".equals(af)) {
                                            firstAttachmentName = parser.getValueAsString("");
                                        } else {
                                            parser.skipChildren();
                                        }
                                    }
                                } else {
                                    parser.skipChildren();
                                }
                            }
                        } else {
                            parser.skipChildren();
                        }
                    }
                    default -> parser.skipChildren();
                }
            }
        }
        if (!expectedId.equals(id)) {
            return null;
        }
        String resolvedTitle = title == null ? "" : title.trim();
        if (resolvedTitle.isEmpty()) {
            resolvedTitle = SessionTitleGenerator.fromTurns(displayTurns);
            if (resolvedTitle.isEmpty() && !firstAttachmentName.isBlank()) {
                resolvedTitle = SessionTitleGenerator.fromPrompt(firstAttachmentName);
            }
            if (resolvedTitle.isEmpty()) {
                resolvedTitle = SessionTitleGenerator.DEFAULT_TITLE;
            }
        }
        StringBuilder search = new StringBuilder();
        search.append(resolvedTitle).append(' ');
        if (testPlanName != null && !testPlanName.isBlank()) {
            search.append(testPlanName).append(' ');
        }
        for (ConversationSession.Turn turn : displayTurns) {
            String stripped = org.qainsights.jmeter.ai.service.attach.AttachmentMarkerParser.stripMarkers(turn.text());
            if (!stripped.isBlank()) {
                search.append(stripped).append(' ');
            }
        }
        return new SessionSummary(
                id, resolvedTitle, customTitle, pinned,
                createdAt, fileMtime, model, displayTurns.size(),
                testPlanKey, testPlanName, search.toString());
    }

    /** Updates the pinned flag of a persisted session without changing its recency timestamp. */
    public synchronized boolean setPinned(String id, boolean pinned) {
        boolean updated = updateMetadataPreservingTime(id, session -> session.withPinned(pinned));
        if (updated && !pinned) {
            prune();
        }
        return updated;
    }

    /** Renames a persisted session without changing its recency timestamp. */
    public synchronized boolean rename(String id, String newTitle) {
        if (newTitle == null || newTitle.isBlank()) {
            return false;
        }
        String trimmed = newTitle.trim();
        return updateMetadataPreservingTime(id, session -> session.withCustomTitle(trimmed));
    }

    /** Deletes a persisted session file. Returns true when a file was deleted. */
    public synchronized boolean delete(String id) {
        if (!isValidSessionId(id)) {
            return false;
        }
        Path target = dir.resolve(id + ".json");
        try {
            return Files.deleteIfExists(target);
        } catch (IOException e) {
            log.warn("Could not delete session {}", id, e);
            return false;
        }
    }

    private boolean updateMetadataPreservingTime(
            String id, java.util.function.UnaryOperator<ConversationSession> mutator) {
        if (!isValidSessionId(id)) {
            return false;
        }
        Path target = dir.resolve(id + ".json");
        if (!Files.isRegularFile(target)) {
            return false;
        }
        try {
            java.nio.file.attribute.FileTime previousMtime = Files.getLastModifiedTime(target);
            ConversationSession existing = fromJson(MAPPER.readTree(target.toFile()));
            if (!id.equals(existing.id())) {
                return false;
            }
            ConversationSession updated = mutator.apply(existing);
            long preservedUpdatedAt = existing.updatedAt() > 0 ? existing.updatedAt() : previousMtime.toMillis();
            writeAtomic(updated, preservedUpdatedAt);
            try {
                Files.setLastModifiedTime(target, previousMtime);
            } catch (IOException ignored) {
                // Best-effort mtime preservation
            }
            return true;
        } catch (Exception e) {
            log.warn("Could not update metadata for session {}", id, e);
            return false;
        }
    }

    /** All readable sessions, oldest first (corrupt files are skipped). */
    synchronized List<SessionFile> loadAll() {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<SessionFile> sessions = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.filter(f -> f.getFileName().toString().endsWith(".json")).toList()) {
                try {
                    sessions.add(new SessionFile(fromJson(MAPPER.readTree(file.toFile())),
                            Files.getLastModifiedTime(file).toMillis(), file));
                } catch (Exception e) {
                    log.warn("Skipping unreadable session file {}", file);
                }
            }
        } catch (IOException e) {
            log.warn("Could not list sessions in {}", dir, e);
        }
        sessions.sort(Comparator.comparingLong(SessionFile::updatedAt));
        return sessions;
    }

    /**
     * Deletes the oldest unpinned sessions beyond {@link #MAX_SESSIONS} by
     * their on-disk path (never by JSON content). Pinned sessions are exempt.
     */
    private void prune() {
        List<SessionFile> unpinned = loadAll().stream()
                .filter(f -> !f.session().pinned())
                .toList();
        for (int i = 0; i < unpinned.size() - MAX_SESSIONS; i++) {
            try {
                Files.deleteIfExists(unpinned.get(i).path());
            } catch (IOException e) {
                log.warn("Could not prune session {}", unpinned.get(i).session().id());
            }
        }
    }

    record SessionFile(ConversationSession session, long updatedAt, Path path) {
    }

    private static ObjectNode toJson(ConversationSession session, long updatedAt) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("id", session.id());
        root.put("createdAt", session.createdAt());
        root.put("updatedAt", updatedAt);
        root.put("model", session.model());
        if (!session.title().isEmpty()) {
            root.put("title", session.title());
        }
        if (session.customTitle()) {
            root.put("customTitle", true);
        }
        if (session.pinned()) {
            root.put("pinned", true);
        }
        if (!session.testPlanKey().isEmpty()) {
            root.put("testPlanKey", session.testPlanKey());
        }
        if (!session.testPlanName().isEmpty()) {
            root.put("testPlanName", session.testPlanName());
        }
        ArrayNode turns = root.putArray("turns");
        for (ConversationSession.Turn turn : session.turns()) {
            ObjectNode node = turns.addObject();
            node.put("role", turn.role());
            node.put("text", turn.text());
            node.put("ts", turn.timestamp());
            if (turn.undoMarker() != ConversationSession.UndoMarker.NONE) {
                node.put("undoMarker", turn.undoMarker().name());
            }
        }
        ArrayNode attachments = root.putArray("attachments");
        for (ConversationSession.AttachmentSnapshot snapshot : session.attachments()) {
            ObjectNode node = attachments.addObject();
            node.put("id", snapshot.id());
            node.put("fileName", snapshot.fileName());
            node.put("mode", snapshot.mode());
            node.put("content", snapshot.content());
            if (snapshot.image()) {
                node.put("image", true);
                if (snapshot.mimeType() != null) {
                    node.put("mimeType", snapshot.mimeType());
                }
            }
        }
        return root;
    }

    private static ConversationSession fromJson(JsonNode root) {
        List<ConversationSession.Turn> turns = new ArrayList<>();
        for (JsonNode node : root.path("turns")) {
            turns.add(new ConversationSession.Turn(
                    node.path("role").asText(turns.size() % 2 == 0 ? "user" : "assistant"),
                    node.path("text").asText(""),
                    node.path("ts").asLong(0L),
                    switch (node.path("undoMarker").asText()) {
                        case "REVERTED_REQUEST" -> ConversationSession.UndoMarker.REVERTED_REQUEST;
                        case "UNDO_NOTE" -> ConversationSession.UndoMarker.UNDO_NOTE;
                        default -> ConversationSession.UndoMarker.NONE;
                    }));
        }
        List<ConversationSession.AttachmentSnapshot> attachments = new ArrayList<>();
        for (JsonNode node : root.path("attachments")) {
            boolean isImage = node.path("image").asBoolean(false);
            String mimeType = node.hasNonNull("mimeType") ? node.path("mimeType").asText() : null;
            attachments.add(new ConversationSession.AttachmentSnapshot(
                    node.path("id").asText(""),
                    node.path("fileName").asText("file"),
                    node.path("mode").asText("smart"),
                    node.path("content").asText(""),
                    isImage,
                    mimeType));
        }
        String id = root.path("id").asText("");
        if (!isValidSessionId(id)) {
            // crafted or legacy id: neutralize it so the next autosave writes
            // a fresh file inside the sessions directory
            id = newSessionId();
        }
        long createdAt = root.path("createdAt").asLong(0L);
        long updatedAt = root.path("updatedAt").asLong(createdAt);
        return new ConversationSession(
                id,
                createdAt,
                updatedAt,
                root.path("model").asText(""),
                root.path("title").asText(""),
                root.path("customTitle").asBoolean(false),
                root.path("pinned").asBoolean(false),
                root.path("testPlanKey").asText(""),
                root.path("testPlanName").asText(""),
                turns, attachments);
    }
}
