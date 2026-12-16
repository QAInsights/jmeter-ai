package org.qainsights.jmeter.ai.agent.starter;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.agent.loop.AssistantTurn;
import org.qainsights.jmeter.ai.agent.loop.ChatModel;
import org.qainsights.jmeter.ai.agent.loop.ToolOutcome;
import org.qainsights.jmeter.ai.agent.tool.ParamType;
import org.qainsights.jmeter.ai.agent.tool.ToolParameter;
import org.qainsights.jmeter.ai.agent.tool.ToolSpec;
import org.qainsights.jmeter.ai.service.StarterAiService;

import static org.junit.jupiter.api.Assertions.*;

class StarterAgentChatModelTest {

    @Test
    void parsesCliToolCallsAcrossTurnsAndTracksTokenUsage() {
        List<List<StarterAiService.ChatMessage>> capturedRequests = new ArrayList<>();
        AtomicInteger call = new AtomicInteger();
        ToolSpec spec = ToolSpec.builder("get_tree_state")
                .description("Read tree")
                .addParameter(ToolParameter.builder("depth", ParamType.INTEGER).build())
                .build();

        StarterAgentChatModel model = new StarterAgentChatModel(
                (messages, maxTokens) -> {
                    capturedRequests.add(messages);
                    assertEquals(StarterAgentChatModel.MAX_OUTPUT_TOKENS, maxTokens);
                    if (call.getAndIncrement() == 0) {
                        return new StarterAiService.CompletionResult(
                                "{\"tool_calls\":[{\"name\":\"get_tree_state\",\"arguments\":{\"depth\":2}}]}",
                                120, 40);
                    }
                    return new StarterAiService.CompletionResult(
                            "{\"final\":\"Built and ran the test plan.\"}",
                            180, 25);
                },
                List.of(spec),
                "Base system prompt");

        AssistantTurn first = model.start("Build a plan");
        assertEquals(1, first.getToolCalls().size());
        assertEquals("get_tree_state", first.getToolCalls().get(0).getName());

        AssistantTurn second = model.next(List.of(
                new ToolOutcome("starter_call_0_0", "get_tree_state", "Test Plan", false)));
        assertTrue(second.getToolCalls().isEmpty());
        assertEquals("Built and ran the test plan.", second.getText());

        assertEquals(2, capturedRequests.size());
        assertEquals("system", capturedRequests.get(0).get(0).role());
        assertTrue(capturedRequests.get(0).get(0).content().contains("get_tree_state"));
        assertEquals("user", capturedRequests.get(0).get(1).role());
        assertEquals("Build a plan", capturedRequests.get(0).get(1).content());
        assertEquals(300L, model.usageTracker().promptTokens());
        assertEquals(65L, model.usageTracker().completionTokens());
    }

    @Test
    void truncatesLargeToolResultsAndTrimsMiddleExchangesUnderLimit() {
        List<List<StarterAiService.ChatMessage>> capturedRequests = new ArrayList<>();
        StarterAgentChatModel model = new StarterAgentChatModel(
                (messages, maxTokens) -> {
                    capturedRequests.add(messages);
                    return new StarterAiService.CompletionResult(
                            "{\"tool_calls\":[{\"name\":\"get_tree_state\",\"arguments\":{}}]}",
                            10, 10);
                },
                List.of(),
                "System");

        model.start("Initial prompt");
        String hugeOutput = "x".repeat(25_000);
        int turns = 12;
        for (int i = 0; i < turns; i++) {
            model.next(List.of(new ToolOutcome("c" + i, "get_tree_state", hugeOutput, false)));
        }

        List<StarterAiService.ChatMessage> lastPayload = capturedRequests.get(capturedRequests.size() - 1);
        assertEquals("system", lastPayload.get(0).role());
        assertEquals("Initial prompt", lastPayload.get(1).content());
        int fullMessageCount = 1 + 1 + 2 * turns;
        assertTrue(lastPayload.size() < fullMessageCount,
                "Expected middle exchanges to be dropped from " + fullMessageCount + " but size was "
                        + lastPayload.size());
        int totalBytes = lastPayload.stream()
                .mapToInt(m -> m.content().getBytes(StandardCharsets.UTF_8).length)
                .sum();
        assertTrue(totalBytes <= StarterAgentChatModel.MAX_REQUEST_BYTES,
                "Expected trimmed payload <= " + StarterAgentChatModel.MAX_REQUEST_BYTES + " bytes but was " + totalBytes);
        String truncated = StarterAgentChatModel.truncateToolContent(hugeOutput);
        assertTrue(truncated.length() <= StarterAgentChatModel.MAX_TOOL_OUTCOME_CHARS);
        assertTrue(truncated.endsWith("... [truncated]"));
    }

    @Test
    void capsCombinedToolResultsWithinSingleNextTurn() {
        List<List<StarterAiService.ChatMessage>> capturedRequests = new ArrayList<>();
        StarterAgentChatModel model = new StarterAgentChatModel(
                (messages, maxTokens) -> {
                    capturedRequests.add(messages);
                    return new StarterAiService.CompletionResult("{\"final\":\"ok\"}", 10, 5);
                },
                List.of(),
                "System");

        model.start("Build");
        List<ToolOutcome> many = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            many.add(new ToolOutcome("id_" + i, "get_element_schema", "z".repeat(6_000), false));
        }
        model.next(many);

        List<StarterAiService.ChatMessage> lastPayload = capturedRequests.get(capturedRequests.size() - 1);
        StarterAiService.ChatMessage toolTurn = lastPayload.get(lastPayload.size() - 1);
        assertTrue(toolTurn.content().contains("more tool result(s) omitted"));
        int totalBytes = lastPayload.stream()
                .mapToInt(m -> m.content().getBytes(StandardCharsets.UTF_8).length)
                .sum();
        assertTrue(totalBytes <= StarterAgentChatModel.MAX_REQUEST_BYTES);
    }

    @Test
    void checksServiceEagerlyAndForwardsPriorTurnsViaStarterFactory() {
        assertThrows(NullPointerException.class,
                () -> new StarterAgentChatModel((StarterAiService) null, List.of(), "System"));
        assertThrows(NullPointerException.class, () -> JMeterAgent.starterFactory(null));

        StarterAiService mockService = Mockito.mock(StarterAiService.class);
        List<List<StarterAiService.ChatMessage>> seen = new ArrayList<>();
        Mockito.when(mockService.completeMessagesWithUsage(
                        Mockito.anyList(),
                        Mockito.anyInt(),
                        Mockito.eq(StarterAiService.PURPOSE_GUIDED_FIRST_RUN)))
                .thenAnswer(inv -> {
                    seen.add(inv.getArgument(0));
                    return new StarterAiService.CompletionResult("{\"final\":\"done\"}", 5, 5);
                });

        ChatModel created = JMeterAgent.starterFactory(mockService)
                .create(List.of(), "Sys", List.of("Hi there", "Hello! How can I help?"));
        created.start("Now build");

        assertEquals(1, seen.size());
        assertEquals(4, seen.get(0).size());
        assertEquals("system", seen.get(0).get(0).role());
        assertEquals("user", seen.get(0).get(1).role());
        assertEquals("Hi there", seen.get(0).get(1).content());
        assertEquals("assistant", seen.get(0).get(2).role());
        assertEquals("Hello! How can I help?", seen.get(0).get(2).content());
        assertEquals("user", seen.get(0).get(3).role());
        assertEquals("Now build", seen.get(0).get(3).content());
    }
}
