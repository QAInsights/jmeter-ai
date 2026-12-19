package org.qainsights.jmeter.ai.gui;

import java.util.ArrayList;
import java.util.List;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.MultiProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;
import org.apache.jmeter.threads.ThreadGroup;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.JMeterElementRequestHandler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CommandDispatcherAskReadOnlyTest {

    private static final String MESSAGE = "add a think time";
    private static final String ACT_REPLY =
            "Chat mode can't change the test plan. Switch to Agent mode to make this change.";

    @Mock
    private CommandCallback callback;

    private CommandDispatcher dispatcher;
    private MockedStatic<AiConfig> aiConfig;

    @BeforeEach
    void setUp() {
        aiConfig = mockStatic(AiConfig.class);
        aiConfig.when(AiConfig::isStreamingEnabled).thenReturn(false);
        aiConfig.when(() -> AiConfig.getProperty(JMeterAgent.ENABLED_KEY, "true")).thenReturn("true");
        when(callback.isAgentModeSelected()).thenReturn(false);
        when(callback.getSelectedModel()).thenReturn("openai:gpt-4o");
        dispatcher = new CommandDispatcher(callback);
    }

    @AfterEach
    void tearDown() {
        aiConfig.close();
    }

    @Test
    void askPlanEditShowsLocalReplyWithoutChangingFixtureOrCallingAi() {
        JMeterTreeNode root = fixtureTree();
        List<String> before = snapshot(root);
        ArgumentCaptor<Runnable> action = ArgumentCaptor.forClass(Runnable.class);

        try (MockedStatic<JMeterElementRequestHandler> handler =
                     mockStatic(JMeterElementRequestHandler.class, CALLS_REAL_METHODS)) {
            dispatcher.dispatch(MESSAGE);

            assertEquals(before, snapshot(root));
            handler.verify(() -> JMeterElementRequestHandler.mayEditPlan(MESSAGE));
            handler.verify(() -> JMeterElementRequestHandler.processElementRequest(MESSAGE), never());
        }

        verify(callback).appendAskReadOnlyNotice(eq(ACT_REPLY), action.capture());
        assertNotNull(action.getValue());
        action.getValue().run();
        verify(callback).switchToActAndResend(MESSAGE, MESSAGE);
        verify(callback).addUserToConversationHistory(MESSAGE);
        verify(callback).addToConversationHistory(ACT_REPLY);
        verify(callback).requestFinished(true);
        verify(callback, never()).getAiResponse(anyString(), anyString());
        verify(callback, never()).getAiStreamResponse(anyString(), any(), any(), any());
        verify(callback, never()).resolveAiService(anyString());
    }

    @Test
    void unsupportedModelIsNamedAndDoesNotOfferAct() {
        when(callback.getSelectedModel()).thenReturn("ollama:llama3.1");
        String reply = "Chat mode can't change the test plan, and "
                + ModelDisplay.friendlyName("ollama:llama3.1")
                + " doesn't support Agent mode. Choose a model that supports Agent mode to make changes.";

        try (MockedStatic<JMeterElementRequestHandler> handler =
                     mockStatic(JMeterElementRequestHandler.class, CALLS_REAL_METHODS)) {
            dispatcher.dispatch(MESSAGE);
            handler.verify(() -> JMeterElementRequestHandler.processElementRequest(MESSAGE), never());
        }

        verify(callback).appendAskReadOnlyNotice(reply, null);
        verify(callback).addToConversationHistory(reply);
        verify(callback, never()).getAiResponse(anyString(), anyString());
        verify(callback, never()).getAiStreamResponse(anyString(), any(), any(), any());
    }

    @Test
    void disabledAgentModeExplainsTheSettingAndDoesNotOfferAnAction() {
        aiConfig.when(() -> AiConfig.getProperty(JMeterAgent.ENABLED_KEY, "true")).thenReturn("false");
        String reply = "Chat mode can't change the test plan. Agent mode is turned off in settings, "
                + "so it can't make this change.";

        try (MockedStatic<JMeterElementRequestHandler> handler =
                     mockStatic(JMeterElementRequestHandler.class, CALLS_REAL_METHODS)) {
            dispatcher.dispatch(MESSAGE);
            handler.verify(() -> JMeterElementRequestHandler.processElementRequest(MESSAGE), never());
        }

        verify(callback).appendAskReadOnlyNotice(reply, null);
        verify(callback).addToConversationHistory(reply);
        verify(callback, never()).getAiResponse(anyString(), anyString());
        verify(callback, never()).getAiStreamResponse(anyString(), any(), any(), any());
    }

    @Test
    void ordinaryQuestionStillReachesTheSelectedProvider() {
        String question = "what does a Constant Timer do?";
        when(callback.getAiResponse(question, "openai:gpt-4o")).thenReturn("It adds a delay.");

        try (MockedStatic<JMeterElementRequestHandler> handler =
                     mockStatic(JMeterElementRequestHandler.class, CALLS_REAL_METHODS)) {
            dispatcher.dispatch(question);
            handler.verify(() -> JMeterElementRequestHandler.mayEditPlan(question));
            handler.verify(() -> JMeterElementRequestHandler.processElementRequest(question), never());
        }

        verify(callback, org.mockito.Mockito.timeout(5_000)).getAiResponse(question, "openai:gpt-4o");
        verify(callback, never()).appendAskReadOnlyNotice(anyString(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Can you create a Groovy snippet?",
            "create a summary of this plan",
            "Add a latency graph under the Transaction Controller"
    })
    void unsupportedCreationRequestsStillReachTheSelectedProvider(String question) {
        when(callback.getAiResponse(question, "openai:gpt-4o")).thenReturn("Here is an explanation.");

        try (MockedStatic<JMeterElementRequestHandler> handler =
                     mockStatic(JMeterElementRequestHandler.class, CALLS_REAL_METHODS)) {
            dispatcher.dispatch(question);
            handler.verify(() -> JMeterElementRequestHandler.mayEditPlan(question));
            handler.verify(() -> JMeterElementRequestHandler.processElementRequest(question), never());
        }

        verify(callback, org.mockito.Mockito.timeout(5_000)).getAiResponse(question, "openai:gpt-4o");
        verify(callback, never()).appendAskReadOnlyNotice(anyString(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "add an HTTP request",
            "thread group and http request",
            "Can you add a thread group?",
            "Add a thread group with 10 users",
            "add an HTTP request named Login",
            "add a constant timer under the login request"
    })
    void supportedCreationRequestsShowTheReadOnlyNotice(String message) {
        try (MockedStatic<JMeterElementRequestHandler> handler =
                     mockStatic(JMeterElementRequestHandler.class, CALLS_REAL_METHODS)) {
            dispatcher.dispatch(message);
            handler.verify(() -> JMeterElementRequestHandler.mayEditPlan(message));
            handler.verify(() -> JMeterElementRequestHandler.processElementRequest(message), never());
        }

        verify(callback).appendAskReadOnlyNotice(eq(ACT_REPLY), any());
        verify(callback, never()).getAiResponse(anyString(), anyString());
        verify(callback, never()).getAiStreamResponse(anyString(), any(), any(), any());
    }

    private static JMeterTreeNode fixtureTree() {
        JMeterTreeNode root = node(new TestPlan("Checkout"));
        ThreadGroup group = new ThreadGroup();
        group.setName("Users");
        group.setNumThreads(4);
        JMeterTreeNode groupNode = node(group);
        root.add(groupNode);
        groupNode.add(node(new HTTPSamplerProxy()));
        return root;
    }

    private static JMeterTreeNode node(TestElement element) {
        return new JMeterTreeNode(element, null);
    }

    private static List<String> snapshot(JMeterTreeNode node) {
        List<String> result = new ArrayList<>();
        TestElement element = node.getTestElement();
        result.add(element.getClass().getName() + "|" + element.getName());
        PropertyIterator properties = element.propertyIterator();
        while (properties.hasNext()) {
            snapshot(properties.next(), result);
        }
        for (int index = 0; index < node.getChildCount(); index++) {
            result.addAll(snapshot((JMeterTreeNode) node.getChildAt(index)));
        }
        return result;
    }

    private static void snapshot(JMeterProperty property, List<String> result) {
        result.add(property.getName() + "=" + property.getStringValue());
        if (property instanceof MultiProperty multiProperty) {
            PropertyIterator children = multiProperty.iterator();
            while (children.hasNext()) {
                snapshot(children.next(), result);
            }
        }
    }
}
