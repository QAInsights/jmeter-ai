package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.stubbing.Answer;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.utils.AiConfig;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for the streaming dispatch path in CommandDispatcher.
 * Tests cover the streaming code path when AiConfig.isStreamingEnabled() returns true,
 * including cancellation, stop button show/hide, and token aggregation.
 */
@ExtendWith(MockitoExtension.class)
class CommandDispatcherStreamingTest {

    private static MockedStatic<AiConfig> aiConfigMockedStatic;
    @Mock
    private CommandCallback cb;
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
        commandDispatcher = new CommandDispatcher(cb);
    }

    // ==================== Streaming Dispatch Path ====================

    @Test
    void onlyPlainProviderChatOffersRetry() {
        commandDispatcher.dispatch("@code");
        verify(cb).onUserSubmission("@code");
        verify(cb, never()).onRetryableChat(any(), any());

        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        setupSuccessfulStreaming();
        commandDispatcher.dispatch("Display prompt", "Expanded prompt");
        verify(cb).onRetryableChat("Display prompt", "Expanded prompt");
        commandDispatcher.submitChat("Display prompt", "Expanded prompt");
        verify(cb, times(2)).getAiStreamResponse(eq("Expanded prompt"), any(), any(), any());
    }

    @Test
    void testDispatch_whenStreamingEnabled_callsShowStopButton() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        setupSuccessfulStreaming();

        commandDispatcher.dispatch("Hello");

        verify(cb).showStopButton();
    }

    @Test
    void testDispatch_whenStreamingEnabled_doesNotHideStopButtonBeforeResponse() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        setupSuccessfulStreaming();

        commandDispatcher.dispatch("Hello");

        // hideStopButton should NOT be called before the stream completes
        verify(cb, never()).hideStopButton();
    }

    @Test
    void testDispatch_whenStreamingEnabled_callsAppendUserMessage() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        String message = "Hello";
        setupSuccessfulStreaming();

        commandDispatcher.dispatch(message);

        verify(cb).appendUserMessage("You: " + message);
    }

    @Test
    void richComposerDispatchSeparatesTranscriptTextFromModelContext() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        setupSuccessfulStreaming();

        commandDispatcher.dispatch(
                "Check @Login API",
                "Check @[Login API | HTTP Request | Test Plan]");

        verify(cb).appendUserMessage("You: Check @Login API");
        verify(cb).addUserToConversationHistory("Check @[Login API | HTTP Request | Test Plan]");
        verify(cb).getAiStreamResponse(eq("Check @[Login API | HTTP Request | Test Plan]"), any(), any(), any());
    }

    @Test
    void testDispatch_whenStreamingEnabled_callsAddToConversationHistory() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        String message = "Hello";
        setupSuccessfulStreaming();

        commandDispatcher.dispatch(message);

        verify(cb).addUserToConversationHistory(message);
    }

    @Test
    void testDispatch_whenStreamingEnabled_doesNotClearComposer() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        setupSuccessfulStreaming();

        commandDispatcher.dispatch("Hello");

        verify(cb, never()).clearMessageField();
    }

    @Test
    void testDispatch_whenStreamingEnabled_callsAppendLoadingIndicator() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        setupSuccessfulStreaming();

        commandDispatcher.dispatch("Hello");

        verify(cb).appendLoadingIndicator();
    }

    @Test
    void chatModeUsesPlainStreamingEvenWhenAgentFeatureIsEnabled() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        aiConfigMockedStatic.when(() -> AiConfig.getProperty(
                JMeterAgent.ENABLED_KEY, "true")).thenReturn("true");
        when(cb.isAgentModeSelected()).thenReturn(false);
        when(cb.getSelectedModel()).thenReturn("openai:gpt-4o");
        setupSuccessfulStreaming();

        commandDispatcher.dispatch("Hello");

        verify(cb).getAiStreamResponse(eq("Hello"), any(), any(), any());
        verify(cb, never()).resolveAiService(anyString());
    }

    // ==================== Streaming Token Handling ====================

    @Test
    @SuppressWarnings("unchecked")
    void testDispatch_whenStreamingEnabled_aggregatesTokensAndCompletes() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        String message = "Hello";

        doAnswer(new Answer<Runnable>() {
            @Override
            public Runnable answer(org.mockito.invocation.InvocationOnMock invocation) throws Throwable {
                Consumer<String> tokenConsumer = (Consumer<String>) invocation.getArgument(1);
                Runnable onComplete = (Runnable) invocation.getArgument(2);

                // Simulate streaming tokens
                tokenConsumer.accept("This");
                tokenConsumer.accept(" is");
                tokenConsumer.accept(" a");
                tokenConsumer.accept(" test.");

                // Simulate completion
                onComplete.run();

                return () -> {
                };
            }
        }).when(cb).getAiStreamResponse(
                eq(message),
                any(Consumer.class),
                any(Runnable.class),
                any(Consumer.class)
        );

        commandDispatcher.dispatch(message);

        verify(cb).appendStreamToken("This");
        verify(cb).appendStreamToken(" is");
        verify(cb).appendStreamToken(" a");
        verify(cb).appendStreamToken(" test.");

        // After completion, response should be added to conversation history
        verify(cb).addToConversationHistory("This is a test.", true);
        verify(cb).onStreamComplete("This is a test.");
    }

    // ==================== Streaming Error Handling ====================

    @Test
    @SuppressWarnings("unchecked")
    void testDispatch_whenStreamingEnabled_andErrorOccurs_callsOnStreamError() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        String message = "Hello";
        Exception testError = new RuntimeException("API Error");

        doAnswer(new Answer<Runnable>() {
            @Override
            public Runnable answer(org.mockito.invocation.InvocationOnMock invocation) throws Throwable {
                Consumer<Exception> onError = (Consumer<Exception>) invocation.getArgument(3);
                // Simulate error
                onError.accept(testError);
                return () -> {
                };
            }
        }).when(cb).getAiStreamResponse(
                eq(message),
                any(Consumer.class),
                any(Runnable.class),
                any(Consumer.class)
        );

        commandDispatcher.dispatch(message);

        verify(cb).onStreamError(
                eq("Error getting AI stream response"),
                eq(testError),
                eq("Error: Sorry, I encountered an error while processing your request. Provider said: API Error.\n\n"
                        + "Full details are in jmeter.log."),
                isNull()
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void testDispatch_whenStreamingEnabled_errorCallbackDoesNotAddToHistory() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        String message = "Hello";
        Exception testError = new RuntimeException("API Error");

        doAnswer(new Answer<Runnable>() {
            @Override
            public Runnable answer(org.mockito.invocation.InvocationOnMock invocation) throws Throwable {
                Consumer<Exception> onError = (Consumer<Exception>) invocation.getArgument(3);
                onError.accept(testError);
                return () -> {
                };
            }
        }).when(cb).getAiStreamResponse(
                eq(message),
                any(Consumer.class),
                any(Runnable.class),
                any(Consumer.class)
        );

        commandDispatcher.dispatch(message);

        // Only the user message should be in history (added by dispatch before streaming)
        // The AI response should NOT be added since onError doesn't call addToConversationHistory
        verify(cb).addUserToConversationHistory(message);
        verify(cb, never()).addToConversationHistory(anyString());
    }

    // ==================== Streaming vs Non-Streaming ====================

    @Test
    void testDispatch_whenStreamingDisabled_doesNotShowStopButton() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(false);

        commandDispatcher.dispatch("Hello");

        verify(cb, never()).showStopButton();
        verify(cb, never()).appendStreamToken(anyString());
    }

    @Test
    void testDispatch_whenStreamingDisabled_usesNonStreamingMethod() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(false);

        commandDispatcher.dispatch("Hello");

        // Streaming method should NOT be called
        verify(cb, never()).getAiStreamResponse(anyString(), any(Consumer.class), any(Runnable.class), any(Consumer.class));
        verify(cb, never()).showStopButton();
    }

    @Test
    void testDispatch_whenStreamingEnabled_doesNotCallGetAiResponse() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        setupSuccessfulStreaming();

        commandDispatcher.dispatch("Hello");

        verify(cb, never()).getAiResponse(anyString(), nullable(String.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testDispatch_whenStreamingEnabled_callsGetAiStreamResponse() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        String message = "Hello";
        setupSuccessfulStreaming();

        commandDispatcher.dispatch(message);

        verify(cb).getAiStreamResponse(
                eq(message),
                any(Consumer.class),
                any(Runnable.class),
                any(Consumer.class)
        );
    }

    // ==================== Cancellation via Returned Runnable ====================

    /**
     * The Stop button is owned by the callback (AiChatPanel wires it to the handle
     * it stores in getAiStreamResponse), so the dispatcher's contract is: arm the
     * Stop button before starting the stream, and never cancel the stream itself.
     */
    @Test
    void testDispatch_whenStreamingEnabled_armsStopButtonBeforeStartingTheStreamAndDoesNotCancelIt() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        AtomicBoolean cancelled = new AtomicBoolean(false);
        AtomicBoolean stopArmedBeforeStream = new AtomicBoolean(false);
        AtomicBoolean stopArmed = new AtomicBoolean(false);
        doAnswer(inv -> {
            stopArmed.set(true);
            return null;
        }).when(cb).showStopButton();
        when(cb.getAiStreamResponse(anyString(), any(), any(), any())).thenAnswer(inv -> {
            stopArmedBeforeStream.set(stopArmed.get());
            return (Runnable) () -> cancelled.set(true);
        });

        commandDispatcher.dispatch("Hello");

        InOrder inOrder = inOrder(cb);
        inOrder.verify(cb).showStopButton();
        inOrder.verify(cb).getAiStreamResponse(eq("Hello"), any(), any(), any());
        assertTrue(stopArmedBeforeStream.get(), "Stop must be armed before the stream starts");
        assertFalse(cancelled.get(), "dispatch must not cancel the stream it just started");
        verify(cb, never()).hideStopButton();
    }

    @Test
    void testDispatch_whenStreamingEnabled_stopButtonStaysArmedUntilTheStreamCompletes() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        AtomicReference<Runnable> onComplete = new AtomicReference<>();
        when(cb.getAiStreamResponse(anyString(), any(), any(), any())).thenAnswer(inv -> {
            onComplete.set(inv.getArgument(2));
            return (Runnable) () -> { };
        });

        commandDispatcher.dispatch("Hello");
        verify(cb, never()).onStreamComplete(anyString());

        onComplete.get().run();

        verify(cb).onStreamComplete("");
        // hiding Stop is the callback's job inside onStreamComplete, not the dispatcher's
        verify(cb, never()).hideStopButton();
    }

    // ==================== Empty Message ====================

    @Test
    void testDispatch_withEmptyMessage_doesNotInvokeStreaming() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);

        commandDispatcher.dispatch("");

        verify(cb, never()).showStopButton();
        verify(cb, never()).getAiStreamResponse(any(), any(), any(), any());
        verify(cb, never()).appendUserMessage(anyString());
    }

    @Test
    void testDispatch_withBlankMessage_showsStopButton() {
        // Empty trimmed message still passes the dispatch check,
        // but the message field may contain blank text before trim
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        setupSuccessfulStreaming();

        commandDispatcher.dispatch("   ");

        verify(cb).showStopButton();
    }

    // ==================== Test Plan Command ====================

    @Test
    @SuppressWarnings("unchecked")
    void testDispatch_withTestPlanCommand_injectsAndRestoresHistory() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        
        java.util.List<String> mockHistory = new java.util.ArrayList<>();
        mockHistory.add("@testplan what URL is under test?");
        when(cb.getConversationHistory()).thenReturn(mockHistory);
        
        try (MockedStatic<org.qainsights.jmeter.ai.claudecode.TestPlanSerializer> serializerMock = 
                mockStatic(org.qainsights.jmeter.ai.claudecode.TestPlanSerializer.class)) {
            
            serializerMock.when(org.qainsights.jmeter.ai.claudecode.TestPlanSerializer::serializeTestPlan)
                    .thenReturn("Mock Test Plan Content");
            
            doAnswer(invocation -> {
                assertTrue(mockHistory.get(0).contains("Mock Test Plan Content"));
                assertTrue(mockHistory.get(0).contains("what URL is under test?"));
                
                Runnable onComplete = (Runnable) invocation.getArgument(2);
                onComplete.run();
                return (Runnable) () -> {};
            }).when(cb).getAiStreamResponse(
                eq("what URL is under test?"),
                any(Consumer.class),
                any(Runnable.class),
                any(Consumer.class)
            );
            
            commandDispatcher.dispatch("@testplan what URL is under test?");
            
            org.junit.jupiter.api.Assertions.assertEquals("@testplan what URL is under test?", mockHistory.get(0));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void testDispatch_withTestPlanCommand_emptyPrompt_usesDefaultMessage() {
        aiConfigMockedStatic.when(AiConfig::isStreamingEnabled).thenReturn(true);
        
        java.util.List<String> mockHistory = new java.util.ArrayList<>();
        mockHistory.add("@testplan");
        when(cb.getConversationHistory()).thenReturn(mockHistory);
        
        try (MockedStatic<org.qainsights.jmeter.ai.claudecode.TestPlanSerializer> serializerMock = 
                mockStatic(org.qainsights.jmeter.ai.claudecode.TestPlanSerializer.class)) {
            
            serializerMock.when(org.qainsights.jmeter.ai.claudecode.TestPlanSerializer::serializeTestPlan)
                    .thenReturn("Mock Test Plan Content");
            
            doAnswer(invocation -> {
                assertTrue(mockHistory.get(0).contains("Mock Test Plan Content"));
                assertTrue(mockHistory.get(0).contains("Please summarize this test plan and give me key recommendations."));
                
                Runnable onComplete = (Runnable) invocation.getArgument(2);
                onComplete.run();
                return (Runnable) () -> {};
            }).when(cb).getAiStreamResponse(
                eq("Please summarize this test plan and give me key recommendations."),
                any(Consumer.class),
                any(Runnable.class),
                any(Consumer.class)
            );
            
            commandDispatcher.dispatch("@testplan");
            
            org.junit.jupiter.api.Assertions.assertEquals("@testplan", mockHistory.get(0));
        }
    }

    // ==================== Helper ====================

    @SuppressWarnings("unchecked")
    private void setupSuccessfulStreaming() {
        doAnswer(new Answer<Runnable>() {
            @Override
            public Runnable answer(org.mockito.invocation.InvocationOnMock invocation) throws Throwable {
                Runnable onComplete = (Runnable) invocation.getArgument(2);
                onComplete.run();
                return () -> {
                };
            }
        }).when(cb).getAiStreamResponse(
                anyString(),
                any(Consumer.class),
                any(Runnable.class),
                any(Consumer.class)
        );
    }
}