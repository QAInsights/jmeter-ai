package org.qainsights.jmeter.ai.gui;

import com.github.weisj.darklaf.DarkLaf;
import com.github.weisj.darklaf.LafManager;
import com.github.weisj.darklaf.theme.DarculaTheme;
import com.github.weisj.darklaf.theme.IntelliJTheme;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Robot;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.awt.event.ComponentEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.KeyStroke;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextPane;
import javax.swing.JToolBar;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import com.openai.core.JsonValue;
import com.openai.core.ObjectMappers;
import com.openai.core.http.Headers;
import com.openai.errors.UnauthorizedException;
import com.openai.models.ErrorObject;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.JMeterGUIComponent;
import org.apache.jmeter.gui.MainFrame;
import org.apache.jmeter.gui.tree.JMeterTreeListener;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jorphan.gui.JFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.function.ThrowingSupplier;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.agent.jmeter.InteractivePlanReview.Decision;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet;
import org.qainsights.jmeter.ai.agent.jmeter.PlanEditProposal;
import org.qainsights.jmeter.ai.gui.composer.RichComposerPane;
import org.qainsights.jmeter.ai.gui.ds.DsDialog;
import org.qainsights.jmeter.ai.gui.theme.MotionTokens;
import org.qainsights.jmeter.ai.record.RecordingControlPanel;
import org.qainsights.jmeter.ai.record.RecordingPromptRouter;
import org.qainsights.jmeter.ai.record.RecordingSessionController;
import org.qainsights.jmeter.ai.record.RecordingSessionSnapshot;
import org.qainsights.jmeter.ai.record.RecordingSessionState;
import org.qainsights.jmeter.ai.service.ProviderSetupOption;
import org.qainsights.jmeter.ai.service.ProviderCredentialsException;
import org.qainsights.jmeter.ai.service.prefs.ModelSelectorPreferences;
import org.qainsights.jmeter.ai.service.session.ConversationStore;
import org.qainsights.jmeter.ai.service.session.ConversationTracker;
import org.qainsights.jmeter.ai.service.session.TestPlanContext;
import org.qainsights.jmeter.ai.smoke.SmokeRunEvents;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.Constants;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiChatPanelTest {
    @Test
    void smokeRunEventsAppendToTheOpenChatWithoutLinkingOrPersisting() throws Exception {
        var run = SmokeRunCardTest.example(SmokeRunCardTest.PLAN, false);
        AiChatPanel panel = callOnEdtWithPanelConfig(() -> {
            try (var gui = mockStatic(GuiPackage.class)) {
                AiChatPanel mounted = new AiChatPanel();
                var tracker = (ConversationTracker) panelField(mounted, "conversationTracker");
                tracker.syncTestPlanIfActive(tracker.sessionId(), "other", "Other plan");
                mounted.addNotify();
                return mounted;
            }
        });
        try {
            SmokeRunEvents.publish(run);
            onEdtWithPanelConfig(() -> {
                var transcript = (TranscriptView) panelField(panel, "transcript");
                var cards = Arrays.stream(transcript.getComponents()).filter(SmokeRunCard.class::isInstance)
                        .map(SmokeRunCard.class::cast).toList();
                assertEquals(1, cards.size());
                assertEquals(run.plan().key(), cards.get(0).planKey());
                assertEquals("other", panel.buildSession().testPlanKey());
                assertTrue(panel.buildSession().turns().isEmpty());
            });
        } finally {
            SwingUtilities.invokeAndWait(panel::removeNotify);
        }

        SmokeRunEvents.publish(run);
        onEdtWithPanelConfig(() -> {
            var transcript = (TranscriptView) panelField(panel, "transcript");
            assertEquals(1, Arrays.stream(transcript.getComponents()).filter(SmokeRunCard.class::isInstance).count());
        });
    }

    @Test
    void smokeActionsDraftWithoutSendingExplainWithMetricsAndGuardFixByOpenPlan() throws Exception {
        onEdtWithPanelConfig(() -> {
            var path = "/plans/checkout.jmx";
            var plan = TestPlanContext.fromFilePath(path);
            var run = SmokeRunCardTest.exampleWithTransactions(plan).asFinalFixCheck();
            try (var gui = mockStatic(GuiPackage.class);
                 var dispatchers = mockConstruction(CommandDispatcher.class)) {
                AiChatPanel panel = new AiChatPanel();
                panel.addNotify();
                try {
                    SmokeRunEvents.publish(run);
                    var dispatcher = dispatchers.constructed().get(0);
                    clearInvocations(dispatcher);
                    var card = findComponent(panel, SmokeRunCard.class);
                    var composer = (RichComposerPane) panelField(panel, "messageField");
                    SmokeRunCardTest.action(card, "Suggest SLAs").doClick(0);
                    assertTrue(composer.getText().startsWith("@sla each sample at most 510 ms"));
                    assertTrue(panel.buildSession().turns().isEmpty());

                    var open = mock(GuiPackage.class);
                    gui.when(GuiPackage::getInstance).thenReturn(open);
                    when(open.getTestPlanFile()).thenReturn("/plans/other.jmx", path);
                    var fix = SmokeRunCardTest.action(card, "Fix failures");
                    fix.doClick(0);
                    var transcript = findComponent(panel, TranscriptView.class);
                    assertTrue(Arrays.stream(transcript.getComponents()).filter(JTextArea.class::isInstance)
                            .map(JTextArea.class::cast)
                            .anyMatch(area -> area.getText().contains("plan that produced this card")));
                    verifyNoInteractions(dispatcher);
                    fix.doClick(0);
                    verify(dispatcher).submitFix(plan);

                    panel.requestFinished(true);
                    var completion = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue()
                            .createSecondaryLoop();
                    SwingUtilities.invokeLater(completion::exit);
                    completion.enter();
                    SmokeRunCardTest.action(card, "Explain").doClick(0);
                    var prompt = ArgumentCaptor.forClass(String.class);
                    verify(dispatcher).submitChat(eq("Explain this smoke run's failures"), prompt.capture());
                    assertTrue(prompt.getValue().contains("request samples: 120; JMeter errors: 6"));
                    assertTrue(prompt.getValue().contains("soft failures: 2"));
                    assertTrue(prompt.getValue().contains("74/262/481 ms"));
                    assertTrue(prompt.getValue().contains("Failing sampler: Submit checkout; 6 JMeter errors"));
                    assertTrue(prompt.getValue().contains("Response code: 503\n"
                            + "  Assertion message: Expected status 200 from the checkout service."));
                    assertTrue(prompt.getValue().contains("Failing transaction: Checkout journey; 1/2 failed"));
                    assertTrue(prompt.getValue().contains("Failing request: Submit checkout\n"
                            + "  Response code: 503\n  Assertion message: Expected status 200"));
                    assertFalse(prompt.getValue().contains("Sign-in journey"));
                    assertFalse(prompt.getValue().contains(path));
                    assertTrue(composer.getText().startsWith("@sla"));
                } finally {
                    panel.removeNotify();
                }
            }
        });
    }

    @Test
    void messageBoxTellsScreenReadersHowTheRequestStands() throws Exception {
        onEdtWithPanelConfig(() -> {
            JFrame frame = new JFrame();
            try (var dispatchers = mockConstruction(CommandDispatcher.class)) {
                AiChatPanel panel = new AiChatPanel();
                frame.add(panel);
                frame.setSize(500, 600);
                frame.setVisible(true);
                var context = ((RichComposerPane) panelField(panel, "messageField")).getAccessibleContext();
                assertEquals("", context.getAccessibleDescription());

                panel.setInputEnabled(false);
                assertEquals("Feather Wand is working.", context.getAccessibleDescription());
                QuestionCard question = mock(QuestionCard.class);
                when(question.isPending()).thenReturn(true);
                var active = AiChatPanel.class.getDeclaredField("activeQuestion");
                active.setAccessible(true);
                active.set(panel, question);
                panel.setInputEnabled(false);
                assertEquals("Feather Wand is waiting for your answer.", context.getAccessibleDescription());

                panel.requestFinished(true);
                drainQueueEvents();
                assertEquals("Feather Wand has finished.", context.getAccessibleDescription());
                panel.requestFinished(false);
                drainQueueEvents();
                assertEquals("Feather Wand didn't finish the request.", context.getAccessibleDescription());

                panel.setInputEnabled(false);
                var preview = AiChatPanel.class.getDeclaredField("previewSession");
                preview.setAccessible(true);
                preview.set(panel, panel.buildSession());
                panel.setInputEnabled(false);
                assertEquals("", context.getAccessibleDescription(), "another chat is on screen");
                preview.set(panel, null);
                panel.setInputEnabled(true);

                panel.setCancelHandle(() -> { });
                panel.startNewConversation();
                drainQueueEvents();
                assertEquals("", context.getAccessibleDescription(), "the stopped request belongs to the old chat");
            } finally {
                frame.dispose();
            }
        });
    }

    @Test
    void smokeCardFixReachesGuardedRunnerWhileRecordModeIsArmed() throws Exception {
        onEdtWithPanelConfig(() -> {
            var path = "/plans/checkout.jmx";
            var run = SmokeRunCardTest.example(TestPlanContext.fromFilePath(path), true);
            var open = mock(GuiPackage.class);
            when(open.getTestPlanFile()).thenReturn(path);
            var recording = mock(RecordingSessionController.class);
            when(recording.getSnapshot()).thenReturn(
                    new RecordingSessionSnapshot(RecordingSessionState.ARMED, 0L, null, null, null));
            try (var gui = mockStatic(GuiPackage.class);
                 var controller = mockStatic(RecordingSessionController.class);
                 var routers = mockConstruction(RecordingPromptRouter.class,
                         (router, context) -> when(router.route(eq("@fix"), any())).thenReturn(true));
                 var runners = mockConstruction(FixCommandRunner.class)) {
                controller.when(RecordingSessionController::getInstance).thenReturn(recording);
                AiChatPanel panel = new AiChatPanel();
                panel.addNotify();
                try {
                    gui.when(GuiPackage::getInstance).thenReturn(open);
                    SmokeRunEvents.publish(run.asFinalFixCheck());
                    SmokeRunCardTest.action(findComponent(panel, SmokeRunCard.class), "Fix failures").doClick(0);
                    assertEquals(0, routers.constructed().size(), "Fix failures must not start Record Mode");
                    assertEquals(1, runners.constructed().size());
                    verify(runners.constructed().get(0)).run(run.plan());
                } finally {
                    panel.removeNotify();
                }
            }
        });
    }

    @Test
    void commandsFromMenusAndIconsAreNeverTakenAsTheRecordingBrief() throws Exception {
        onEdtWithPanelConfig(() -> {
            var recording = RecordingSessionController.getInstance();
            try (var routers = mockConstruction(RecordingPromptRouter.class,
                    (router, context) -> when(router.route(anyString(), any())).thenReturn(true))) {
                AiChatPanel panel = queueTestPanel();
                recording.startSession(new org.qainsights.jmeter.ai.record.SessionConfig("", "https://example.test",
                        "chromium"), "command-recording");
                panel.runCommand("@code");
                assertTrue(hasNote(panel, "@code command is disabled"), "the command itself must run");
                assertEquals(0, routers.constructed().size(), "A command must not start Record Mode");
                assertEquals(RecordingSessionState.ARMED, recording.getSnapshot().state());
            } finally {
                recording.resetToOff();
            }
        });
    }

    @Test
    void explainRunsTheAgentWhileRecordModeIsArmed() throws Exception {
        onEdtWithPanelConfig(() -> {
            var recording = RecordingSessionController.getInstance();
            try (var routing = mockStatic(CommandDispatcher.class, CALLS_REAL_METHODS);
                 var routers = mockConstruction(RecordingPromptRouter.class,
                         (router, context) -> when(router.route(anyString(), any())).thenReturn(true));
                 var runners = mockConstruction(AgentCommandRunner.class)) {
                routing.when(() -> CommandDispatcher.shouldUseAgent(anyBoolean(), anyBoolean(), any()))
                        .thenReturn(true);
                AiChatPanel panel = queueTestPanel();
                recording.startSession(new org.qainsights.jmeter.ai.record.SessionConfig("", "https://example.test",
                        "chromium"), "explain-recording");
                setModelsDiscovered(panel);
                panel.explain("Explain this result", "The report");
                assertEquals(0, routers.constructed().size(), "Explain must not start Record Mode");
                assertEquals(1, runners.constructed().size());
                verify(runners.constructed().get(0)).run("The report");
                assertEquals(RecordingSessionState.ARMED, recording.getSnapshot().state());
            } finally {
                recording.resetToOff();
            }
        });
    }

    @Test
    void explainWaitsForTheUsersModelAndKeepsAttachmentsOut() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = queueTestPanel();
            findComponent(panel, InteractionModeSelector.class).chatButton().doClick(0);
            var models = findComponent(panel, ModelSelectorPanel.class);
            var dispatcher = mock(CommandDispatcher.class);
            var field = AiChatPanel.class.getDeclaredField("commandDispatcher");
            field.setAccessible(true);
            field.set(panel, dispatcher);

            String free = org.qainsights.jmeter.ai.service.StarterAiService.MODEL_ID;
            models.setModels(List.of(free), free);
            panel.explain("Explain this result", "Broke: Pay [file:f1]");
            verifyNoInteractions(dispatcher);

            models.setModels(List.of("openai:gpt-4o"), "openai:gpt-4o");
            finishModelDiscovery(panel);
            verify(dispatcher).submitChat("Explain this result", "Broke: Pay (file:f1)");
        });
    }

    @Test
    void explainUsesTheShownModelWithoutWaitingForAReload() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = queueTestPanel();
            findComponent(panel, InteractionModeSelector.class).chatButton().doClick(0);
            var dispatcher = mock(CommandDispatcher.class);
            var field = AiChatPanel.class.getDeclaredField("commandDispatcher");
            field.setAccessible(true);
            field.set(panel, dispatcher);

            panel.explain("Explain this result", "The report");
            verify(dispatcher).submitChat("Explain this result", "The report");
        });
    }

    @Test
    void explainIsDroppedWhenTheChatChangesWhileModelsLoad() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = queueTestPanel();
            var models = findComponent(panel, ModelSelectorPanel.class);
            var dispatcher = mock(CommandDispatcher.class);
            var field = AiChatPanel.class.getDeclaredField("commandDispatcher");
            field.setAccessible(true);
            field.set(panel, dispatcher);
            models.setModels(List.of(), null);

            panel.explain("Explain this result", "The report");
            ((org.qainsights.jmeter.ai.service.session.ConversationTracker) panelField(panel, "conversationTracker"))
                    .rotate(null, List.of());
            models.setModels(List.of("openai:gpt-4o"), "openai:gpt-4o");
            finishModelDiscovery(panel);
            verifyNoInteractions(dispatcher);
        });
    }

    private static void finishModelDiscovery(AiChatPanel panel) throws Exception {
        setModelsDiscovered(panel);
        var ready = AiChatPanel.class.getDeclaredMethod("runPendingExplanation");
        ready.setAccessible(true);
        ready.invoke(panel);
    }

    @Test
    void explainSendsNothingWithoutAModel() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = queueTestPanel();
            findComponent(panel, ModelSelectorPanel.class).setModels(List.of(), null);
            var dispatcher = mock(CommandDispatcher.class);
            var field = AiChatPanel.class.getDeclaredField("commandDispatcher");
            field.setAccessible(true);
            field.set(panel, dispatcher);
            setModelsDiscovered(panel);

            panel.explain("Explain this result", "The report");
            verifyNoInteractions(dispatcher);
        });
    }

    private static void setModelsDiscovered(AiChatPanel panel) throws Exception {
        var field = AiChatPanel.class.getDeclaredField("modelsDiscovered");
        field.setAccessible(true);
        field.set(panel, true);
    }

    @Test
    void linkFailuresRequestManualLinkDialogButSuccessDoesNot() {
        String url = "https://example.test/help";
        AtomicReference<String> dialogUrl = new AtomicReference<>();

        AiChatPanel.openLinkWithFallback(url,
                uri -> CompletableFuture.failedFuture(new IOException("xdg-open failed")),
                (failedUrl, failure) -> dialogUrl.set(failedUrl));

        assertEquals(url, dialogUrl.get());
        dialogUrl.set(null);
        AiChatPanel.openLinkWithFallback(url,
                uri -> CompletableFuture.completedFuture(null),
                (failedUrl, failure) -> dialogUrl.set(failedUrl));

        assertNull(dialogUrl.get());
        AiChatPanel.openLinkWithFallback(url,
                uri -> {
                    throw new IOException("browser launch failed");
                },
                (failedUrl, failure) -> dialogUrl.set(failedUrl));

        assertEquals(url, dialogUrl.get());
    }

    @Test
    void unverifiedProviderSaveNoticeDoesNotClaimConnection() {
        assertEquals("OpenAI saved - couldn't verify the connection",
                AiChatPanel.providerSaveNotice("OpenAI", 3, false));
    }


    @Test
    void agentUndoButtonAndShortcutShareOneActionAndReleaseBackups() throws Exception {
        callOnEdtWithPanelConfig(() -> {
            AiChatPanel panel = new AiChatPanel();
            var attempts = new java.util.concurrent.atomic.AtomicInteger();
            var releases = new java.util.concurrent.atomic.AtomicInteger();
            var oldScope = panel.beginAgentUndoScope();
            panel.appendAgentUndoFooter("Changed a sampler", () -> attempts.incrementAndGet() == 2,
                    releases::incrementAndGet);
            var button = findButtonByText(panel, "Undo changes");
            button.doClick();
            assertTrue(button.isEnabled());
            var transcript = findComponent(panel, TranscriptView.class);
            transcript.getActionMap().get("undoAction").actionPerformed(null);
            assertFalse(button.isEnabled());
            assertEquals("Undone", button.getText());
            button.doClick();
            assertEquals(2, attempts.get());
            assertEquals(1, releases.get());

            panel.appendAgentUndoFooter("Changed another sampler", () -> true, releases::incrementAndGet);
            var oldButton = findButtonByText(panel, "Undo changes");
            var newScope = panel.beginAgentUndoScope();
            assertFalse(oldScope.getAsBoolean());
            assertFalse(oldButton.isEnabled());
            assertEquals(2, releases.get());
            panel.appendAgentUndoFooter("Changed a thread group", () -> true, releases::incrementAndGet);
            panel.startNewConversation();
            assertFalse(newScope.getAsBoolean());
            assertEquals(3, releases.get());
            return null;
        });
    }

    @Test
    void cardUndoUpdatesProviderHistoryOnlyAfterSuccessfulUndo() throws Exception {
        var proposal = mock(PlanEditProposal.class);
        when(proposal.undo()).thenReturn(false, true);
        var id = new PlanChangeSet.NodeId(java.util.UUID.randomUUID());
        var path = List.of(new PlanChangeSet.PathEntry(id, "Renamed sampler", ""));
        var node = new PlanChangeSet.NodeChange(id, java.util.Set.of(PlanChangeSet.Kind.CHANGED),
                "Renamed sampler", "TestElement", null, null, path, path, List.of());
        var group = new PlanChangeSet.Group(id, List.of(node), java.util.Set.of());
        var changes = new PlanChangeSet(List.of(group));
        var card = new CompletableFuture<PlanReviewCard>();
        var panel = callOnEdtWithPanelConfig(() -> {
            var chat = new AiChatPanel() {
                @Override public void appendPlanReview(PlanReviewCard review) {
                    super.appendPlanReview(review);
                    card.complete(review);
                }
            };
            chat.addUserToConversationHistory("Rename the sampler and set the timeout.");
            chat.addToConversationHistory("Renamed the sampler and set the timeout.");
            return chat;
        });
        var clears = new java.util.concurrent.atomic.AtomicInteger();
        var reviewer = new TranscriptPlanReviewer(panel, clears::incrementAndGet);
        var decision = CompletableFuture.supplyAsync(() -> reviewer.decide(proposal, changes, () -> false));
        var review = card.get(5, TimeUnit.SECONDS);
        SwingUtilities.invokeAndWait(() -> findButtonByText(review, "Accept").doClick(0));
        assertEquals(new Decision(java.util.Set.of(id), false), decision.get(5, TimeUnit.SECONDS));
        reviewer.completed(new PlanEditProposal.CommitResult(PlanEditProposal.Status.APPLIED,
                List.of(group), Map.of()));
        SwingUtilities.invokeAndWait(() -> {
            var undo = findButtonByText(review, "Undo");
            undo.doClick(0);
            assertEquals(2, panel.getConversationHistory().size());
            assertEquals(0, clears.get());
            undo.doClick(0);
            assertEquals(1, clears.get());
            panel.addUserToConversationHistory("What changed?");
            String previousReply = panel.getPriorProviderHistory().get(1);
            assertTrue(previousReply.contains("Renamed the sampler and set the timeout."));
            assertTrue(previousReply.contains("The user undid a plan review card"));
        });
    }

    @Test
    void planReviewPreviewIsShownAndClearedWhenTheCardSettles() throws Exception {
        PlanPeekChangesTest.Fixture fixture = callOnEdtWithPanelConfig(PlanPeekChangesTest::fixture);
        AiChatPanel panel = callOnEdtWithPanelConfig(AiChatPanel::new);
        PlanReviewCard card = new PlanReviewCard(fixture.preview().changes(), ignored -> { }, () -> false);
        card.setPreview(fixture.preview());

        onEdtWithPanelConfig(() -> {
            panel.appendPlanReview(card);
            PlanPeekPanel peek = (PlanPeekPanel) panelField(panel, "planPeekPanel");
            assertSame(fixture.preview(), peek.preview());
            card.rejectUnavailable();
            assertNull(peek.preview());
        });
    }

    @Test
    void onlyStaleCommitsMarkTheNextReviewCardRevised() throws Exception {
        var id = new PlanChangeSet.NodeId(java.util.UUID.randomUUID());
        var path = List.of(new PlanChangeSet.PathEntry(id, "Sampler", ""));
        var node = new PlanChangeSet.NodeChange(id, java.util.Set.of(PlanChangeSet.Kind.CHANGED),
                "Sampler", "TestElement", null, null, path, path, List.of());
        var group = new PlanChangeSet.Group(id, List.of(node), java.util.Set.of());
        var changes = new PlanChangeSet(List.of(group));
        var cards = new java.util.concurrent.LinkedBlockingQueue<PlanReviewCard>();
        AiChatPanel panel = callOnEdtWithPanelConfig(() -> new AiChatPanel() {
            @Override
            public void appendPlanReview(PlanReviewCard review) {
                super.appendPlanReview(review);
                cards.add(review);
            }
        });
        var reviewer = new TranscriptPlanReviewer(panel, () -> { });
        var proposal = mock(PlanEditProposal.class);

        var firstDecision = CompletableFuture.supplyAsync(() -> reviewer.decide(proposal, changes, () -> false));
        var first = cards.poll(5, TimeUnit.SECONDS);
        assertNotNull(first);
        SwingUtilities.invokeAndWait(() -> findButtonByText(first, "Accept").doClick(0));
        assertNotNull(firstDecision.get(5, TimeUnit.SECONDS));
        reviewer.completed(new PlanEditProposal.CommitResult(
                PlanEditProposal.Status.INVALID_JAVA_CLIENT, List.of(), Map.of()));
        SwingUtilities.invokeAndWait(() -> { });

        var secondDecision = CompletableFuture.supplyAsync(() -> reviewer.decide(proposal, changes, () -> false));
        var second = cards.poll(5, TimeUnit.SECONDS);
        assertNotNull(second);
        assertFalse(hasLabel(second, "Updated after your edit. Review it again before accepting."));
        SwingUtilities.invokeAndWait(() -> findButtonByText(second, "Accept").doClick(0));
        assertNotNull(secondDecision.get(5, TimeUnit.SECONDS));
        reviewer.completed(new PlanEditProposal.CommitResult(PlanEditProposal.Status.STALE, List.of(), Map.of()));
        SwingUtilities.invokeAndWait(() -> { });

        var thirdDecision = CompletableFuture.supplyAsync(() -> reviewer.decide(proposal, changes, () -> false));
        var third = cards.poll(5, TimeUnit.SECONDS);
        assertNotNull(third);
        assertTrue(hasLabel(third, "Updated after your edit. Review it again before accepting."));
        SwingUtilities.invokeAndWait(() -> findButtonByText(third, "Reject").doClick(0));
        assertNull(thirdDecision.get(5, TimeUnit.SECONDS));
        SwingUtilities.invokeAndWait(() -> { });

        var fourthDecision = CompletableFuture.supplyAsync(() -> reviewer.decide(proposal, changes, () -> false));
        var fourth = cards.poll(5, TimeUnit.SECONDS);
        assertNotNull(fourth);
        assertFalse(hasLabel(fourth, "Updated after your edit. Review it again before accepting."));
        SwingUtilities.invokeAndWait(() -> findButtonByText(fourth, "Reject").doClick(0));
        assertNull(fourthDecision.get(5, TimeUnit.SECONDS));
    }

    @Test
    void alreadyStaleProposalIsAppendedWithoutShowingPeekOverlay() throws Exception {
        PlanPeekChangesTest.Fixture fixture = callOnEdtWithPanelConfig(PlanPeekChangesTest::fixture);
        GuiPackage gui = mock(GuiPackage.class);
        when(gui.getTreeModel()).thenReturn(fixture.model());
        AtomicReference<MockedStatic<GuiPackage>> guiPackageStatic = new AtomicReference<>();
        var cards = new java.util.concurrent.LinkedBlockingQueue<PlanReviewCard>();
        AiChatPanel panel = callOnEdtWithPanelConfig(() -> {
            MockedStatic<GuiPackage> singleton = mockStatic(GuiPackage.class);
            singleton.when(GuiPackage::getInstance).thenReturn(gui);
            guiPackageStatic.set(singleton);
            return new AiChatPanel() {
                @Override
                public void appendPlanReview(PlanReviewCard review) {
                    super.appendPlanReview(review);
                    cards.add(review);
                }
            };
        });
        var reviewer = new TranscriptPlanReviewer(panel, () -> { });
        var proposal = mock(PlanEditProposal.class);
        when(proposal.isCurrent()).thenReturn(false);
        when(proposal.preview()).thenReturn(fixture.preview());
        var decision = CompletableFuture.supplyAsync(
                () -> reviewer.decide(proposal, fixture.preview().changes(), () -> false));
        try {
            PlanReviewCard card = cards.poll(5, TimeUnit.SECONDS);
            assertNotNull(card);
            assertFalse(card.isPending());
            assertTrue(decision.get(5, TimeUnit.SECONDS).stale());
            assertNull(callOnEdtWithPanelConfig(() -> panelField(panel, "planPeekPanel")));
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (guiPackageStatic.get() != null) {
                    guiPackageStatic.get().close();
                }
            });
        }
    }

    @Test
    void nextReviewCardIsRevisedWhenTheLiveTreeStalesTheReview() throws Exception {
        JMeterTreeModel model = callOnEdtWithPanelConfig(
                () -> new JMeterTreeModel(new org.apache.jmeter.testelement.TestPlan()));
        GuiPackage gui = mock(GuiPackage.class);
        when(gui.getTreeModel()).thenReturn(model);
        AtomicReference<MockedStatic<GuiPackage>> guiPackageStatic = new AtomicReference<>();
        try {
            var id = new PlanChangeSet.NodeId(java.util.UUID.randomUUID());
            var path = List.of(new PlanChangeSet.PathEntry(id, "Sampler", ""));
            var node = new PlanChangeSet.NodeChange(id, java.util.Set.of(PlanChangeSet.Kind.CHANGED),
                    "Sampler", "TestElement", null, null, path, path, List.of());
            var group = new PlanChangeSet.Group(id, List.of(node), java.util.Set.of());
            var changes = new PlanChangeSet(List.of(group));
            var cards = new java.util.concurrent.LinkedBlockingQueue<PlanReviewCard>();
            AiChatPanel reviewPanel = callOnEdtWithPanelConfig(() -> {
                MockedStatic<GuiPackage> singleton = mockStatic(GuiPackage.class);
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                guiPackageStatic.set(singleton);
                return new AiChatPanel() {
                    @Override
                    public void appendPlanReview(PlanReviewCard review) {
                        super.appendPlanReview(review);
                        cards.add(review);
                    }
                };
            });
            var reviewer = new TranscriptPlanReviewer(reviewPanel, () -> { });
            var proposal = mock(PlanEditProposal.class);
            when(proposal.isCurrent()).thenReturn(true, false, true);

            var firstDecision = CompletableFuture.supplyAsync(() -> reviewer.decide(proposal, changes, () -> false));
            var first = cards.poll(5, TimeUnit.SECONDS);
            assertNotNull(first);
            SwingUtilities.invokeAndWait(
                    () -> model.nodeChanged((JMeterTreeNode) model.getRoot()));
            SwingUtilities.invokeAndWait(() -> { });
            assertTrue(firstDecision.get(5, TimeUnit.SECONDS).stale());
            reviewer.completed(new PlanEditProposal.CommitResult(PlanEditProposal.Status.STALE, List.of(), Map.of()));
            SwingUtilities.invokeAndWait(() -> { });

            var secondDecision = CompletableFuture.supplyAsync(() -> reviewer.decide(proposal, changes, () -> false));
            var second = cards.poll(5, TimeUnit.SECONDS);
            assertNotNull(second);
            assertTrue(hasLabel(second, "Updated after your edit. Review it again before accepting."));
            SwingUtilities.invokeAndWait(() -> findButtonByText(second, "Reject").doClick(0));
            assertNull(secondDecision.get(5, TimeUnit.SECONDS));
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (guiPackageStatic.get() != null) {
                    guiPackageStatic.get().close();
                }
            });
        }
    }

    @Test
    void nextAgentRequestReceivesRewrittenHistoryAndAnUndoReminderAfterSuccessfulRestore() throws Exception {
        String question = "What is the thread count of Group A?";
        String answer = "Group A has 3 threads.";
        var request = new CompletableFuture<ChatCompletionCreateParams>();
        var finished = new CompletableFuture<Void>();
        callOnEdtWithPanelConfig(() -> {
            AiChatPanel panel = new AiChatPanel() {
                @Override
                public void addToConversationHistory(String entry) {
                    super.addToConversationHistory(entry);
                    if (answer.equals(entry)) {
                        finished.complete(null);
                    }
                }
            };
            panel.addUserToConversationHistory("Rename Group C");
            panel.beginAgentUndoScope();
            panel.addToConversationHistory("Renamed Group C to Renamed C.");
            var attempts = new java.util.concurrent.atomic.AtomicInteger();
            panel.appendAgentUndoFooter("Changed a thread group", () -> attempts.incrementAndGet() == 2, () -> {});
            var button = findButtonByText(panel, "Undo changes");
            button.doClick();
            assertEquals(List.of("Rename Group C", "Renamed Group C to Renamed C."), panel.getConversationHistory());
            assertTrue(panel.getAgentUndoReminder().isEmpty());

            button.doClick();
            panel.addUserToConversationHistory("Explain a sampler");
            panel.addToConversationHistory("It generates a request.");
            panel.addUserToConversationHistory(question);
            JMeterAgent agent = new JMeterAgent(JMeterAgent.openAiFactory(params -> {
                request.complete(params);
                return JsonValue.from(Map.of(
                        "id", "test", "object", "chat.completion", "created", 0, "model", "gpt-4o",
                        "choices", List.of(Map.of("index", 0, "finish_reason", "stop",
                                "message", Map.of("role", "assistant", "content", answer)))))
                        .convert(ChatCompletion.class);
            }, "gpt-4o", 1024), 5, null);
            new AgentCommandRunner(panel, new TreeActivityGlowController(), service -> agent).run(question);
            return null;
        });
        var messages = ObjectMappers.jsonMapper().valueToTree(request.get(5, TimeUnit.SECONDS).messages());
        finished.get(5, TimeUnit.SECONDS);
        assertEquals(6, messages.size());
        assertEquals("user", messages.get(1).path("role").asText());
        assertEquals("[Reverted by user via Undo - do not reapply]\n\nRename Group C",
                messages.get(1).path("content").asText());
        assertEquals("assistant", messages.get(2).path("role").asText());
        String note = messages.get(2).path("content").asText();
        assertTrue(note.contains("The plan was restored to its pre-run state."));
        assertTrue(note.contains("unless the current user request explicitly asks"));
        assertFalse(messages.toString().contains("Renamed Group C to Renamed C."));
        assertEquals("Explain a sampler", messages.get(3).path("content").asText());
        assertEquals("It generates a request.", messages.get(4).path("content").asText());
        assertEquals("user", messages.get(5).path("role").asText());
        assertEquals(note + "\n\n" + question, messages.get(5).path("content").asText());
    }

    @Test
    void autoSetupOnlyForInteractiveUnconfiguredWelcomeOncePerProcess() {
        java.util.concurrent.atomic.AtomicBoolean opened = new java.util.concurrent.atomic.AtomicBoolean();
        assertFalse(AiChatPanel.shouldAutoOpenProviderSetup(true, true, true, true, opened));
        assertFalse(AiChatPanel.shouldAutoOpenProviderSetup(false, false, true, true, opened));
        assertFalse(AiChatPanel.shouldAutoOpenProviderSetup(false, true, false, true, opened));
        assertFalse(AiChatPanel.shouldAutoOpenProviderSetup(false, true, true, false, opened));
        assertTrue(AiChatPanel.shouldAutoOpenProviderSetup(false, true, true, true, opened));
        assertFalse(AiChatPanel.shouldAutoOpenProviderSetup(false, true, true, true, opened));
    }

    @Test
    void shrinkingTheChatPanelClampsTheExpandedComposerAndKeepsTheTranscriptVisible() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        JFrame frame = callOnEdtWithPanelConfig(() -> {
            JFrame window = new JFrame();
            window.setContentPane(new AiChatPanel());
            window.pack();
            return window;
        });
        try {
            SwingUtilities.invokeAndWait(() -> {
                resizeChatFrame(frame, 1000);
                frame.validate();
            });
            SwingUtilities.invokeAndWait(() -> {
                AiChatPanel panel = (AiChatPanel) frame.getContentPane();
                ComposerViewport composer = findComponent(panel, ComposerViewport.class);
                JComponent grip = (JComponent) ((java.awt.Container) composer.getComponent(1)).getComponent(0);
                Object expand = grip.getInputMap().get(KeyStroke.getKeyStroke(KeyEvent.VK_UP, 0));
                for (int i = 0; i < 40; i++) {
                    grip.getActionMap().get(expand).actionPerformed(null);
                }
                frame.validate();
                assertEquals(500, composer.getHeight());
                // Verify the resize notification invalidates cached layout before another layout pass.
                assertTrue(composer.isValid());
                panel.dispatchEvent(new ComponentEvent(panel, ComponentEvent.COMPONENT_RESIZED));
                assertFalse(composer.isValid());
            });
            SwingUtilities.invokeAndWait(() -> {
                resizeChatFrame(frame, 400);
                frame.validate();
                ComposerViewport composer = findComponent(frame, ComposerViewport.class);
                assertTrue(composer.getHeight() <= 200,
                        "Expected composer height <= 200 but was " + composer.getHeight()
                                + " (panelHeight=" + frame.getContentPane().getHeight() + ")");
                TranscriptView transcript = findComponent(frame, TranscriptView.class);
                assertTrue(transcript.getVisibleRect().height > 0,
                        "Expected visible transcript height > 0 but was " + transcript.getVisibleRect().height);
            });
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }

    private static void resizeChatFrame(JFrame frame, int height) {
        Insets insets = frame.getInsets();
        frame.setSize(548 + insets.left + insets.right, height + insets.top + insets.bottom);
    }

    @org.junit.jupiter.api.io.TempDir
    java.nio.file.Path tempDir;

    private MockedStatic<AiConfig> aiConfigMockedStatic;
    private String previousOpenAiKey;
    private String previousPreferencesPath;
    private String previousSessionsDir;
    private String previousFirstRunStatePath;
    private boolean reduceMotionEnabled;
    private String sessionsSidebarWidth = "";

    @BeforeEach
    void setUp() {
        if (org.apache.jmeter.util.JMeterUtils.getJMeterProperties() == null) {
            org.apache.jmeter.util.JMeterUtils.loadJMeterProperties(
                    "src/test/resources/org/apache/jmeter/jmeter.properties");
        }
        previousOpenAiKey = org.apache.jmeter.util.JMeterUtils.getProperty("openai.api.key");
        previousPreferencesPath = System.getProperty(ModelSelectorPreferences.PATH_PROPERTY);
        previousSessionsDir = System.getProperty(ConversationStore.DIR_PROPERTY);
        previousFirstRunStatePath = System.getProperty(
                org.qainsights.jmeter.ai.service.firstrun.FirstRunState.STATE_FILE_PROPERTY);
        // keep the panel's model-selector preferences out of the real user home
        System.setProperty(ModelSelectorPreferences.PATH_PROPERTY,
                tempDir.resolve("preferences.json").toString());
        System.setProperty(ConversationStore.DIR_PROPERTY,
                tempDir.resolve("sessions").toString());
        System.setProperty(org.qainsights.jmeter.ai.service.firstrun.FirstRunState.STATE_FILE_PROPERTY,
                tempDir.resolve("first-run-state").toString());
        restoreSessions = false;
        reduceMotionEnabled = false;
        aiConfigMockedStatic = mockPanelConfig();
    }

    private MockedStatic<AiConfig> mockPanelConfig() {
        MockedStatic<AiConfig> config = mockStatic(AiConfig.class);
        config.when(AiConfig::isStreamingEnabled).thenAnswer(invocation -> streamingEnabled);
        config.when(() -> AiConfig.getProperty(anyString(), anyString())).thenAnswer(invocation -> {
            String key = invocation.getArgument(0);
            String defaultValue = invocation.getArgument(1);
            if (key.equals(MotionTokens.REDUCE_MOTION_KEY)) return String.valueOf(reduceMotionEnabled);
            if (key.equals("jmeter.ai.service.type")) return freeOnly ? "" : "openai";
            if (key.equals("openai.api.key")) return freeOnly ? "" : "test-key";
            if (key.equals("openai.default.model")) return "gpt-4o";
            if (key.equals("jmeter.ai.starter.enabled")) return String.valueOf(starterEnabled);
            if (key.equals(ConversationStore.RESTORE_PROPERTY)) return String.valueOf(restoreSessions);
            if (key.equals("jmeter.ai.record.enabled")) return String.valueOf(recordingEnabled);
            if (key.equals(MessageDelivery.KEY)) return delivery.value;
            if (key.equals(AiChatPanel.SIDEBAR_WIDTH_PROPERTY)) return sessionsSidebarWidth;
            if (key.equals(org.qainsights.jmeter.ai.service.prompts.NextStep.ENABLED_KEY)) {
                return String.valueOf(nextSteps);
            }
            return defaultValue;
        });
        return config;
    }

    @AfterEach
    void tearDown() {
        if (org.apache.jmeter.util.JMeterUtils.getJMeterProperties() != null) {
            if (previousOpenAiKey == null) {
                org.apache.jmeter.util.JMeterUtils.getJMeterProperties().remove("openai.api.key");
            } else {
                org.apache.jmeter.util.JMeterUtils.setProperty("openai.api.key", previousOpenAiKey);
            }
        }
        restoreSystemProperty(ModelSelectorPreferences.PATH_PROPERTY, previousPreferencesPath);
        restoreSystemProperty(ConversationStore.DIR_PROPERTY, previousSessionsDir);
        restoreSystemProperty(
                org.qainsights.jmeter.ai.service.firstrun.FirstRunState.STATE_FILE_PROPERTY,
                previousFirstRunStatePath);
        if (aiConfigMockedStatic != null) {
            aiConfigMockedStatic.close();
        }
        System.clearProperty(ConversationStore.DIR_PROPERTY);
        System.clearProperty(ModelSelectorPreferences.PATH_PROPERTY);
    }

    @Test
    void jsr223KeepsTheConfiguredServiceUntilChatIsOpened() throws Exception {
        onEdtWithPanelConfig(() -> {
            try (var menu = mockStatic(JSR223ContextMenu.class)) {
                AiChatPanel panel = new AiChatPanel();
                ModelSelectorPanel models = findComponent(panel, ModelSelectorPanel.class);
                models.setModels(List.of("openai:gpt-4o"), "openai:gpt-4o");
                setModelsDiscovered(panel);
                menu.verifyNoInteractions();

                panel.addNotify();
                try {
                    var service = panel.resolveAiService("openai:gpt-4o");
                    assertNotNull(service);
                    menu.verify(() -> JSR223ContextMenu.updateService(service, "gpt-4o"));

                    panel.removeNotify();
                    panel.addNotify();
                    menu.verifyNoMoreInteractions();
                } finally {
                    panel.removeNotify();
                }
            }
        });
    }

    @Test
    void freshPanelDisplaysFirstRunWizardInsideWelcomePanel() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = new AiChatPanel();
            assertTrue(panel.isFirstRunWizardActive());
            WelcomePanel welcome = findComponent(panel, WelcomePanel.class);
            assertNotNull(welcome);
            assertNotNull(welcome.wizardCard());
        });
    }

    @Test
    void skippingFirstRunWizardDismissesStateAndRestoresUseCaseGrid() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = new AiChatPanel();
            WelcomePanel welcome = findComponent(panel, WelcomePanel.class);
            assertNotNull(welcome);
            FirstRunWizardCard wizard = welcome.wizardCard();
            assertNotNull(wizard);

            wizard.skipButton().doClick();

            assertFalse(panel.isFirstRunWizardActive());
            assertEquals(org.qainsights.jmeter.ai.service.firstrun.FirstRunState.Status.DISMISSED,
                    new org.qainsights.jmeter.ai.service.firstrun.FirstRunState().status());
            WelcomePanel refreshedWelcome = findComponent(panel, WelcomePanel.class);
            assertNotNull(refreshedWelcome);
            assertNull(refreshedWelcome.wizardCard());
            assertNotNull(findComponent(panel, WelcomeUseCaseGrid.class));
        });
    }

    @Test
    void startGuidedFirstRunReplaysWizardAfterDismissal() throws Exception {
        onEdtWithPanelConfig(() -> {
            new org.qainsights.jmeter.ai.service.firstrun.FirstRunState().markDismissed();
            AiChatPanel panel = new AiChatPanel();
            assertFalse(panel.isFirstRunWizardActive());

            panel.startGuidedFirstRun();

            assertTrue(panel.isFirstRunWizardActive());
            WelcomePanel welcome = findComponent(panel, WelcomePanel.class);
            assertNotNull(welcome);
            assertNotNull(welcome.wizardCard());
        });
    }

    @Test
    void freeOnlyFreshPanelStartsWizardOnTargetStepForOneClickDemo() throws Exception {
        freeOnly = true;
        starterEnabled = true;
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = new AiChatPanel();
            assertTrue(panel.isFirstRunWizardActive());
            WelcomePanel welcome = findComponent(panel, WelcomePanel.class);
            assertNotNull(welcome);
            FirstRunWizardCard wizard = welcome.wizardCard();
            assertNotNull(wizard);
            assertEquals(FirstRunWizardCard.Step.TARGET, wizard.currentStep());
            assertTrue(wizard.buildAndRunButton().isEnabled());
        });
    }

    @Test
    void disabledFreeNoProviderStartsWizardOnProviderStep() throws Exception {
        freeOnly = true;
        starterEnabled = false;
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = new AiChatPanel();
            assertTrue(panel.isFirstRunWizardActive());
            WelcomePanel welcome = findComponent(panel, WelcomePanel.class);
            assertNotNull(welcome);
            FirstRunWizardCard wizard = welcome.wizardCard();
            assertNotNull(wizard);
            assertEquals(FirstRunWizardCard.Step.PROVIDER, wizard.currentStep());
        });
    }

    private static void restoreSystemProperty(String key, String value) {
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }

    private static void restoreRuntimeProperty(String key, Object value) {
        java.util.Properties properties = org.apache.jmeter.util.JMeterUtils.getJMeterProperties();
        if (value == null) {
            properties.remove(key);
        } else {
            properties.put(key, value);
        }
    }

    private boolean restoreSessions;
    private boolean freeOnly;
    private boolean starterEnabled = true;
    private boolean recordingEnabled;
    private boolean streamingEnabled;
    private boolean nextSteps;
    private MessageDelivery delivery = MessageDelivery.QUEUE;

    @Test
    void immediateChatCapturesModelAndHistoryAndSavesRepliesInSendOrder() throws Exception {
        delivery = MessageDelivery.IMMEDIATE;
        streamingEnabled = true;
        var requests = new java.util.ArrayList<ImmediateRequest>();
        AiChatPanel panel = callOnEdtWithPanelConfig(() -> {
            var chat = immediateTestPanel(requests);
            send(chat, "first question");
            assertEquals("first question", findComponent(chat, TranscriptView.class).getCard(0).getText());
            findComponent(chat, ModelSelectorPanel.class).applyIfAvailable("openai:other");
            send(chat, "second question");
            send(chat, "third question");
            send(chat, "fourth question");
            assertEquals(3, requests.size());
            assertTrue(hasLabel(findComponent(chat, QueueStrip.class), "1 queued"));
            assertEquals("gpt-4o", requests.get(0).model());
            assertEquals("other", requests.get(1).model());
            assertEquals(List.of("second question"), requests.get(1).history());
            List<String> pending = List.of("first question", "second question", "third question");
            var snapshot = chat.buildSession();
            assertEquals(pending, snapshot.toHistory());
            assertEquals(pending, ConversationStore.open().load(snapshot.id()).orElseThrow().toHistory());
            requests.get(1).token().accept("second answer");
            requests.get(1).done().run();
            flushImmediateCallbacks();
            assertEquals(4, requests.size());
            assertEquals(List.of("fourth question"), requests.get(3).history());
            send(chat, "fifth question");
            requests.get(2).token().accept("third answer");
            requests.get(2).done().run();
            flushImmediateCallbacks();
            assertEquals(List.of("second question", "second answer", "fifth question"), requests.get(4).history());
            requests.get(4).token().accept("fifth answer");
            requests.get(4).done().run();
            requests.get(3).token().accept("fourth answer");
            requests.get(3).done().run();
            requests.get(0).token().accept("first answer");
            requests.get(0).done().run();
            flushImmediateCallbacks();
            List<String> expected = List.of("first question", "first answer", "second question", "second answer",
                    "third question", "third answer", "fourth question", "fourth answer",
                    "fifth question", "fifth answer");
            assertEquals(expected, chat.getConversationHistory());
            return chat;
        });
        onEdtWithPanelConfig(() -> {
            var saved = ConversationStore.open().load(panel.buildSession().id()).orElseThrow();
            assertEquals(panel.getConversationHistory(), saved.turns().stream().map(turn -> turn.text()).toList());
        });
    }

    @Test
    void messageBoxTellsScreenReadersWhenTheLastImmediateReplyEnds() throws Exception {
        delivery = MessageDelivery.IMMEDIATE;
        streamingEnabled = true;
        onEdtWithPanelConfig(() -> {
            JFrame frame = new JFrame();
            try {
                var requests = new java.util.ArrayList<ImmediateRequest>();
                AiChatPanel chat = immediateTestPanel(requests);
                frame.add(chat);
                frame.setSize(500, 600);
                frame.setVisible(true);
                var context = ((RichComposerPane) panelField(chat, "messageField")).getAccessibleContext();
                send(chat, "first question");
                send(chat, "second question");

                requests.get(0).token().accept("first answer");
                requests.get(0).done().run();
                flushImmediateCallbacks();
                assertEquals("Feather Wand is working.", context.getAccessibleDescription());

                requests.get(1).token().accept("second answer");
                requests.get(1).done().run();
                flushImmediateCallbacks();
                assertEquals("Feather Wand has finished.", context.getAccessibleDescription());
            } finally {
                frame.dispose();
            }
        });
    }

    @Test
    void immediateChatAddsPlanOutlineToTheRequestWithoutSavingIt() throws Exception {
        delivery = MessageDelivery.IMMEDIATE;
        streamingEnabled = true;
        onEdtWithPanelConfig(() -> {
            try (var outline = mockStatic(PlanOutline.class, CALLS_REAL_METHODS)) {
                outline.when(PlanOutline::current).thenReturn("plan outline");
                var requests = new java.util.ArrayList<ImmediateRequest>();
                AiChatPanel chat = immediateTestPanel(requests);

                send(chat, "question");

                assertEquals(List.of("plan outline\n\nQuestion: question"), requests.get(0).history());
                assertEquals(List.of("question"), chat.getConversationHistory());
                var saved = ConversationStore.open().load(chat.buildSession().id()).orElseThrow();
                assertEquals(List.of("question"), saved.toHistory());
            }
        });
    }

    @Test
    void serialChatAddsPlanOutlineToTheProviderRequestWithoutSavingIt() throws Exception {
        streamingEnabled = true;
        record Request(List<String> history) {}
        var requests = new java.util.ArrayList<Request>();
        var router = mock(AiResponseRouter.class);
        when(router.resolveAiService(anyString())).thenReturn(mock(org.qainsights.jmeter.ai.service.AiService.class));
        when(router.generateStreamResponse(anyString(), any(), any(), any(), any(), any())).thenAnswer(call -> {
            requests.add(new Request(call.getArgument(1)));
            return (Runnable) () -> { };
        });
        onEdtWithPanelConfig(() -> {
            try (var outline = mockStatic(PlanOutline.class, CALLS_REAL_METHODS)) {
                outline.when(PlanOutline::current).thenReturn("plan outline");
                AiChatPanel chat = new AiChatPanel();
                ((java.util.concurrent.atomic.AtomicInteger) panelField(chat, "modelLoadGeneration"))
                        .incrementAndGet();
                var routerField = AiChatPanel.class.getDeclaredField("aiResponseRouter");
                routerField.setAccessible(true);
                routerField.set(chat, router);
                findComponent(chat, ModelSelectorPanel.class).setModels(List.of("openai:gpt-4o"), "openai:gpt-4o");
                findComponent(chat, InteractionModeSelector.class).chatButton().doClick(0);
                send(chat, "question");

                assertEquals(List.of(new Request(List.of("plan outline\n\nQuestion: question"))), requests);
                assertEquals(List.of("question"), chat.getConversationHistory());
                var saved = ConversationStore.open().load(chat.buildSession().id()).orElseThrow();
                assertEquals(List.of("question"), saved.toHistory());
            }
        });
    }

    @Test
    void immediateChatKeepsThePlanFromSendTimeWhenAnAnswerFinishesAfterAPlanSwitch() throws Exception {
        delivery = MessageDelivery.IMMEDIATE;
        streamingEnabled = true;
        onEdtWithPanelConfig(() -> {
            var requests = new java.util.ArrayList<ImmediateRequest>();
            AiChatPanel chat = immediateTestPanel(requests);
            var original = new TestPlanContext("unsaved:original", "Original");
            var replacement = new TestPlanContext("/replacement.jmx", "replacement.jmx");
            try (var plan = mockStatic(TestPlanContext.class, CALLS_REAL_METHODS)) {
                plan.when(TestPlanContext::current).thenReturn(original);
                send(chat, "original question");
                assertEquals(original.key(), chat.buildSession().testPlanKey());
                plan.when(TestPlanContext::current).thenReturn(replacement);
                requests.get(0).token().accept("original answer");
                requests.get(0).done().run();
                flushImmediateCallbacks();
                var saved = ConversationStore.open().load(chat.buildSession().id()).orElseThrow();
                assertEquals(original.key(), saved.testPlanKey());
                assertEquals(original.displayName(), saved.testPlanName());
                assertEquals(List.of("original question", "original answer"), saved.toHistory());
            }
        });
    }

    @Test
    void immediateChatRecognizesFirstSaveOnlyForTheSamePlanRoot() throws Exception {
        delivery = MessageDelivery.IMMEDIATE;
        streamingEnabled = true;
        onEdtWithPanelConfig(() -> {
            for (boolean replacePlan : List.of(false, true)) {
                var requests = new java.util.ArrayList<ImmediateRequest>();
                AiChatPanel chat = immediateTestPanel(requests);
                var gui = mock(GuiPackage.class);
                var draft = new org.apache.jmeter.testelement.TestPlan();
                draft.setName("Draft");
                var tree = new org.apache.jmeter.gui.tree.JMeterTreeModel(draft);
                when(gui.getTreeModel()).thenReturn(tree);
                try (var singleton = mockStatic(GuiPackage.class)) {
                    singleton.when(GuiPackage::getInstance).thenReturn(gui);
                    send(chat, "question before first save");
                    String draftKey = chat.buildSession().testPlanKey();
                    assertTrue(draftKey.startsWith("unsaved:"), draftKey);
                    when(gui.getTestPlanFile()).thenReturn("saved.jmx");
                    if (replacePlan) {
                        tree.clearTestPlan(new org.apache.jmeter.testelement.TestPlan());
                    }
                    requests.get(0).done().run();
                    flushImmediateCallbacks();
                    var saved = ConversationStore.open().load(chat.buildSession().id()).orElseThrow();
                    assertEquals(replacePlan ? draftKey : TestPlanContext.fromFilePath("saved.jmx").key(),
                            saved.testPlanKey());
                }
            }
        });
    }

    @Test
    void immediateChatIncludesTheUnansweredPromptFromAFork() throws Exception {
        delivery = MessageDelivery.IMMEDIATE;
        streamingEnabled = true;
        onEdtWithPanelConfig(() -> {
            var requests = new java.util.ArrayList<ImmediateRequest>();
            AiChatPanel original = immediateTestPanel(requests);
            send(original, "question still streaming");
            var forked = ConversationStore.open().fork(original.buildSession().id()).orElseThrow();
            AiChatPanel fork = immediateTestPanel(requests);
            fork.restoreSession(forked);
            send(fork, "follow-up in the fork");
            assertEquals(List.of("question still streaming",
                    org.qainsights.jmeter.ai.service.HistoryWindow.FAILED_REPLY, "follow-up in the fork"),
                    requests.get(1).history());
        });
    }

    @Test
    void restoredShortcutsFollowCompletionEvenForPartialTextAndTroubleshootingAnswers() throws Exception {
        delivery = MessageDelivery.IMMEDIATE;
        streamingEnabled = true;
        onEdtWithPanelConfig(() -> {
            var requests = new java.util.ArrayList<ImmediateRequest>();
            AiChatPanel chat = immediateTestPanel(requests);
            send(chat, "first");
            send(chat, "second");
            send(chat, "third");
            requests.get(0).token().accept("Partial text");
            flushImmediateCallbacks();
            var view = findComponent(chat, TranscriptView.class);
            findButtonByText(view, "Stop").doClick(0);
            requests.get(0).done().run();
            requests.get(1).token().accept("Error: connection refused. Check the port.");
            requests.get(1).done().run();
            requests.get(2).token().accept("<next>Run it</next>");
            requests.get(2).done().run();
            flushImmediateCallbacks();
            assertFalse(view.getCard(5).actionsBar().hasQuickReplies());

            var saved = ConversationStore.open().load(chat.buildSession().id()).orElseThrow();
            var reopened = queueTestPanel();
            reopened.restoreSession(saved);
            var restored = findComponent(reopened, TranscriptView.class);
            assertEquals("Partial text", restored.getCard(1).getText());
            assertFalse(restored.getCard(1).actionsBar().hasQuickReplies());
            assertTrue(restored.getCard(3).actionsBar().hasQuickReplies());
            assertFalse(restored.getCard(5).actionsBar().hasQuickReplies());
        });
    }

    @Test
    void immediateChatStopsOnlyTheTargetAndIgnoresLateCallbacks() throws Exception {
        delivery = MessageDelivery.IMMEDIATE;
        streamingEnabled = true;
        onEdtWithPanelConfig(() -> {
            var requests = new java.util.ArrayList<ImmediateRequest>();
            AiChatPanel chat = immediateTestPanel(requests);
            send(chat, "first");
            send(chat, "second");
            send(chat, "third");
            send(chat, "fourth");
            var transcript = findComponent(chat, TranscriptView.class);
            findButtonByText(transcript, "Stop").doClick(0);
            assertTrue(requests.get(0).stopped().get());
            chat.stopCurrentResponse();
            assertTrue(requests.get(2).stopped().get());
            assertFalse(requests.get(1).stopped().get());
            requests.get(1).token().accept("kept");
            requests.get(1).done().run();
            flushImmediateCallbacks();
            assertEquals(4, requests.size());
            assertEquals(List.of("fourth"), requests.get(3).history());
            requests.get(0).token().accept("late text");
            requests.get(0).done().run();
            requests.get(0).done().run();
            requests.get(2).done().run();
            requests.get(3).token().accept("fourth answer");
            requests.get(3).done().run();
            flushImmediateCallbacks();
            assertEquals(List.of("first", AiChatPanel.STOPPED_REPLY, "second", "kept",
                    "third", AiChatPanel.STOPPED_REPLY, "fourth", "fourth answer"), chat.getConversationHistory());
        });
    }

    @Test
    void resumingImmediateChatFillsAllAvailableSlots() throws Exception {
        delivery = MessageDelivery.IMMEDIATE;
        streamingEnabled = true;
        onEdtWithPanelConfig(() -> {
            var requests = new java.util.ArrayList<ImmediateRequest>();
            AiChatPanel chat = immediateTestPanel(requests);
            for (int i = 0; i < 7; i++) {
                send(chat, "question " + i);
            }
            assertEquals(3, requests.size());
            var field = AiChatPanel.class.getDeclaredField("submissions");
            field.setAccessible(true);
            ((SubmissionQueue<?>) field.get(chat)).pause();
            requests.forEach(request -> request.done().run());
            flushImmediateCallbacks();
            assertEquals(3, requests.size());
            QueueStrip strip = findComponent(chat, QueueStrip.class);
            findButtonByText(strip, "Resume").doClick(0);
            assertEquals(6, requests.size());
            assertTrue(hasLabel(strip, "1 queued"));
        });
    }

    private record ImmediateRequest(String model, List<String> history, Consumer<String> token, Runnable done,
                                    java.util.concurrent.atomic.AtomicBoolean stopped) {}

    @Test
    void immediateChatQueuesAnAdapterThatDoesNotSupportConcurrentRequests() throws Exception {
        delivery = MessageDelivery.IMMEDIATE;
        streamingEnabled = true;
        onEdtWithPanelConfig(() -> {
            var requests = new java.util.ArrayList<ImmediateRequest>();
            AiChatPanel chat = immediateTestPanel(requests);
            var router = (AiResponseRouter) panelField(chat, "aiResponseRouter");
            when(router.generateStreamResponse(eq("google:gemini"), any(), any(), any(), any(), any()))
                    .thenReturn(() -> { });
            send(chat, "stream first");
            findComponent(chat, ModelSelectorPanel.class).applyIfAvailable("google:gemini");
            send(chat, "serial follow-up");
            assertEquals(1, requests.size());
            assertTrue(hasLabel(findComponent(chat, QueueStrip.class),
                    "This provider or setting sends one reply at a time."));
            requests.get(0).token().accept("first answer");
            requests.get(0).done().run();
            flushImmediateCallbacks();
            verify(router).generateStreamResponse(eq("google:gemini"),
                    eq(List.of("stream first", "first answer", "serial follow-up")), any(), any(), any(), any());
        });
    }

    @Test
    void immediateChatStopsAgentAndWaitsForCompletionBeforeSendingPreservingUndo() throws Exception {
        delivery = MessageDelivery.IMMEDIATE;
        streamingEnabled = true;
        onEdtWithPanelConfig(() -> {
            var requests = new java.util.ArrayList<ImmediateRequest>();
            AiChatPanel chat = immediateTestPanel(requests);
            var modes = findComponent(chat, InteractionModeSelector.class);
            var dispatcher = mock(CommandDispatcher.class);
            var dispatcherField = AiChatPanel.class.getDeclaredField("commandDispatcher");
            dispatcherField.setAccessible(true);
            dispatcherField.set(chat, dispatcher);
            modes.agentButton().doClick(0);
            send(chat, "agent edit");
            verify(dispatcher).dispatch("agent edit", "agent edit", null);
            chat.addUserToConversationHistory("agent edit");
            var undoScope = chat.beginAgentUndoScope();
            var stopped = new java.util.concurrent.atomic.AtomicBoolean();
            chat.setCancelHandle(() -> stopped.set(true));
            modes.chatButton().doClick(0);
            send(chat, "chat follow-up");
            assertTrue(stopped.get());
            chat.setInputEnabled(true);
            flushImmediateCallbacks();
            assertTrue(requests.isEmpty());
            assertTrue(undoScope.getAsBoolean());
            var undone = new java.util.concurrent.atomic.AtomicBoolean();
            chat.appendAgentUndoFooter("Changed the plan", () -> { undone.set(true); return true; }, () -> {});
            chat.requestFinished(false);
            flushImmediateCallbacks();
            assertEquals(1, requests.size());
            assertEquals(List.of("chat follow-up"), requests.get(0).history());
            requests.get(0).token().accept("reply");
            requests.get(0).done().run();
            flushImmediateCallbacks();
            findButtonByText(chat, "Undo changes").doClick(0);
            assertTrue(undone.get());
        });
    }

    @Test
    void quotingChatTextAppendsItToTheDraftAndSkipsADisabledComposer() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = queueTestPanel();
            var composer = findComponent(panel, RichComposerPane.class);
            composer.setText("Explain");

            panel.quoteIntoComposer("ramp-up period\nthink time");

            assertEquals("Explain\n\n> ramp-up period\n> think time\n\n", composer.serializedText());
            assertEquals(composer.getDocument().getLength(), composer.getCaretPosition());

            composer.setText("");
            composer.setEnabled(false);
            panel.quoteIntoComposer("ignored");

            assertEquals("", composer.serializedText());
        });
    }

    @Test
    void disablingTheComposerHidesAnOfferedQuoteButton() throws Exception {
        var panelRef = new AtomicReference<AiChatPanel>();
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = queueTestPanel();
            var transcript = findComponent(panel, TranscriptView.class);
            transcript.clearTranscript();
            transcript.addAssistantMessage("Check the assertions.");
            panel.setSize(520, 720);
            panel.addNotify();
            java.util.ArrayDeque<java.awt.Container> pending = new java.util.ArrayDeque<>(List.of(panel));
            while (!pending.isEmpty()) {
                var parent = pending.removeFirst();
                parent.doLayout();
                for (var child : parent.getComponents()) {
                    if (child instanceof java.awt.Container container) {
                        pending.add(container);
                    }
                }
            }
            var card = transcript.getCard(0);
            var body = (JTextPane) ((BorderLayout) card.getLayout()).getLayoutComponent(BorderLayout.CENTER);
            body.select(0, 5);
            body.dispatchEvent(new java.awt.event.MouseEvent(body, java.awt.event.MouseEvent.MOUSE_RELEASED,
                    System.currentTimeMillis(), 0, 1, 1, 1, 1, 1, false, java.awt.event.MouseEvent.BUTTON1));
            panelRef.set(panel);
        });
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = panelRef.get();
            var button = findComponent(panel, SelectionQuoteLayer.class).button();
            assertTrue(button.isVisible());

            findComponent(panel, RichComposerPane.class).setEnabled(false);

            assertFalse(button.isVisible());
            panel.removeNotify();
        });
    }

    @Test
    void quickRepliesPreserveDraftAndAttachmentsAndRespectPlanReview() throws Exception {
        onEdtWithPanelConfig(() -> {
            try (var stores = mockConstruction(QuickReplyStore.class,
                         (store, context) -> when(store.load()).thenReturn(QuickReplyStore.Settings.DEFAULTS));
                 var dispatchers = mockConstruction(CommandDispatcher.class);
                 var toast = mockStatic(org.qainsights.jmeter.ai.gui.ds.DsToast.class)) {
                AiChatPanel panel = queueTestPanel();
                var dispatcher = dispatchers.constructed().get(0);
                clearInvocations(dispatcher);
                var transcript = findComponent(panel, TranscriptView.class);
                transcript.addAssistantMessage("Show the ramp-up?");
                var composer = findComponent(panel, RichComposerPane.class);
                composer.setText("Draft");
                panel.attachmentRegistry().register("notes.txt", "pending",
                        org.qainsights.jmeter.ai.service.attach.FileContentPreparer.Mode.RAW);
                var strip = findComponent(panel, QuickReplyStrip.class);
                var yes = (javax.swing.JButton) strip.getComponent(0);
                var shift = new java.awt.event.ActionEvent(yes, java.awt.event.ActionEvent.ACTION_PERFORMED,
                        "edit", java.awt.event.ActionEvent.SHIFT_MASK);
                for (var listener : yes.getActionListeners()) {
                    listener.actionPerformed(shift);
                }
                assertEquals("Draft\nYes.", composer.getText());
                verifyNoInteractions(dispatcher);
                yes.doClick(0);
                verify(dispatcher).dispatch("Yes.", "Yes.", null);
                assertEquals("Draft\nYes.", composer.getText());
                assertEquals(1, panel.attachmentRegistry().pendingCount());
                panel.requestFinished(true);
                flushImmediateCallbacks();
                clearInvocations(dispatcher);
                panel.appendPlanReview(new PlanReviewCard(new PlanChangeSet(List.of()), ignored -> {}, () -> false));
                yes.doClick(0);
                toast.verify(() -> org.qainsights.jmeter.ai.gui.ds.DsToast.info(eq(panel), anyString()));
                verifyNoInteractions(dispatcher);
            }
        });
    }

    @Test
    void immediateChatDoesNotStopAnAgentWhilePlanReviewIsPending() throws Exception {
        delivery = MessageDelivery.IMMEDIATE;
        streamingEnabled = true;
        onEdtWithPanelConfig(() -> {
            var requests = new java.util.ArrayList<ImmediateRequest>();
            AiChatPanel chat = immediateTestPanel(requests);
            var modes = findComponent(chat, InteractionModeSelector.class);
            var dispatcherField = AiChatPanel.class.getDeclaredField("commandDispatcher");
            dispatcherField.setAccessible(true);
            dispatcherField.set(chat, mock(CommandDispatcher.class));
            modes.agentButton().doClick(0);
            send(chat, "agent edit");
            var cancel = mock(Runnable.class);
            chat.setCancelHandle(cancel);
            chat.appendPlanReview(new PlanReviewCard(new PlanChangeSet(List.of()), ignored -> {}, () -> false));
            modes.chatButton().doClick(0);
            send(chat, "chat follow-up");
            verifyNoInteractions(cancel);
            assertTrue(hasLabel(findComponent(chat, QueueStrip.class), "Waiting for the Plan Review decision."));
            assertTrue(requests.isEmpty());
            chat.hideStopButton();
            chat.requestFinished(true);
            flushImmediateCallbacks();
            assertEquals(1, requests.size());
        });
    }

    @Test
    void immediateChatWaitsForAnActiveTestEvenAfterAgentCompletion() throws Exception {
        delivery = MessageDelivery.IMMEDIATE;
        streamingEnabled = true;
        onEdtWithPanelConfig(() -> {
            var requests = new java.util.ArrayList<ImmediateRequest>();
            AiChatPanel chat = immediateTestPanel(requests);
            var modes = findComponent(chat, InteractionModeSelector.class);
            var dispatcher = AiChatPanel.class.getDeclaredField("commandDispatcher");
            dispatcher.setAccessible(true);
            dispatcher.set(chat, mock(CommandDispatcher.class));
            modes.agentButton().doClick(0);
            send(chat, "agent running a test");
            var cancel = mock(Runnable.class);
            chat.setCancelHandle(cancel);
            modes.chatButton().doClick(0);
            try (var run = mockStatic(org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner.class)) {
                run.when(org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner::hasActiveRun).thenReturn(true);
                send(chat, "chat follow-up");
                verifyNoInteractions(cancel);
                assertTrue(hasLabel(findComponent(chat, QueueStrip.class), "Waiting for the active test run."));
                chat.hideStopButton();
                chat.requestFinished(true);
                flushImmediateCallbacks();
                assertTrue(requests.isEmpty());
                run.when(org.qainsights.jmeter.ai.agent.jmeter.TestPlanRunner::hasActiveRun).thenReturn(false);
                findButtonByText(findComponent(chat, QueueStrip.class), "Resume").doClick(0);
                assertEquals(1, requests.size());
            }
        });
    }

    @Test
    void immediateChatOffersTheNextStepOfTheLastReplyAndHidesTheTag() throws Exception {
        delivery = MessageDelivery.IMMEDIATE;
        streamingEnabled = true;
        nextSteps = true;
        onEdtWithPanelConfig(() -> {
            var requests = new java.util.ArrayList<ImmediateRequest>();
            AiChatPanel chat = immediateTestPanel(requests);
            var composer = findComponent(chat, RichComposerPane.class);
            send(chat, "first question");
            send(chat, "second question");
            assertEquals(2, requests.size());
            assertTrue(requests.get(1).history().get(requests.get(1).history().size() - 1)
                    .startsWith("second question\n\n[Reply format:"));

            requests.get(0).token().accept("First answer.\n<ne");
            requests.get(0).token().accept("xt>Not offered while another reply runs</next>");
            requests.get(0).done().run();
            flushImmediateCallbacks();
            assertEquals("", composer.getSuggestion());

            requests.get(1).token().accept("Second answer.\n<next>Run it with 5 users</next>");
            requests.get(1).done().run();
            flushImmediateCallbacks();
            assertEquals("Run it with 5 users", composer.getSuggestion());
            assertFalse(transcriptText(chat).contains("<ne"));
            assertFalse(String.join("\n", chat.getConversationHistory()).contains("next>"));
            assertFalse(String.join("\n", chat.getConversationHistory()).contains("Reply format"));
        });
    }

    @Test
    void stoppingAnImmediateReplyMidTagKeepsTheTagOutOfTheTranscriptAndHistory() throws Exception {
        delivery = MessageDelivery.IMMEDIATE;
        streamingEnabled = true;
        nextSteps = true;
        onEdtWithPanelConfig(() -> {
            var requests = new java.util.ArrayList<ImmediateRequest>();
            AiChatPanel chat = immediateTestPanel(requests);
            send(chat, "first question");
            requests.get(0).token().accept("Partial answer.\n<next>Run it wi");
            flushImmediateCallbacks();
            chat.stopCurrentResponse();
            requests.get(0).done().run();
            flushImmediateCallbacks();
            assertTrue(requests.get(0).stopped().get());
            assertFalse(transcriptText(chat).contains("Run it wi"));
            assertEquals(List.of("first question", "Partial answer.\n"), chat.getConversationHistory());
            assertEquals("", findComponent(chat, RichComposerPane.class).getSuggestion());
        });
    }

    private AiChatPanel immediateTestPanel(List<ImmediateRequest> requests) throws Exception {
        AiChatPanel chat = queueTestPanel();
        var models = findComponent(chat, ModelSelectorPanel.class);
        models.setModels(List.of("openai:gpt-4o", "openai:other", "google:gemini"), "openai:gpt-4o");
        findComponent(chat, InteractionModeSelector.class).chatButton().doClick(0);
        var router = (AiResponseRouter) panelField(chat, "aiResponseRouter");
        var service = mock(org.qainsights.jmeter.ai.service.AiService.class);
        when(router.concurrentChatStream(org.mockito.ArgumentMatchers.startsWith("openai:"))).thenAnswer(call -> {
            String model = call.getArgument(0);
            return new AiResponseRouter.ChatStream(model, model.substring("openai:".length()), service);
        });
        when(service.generateStreamResponse(any(), anyString(), any(), any(), any())).thenAnswer(call -> {
            var stopped = new java.util.concurrent.atomic.AtomicBoolean();
            requests.add(new ImmediateRequest(call.getArgument(1), call.getArgument(0), call.getArgument(2),
                    call.getArgument(3), stopped));
            return (Runnable) () -> stopped.set(true);
        });
        return chat;
    }

    private static void send(AiChatPanel chat, String message) {
        findComponent(chat, RichComposerPane.class).setText(message);
        findComponent(chat, InputOptionsRow.class).sendButton().doClick(0);
    }

    private static void flushImmediateCallbacks() {
        var loop = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
        SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(loop::exit)));
        loop.enter();
    }

    @Test
    void upAndDownStepThroughTheMessagesSentInThisConversation() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = queueTestPanel();
            var composer = findComponent(panel, RichComposerPane.class);
            pressComposerKey(composer, KeyEvent.VK_UP, 0);
            assertEquals("", composer.getText());

            panel.onUserSubmission("first");
            panel.onUserSubmission("second");
            pressComposerKey(composer, KeyEvent.VK_DOWN, 0);
            assertEquals("", composer.getText());
            pressComposerKey(composer, KeyEvent.VK_UP, 0);
            assertEquals("second", composer.getText());
            pressComposerKey(composer, KeyEvent.VK_UP, 0);
            assertEquals("first", composer.getText());
            pressComposerKey(composer, KeyEvent.VK_UP, 0);
            assertEquals("first", composer.getText());
            pressComposerKey(composer, KeyEvent.VK_DOWN, 0);
            assertEquals("second", composer.getText());

            composer.setText("second, edited");
            pressComposerKey(composer, KeyEvent.VK_UP, 0);
            pressComposerKey(composer, KeyEvent.VK_DOWN, 0);
            assertEquals("second, edited", composer.getText());

            composer.setText("");
            pressComposerKey(composer, KeyEvent.VK_UP, 0);
            assertEquals("second", composer.getText());
            pressComposerKey(composer, KeyEvent.VK_DOWN, 0);
            assertEquals("", composer.getText());

            panel.onUserSubmission("see https://github.com/QAInsights/jmeter-ai/issues/1");
            pressComposerKey(composer, KeyEvent.VK_UP, 0);
            assertFalse(composer.getText().isEmpty());
            pressComposerKey(composer, KeyEvent.VK_UP, 0);
            assertEquals("second", composer.getText());

            composer.setText("");
            pressComposerKey(composer, KeyEvent.VK_UP, 0);
            String recalled = composer.getText();
            panel.onUserSubmission("a revision");
            composer.setText(recalled);
            pressComposerKey(composer, KeyEvent.VK_UP, 0);
            assertEquals(recalled, composer.getText());
            composer.setText("");
            composer.setSuggestion("Run it with 5 users");
            pressComposerKey(composer, KeyEvent.VK_UP, 0);
            pressComposerKey(composer, KeyEvent.VK_DOWN, 0);
            assertEquals("", composer.getText());
            assertEquals("Run it with 5 users", composer.getSuggestion());
            composer.setText("typed");
            assertEquals("", composer.getSuggestion());
            composer.setText("");

            panel.onUserSubmission("@fix");
            pressComposerKey(composer, KeyEvent.VK_UP, 0);
            assertEquals("@fix", composer.getText());
            flushImmediateCallbacks();
            pressComposerKey(composer, KeyEvent.VK_UP, 0);
            assertNotEquals("@fix", composer.getText());

            panel.startNewConversation();
            composer.setText("");
            pressComposerKey(composer, KeyEvent.VK_UP, 0);
            assertEquals("", composer.getText());
        });
    }

    @Test
    void switchingSuggestionsOffRemovesTheOneOnOffer() throws Exception {
        java.nio.file.Path props = java.nio.file.Files.createTempFile("next-step", ".properties");
        try {
            onEdtWithPanelConfig(() -> {
                AiChatPanel panel = queueTestPanel();
                var composer = findComponent(panel,
                        org.qainsights.jmeter.ai.gui.composer.RichComposerPane.class);
                composer.setSuggestion("Run it with 5 users");
                javax.swing.JMenu menu = PreferencesMenuBuilder.build(panel, null, props);
                for (int index = 0; index < menu.getItemCount(); index++) {
                    if ("Suggest next message".equals(menu.getItem(index).getText())) {
                        menu.getItem(index).setSelected(true);
                        menu.getItem(index).doClick(0);
                    }
                }
                assertEquals("", composer.getSuggestion());
            });
        } finally {
            org.apache.jmeter.util.JMeterUtils.getJMeterProperties().remove(
                    org.qainsights.jmeter.ai.service.prompts.NextStep.ENABLED_KEY);
            java.nio.file.Files.deleteIfExists(props);
        }
    }

    @Test
    void composerHintTracksDeliveryModeAndRequestCompletion() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = queueTestPanel();
            var row = findComponent(panel, InputOptionsRow.class);
            assertEquals("Send message", row.sendButton().getToolTipText());
            panel.setInputEnabled(false);
            assertTrue(row.sendButton().getAccessibleContext().getAccessibleDescription().contains("Enter"));
            assertEquals("Queue a follow-up…", findComponent(panel, RichComposerPane.class).getPlaceholder());
            assertEquals("Queue message", row.sendButton().getToolTipText());
            assertEquals("Queue message", row.sendButton().getAccessibleContext().getAccessibleName());

            delivery = MessageDelivery.IMMEDIATE;
            panel.refreshDeliveryPreference();
            assertTrue(row.sendButton().getAccessibleContext().getAccessibleDescription().contains("Shift+Enter"));
            delivery = MessageDelivery.QUEUE;
            panel.refreshDeliveryPreference();
            assertEquals("Queue message", row.sendButton().getToolTipText());
            panel.setInputEnabled(true);
            assertEquals("Send message", row.sendButton().getToolTipText());
            assertTrue(row.sendButton().getAccessibleContext().getAccessibleDescription().contains("Shift+Enter"));
        });
    }

    @Test
    void queuesComposerMessagesWithTheirOwnModelAndAttachmentsAndUsesCompletedHistory() throws Exception {
        streamingEnabled = true;
        record Request(String model, List<String> history, Consumer<String> token, Runnable done) {}
        var requests = new java.util.ArrayList<Request>();
        var router = mock(AiResponseRouter.class);
        var service = mock(org.qainsights.jmeter.ai.service.AiService.class);
        when(router.resolveAiService(anyString())).thenReturn(service);
        when(router.generateStreamResponse(anyString(), any(), any(), any(), any(), any()))
                .thenAnswer(call -> {
                    requests.add(new Request(call.getArgument(0), call.getArgument(1),
                            call.getArgument(2), call.getArgument(4)));
                    return (Runnable) () -> { };
                });
        AiChatPanel panel = callOnEdtWithPanelConfig(() -> {
            AiChatPanel chat = new AiChatPanel();
            ((java.util.concurrent.atomic.AtomicInteger) panelField(chat, "modelLoadGeneration"))
                    .incrementAndGet();
            var field = AiChatPanel.class.getDeclaredField("aiResponseRouter");
            field.setAccessible(true);
            field.set(chat, router);
            var models = findComponent(chat, ModelSelectorPanel.class);
            models.setModels(List.of("openai:gpt-4o", "openai:gpt-4o-mini"), "openai:gpt-4o");
            findComponent(chat, InteractionModeSelector.class).chatButton().doClick(0);
            var row = findComponent(chat, InputOptionsRow.class);
            var composer = findComponent(chat, RichComposerPane.class);
            composer.setText("first question");
            row.sendButton().doClick(0);
            assertTrue(row.isStopShowing());
            assertFalse(row.sendButton().isVisible(), "Only Stop should show until there is a draft");
            models.applyIfAvailable("openai:gpt-4o-mini");
            assertEquals("openai:gpt-4o-mini", chat.getPickerModel());
            assertEquals("openai:gpt-4o", chat.getSelectedModel());
            var file = chat.attachmentRegistry().register("fixture.txt", "fixture contents",
                    org.qainsights.jmeter.ai.service.attach.FileContentPreparer.Mode.RAW);
            findComponent(chat, AttachmentBar.class).addChip(file);
            assertTrue(row.sendButton().isVisible(), "An attachment alone is a sendable draft");
            assertTrue(row.sendButton().isEnabled());
            composer.setText("follow-up question");
            row.sendButton().doClick(0);
            models.applyIfAvailable("openai:gpt-4o");
            QueueStrip queue = findComponent(chat, QueueStrip.class);
            assertTrue(queue.isVisible());
            assertTrue(hasLabel(queue, "1 queued"));
            assertTrue(hasLabel(queue, "follow-up question · fixture.txt"));
            assertTrue(hasLabel(queue, "gpt-4o-mini"));
            assertEquals(List.of("first question"), chat.getConversationHistory());
            assertTrue(chat.buildSession().attachments().isEmpty());
            assertEquals(1, requests.size(), () -> org.mockito.Mockito.mockingDetails(router).printInvocations());
            return chat;
        });
        onEdtWithPanelConfig(() -> {
            requests.get(0).token().accept("first answer");
            requests.get(0).done().run();
            var completion = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue()
                    .createSecondaryLoop();
            SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(
                    () -> SwingUtilities.invokeLater(completion::exit)));
            completion.enter();
            assertEquals(2, requests.size());
            assertEquals("openai:gpt-4o-mini", requests.get(1).model());
            assertEquals(List.of("first question", "first answer", "follow-up question [file:f1]"),
                    requests.get(1).history());
            assertEquals(1, panel.buildSession().attachments().size());
            assertFalse(findComponent(panel, QueueStrip.class).isVisible());
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"xt>", "xt"})
    void streamedReplyOffersItsNextStepInTheComposerAndHidesTheTagEverywhere(String ending) throws Exception {
        streamingEnabled = true;
        nextSteps = true;
        record Request(List<String> history, Consumer<String> token, Runnable done) {}
        var requests = new java.util.ArrayList<Request>();
        var router = mock(AiResponseRouter.class);
        var service = mock(org.qainsights.jmeter.ai.service.AiService.class);
        when(router.resolveAiService(anyString())).thenReturn(service);
        when(router.generateStreamResponse(anyString(), any(), any(), any(), any(), any()))
                .thenAnswer(call -> {
                    requests.add(new Request(call.getArgument(1), call.getArgument(2), call.getArgument(4)));
                    return (Runnable) () -> { };
                });
        onEdtWithPanelConfig(() -> {
            AiChatPanel chat = new AiChatPanel();
            ((java.util.concurrent.atomic.AtomicInteger) panelField(chat, "modelLoadGeneration"))
                    .incrementAndGet();
            var field = AiChatPanel.class.getDeclaredField("aiResponseRouter");
            field.setAccessible(true);
            field.set(chat, router);
            findComponent(chat, ModelSelectorPanel.class).setModels(List.of("openai:gpt-4o"), "openai:gpt-4o");
            findComponent(chat, InteractionModeSelector.class).chatButton().doClick(0);
            var composer = findComponent(chat, RichComposerPane.class);
            composer.setText("first question");
            findComponent(chat, InputOptionsRow.class).sendButton().doClick(0);
            assertTrue(requests.get(0).history().get(0).startsWith("first question\n\n[Reply format:"));
            assertEquals(List.of("first question"), chat.getConversationHistory());

            for (String token : List.of("Added the sampler.\n\n<ne", "xt>Run it with ", "5 users</ne", ending)) {
                requests.get(0).token().accept(token);
            }
            drainQueueEvents();
            assertFalse(transcriptText(chat).contains("<ne"), "the tag never shows while streaming");
            requests.get(0).done().run();
            drainQueueEvents();

            assertEquals("Run it with 5 users", composer.getSuggestion());
            assertEquals("", composer.getText());
            assertEquals(List.of("first question", "Added the sampler."), chat.getConversationHistory());
            assertTrue(transcriptText(chat).contains("Added the sampler."));
            assertFalse(transcriptText(chat).contains("Run it with 5 users"));

            composer.setText("something else");
            findComponent(chat, InputOptionsRow.class).sendButton().doClick(0);
            assertEquals("", composer.getSuggestion(), "a suggestion does not outlive the next message");
        });
    }

    private static String transcriptText(java.awt.Container root) {
        StringBuilder text = new StringBuilder();
        for (java.awt.Component child : root.getComponents()) {
            if (child instanceof RichComposerPane) {
                continue;
            }
            if (child instanceof javax.swing.text.JTextComponent area) {
                text.append(area.getText()).append('\n');
            }
            if (child instanceof java.awt.Container container) {
                text.append(transcriptText(container));
            }
        }
        return text.toString();
    }

    @Test
    void formerShortcutsNameTheNewKeyAndDoNothingElse() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel chat = new AiChatPanel();
            var keys = chat.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
            assertEquals("togglePanelPlacement", keys.get(PanelShortcut.PLACEMENT.keyStroke()));
            var moved = new java.util.concurrent.atomic.AtomicBoolean();
            chat.configurePanelPlacement(() -> moved.set(true), false);
            String session = chat.displayedSessionId();
            try (var toast = mockStatic(org.qainsights.jmeter.ai.gui.ds.DsToast.class)) {
                for (int former : new int[] {KeyEvent.VK_N, KeyEvent.VK_D}) {
                    // Bound here, so the key never reaches JMeter, which would start the test or turn on debug logs.
                    Object name = keys.get(PanelShortcut.withShift(former));
                    chat.getActionMap().get(name).actionPerformed(
                            new java.awt.event.ActionEvent(chat, java.awt.event.ActionEvent.ACTION_PERFORMED, ""));
                }
                toast.verify(() -> org.qainsights.jmeter.ai.gui.ds.DsToast.info(chat,
                        "New conversation is now " + PanelShortcut.NEW_CONVERSATION.hint() + "."));
                toast.verify(() -> org.qainsights.jmeter.ai.gui.ds.DsToast.info(chat,
                        PanelShortcut.PLACEMENT.label() + " is now " + PanelShortcut.PLACEMENT.hint() + "."));
            }
            assertEquals(session, chat.displayedSessionId());
            assertFalse(moved.get());
        });
    }

    @Test
    void newConversationKeyWorksWhileTypingInTheComposer() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel chat = new AiChatPanel();
            var composer = findComponent(chat, RichComposerPane.class);
            var key = PanelShortcut.NEW_CONVERSATION.keyStroke();
            var dispatch = AiChatPanel.class.getDeclaredMethod("dispatchNewConversation", KeyEvent.class);
            dispatch.setAccessible(true);
            java.util.function.Function<java.awt.Component, KeyEvent> pressedIn = component -> new KeyEvent(component,
                    KeyEvent.KEY_PRESSED, 0, key.getModifiers(), key.getKeyCode(), KeyEvent.CHAR_UNDEFINED);
            String session = chat.displayedSessionId();

            assertEquals(false, dispatch.invoke(chat, pressedIn.apply(new JTextArea())), "only inside the panel");
            assertEquals(session, chat.displayedSessionId());
            assertEquals(true, dispatch.invoke(chat, pressedIn.apply(composer)));
            assertNotEquals(session, chat.displayedSessionId());
        });
    }

    @Test
    void queueShortcutsEditOnlyInAnEmptyComposerAndResumeAfterStop() throws Exception {
        streamingEnabled = true;
        onEdtWithPanelConfig(() -> {
            AiChatPanel chat = new AiChatPanel();
            ((java.util.concurrent.atomic.AtomicInteger) panelField(chat, "modelLoadGeneration"))
                    .incrementAndGet();
            var router = mock(AiResponseRouter.class);
            when(router.resolveAiService(anyString())).thenReturn(mock(org.qainsights.jmeter.ai.service.AiService.class));
            when(router.generateStreamResponse(anyString(), any(), any(), any(), any(), any()))
                    .thenReturn(() -> { });
            var routerField = AiChatPanel.class.getDeclaredField("aiResponseRouter");
            routerField.setAccessible(true);
            routerField.set(chat, router);
            findComponent(chat, ModelSelectorPanel.class).setModels(List.of("openai:gpt-4o"), "openai:gpt-4o");
            findComponent(chat, InteractionModeSelector.class).chatButton().doClick(0);
            var composer = findComponent(chat, RichComposerPane.class);
            var send = findComponent(chat, InputOptionsRow.class).sendButton();
            for (String message : List.of("active", "first waiting")) {
                composer.setText(message);
                send.doClick(0);
            }
            var file = chat.attachmentRegistry().register("fixture.txt", "contents",
                    org.qainsights.jmeter.ai.service.attach.FileContentPreparer.Mode.RAW);
            findComponent(chat, AttachmentBar.class).addChip(file);
            composer.setText("last waiting");
            send.doClick(0);
            QueueStrip queue = findComponent(chat, QueueStrip.class);

            composer.setText("a draft");
            pressComposerKey(composer, KeyEvent.VK_UP, 0);
            assertEquals("a draft", composer.getText());
            assertTrue(hasLabel(queue, "2 queued"));
            composer.setText("");
            var composing = AiChatPanel.class.getDeclaredField("imeComposing");
            composing.setAccessible(true);
            composing.setBoolean(chat, true);
            pressComposerKey(composer, KeyEvent.VK_UP, 0);
            assertEquals("", composer.getText());
            composing.setBoolean(chat, false);
            pressComposerKey(composer, KeyEvent.VK_UP, 0);
            assertEquals("last waiting", composer.getText());
            assertTrue(findComponent(chat, AttachmentBar.class).hasAttachments());
            assertTrue(hasLabel(queue, "1 queued"));

            chat.stopCurrentResponse();
            var completion = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
            SwingUtilities.invokeLater(completion::exit);
            completion.enter();
            assertTrue(hasLabel(queue, "1 queued · paused"));
            if (!GraphicsEnvironment.isHeadless()) {
                FutureTask<Void> keepQueue = new FutureTask<>(() -> {
                    var dialog = Arrays.stream(Window.getWindows())
                            .filter(Window::isShowing)
                            .filter(javax.swing.JDialog.class::isInstance)
                            .map(javax.swing.JDialog.class::cast)
                            .filter(DsDialog.class::isInstance)
                            .filter(window -> "Clear queue".equals(window.getTitle()))
                            .findFirst().orElseThrow();
                    try {
                        assertEquals("Clear queue", dialog.getTitle());
                        var defaultButton = dialog.getRootPane().getDefaultButton();
                        assertNotNull(defaultButton);
                        assertEquals("Keep", defaultButton.getText());
                        defaultButton.doClick(0);
                    } finally {
                        dialog.dispose();
                    }
                    return null;
                });
                SwingUtilities.invokeLater(keepQueue);
                pressComposerKey(composer, KeyEvent.VK_BACK_SPACE, Constants.REDO_KEY_STROKE.getModifiers());
                assertTrue(keepQueue.isDone(), "Clear queue confirmation did not open");
                keepQueue.get();
                assertTrue(hasLabel(queue, "1 queued · paused"));
            }
            pressComposerKey(composer, KeyEvent.VK_ENTER, Constants.REDO_KEY_STROKE.getModifiers());
            assertFalse(queue.isVisible());
            assertEquals("first waiting", chat.getConversationHistory().get(2));
            assertEquals("last waiting", composer.getText());
        });
    }

    @Test
    void queuedSlaUsesTheSelectionAtSendTime() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = queueTestPanel();
            var samplerA = mock(org.apache.jmeter.gui.tree.JMeterTreeNode.class);
            var samplerB = mock(org.apache.jmeter.gui.tree.JMeterTreeNode.class);
            try (var selection = mockStatic(org.qainsights.jmeter.ai.sla.SlaCommandHandler.class);
                 var handlers = mockConstruction(org.qainsights.jmeter.ai.sla.SlaCommandHandler.class,
                         (handler, context) -> when(handler.process(anyString(),
                                 org.mockito.ArgumentMatchers.any())).thenReturn("Added assertions"))) {
                selection.when(org.qainsights.jmeter.ai.sla.SlaCommandHandler::selectedNode).thenReturn(samplerA);
                queueWhileBlocked(panel, "@sla status 200");
                selection.when(org.qainsights.jmeter.ai.sla.SlaCommandHandler::selectedNode).thenReturn(samplerB);
                completeBlockedRequest(panel);
                verify(handlers.constructed().get(0)).process("@sla status 200", samplerA);
            }
        });
    }

    @Test
    void queuedRecordingDoesNotRunOnAReplacementArm() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = queueTestPanel();
            var recording = org.qainsights.jmeter.ai.record.RecordingSessionController.getInstance();
            try {
                recording.startSession(new org.qainsights.jmeter.ai.record.SessionConfig("", "https://first.test", "chromium"),
                        "recording-first");
                queueWhileBlocked(panel, "original recording brief");
                recording.resetToOff();
                recording.startSession(new org.qainsights.jmeter.ai.record.SessionConfig("", "https://second.test", "chromium"),
                        "recording-second");
                completeBlockedRequest(panel);
                assertTrue(hasLabel(findComponent(panel, QueueStrip.class), "1 queued · paused"));
                assertTrue(panel.getConversationHistory().isEmpty());
                assertEquals("recording-second", recording.getSnapshot().artifactDirectory());
            } finally {
                recording.resetToOff();
            }
        });
    }

    @Test
    void retryRunsBeforePausedFollowUpsWithoutResumingThem() throws Exception {
        streamingEnabled = true;
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = queueTestPanel();
            findComponent(panel, InteractionModeSelector.class).chatButton().doClick(0);
            findComponent(panel, RichComposerPane.class).setText("failed request");
            findComponent(panel, InputOptionsRow.class).sendButton().doClick(0);
            queueWhileBlocked(panel, "waiting follow-up");
            panel.onWorkerError("failed", new IllegalStateException("boom"), "Request failed");
            drainQueueEvents();
            assertTrue(hasLabel(findComponent(panel, QueueStrip.class), "1 queued · paused"));
            TranscriptView transcript = findComponent(panel, TranscriptView.class);
            var retryHandler = TranscriptView.class.getDeclaredField("retryHandler");
            retryHandler.setAccessible(true);
            var recording = org.qainsights.jmeter.ai.record.RecordingSessionController.getInstance();
            try {
                recording.startSession(new org.qainsights.jmeter.ai.record.SessionConfig("", "https://example.test", "chromium"),
                        "retry-recording");
                ((Runnable) retryHandler.get(transcript)).run();
                assertEquals(List.of("failed request", org.qainsights.jmeter.ai.service.HistoryWindow.FAILED_REPLY,
                        "failed request"), panel.getConversationHistory());
                assertTrue(panel.skipRecording());
                var composer = findComponent(panel, RichComposerPane.class);
                composer.setText("recording brief");
                findComponent(panel, InputOptionsRow.class).sendButton().doClick(0);
                panel.addToConversationHistory("retried answer");
                completeBlockedRequest(panel);
                QueueStrip queue = findComponent(panel, QueueStrip.class);
                assertTrue(hasLabel(queue, "2 queued · paused"));
                assertFalse(panel.getConversationHistory().contains("waiting follow-up"));
                recording.resetToOff();
                pressComposerKey(composer, KeyEvent.VK_ENTER, Constants.REDO_KEY_STROKE.getModifiers());
                assertTrue(panel.getConversationHistory().contains("waiting follow-up"));
                completeBlockedRequest(panel);
                assertTrue(hasLabel(queue, "1 queued · paused"));
                assertFalse(panel.getConversationHistory().contains("recording brief"));
            } finally {
                recording.resetToOff();
            }
        });
    }

    @Test
    void queuedSubmissionSurvivesFirstSaveButNotReplacingThePlan() throws Exception {
        streamingEnabled = true;
        onEdtWithPanelConfig(() -> {
            for (boolean replacePlan : List.of(false, true)) {
                AiChatPanel panel = queueTestPanel();
                var gui = mock(GuiPackage.class);
                var tree = new org.apache.jmeter.gui.tree.JMeterTreeModel(new org.apache.jmeter.testelement.TestPlan());
                when(gui.getTreeModel()).thenReturn(tree);
                try (var singleton = mockStatic(GuiPackage.class)) {
                    singleton.when(GuiPackage::getInstance).thenReturn(gui);
                    queueWhileBlocked(panel, "queued before save");
                    when(gui.getTestPlanFile()).thenReturn("saved.jmx");
                    if (replacePlan) {
                        tree.clearTestPlan(new org.apache.jmeter.testelement.TestPlan());
                    }
                    completeBlockedRequest(panel);
                    if (replacePlan) {
                        assertTrue(hasLabel(findComponent(panel, QueueStrip.class), "1 queued · paused"));
                        assertTrue(panel.getConversationHistory().isEmpty());
                    } else {
                        assertFalse(findComponent(panel, QueueStrip.class).isVisible());
                        assertEquals(List.of("queued before save"), panel.getConversationHistory());
                    }
                }
            }
        });
    }

    private AiChatPanel queueTestPanel() throws Exception {
        AiChatPanel panel = new AiChatPanel();
        ((java.util.concurrent.atomic.AtomicInteger) panelField(panel, "modelLoadGeneration")).incrementAndGet();
        var router = mock(AiResponseRouter.class);
        when(router.resolveAiService(anyString())).thenReturn(mock(org.qainsights.jmeter.ai.service.AiService.class));
        var routerField = AiChatPanel.class.getDeclaredField("aiResponseRouter");
        routerField.setAccessible(true);
        routerField.set(panel, router);
        findComponent(panel, ModelSelectorPanel.class).setModels(List.of("openai:gpt-4o"), "openai:gpt-4o");
        return panel;
    }

    private static void queueWhileBlocked(AiChatPanel panel, String message) {
        panel.setInputEnabled(false);
        findComponent(panel, RichComposerPane.class).setText(message);
        findComponent(panel, InputOptionsRow.class).sendButton().doClick(0);
        assertTrue(hasLabel(findComponent(panel, QueueStrip.class), "1 queued"));
    }

    private static void completeBlockedRequest(AiChatPanel panel) {
        panel.requestFinished(true);
        drainQueueEvents();
    }

    private static void drainQueueEvents() {
        var completion = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
        SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(completion::exit)));
        completion.enter();
    }

    private static void pressComposerKey(RichComposerPane composer, int key, int modifiers) {
        KeyEvent event = new KeyEvent(composer, KeyEvent.KEY_PRESSED, 0, modifiers, key, KeyEvent.CHAR_UNDEFINED);
        Arrays.stream(composer.getKeyListeners()).forEach(listener -> listener.keyPressed(event));
    }

    private void onEdtWithPanelConfig(Executable action) throws Exception {
        callOnEdtWithPanelConfig(() -> {
            action.execute();
            return null;
        });
    }

    private <T> T callOnEdtWithPanelConfig(ThrowingSupplier<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(() -> {
            try (MockedStatic<AiConfig> config = mockPanelConfig()) {
                return assertDoesNotThrow(action);
            }
        });
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    @Test
    void freeIsSelectedForNewPanelsWithoutAProvider() throws Exception {
        freeOnly = true;
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = new AiChatPanel();
            assertEquals(org.qainsights.jmeter.ai.service.StarterAiService.MODEL_ID, panel.getSelectedModel());
            assertTrue(ModelSelectorPreferences.load().recents().isEmpty());
        });
    }

    @Test
    void providerSelectionOverridesRecentModelAndRecordsUse() throws Exception {
        onEdtWithPanelConfig(() -> {
            ModelSelectorPreferences.load().recordUse("claude-opus-4-8");
            AiChatPanel panel = new AiChatPanel();
            var selector = (ModelSelectorPanel) panelField(panel, "modelSelectorPanel");
            List<String> models = List.of("claude-opus-4-8", "openai:gpt-4o");
            selector.setModels(models, models.get(1));
            assertEquals(models.get(0), panel.getSelectedModel());

            panel.reloadProvidersAfterSave(ProviderSetupOption.OPENAI);
            var selectProvider = AiChatPanel.class.getDeclaredMethod("selectFirstModelForPendingProvider", List.class);
            selectProvider.setAccessible(true);
            selectProvider.invoke(panel, models);

            assertEquals(models.get(1), panel.getSelectedModel());
            assertEquals(List.of(models.get(1), models.get(0)), ModelSelectorPreferences.load().recents());
        });
    }

    @Test
    void welcomeImpressionsWaitForLatestRefreshAndIgnoreSupersededDisplay() throws Exception {
        var callbacks = new java.util.ArrayList<Consumer<List<WelcomeCardSpec>>>();
        var impressions = new java.util.ArrayList<String>();
        var defaults = WelcomeCardSpec.defaults();
        var current = WelcomeCardSpec.sanitize("latest", "announcement", "Latest", "Notes",
                "Open latest", "https://jmeter.ai/", null).orElseThrow();
        var panel = callOnEdtWithPanelConfig(() -> {
            var store = mock(WelcomeCardStore.class);
            when(store.currentCards()).thenReturn(defaults);
            when(store.refreshAsync(any())).thenAnswer(call ->
                    callbacks.add(call.getArgument(0)));
            var chat = new AiChatPanel(store, impressions::add);
            assertNotNull(findButtonByText(chat, defaults.get(0).action().label()));
            chat.startNewConversation();
            assertEquals(2, callbacks.size());
            assertTrue(impressions.isEmpty());
            return chat;
        });
        callbacks.get(1).accept(List.of(current));
        callbacks.get(0).accept(defaults);
        SwingUtilities.invokeAndWait(() -> {
            assertNotNull(findButtonByText(panel, current.action().label()));
            assertEquals(List.of("latest"), impressions);
        });
    }

    @Test
    void updateBadgeAppearsAfterAsyncRefreshEvenWhenNoLongerOnWelcome() throws Exception {
        var callbacks = new java.util.ArrayList<Consumer<List<WelcomeCardSpec>>>();
        var latestUpdate = new java.util.concurrent.atomic.AtomicReference<Optional<WelcomeCardStore.UpdateInfo>>(
                Optional.empty());
        var panel = callOnEdtWithPanelConfig(() -> {
            var store = mock(WelcomeCardStore.class);
            when(store.currentCards()).thenReturn(WelcomeCardSpec.defaults());
            when(store.availableUpdate()).thenAnswer(ignored -> latestUpdate.get());
            when(store.refreshAsync(any())).thenAnswer(call -> callbacks.add(call.getArgument(0)));
            var chat = new AiChatPanel(store, ignored -> { });
            assertFalse(chat.updateBadge().isVisible());
            // Move off the welcome screen (simulating an active conversation while async fetch finishes).
            chat.addUserToConversationHistory("Hello");
            chat.appendUserMessage("Hello");
            return chat;
        });
        assertEquals(1, callbacks.size());
        latestUpdate.set(Optional.of(new WelcomeCardStore.UpdateInfo(
                "4.0.7", "https://jmeter.ai/products/feather-wand/changelog/")));
        callbacks.get(0).accept(WelcomeCardSpec.defaults());
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(panel.updateBadge().isVisible());
            assertEquals("Update v4.0.7", panel.updateBadge().getText());
        });
    }

    @Test
    void compactHeaderKeepsUpdateActionReachableWhenTitleStackHides() throws Exception {
        var callbacks = new java.util.ArrayList<Consumer<List<WelcomeCardSpec>>>();
        String releaseUrl = "https://jmeter.ai/products/feather-wand/changelog/";
        var latestUpdate = new java.util.concurrent.atomic.AtomicReference<>(
                Optional.of(new WelcomeCardStore.UpdateInfo("4.0.7", releaseUrl)));
        var menuRef = new AtomicReference<SessionMenuButton>();
        AiChatPanel panel = callOnEdtWithPanelConfig(() -> {
            var store = mock(WelcomeCardStore.class);
            when(store.currentCards()).thenReturn(WelcomeCardSpec.defaults());
            when(store.availableUpdate()).thenAnswer(ignored -> latestUpdate.get());
            when(store.refreshAsync(any())).thenAnswer(call -> callbacks.add(call.getArgument(0)));
            AiChatPanel chat = new AiChatPanel(store, ignored -> { });
            javax.swing.JPanel titleStack = (javax.swing.JPanel) panelField(chat, "titleStack");
            SessionMenuButton sessionMenu = (SessionMenuButton) panelField(chat, "sessionMenu");
            menuRef.set(sessionMenu);

            chat.setSize(250, 600);
            chat.updateHeaderDensity(250);
            chat.doLayout();

            assertFalse(titleStack.isVisible());
            assertFalse(isEffectivelyVisibleWithin(chat.updateBadge(), chat));
            assertTrue(isEffectivelyVisibleWithin(chat.compactUpdateBadge(), chat));
            assertEquals("v4.0.7", chat.compactUpdateBadge().getText());
            assertTrue(chat.compactUpdateBadge().isClickable());
            assertEquals("Update available (v4.0.7)…", sessionMenu.menuItemLabel(0));
            assertTrue(sessionMenu.commands().stream()
                    .anyMatch(cmd -> "Update available (v4.0.7)".equals(cmd.title())));

            if (!GraphicsEnvironment.isHeadless()) {
                JFrame frame = new JFrame();
                try {
                    frame.setContentPane(chat);
                    frame.setSize(250, 600);
                    frame.validate();
                    frame.setVisible(true);
                    chat.updateHeaderDensity(250);
                    chat.doLayout();
                    assertFalse(titleStack.isVisible());
                    assertTrue(chat.compactUpdateBadge().isShowing());
                } finally {
                    frame.dispose();
                }
            }

            try (var desktopStatic = mockStatic(java.awt.Desktop.class);
                 var telemetry = mockStatic(org.qainsights.jmeter.ai.telemetry.Telemetry.class)) {
                java.awt.Desktop mockDesktop = mock(java.awt.Desktop.class);
                desktopStatic.when(java.awt.Desktop::isDesktopSupported).thenReturn(true);
                desktopStatic.when(java.awt.Desktop::getDesktop).thenReturn(mockDesktop);
                when(mockDesktop.isSupported(java.awt.Desktop.Action.BROWSE)).thenReturn(true);

                assertTrue(chat.compactUpdateBadge().getAccessibleContext()
                        .getAccessibleAction().doAccessibleAction(0));
                sessionMenu.activateMenuItem(0);

                verify(mockDesktop, org.mockito.Mockito.times(2))
                        .browse(java.net.URI.create(releaseUrl));
                telemetry.verify(() -> org.qainsights.jmeter.ai.telemetry.Telemetry.record(
                        org.qainsights.jmeter.ai.telemetry.TelemetryFeature.UPDATE_BANNER_CLICK),
                        org.mockito.Mockito.times(2));
            }

            chat.setSize(520, 600);
            chat.updateHeaderDensity(520);
            chat.doLayout();
            assertTrue(titleStack.isVisible());
            assertTrue(isEffectivelyVisibleWithin(chat.updateBadge(), chat));
            assertFalse(chat.compactUpdateBadge().isVisible());

            chat.setSize(250, 600);
            chat.updateHeaderDensity(250);
            chat.doLayout();
            assertFalse(titleStack.isVisible());
            assertTrue(isEffectivelyVisibleWithin(chat.compactUpdateBadge(), chat));

            if (!callbacks.isEmpty()) {
                latestUpdate.set(Optional.empty());
                callbacks.get(0).accept(WelcomeCardSpec.defaults());
            }
            return chat;
        });
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(panel.updateBadge().isVisible());
            assertFalse(panel.compactUpdateBadge().isVisible());
            assertFalse(menuRef.get().commands().stream()
                    .anyMatch(cmd -> cmd.title().startsWith("Update available")));
        });
    }

    private static boolean isEffectivelyVisibleWithin(java.awt.Component component, java.awt.Component ancestor) {
        for (java.awt.Component current = component; current != null; current = current.getParent()) {
            if (!current.isVisible()) {
                return false;
            }
            if (current == ancestor) {
                return true;
            }
        }
        return false;
    }

    @Test
    void longComposerDraftKeepsScrollPaneCappedWhileContentCanScroll() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = new AiChatPanel();
            java.lang.reflect.Field field = AiChatPanel.class.getDeclaredField("messageField");
            field.setAccessible(true);
            javax.swing.text.JTextComponent input = (javax.swing.text.JTextComponent) field.get(panel);
            javax.swing.JScrollPane scrollPane = (javax.swing.JScrollPane)
                    javax.swing.SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane.class, input);

            int maximumViewportHeight = ((org.qainsights.jmeter.ai.gui.composer.RichComposerPane) input)
                    .preferredViewportHeight();
            input.setText("one\ntwo\nthree\nfour\nfive\nsix\nseven\neight");

            assertTrue(input.getPreferredSize().height > maximumViewportHeight);
            assertEquals(maximumViewportHeight, scrollPane.getPreferredSize().height);

            scrollPane.setSize(320, maximumViewportHeight);
            scrollPane.doLayout();
            input.validate();
            javax.swing.JViewport viewport = scrollPane.getViewport();
            int maxScrollY = viewport.getViewSize().height - viewport.getExtentSize().height;
            assertTrue(maxScrollY > 0);

            viewport.setViewPosition(new java.awt.Point(0, maxScrollY));
            input.setSize(viewport.getViewSize());
            input.getUI().getRootView(input).setSize(input.getWidth(), input.getHeight());
            java.awt.geom.Rectangle2D endBounds = input.modelToView2D(input.getDocument().getLength() - 1);
            assertEquals(maxScrollY, viewport.getViewPosition().y);
            assertTrue(endBounds.getY() >= maxScrollY);
            assertTrue(endBounds.getY() < maxScrollY + viewport.getExtentSize().height);
        });
    }

    @Test
    void testConstructorAndBasicMethods() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = new AiChatPanel();

            assertNotNull(panel);
            assertNotNull(panel.getConversationHistory());
            assertNull(panel.getSelectedModel());

            // Test basic callback methods
            assertDoesNotThrow(() -> panel.setInputEnabled(true));
            assertDoesNotThrow(() -> panel.setInputEnabled(false));
            assertDoesNotThrow(panel::clearMessageField);
            assertDoesNotThrow(() -> panel.setLastCommandType("LINT"));
        });
    }

    @Test
    void sendingComposerCommandClearsHistoryAndReachesPlanUndoAndRedo() throws Exception {
        AiChatPanel panel = callOnEdtWithPanelConfig(AiChatPanel::new);
        RichComposerPane composer = (RichComposerPane) panelField(panel, "messageField");
        TranscriptView transcript = (TranscriptView) panelField(panel, "transcript");
        java.lang.reflect.Method send = AiChatPanel.class.getDeclaredMethod("sendMessage");
        send.setAccessible(true);

        onEdtWithPanelConfig(() -> {
            composer.setText("@code");
            send.invoke(panel);
            assertEquals("", composer.serializedText());

            panel.setLastCommandType("LOAD");
            pressComposerShortcut(composer, Constants.UNDO_KEY_STROKE);
            assertEquals("", composer.serializedText());
            pressComposerShortcut(composer, Constants.REDO_KEY_STROKE);
            assertEquals("", composer.serializedText());

            composer.setText("new draft");
            pressComposerShortcut(composer, Constants.UNDO_KEY_STROKE);
            assertEquals("", composer.serializedText());
            pressComposerShortcut(composer, Constants.REDO_KEY_STROKE);
            assertEquals("new draft", composer.serializedText());
        });

        SwingUtilities.invokeAndWait(() -> {
            var notes = Arrays.stream(transcript.getComponents())
                    .filter(JTextArea.class::isInstance).map(JTextArea.class::cast)
                    .map(JTextArea::getText).toList();
            assertEquals(1, notes.stream().filter(note -> note.startsWith("Nothing to undo:")).count());
            assertEquals(1, notes.stream().filter(note -> note.startsWith("Redo isn't available for `@load`")).count());
        });
    }

    @Test
    void menuCommandPreservesUnsentDraftAndItsTextUndoHistory() throws Exception {
        AiChatPanel panel = callOnEdtWithPanelConfig(AiChatPanel::new);
        RichComposerPane composer = (RichComposerPane) panelField(panel, "messageField");

        onEdtWithPanelConfig(() -> {
            String draft = "See https://github.com/QAInsights/jmeter-ai/issues/286";
            composer.setText(draft);
            panel.runCommand("@code");
            assertEquals(draft, composer.serializedText());
            assertEquals(1, composer.tokenCount());
            pressComposerShortcut(composer, Constants.UNDO_KEY_STROKE);
            assertEquals("", composer.serializedText());
            pressComposerShortcut(composer, Constants.REDO_KEY_STROKE);
            assertEquals(draft, composer.serializedText());
            assertEquals(1, composer.tokenCount());
        });
    }

    private static void pressComposerShortcut(RichComposerPane composer, KeyStroke key) {
        KeyEvent event = new KeyEvent(composer, KeyEvent.KEY_PRESSED, 0, key.getModifiers(),
                key.getKeyCode(), KeyEvent.CHAR_UNDEFINED);
        assertTrue(SwingUtilities.notifyAction(
                composer.getActionMap().get(composer.getInputMap().get(key)),
                key, event, composer, key.getModifiers()));
    }

    @Test
    void reloadProvidersRebuildsTheRouterWithRuntimeOpenAiKey() throws Exception {
        AiChatPanel panel = new AiChatPanel();
        org.qainsights.jmeter.ai.service.AiService before =
                panel.aiResponseRouter().resolveAiService("openai:gpt-4o");
        aiConfigMockedStatic.when(() -> AiConfig.getProperty(
                org.mockito.ArgumentMatchers.eq("openai.api.key"), anyString()))
                .thenAnswer(invocation ->
                        org.apache.jmeter.util.JMeterUtils.getProperty("openai.api.key"));
        org.apache.jmeter.util.JMeterUtils.setProperty("openai.api.key", "sk-test");

        javax.swing.SwingUtilities.invokeAndWait(
                () -> panel.reloadProvidersAfterSave(ProviderSetupOption.SMART_ROUTING));

        org.qainsights.jmeter.ai.service.AiService after =
                panel.aiResponseRouter().resolveAiService("openai:gpt-4o");
        assertInstanceOf(org.qainsights.jmeter.ai.service.OpenAiService.class, after);
        assertNotSame(before, after);
    }

    @Test
    void testConversationHistory() {
        AiChatPanel panel = new AiChatPanel();
        
        panel.addUserToConversationHistory("User: hello");
        panel.addToConversationHistory("AI: hi");

        assertEquals(2, panel.getConversationHistory().size());
        assertEquals("User: hello", panel.getConversationHistory().get(0));
        assertEquals("AI: hi", panel.getConversationHistory().get(1));
    }

    @Test
    void newConversationClearsAttachments() {
        AiChatPanel panel = new AiChatPanel();
        panel.attachmentRegistry().register("a.txt", "body",
                org.qainsights.jmeter.ai.service.attach.FileContentPreparer.Mode.SMART);
        assertEquals(1, panel.attachmentRegistry().size());
        assertEquals(1, panel.attachmentRegistry().pendingCount());

        panel.startNewConversation();

        // registry fully cleared - no stale markers can leak into the next conversation
        assertEquals(0, panel.attachmentRegistry().size());
        assertEquals(0, panel.attachmentRegistry().pendingCount());
        java.util.List<String> resolved = panel.resolveAttachmentMarkers(
                java.util.List.of("User: check [file:f1]"));
        assertTrue(resolved.get(0).contains("[attachment no longer available]"));
    }

    @Test
    void resolveAttachmentMarkersRoutesThroughRegistry() {
        AiChatPanel panel = new AiChatPanel();

        // marker-free turns pass through untouched
        java.util.List<String> plain = java.util.List.of("User: hello", "AI: hi");
        assertEquals(plain, panel.resolveAttachmentMarkers(plain));

        // with nothing attached, a dangling marker resolves to the fallback note
        // (proves the override actually delegates into the registry)
        java.util.List<String> resolved = panel.resolveAttachmentMarkers(
                java.util.List.of("User: check [file:f1]"));
        assertFalse(resolved.get(0).contains("[file:"));
        assertTrue(resolved.get(0).contains("[attachment no longer available]"));
    }

    // --- F5: conversation persistence ----------------------------------------

    @Test
    void recentChatDoesNotReplaceActiveOrBusyConversation() throws Exception {
        AiChatPanel panel = new AiChatPanel();
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            panel.addUserToConversationHistory("original question");
            var stale = panel.buildSession();
            panel.addToConversationHistory("completed response");
            panel.restoreSession(stale);
            assertEquals(java.util.List.of("original question", "completed response"), panel.getConversationHistory());

            var other = org.qainsights.jmeter.ai.service.session.ConversationSession.fromHistory(
                    "other", 0L, "", java.util.List.of("another chat"), java.util.List.of(1L), java.util.List.of());
            panel.setInputEnabled(false);
            panel.restoreSession(other);
            panel.startNewConversation();
            assertEquals(stale.id(), panel.currentSessionId());
            panel.setInputEnabled(true);
            panel.restoreSession(other);
            assertEquals("other", panel.currentSessionId());
        });
    }

    @Test
    void turnsAreAutosavedToSessionFile() throws Exception {
        AiChatPanel panel = new AiChatPanel();
        panel.addUserToConversationHistory("hello");
        panel.addToConversationHistory("hi there");

        java.nio.file.Path sessionFile = tempDir.resolve("sessions")
                .resolve(panel.currentSessionId() + ".json");
        assertTrue(java.nio.file.Files.exists(sessionFile));
        String json = java.nio.file.Files.readString(sessionFile);
        assertTrue(json.contains("hello"));
        assertTrue(json.contains("hi there"));
    }

    @Test
    void newConversationArchivesOldSessionAndStartsFresh() throws Exception {
        AiChatPanel panel = new AiChatPanel();
        panel.addUserToConversationHistory("old turn");
        String oldId = panel.currentSessionId();

        panel.startNewConversation();

        assertNotEquals(oldId, panel.currentSessionId());
        // the archived session file still exists with its content
        assertTrue(java.nio.file.Files.exists(
                tempDir.resolve("sessions").resolve(oldId + ".json")));
        // and no empty session file is created for the fresh conversation
        assertFalse(java.nio.file.Files.exists(
                tempDir.resolve("sessions").resolve(panel.currentSessionId() + ".json")));
    }

    @Test
    void restoreRepopulatesHistoryTranscriptAndAttachments() {
        restoreSessions = true;

        AiChatPanel first = new AiChatPanel();
        first.attachmentRegistry().register("jmeter.log", "ERROR boom",
                org.qainsights.jmeter.ai.service.attach.FileContentPreparer.Mode.SMART);
        first.attachmentRegistry().consumePending();
        first.addUserToConversationHistory("check this [file:f1]");
        first.addToConversationHistory("looks bad");
        String sessionId = first.currentSessionId();

        AiChatPanel restored = new AiChatPanel();

        assertEquals(sessionId, restored.currentSessionId());
        assertEquals(java.util.List.of("check this [file:f1]", "looks bad"),
                restored.getConversationHistory());
        // attachment markers resolve again after restart
        assertNotNull(restored.attachmentRegistry().find("f1"));
        assertEquals(0, restored.attachmentRegistry().pendingCount());
        String resolved = restored.resolveAttachmentMarkers(
                java.util.List.of("check this [file:f1]")).get(0);
        assertTrue(resolved.contains("ERROR boom"));
    }

    @Test
    void reopensChatWithAnUnpairedLoadCommandWithoutFlippingFollowingRoles() throws Exception {
        AiChatPanel panel = new AiChatPanel();
        panel.runCommand("@load");
        flushEdt();
        flushEdt();
        String sessionId = panel.currentSessionId();
        var store = new org.qainsights.jmeter.ai.service.session.ConversationStore(tempDir.resolve("sessions"));
        var transcript = (TranscriptView) panelField(panel, "transcript");
        SwingUtilities.invokeAndWait(() -> {
            panel.addUserToConversationHistory("Explain the test plan");
            panel.addToConversationHistory("I cannot read the test plan");
            panel.addUserToConversationHistory("What can I provide?");
            panel.addToConversationHistory("Please share the sampler settings");
            panel.startNewConversation();
            var saved = store.load(sessionId).orElseThrow();
            assertEquals(java.util.List.of("user", "user", "assistant", "user", "assistant"),
                    saved.turns().stream().map(turn -> turn.role()).toList());
            panel.restoreSession(saved);
            assertEquals("@load", transcript.getCard(0).getText());
            assertEquals(MessageCard.Role.USER, transcript.getCard(1).getRole());
            assertEquals("Explain the test plan", transcript.getCard(1).getText());
            assertEquals(MessageCard.Role.ASSISTANT, transcript.getCard(2).getRole());
            assertEquals("I cannot read the test plan", transcript.getCard(2).getText());
            assertEquals(saved.turns(), panel.buildSession().turns());
        });
    }

    @Test
    void temporarilyUndockingKeepsAgentUndoUntilPermanentRemoval() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        callOnEdtWithPanelConfig(() -> {
            JFrame frame = new JFrame();
            try {
                frame.add(new javax.swing.JPanel(), java.awt.BorderLayout.CENTER);
                AiChatPanel panel = new AiChatPanel();
                var content = frame.getContentPane();
                var dock = SidePanelDock.dock(content, panel, 0.7, 800);
                frame.pack();
                var composer = findComponent(panel, RichComposerPane.class);
                var title = findComponent((javax.swing.JPanel) panelField(panel, "titleStack"),
                        javax.swing.JLabel.class);
                var transcript = findComponent(panel, TranscriptView.class);
                var composerFont = composer.getFont();
                var titleFont = title.getFont();
                var transcriptFont = transcript.getFont();
                int preferredFloatingWidth = panel.preferredFloatingWidth();
                assertTrue(preferredFloatingWidth >= panel.getPreferredSize().width);
                composer.setText("draft stays here");
                panel.addUserToConversationHistory("Rename Group C");
                var current = panel.beginAgentUndoScope();
                var releases = new java.util.concurrent.atomic.AtomicInteger();
                panel.appendAgentUndoFooter("Changed a thread group", () -> true, releases::incrementAndGet);
                var undo = findButtonByText(panel, "Undo changes");

                panel.hideFromDock(dock);
                assertFalse(panel.isDisplayable());
                assertTrue(current.getAsBoolean());
                assertEquals(0, releases.get());

                var floating = new javax.swing.JDialog(frame);
                try {
                    floating.setContentPane(panel);
                    floating.pack();
                    floating.setVisible(true);
                    assertTrue(undo.isEnabled());
                    assertEquals(composerFont, composer.getFont());
                    assertEquals(titleFont, title.getFont());
                    assertEquals(transcriptFont, transcript.getFont());
                    assertEquals(preferredFloatingWidth, panel.preferredFloatingWidth());
                    assertEquals("draft stays here", composer.getText());
                    assertEquals(floating, SwingUtilities.getWindowAncestor(panel.dialogParent()));
                    panel.preserveUndoOnRemoval(() -> floating.setContentPane(new javax.swing.JPanel()));
                    assertTrue(current.getAsBoolean());
                    assertEquals(0, releases.get());
                } finally {
                    floating.dispose();
                }

                SidePanelDock.dock(content, panel, 0.7, 800);
                frame.pack();
                assertTrue(undo.isEnabled());
                assertEquals("draft stays here", composer.getText());
                frame.dispose();
                assertFalse(undo.isEnabled());
                assertFalse(current.getAsBoolean());
                assertEquals(1, releases.get());
            } finally {
                frame.dispose();
            }
            return null;
        });
    }

    @Test
    void leavingAgentViewRestoresPanelVisibilityOnEachVisit() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = new AiChatPanel();
            JPanel content = new JPanel(new BorderLayout());
            JPanel workspace = new JPanel();
            JToolBar toolbar = new JToolBar();
            workspace.add(toolbar);
            content.add(workspace, BorderLayout.CENTER);
            MainFrame main = mock(MainFrame.class);
            when(main.getContentPane()).thenReturn(content);
            when(main.getInsets()).thenReturn(new Insets(0, 0, 0, 0));
            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getMainToolbar()).thenReturn(toolbar);
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                FeatherWandWindow window = new FeatherWandWindow(main, panel, () -> { });

                assertTrue(window.enterAgentView());
                assertSame(content, panel.getParent());
                window.exitAgentView();
                assertSame(content, workspace.getParent());
                assertNull(panel.getParent());

                assertTrue(window.open());
                assertTrue(window.enterAgentView());
                window.exitAgentView();
                JSplitPane dock = assertInstanceOf(JSplitPane.class, panel.getParent());
                assertSame(workspace, dock.getLeftComponent());
                assertSame(panel, dock.getRightComponent());
            }
        });
    }

    @Test
    void opensInAgentViewWhenChosen() throws Exception {
        withOpenView(OpenView.AGENT, (window, panel, workspace) -> {
            assertTrue(window.open());
            assertTrue(window.isAgentView());
            assertNull(workspace.getParent());

            window.toggleView();
            assertFalse(window.isAgentView());
            JSplitPane dock = assertInstanceOf(JSplitPane.class, panel.getParent(), "IDE keeps the chat beside the plan");
            assertSame(workspace, dock.getLeftComponent());
            assertTrue(window.open());
            assertFalse(window.isAgentView(), "an open chat panel stays where it is");

            window.toggleView();
            window.toggle();
            assertSame(dock.getClass(), panel.getParent().getClass(), "the panel was open before Agent view");

            window.toggle();
            assertNull(panel.getParent());
            window.toggle();
            assertTrue(window.isAgentView());
            window.toggle();
            assertFalse(window.isAgentView());
            assertNull(panel.getParent(), "the panel shortcut closes what it opened");
            assertNotNull(workspace.getParent());

            window.toggleView();
            assertTrue(window.isAgentView());
            window.toggleView();
            assertInstanceOf(JSplitPane.class, panel.getParent());
        });
    }

    @Test
    void opensTheChatPanelWhenAgentViewIsNotAvailable() throws Exception {
        withOpenView(OpenView.AGENT, (window, panel, workspace) -> {
            workspace.remove(0);
            assertTrue(window.open());
            assertFalse(window.isAgentView());
            assertInstanceOf(JSplitPane.class, panel.getParent());
            window.toggle();
            assertNull(panel.getParent());
        });
    }

    @Test
    void opensTheChatPanelWhenChosen() throws Exception {
        withOpenView(OpenView.CHAT, (window, panel, workspace) -> {
            window.toggle();
            assertFalse(window.isAgentView());
            assertInstanceOf(JSplitPane.class, panel.getParent());
            window.toggle();
            assertNull(panel.getParent());

            window.toggleView();
            assertTrue(window.isAgentView());
            window.toggle();
            assertNull(panel.getParent(), "a hidden panel stays hidden after a visit to Agent view");
        });
    }

    private interface OpenViewCheck {
        void run(FeatherWandWindow window, AiChatPanel panel, JPanel workspace) throws Exception;
    }

    private void withOpenView(OpenView view, OpenViewCheck check) throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = new AiChatPanel();
            JPanel content = new JPanel(new BorderLayout());
            JPanel workspace = new JPanel();
            JToolBar toolbar = new JToolBar();
            workspace.add(toolbar);
            content.add(workspace, BorderLayout.CENTER);
            MainFrame main = mock(MainFrame.class);
            when(main.getContentPane()).thenReturn(content);
            when(main.getInsets()).thenReturn(new Insets(0, 0, 0, 0));
            when(main.getLayeredPane()).thenReturn(new javax.swing.JLayeredPane());
            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getMainToolbar()).thenReturn(toolbar);
            try (var singleton = mockStatic(GuiPackage.class);
                    var chosen = mockStatic(OpenView.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                chosen.when(OpenView::configured).thenReturn(view);
                check.run(new FeatherWandWindow(main, panel, () -> { }), panel, workspace);
            }
        });
    }

    @Test
    void askReadOnlyNoticeSwitchesToActAndResendsOnlyOnce() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = queueTestPanel();
            InteractionModeSelector modes = findComponent(panel, InteractionModeSelector.class);
            modes.chatButton().doClick(0);

            CommandDispatcher dispatcher = mock(CommandDispatcher.class);
            var dispatcherField = AiChatPanel.class.getDeclaredField("commandDispatcher");
            dispatcherField.setAccessible(true);
            dispatcherField.set(panel, dispatcher);

            String message = "add a think time";
            String reply = "Chat mode can't change the test plan. Switch to Agent mode to make this change.";
            panel.appendAskReadOnlyNotice(
                    reply,
                    () -> panel.switchToActAndResend(message, message));
            javax.swing.AbstractButton button = findButtonByText(panel, "Switch to Agent mode and send");
            assertNotNull(button);
            assertEquals(reply, findComponent(panel, TranscriptView.class).getCard(0).getText());
            assertFalse(modes.isAgentSelected());

            button.doClick(0);
            assertTrue(modes.isAgentSelected());
            assertFalse(button.isEnabled());
            button.doClick(0);

            verify(dispatcher).dispatch(message, message, null);
        });
    }

    @Test
    void askReadOnlyNoticeDoesNotResendWhenTheOpenPlanChanges() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = queueTestPanel();
            InteractionModeSelector modes = findComponent(panel, InteractionModeSelector.class);
            modes.chatButton().doClick(0);

            CommandDispatcher dispatcher = mock(CommandDispatcher.class);
            var dispatcherField = AiChatPanel.class.getDeclaredField("commandDispatcher");
            dispatcherField.setAccessible(true);
            dispatcherField.set(panel, dispatcher);

            GuiPackage gui = mock(GuiPackage.class);
            var currentModel = new java.util.concurrent.atomic.AtomicReference<>(
                    new org.apache.jmeter.gui.tree.JMeterTreeModel(new TestPlan("Original")));
            when(gui.getTreeModel()).thenAnswer(invocation -> currentModel.get());
            String reply = "Chat mode can't change the test plan. Switch to Agent mode to make this change.";
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                panel.appendAskReadOnlyNotice(reply,
                        () -> panel.switchToActAndResend("add a think time", "add a think time"));
                javax.swing.AbstractButton button = findButtonByText(panel, "Switch to Agent mode and send");
                assertNotNull(button);

                currentModel.set(new org.apache.jmeter.gui.tree.JMeterTreeModel(new TestPlan("Replacement")));
                button.doClick(0);

                verify(dispatcher, org.mockito.Mockito.never()).dispatch("add a think time", "add a think time", null);
                TranscriptView transcript = findComponent(panel, TranscriptView.class);
                assertTrue(java.util.Arrays.stream(transcript.getComponents())
                        .filter(JTextArea.class::isInstance)
                        .map(JTextArea.class::cast)
                        .anyMatch(note -> note.getText().equals(
                                "The open test plan changed, so this request wasn't sent. Send it again in Agent mode.")
                                && "warning".equals(note.getClientProperty("featherwand.systemNoteTone"))));
            }
        });
    }

    @Test
    void askReadOnlyNoticeHasNoActButtonWhenTheModelCannotSwitch() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = queueTestPanel();
            String reply = "Chat mode can't change the test plan, and Mistral doesn't support Agent mode. "
                    + "Choose a model that supports Agent mode to make changes.";
            panel.appendAskReadOnlyNotice(reply, null);

            assertNull(findButtonByText(panel, "Switch to Agent mode and send"));
            assertEquals(reply, findComponent(panel, TranscriptView.class).getCard(0).getText());
        });
    }

    @Test
    void queuedAskPlanEditIsNotPresentedAsAPlanAction() throws Exception {
        delivery = MessageDelivery.IMMEDIATE;
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = queueTestPanel();
            findComponent(panel, InteractionModeSelector.class).chatButton().doClick(0);
            panel.setInputEnabled(false);
            send(panel, "add a think time");

            assertTrue(hasLabel(findComponent(panel, QueueStrip.class),
                    "Chat mode can't change the test plan; a read-only reply is queued."));
        });
    }

    @Test
    void agentViewShowsSidebarAndViewSelectorWithoutPersistingSidebarPreference() throws Exception {
        callOnEdtWithPanelConfig(() -> {
            try (var properties = mockStatic(org.qainsights.jmeter.ai.utils.UserPropertiesWriter.class)) {
                AiChatPanel panel = new AiChatPanel();
                panel.configurePanelPlacement(() -> { }, () -> { }, false);
                boolean sidebarWasVisible = panel.isSessionsSidebarVisible();
                var switches = new java.util.concurrent.atomic.AtomicInteger();

                panel.setAgentView(true, switches::incrementAndGet);

                assertTrue(panel.isSessionsSidebarVisible());
                assertFalse((boolean) panelField(panel, "sidebarUserToggled"));
                assertFalse(findButton(panel, "Pop out (" + PanelShortcut.PLACEMENT.hint() + ")").isVisible());
                assertFalse(findButton(panel, "Agent view (" + FeatherWandToolbar.viewShortcutHint() + ")").isVisible());
                java.awt.Component selector = (java.awt.Component) panelField(panel, "workspaceViewSelector");
                assertNotNull(selector);
                assertTrue(selector.isVisible());
                assertTrue(((javax.swing.AbstractButton) ((java.awt.Container) selector).getComponent(0))
                        .isSelected());
                ((javax.swing.AbstractButton) ((java.awt.Container) selector).getComponent(1)).doClick(0);
                assertEquals(1, switches.get());

                panel.setAgentView(false, null);

                assertEquals(sidebarWasVisible, panel.isSessionsSidebarVisible());
                assertTrue(findButton(panel, "Pop out (" + PanelShortcut.PLACEMENT.hint() + ")").isVisible());
                assertTrue(findButton(panel,
                        "Agent view (" + FeatherWandToolbar.viewShortcutHint() + ")").isVisible());
                assertFalse(selector.isVisible());
                properties.verifyNoInteractions();
            }
            return null;
        });
    }

    @Test
    void peekPlanToggleIsAgentOnlyPreservesDraftAndMinimumAndClosesOnExit() throws Exception {
        callOnEdtWithPanelConfig(() -> {
            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(new JMeterTreeModel());
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                AiChatPanel panel = new AiChatPanel();
                javax.swing.JButton peek = findButton(panel, "Peek plan");
                assertNotNull(peek);
                assertFalse(peek.isVisible());

                panel.setAgentView(true, () -> { });
                assertTrue(peek.isVisible());
                assertTrue(peek.isEnabled());
                Dimension minimum = panel.getMinimumSize();
                RichComposerPane composer = findComponent(panel, RichComposerPane.class);
                composer.setText("keep this draft");

                peek.doClick(0);
                assertNotNull(findComponent(panel, PlanPeekPanel.class));
                assertTrue(peek.isSelected());
                assertEquals(minimum, panel.getMinimumSize());
                assertEquals("keep this draft", composer.getText());

                peek.doClick(0);
                assertNull(findComponent(panel, PlanPeekPanel.class));
                assertFalse(peek.isSelected());
                assertEquals("keep this draft", composer.getText());

                peek.doClick(0);
                assertNotNull(findComponent(panel, PlanPeekPanel.class));
                panel.setAgentView(false, null);
                assertNull(findComponent(panel, PlanPeekPanel.class));
                assertFalse(peek.isVisible());
                assertFalse(peek.isSelected());
            }
            return null;
        });
    }

    @Test
    void peekPlanButtonIsDisabledWhenNoPlanIsOpen() throws Exception {
        callOnEdtWithPanelConfig(() -> {
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(null);
                AiChatPanel panel = new AiChatPanel();
                panel.setAgentView(true, () -> { });

                javax.swing.JButton peek = findButton(panel, "Open a test plan to peek");
                assertNotNull(peek);
                assertTrue(peek.isVisible());
                assertFalse(peek.isEnabled());
            }
            return null;
        });
    }

    @Test
    void peekTracksPlanChangesAndModelReplacementWhileInAgentView() throws Exception {
        onEdtWithPanelConfig(() -> {
            JMeterTreeModel model = new JMeterTreeModel();
            JMeterTreeNode root = new JMeterTreeNode(new org.apache.jmeter.config.Arguments(), model);
            model.setRoot(root);
            JTree tree = new JTree(model);
            JMeterTreeListener listener = mock(JMeterTreeListener.class);
            when(listener.getJTree()).thenReturn(tree);
            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeListener()).thenReturn(listener);
            when(gui.getTreeModel()).thenAnswer(invocation -> tree.getModel());
            when(gui.getGui(any(org.apache.jmeter.testelement.TestElement.class)))
                    .thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                AiChatPanel panel = new AiChatPanel();
                panel.addNotify();
                try {
                    panel.setAgentView(true, () -> { });
                    var peek = findButton(panel, "Open a test plan to peek");
                    assertFalse(peek.isEnabled());

                    JMeterTreeNode plan = new JMeterTreeNode(new org.apache.jmeter.testelement.TestPlan(), model);
                    model.insertNodeInto(plan, root, 0);
                    assertTrue(peek.isEnabled());
                    assertEquals("Peek plan", peek.getToolTipText());
                    peek.doClick(0);
                    assertTrue(peek.isSelected());

                    root.removeAllChildren();
                    model.reload();
                    assertFalse(peek.isEnabled());
                    assertFalse(peek.isSelected());
                    assertEquals("Open a test plan to peek", peek.getToolTipText());

                    JMeterTreeModel replacement = new JMeterTreeModel();
                    int initialListeners = replacement.getTreeModelListeners().length;
                    tree.setModel(replacement);
                    assertTrue(peek.isEnabled());
                    panel.setAgentView(false, null);
                    tree.setModel(model);
                    assertEquals(initialListeners, replacement.getTreeModelListeners().length);
                } finally {
                    panel.removeNotify();
                }
            }
        });
    }

    @Test
    void sendingClosesUnpinnedPeekAndLeavesPinnedPeekOpen() throws Exception {
        callOnEdtWithPanelConfig(() -> {
            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(new JMeterTreeModel());
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);

                AiChatPanel unpinned = queueTestPanel();
                unpinned.setAgentView(true, () -> { });
                findButton(unpinned, "Peek plan").doClick(0);
                send(unpinned, "@usage");
                assertNull(findComponent(unpinned, PlanPeekPanel.class));

                AiChatPanel pinned = queueTestPanel();
                pinned.setAgentView(true, () -> { });
                findButton(pinned, "Peek plan").doClick(0);
                javax.swing.JButton pin = findButton(pinned, "Keep open after sending");
                pin.doClick(0);
                assertTrue(pin.isSelected());
                send(pinned, "@usage");
                assertNotNull(findComponent(pinned, PlanPeekPanel.class));
                assertTrue(findButton(pinned, "Peek plan").isSelected());
            }
            return null;
        });
    }

    @Test
    void onlyAnOpenPinnedPeekReturnsAfterVisitingTheIde() throws Exception {
        callOnEdtWithPanelConfig(() -> {
            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(new JMeterTreeModel());
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                AiChatPanel panel = queueTestPanel();
                panel.setAgentView(true, () -> { });
                findButton(panel, "Peek plan").doClick(0);
                panel.setAgentView(false, null);
                panel.setAgentView(true, () -> { });
                assertNull(findComponent(panel, PlanPeekPanel.class));

                findButton(panel, "Peek plan").doClick(0);
                findButton(panel, "Keep open after sending").doClick(0);
                panel.setAgentView(false, null);
                assertNull(findComponent(panel, PlanPeekPanel.class));
                panel.setAgentView(true, () -> { });
                assertNotNull(findComponent(panel, PlanPeekPanel.class));
                assertTrue(findButton(panel, "Keep open after sending").isSelected());
                assertTrue(findButton(panel, "Peek plan").isSelected());

                findButton(panel, "Peek plan").doClick(0);
                panel.setAgentView(false, null);
                panel.setAgentView(true, () -> { });
                assertNull(findComponent(panel, PlanPeekPanel.class));
            }
            return null;
        });
    }

    @Test
    void agentViewSwitchWaitsForSelectorAnimationToSettle() throws Exception {
        var switches = new java.util.concurrent.atomic.AtomicInteger();
        CountDownLatch settled = new CountDownLatch(1);
        AtomicReference<JFrame> frameRef = new AtomicReference<>();
        try {
            callOnEdtWithPanelConfig(() -> {
                AiChatPanel panel = new AiChatPanel();
                panel.configurePanelPlacement(() -> { }, switches::incrementAndGet, false);
                panel.setAgentView(true, switches::incrementAndGet);
                JFrame frame = new JFrame();
                frame.setContentPane(panel);
                frame.setSize(1000, 700);
                frame.setVisible(true);
                frame.validate();
                frameRef.set(frame);
                SegmentedControl<?> selector =
                        (SegmentedControl<?>) panelField(panel, "workspaceViewSelector");
                assertTrue(selector.isShowing());
                ((javax.swing.AbstractButton) selector.getComponent(1)).doClick(0);

                assertTrue(selector.isAnimatingSelection());
                assertEquals(0, switches.get());
                selector.whenSelectionSettled(settled::countDown);
                return null;
            });
            assertTrue(settled.await(2, TimeUnit.SECONDS));
            // The workspace switch runs in the same EDT callback batch as the latch.
            SwingUtilities.invokeAndWait(() -> assertEquals(1, switches.get()));
        } finally {
            if (frameRef.get() != null) {
                SwingUtilities.invokeAndWait(() -> frameRef.get().dispose());
            }
        }
    }

    @Test
    void selectingAgentAgainCancelsPendingIdeSwitch() throws Exception {
        var switches = new java.util.concurrent.atomic.AtomicInteger();
        CountDownLatch settled = new CountDownLatch(1);
        AtomicReference<JFrame> frameRef = new AtomicReference<>();
        try {
            callOnEdtWithPanelConfig(() -> {
                AiChatPanel panel = new AiChatPanel();
                panel.configurePanelPlacement(() -> { }, switches::incrementAndGet, false);
                panel.setAgentView(true, switches::incrementAndGet);
                JFrame frame = new JFrame();
                frame.setContentPane(panel);
                frame.setSize(1000, 700);
                frame.setVisible(true);
                frame.validate();
                frameRef.set(frame);
                SegmentedControl<?> selector =
                        (SegmentedControl<?>) panelField(panel, "workspaceViewSelector");
                ((javax.swing.AbstractButton) selector.getComponent(1)).doClick(0);
                assertTrue(selector.isAnimatingSelection());
                ((javax.swing.AbstractButton) selector.getComponent(0)).doClick(0);
                assertTrue(selector.isAnimatingSelection());
                assertEquals(0, switches.get());
                selector.whenSelectionSettled(settled::countDown);
                return null;
            });
            assertTrue(settled.await(2, TimeUnit.SECONDS));
            assertEquals(0, switches.get());
        } finally {
            if (frameRef.get() != null) {
                SwingUtilities.invokeAndWait(() -> frameRef.get().dispose());
            }
        }
    }

    @Test
    void agentViewSwitchesImmediatelyWithReducedMotion() throws Exception {
        reduceMotionEnabled = true;
        var switches = new java.util.concurrent.atomic.AtomicInteger();
        try {
            callOnEdtWithPanelConfig(() -> {
                AiChatPanel panel = new AiChatPanel();
                panel.configurePanelPlacement(() -> { }, switches::incrementAndGet, false);
                panel.setAgentView(true, switches::incrementAndGet);
                JFrame frame = new JFrame();
                try {
                    frame.setContentPane(panel);
                    frame.setSize(1000, 700);
                    frame.setVisible(true);
                    frame.validate();
                    SegmentedControl<?> selector =
                            (SegmentedControl<?>) panelField(panel, "workspaceViewSelector");
                    ((javax.swing.AbstractButton) selector.getComponent(1)).doClick(0);

                    assertFalse(selector.isAnimatingSelection());
                    assertEquals(1, switches.get());
                } finally {
                    frame.dispose();
                }
                return null;
            });
        } finally {
            reduceMotionEnabled = false;
        }
    }

    @Test
    void reopensUndoneChatWithoutRenderingProviderHistoryMarkers() throws Exception {
        callOnEdtWithPanelConfig(() -> {
            AiChatPanel panel = new AiChatPanel();
            panel.addUserToConversationHistory("Rename Group C");
            panel.beginAgentUndoScope();
            panel.addToConversationHistory("Renamed Group C.");
            panel.appendAgentUndoFooter("Changed a thread group", () -> true, () -> {});
            findButtonByText(panel, "Undo changes").doClick();
            panel.addUserToConversationHistory("What is the thread count?");
            panel.addToConversationHistory("Three threads.");
            var saved = panel.buildSession();
            panel.startNewConversation();
            panel.restoreSession(saved);

            var transcript = (TranscriptView) panelField(panel, "transcript");
            assertEquals(3, transcript.getCardCount());
            assertEquals("Rename Group C", transcript.getCard(0).getText());
            assertEquals("What is the thread count?", transcript.getCard(1).getText());
            assertEquals("Three threads.", transcript.getCard(2).getText());
            var summary = org.qainsights.jmeter.ai.service.session.SessionSummary.from(saved, 0L);
            assertEquals("Rename Group C", summary.title());
            assertEquals(3, summary.turnCount());
            assertFalse(org.qainsights.jmeter.ai.service.session.ConversationExporter.toMarkdown(saved)
                    .contains("Reverted by user"));
            assertFalse(org.qainsights.jmeter.ai.service.session.ConversationExporter.toHtml(saved)
                    .contains("The plan was restored to its pre-run state."));
            assertEquals(saved.turns(), panel.buildSession().turns());
            assertTrue(panel.getAgentUndoReminder().contains("The plan was restored to its pre-run state."));
            return null;
        });
    }

    @Test
    void restoreCarriesSessionModelForReselection() throws Exception {
        restoreSessions = true;
        // plant a session file with a model set (the panel can't pick a model
        // in tests because no provider list loads)
        java.nio.file.Path dir = tempDir.resolve("sessions");
        java.nio.file.Files.createDirectories(dir);
        java.nio.file.Files.writeString(dir.resolve("s1.json"), """
                {"id":"s1","createdAt":1,"model":"openai:gpt-5.1",
                 "turns":[{"role":"user","text":"hi","ts":1}],"attachments":[]}
                """);

        AiChatPanel panel = new AiChatPanel();

        assertEquals("openai:gpt-5.1", panel.restoredSessionModel());
        assertEquals(java.util.List.of("hi"), panel.getConversationHistory());
    }

    @Test
    void restoreIsSkippedWhenPropertyOff() {
        AiChatPanel first = new AiChatPanel();
        first.addUserToConversationHistory("turn");

        AiChatPanel second = new AiChatPanel();
        assertTrue(second.getConversationHistory().isEmpty());
    }

    // --- F9: context stats ---------------------------------------------------

    @Test
    void modelSelectorMovesToFooterAndSendStaysInsideComposer() throws Exception {
        onEdtWithPanelConfig(this::verifyComposerControls);
    }

    private void verifyComposerControls() {
        AiChatPanel panel = new AiChatPanel();
        GeminiBorderPanel composer = findComponent(panel, GeminiBorderPanel.class);
        ModelSelectorPanel selector = findComponent(panel, ModelSelectorPanel.class);
        InputOptionsRow options = findComponent(panel, InputOptionsRow.class);

        assertNotNull(composer);
        assertNotNull(selector);
        assertNotNull(options);
        assertFalse(javax.swing.SwingUtilities.isDescendingFrom(selector, composer));
        assertSame(selector.getParent(), findContextStatsLabel(panel).getParent());
        assertTrue(javax.swing.SwingUtilities.isDescendingFrom(findComponent(panel, AttachmentBar.class), composer));
        assertTrue(javax.swing.SwingUtilities.isDescendingFrom(options.sendButton(), composer));
    }

    @Test
    void agentModeIsPreselectedAfterAttachmentAndMentionActions() throws Exception {
        onEdtWithPanelConfig(this::verifyInitialAgentModeAndLayout);
    }

    private void verifyInitialAgentModeAndLayout() {
        AiChatPanel panel = new AiChatPanel();
        InteractionModeSelector selector = findComponent(panel, InteractionModeSelector.class);
        javax.swing.JButton attach = findButton(
                panel, "Attach a file (jmeter.log, results, or any text file)");

        assertNotNull(selector);
        assertNotNull(attach);
        assertTrue(panel.isAgentModeSelected());
        var mention = findButton(panel, "Insert a command or test plan element (@)");
        assertNotNull(mention);
        assertSame(attach.getParent(), mention.getParent());
        assertSame(selector.getParent(), attach.getParent().getParent());
        var editor = findComponent(panel, RichComposerPane.class);
        assertEquals("Describe a change to your test plan…", editor.getPlaceholder());
        selector.chatButton().doClick(0);
        assertEquals("Ask about your test plan…", editor.getPlaceholder());
    }

    @Test
    void composerKeepsControlsReadableWhenNarrowAndZoomed() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = new AiChatPanel();
            try {
                var model = findComponent(panel, ModelSelectorPanel.class);
                model.setModels(List.of("openai:gpt-5.2"), "openai:gpt-5.2");
                var row = findComponent(panel, InputOptionsRow.class);
                var editor = findComponent(panel, RichComposerPane.class);
                var modes = findComponent(panel, InteractionModeSelector.class);
                var stats = findContextStatsLabel(panel);
                editor.setFont(editor.getFont().deriveFont(18f));
                assertEquals("Message Feather Wand", editor.getAccessibleContext().getAccessibleName());
                editor.setText("Extract the token from Login and use it in Checkout.");
                panel.addUserToConversationHistory("Check the token");
                for (int width : new int[]{500, 360, 350, 720}) {
                    panel.setSize(width, 680);
                    for (int pass = 0; pass < 3; pass++) {
                        layoutRecursively(panel);
                    }
                    assertRowFits(row);
                    assertRowFits(modes);
                    assertEquals(width > UiTokens.COMPOSER_COMPACT_WIDTH, modes.chatButton().getIcon() != null);
                    assertEquals(width > UiTokens.COMPOSER_COMPACT_WIDTH, modes.agentButton().getIcon() != null);
                    assertRowFits(model.getParent());
                    assertTrue(stats.getWidth() >= stats.getPreferredSize().width);
                    assertTrue(editor.getWidth() > width / 2);
                    assertTrue(row.sendButton().getWidth() >= UiTokens.ICON_BUTTON_SIZE);
                }
            } finally {
                panel.cleanup();
            }
        });
    }

    private static void assertRowFits(java.awt.Container row) {
        for (var child : row.getComponents()) {
            if (!child.isVisible()) {
                continue;
            }
            assertTrue(row.getWidth() >= child.getX() + child.getWidth()
                            && row.getHeight() >= child.getY() + child.getHeight(),
                    () -> child.getClass().getSimpleName() + " " + child.getBounds() + " in " + row.getSize());
            for (var other : row.getComponents()) {
                if (child != other && other.isVisible()) {
                    assertFalse(child.getBounds().intersects(other.getBounds()));
                }
            }
        }
    }

    @Test
    void modelThinkingAndEffortShareOneRow() throws Exception {
        onEdtWithPanelConfig(this::verifyReasoningRow);
    }

    private void verifyReasoningRow() {
        AiChatPanel panel = new AiChatPanel();
        ModelSelectorPanel selector = findComponent(panel, ModelSelectorPanel.class);
        ReasoningControls reasoning = findComponent(panel, ReasoningControls.class);
        assertNotNull(selector);
        assertNotNull(reasoning);
        selector.setModels(java.util.List.of("claude-sonnet-4-6"), "claude-sonnet-4-6");
        panel.setSize(500, 760);
        layoutRecursively(panel);

        java.awt.Point selectorPoint = javax.swing.SwingUtilities.convertPoint(selector, 0, 0, panel);
        java.awt.Point reasoningPoint = javax.swing.SwingUtilities.convertPoint(reasoning, 0, 0, panel);
        int selectorCenter = selectorPoint.y + selector.getHeight() / 2;
        int reasoningCenter = reasoningPoint.y + reasoning.getHeight() / 2;

        assertTrue(reasoning.getThinkingToggle().isVisible());
        assertTrue(reasoning.getEffortButton().isVisible());
        assertTrue(Math.abs(selectorCenter - reasoningCenter) <= 2);
    }

    @Test
    void headerControlsShareHeightAlignmentAndSpacing() throws Exception {
        AiChatPanel panel = callOnEdtWithPanelConfig(() -> {
            AiChatPanel chatPanel = new AiChatPanel();
            chatPanel.setSize(500, 760);
            layoutRecursively(chatPanel);
            return chatPanel;
        });
        flushEdt();
        onEdtWithPanelConfig(() -> verifyHeaderControlsLayout(panel));
    }

    private void verifyHeaderControlsLayout(AiChatPanel panel) {
        layoutRecursively(panel);

        javax.swing.AbstractButton record = findButtonByText(panel, "Record");
        javax.swing.JButton overflow = findButton(panel, "More actions");
        javax.swing.JButton newConversation = findButton(
                panel, "Start a new conversation (" + PanelShortcut.NEW_CONVERSATION.hint() + ")");
        assertNotNull(record);
        assertNotNull(overflow);
        assertNotNull(newConversation);

        for (javax.swing.AbstractButton button : java.util.List.of(
                record, overflow, newConversation)) {
            assertEquals(org.qainsights.jmeter.ai.gui.theme.UiTokens.HEADER_CONTROL_HEIGHT,
                    button.getHeight());
        }
        assertTrue(record.getWidth()
                >= org.qainsights.jmeter.ai.gui.theme.UiTokens.HEADER_TEXT_BUTTON_WIDTH);

        java.awt.Point recordPoint = javax.swing.SwingUtilities.convertPoint(record, 0, 0, panel);
        java.awt.Point overflowPoint = javax.swing.SwingUtilities.convertPoint(overflow, 0, 0, panel);
        java.awt.Point newPoint = javax.swing.SwingUtilities.convertPoint(newConversation, 0, 0, panel);
        int recordCenter = recordPoint.y + record.getHeight() / 2;
        assertEquals(recordCenter, overflowPoint.y + overflow.getHeight() / 2);
        assertEquals(recordCenter, newPoint.y + newConversation.getHeight() / 2);
        assertEquals(org.qainsights.jmeter.ai.gui.theme.UiTokens.HEADER_ACTION_GAP,
                overflowPoint.x - recordPoint.x - record.getWidth());
        assertEquals(org.qainsights.jmeter.ai.gui.theme.UiTokens.HEADER_ACTION_GAP,
                newPoint.x - overflowPoint.x - overflow.getWidth());
    }

    @Test
    void minimumHeaderWidthSeparatesAllControlsWithChatsOpenAndClosed() throws Exception {
        recordingEnabled = true;
        verifyMinimumHeaderWidth();
    }

    @Test
    void minimumHeaderWidthKeepsDiscoveryRecordChipVisible() throws Exception {
        verifyMinimumHeaderWidth();
    }

    private void verifyMinimumHeaderWidth() throws Exception {
        callOnEdtWithPanelConfig(() -> {
            AiChatPanel panel = new AiChatPanel();
            for (boolean floating : new boolean[] {false, true}) {
                panel.configurePanelPlacement(() -> {}, floating);
                int closedWidth = 0;
                for (boolean chatsOpen : new boolean[] {false, true}) {
                    panel.setSessionsSidebarVisible(chatsOpen, false);
                    int width = panel.getMinimumSize().width;
                    if (chatsOpen) {
                        assertTrue(width > closedWidth);
                    } else {
                        closedWidth = width;
                    }
                    panel.setSize(width, 700);
                    layoutRecursively(panel);
                    JPanel header = (JPanel) panelField(panel, "headerPanel");
                    panel.updateHeaderDensity(header.getWidth());
                    layoutRecursively(panel);

                    javax.swing.AbstractButton toggle = (javax.swing.AbstractButton)
                            panelField(panel, "sidebarToggleButton");
                    javax.swing.AbstractButton placement = (javax.swing.AbstractButton)
                            panelField(panel, "panelPlacementButton");
                    javax.swing.AbstractButton agentView = (javax.swing.AbstractButton)
                            panelField(panel, "agentViewButton");
                    int previousRight = 0;
                    for (javax.swing.AbstractButton control : java.util.List.of(toggle,
                            findButtonByText(panel, "Record"),
                            findButton(panel, "More actions"),
                            findButton(panel, "Start a new conversation (" + PanelShortcut.NEW_CONVERSATION.hint() + ")"),
                            agentView,
                            placement)) {
                        assertTrue(control.isVisible());
                        int x = SwingUtilities.convertPoint(control, 0, 0, header).x;
                        assertTrue(x >= previousRight, () -> "Overlapping header control: " + control);
                        assertTrue(control.getWidth() > 0);
                        previousRight = x + control.getWidth();
                        assertTrue(previousRight <= header.getWidth());
                    }
                }
            }
            return null;
        });
    }

    @Test
    void narrowHeaderKeepsIconActionsVisible() throws Exception {
        recordingEnabled = true;
        AiChatPanel panel = callOnEdtWithPanelConfig(() -> {
            AiChatPanel chatPanel = new AiChatPanel();
            chatPanel.configurePanelPlacement(() -> {}, false);
            chatPanel.setSize(350, 700);
            layoutRecursively(chatPanel);
            return chatPanel;
        });
        flushEdt();
        onEdtWithPanelConfig(() -> verifyNarrowHeaderControls(panel));
    }

    private void verifyNarrowHeaderControls(AiChatPanel panel) {
        layoutRecursively(panel);
        javax.swing.JButton overflow = findButton(panel, "More actions");
        javax.swing.JButton newConversation = findButton(
                panel, "Start a new conversation (" + PanelShortcut.NEW_CONVERSATION.hint() + ")");
        javax.swing.JButton agentView = findButton(
                panel, "Agent view (" + FeatherWandToolbar.viewShortcutHint() + ")");
        javax.swing.JButton popOut = findButton(panel, "Pop out (" + PanelShortcut.PLACEMENT.hint() + ")");
        javax.swing.AbstractButton record = findButtonByText(panel, "Record");
        RecordingControlPanel recordingControls = findComponent(panel, RecordingControlPanel.class);

        assertNotNull(overflow);
        assertNotNull(newConversation);
        assertNotNull(agentView);
        assertNotNull(popOut);
        assertNotNull(record);
        assertNotNull(recordingControls);
        javax.swing.JLabel recordingStatus = findComponent(recordingControls, javax.swing.JLabel.class);
        assertNotNull(recordingStatus);
        assertFalse(recordingStatus.isVisible());
        assertNull(recordingStatus.getToolTipText());
        int actionCenter = -1;
        for (javax.swing.AbstractButton button : java.util.List.of(
                record, overflow, newConversation, agentView, popOut)) {
            java.awt.Point location = javax.swing.SwingUtilities.convertPoint(
                    button, 0, 0, panel);
            assertTrue(location.x >= 0);
            assertTrue(location.x + button.getWidth() <= panel.getWidth());
            int center = location.y + button.getHeight() / 2;
            if (actionCenter < 0) {
                actionCenter = center;
            }
            assertEquals(actionCenter, center);
        }
    }

    @Test
    void freshConversationUsesDedicatedWelcomeState() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = new AiChatPanel();
            assertNotNull(findComponent(panel, WelcomePanel.class));
        });
    }

    @Test
    void connectedWelcomeKeepsUseCaseCardsWithoutTheComposerChipStrip() throws Exception {
        new org.qainsights.jmeter.ai.service.firstrun.FirstRunState().markDismissed();
        String screenshots = System.getProperty("welcome.screenshots");
        if (screenshots == null) {
            onEdtWithPanelConfig(() -> verifyAndRenderWelcome(null));
            return;
        }
        var previousLaf = UIManager.getLookAndFeel();
        var previousTheme = LafManager.getTheme();
        Path directory = Files.createDirectories(Path.of(screenshots));
        try {
            onEdtWithPanelConfig(() -> {
                LafManager.setTheme(new DarculaTheme());
                JFactory.refreshUI(DarkLaf.class.getName());
                verifyAndRenderWelcome(directory.resolve("darcula-welcome.png"));
                LafManager.setTheme(new IntelliJTheme());
                JFactory.refreshUI(DarkLaf.class.getName());
                verifyAndRenderWelcome(directory.resolve("light-welcome.png"));
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> LafManager.setTheme(previousTheme));
            onEdtWithPanelConfig(() -> UIManager.setLookAndFeel(previousLaf));
        }
    }

    private void verifyAndRenderWelcome(Path screenshot) throws IOException {
        AiChatPanel panel = new AiChatPanel();
        try {
            WelcomePanel welcome = findComponent(panel, WelcomePanel.class);
            assertNotNull(welcome);
            assertEquals(4, welcome.useCaseGrid().cards().size());
            assertTrue(welcome.getMarkdown().contains("Start with your open test plan."));
            assertTrue(welcome.getMarkdown().contains("Type `@` for commands"));
            assertFalse(welcome.getMarkdown().contains("above the message box"));
            assertFalse(hasLabel(panel, "Try with your test plan"));
            if (screenshot != null) {
                panel.setSize(560, 640);
                layoutRecursively(panel);
                layoutRecursively(panel);
                var image = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_ARGB);
                var graphics = image.createGraphics();
                try {
                    panel.printAll(graphics);
                } finally {
                    graphics.dispose();
                }
                ImageIO.write(image, "png", screenshot.toFile());
            }
        } finally {
            panel.cleanup();
        }
    }

    private static boolean hasNote(java.awt.Container root, String text) {
        for (var child : root.getComponents()) {
            if ((child instanceof javax.swing.JTextArea note && note.getText().contains(text))
                    || (child instanceof java.awt.Container container && hasNote(container, text))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasLabel(java.awt.Container root, String text) {
        for (var child : root.getComponents()) {
            if ((child instanceof javax.swing.JLabel label && text.equals(label.getText()))
                    || (child instanceof java.awt.Container container && hasLabel(container, text))) {
                return true;
            }
        }
        return false;
    }

    @Test
    void contextStatsLabelIsInstalledInModelFooter() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = new AiChatPanel();
            ContextStatsLabel found = findContextStatsLabel(panel);
            assertNotNull(found, "the model footer should carry the context-stats label");
        });
    }

    @Test
    void contextStatsResetOnNewConversation() throws Exception {
        onEdtWithPanelConfig(this::verifyContextStatsReset);
    }

    private void verifyContextStatsReset() {
        AiChatPanel panel = new AiChatPanel();
        panel.addUserToConversationHistory("hello");
        ContextStatsLabel label = findContextStatsLabel(panel);
        assertNotNull(label);
        assertTrue(label.hasStats(), "context ring shows after a user turn");
        assertNotNull(label.getIcon());
        assertTrue(label.getToolTipText().contains("tokens used"),
                "tooltip summarizes usage: " + label.getToolTipText());

        panel.startNewConversation();
        assertFalse(label.hasStats(), "context ring clears for the new conversation");
        assertNull(label.getIcon());
    }

    private static void layoutRecursively(java.awt.Container root) {
        root.doLayout();
        for (java.awt.Component component : root.getComponents()) {
            if (component instanceof java.awt.Container container) {
                layoutRecursively(container);
            }
        }
    }

    private static javax.swing.AbstractButton findButtonByText(
            java.awt.Container root, String text) {
        for (java.awt.Component component : root.getComponents()) {
            if (component instanceof javax.swing.AbstractButton button
                    && text.equals(button.getText())) {
                return button;
            }
            if (component instanceof java.awt.Container container) {
                javax.swing.AbstractButton found = findButtonByText(container, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static javax.swing.JButton findButton(
            java.awt.Container root, String tooltip) {
        for (java.awt.Component component : root.getComponents()) {
            if (component instanceof javax.swing.JButton button
                    && tooltip.equals(button.getToolTipText())) {
                return button;
            }
            if (component instanceof java.awt.Container container) {
                javax.swing.JButton found = findButton(container, tooltip);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static <T extends java.awt.Component> T findComponent(
            java.awt.Container root, Class<T> type) {
        for (java.awt.Component component : root.getComponents()) {
            if (type.isInstance(component)) {
                return type.cast(component);
            }
            if (component instanceof java.awt.Container container) {
                T found = findComponent(container, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static ContextStatsLabel findContextStatsLabel(java.awt.Container root) {
        for (java.awt.Component c : root.getComponents()) {
            if (c instanceof ContextStatsLabel) {
                return (ContextStatsLabel) c;
            }
            if (c instanceof java.awt.Container) {
                ContextStatsLabel found = findContextStatsLabel((java.awt.Container) c);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void flushEdt() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
    }

    @Test
    void buildSessionCapturesModelHistoryAndAttachments() {
        AiChatPanel panel = new AiChatPanel();
        panel.attachmentRegistry().register("a.txt", "body",
                org.qainsights.jmeter.ai.service.attach.FileContentPreparer.Mode.RAW);
        panel.addUserToConversationHistory("hello");

        org.qainsights.jmeter.ai.service.session.ConversationSession session = panel.buildSession();
        assertEquals(panel.currentSessionId(), session.id());
        assertEquals(1, session.turns().size());
        assertEquals("user", session.turns().get(0).role());
        assertTrue(session.turns().get(0).timestamp() > 0);
        assertEquals(1, session.attachments().size());
        assertEquals("a.txt", session.attachments().get(0).fileName());
        assertEquals("raw", session.attachments().get(0).mode());
    }

    @Test
    void stopDropsLateStreamCallbacksAndKeepsHistoryAlternating() {
        AiChatPanel panel = new AiChatPanel();
        panel.addUserToConversationHistory("question");
        java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean();
        panel.setCancelHandle(() -> cancelled.set(true));
        java.util.List<Object> delivered = new java.util.ArrayList<>();
        int generation = panel.beginStream();
        java.util.function.Consumer<String> tokens = panel.ifStreamCurrent(generation, delivered::add);
        java.util.function.Consumer<Exception> errors = panel.ifStreamCurrent(generation, delivered::add);
        Runnable complete = panel.runIfStreamCurrent(generation, () -> delivered.add("complete"));

        tokens.accept("early");
        panel.stopCurrentResponse();
        tokens.accept("late");
        errors.accept(new Exception("Stream failed"));
        complete.run();

        assertTrue(cancelled.get());
        assertEquals(java.util.List.of("early"), delivered);
        assertEquals(java.util.List.of("question", AiChatPanel.STOPPED_REPLY), panel.getConversationHistory());
    }

    @Test
    void newStreamAfterStopDeliversNormally() {
        AiChatPanel panel = new AiChatPanel();
        panel.setCancelHandle(() -> { });
        panel.stopCurrentResponse();
        java.util.List<String> delivered = new java.util.ArrayList<>();
        int generation = panel.beginStream();

        panel.<String>ifStreamCurrent(generation, delivered::add).accept("token");

        assertEquals(java.util.List.of("token"), delivered);
    }

    @Test
    void stopAddsAReplyOnlyWhenTheRunningRequestHasNone() {
        AiChatPanel panel = new AiChatPanel();
        panel.addUserToConversationHistory("add a thread group");
        panel.addUserToConversationHistory("question");
        panel.beginStream();
        panel.setCancelHandle(() -> { });
        panel.stopCurrentResponse();

        assertEquals(java.util.List.of("add a thread group", "question", AiChatPanel.STOPPED_REPLY),
                panel.getConversationHistory());
    }

    @Test
    void changingJMeterLookAndFeelPreservesAnUnfocusedCodeSelection() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        var previousLaf = UIManager.getLookAndFeel();
        var previousTheme = LafManager.getTheme();
        var panel = new AtomicReference<AiChatPanel>();
        var frame = new AtomicReference<JFrame>();
        var card = new AtomicReference<MessageCard>();
        var originalArea = new AtomicReference<JTextArea>();
        String code = "first line of the code block\nsecond line of the code block\nthird line of the code block";
        try {
            onEdtWithPanelConfig(() -> {
                LafManager.setTheme(new DarculaTheme());
                JFactory.refreshUI(DarkLaf.class.getName());
                panel.set(new AiChatPanel());
                TranscriptView transcript = findComponent(panel.get(), TranscriptView.class);
                transcript.addAssistantMessage("```text\n" + code + "\n```");
                card.set(transcript.getCard(0));
                frame.set(new JFrame());
                frame.get().add(panel.get());
                frame.get().setSize(800, 600);
                frame.get().setVisible(true);
            });
            onEdtWithPanelConfig(() -> {
                JTextArea oldArea = findComponent(card.get(), JTextArea.class);
                assertNotNull(oldArea);
                originalArea.set(oldArea);
                oldArea.select(12, 75);
                assertFalse(oldArea.isFocusOwner());
                assertEquals(code.substring(12, 75), oldArea.getSelectedText());

                LafManager.setTheme(new IntelliJTheme());
                JFactory.refreshUI(DarkLaf.class.getName());
                assertInstanceOf(IntelliJTheme.class, LafManager.getInstalledTheme());
                assertEquals(75, oldArea.getCaret().getDot(),
                        "JMeter's component-tree refresh must retain the range before the transcript rebuild");
                assertEquals(12, oldArea.getCaret().getMark());
            });
            onEdtWithPanelConfig(() -> {
                JTextArea newArea = findComponent(card.get(), JTextArea.class);
                assertNotNull(newArea);
                assertNotSame(originalArea.get(), newArea);
                assertEquals(75, newArea.getCaret().getDot());
                assertEquals(12, newArea.getCaret().getMark());
                assertEquals(code.substring(12, 75), newArea.getSelectedText());
            });
        } finally {
            onEdtWithPanelConfig(() -> {
                if (panel.get() != null) {
                    panel.get().cleanup();
                }
                if (frame.get() != null) {
                    frame.get().dispose();
                }
                LafManager.setTheme(previousTheme);
                UIManager.setLookAndFeel(previousLaf);
            });
        }
    }

    @Test
    void completingAStreamKeepsTheFocusedTranscriptSelectionVisible() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        Robot robot = new Robot();
        AiChatPanel panel = callOnEdtWithPanelConfig(AiChatPanel::new);
        JFrame frame = new JFrame();
        String reply = "Text to select in the streaming reply.";
        try {
            onEdtWithPanelConfig(() -> {
                frame.add(panel);
                frame.setSize(800, 600);
                panel.setInputEnabled(false);
                panel.beginStream();
                panel.appendStreamToken(reply);
                frame.setVisible(true);
            });
            robot.waitForIdle();
            var windowFocused = new FutureTask<>(frame::isFocused);
            SwingUtilities.invokeAndWait(windowFocused);
            assumeTrue(windowFocused.get(), "The test window could not acquire keyboard focus");
            var focused = new CompletableFuture<Void>();
            JTextPane body = callOnEdtWithPanelConfig(() -> {
                TranscriptView transcript = findComponent(panel, TranscriptView.class);
                JTextPane text = findComponent(transcript.getCard(0), JTextPane.class);
                text.addFocusListener(new FocusAdapter() {
                    @Override
                    public void focusGained(FocusEvent event) {
                        focused.complete(null);
                    }
                });
                if (text.isFocusOwner()) {
                    focused.complete(null);
                } else {
                    text.requestFocusInWindow();
                }
                return text;
            });
            focused.get(5, TimeUnit.SECONDS);
            onEdtWithPanelConfig(() -> {
                body.select(0, 4);
                assertTrue(body.isFocusOwner());
                assertTrue(body.getCaret().isSelectionVisible());
                panel.onStreamComplete(reply);
            });
            robot.waitForIdle();
            onEdtWithPanelConfig(() -> {
                assertTrue(findComponent(panel, RichComposerPane.class).isEnabled());
                assertEquals("Text", body.getSelectedText());
                assertTrue(body.isFocusOwner(), "Completion should not transfer focus to the composer");
                assertTrue(body.getCaret().isSelectionVisible());
            });
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }

    @Test
    void completionQueuedBeforeStopIsDroppedOnTheEdt() throws Exception {
        AiChatPanel panel = new AiChatPanel();
        panel.addUserToConversationHistory("question");
        panel.beginStream();
        panel.setCancelHandle(() -> { });
        javax.swing.SwingUtilities.invokeAndWait(() -> panel.appendStreamToken("partial"));
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            panel.onStreamComplete("partial and the rest");
            panel.stopCurrentResponse();
        });
        onEdtWithPanelConfig(() -> verifyStoppedStreamTranscript(panel));
    }

    private void verifyStoppedStreamTranscript(AiChatPanel panel) throws Exception {
        java.lang.reflect.Field field = AiChatPanel.class.getDeclaredField("transcript");
        field.setAccessible(true);
        TranscriptView transcript = (TranscriptView) field.get(panel);
        java.util.List<String> texts = new java.util.ArrayList<>();
        try {
            for (int i = 0; ; i++) {
                texts.add(transcript.getCard(i).getText());
            }
        } catch (IndexOutOfBoundsException end) {
            // no more cards
        }
        assertTrue(texts.contains("partial"), texts.toString());
        assertTrue(texts.stream().noneMatch(text -> text.contains("the rest")), texts.toString());
    }

    @Test
    void authRecoveryOpensSetupOnTheFailedModelEvenAfterSwitchingModels() throws Exception {
        var error = UnauthorizedException.builder().headers(Headers.builder().build())
                .error(ErrorObject.builder().message("Invalid key").code("").param("").type("").build())
                .build();
        assertRecoveryOpensSetupForFailedModel("openai:gpt-4o", error, ProviderSetupOption.OPENAI);
    }

    @Test
    void credentialsRecoveryOpensSetupOnTheFailedModelEvenAfterSwitchingModels() throws Exception {
        assertRecoveryOpensSetupForFailedModel("meta:muse-spark-1.1",
                new ProviderCredentialsException("Add your Meta API key"), ProviderSetupOption.META_MUSE);
    }

    private void assertRecoveryOpensSetupForFailedModel(
            String failedModel, Exception error, ProviderSetupOption expectedOption) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        onEdtWithPanelConfig(() -> {
            AiChatPanel panel = new AiChatPanel();
            String otherModel = "claude-sonnet-4-6";
            ModelSelectorPanel selector = findComponent(panel, ModelSelectorPanel.class);
            selector.setModels(java.util.List.of(failedModel, otherModel), failedModel);

            panel.onWorkerError("Request failed", error,
                    org.qainsights.jmeter.ai.utils.ProviderErrors.describe(error), failedModel);
            selector.applyIfAvailable(otherModel);
            assertEquals(otherModel, panel.getSelectedModel());

            TranscriptView transcript = findComponent(panel, TranscriptView.class);
            QuietButton setup = Arrays.stream(transcript.getComponents())
                    .filter(javax.swing.JPanel.class::isInstance)
                    .map(javax.swing.JPanel.class::cast)
                    .flatMap(row -> Arrays.stream(row.getComponents()))
                    .filter(QuietButton.class::isInstance)
                    .map(QuietButton.class::cast)
                    .filter(button -> "Open provider setup".equals(button.getText()))
                    .findFirst().orElseThrow();
            FutureTask<ProviderSetupOption> selection = new FutureTask<>(() -> {
                var dialog = Arrays.stream(Window.getWindows()).filter(Window::isShowing)
                        .filter(ProviderSetupDialog.class::isInstance).findFirst().orElseThrow();
                try {
                    var field = ProviderSetupDialog.class.getDeclaredField("selectedOption");
                    field.setAccessible(true);
                    return (ProviderSetupOption) field.get(dialog);
                } finally {
                    dialog.dispose();
                }
            });
            SwingUtilities.invokeLater(selection);
            setup.doClick();
            assertTrue(selection.isDone(), "Provider setup did not open");
            assertEquals(expectedOption, selection.get());
        });
    }

    @Test
    void failedRequestSavesAPlaceholderReplySoRolesKeepAlternating() throws Exception {
        AiChatPanel panel = new AiChatPanel();
        panel.addUserToConversationHistory("question");

        panel.onWorkerError("failed", new Exception("boom"), "Could not reach the provider");
        javax.swing.SwingUtilities.invokeAndWait(() -> { });

        assertEquals(java.util.List.of("question", org.qainsights.jmeter.ai.service.HistoryWindow.FAILED_REPLY),
                panel.getConversationHistory());
    }

    @Test
    void errorWithNoPendingUserTurnAddsNothing() throws Exception {
        AiChatPanel panel = new AiChatPanel();
        panel.addUserToConversationHistory("question");
        panel.addToConversationHistory("answer");

        panel.onWorkerError("failed", new Exception("boom"), "Could not reach the provider");
        javax.swing.SwingUtilities.invokeAndWait(() -> { });

        assertEquals(java.util.List.of("question", "answer"), panel.getConversationHistory());
    }

    @Test
    void streamFailureKeepsThePartialReplyInsteadOfThePlaceholder() throws Exception {
        AiChatPanel panel = new AiChatPanel();
        panel.addUserToConversationHistory("question");
        panel.beginStream();
        javax.swing.SwingUtilities.invokeAndWait(() -> panel.appendStreamToken("Partial answer"));

        panel.onStreamError("failed", new Exception("timeout"), "Provider timed out");
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
        javax.swing.SwingUtilities.invokeAndWait(() -> { });

        assertEquals(java.util.List.of("question", "Partial answer"), panel.getConversationHistory());
    }

    @Test
    void newConversationStopsTheRunningStreamSoItsLateFailureStaysOut() throws Exception {
        AiChatPanel panel = new AiChatPanel();
        panel.addUserToConversationHistory("question A");
        int generation = panel.beginStream();
        panel.setCancelHandle(() -> { });
        java.util.function.Consumer<Exception> errors = panel.ifStreamCurrent(generation,
                e -> panel.onStreamError("failed", e, "Provider timed out"));

        javax.swing.SwingUtilities.invokeAndWait(panel::startNewConversation);
        panel.addUserToConversationHistory("question B");
        errors.accept(new Exception("timeout"));
        javax.swing.SwingUtilities.invokeAndWait(() -> { });

        assertEquals(java.util.List.of("question B"), panel.getConversationHistory());
    }

    @Test void commandRequestsShowPrivacyAndAllowanceWithoutChangingTheWelcomeOnSelection() throws Exception {
        onEdtWithPanelConfig(this::verifyFreeCommandTranscript);
    }

    private void verifyFreeCommandTranscript() throws Exception {
        AiChatPanel panel = new AiChatPanel();
        org.qainsights.jmeter.ai.service.StarterAiService service = org.mockito.Mockito.mock(org.qainsights.jmeter.ai.service.StarterAiService.class);
        org.mockito.Mockito.when(service.showPrivacyNotice()).thenReturn(true, false);
        installFreeRouter(panel, service);
        panel.resolveAiService(org.qainsights.jmeter.ai.service.StarterAiService.MODEL_ID);
        panel.resolveAiService(org.qainsights.jmeter.ai.service.StarterAiService.MODEL_ID);
        org.mockito.Mockito.verify(service, org.mockito.Mockito.never()).showPrivacyNotice();
        org.mockito.Mockito.when(service.getRemainingMessage()).thenReturn("7 of 10 free messages left.");
        var commandService = panel.resolveCommandAiService(org.qainsights.jmeter.ai.service.StarterAiService.MODEL_ID);
        org.mockito.Mockito.verify(service, org.mockito.Mockito.never()).showPrivacyNotice();
        commandService.generateResponse(java.util.List.of("Lint this"));
        panel.onWorkerSuccess("Lint result");
        commandService.generateResponse(java.util.List.of("Optimize this"));
        panel.onWorkerSuccess("Optimization result");
        TranscriptView transcript = (TranscriptView) panelField(panel, "transcript");
        long notices = java.util.Arrays.stream(transcript.getComponents()).filter(javax.swing.JTextArea.class::isInstance)
                .map(javax.swing.JTextArea.class::cast).filter(text -> text.getText().contains(
                        org.qainsights.jmeter.ai.service.StarterAiService.PRIVACY_NOTICE)).count();
        assertEquals(1, notices);
        assertTrue(java.util.Arrays.stream(transcript.getComponents()).filter(javax.swing.JTextArea.class::isInstance)
                .map(javax.swing.JTextArea.class::cast).anyMatch(text -> text.getText().contains("7 of 10")));
        assertEquals(1, java.util.Arrays.stream(transcript.getComponents()).filter(QuietButton.class::isInstance).count());
    }

    @Test void freeStreamReadsTheOriginalServicesAllowanceAfterReload() throws Exception {
        AtomicReference<Runnable> complete = new AtomicReference<>();
        TranscriptView transcript = callOnEdtWithPanelConfig(() -> startFreeStreamAndSwapRouter(complete));

        assertNotNull(complete.get());
        FutureTask<Void> completion = new FutureTask<>(complete.get(), null);
        Thread worker = new Thread(completion, "test-starter-stream");
        worker.setDaemon(true);
        worker.start();
        completion.get(5, TimeUnit.SECONDS);

        SwingUtilities.invokeAndWait(() -> assertTrue(java.util.Arrays.stream(transcript.getComponents())
                .filter(javax.swing.JTextArea.class::isInstance)
                .map(javax.swing.JTextArea.class::cast).anyMatch(text -> text.getText().contains("7 of 10"))));
    }

    private TranscriptView startFreeStreamAndSwapRouter(AtomicReference<Runnable> complete) throws Exception {
        AiChatPanel panel = new AiChatPanel();
        org.qainsights.jmeter.ai.service.StarterAiService original = org.mockito.Mockito.mock(org.qainsights.jmeter.ai.service.StarterAiService.class);
        org.mockito.Mockito.when(original.getRemainingMessage()).thenReturn("7 of 10 free messages left.");
        org.mockito.Mockito.when(original.generateStreamResponse(org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenAnswer(call -> { complete.set(call.getArgument(3)); return (Runnable) () -> { }; });
        installFreeRouter(panel, original);
        ModelSelectorPanel selector = (ModelSelectorPanel) panelField(panel, "modelSelectorPanel");
        selector.setModels(java.util.List.of(org.qainsights.jmeter.ai.service.StarterAiService.MODEL_ID),
                org.qainsights.jmeter.ai.service.StarterAiService.MODEL_ID);
        panel.getAiStreamResponse("Hi", token -> { }, () -> { }, e -> fail(e));
        installFreeRouter(panel, org.mockito.Mockito.mock(org.qainsights.jmeter.ai.service.StarterAiService.class));
        return (TranscriptView) panelField(panel, "transcript");
    }

    @Test void localCommandSuccessDoesNotShowAFreeConnectAction() throws Exception {
        TranscriptView transcript = callOnEdtWithPanelConfig(this::completeLocalCommand);
        SwingUtilities.invokeAndWait(() -> assertFalse(java.util.Arrays.stream(transcript.getComponents())
                .filter(QuietButton.class::isInstance)
                .map(QuietButton.class::cast).anyMatch(button -> "Connect a provider".equals(button.getText()))));
    }

    @Test
    void sessionsSidebarTogglesVisibility() throws Exception {
        callOnEdtWithPanelConfig(() -> {
            AiChatPanel panel = new AiChatPanel();
            assertNotNull(panel.sessionSidebar());
            boolean initial = panel.isSessionsSidebarVisible();
            panel.setSessionsSidebarVisible(!initial, false);
            assertEquals(!initial, panel.isSessionsSidebarVisible());
            panel.setSessionsSidebarVisible(initial, false);
            assertEquals(initial, panel.isSessionsSidebarVisible());
            return null;
        });
    }

    @Test
    void sessionsSidebarWidthAndStatusSurviveAgentViewSwitches() throws Exception {
        sessionsSidebarWidth = "280";
        java.util.Properties properties = org.apache.jmeter.util.JMeterUtils.getJMeterProperties();
        Object previousOpen = properties.get(AiChatPanel.SIDEBAR_OPEN_PROPERTY);
        Object previousWidth = properties.get(AiChatPanel.SIDEBAR_WIDTH_PROPERTY);
        Object previousUserProperties = properties.get("user.properties");
        properties.setProperty("user.properties", tempDir.resolve("sidebar-user.properties").toString());
        properties.setProperty(AiChatPanel.SIDEBAR_OPEN_PROPERTY, "true");
        try {
            onEdtWithPanelConfig(() -> {
                AiChatPanel panel = new AiChatPanel();
                assertEquals(280, panel.sessionSidebar().getPreferredSize().width);

                panel.setSessionsSidebarVisible(true, false);
                panel.sessionSidebar().setPreferredWidth(300);
                panel.setAgentView(true, () -> { });

                assertEquals(300, panel.sessionSidebar().getPreferredSize().width);
                assertTrue(panel.isSessionsSidebarVisible());

                panel.setSessionsSidebarVisible(false, true);
                panel.setAgentView(false, null);

                assertEquals(300, panel.sessionSidebar().getPreferredSize().width);
                assertFalse(panel.isSessionsSidebarVisible());
            });
            waitUntilEdt(() -> "false".equals(
                    org.apache.jmeter.util.JMeterUtils.getProperty(AiChatPanel.SIDEBAR_OPEN_PROPERTY)));
        } finally {
            restoreRuntimeProperty(AiChatPanel.SIDEBAR_OPEN_PROPERTY, previousOpen);
            restoreRuntimeProperty(AiChatPanel.SIDEBAR_WIDTH_PROPERTY, previousWidth);
            restoreRuntimeProperty("user.properties", previousUserProperties);
        }
    }

    @Test
    void resizingPersistsWidthWithoutChangingVisibility() throws Exception {
        sessionsSidebarWidth = "280";
        java.util.Properties properties = org.apache.jmeter.util.JMeterUtils.getJMeterProperties();
        Object previousOpen = properties.get(AiChatPanel.SIDEBAR_OPEN_PROPERTY);
        Object previousWidth = properties.get(AiChatPanel.SIDEBAR_WIDTH_PROPERTY);
        Object previousUserProperties = properties.get("user.properties");
        properties.setProperty("user.properties", tempDir.resolve("sidebar-width.properties").toString());
        properties.setProperty(AiChatPanel.SIDEBAR_OPEN_PROPERTY, "false");
        properties.remove(AiChatPanel.SIDEBAR_WIDTH_PROPERTY);
        try {
            onEdtWithPanelConfig(() -> {
                AiChatPanel panel = new AiChatPanel();
                panel.sessionSidebar().setPreferredWidth(300);
                panel.onSidebarResized(300, true);
            });
            waitUntilEdt(() -> "300".equals(
                    org.apache.jmeter.util.JMeterUtils.getProperty(AiChatPanel.SIDEBAR_WIDTH_PROPERTY)));
            assertEquals("false",
                    org.apache.jmeter.util.JMeterUtils.getProperty(AiChatPanel.SIDEBAR_OPEN_PROPERTY));

            properties.remove(AiChatPanel.SIDEBAR_OPEN_PROPERTY);
            onEdtWithPanelConfig(() -> {
                AiChatPanel panel = new AiChatPanel();
                panel.sessionSidebar().setPreferredWidth(320);
                panel.onSidebarResized(320, true);
            });
            waitUntilEdt(() -> "320".equals(
                    org.apache.jmeter.util.JMeterUtils.getProperty(AiChatPanel.SIDEBAR_WIDTH_PROPERTY)));
            assertNull(org.apache.jmeter.util.JMeterUtils.getProperty(AiChatPanel.SIDEBAR_OPEN_PROPERTY));
        } finally {
            restoreRuntimeProperty(AiChatPanel.SIDEBAR_OPEN_PROPERTY, previousOpen);
            restoreRuntimeProperty(AiChatPanel.SIDEBAR_WIDTH_PROPERTY, previousWidth);
            restoreRuntimeProperty("user.properties", previousUserProperties);
        }
    }

    @Test
    void headerDensityAndDockedSplitAutoWidenAvoidCrowding() throws Exception {
        callOnEdtWithPanelConfig(() -> {
            AiChatPanel panel = new AiChatPanel();
            javax.swing.JPanel titleStack = (javax.swing.JPanel) panelField(panel, "titleStack");
            JComponent recordingControl = (JComponent) panelField(panel, "recordingControl");

            // Ultra-narrow header (e.g. 500px split with sidebar open and no room to widen) hides titleStack
            panel.updateHeaderDensity(250);
            assertFalse(titleStack.isVisible());

            // Full-width header shows both titleStack and Record chip
            panel.updateHeaderDensity(520);
            assertTrue(titleStack.isVisible());
            assertTrue(recordingControl.isVisible());

            // Docked inside a wide JMeter split, opening the sidebar widens the right pane and closing restores it
            javax.swing.JPanel leftPane = new javax.swing.JPanel();
            javax.swing.JSplitPane split = new javax.swing.JSplitPane(
                    javax.swing.JSplitPane.HORIZONTAL_SPLIT, leftPane, panel);
            split.setSize(1280, 720);
            split.setDividerLocation(780);
            split.doLayout();
            int beforeDivider = split.getDividerLocation();

            panel.setSessionsSidebarVisible(true, false);
            assertEquals(beforeDivider - SessionSidebarPanel.PREFERRED_WIDTH, split.getDividerLocation());

            panel.setSessionsSidebarVisible(false, false);
            assertEquals(beforeDivider, split.getDividerLocation());

            // A wider sidebar can also push the outer divider through minimum-width enforcement.
            panel.setSessionsSidebarVisible(true, false);
            panel.sessionSidebar().setPreferredWidth(SessionSidebarPanel.MAX_WIDTH);
            panel.doLayout();
            SidePanelDock.keepRightMinimum(split);
            panel.trackMinimumDrivenDivider();
            panel.setSessionsSidebarVisible(false, false);
            assertEquals(beforeDivider, split.getDividerLocation());

            // A manual outer-divider move is left alone when Chats closes.
            split.setDividerLocation(beforeDivider);
            panel.setSessionsSidebarVisible(true, false);
            int manualDivider = split.getDividerLocation() - 37;
            split.setDividerLocation(manualDivider);
            panel.setSessionsSidebarVisible(false, false);
            assertEquals(manualDivider, split.getDividerLocation());
            return null;
        });
    }

    @Test
    void tryingTheFirstRunAgainLeavesAnotherPlanAlone() throws Exception {
        onEdtWithPanelConfig(() -> {
            AiChatPanel chat = new AiChatPanel();
            TranscriptView transcript = (TranscriptView) panelField(chat, "transcript");
            try (var guiStatic = mockStatic(GuiPackage.class)) {
                GuiPackage gui = mock(GuiPackage.class);
                guiStatic.when(GuiPackage::getInstance).thenReturn(gui);
                when(gui.getTestPlanFile()).thenReturn("/plans/earlier.jmx");
                var earlier = org.qainsights.jmeter.ai.service.session.TestPlanContext.currentForRun();
                assertTrue(earlier.matchesOpenPlan());

                when(gui.getTestPlanFile()).thenReturn("/plans/other.jmx");
                chat.retryGuidedFirstRun(FirstRunWizardCard.ProviderChoice.FREE_AGENT,
                        org.qainsights.jmeter.ai.service.firstrun.FirstRunTarget.demoTarget(), earlier);
            }

            assertEquals(List.of(), chat.getConversationHistory());
            assertTrue(transcriptText(transcript).contains("Another test plan is open now."));
        });
    }

    @Test
    void workloadResultFromTheMenuStaysInTheActiveChatWithItsRequest() throws Exception {
        AiChatPanel panel = callOnEdtWithPanelConfig(() -> {
            AiChatPanel p = new AiChatPanel();
            ((ConversationStore) panelField(p, "sessionStore")).save(
                    org.qainsights.jmeter.ai.service.session.ConversationSession.fromHistory(
                            "session-workload-preview", 1_000L, "openai:gpt-5.1",
                            List.of("Hello", "Reply"), List.of(1_000L, 2_000L), List.of()));
            p.addUserToConversationHistory("Plan a test");
            p.addToConversationHistory("Done");
            p.setInputEnabled(false);
            p.setCancelHandle(() -> {});
            return p;
        });
        try {
            callOnEdt(() -> {
                assertTrue(panel.isWorking());
                panel.openRecentSession("session-workload-preview");
                return null;
            });
            waitUntilEdt(panel::isViewingOtherSession);
            callOnEdt(() -> {
                // The reply is in and the person still reads the other chat.
                panel.setCancelHandle(null);
                panel.setInputEnabled(true);
                assertFalse(panel.isWorking());

                panel.showWorkloadResult("Applied. Run @undo to revert.", true);
                assertFalse(panel.isViewingOtherSession());
                assertEquals(List.of("Plan a test", "Done", "@load", "Applied. Run @undo to revert."),
                        panel.getConversationHistory());
                return null;
            });
        } finally {
            ((ConversationStore) panelField(panel, "sessionStore")).deletePermanently("session-workload-preview");
        }
    }

    @Test
    void openRecentSessionDuringActiveRunShowsReadOnlyPreviewAndReturnsToRunningSession() throws Exception {
        AiChatPanel panel = callOnEdtWithPanelConfig(() -> {
            AiChatPanel p = new AiChatPanel();
            ConversationStore store = (ConversationStore) panelField(p, "sessionStore");
            org.qainsights.jmeter.ai.service.session.ConversationSession sessionA =
                    org.qainsights.jmeter.ai.service.session.ConversationSession.fromHistory(
                            "session-a-preview-test", 1_000L, "openai:gpt-5.1",
                            List.of("Hello from A", "Reply in A"),
                            List.of(1_000L, 2_000L),
                            List.of());
            store.save(sessionA);

            p.addUserToConversationHistory("Run agent in session B");
            p.setInputEnabled(false);
            p.setCancelHandle(() -> {});
            return p;
        });

        String sessionBId = callOnEdt(panel::currentSessionId);
        try {
            callOnEdt(() -> {
                panel.openRecentSession("session-a-preview-test");
                return null;
            });

            waitUntilEdt(() -> panel.isViewingOtherSession());

            callOnEdt(() -> {
                assertEquals("session-a-preview-test", panel.displayedSessionId());
                assertEquals(sessionBId, panel.currentSessionId());

                JPanel banner = (JPanel) panelField(panel, "viewOnlyBanner");
                assertTrue(banner.isVisible());

                javax.swing.JScrollPane scrollPane = (javax.swing.JScrollPane) panelField(panel, "transcriptScrollPane");
                TranscriptView liveTranscript = (TranscriptView) panelField(panel, "transcript");
                TranscriptView preview = (TranscriptView) panelField(panel, "previewTranscript");
                assertNotNull(preview);
                assertSame(preview, scrollPane.getViewport().getView());
                assertNotSame(liveTranscript, preview);

                JComponent messageField = (JComponent) panelField(panel, "messageField");
                assertFalse(messageField.isEnabled());
                assertEquals(sessionBId, panel.sessionSidebar().runningSessionId());

                // Background run keeps updating session B without disturbing session A preview
                panel.addToConversationHistory("Agent progress in B");
                assertTrue(panel.isViewingOtherSession());
                assertSame(preview, scrollPane.getViewport().getView());
                assertTrue(panel.getConversationHistory().stream().anyMatch(h -> h.contains("Agent progress in B")));

                // Clicking the running session returns to the live transcript
                panel.openRecentSession(sessionBId);
                assertFalse(panel.isViewingOtherSession());
                assertSame(liveTranscript, scrollPane.getViewport().getView());
                assertFalse(banner.isVisible());
                assertEquals(sessionBId, panel.displayedSessionId());
                return null;
            });
        } finally {
            ConversationStore store = (ConversationStore) panelField(panel, "sessionStore");
            store.deletePermanently("session-a-preview-test");
            store.deletePermanently(sessionBId);
        }
    }

    @Test
    void backgroundRunCompletionPromotesPreviewedSessionToActive() throws Exception {
        AiChatPanel panel = callOnEdtWithPanelConfig(() -> {
            AiChatPanel p = new AiChatPanel();
            ConversationStore store = (ConversationStore) panelField(p, "sessionStore");
            org.qainsights.jmeter.ai.service.session.ConversationSession sessionA =
                    org.qainsights.jmeter.ai.service.session.ConversationSession.fromHistory(
                            "session-a-promote-test", 1_000L, "openai:gpt-5.1",
                            List.of("Question in A", "Answer in A"),
                            List.of(1_000L, 2_000L),
                            List.of());
            store.save(sessionA);

            p.addUserToConversationHistory("Run agent in session B");
            p.setInputEnabled(false);
            p.setCancelHandle(() -> {});
            return p;
        });

        String sessionBId = callOnEdt(panel::currentSessionId);
        try {
            callOnEdt(() -> {
                panel.openRecentSession("session-a-promote-test");
                return null;
            });
            waitUntilEdt(() -> panel.isViewingOtherSession());

            callOnEdt(() -> {
                panel.hideStopButton();
                panel.requestFinished(true);
                return null;
            });
            waitUntilEdt(() -> !panel.isViewingOtherSession() && "session-a-promote-test".equals(panel.currentSessionId()));

            callOnEdt(() -> {
                assertEquals("session-a-promote-test", panel.currentSessionId());
                assertEquals("session-a-promote-test", panel.displayedSessionId());
                JPanel banner = (JPanel) panelField(panel, "viewOnlyBanner");
                assertFalse(banner.isVisible());
                JComponent messageField = (JComponent) panelField(panel, "messageField");
                assertTrue(messageField.isEnabled());
                assertEquals("", panel.sessionSidebar().runningSessionId());
                return null;
            });
        } finally {
            ConversationStore store = (ConversationStore) panelField(panel, "sessionStore");
            store.deletePermanently("session-a-promote-test");
            store.deletePermanently(sessionBId);
        }
    }

    @Test
    void backgroundRunWithUndoDoesNotAutoPromoteAndPreservesUndo() throws Exception {
        AiChatPanel panel = callOnEdtWithPanelConfig(() -> {
            AiChatPanel p = new AiChatPanel();
            ConversationStore store = (ConversationStore) panelField(p, "sessionStore");
            org.qainsights.jmeter.ai.service.session.ConversationSession sessionA =
                    org.qainsights.jmeter.ai.service.session.ConversationSession.fromHistory(
                            "session-a-undo-test", 1_000L, "openai:gpt-5.1",
                            List.of("Question in A", "Answer in A"),
                            List.of(1_000L, 2_000L),
                            List.of());
            store.save(sessionA);

            p.addUserToConversationHistory("Edit plan in session B");
            p.setInputEnabled(false);
            p.setCancelHandle(() -> {});
            return p;
        });

        String sessionBId = callOnEdt(panel::currentSessionId);
        try {
            callOnEdt(() -> {
                panel.openRecentSession("session-a-undo-test");
                return null;
            });
            waitUntilEdt(() -> panel.isViewingOtherSession());

            callOnEdt(() -> {
                panel.appendAgentUndoFooter("Changed 1 element", () -> true, () -> {});
                panel.hideStopButton();
                panel.requestFinished(true);
                return null;
            });
            // Pump EDT to let requestFinished invokeLater settle
            callOnEdt(() -> null);

            callOnEdt(() -> {
                assertTrue(panel.isViewingOtherSession());
                assertEquals(sessionBId, panel.currentSessionId());
                assertNotNull(panelField(panel, "lastAgentUndo"));

                javax.swing.JLabel bannerLabel = (javax.swing.JLabel) panelField(panel, "viewOnlyBannerLabel");
                assertTrue(bannerLabel.getText().contains("Finished"));
                assertTrue(bannerLabel.getText().contains("Undo available"));
                QuietButton openBtn = (QuietButton) panelField(panel, "openPreviewedButton");
                assertTrue(openBtn.isVisible());

                // Returning to session B keeps Undo intact
                panel.exitViewOnlySession();
                assertFalse(panel.isViewingOtherSession());
                assertEquals(sessionBId, panel.currentSessionId());
                assertNotNull(panelField(panel, "lastAgentUndo"));
                return null;
            });
        } finally {
            ConversationStore store = (ConversationStore) panelField(panel, "sessionStore");
            store.deletePermanently("session-a-undo-test");
            store.deletePermanently(sessionBId);
        }
    }

    @Test
    void backgroundRunWithUnsentDraftDoesNotAutoPromote() throws Exception {
        AiChatPanel panel = callOnEdtWithPanelConfig(() -> {
            AiChatPanel p = new AiChatPanel();
            ConversationStore store = (ConversationStore) panelField(p, "sessionStore");
            org.qainsights.jmeter.ai.service.session.ConversationSession sessionA =
                    org.qainsights.jmeter.ai.service.session.ConversationSession.fromHistory(
                            "session-a-draft-test", 1_000L, "openai:gpt-5.1",
                            List.of("Question in A", "Answer in A"),
                            List.of(1_000L, 2_000L),
                            List.of());
            store.save(sessionA);

            p.addUserToConversationHistory("Run in session B");
            javax.swing.text.JTextComponent messageField =
                    (javax.swing.text.JTextComponent) panelField(p, "messageField");
            messageField.setText("Draft follow-up for B");
            p.setInputEnabled(false);
            p.setCancelHandle(() -> {});
            return p;
        });

        String sessionBId = callOnEdt(panel::currentSessionId);
        try {
            callOnEdt(() -> {
                panel.openRecentSession("session-a-draft-test");
                return null;
            });
            waitUntilEdt(() -> panel.isViewingOtherSession());

            callOnEdt(() -> {
                panel.hideStopButton();
                panel.requestFinished(true);
                return null;
            });
            callOnEdt(() -> null);

            callOnEdt(() -> {
                assertTrue(panel.isViewingOtherSession());
                assertEquals(sessionBId, panel.currentSessionId());
                QuietButton openBtn = (QuietButton) panelField(panel, "openPreviewedButton");
                assertTrue(openBtn.isVisible());
                return null;
            });
        } finally {
            ConversationStore store = (ConversationStore) panelField(panel, "sessionStore");
            store.deletePermanently("session-a-draft-test");
            store.deletePermanently(sessionBId);
        }
    }

    @Test
    void promotionPreservesMetadataEditsAndDisplayedExportUsesPreviewSession() throws Exception {
        AiChatPanel panel = callOnEdtWithPanelConfig(() -> {
            AiChatPanel p = new AiChatPanel();
            ConversationStore store = (ConversationStore) panelField(p, "sessionStore");
            org.qainsights.jmeter.ai.service.session.ConversationSession sessionA =
                    org.qainsights.jmeter.ai.service.session.ConversationSession.fromHistory(
                            "session-a-meta-test", 1_000L, "openai:gpt-5.1",
                            List.of("Question in A", "Answer in A"),
                            List.of(1_000L, 2_000L),
                            List.of());
            store.save(sessionA);

            p.addUserToConversationHistory("Run in session B");
            p.setInputEnabled(false);
            p.setCancelHandle(() -> {});
            return p;
        });

        String sessionBId = callOnEdt(panel::currentSessionId);
        try {
            callOnEdt(() -> {
                panel.openRecentSession("session-a-meta-test");
                return null;
            });
            waitUntilEdt(() -> panel.isViewingOtherSession());

            // Simulate sidebar rename while previewing A
            ConversationStore store = (ConversationStore) panelField(panel, "sessionStore");
            store.rename("session-a-meta-test", "Renamed Session A");

            callOnEdt(() -> {
                // Header export should export the displayed preview session with latest metadata
                var exported = panel.buildDisplayedSession();
                assertEquals("session-a-meta-test", exported.id());
                assertEquals("Renamed Session A", exported.title());

                // Menu command while previewing shows visible notice in preview transcript
                panel.runCommand("@load");
                return null;
            });

            callOnEdt(() -> {
                panel.hideStopButton();
                panel.requestFinished(true);
                return null;
            });
            waitUntilEdt(() -> !panel.isViewingOtherSession() && "session-a-meta-test".equals(panel.currentSessionId()));

            callOnEdt(() -> {
                assertEquals("Renamed Session A", panel.buildSession().title());
                return null;
            });
        } finally {
            ConversationStore store = (ConversationStore) panelField(panel, "sessionStore");
            store.deletePermanently("session-a-meta-test");
            store.deletePermanently(sessionBId);
        }
    }

    private static <T> T callOnEdt(ThrowingSupplier<T> action) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                result.set(action.get());
            } catch (Throwable t) {
                failure.set(t);
            }
        });
        if (failure.get() instanceof Exception ex) {
            throw ex;
        }
        if (failure.get() instanceof Error err) {
            throw err;
        }
        return result.get();
    }

    private static void waitUntilEdt(ThrowingSupplier<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 5_000L;
        while (System.currentTimeMillis() < deadline) {
            if (Boolean.TRUE.equals(callOnEdt(condition))) {
                return;
            }
            Thread.sleep(20L);
        }
        assertTrue(Boolean.TRUE.equals(callOnEdt(condition)), "Condition did not become true within timeout");
    }

    private TranscriptView completeLocalCommand() throws Exception {
        AiChatPanel panel = new AiChatPanel();
        installFreeRouter(panel, org.mockito.Mockito.mock(org.qainsights.jmeter.ai.service.StarterAiService.class));
        ModelSelectorPanel selector = (ModelSelectorPanel) panelField(panel, "modelSelectorPanel");
        selector.setModels(java.util.List.of(org.qainsights.jmeter.ai.service.StarterAiService.MODEL_ID),
                org.qainsights.jmeter.ai.service.StarterAiService.MODEL_ID);
        panel.onWorkerSuccess("Local @this information");
        return (TranscriptView) panelField(panel, "transcript");
    }

    private static Object panelField(AiChatPanel panel, String name) throws Exception {
        java.lang.reflect.Field field = AiChatPanel.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(panel);
    }

    private static void installFreeRouter(AiChatPanel panel, org.qainsights.jmeter.ai.service.StarterAiService service) throws Exception {
        org.qainsights.jmeter.ai.service.AiServiceHolder holder = new org.qainsights.jmeter.ai.service.AiServiceHolder();
        holder.setStarterService(service);
        java.lang.reflect.Field field = AiChatPanel.class.getDeclaredField("aiResponseRouter");
        field.setAccessible(true);
        field.set(panel, new AiResponseRouter(holder));
        field = AiChatPanel.class.getDeclaredField("starterService");
        field.setAccessible(true);
        field.set(panel, service);
    }
}
