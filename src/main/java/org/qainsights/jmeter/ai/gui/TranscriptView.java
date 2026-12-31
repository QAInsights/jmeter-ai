package org.qainsights.jmeter.ai.gui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import org.qainsights.jmeter.ai.agent.AgentRequestRouter;
import org.qainsights.jmeter.ai.agent.TriageNotice;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.smoke.SmokeRunSnapshot;

/**
 * The chat transcript as a vertical list of message cards, replacing the
 * single-JTextPane document model. Each message is a {@link MessageCard}
 * (bubble for the user, flat full-width for the assistant), agent tool calls
 * collect inside a collapsible {@link ToolActivityGroup}, and system lines
 * (errors, cancellations) render as small colored notes.
 * <p>
 * Streaming works per-card: tokens append raw text to the current assistant
 * card, and {@link #completeStream(String)} re-renders that card with full
 * markdown - no fragile document-offset bookkeeping. All methods must be
 * called on the EDT (callers already route through runOnEdt/invokeLater).
 */
class TranscriptView extends JPanel implements javax.swing.Scrollable {

    private final MessageProcessor messageProcessor = new MessageProcessor();
    private final List<MessageCard> cards = new ArrayList<>();
    private final List<JevRouteCard> routeCards = new ArrayList<>();
    private final List<JevTriageCard> triageCards = new ArrayList<>();
    private final Component glue = Box.createVerticalGlue();

    private Font baseFont;
    private MessageCard streamingCard;
    private ToolActivityGroup activityGroup;
    private final ThinkingIcon.Rotation thinkingStyles = new ThinkingIcon.Rotation();
    private ThinkingRow thinkingRow;
    private ThinkingCard thinkingCard;
    private java.util.function.Function<String, org.qainsights.jmeter.ai.service.attach.Attachment> attachmentLookup;
    private java.util.function.Consumer<String> savePromptHandler;
    private java.util.function.Consumer<String> editPromptHandler;
    private Runnable retryHandler;
    private java.util.function.Supplier<String> assistantMetadataSupplier;
    private WelcomePanel welcomePanel;
    private Consumer<WelcomeUseCaseGrid.UseCase> welcomeUseCaseHandler;
    private Consumer<FollowUpChipsPanel.Suggestion> followUpHandler;
    private QuickReplyStore.Settings quickReplies = QuickReplyStore.Settings.DEFAULTS;
    private BiConsumer<String, Boolean> quickReplyHandler;
    private FollowUpChipsPanel followUpChipsPanel;
    private Consumer<String> nextStepSink;
    private List<String> nextSteps = List.of();
    private javax.swing.JLabel inlineNotice;
    private final javax.swing.Timer timestampTimer;

    TranscriptView(Font baseFont) {
        this.baseFont = baseFont;
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(
                UiTokens.SPACE_2, UiTokens.SPACE_1, UiTokens.SPACE_2, UiTokens.SPACE_1));
        add(glue);
        timestampTimer = new javax.swing.Timer(30_000, e -> refreshRelativeTimestamps());
        addComponentListener(new java.awt.event.ComponentAdapter() {
            private int lastWidth = -1;

            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                int width = getWidth();
                if (width > 0 && width != lastWidth) {
                    lastWidth = width;
                    boolean hasResultCard = false;
                    for (Component child : getComponents()) {
                        if (child instanceof FixResultCard || child instanceof SmokeRunCard) {
                            child.revalidate();
                            hasResultCard = true;
                        }
                    }
                    if (hasResultCard) {
                        revalidate();
                        repaint();
                    }
                }
            }
        });
    }

    @Override
    public void addNotify() {
        super.addNotify();
        timestampTimer.start();
    }

    @Override
    public void removeNotify() {
        timestampTimer.stop();
        super.removeNotify();
    }

    private void refreshRelativeTimestamps() {
        for (MessageCard card : cards) {
            card.refreshRelativeTimestamp();
        }
    }

    // --- Messages -----------------------------------------------------------

    void setWelcomeUseCaseHandler(Consumer<WelcomeUseCaseGrid.UseCase> handler) {
        this.welcomeUseCaseHandler = handler;
    }

    /** Receives the message to offer in the chat input after a reply, or null to withdraw it. */
    void setNextStepSink(Consumer<String> sink) {
        this.nextStepSink = sink;
    }

    /** The next messages the model suggested for the reply about to be shown, most likely first. */
    void setNextSteps(List<String> suggestions) {
        this.nextSteps = suggestions == null ? List.of() : List.copyOf(suggestions);
    }

    /** Offers one next message directly, for replies that show no follow-up chips. */
    void offerNextStep(String suggestion) {
        if (nextStepSink != null) {
            nextStepSink.accept(suggestion);
        }
    }

    void setFollowUpHandler(Consumer<FollowUpChipsPanel.Suggestion> handler) {
        this.followUpHandler = handler;
    }

    void setQuickReplies(QuickReplyStore.Settings settings, BiConsumer<String, Boolean> handler) {
        quickReplies = settings;
        quickReplyHandler = handler;
        for (MessageCard card : cards) {
            if (card.actionsBar().hasQuickReplies()) {
                offerQuickReplies(card);
            }
        }
    }

    private void offerQuickReplies(MessageCard card) {
        if (quickReplyHandler == null || card.getText().isBlank()) {
            return;
        }
        card.setQuickReplies(new QuickReplyStrip(quickReplies,
                reply -> !cards.isEmpty() && cards.get(cards.size() - 1) == card
                        ? reply.message() : reply.forEarlierAnswer(card.getText()),
                quickReplyHandler, baseFont));
    }

    FollowUpChipsPanel followUpChipsPanel() {
        return followUpChipsPanel;
    }

    void showWelcome(String markdown) {
        showWelcome(markdown, null, List.of(), null);
    }

    void showWelcome(String markdown, Runnable connect,
                     List<WelcomeCardSpec> cards, Consumer<WelcomeCardSpec> onCardClick) {
        showWelcome(markdown, connect, cards, onCardClick, null);
    }

    void showWelcome(String markdown, Runnable connect,
                     List<WelcomeCardSpec> cards, Consumer<WelcomeCardSpec> onCardClick,
                     FirstRunWizardCard wizardCard) {
        dismissWelcome();
        welcomePanel = new WelcomePanel(markdown, baseFont, connect, cards, onCardClick,
                welcomeUseCaseHandler, wizardCard);
        welcomePanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        insertBeforeGlue(welcomePanel);
        firePropertyChange("welcomeShowing", false, true);
    }

    WelcomePanel welcomePanel() {
        return welcomePanel;
    }

    boolean isWelcomeShowing() {
        return welcomePanel != null;
    }

    private void dismissWelcome() {
        if (welcomePanel == null) {
            return;
        }
        remove(welcomePanel);
        welcomePanel = null;
        firePropertyChange("welcomeShowing", true, false);
        revalidate();
        repaint();
    }

    /** Registers the attachment lookup used to render file chips in user bubbles. */
    void setAttachmentLookup(
            java.util.function.Function<String, org.qainsights.jmeter.ai.service.attach.Attachment> lookup) {
        this.attachmentLookup = lookup;
    }

    /** Registers the handler behind the user cards' "Save prompt" button. */
    void setSavePromptHandler(java.util.function.Consumer<String> handler) {
        this.savePromptHandler = handler;
    }

    void setEditPromptHandler(java.util.function.Consumer<String> handler) {
        this.editPromptHandler = handler;
    }

    void setRetryHandler(Runnable handler) {
        this.retryHandler = handler;
        if (handler == null) {
            attachRetryToLatestAssistant(null);
        }
    }

    void setAssistantMetadataSupplier(java.util.function.Supplier<String> supplier) {
        this.assistantMetadataSupplier = supplier;
    }

    /** Shows a one-line inline confirmation banner without dismissing the welcome panel. */
    void showInlineNotice(String text) {
        dismissInlineNotice();
        if (text == null || text.isBlank()) {
            return;
        }
        javax.swing.JLabel notice = new javax.swing.JLabel("\u2713 " + text);
        inlineNotice = notice;
        styleInlineNotice(notice);
        inlineNotice.setAlignmentX(Component.LEFT_ALIGNMENT);
        inlineNotice.setMaximumSize(new Dimension(Integer.MAX_VALUE, inlineNotice.getPreferredSize().height));
        insertBeforeGlue(inlineNotice);
        relayout(inlineNotice);
        javax.swing.SwingUtilities.invokeLater(() -> {
            if (inlineNotice == notice) {
                notice.scrollRectToVisible(new java.awt.Rectangle(notice.getBounds()));
            }
        });
    }

    private void dismissInlineNotice() {
        if (inlineNotice != null) {
            remove(inlineNotice);
            inlineNotice = null;
            revalidate();
            repaint();
        }
    }

    /** Adds a user message bubble (plain text, no markdown parsing). */
    void addUserMessage(String text) {
        dismissInlineNotice();
        dismissFollowUpChips();
        finishActivityIfRunning();
        MessageCard card = new MessageCard(
            MessageCard.Role.USER, baseFont, messageProcessor
        );
        card.setAttachmentLookup(attachmentLookup);
        card.setSavePromptHandler(savePromptHandler);
        card.setEditHandler(editPromptHandler);
        card.setTimestamp(java.time.Instant.now(), null);
        card.setPlainContent(text);
        addCard(card);
        if (javax.swing.SwingUtilities.getAncestorOfClass(TranscriptScrollContainer.class, this)
                instanceof TranscriptScrollContainer container) {
            container.scrollToBottom();
        }
    }

    /** Adds a complete assistant message (markdown-rendered). */
    void addAssistantMessage(String markdown) {
        addAssistantMessage(markdown, true);
    }

    void restoreAssistantMessage(String markdown) {
        // Older sessions lack an explicit completion status.
        boolean completed = AiChatPanel.isSuccessfulResponse(markdown)
                && !AiChatPanel.STOPPED_REPLY.equals(markdown)
                && !org.qainsights.jmeter.ai.service.HistoryWindow.FAILED_REPLY.equals(markdown)
                && !markdown.startsWith("Recording failed");
        addAssistantMessage(markdown, completed);
    }

    void addAssistantMessage(String markdown, boolean accepted) {
        finishActivityIfRunning();
        MessageCard card = new MessageCard(
            MessageCard.Role.ASSISTANT, baseFont, messageProcessor
        );
        card.setTimestamp(java.time.Instant.now(), assistantMetadataPrefix());
        card.setMarkdownContent(markdown);
        if (accepted) {
            offerQuickReplies(card);
        }
        addCard(card);
        attachRetryToLatestAssistant(card);
        showFollowUpChips(markdown);
    }

    DsButton addAskReadOnlyNotice(String message, Runnable switchToAct) {
        finishActivityIfRunning();
        MessageCard card = new MessageCard(
                MessageCard.Role.ASSISTANT, baseFont, messageProcessor);
        card.setTimestamp(java.time.Instant.now(), assistantMetadataPrefix());
        card.setPlainContent(message);
        DsButton button = switchToAct == null
                ? null
                : card.addPrimaryAction("Switch to Agent mode and send", switchToAct);
        addCard(card);
        attachRetryToLatestAssistant(null);
        if (javax.swing.SwingUtilities.getAncestorOfClass(TranscriptScrollContainer.class, this)
                instanceof TranscriptScrollContainer container) {
            container.scrollToBottom();
        }
        return button;
    }

    private static final String SYSTEM_NOTE_TONE_KEY = "featherwand.systemNoteTone";

    /** Adds a small colored system note (errors, cancellations, status). */
    void addSystemMessage(String text, Color color) {
        dismissWelcome();
        JTextArea note = new JTextArea(text);
        note.setEditable(false);
        note.setOpaque(true);
        note.setLineWrap(true);
        note.setWrapStyleWord(true);
        String toneKind = classifySystemTone(color);
        note.putClientProperty(SYSTEM_NOTE_TONE_KEY, toneKind);
        Color bg = ThemeColors.subtleSurface();
        Color tone = color != null ? color : ThemeColors.secondaryText(bg);
        styleSystemNote(note, tone, bg);
        note.setFont(UiTokens.compactButton(baseFont != null ? baseFont : note.getFont()));
        note.setAlignmentX(Component.LEFT_ALIGNMENT);
        insertBeforeGlue(note);
        relayout(note);
    }

    private static String classifySystemTone(Color color) {
        if (color == null) {
            return "neutral";
        }
        if (color.equals(ThemeColors.error())) {
            return "error";
        }
        if (color.equals(ThemeColors.warning())) {
            return "warning";
        }
        if (color.equals(ThemeColors.success())) {
            return "success";
        }
        if (color.equals(ThemeColors.info())) {
            return "info";
        }
        return "neutral";
    }

    private static Color resolveSystemTone(String toneKind, Color bg) {
        if (toneKind == null) {
            return ThemeColors.secondaryText(bg);
        }
        return switch (toneKind) {
            case "error" -> ThemeColors.error();
            case "warning" -> ThemeColors.warning();
            case "success" -> ThemeColors.success();
            case "info" -> ThemeColors.info();
            default -> ThemeColors.secondaryText(bg);
        };
    }

    private static void styleSystemNote(JTextArea note, Color tone, Color bg) {
        boolean status = !tone.equals(ThemeColors.secondaryText(bg));
        note.setForeground(status ? ThemeColors.foreground() : tone);
        note.setBackground(status ? ThemeColors.blend(tone, bg, 0.12f) : bg);
        note.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 3, 0, 0, tone),
                BorderFactory.createEmptyBorder(
                        UiTokens.SPACE_2, UiTokens.SPACE_3,
                        UiTokens.SPACE_2, UiTokens.SPACE_3)));
    }

    // --- Streaming ----------------------------------------------------------

    void addConnectProviderAction(Runnable connect) {
        for (java.awt.Component component : getComponents()) {
            if (component instanceof QuietButton && "Connect a provider".equals(((QuietButton) component).getText())) {
                remove(component);
            }
        }
        QuietButton button = new QuietButton("Connect a provider", QuietButton.Kind.PRIMARY);
        button.setAlignmentX(Component.LEFT_ALIGNMENT);
        button.addActionListener(event -> connect.run());
        insertBeforeGlue(button);
        relayout(button);
    }

    void addErrorRecoveryActions(java.util.List<java.util.Map.Entry<String, Runnable>> actions) {
        if (actions == null || actions.isEmpty()) {
            return;
        }
        WrapLayout wrap = new WrapLayout(java.awt.FlowLayout.LEFT, UiTokens.SPACE_2, UiTokens.SPACE_1);
        // Height follows the wrapped row count so a second row of actions is not clipped.
        JPanel strip = new JPanel(wrap) {
            @Override
            public Dimension getPreferredSize() {
                java.awt.Container parent = getParent();
                int width = parent == null ? 0 : parent.getWidth();
                return width > 0 ? wrap.preferredLayoutSizeForWidth(this, width) : super.getPreferredSize();
            }

            @Override
            public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        strip.setOpaque(false);
        strip.setBorder(BorderFactory.createEmptyBorder(0, UiTokens.SPACE_2, UiTokens.SPACE_1, UiTokens.SPACE_2));
        strip.setAlignmentX(Component.LEFT_ALIGNMENT);
        for (java.util.Map.Entry<String, Runnable> entry : actions) {
            QuietButton button = new QuietButton(entry.getKey(), QuietButton.Kind.OUTLINED).compact();
            if (baseFont != null) {
                button.setFont(UiTokens.body(baseFont));
            }
            button.addActionListener(event -> entry.getValue().run());
            strip.add(button);
        }
        insertBeforeGlue(strip);
        relayout(strip);
    }

    /** Starts a new assistant card that will receive streamed tokens. */
    void beginAssistantStream() {
        finishActivityIfRunning();
        streamingCard = new MessageCard(
            MessageCard.Role.ASSISTANT, baseFont, messageProcessor
        );
        streamingCard.setTimestamp(java.time.Instant.now(), assistantMetadataPrefix());
        addCard(streamingCard);
    }

    MessageCard beginImmediateReply(String metadata, Runnable stop) {
        MessageCard card = new MessageCard(MessageCard.Role.ASSISTANT, baseFont, messageProcessor);
        card.setTimestamp(java.time.Instant.now(), metadata);
        card.setPlainContent("Waiting for response…");
        card.actionsBar().setStreamStop(stop);
        addCard(card);
        return card;
    }

    void appendImmediateReply(MessageCard card, String text) {
        card.appendRawText(text);
        relayout(card);
    }

    void finishImmediateReply(MessageCard card, String text, boolean successful) {
        card.actionsBar().setStreamStop(null);
        card.finishStreamingText(text);
        if (successful) {
            offerQuickReplies(card);
        }
        relayout(card);
    }

    /** Appends a raw token to the streaming card (starts one if needed). */
    void appendStreamToken(String token) {
        finishReasoningIfRunning();
        if (streamingCard == null) {
            beginAssistantStream();
        }
        streamingCard.appendRawText(token);
        relayout(streamingCard);
    }

    /** Re-renders the streaming card with fully processed markdown. */
    void completeStream(String fullMarkdown) {
        completeStream(fullMarkdown, true);
    }

    void completeStream(String fullMarkdown, boolean successful) {
        finishReasoningIfRunning();
        if (streamingCard != null) {
            streamingCard.finishStreamingText(fullMarkdown);
            if (successful) {
                offerQuickReplies(streamingCard);
            }
            attachRetryToLatestAssistant(streamingCard);
            relayout(streamingCard);
            streamingCard = null;
            showFollowUpChips(fullMarkdown);
        } else if (fullMarkdown != null && !fullMarkdown.isEmpty()) {
            addAssistantMessage(fullMarkdown, successful);
        }
    }

    /** Keeps partial text after interruption and gives the next reply its own card. */
    String abandonStream(boolean stoppedByUser) {
        if (activityGroup != null && activityGroup.isRunning()) {
            activityGroup.finish(stoppedByUser);
        }
        finishReasoningIfRunning();
        if (streamingCard == null) {
            return "";
        }
        String partial = streamingCard.getText();
        streamingCard.finishStreamingText(partial);
        relayout(streamingCard);
        attachRetryToLatestAssistant(streamingCard);
        streamingCard = null;
        return partial;
    }

    private void showFollowUpChips(String replyMarkdown) {
        dismissFollowUpChips();
        List<String> modelSuggestions = nextSteps;
        nextSteps = List.of();
        if (followUpHandler == null || replyMarkdown == null || replyMarkdown.isBlank()) {
            return;
        }
        if (nextStepSink != null && !modelSuggestions.isEmpty()) {
            nextStepSink.accept(modelSuggestions.get(0));
        }
        List<FollowUpChipsPanel.Suggestion> suggestions = FollowUpChipsPanel.suggestFor(replyMarkdown,
                modelSuggestions.subList(Math.min(1, modelSuggestions.size()), modelSuggestions.size()));
        if (suggestions.isEmpty()) {
            return;
        }
        followUpChipsPanel = new FollowUpChipsPanel(suggestions, baseFont, followUpHandler);
        insertBeforeGlue(followUpChipsPanel);
        relayout(followUpChipsPanel);
    }

    private void dismissFollowUpChips() {
        if (nextStepSink != null) {
            nextStepSink.accept(null);
        }
        if (followUpChipsPanel != null) {
            remove(followUpChipsPanel);
            followUpChipsPanel = null;
            revalidate();
            repaint();
        }
    }

    // --- Agent tool activity -------------------------------------------------

    /** Routes a tool-activity line into the current (or a new) group. */
    void addToolActivity(String line) {
        dismissWelcome();
        if (activityGroup == null || !activityGroup.isRunning()) {
            activityGroup = new ToolActivityGroup();
            activityGroup.applyFont(baseFont);
            activityGroup.setAlignmentX(Component.LEFT_ALIGNMENT);
            insertBeforeGlue(activityGroup);
        }
        activityGroup.addLine(line);
        relayout(activityGroup);
    }

    void addJevRoute(AgentRequestRouter.Notice notice, String modelId) {
        dismissWelcome();
        finishActivityIfRunning();
        JevRouteCard card = new JevRouteCard(notice, modelId);
        card.applyFont(baseFont);
        routeCards.add(card);
        insertBeforeGlue(card);
        relayout(card);
    }

    /** Appends a Jev failure-triage card after a run's tool activity finishes. */
    void addJevTriage(TriageNotice notice, String modelId) {
        dismissWelcome();
        finishActivityIfRunning();
        JevTriageCard card = new JevTriageCard(notice, modelId);
        card.applyFont(baseFont);
        triageCards.add(card);
        insertBeforeGlue(card);
        relayout(card);
    }

    void addFixResult(org.qainsights.jmeter.ai.fix.FixResult result, Runnable undo, Runnable saveAs) {
        addFixResult(result, undo, saveAs, () -> { });
    }

    void addFixResult(org.qainsights.jmeter.ai.fix.FixResult result, Runnable undo, Runnable saveAs, Runnable keep) {
        addFixResult(result, () -> {
            undo.run();
            return true;
        }, saveAs, keep);
    }

    void addFixResult(org.qainsights.jmeter.ai.fix.FixResult result, BooleanSupplier undo,
                      Runnable saveAs, Runnable keep) {
        addFixResult(result, undo, saveAs, keep, ignored -> { });
    }

    void addFixResult(org.qainsights.jmeter.ai.fix.FixResult result, BooleanSupplier undo,
                      Runnable saveAs, Runnable keep, Consumer<String> reportFallback) {
        addFixResult(result, undo, saveAs, keep, reportFallback, null);
    }

    void addFixResult(org.qainsights.jmeter.ai.fix.FixResult result, BooleanSupplier undo,
                      Runnable saveAs, Runnable keep, Consumer<String> reportFallback,
                      Runnable connectProvider) {
        dismissWelcome();
        finishActivityIfRunning();
        FixResultCard card = new FixResultCard(result, undo, saveAs, keep, reportFallback, connectProvider);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        insertBeforeGlue(card);
        relayout(card);
    }

    void addSmokeRun(SmokeRunSnapshot run, Runnable explain, Runnable fix, Consumer<String> suggestSla) {
        dismissWelcome();
        SmokeRunCard card = new SmokeRunCard(run, baseFont, explain, fix, suggestSla);
        insertBeforeGlue(card);
        relayout(card);
    }

    void addPlanReview(PlanReviewCard card) {
        dismissWelcome();
        card.applyFont(baseFont);
        insertBeforeGlue(card);
        relayout(card);
    }

    boolean hasAvailablePlanReviewUndo() {
        for (Component child : getComponents()) {
            if (child instanceof PlanReviewCard card && card.hasUndoAvailable()) {
                return true;
            }
        }
        return false;
    }

    void addQuestionCard(QuestionCard card) {
        dismissWelcome();
        card.applyFont(baseFont);
        insertBeforeGlue(card);
        relayout(card);
    }

    void addMakeItPassOffer(Runnable onClick) {
        dismissWelcome();
        JPanel offer = new MakeItPassOffer(onClick);
        insertBeforeGlue(offer);
        relayout(offer);
    }

    private static final class MakeItPassOffer extends JPanel {
        private final QuietButton button = new QuietButton("Make it pass", QuietButton.Kind.PRIMARY).compact();

        private MakeItPassOffer(Runnable onClick) {
            setOpaque(false);
            setAlignmentX(Component.LEFT_ALIGNMENT);
            button.addActionListener(event -> {
                setVisible(false);
                onClick.run();
            });
            add(button);
        }

        private void applyTheme() {
            button.setForeground(ThemeColors.onAccent());
        }
    }

    QuietButton addAgentUndoFooter(String summary, Runnable undoAction) {
        dismissWelcome();
        JPanel footer = new JPanel(new java.awt.BorderLayout(UiTokens.SPACE_2, 0));
        footer.putClientProperty("featherwand.undoFooter", Boolean.TRUE);
        footer.setOpaque(true);
        footer.setBackground(ThemeColors.accentSoft());
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 3, 0, 0, ThemeColors.accent()),
                BorderFactory.createEmptyBorder(
                        UiTokens.SPACE_2, UiTokens.SPACE_3,
                        UiTokens.SPACE_2, UiTokens.SPACE_3)));
        footer.setAlignmentX(Component.LEFT_ALIGNMENT);

        javax.swing.JLabel summaryLabel = new javax.swing.JLabel(
                summary == null || summary.isBlank() ? "Test plan updated" : summary);
        summaryLabel.setFont(UiTokens.caption(baseFont != null ? baseFont : summaryLabel.getFont()));
        summaryLabel.setForeground(ThemeColors.foreground());
        footer.add(summaryLabel, java.awt.BorderLayout.CENTER);

        QuietButton undoBtn = new QuietButton("Undo changes", QuietButton.Kind.OUTLINED).compact();
        undoBtn.setFont(UiTokens.body(baseFont != null ? baseFont : undoBtn.getFont()));
        undoBtn.addActionListener(e -> undoAction.run());
        footer.add(undoBtn, java.awt.BorderLayout.EAST);

        insertBeforeGlue(footer);
        relayout(footer);
        return undoBtn;
    }

    QuietButton addAgentRunSummary(int changes, String summary, Runnable undoAction) {
        dismissWelcome();
        var card = new org.qainsights.jmeter.ai.gui.ds.DsCard(
                "Applied " + PlanReviewCard.count(changes));
        var label = new javax.swing.JLabel(summary);
        label.setFont(UiTokens.caption(label.getFont()));
        card.body().add(label, java.awt.BorderLayout.CENTER);
        var actions = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0));
        actions.setOpaque(false);
        QuietButton button = new QuietButton("Undo run", QuietButton.Kind.OUTLINED).compact();
        button.addActionListener(event -> undoAction.run());
        actions.add(button);
        card.footer().add(actions, java.awt.BorderLayout.CENTER);
        insertBeforeGlue(card);
        relayout(card);
        return button;
    }

    private void finishActivityIfRunning() {
        if (activityGroup != null && activityGroup.isRunning()) {
            activityGroup.finish();
        }
    }

    // --- Reasoning (thinking) card -------------------------------------------

    /** Appends a streamed reasoning token to the current (or a new) thinking card. */
    void appendReasoningToken(String token) {
        dismissWelcome();
        if (thinkingCard == null || !thinkingCard.isRunning()) {
            finishReasoningIfRunning();
            thinkingCard = new ThinkingCard();
            thinkingCard.applyFont(baseFont);
            thinkingCard.setAlignmentX(Component.LEFT_ALIGNMENT);
            insertBeforeGlue(thinkingCard);
        }
        thinkingCard.appendText(token);
        relayout(thinkingCard);
    }

    /** Finishes the current thinking card (auto-collapses it). No-op when none. */
    void finishReasoning() {
        finishReasoningIfRunning();
    }

    /** Adds an already-collapsed thinking card (non-streaming responses). */
    void addReasoningBlock(String reasoning) {
        if (reasoning == null || reasoning.isBlank()) {
            return;
        }
        dismissWelcome();
        finishReasoningIfRunning();
        ThinkingCard card = new ThinkingCard();
        card.applyFont(baseFont);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        insertBeforeGlue(card);
        card.appendText(reasoning);
        card.finish();
        thinkingCard = card;
        relayout(card);
    }

    private void finishReasoningIfRunning() {
        if (thinkingCard != null && thinkingCard.isRunning()) {
            thinkingCard.finish();
        }
    }

    // --- Thinking indicator ---------------------------------------------------

    /** Shows the animated "thinking" row at the bottom of the transcript. */
    void showThinking() {
        if (thinkingRow != null) {
            return;
        }
        dismissWelcome();
        thinkingRow = new ThinkingRow(thinkingStyles.next());
        thinkingRow.applyFont(baseFont);
        insertBeforeGlue(thinkingRow);
        relayout(thinkingRow);
    }

    /** Removes the thinking row (no-op when not showing). */
    void hideThinking() {
        if (thinkingRow != null) {
            thinkingRow.dispose();
            remove(thinkingRow);
            thinkingRow = null;
            revalidate();
            repaint();
        }
    }

    // --- Lifecycle -------------------------------------------------------------

    /** Clears the whole transcript (used by "new conversation"). */
    void clearTranscript() {
        hideThinking();
        if (activityGroup != null) {
            activityGroup.dispose();
            activityGroup = null;
        }
        if (thinkingCard != null) {
            thinkingCard.dispose();
            thinkingCard = null;
        }
        streamingCard = null;
        dismissFollowUpChips();
        dismissWelcome();
        cards.clear();
        routeCards.clear();
        triageCards.clear();
        removeAll();
        add(glue);
        revalidate();
        repaint();
    }

    /** Propagates a new base font to all transcript items (zoom support). */
    void applyFont(Font font) {
        this.baseFont = font;
        for (Component child : getComponents()) {
            if (child instanceof MessageCard card) {
                card.applyFont(font);
                relayout(card);
            } else if (child instanceof ThinkingCard card) {
                card.applyFont(font);
                relayout(card);
            } else if (child instanceof ThinkingRow row) {
                row.applyFont(font);
                relayout(row);
            } else if (child instanceof ToolActivityGroup group) {
                group.applyFont(font);
                relayout(group);
            } else if (child instanceof FixResultCard card) {
                card.applyFont(font);
                relayout(card);
            } else if (child instanceof SmokeRunCard card) {
                card.applyFont(font);
                relayout(card);
            } else if (child instanceof PlanReviewCard card) {
                card.applyFont(font);
                relayout(card);
            } else if (child instanceof QuestionCard card) {
                card.applyFont(font);
                relayout(card);
            } else if (child instanceof JevRouteCard card) {
                card.applyFont(font);
                relayout(card);
            } else if (child instanceof JevTriageCard card) {
                card.applyFont(font);
                relayout(card);
            } else if (child instanceof WelcomePanel welcome) {
                welcome.applyFont(font);
                relayout(welcome);
            } else if (child instanceof FollowUpChipsPanel chips) {
                chips.applyFont(font);
                relayout(chips);
            } else if (child instanceof JPanel panel
                    && Boolean.TRUE.equals(panel.getClientProperty("featherwand.undoFooter"))
                    && font != null) {
                Font caption = UiTokens.caption(font);
                for (Component sub : panel.getComponents()) {
                    sub.setFont(caption);
                }
                relayout(panel);
            } else if (child instanceof JTextArea note && font != null) {
                note.setFont(UiTokens.caption(font));
                relayout(note);
            }
        }
        if (inlineNotice != null) {
            styleInlineNotice(inlineNotice);
            relayout(inlineNotice);
        }
        revalidate();
        repaint();
    }

    /** Re-applies theme-derived colors on look-and-feel changes. */
    void refreshTheme() {
        for (Component child : getComponents()) {
            if (child instanceof MessageCard card) {
                card.applyTheme();
            } else if (child instanceof FollowUpChipsPanel chips) {
                chips.applyTheme();
            } else if (child instanceof WelcomePanel welcome) {
                welcome.applyTheme();
            } else if (child instanceof ToolActivityGroup group) {
                group.applyTheme();
            } else if (child instanceof ThinkingCard card) {
                card.applyTheme();
            } else if (child instanceof ThinkingRow row) {
                row.applyTheme();
            } else if (child instanceof JevRouteCard card) {
                card.applyTheme();
            } else if (child instanceof JevTriageCard card) {
                card.applyTheme();
            } else if (child instanceof FixResultCard card) {
                card.applyTheme();
            } else if (child instanceof SmokeRunCard card) {
                card.applyTheme();
            } else if (child instanceof PlanReviewCard card) {
                card.applyTheme();
            } else if (child instanceof QuestionCard card) {
                card.applyTheme();
            } else if (child instanceof MakeItPassOffer offer) {
                offer.applyTheme();
            } else if (child instanceof JPanel panel
                    && Boolean.TRUE.equals(panel.getClientProperty("featherwand.undoFooter"))) {
                panel.setBackground(ThemeColors.accentSoft());
                panel.setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(0, 3, 0, 0, ThemeColors.accent()),
                        BorderFactory.createEmptyBorder(
                                UiTokens.SPACE_2, UiTokens.SPACE_3,
                                UiTokens.SPACE_2, UiTokens.SPACE_3)));
                for (Component sub : panel.getComponents()) {
                    if (sub instanceof javax.swing.JLabel lbl) {
                        lbl.setForeground(ThemeColors.foreground());
                    } else if (sub instanceof javax.swing.AbstractButton btn) {
                        btn.setEnabled(btn.isEnabled());
                    }
                }
            } else if (child instanceof JTextArea note) {
                Color bg = ThemeColors.subtleSurface();
                String toneKind = (String) note.getClientProperty(SYSTEM_NOTE_TONE_KEY);
                styleSystemNote(note, resolveSystemTone(toneKind, bg), bg);
            }
        }
        if (inlineNotice != null) {
            styleInlineNotice(inlineNotice);
        }
        revalidate();
        repaint();
    }

    private void styleInlineNotice(javax.swing.JLabel notice) {
        Color tone = ThemeColors.success();
        notice.setOpaque(true);
        notice.setForeground(tone);
        notice.setBackground(ThemeColors.subtleSurface());
        Font sourceFont = baseFont != null ? baseFont : javax.swing.UIManager.getFont("Label.font");
        notice.setFont(UiTokens.caption(sourceFont != null ? sourceFont : notice.getFont()));
        notice.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 3, 0, 0, tone),
                BorderFactory.createEmptyBorder(
                        UiTokens.SPACE_2, UiTokens.SPACE_3,
                        UiTokens.SPACE_2, UiTokens.SPACE_3)));
    }

    /**
     * Track the viewport width so cards wrap text instead of overflowing -
     * without this the scroll pane shows a horizontal scrollbar whenever a
     * message is wider than the visible area.
     */
    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    /** Height stays content-driven so the vertical scrollbar appears. */
    @Override
    public boolean getScrollableTracksViewportHeight() {
        return false;
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(
        java.awt.Rectangle visibleRect,
        int orientation,
        int direction
    ) {
        return 16;
    }

    @Override
    public int getScrollableBlockIncrement(
        java.awt.Rectangle visibleRect,
        int orientation,
        int direction
    ) {
        return Math.max(visibleRect.height - 16, 16);
    }

    /** Number of message cards currently shown (for tests). */
    int getCardCount() {
        return cards.size();
    }

    /** The card at the given index (for tests). */
    MessageCard getCard(int index) {
        return cards.get(index);
    }

    /** The current thinking card, or null when no reasoning was shown (for tests). */
    ThinkingCard getThinkingCard() {
        return thinkingCard;
    }

    int getRouteCardCount() {
        return routeCards.size();
    }

    JevRouteCard getRouteCard(int index) {
        return routeCards.get(index);
    }

    int getTriageCardCount() {
        return triageCards.size();
    }

    JevTriageCard getTriageCard(int index) {
        return triageCards.get(index);
    }

    // --- Internals ---------------------------------------------------------------

    private void addCard(MessageCard card) {
        dismissWelcome();
        cards.add(card);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        insertBeforeGlue(card);
        relayout(card);
    }

    private void insertBeforeGlue(Component c) {
        remove(glue);
        add(c);
        add(glue);
        revalidate();
        repaint();
    }

    private void attachRetryToLatestAssistant(MessageCard latest) {
        for (MessageCard card : cards) {
            if (card.getRole() == MessageCard.Role.ASSISTANT) {
                card.setRetryHandler(card == latest ? retryHandler : null);
            }
        }
    }

    private String assistantMetadataPrefix() {
        String base = assistantMetadataSupplier == null ? null : assistantMetadataSupplier.get();
        return (base == null || base.isBlank()) ? null : base;
    }

    /**
     * BoxLayout only stretches a component up to its maximum size; re-pin the
     * maximum to the current preferred size so cards fill the width but keep
     * their natural (content-driven) height.
     */
    private static void relayout(Component c) {
        if (c instanceof javax.swing.JComponent jc && !(c instanceof FixResultCard || c instanceof SmokeRunCard)) {
            jc.setMaximumSize(
                new Dimension(Integer.MAX_VALUE, jc.getPreferredSize().height)
            );
        }
        c.revalidate();
    }
}
