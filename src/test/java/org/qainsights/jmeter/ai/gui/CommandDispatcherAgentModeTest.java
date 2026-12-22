package org.qainsights.jmeter.ai.gui;

import com.openai.core.http.Headers;
import com.openai.errors.RateLimitException;
import com.openai.errors.UnauthorizedException;
import com.openai.models.ErrorObject;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.gui.action.ActionNames;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.qainsights.jmeter.ai.agent.AgentRunListeners;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunSummary;
import org.qainsights.jmeter.ai.agent.jmeter.TestRunController;
import org.qainsights.jmeter.ai.agent.loop.AgentLoop;
import org.qainsights.jmeter.ai.agent.loop.AssistantTurn;
import org.qainsights.jmeter.ai.agent.loop.ToolOutcome;
import org.qainsights.jmeter.ai.cli.CliProviderException;
import org.qainsights.jmeter.ai.service.AiService;
import org.qainsights.jmeter.ai.telemetry.TelemetryCapture;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.utils.AiConfig;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the agent-mode dispatch path ({@link CommandDispatcher} ->
 * {@link AgentCommandRunner}): the unsupported-service message, the step-limit
 * suffix, and the three error branches (CLI provider failure, rate limit, generic
 * failure with plain-chat fallback).
 *
 * <p>The agent runs on a SwingWorker thread, where a {@code MockedStatic} of
 * {@code JMeterAgent} would not be visible, so the agent is injected through the
 * package-private {@link CommandDispatcher} constructor instead.
 */
@ExtendWith(MockitoExtension.class)
class CommandDispatcherAgentModeTest {

    private static final long WORKER_TIMEOUT_MS = 5_000;
    private static final String MESSAGE = "add a thread group";

    private static MockedStatic<AiConfig> aiConfigMockedStatic;
    private final AtomicReference<JMeterAgent> resolvedAgent = new AtomicReference<>();
    private final AtomicReference<AiService> factoryInput = new AtomicReference<>();

    @Mock
    private CommandCallback cb;
    @Mock
    private AiService service;
    @Mock
    private JMeterAgent agent;

    private CommandDispatcher commandDispatcher;

    @BeforeAll
    static void setUpAll() {
        aiConfigMockedStatic = mockStatic(AiConfig.class);
    }

    @AfterAll
    static void tearDownAll() {
        if (aiConfigMockedStatic != null) {
            aiConfigMockedStatic.close();
        }
    }

    @BeforeEach
    void setUp() {
        Function<AiService, JMeterAgent> agentFactory = resolved -> {
            factoryInput.set(resolved);
            return resolvedAgent.get();
        };
        commandDispatcher = new CommandDispatcher(cb, agentFactory);
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(false);
        aiConfigMockedStatic.when(() -> AiConfig.getProperty(JMeterAgent.ENABLED_KEY, "true")).thenReturn("true");
        when(cb.isAgentModeSelected()).thenReturn(true);
        when(cb.getSelectedModel()).thenReturn("openai:gpt-4o");
        when(cb.getPriorProviderHistory()).thenReturn(List.of());
        lenient().when(cb.resolveAttachmentMarkers(anyList())).thenAnswer(inv -> inv.getArgument(0));
        when(cb.resolveAiService("openai:gpt-4o")).thenReturn(service);
    }


    private static RateLimitException openAi429(String message) {
        return RateLimitException.builder()
                .headers(Headers.builder().build())
                .error(ErrorObject.builder().message(message).code("quota").param("").type("rate_limit").build())
                .build();
    }

    private void agentResolvesTo(JMeterAgent resolved) {
        resolvedAgent.set(resolved);
    }

    private void agentRunReturns(AgentLoop.AgentResult result) {
        when(agent.run(eq(MESSAGE), eq(MESSAGE), anyList(), any(AgentRunListeners.class),
                any(java.util.function.BooleanSupplier.class))).thenReturn(result);
    }

    private void agentRunThrows(RuntimeException error) {
        when(agent.run(eq(MESSAGE), eq(MESSAGE), anyList(), any(AgentRunListeners.class),
                any(java.util.function.BooleanSupplier.class))).thenThrow(error);
    }

    private static AgentLoop.AgentResult result(boolean completed, String finalText) {
        AgentLoop.AgentResult result = mock(AgentLoop.AgentResult.class);
        when(result.isCompleted()).thenReturn(completed);
        when(result.getFinalText()).thenReturn(finalText);
        return result;
    }

    @Test
    void reportsSuccessfulEditsWhenNoBackupWasCreated() {
        agentResolvesTo(agent);
        when(agent.run(eq(MESSAGE), eq(MESSAGE), anyList(), any(AgentRunListeners.class),
                any(java.util.function.BooleanSupplier.class))).thenAnswer(invocation -> {
            var listeners = invocation.getArgument(3, AgentRunListeners.class);
            var add = new AssistantTurn.ToolCall("1", "add_element", Map.of());
            listeners.toolCallStarted().accept(add);
            listeners.toolCompleted().accept(add, new ToolOutcome("1", "add_element", "Added a thread group.", false));
            return result(true, "Done");
        });
        commandDispatcher.dispatch(MESSAGE);
        verify(cb, timeout(WORKER_TIMEOUT_MS)).appendMessageToChat(
                "The agent changed the test plan, but a backup could not be created. Undo is unavailable for this run.");
        verify(cb, never()).appendAgentUndoFooter(anyString(), any(), any());
    }

    @Test
    void cancellationReachesTheSameGuiTestControllerUsedByTheAgent() throws Exception {
        lenient().when(cb.isAgentModeSelected()).thenReturn(true);
        TestRunController controller = mock(TestRunController.class);
        var workerController = new AtomicReference<TestRunController>();
        CountDownLatch starting = new CountDownLatch(1);
        CountDownLatch interruptReceived = new CountDownLatch(1);
        when(agent.run(eq(MESSAGE), eq(MESSAGE), anyList(), any(AgentRunListeners.class),
                any(java.util.function.BooleanSupplier.class))).thenAnswer(invocation -> {
            var listeners = invocation.getArgument(3, AgentRunListeners.class);
            workerController.set(listeners.testRunController());
            starting.countDown();
            try {
                new CountDownLatch(1).await(WORKER_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException expected) {
                interruptReceived.countDown();
            }
            listeners.testRunController().dispatch(ActionNames.ACTION_START);
            return result(true, "Done");
        });
        new AgentCommandRunner(cb, new TreeActivityGlowController(), ignored -> agent, controller).run(MESSAGE);
        assertTrue(starting.await(WORKER_TIMEOUT_MS, TimeUnit.MILLISECONDS));
        assertSame(controller, workerController.get());
        var cancelHandle = ArgumentCaptor.forClass(Runnable.class);
        verify(cb).setCancelHandle(cancelHandle.capture());
        cancelHandle.getValue().run();
        assertTrue(interruptReceived.await(WORKER_TIMEOUT_MS, TimeUnit.MILLISECONDS));
        verify(controller).stopOwnedRun();
        verify(controller, timeout(WORKER_TIMEOUT_MS)).dispatch(ActionNames.ACTION_START);
    }

    private static TestRunSummary summary(boolean failed) {
        SampleResult sample = new SampleResult();
        sample.setSuccessful(!failed);
        sample.setResponseCode(failed ? "500" : "200");
        return TestRunSummary.of(List.of(sample), false, 0);
    }

    private String awaitWorkerSuccess() {
        ArgumentCaptor<String> response = ArgumentCaptor.forClass(String.class);
        verify(cb, timeout(WORKER_TIMEOUT_MS)).onWorkerSuccess(response.capture());
        verify(cb, timeout(WORKER_TIMEOUT_MS)).addToConversationHistory(response.getValue());
        assertSame(service, factoryInput.get(), "agent must be wired for the resolved AiService");
        return response.getValue();
    }

    // ==================== Dispatch wiring ====================

    @Test
    void agentModeSkipsPlainChatAndDisablesInput() {
        agentResolvesTo(agent);
        agentRunReturns(result(true, "Added."));

        commandDispatcher.dispatch(MESSAGE);
        awaitWorkerSuccess();

        verify(cb).setLastCommandType("NONE");
        verify(cb).setInputEnabled(false);
        verify(cb).removeLoadingIndicator();
        verify(cb, never()).getAiStreamResponse(any(), any(), any(), any());
        verify(cb, never()).getAiResponse(anyString(), anyString());
    }

    @Test
    void completedRunReturnsFinalTextVerbatim() {
        agentResolvesTo(agent);
        agentRunReturns(result(true, "Thread group added."));

        commandDispatcher.dispatch(MESSAGE);

        assertEquals("Thread group added.", awaitWorkerSuccess());
    }

    @Test
    void completedRunWithEmptyTextReportsDone() {
        agentResolvesTo(agent);
        agentRunReturns(result(true, ""));

        commandDispatcher.dispatch(MESSAGE);

        assertEquals("Done.", awaitWorkerSuccess());
    }

    @Test
    void laterPassingSummaryClearsTheMakeItPassOffer() {
        agentResolvesTo(agent);
        when(agent.run(eq(MESSAGE), eq(MESSAGE), anyList(), any(AgentRunListeners.class),
                any(java.util.function.BooleanSupplier.class)))
                .thenAnswer(invocation -> {
                    AgentRunListeners listeners = invocation.getArgument(3);
                    listeners.testResults().accept(summary(true));
                    listeners.testResults().accept(summary(false));
                    return result(true, "Recovered.");
                });

        commandDispatcher.dispatch(MESSAGE);
        awaitWorkerSuccess();

        verify(cb, never()).offerMakeItPass();
    }

    // ==================== Unsupported service ====================

    @Test
    void nullAgentSurfacesUnsupportedModelMessageWithoutFallback() {
        agentResolvesTo(null);

        commandDispatcher.dispatch(MESSAGE);
        String response = awaitWorkerSuccess();

        assertTrue(response.startsWith("Agent mode currently supports"), response);
        assertTrue(response.contains("Select one of those and retry."), response);
        verify(cb, never()).getAiResponse(anyString(), anyString());
    }

    // ==================== Step limit ====================

    @Test
    void incompleteRunAppendsStepLimitSuffixToPartialText() {
        agentResolvesTo(agent);
        agentRunReturns(result(false, "Partial progress"));

        commandDispatcher.dispatch(MESSAGE);

        assertEquals("Partial progress\n\n[Agent stopped after reaching the step limit.]", awaitWorkerSuccess());
    }

    @Test
    void incompleteRunWithNoTextReportsOnlyStepLimit() {
        agentResolvesTo(agent);
        agentRunReturns(result(false, ""));

        commandDispatcher.dispatch(MESSAGE);

        assertEquals("[Agent stopped after reaching the step limit.]", awaitWorkerSuccess());
    }

    // ==================== CLI provider failure ====================

    @Test
    void cliProviderExceptionSurfacesProviderMessageWithoutFallback() {
        agentResolvesTo(agent);
        agentRunThrows(new CliProviderException("codex CLI is not signed in"));

        commandDispatcher.dispatch(MESSAGE);

        verify(cb, timeout(WORKER_TIMEOUT_MS)).onWorkerError(eq("Error running the agent"), any(),
                eq("Error: codex CLI is not signed in"), eq("openai:gpt-4o"));
        verify(cb, never()).getAiResponse(anyString(), anyString());
        verify(cb, never()).appendToolActivity(anyString());
        verify(cb, never()).onWorkerSuccess(anyString());
    }

    // ==================== Rate limit ====================

    @Test
    void rateLimitedFailureSurfacesAgentAdviceWithoutFallback() {
        agentResolvesTo(agent);
        agentRunThrows(new RuntimeException("agent failed", openAi429("Token quota exceeded")));

        commandDispatcher.dispatch(MESSAGE);
        ArgumentCaptor<String> guidance = ArgumentCaptor.forClass(String.class);
        verify(cb, timeout(WORKER_TIMEOUT_MS)).onWorkerError(eq("Error running the agent"), any(),
                guidance.capture(), eq("openai:gpt-4o"));
        String response = guidance.getValue();

        assertTrue(response.startsWith("Error: Rate limit or token quota exceeded (HTTP 429): Token quota exceeded."),
                response);
        assertTrue(response.contains("jmeter.ai.agent.max.tokens"), response);
        verify(cb, never()).getAiResponse(anyString(), anyString());
        verify(cb, never()).appendToolActivity(anyString());
    }

    // ==================== Generic failure -> plain chat fallback ====================

    @Test
    void unauthorizedAgentRequestUsesSharedRecoveryEvenWithStreamingEnabled() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        agentResolvesTo(agent);
        UnauthorizedException failure = UnauthorizedException.builder().headers(Headers.builder().build())
                .error(ErrorObject.builder().message("Invalid key").code("").param("").type("").build())
                .build();
        agentRunThrows(failure);

        commandDispatcher.dispatch(MESSAGE);

        verify(cb, timeout(WORKER_TIMEOUT_MS)).onWorkerError(eq("Error running the agent"),
                argThat(error -> error.getCause() == failure),
                startsWith("Error: Authentication failed (HTTP 401)"), eq("openai:gpt-4o"));
        verify(cb, never()).getAiResponse(anyString(), anyString());
        verify(cb, never()).appendStreamToken(anyString());
        verify(cb, never()).onStreamComplete(anyString());
        verify(cb, never()).onWorkerSuccess(anyString());
    }

    @Test
    void genericFailureFallsBackToPlainChatAnswer() {
        agentResolvesTo(agent);
        agentRunThrows(new IllegalStateException("tool registry broken"));
        when(cb.getAiResponse(MESSAGE, "openai:gpt-4o")).thenReturn("Plain answer");

        try (var telemetry = new TelemetryCapture()) {
            commandDispatcher.dispatch(MESSAGE);

            assertEquals("Plain answer", awaitWorkerSuccess());
            assertEquals(1, telemetry.count(TelemetryFeature.OUTCOME_FALLBACK));
            assertEquals(0, telemetry.count(TelemetryFeature.OUTCOME_ERROR));
        }
        verify(cb, timeout(WORKER_TIMEOUT_MS)).appendToolActivity(
                "[Agent error: tool registry broken - falling back to a plain answer.]");
        verify(cb, never()).onWorkerError(anyString(), any(), anyString(), anyString());
    }

    @Test
    void fallbackFailureIsReportedAsWorkerError() {
        agentResolvesTo(agent);
        agentRunThrows(new IllegalStateException("tool registry broken"));
        when(cb.getAiResponse(MESSAGE, "openai:gpt-4o")).thenThrow(new IllegalStateException("chat also failed"));

        try (var telemetry = new TelemetryCapture()) {
            commandDispatcher.dispatch(MESSAGE);

            verify(cb, timeout(WORKER_TIMEOUT_MS)).onWorkerError(eq("Error running the agent"), any(),
                    eq("Error: Sorry, I encountered an error while running the agent. Provider said: chat also failed.\n\n"
                            + "Full details are in jmeter.log."), eq("openai:gpt-4o"));
            assertEquals(0, telemetry.count(TelemetryFeature.OUTCOME_FALLBACK));
            assertEquals(1, telemetry.count(TelemetryFeature.OUTCOME_ERROR));
        }
        verify(cb, never()).onWorkerSuccess(anyString());
    }

    @Test
    void errorReturnedByPlainChatIsNotCountedAsFallback() {
        agentResolvesTo(agent);
        agentRunThrows(new IllegalStateException("tool request failed"));
        when(cb.getAiResponse(MESSAGE, "openai:gpt-4o")).thenReturn("Error: chat also failed");

        try (var telemetry = new TelemetryCapture()) {
            commandDispatcher.dispatch(MESSAGE);

            assertEquals("Error: chat also failed", awaitWorkerSuccess());
            assertEquals(0, telemetry.count(TelemetryFeature.OUTCOME_FALLBACK));
            assertEquals(1, telemetry.count(TelemetryFeature.OUTCOME_ERROR));
        }
    }

    @Test
    void cancellationWhilePlainChatIsRunningDoesNotRecordFallbackOrError() throws Exception {
        agentResolvesTo(agent);
        agentRunThrows(new IllegalStateException("tool request failed"));
        CountDownLatch fallbackStarted = new CountDownLatch(1);
        when(cb.getAiResponse(MESSAGE, "openai:gpt-4o")).thenAnswer(invocation -> {
            fallbackStarted.countDown();
            try {
                new CountDownLatch(1).await(WORKER_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return "Plain answer";
        });
        try (var telemetry = new TelemetryCapture()) {
            commandDispatcher.dispatch(MESSAGE);
            assertTrue(fallbackStarted.await(WORKER_TIMEOUT_MS, TimeUnit.MILLISECONDS));
            var cancelHandle = ArgumentCaptor.forClass(Runnable.class);
            verify(cb).setCancelHandle(cancelHandle.capture());
            cancelHandle.getValue().run();

            verify(cb, timeout(WORKER_TIMEOUT_MS)).requestFinished(false);
            assertEquals(0, telemetry.count(TelemetryFeature.OUTCOME_FALLBACK));
            assertEquals(0, telemetry.count(TelemetryFeature.OUTCOME_ERROR));
        }
    }

    // ==================== Streaming final text ====================

    @Test
    void streamingIncompleteAgentRunReportsFailureAfterReplay() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        agentResolvesTo(agent);
        agentRunReturns(result(false, "Partial progress"));

        commandDispatcher.dispatch(MESSAGE);

        verify(cb, timeout(WORKER_TIMEOUT_MS)).onStreamIncomplete(
                "Partial progress\n\n[Agent stopped after reaching the step limit.]");
        verify(cb, never()).onStreamComplete(anyString());
    }

    @Test
    void streamingEnabledReplaysSuccessfulAnswerAsTokensThenCompletes() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        agentResolvesTo(agent);
        agentRunReturns(result(true, "The command finished"));

        commandDispatcher.dispatch(MESSAGE);

        verify(cb, timeout(WORKER_TIMEOUT_MS)).onStreamComplete("The command finished");
        verify(cb, timeout(WORKER_TIMEOUT_MS)).appendStreamToken("The ");
        verify(cb, timeout(WORKER_TIMEOUT_MS)).appendStreamToken("finished");
        verify(cb, never()).onWorkerSuccess(anyString());
        verify(cb, never()).getAiResponse(anyString(), anyString());
    }
}
