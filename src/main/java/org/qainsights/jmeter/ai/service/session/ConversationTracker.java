package org.qainsights.jmeter.ai.service.session;

import java.util.ArrayList;
import java.util.List;

import org.qainsights.jmeter.ai.service.attach.Attachment;
import org.qainsights.jmeter.ai.service.session.ConversationSession.UndoMarker;

/**
 * Owns the live conversation state for the chat panel - the message history,
 * per-turn roles and timestamps, and the current session id -
 * and autosaves through a {@link ConversationStore} after every turn.
 * <p>
 * Extracted from {@code AiChatPanel} so all history mutation + snapshotting is
 * confined behind one lock: turns arrive from the EDT (user sends) and from
 * stream-completion worker threads (assistant replies), and an unsynchronized
 * ArrayList could be snapshotted mid-mutation. All public methods that touch
 * state are synchronized.
 * <p>
 * Legacy contract preserved: {@link #history()} returns the live internal list
 * because {@code CommandDispatcher} mutates it in place (e.g. rewriting the
 * last entry for {@code @this}). Callers that only read should prefer
 * {@link #historyCopy()}.
 */
public final class ConversationTracker {

    static final String REVERTED_REQUEST_PREFIX = "[Reverted by user via Undo — do not reapply]\n\n";
    static final String AGENT_UNDO_NOTE =
            "[The user undid the previous agent changes. The plan was restored to its pre-run state. "
                    + "Do not reapply the reverted changes unless the current user request explicitly asks for them.]";

    private final ConversationStore store;
    private final List<String> history = new ArrayList<>();
    private final List<String> roles = new ArrayList<>();
    private final List<Long> timestamps = new ArrayList<>();
    private final List<UndoMarker> undoMarkers = new ArrayList<>();
    private String sessionId;
    private long createdAt;

    public ConversationTracker(ConversationStore store) {
        this.store = store;
        resetSessionState();
    }

    private void resetSessionState() {
        sessionId = ConversationStore.newSessionId();
        createdAt = System.currentTimeMillis();
    }

    /** The id of the active session (changes on {@link #rotate}). */
    public synchronized String sessionId() {
        return sessionId;
    }

    /** The live history list (legacy contract - see class javadoc). */
    public List<String> history() {
        return history;
    }

    /** A consistent snapshot of the current history. */
    public synchronized List<String> historyCopy() {
        return new ArrayList<>(history);
    }

    /** Appends a turn and autosaves the session. */
    public synchronized void addTurn(String role, String entry, String model, List<Attachment> attachments) {
        history.add(entry);
        roles.add(role);
        timestamps.add(System.currentTimeMillis());
        undoMarkers.add(UndoMarker.NONE);
        store.save(snapshotLocked(model, attachments));
    }

    public synchronized boolean lastTurnIsUser() {
        return !roles.isEmpty() && "user".equals(roles.get(roles.size() - 1));
    }

    public synchronized int currentUserTurnIndex() {
        return lastTurnIsUser() ? roles.size() - 1 : -1;
    }

    public synchronized void revertAgentRun(int requestIndex, String model, List<Attachment> attachments) {
        if (requestIndex < 0 || requestIndex >= roles.size() || !"user".equals(roles.get(requestIndex))) {
            return;
        }
        int replyIndex = requestIndex + 1;
        int nextRequest = replyIndex;
        while (nextRequest < roles.size() && !"user".equals(roles.get(nextRequest))) {
            nextRequest++;
        }
        history.set(requestIndex, REVERTED_REQUEST_PREFIX + history.get(requestIndex));
        undoMarkers.set(requestIndex, UndoMarker.REVERTED_REQUEST);
        history.subList(replyIndex, nextRequest).clear();
        roles.subList(replyIndex, nextRequest).clear();
        timestamps.subList(replyIndex, nextRequest).clear();
        undoMarkers.subList(replyIndex, nextRequest).clear();
        history.add(replyIndex, AGENT_UNDO_NOTE);
        roles.add(replyIndex, "assistant");
        timestamps.add(replyIndex, System.currentTimeMillis());
        undoMarkers.add(replyIndex, UndoMarker.UNDO_NOTE);
        store.save(snapshotLocked(model, attachments));
    }

    public synchronized String agentUndoReminder() {
        for (int i = roles.size() - 1; i >= 0; i--) {
            if (undoMarkers.get(i) == UndoMarker.UNDO_NOTE) {
                return AGENT_UNDO_NOTE;
            }
        }
        return "";
    }

    /** Projects explicit roles onto the alternating format expected by providers. */
    public synchronized List<String> providerHistory(boolean omitLatest) {
        List<String> turns = new ArrayList<>();
        int limit = omitLatest ? history.size() - 1 : history.size();
        for (int i = 0; i < limit; i++) {
            boolean user = "user".equals(roles.get(i));
            if (user && turns.size() % 2 != 0) {
                turns.add(org.qainsights.jmeter.ai.service.HistoryWindow.FAILED_REPLY);
            } else if (!user && turns.size() % 2 == 0) {
                if (!turns.isEmpty()) {
                    int previous = turns.size() - 1;
                    turns.set(previous, turns.get(previous) + "\n\n" + history.get(i));
                }
                continue;
            }
            turns.add(history.get(i));
        }
        if (omitLatest && turns.size() % 2 != 0) {
            turns.add(org.qainsights.jmeter.ai.service.HistoryWindow.FAILED_REPLY);
        }
        return turns;
    }

    /** A consistent snapshot of the session as it stands now. */
    public synchronized ConversationSession snapshot(String model, List<Attachment> attachments) {
        return snapshotLocked(model, attachments);
    }

    /** Saves the current session explicitly (no-op when empty). */
    public synchronized void save(String model, List<Attachment> attachments) {
        store.save(snapshotLocked(model, attachments));
    }

    /**
     * Archives the current session (its file is already on disk via autosave,
     * but we save once more for the final state) and starts a fresh, empty
     * session with a new id.
     */
    public synchronized void rotate(String model, List<Attachment> attachments) {
        save(model, attachments);
        history.clear();
        roles.clear();
        timestamps.clear();
        undoMarkers.clear();
        resetSessionState();
    }

    /** Adopts a session loaded from the store (id, history, timestamps). */
    public synchronized void adopt(ConversationSession session) {
        sessionId = session.id();
        createdAt = session.createdAt();
        history.clear();
        history.addAll(session.toHistory());
        roles.clear();
        session.turns().forEach(turn -> roles.add(turn.role()));
        timestamps.clear();
        timestamps.addAll(session.turnTimestamps());
        undoMarkers.clear();
        session.turns().forEach(turn -> undoMarkers.add(turn.undoMarker()));
    }

    private ConversationSession snapshotLocked(String model, List<Attachment> attachments) {
        List<ConversationSession.Turn> turns = new ArrayList<>(history.size());
        for (int i = 0; i < history.size(); i++) {
            turns.add(new ConversationSession.Turn(roles.get(i), history.get(i), timestamps.get(i),
                    undoMarkers.get(i)));
        }
        return ConversationSession.fromTurns(sessionId, createdAt, model, turns, attachments);
    }
}
