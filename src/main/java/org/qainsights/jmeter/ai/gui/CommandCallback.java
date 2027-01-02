package org.qainsights.jmeter.ai.gui;

import org.apache.jmeter.gui.GuiPackage;
import org.qainsights.jmeter.ai.agent.AgentRequestRouter;
import org.qainsights.jmeter.ai.agent.AgentReviewMode;
import org.qainsights.jmeter.ai.agent.TriageNotice;
import org.qainsights.jmeter.ai.fix.FixResult;
import org.qainsights.jmeter.ai.service.AiService;
import java.awt.Component;
import java.util.function.BooleanSupplier;

import java.util.List;

/**
 * Callback interface implemented by AiChatPanel so that CommandDispatcher can
 * trigger UI updates and access shared state without holding a direct reference
 * to the panel itself.
 */
public interface CommandCallback {
    default Component dialogParent() {
        GuiPackage gui = GuiPackage.getInstance();
        return gui == null ? null : gui.getMainFrame();
    }

    // --- UI state ---

    void setInputEnabled(boolean enabled);

    default void requestFinished(boolean successful) {
    }

    default boolean skipRecording() {
        return false;
    }

    void clearMessageField();

    void appendUserMessage(String message);

    default void onUserSubmission(String displayMessage) {
    }

    default void onRetryableChat(String displayMessage, String modelMessage) {
    }

    void appendLoadingIndicator();

    void removeLoadingIndicator();

    void processAiResponse(String response);

    default void processAiResponse(String response, boolean completed) {
        processAiResponse(response);
    }

    default void appendAskReadOnlyNotice(String message, Runnable switchToAct) {
        processAiResponse(message);
    }

    default void switchToActAndResend(String displayMessage, String modelMessage) {
    }

    void appendRedMessage(String message);

    // --- Streaming UI control ---

    void showStopButton();

    void hideStopButton();

    /** Registers what the Stop button runs for a request that is not a plain streaming chat. */
    default void setCancelHandle(Runnable cancelHandle) {
    }

    void appendStreamToken(String token);

    void onStreamComplete(String fullResponse);

    /** Finish rendering an Agent failure that was replayed as stream tokens. */
    default void onStreamIncomplete(String fullResponse) {
        onStreamComplete(fullResponse);
    }

    void onStreamError(String logMessage, Exception e, String userMessage);

    default void onStreamError(String logMessage, Exception e, String userMessage, String failedModel) {
        onStreamError(logMessage, e, userMessage);
    }

    Runnable getAiStreamResponse(String message, java.util.function.Consumer<String> tokenConsumer, Runnable onComplete, java.util.function.Consumer<Exception> onError);

    /**
     * Appends a streamed reasoning (thinking) token to the transcript's
     * thinking card. Default ignores reasoning; the chat panel routes it into
     * the collapsible thoughts card (plain chat streaming and agent mode).
     */
    default void appendReasoningToken(String token) {
        // no reasoning display by default
    }

    /**
     * Resolves {@code [file:<id>]} attachment markers in conversation turns to
     * their prepared content (used when seeding the agent with prior turns).
     * Default returns the turns unchanged.
     */
    default List<String> resolveAttachmentMarkers(List<String> turns) {
        return turns;
    }

    /**
     * The parsed OpenAPI/Swagger document or HAR recording attached under {@code fileName},
     * or null when there is none. Default has no attachments.
     */
    default org.qainsights.jmeter.ai.service.apiimport.ApiSource findAttachedApiSource(String fileName) {
        return null;
    }

    // --- Shared data ---

    String getSelectedModel();

    default String resolveAgentCapableModel() {
        return getSelectedModel();
    }

    default boolean isAgentModeSelected() {
        return false;
    }

    default AgentReviewMode getAgentReviewMode() {
        return AgentReviewMode.configured();
    }

    default void appendPlanReview(PlanReviewCard card) {
        card.rejectUnavailable();
    }

    default void appendQuestionCard(QuestionCard card) {
        card.unavailable();
    }

    default boolean canUndoPlanReview() {
        return false;
    }

    List<String> getConversationHistory();

    default List<String> getPriorProviderHistory() {
        List<String> history = getConversationHistory();
        return history.isEmpty() ? List.of() : history.subList(0, history.size() - 1);
    }

    default String getAgentUndoReminder() {
        return "";
    }

    void addUserToConversationHistory(String entry);

    void addToConversationHistory(String entry);

    default void addToConversationHistory(String entry, boolean completed) {
        addToConversationHistory(entry);
    }

    // --- Service resolution ---

    String getAiResponse(String message, String model);

    AiService resolveAiService(String selectedModel);

    default AiService resolveCommandAiService(String selectedModel) {
        return resolveAiService(selectedModel);
    }

    String getCurrentElementInfo();

    // --- Command-type tracking ---

    void setLastCommandType(String type);

    // --- Chat display ---

    void appendMessageToChat(String message);

    /**
     * Appends an agent tool-activity status line (tool call start/finish).
     * Default renders it as a plain chat message; implementations may style
     * it as de-emphasized background activity instead.
     */
    default void appendToolActivity(String message) {
        appendMessageToChat(message);
    }

    default void appendJevRoute(AgentRequestRouter.Notice notice, String modelId) {
    }

    /**
     * Appends a Jev failure-triage card after {@code get_test_results} reported
     * failures. Default no-op for implementations without a styled transcript.
     */
    default void appendJevTriage(TriageNotice notice, String modelId) {
    }

    default void appendFixResult(FixResult result, Runnable undo, Runnable saveAs) {
    }

    default void appendFixResult(FixResult result, Runnable undo, Runnable saveAs, Runnable keep) {
        appendFixResult(result, undo, saveAs);
    }

    default void appendFixResult(FixResult result, BooleanSupplier undo, Runnable saveAs, Runnable keep) {
        appendFixResult(result, (Runnable) () -> undo.getAsBoolean(), saveAs, keep);
    }

    default void appendFixResult(FixResult result, BooleanSupplier undo, Runnable saveAs, Runnable keep,
                                 Runnable connectProvider) {
        appendFixResult(result, undo, saveAs, keep);
        if (connectProvider != null && result != null && result.offerConnectProvider()) {
            appendConnectProviderAction(connectProvider);
        }
    }

    default void appendConnectProviderAction(Runnable connectProvider) {
    }

    /** Offers another try after a failed first run, beside connecting a provider when that can help. */
    default void appendFirstRunRecovery(Runnable tryAgain, Runnable connectProvider) {
    }

    default void offerMakeItPass() {
    }

    /**
     * Opens an agent-undo scope. Implementations that display an undo footer must override this
     * and invalidate all earlier scope predicates when a new scope starts.
     */
    default BooleanSupplier beginAgentUndoScope() {
        return () -> true;
    }

    /**
     * Offers undo and takes ownership of the backup. Run {@code releaseBackup} exactly once
     * on successful undo, when the footer is discarded or superseded, or immediately if no
     * footer is offered. An unsuccessful undo leaves the backup available for retry.
     */
    default void appendAgentUndoFooter(String summary, BooleanSupplier undoAction, Runnable releaseBackup) {
        releaseBackup.run();
    }

    default void appendAgentRunSummary(int changes, String summary, BooleanSupplier undoAction,
                                       Runnable releaseBackup) {
        appendAgentUndoFooter(summary, undoAction, releaseBackup);
    }

    void appendErrorMessageToChat(String context, Exception e);

    // --- Worker callbacks ---

    void onWorkerSuccess(String response);

    default void onCommandRejected(String response) {
        onWorkerSuccess(response);
    }

    void onWorkerError(String logMessage, Exception e, String userMessage);

    default void onWorkerError(String logMessage, Exception e, String userMessage, String failedModel) {
        onWorkerError(logMessage, e, userMessage);
    }
}
