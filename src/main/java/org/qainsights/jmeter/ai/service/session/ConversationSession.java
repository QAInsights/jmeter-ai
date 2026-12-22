package org.qainsights.jmeter.ai.service.session;

import java.util.ArrayList;
import java.util.List;

import org.qainsights.jmeter.ai.service.attach.Attachment;
import org.qainsights.jmeter.ai.service.prompts.NextStep;

/**
 * One chat conversation as a persistable value: the explicit user/assistant
 * turns, the model in
 * use, and snapshots of every attachment so restored sessions can re-resolve
 * {@code [file:<id>]} markers without the original files.
 */
public final class ConversationSession {

    public enum UndoMarker {
        NONE, REVERTED_REQUEST, UNDO_NOTE
    }

    /** Completion is unknown for legacy turns and is omitted for user prompts. */
    public record Turn(String role, String text, long timestamp, UndoMarker undoMarker, Boolean completed) {
        public Turn {
            if (undoMarker == null) {
                undoMarker = UndoMarker.NONE;
            }
        }

        public Turn(String role, String text, long timestamp) {
            this(role, text, timestamp, UndoMarker.NONE);
        }

        public Turn(String role, String text, long timestamp, UndoMarker undoMarker) {
            this(role, text, timestamp, undoMarker, null);
        }
    }

    /** The attachment data needed to re-register it after a restart. */
    public record AttachmentSnapshot(
            String id, String fileName, String mode, String content, boolean image, String mimeType) {

        public AttachmentSnapshot(String id, String fileName, String mode, String content) {
            this(id, fileName, mode, content, false, null);
        }

        static AttachmentSnapshot of(Attachment attachment) {
            if (attachment.isImage()) {
                return new AttachmentSnapshot(
                        attachment.getId(),
                        attachment.getFileName(),
                        "image",
                        attachment.getBase64Data(),
                        true,
                        attachment.getMimeType());
            }
            return new AttachmentSnapshot(
                    attachment.getId(),
                    attachment.getFileName(),
                    attachment.getMode().name().toLowerCase(java.util.Locale.ROOT),
                    // raw content, not prepared: preparation re-runs on restore
                    attachment.getRawContent(),
                    false,
                    null);
        }
    }

    private final String id;
    private final long createdAt;
    private final long updatedAt;
    private final String model;
    private final String title;
    private final boolean customTitle;
    private final boolean pinned;
    private final boolean archived;
    private final String testPlanKey;
    private final String testPlanName;
    private final List<Turn> turns;
    private final List<AttachmentSnapshot> attachments;

    public ConversationSession(String id, long createdAt, String model,
            List<Turn> turns, List<AttachmentSnapshot> attachments) {
        this(id, createdAt, createdAt, model, "", false, false, false, "", "", turns, attachments);
    }

    public ConversationSession(String id, long createdAt, long updatedAt, String model,
            String title, boolean customTitle, boolean pinned,
            String testPlanKey, String testPlanName,
            List<Turn> turns, List<AttachmentSnapshot> attachments) {
        this(id, createdAt, updatedAt, model, title, customTitle, pinned, false,
                testPlanKey, testPlanName, turns, attachments);
    }

    public ConversationSession(String id, long createdAt, long updatedAt, String model,
            String title, boolean customTitle, boolean pinned, boolean archived,
            String testPlanKey, String testPlanName,
            List<Turn> turns, List<AttachmentSnapshot> attachments) {
        this.id = id;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt > 0 ? updatedAt : createdAt;
        this.model = model == null ? "" : model;
        this.title = title == null ? "" : title.trim();
        this.customTitle = customTitle;
        this.pinned = pinned;
        this.archived = archived;
        this.testPlanKey = testPlanKey == null ? "" : testPlanKey.trim();
        this.testPlanName = testPlanName == null ? "" : testPlanName.trim();
        this.turns = turns == null ? List.of() : List.copyOf(turns);
        this.attachments = attachments == null ? List.of() : List.copyOf(attachments);
    }

    /**
     * Builds a session from the panel's flat history (alternating user/assistant
     * strings) with a parallel timestamp list.
     */
    public static ConversationSession fromHistory(String id, long createdAt, String model,
            List<String> history, List<Long> timestamps, List<Attachment> attachments) {
        List<Turn> turns = new ArrayList<>();
        for (int i = 0; i < history.size(); i++) {
            String role = i % 2 == 0 ? "user" : "assistant";
            long ts = timestamps != null && i < timestamps.size() ? timestamps.get(i) : 0L;
            turns.add(new Turn(role, history.get(i), ts));
        }
        return fromTurns(id, createdAt, model, turns, attachments);
    }

    static ConversationSession fromTurns(String id, long createdAt, String model,
            List<Turn> turns, List<Attachment> attachments) {
        return fromTurns(id, createdAt, createdAt, model, "", false, false, false, "", "", turns, attachments);
    }

    static ConversationSession fromTurns(String id, long createdAt, long updatedAt, String model,
            String title, boolean customTitle, boolean pinned, boolean archived,
            String testPlanKey, String testPlanName,
            List<Turn> turns, List<Attachment> attachments) {
        List<AttachmentSnapshot> snapshots = new ArrayList<>();
        if (attachments != null) {
            for (Attachment attachment : attachments) {
                snapshots.add(AttachmentSnapshot.of(attachment));
            }
        }
        return new ConversationSession(id, createdAt, updatedAt, model,
                title, customTitle, pinned, archived, testPlanKey, testPlanName, turns, snapshots);
    }

    /** Returns a copy of this session with updated pin state. */
    public ConversationSession withPinned(boolean newPinned) {
        return new ConversationSession(id, createdAt, updatedAt, model,
                title, customTitle, newPinned, archived, testPlanKey, testPlanName, turns, attachments);
    }

    /** Returns a copy of this session with updated archived (done) state. */
    public ConversationSession withArchived(boolean newArchived) {
        return new ConversationSession(id, createdAt, updatedAt, model,
                title, customTitle, newArchived ? false : pinned, newArchived,
                testPlanKey, testPlanName, turns, attachments);
    }

    /** Returns a copy of this session with a new user-edited title. */
    public ConversationSession withCustomTitle(String newTitle) {
        return new ConversationSession(id, createdAt, updatedAt, model,
                newTitle == null ? "" : newTitle.trim(), true, pinned, archived,
                testPlanKey, testPlanName, turns, attachments);
    }

    /** Returns a copy of this session linked to a different JMeter test plan. */
    public ConversationSession withTestPlan(String newPlanKey, String newPlanName) {
        return new ConversationSession(id, createdAt, updatedAt, model,
                title, customTitle, pinned, archived, newPlanKey, newPlanName, turns, attachments);
    }

    /** Creates an independent forked copy of this session with a new id. */
    public ConversationSession forkedCopy(String newId, long nowMillis) {
        String baseTitle = effectiveTitle();
        String forkTitle = baseTitle.endsWith(" (fork)") ? baseTitle : baseTitle + " (fork)";
        return new ConversationSession(newId, nowMillis, nowMillis, model,
                forkTitle, true, false, false, testPlanKey, testPlanName, turns, attachments);
    }

    /** The flat text history, in turn order. */
    public List<String> toHistory() {
        List<String> history = new ArrayList<>();
        for (Turn turn : turns) {
            history.add(turn.text());
        }
        return history;
    }

    /** Parallel-to-{@link #toHistory()} turn timestamps (0 when unknown). */
    public List<Long> turnTimestamps() {
        List<Long> times = new ArrayList<>();
        for (Turn turn : turns) {
            times.add(turn.timestamp());
        }
        return times;
    }

    public String id() {
        return id;
    }

    public long createdAt() {
        return createdAt;
    }

    public long updatedAt() {
        return updatedAt;
    }

    public String model() {
        return model;
    }

    public String title() {
        return title;
    }

    public boolean customTitle() {
        return customTitle;
    }

    /** Resolved display title: stored title if present, otherwise auto-derived from turns. */
    public String effectiveTitle() {
        if (!title.isEmpty()) {
            return title;
        }
        return SessionTitleGenerator.fromSession(this);
    }

    public boolean pinned() {
        return pinned;
    }

    public boolean archived() {
        return archived;
    }

    public String testPlanKey() {
        return testPlanKey;
    }

    public String testPlanName() {
        return testPlanName;
    }

    public List<Turn> turns() {
        return turns;
    }

    public List<Turn> displayTurns() {
        return turns.stream()
                .filter(turn -> turn.undoMarker() != UndoMarker.UNDO_NOTE)
                .map(turn -> {
                    // Hide truncated suggestions saved by older versions only in the display copy.
                    if ("assistant".equals(turn.role()) && turn.text() != null && !turn.text().stripTrailing().endsWith(">")) {
                        String answer = NextStep.parse(turn.text()).text();
                        if (!answer.equals(turn.text())) {
                            return new Turn(turn.role(), answer, turn.timestamp(), turn.undoMarker(), turn.completed());
                        }
                    }
                    if (turn.undoMarker() == UndoMarker.REVERTED_REQUEST && turn.text() != null) {
                        String stripped = ConversationTracker.stripRevertedRequestPrefix(turn.text());
                        if (!stripped.equals(turn.text())) {
                            return new Turn(turn.role(), stripped, turn.timestamp());
                        }
                    }
                    return turn;
                })
                .toList();
    }

    public List<AttachmentSnapshot> attachments() {
        return attachments;
    }
}
