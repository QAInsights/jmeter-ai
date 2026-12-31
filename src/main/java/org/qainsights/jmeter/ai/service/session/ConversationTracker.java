package org.qainsights.jmeter.ai.service.session;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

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

    static final String REVERTED_REQUEST_PREFIX = "[Reverted by user via Undo - do not reapply]\n\n";
    private static final String LEGACY_REVERTED_REQUEST_PREFIX =
            "[Reverted by user via Undo " + (char) 0x2014 + " do not reapply]\n\n";

    static String stripRevertedRequestPrefix(String text) {
        if (text == null) {
            return null;
        }
        if (text.startsWith(REVERTED_REQUEST_PREFIX)) {
            return text.substring(REVERTED_REQUEST_PREFIX.length());
        }
        if (text.startsWith(LEGACY_REVERTED_REQUEST_PREFIX)) {
            return text.substring(LEGACY_REVERTED_REQUEST_PREFIX.length());
        }
        return text;
    }
    static final String AGENT_UNDO_NOTE =
            "[The user undid the previous agent changes. The plan was restored to its pre-run state. "
                    + "Do not reapply the reverted changes unless the current user request explicitly asks for them.]";

    private final ConversationStore store;
    private final java.util.function.Supplier<TestPlanContext> testPlanSupplier;
    private final List<String> history = new ArrayList<>();
    private final List<String> roles = new ArrayList<>();
    private record TurnInfo(long timestamp, Boolean completed) {}
    private final List<TurnInfo> turnInfo = new ArrayList<>();
    private final List<UndoMarker> undoMarkers = new ArrayList<>();
    private String sessionId;
    private long createdAt;
    private String title = "";
    private boolean customTitle;
    private boolean pinned;
    private boolean archived;
    private String testPlanKey = "";
    private String testPlanName = "";
    private volatile Runnable onChange;

    public ConversationTracker(ConversationStore store) {
        this(store, TestPlanContext::current);
    }

    public ConversationTracker(ConversationStore store,
            java.util.function.Supplier<TestPlanContext> testPlanSupplier) {
        this.store = store;
        this.testPlanSupplier = testPlanSupplier != null ? testPlanSupplier : () -> TestPlanContext.NONE;
        resetSessionState();
    }

    /** Registers a callback invoked whenever the tracked session is saved, rotated, or adopted. */
    public void setOnChange(Runnable onChange) {
        this.onChange = onChange;
    }

    private void notifyChanged() {
        Runnable listener = this.onChange;
        if (listener != null) {
            listener.run();
        }
    }

    private void resetSessionState() {
        sessionId = ConversationStore.newSessionId();
        createdAt = System.currentTimeMillis();
        title = "";
        customTitle = false;
        pinned = false;
        archived = false;
        testPlanKey = "";
        testPlanName = "";
    }

    private TestPlanContext safeTestPlanContext() {
        TestPlanContext ctx = testPlanSupplier.get();
        return ctx == null ? TestPlanContext.NONE : ctx;
    }

    private void captureTestPlanIfNeededLocked(boolean firstTurn, TestPlanContext ctx) {
        if (!firstTurn && !testPlanKey.isEmpty() && !testPlanKey.startsWith("unsaved:")) {
            return;
        }
        if (firstTurn) {
            testPlanKey = ctx.key();
            testPlanName = ctx.displayName();
        } else if (ctx.isPresent() && (testPlanKey.isEmpty() || !ctx.key().startsWith("unsaved:"))) {
            testPlanKey = ctx.key();
            testPlanName = ctx.displayName();
        }
    }

    /** The id of the active session (changes on {@link #rotate}). */
    public synchronized String sessionId() {
        return sessionId;
    }

    /** The current title of the active session, or empty if untitled. */
    public synchronized String title() {
        return title;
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
    public void addTurn(String role, String entry, String model, List<Attachment> attachments) {
        addTurn(role, entry, model, attachments, null);
    }

    public void addTurn(String role, String entry, String model, List<Attachment> attachments, Boolean completed) {
        synchronized (this) {
            boolean firstTurn = history.isEmpty();
            history.add(entry);
            roles.add(role);
            turnInfo.add(new TurnInfo(System.currentTimeMillis(), completed));
            undoMarkers.add(UndoMarker.NONE);
            captureTestPlanIfNeededLocked(firstTurn, safeTestPlanContext());
            if (!customTitle && title.isEmpty() && "user".equals(role)) {
                String generated = SessionTitleGenerator.fromPrompt(entry);
                if (!generated.isEmpty()) {
                    title = generated;
                }
            }
            store.save(snapshotLocked(model, attachments));
        }
        notifyChanged();
    }

    public synchronized boolean lastTurnIsUser() {
        return !roles.isEmpty() && "user".equals(roles.get(roles.size() - 1));
    }

    /** Appends and saves a concurrent prompt before its response starts. */
    public int addConcurrentPrompt(String prompt, long sentAt, TestPlanContext plan, String model,
            List<Attachment> attachments) {
        int index;
        synchronized (this) {
            index = history.size();
            history.add(prompt);
            roles.add("user");
            turnInfo.add(new TurnInfo(sentAt, null));
            undoMarkers.add(UndoMarker.NONE);
            captureTestPlanIfNeededLocked(index == 0, plan);
            if (!customTitle && title.isEmpty()) {
                title = SessionTitleGenerator.fromPrompt(prompt);
            }
            store.save(snapshotLocked(model, attachments));
        }
        notifyChanged();
        return index;
    }

    /** Saves the response directly after its prompt, recognizing a first save of the same plan. */
    public void addConcurrentAnswer(int promptIndex, String answer, TestPlanContext planAtSend,
            TestPlanContext samePlanNow, String model, List<Attachment> attachments) {
        addConcurrentAnswer(promptIndex, answer, planAtSend, samePlanNow, model, attachments, null);
    }

    public void addConcurrentAnswer(int promptIndex, String answer, TestPlanContext planAtSend,
            TestPlanContext samePlanNow, String model, List<Attachment> attachments, Boolean completed) {
        synchronized (this) {
            int index = promptIndex + 1;
            history.add(index, answer);
            roles.add(index, "assistant");
            turnInfo.add(index, new TurnInfo(System.currentTimeMillis(), completed));
            undoMarkers.add(index, UndoMarker.NONE);
            if (testPlanKey.equals(planAtSend.key()) && samePlanNow.isPresent()
                    && !samePlanNow.key().startsWith("unsaved:")) {
                captureTestPlanIfNeededLocked(false, samePlanNow);
            }
            store.save(snapshotLocked(model, attachments));
        }
        notifyChanged();
    }

    public synchronized int currentUserTurnIndex() {
        return lastTurnIsUser() ? roles.size() - 1 : -1;
    }

    public void revertAgentRun(int requestIndex, String model, List<Attachment> attachments) {
        boolean changed;
        synchronized (this) {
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
            turnInfo.subList(replyIndex, nextRequest).clear();
            undoMarkers.subList(replyIndex, nextRequest).clear();
            history.add(replyIndex, AGENT_UNDO_NOTE);
            roles.add(replyIndex, "assistant");
            turnInfo.add(replyIndex, new TurnInfo(System.currentTimeMillis(), null));
            undoMarkers.add(replyIndex, UndoMarker.UNDO_NOTE);
            store.save(snapshotLocked(model, attachments));
            changed = true;
        }
        if (changed) {
            notifyChanged();
        }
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
        return providerHistory(omitLatest, Set.of(), omitLatest);
    }

    /** History before a new concurrent prompt, excluding only requests that are still in progress. */
    public synchronized List<String> historyBeforeConcurrentPrompt(boolean omitSerialPrompt, Set<Integer> pendingPrompts) {
        return providerHistory(omitSerialPrompt, pendingPrompts, true);
    }

    private List<String> providerHistory(boolean omitLatest, Set<Integer> pendingPrompts, boolean padUnanswered) {
        List<String> turns = new ArrayList<>();
        int limit = omitLatest ? history.size() - 1 : history.size();
        for (int i = 0; i < limit; i++) {
            if (pendingPrompts.contains(i)) {
                continue;
            }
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
        if (padUnanswered && turns.size() % 2 != 0) {
            turns.add(org.qainsights.jmeter.ai.service.HistoryWindow.FAILED_REPLY);
        }
        return turns;
    }

    /** A consistent snapshot of the session as it stands now. */
    public synchronized ConversationSession snapshot(String model, List<Attachment> attachments) {
        return snapshotLocked(model, attachments);
    }

    /** Saves the current session explicitly (no-op when empty). */
    public void save(String model, List<Attachment> attachments) {
        boolean saved;
        synchronized (this) {
            saved = !history.isEmpty();
            if (saved) {
                store.save(snapshotLocked(model, attachments));
            }
        }
        if (saved) {
            notifyChanged();
        }
    }

    /**
     * Archives the current session (its file is already on disk via autosave,
     * but we save once more for the final state) and starts a fresh, empty
     * session with a new id.
     */
    public void rotate(String model, List<Attachment> attachments) {
        synchronized (this) {
            if (!history.isEmpty()) {
                store.save(snapshotLocked(model, attachments));
            }
            history.clear();
            roles.clear();
            turnInfo.clear();
            undoMarkers.clear();
            resetSessionState();
        }
        notifyChanged();
    }

    /** Discards the current session without saving it and starts a fresh empty session (used after deleting active session). */
    public void discardAndRotate() {
        synchronized (this) {
            history.clear();
            roles.clear();
            turnInfo.clear();
            undoMarkers.clear();
            resetSessionState();
        }
        notifyChanged();
    }

    /** Adopts a session loaded from the store (id, metadata, history, timestamps). */
    public void adopt(ConversationSession session) {
        synchronized (this) {
            sessionId = session.id();
            createdAt = session.createdAt();
            title = session.title();
            customTitle = session.customTitle();
            if (!customTitle && title.isEmpty() && !session.turns().isEmpty()) {
                title = SessionTitleGenerator.fromSession(session);
            }
            pinned = session.pinned();
            archived = session.archived();
            testPlanKey = session.testPlanKey();
            testPlanName = session.testPlanName();
            history.clear();
            history.addAll(session.toHistory());
            roles.clear();
            session.turns().forEach(turn -> roles.add(turn.role()));
            turnInfo.clear();
            session.turns().forEach(turn -> turnInfo.add(new TurnInfo(turn.timestamp(), turn.completed())));
            undoMarkers.clear();
            session.turns().forEach(turn -> undoMarkers.add(turn.undoMarker()));
        }
        notifyChanged();
    }

    /** Keeps in-memory metadata in sync when the user renames the currently active session in the sidebar. */
    public synchronized void syncTitleIfActive(String id, String newTitle) {
        if (sessionId.equals(id) && newTitle != null && !newTitle.isBlank()) {
            title = newTitle.trim();
            customTitle = true;
        }
    }

    /** Keeps in-memory metadata in sync when the user pins/unpins the currently active session in the sidebar. */
    public synchronized void syncPinnedIfActive(String id, boolean newPinned) {
        if (sessionId.equals(id)) {
            pinned = newPinned;
        }
    }

    /** Keeps in-memory metadata in sync when the user archives/unarchives the currently active session. */
    public synchronized void syncArchivedIfActive(String id, boolean newArchived) {
        if (sessionId.equals(id)) {
            archived = newArchived;
            if (newArchived) {
                pinned = false;
            }
        }
    }

    /** Keeps in-memory metadata in sync when the user re-links the active session to a test plan. */
    public synchronized void syncTestPlanIfActive(String id, String key, String displayName) {
        if (sessionId.equals(id)) {
            testPlanKey = key == null ? "" : key.trim();
            testPlanName = displayName == null ? "" : displayName.trim();
        }
    }

    private ConversationSession snapshotLocked(String model, List<Attachment> attachments) {
        List<ConversationSession.Turn> turns = new ArrayList<>(history.size());
        for (int i = 0; i < history.size(); i++) {
            TurnInfo info = turnInfo.get(i);
            turns.add(new ConversationSession.Turn(roles.get(i), history.get(i), info.timestamp(),
                    undoMarkers.get(i), info.completed()));
        }
        return ConversationSession.fromTurns(sessionId, createdAt, System.currentTimeMillis(),
                model, title, customTitle, pinned, archived, testPlanKey, testPlanName, turns, attachments);
    }
}
