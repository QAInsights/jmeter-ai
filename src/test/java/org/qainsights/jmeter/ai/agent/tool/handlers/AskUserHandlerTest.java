package org.qainsights.jmeter.ai.agent.tool.handlers;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.agent.loop.AgentLoop;
import org.qainsights.jmeter.ai.agent.loop.AssistantTurn;
import org.qainsights.jmeter.ai.agent.loop.ChatModel;
import org.qainsights.jmeter.ai.agent.loop.ToolOutcome;
import org.qainsights.jmeter.ai.agent.tool.JsonSchemaMapper;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolExecutor;
import org.qainsights.jmeter.ai.agent.tool.ToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.UserQuestionGate.Answer;
import org.qainsights.jmeter.ai.agent.tool.UserQuestionGate.Question;

import static org.junit.jupiter.api.Assertions.*;

/** Unit tests for {@link AskUserHandler} with a fake question gate. */
class AskUserHandlerTest {

    private final List<List<Question>> asked = new ArrayList<>();

    private Tool tool(List<Answer> answers) {
        return new AskUserHandler(questions -> {
            asked.add(questions);
            return answers;
        }).tool();
    }

    private static Map<String, Object> args(Object... questions) {
        return Map.of("questions", List.of(questions));
    }

    @Test
    void spec_describesQuestionItemsToProviders() {
        Map<String, Object> schema = JsonSchemaMapper.properties(tool(List.of()).getSpec());
        Map<?, ?> items = (Map<?, ?>) ((Map<?, ?>) schema.get("questions")).get("items");
        assertEquals("object", items.get("type"));
        assertTrue(((Map<?, ?>) items.get("properties")).containsKey("options"));
        assertEquals(List.of("question"), items.get("required"));
        assertEquals(List.of("questions"), JsonSchemaMapper.required(tool(List.of()).getSpec()));
    }

    @Test
    void execute_returnsSelectedOptionsAndText() {
        ToolResult result = tool(List.of(Answer.of(List.of("GET", "POST"), ""), Answer.of(List.of(), " 50 users ")))
                .execute(args(
                        Map.of("question", "Which methods?", "options", List.of("GET", "POST", "PUT"),
                                "allow_multiple", true, "allow_free_text", false),
                        Map.of("question", "How many users?")));

        assertTrue(result.isSuccess());
        assertEquals("{\"answers\":[{\"question\":\"Which methods?\",\"selected\":[\"GET\",\"POST\"]},"
                + "{\"question\":\"How many users?\",\"text\":\"50 users\"}]}", result.getData());
        Question first = asked.get(0).get(0);
        assertEquals(List.of("GET", "POST", "PUT"), first.options());
        assertTrue(first.allowMultiple());
        assertFalse(first.allowFreeText());
        Question second = asked.get(0).get(1);
        assertTrue(second.options().isEmpty());
        assertTrue(second.allowFreeText());
    }

    @Test
    void execute_skippedQuestionTellsTheModelToAssume() {
        ToolResult result = tool(List.of(Answer.skip())).execute(args(Map.of("question", "Target URL?")));

        assertTrue(result.isSuccess());
        assertTrue(result.getData().contains("\"skipped\":true"));
        assertTrue(result.getData().contains(AskUserHandler.SKIP_NOTE));
    }

    @Test
    void execute_freeTextIsForcedWhenThereAreNoOptions() {
        tool(List.of(Answer.skip())).execute(args(Map.of("question", "Target URL?", "allow_free_text", false,
                "allow_multiple", true)));

        assertTrue(asked.get(0).get(0).allowFreeText());
        assertFalse(asked.get(0).get(0).allowMultiple());
    }

    @Test
    void execute_cancelledGateIsAnError() {
        ToolResult result = tool(null).execute(args(Map.of("question", "Target URL?")));

        assertFalse(result.isSuccess());
        assertEquals(AskUserHandler.ERR_CANCELLED, result.getErrorCode());
    }

    @Test
    void execute_rejectsInvalidQuestionsWithoutAsking() {
        Tool tool = tool(List.of());
        assertEquals(AskUserHandler.ERR_INVALID_QUESTIONS,
                tool.execute(Map.of("questions", List.of())).getErrorCode());
        assertEquals(AskUserHandler.ERR_INVALID_QUESTIONS,
                tool.execute(args(Map.of("question", " "))).getErrorCode());
        assertEquals(AskUserHandler.ERR_INVALID_QUESTIONS,
                tool.execute(args("a", "b", "c", "d", "e")).getErrorCode());
        assertEquals(AskUserHandler.ERR_INVALID_QUESTIONS, tool.execute(args(
                Map.of("question", "Pick", "options", List.of("1", "2", "3", "4", "5", "6", "7")))).getErrorCode());
        assertTrue(asked.isEmpty());
    }

    @Test
    void agentLoop_feedsTheAnswerBackAndContinuesTheSameRun() {
        ToolRegistry registry = new ToolRegistry();
        registry.register(tool(List.of(Answer.of(List.of("Staging"), ""))));
        List<List<ToolOutcome>> received = new ArrayList<>();
        ChatModel model = new ChatModel() {
            @Override
            public AssistantTurn start(String userMessage) {
                return new AssistantTurn("", Collections.singletonList(new AssistantTurn.ToolCall("call-1",
                        AskUserHandler.ASK_USER, args(Map.of("question", "Which environment?",
                                "options", List.of("Staging", "Production"))))));
            }

            @Override
            public AssistantTurn next(List<ToolOutcome> toolOutcomes) {
                received.add(toolOutcomes);
                return new AssistantTurn("Targeting Staging.", Collections.emptyList());
            }
        };

        AgentLoop.AgentResult result = new AgentLoop(model, new ToolExecutor(registry), 5).run("build it", null);

        assertTrue(result.isCompleted());
        assertEquals("Targeting Staging.", result.getFinalText());
        assertEquals(1, received.size());
        assertTrue(received.get(0).get(0).getContent().contains("\"selected\":[\"Staging\"]"));
    }
}
