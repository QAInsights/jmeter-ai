package org.qainsights.jmeter.ai.service.session;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.qainsights.jmeter.ai.service.attach.AttachmentMarkerParser;
import org.qainsights.jmeter.ai.service.prompts.NextStep;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Persists chat conversations as JSON files under
 * {@code ~/.jmeter-ai/sessions/} - one file per session, following the
 * one-file-per-owner pattern set by {@code ModelSelectorPreferences}. Writes
 * go through a temp file + atomic move; a missing or corrupt file is skipped
 * on read.
 * <p>
 * Retention is unlimited by default ({@code jmeter.ai.session.max=0}); when a
 * positive cap is configured, only the oldest unpinned, non-archived sessions
 * beyond the cap are pruned. Deleted sessions are soft-deleted into
 * {@code .trash/} for {@value #TRASH_RETENTION_DAYS} days so users can recover
 * accidentally deleted chats.
 */
public final class ConversationStore {

    /**
     * System property overriding the sessions directory (used by tests and
     * portable installs): {@code jmeter.ai.session.dir}.
     */
    public static final String DIR_PROPERTY = "jmeter.ai.session.dir";

    /** Property enabling auto-restore of the last session on panel open. */
    public static final String RESTORE_PROPERTY = "jmeter.ai.session.restore";

    /**
     * Optional cap on retained unpinned, non-archived sessions. {@code 0} or
     * negative means unlimited (default).
     */
    public static final String MAX_SESSIONS_PROPERTY = "jmeter.ai.session.max";

    /** Default retention: unlimited (0). */
    static final int DEFAULT_MAX_SESSIONS = 0;

    /** Soft-deleted sessions stay recoverable in {@code .trash/} for 30 days. */
    static final int TRASH_RETENTION_DAYS = 30;
    static final String TRASH_DIR_NAME = ".trash";

    private static final Logger log = LoggerFactory.getLogger(ConversationStore.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final DateTimeFormatter ID_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final Path dir;
    private final int maxSessions;

    public ConversationStore(Path dir) {
        this(dir, parseConfiguredMaxSessions());
    }

    ConversationStore(Path dir, int maxSessions) {
        this.dir = dir;
        this.maxSessions = Math.max(0, maxSessions);
    }

    private static int parseConfiguredMaxSessions() {
        String raw = System.getProperty(MAX_SESSIONS_PROPERTY);
        if (raw == null || raw.isBlank()) {
            return DEFAULT_MAX_SESSIONS;
        }
        try {
            return Math.max(0, Integer.parseInt(raw.trim()));
        } catch (NumberFormatException e) {
            return DEFAULT_MAX_SESSIONS;
        }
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

    Path trashDirectory() {
        return dir.resolve(TRASH_DIR_NAME);
    }

    public synchronized boolean hasAnySavedSessions() {
        if (!Files.isDirectory(dir)) {
            return false;
        }
        try (var stream = Files.list(dir)) {
            for (Path path : stream.filter(f -> Files.isRegularFile(f)
                    && f.getFileName().toString().endsWith(".json")).toList()) {
                try {
                    if (readSummary(path, false) != null) {
                        return true;
                    }
                } catch (Exception ignored) {
                    // Ignore corrupt or non-session JSON files when deciding onboarding visibility.
                }
            }
            return false;
        } catch (IOException e) {
            return false;
        }
    }

    /** Persists the session atomically and prunes if a positive max cap is configured. */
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
        return listSummariesIn(dir, false).stream()
                .sorted(Comparator.comparing(SessionSummary::pinned).reversed()
                        .thenComparing(Comparator.comparingLong(SessionSummary::updatedAt).reversed())
                        .thenComparing(Comparator.comparing(SessionSummary::id).reversed()))
                .toList();
    }

    /** Soft-deleted sessions recoverable from Trash, newest-deleted first. */
    public synchronized List<SessionSummary> listTrash() {
        purgeExpiredTrash();
        return listSummariesIn(trashDirectory(), true).stream()
                .sorted(Comparator.comparingLong(SessionSummary::deletedAt).reversed()
                        .thenComparing(Comparator.comparing(SessionSummary::id).reversed()))
                .toList();
    }

    private List<SessionSummary> listSummariesIn(Path directory, boolean trashed) {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        List<SessionSummary> summaries = new ArrayList<>();
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.filter(f -> Files.isRegularFile(f)
                    && f.getFileName().toString().endsWith(".json")).toList()) {
                try {
                    SessionSummary summary = readSummary(file, trashed);
                    if (summary != null) {
                        summaries.add(summary);
                    }
                } catch (Exception e) {
                    log.warn("Skipping unreadable session file {}", file);
                }
            }
        } catch (IOException e) {
            log.warn("Could not list sessions in {}", directory, e);
        }
        return summaries;
    }

    private static SessionSummary readSummary(Path file, boolean trashed) throws IOException {
        String fileName = file.getFileName().toString();
        String expectedId = fileName.substring(0, fileName.length() - ".json".length());
        if (!isValidSessionId(expectedId)) {
            return null;
        }
        long fileMtime = Files.getLastModifiedTime(file).toMillis();
        String id = "";
        long createdAt = 0L;
        long jsonUpdatedAt = 0L;
        String model = "";
        String title = "";
        boolean customTitle = false;
        boolean pinned = false;
        boolean archived = false;
        String testPlanKey = "";
        String testPlanName = "";
        List<ConversationSession.Turn> displayTurns = new ArrayList<>();
        List<String> attachmentNames = new ArrayList<>();
        int turnIndex = 0;

        try (JsonParser parser = MAPPER.getFactory().createParser(file.toFile())) {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                return null;
            }
            JsonToken token;
            while ((token = parser.nextToken()) != null && token != JsonToken.END_OBJECT) {
                if (token != JsonToken.FIELD_NAME) {
                    parser.skipChildren();
                    continue;
                }
                String field = parser.currentName();
                JsonToken valueToken = parser.nextToken();
                if (valueToken == null) {
                    break;
                }
                switch (field) {
                    case "id" -> id = readStringScalar(parser);
                    case "createdAt" -> createdAt = readLongScalar(parser);
                    case "updatedAt" -> jsonUpdatedAt = readLongScalar(parser);
                    case "model" -> model = readStringScalar(parser);
                    case "title" -> title = readStringScalar(parser);
                    case "customTitle" -> customTitle = readBooleanScalar(parser);
                    case "pinned" -> pinned = readBooleanScalar(parser);
                    case "archived" -> archived = readBooleanScalar(parser);
                    case "testPlanKey" -> testPlanKey = readStringScalar(parser);
                    case "testPlanName" -> testPlanName = readStringScalar(parser);
                    case "turns" -> {
                        if (valueToken == JsonToken.START_ARRAY) {
                            JsonToken elem;
                            while ((elem = parser.nextToken()) != null && elem != JsonToken.END_ARRAY) {
                                if (elem != JsonToken.START_OBJECT) {
                                    parser.skipChildren();
                                    continue;
                                }
                                String role = null;
                                String text = "";
                                long ts = 0L;
                                String marker = "";
                                JsonToken tfToken;
                                while ((tfToken = parser.nextToken()) != null && tfToken != JsonToken.END_OBJECT) {
                                    if (tfToken != JsonToken.FIELD_NAME) {
                                        parser.skipChildren();
                                        continue;
                                    }
                                    String tf = parser.currentName();
                                    if (parser.nextToken() == null) {
                                        break;
                                    }
                                    if ("role".equals(tf)) {
                                        role = readNullableStringScalar(parser);
                                    } else if ("text".equals(tf)) {
                                        text = readStringScalar(parser);
                                    } else if ("ts".equals(tf)) {
                                        ts = readLongScalar(parser);
                                    } else if ("undoMarker".equals(tf)) {
                                        marker = readStringScalar(parser);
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
                                if ("REVERTED_REQUEST".equals(marker)) {
                                    text = ConversationTracker.stripRevertedRequestPrefix(text);
                                }
                                displayTurns.add(new ConversationSession.Turn(role, text, ts));
                            }
                        } else {
                            parser.skipChildren();
                        }
                    }
                    case "attachments" -> {
                        // Skip large attachment content payloads; only capture fileNames for tags/fallback titling.
                        if (valueToken == JsonToken.START_ARRAY) {
                            JsonToken elem;
                            while ((elem = parser.nextToken()) != null && elem != JsonToken.END_ARRAY) {
                                if (elem == JsonToken.START_OBJECT) {
                                    JsonToken afToken;
                                    while ((afToken = parser.nextToken()) != null && afToken != JsonToken.END_OBJECT) {
                                        if (afToken != JsonToken.FIELD_NAME) {
                                            parser.skipChildren();
                                            continue;
                                        }
                                        String af = parser.currentName();
                                        if (parser.nextToken() == null) {
                                            break;
                                        }
                                        if ("fileName".equals(af)) {
                                            String name = readStringScalar(parser);
                                            if (!name.isBlank()) {
                                                attachmentNames.add(name);
                                            }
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
            if (resolvedTitle.isEmpty() && !attachmentNames.isEmpty()) {
                resolvedTitle = SessionTitleGenerator.fromFileName(attachmentNames.get(0));
            }
            if (resolvedTitle.isEmpty()) {
                resolvedTitle = SessionTitleGenerator.DEFAULT_TITLE;
            }
        }
        List<String> tags = SessionSummary.deriveWorkflowTags(displayTurns, attachmentNames);
        StringBuilder search = new StringBuilder();
        search.append(resolvedTitle).append(' ');
        if (testPlanName != null && !testPlanName.isBlank()) {
            search.append(testPlanName).append(' ');
        }
        for (String tag : tags) {
            search.append(tag).append(' ');
        }
        for (ConversationSession.Turn turn : displayTurns) {
            String stripped = AttachmentMarkerParser.stripMarkers(turn.text());
            if (!stripped.isBlank()) {
                search.append(stripped).append(' ');
            }
        }
        long effectiveUpdated = trashed ? (jsonUpdatedAt > 0 ? jsonUpdatedAt : createdAt) : fileMtime;
        long deletedAt = trashed ? fileMtime : 0L;
        return new SessionSummary(
                id, resolvedTitle, customTitle, pinned, archived,
                createdAt, effectiveUpdated, deletedAt, model, displayTurns.size(),
                testPlanKey, testPlanName, tags, search.toString());
    }

    private static String readStringScalar(JsonParser parser) throws IOException {
        JsonToken t = parser.currentToken();
        if (t == null) {
            return "";
        }
        if (t.isStructStart()) {
            parser.skipChildren();
            return "";
        }
        return parser.getValueAsString("");
    }

    private static String readNullableStringScalar(JsonParser parser) throws IOException {
        JsonToken t = parser.currentToken();
        if (t == null) {
            return null;
        }
        if (t.isStructStart()) {
            parser.skipChildren();
            return null;
        }
        return parser.getValueAsString(null);
    }

    private static long readLongScalar(JsonParser parser) throws IOException {
        JsonToken t = parser.currentToken();
        if (t == null) {
            return 0L;
        }
        if (t.isStructStart()) {
            parser.skipChildren();
            return 0L;
        }
        return parser.getValueAsLong(0L);
    }

    private static boolean readBooleanScalar(JsonParser parser) throws IOException {
        JsonToken t = parser.currentToken();
        if (t == null) {
            return false;
        }
        if (t.isStructStart()) {
            parser.skipChildren();
            return false;
        }
        return parser.getValueAsBoolean(false);
    }

    /** Updates the pinned flag of a persisted session without changing its recency timestamp. */
    public synchronized boolean setPinned(String id, boolean pinned) {
        boolean updated = updateMetadataPreservingTime(id, session -> session.withPinned(pinned));
        if (updated && !pinned) {
            prune(null);
        }
        return updated;
    }

    /** Marks a persisted session as Done/Archived or restores it to Active. */
    public synchronized boolean setArchived(String id, boolean archived) {
        boolean updated = updateMetadataPreservingTime(id, session -> session.withArchived(archived));
        if (updated && !archived) {
            // Never immediately prune the session the user just explicitly restored to Active.
            prune(id);
        }
        return updated;
    }

    /** Re-links a persisted session to a different JMeter test plan. */
    public synchronized boolean setTestPlan(String id, String testPlanKey, String testPlanName) {
        return updateMetadataPreservingTime(id, session -> session.withTestPlan(testPlanKey, testPlanName));
    }

    /** Renames a persisted session without changing its recency timestamp. */
    public synchronized boolean rename(String id, String newTitle) {
        if (newTitle == null || newTitle.isBlank()) {
            return false;
        }
        String trimmed = newTitle.trim();
        return updateMetadataPreservingTime(id, session -> session.withCustomTitle(trimmed));
    }

    /** Creates an independent forked copy of an existing session with a fresh id. */
    public synchronized Optional<ConversationSession> fork(String id) {
        Optional<ConversationSession> existing = load(id);
        if (existing.isEmpty() || existing.get().turns().isEmpty()) {
            return Optional.empty();
        }
        long now = System.currentTimeMillis();
        ConversationSession forked = existing.get().forkedCopy(newSessionId(), now);
        try {
            writeAtomic(forked, now);
            prune(forked.id());
            return Optional.of(forked);
        } catch (IOException e) {
            log.warn("Could not write forked session {} to {}", forked.id(), dir, e);
            return Optional.empty();
        }
    }

    /**
     * Soft-deletes a session by moving it to {@code .trash/} (recoverable for
     * {@value #TRASH_RETENTION_DAYS} days). Returns true when a file was moved.
     */
    public synchronized boolean delete(String id) {
        if (!isValidSessionId(id)) {
            return false;
        }
        Path source = dir.resolve(id + ".json");
        if (!Files.isRegularFile(source)) {
            return false;
        }
        try {
            purgeExpiredTrash();
            Path trashDir = trashDirectory();
            Files.createDirectories(trashDir);
            Path destination = trashDir.resolve(id + ".json");
            moveReplacing(source, destination);
            try {
                Files.setLastModifiedTime(destination, FileTime.fromMillis(System.currentTimeMillis()));
            } catch (IOException ignored) {
                // Best-effort deletion timestamp; purging ran before move so file stays safe
            }
            return true;
        } catch (IOException e) {
            log.warn("Could not move session {} to trash", id, e);
            return false;
        }
    }

    /** Restores a soft-deleted session from {@code .trash/} back to the active sessions directory. */
    public synchronized boolean restoreFromTrash(String id) {
        if (!isValidSessionId(id)) {
            return false;
        }
        purgeExpiredTrash();
        Path source = trashDirectory().resolve(id + ".json");
        if (!Files.isRegularFile(source)) {
            return false;
        }
        try {
            long persistedUpdatedAt = 0L;
            try {
                ConversationSession parsed = fromJson(MAPPER.readTree(source.toFile()));
                persistedUpdatedAt = parsed.updatedAt() > 0 ? parsed.updatedAt() : parsed.createdAt();
            } catch (Exception ignored) {
                // Fall back to existing file mtime if unreadable
            }
            Files.createDirectories(dir);
            Path destination = dir.resolve(id + ".json");
            moveReplacing(source, destination);
            if (persistedUpdatedAt > 0L) {
                try {
                    Files.setLastModifiedTime(destination, FileTime.fromMillis(persistedUpdatedAt));
                } catch (IOException ignored) {
                    // Best-effort mtime restoration
                }
            }
            // Protect the just-restored session so a tight retention cap never immediately deletes it.
            prune(id);
            return true;
        } catch (IOException e) {
            log.warn("Could not restore session {} from trash", id, e);
            return false;
        }
    }

    /** Permanently deletes a single session from {@code .trash/}. */
    public synchronized boolean deletePermanently(String id) {
        if (!isValidSessionId(id)) {
            return false;
        }
        try {
            return Files.deleteIfExists(trashDirectory().resolve(id + ".json"));
        } catch (IOException e) {
            log.warn("Could not permanently delete session {}", id, e);
            return false;
        }
    }

    /** Permanently deletes only the specified session IDs from {@code .trash/}. */
    public synchronized int deletePermanentlyAll(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        int deleted = 0;
        for (String id : ids) {
            if (deletePermanently(id)) {
                deleted++;
            }
        }
        return deleted;
    }

    /** Permanently deletes all sessions in {@code .trash/}. */
    public synchronized int emptyTrash() {
        Path trashDir = trashDirectory();
        if (!Files.isDirectory(trashDir)) {
            return 0;
        }
        int deleted = 0;
        try (Stream<Path> files = Files.list(trashDir)) {
            for (Path file : files.filter(f -> Files.isRegularFile(f)
                    && f.getFileName().toString().endsWith(".json")).toList()) {
                try {
                    if (Files.deleteIfExists(file)) {
                        deleted++;
                    }
                } catch (IOException e) {
                    log.warn("Could not delete trashed session {}", file, e);
                }
            }
        } catch (IOException e) {
            log.warn("Could not list trash directory {}", trashDir, e);
        }
        return deleted;
    }

    void purgeExpiredTrash() {
        Path trashDir = trashDirectory();
        if (!Files.isDirectory(trashDir)) {
            return;
        }
        long cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(TRASH_RETENTION_DAYS);
        try (Stream<Path> files = Files.list(trashDir)) {
            for (Path file : files.filter(f -> Files.isRegularFile(f)
                    && f.getFileName().toString().endsWith(".json")).toList()) {
                try {
                    if (Files.getLastModifiedTime(file).toMillis() < cutoff) {
                        Files.deleteIfExists(file);
                    }
                } catch (IOException e) {
                    log.debug("Could not purge expired trash file {}", file, e);
                }
            }
        } catch (IOException e) {
            log.debug("Could not scan trash directory {}", trashDir, e);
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
            FileTime previousMtime = Files.getLastModifiedTime(target);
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
            for (Path file : files.filter(f -> Files.isRegularFile(f)
                    && f.getFileName().toString().endsWith(".json")).toList()) {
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
     * When a positive {@code maxSessions} cap is configured, deletes the oldest
     * unpinned, non-archived sessions beyond the cap. Unlimited when {@code <= 0}.
     */
    private void prune() {
        prune(null);
    }

    private void prune(String protectedId) {
        if (maxSessions <= 0) {
            return;
        }
        List<SessionFile> prunable = loadAll().stream()
                .filter(f -> !f.session().pinned() && !f.session().archived())
                .toList();
        int toRemove = prunable.size() - maxSessions;
        int removed = 0;
        for (SessionFile candidate : prunable) {
            if (removed >= toRemove) {
                break;
            }
            if (protectedId != null && protectedId.equals(candidate.session().id())) {
                continue;
            }
            try {
                if (Files.deleteIfExists(candidate.path())) {
                    removed++;
                }
            } catch (IOException e) {
                log.warn("Could not prune session {}", candidate.session().id());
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
        if (session.archived()) {
            root.put("archived", true);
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
            if (turn.completed() != null) {
                node.put("completed", turn.completed());
            }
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
            String role = node.path("role").asText(turns.size() % 2 == 0 ? "user" : "assistant");
            String text = node.path("text").asText("");
            // Older versions saved suggestions whose closing tag lacked its last bracket.
            if ("assistant".equals(role) && !text.stripTrailing().endsWith(">")) {
                text = NextStep.parse(text).text();
            }
            turns.add(new ConversationSession.Turn(
                    role, text,
                    node.path("ts").asLong(0L),
                    switch (node.path("undoMarker").asText()) {
                        case "REVERTED_REQUEST" -> ConversationSession.UndoMarker.REVERTED_REQUEST;
                        case "UNDO_NOTE" -> ConversationSession.UndoMarker.UNDO_NOTE;
                        default -> ConversationSession.UndoMarker.NONE;
                    }, node.path("completed").isBoolean() ? node.get("completed").booleanValue() : null));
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
                root.path("archived").asBoolean(false),
                root.path("testPlanKey").asText(""),
                root.path("testPlanName").asText(""),
                turns, attachments);
    }
}
