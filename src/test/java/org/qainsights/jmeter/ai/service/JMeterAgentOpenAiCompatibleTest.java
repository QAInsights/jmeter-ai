package org.qainsights.jmeter.ai.service;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.agent.loop.ToolOutcome;
import org.qainsights.jmeter.ai.agent.tool.ToolSpec;

import com.anthropic.client.AnthropicClient;
import com.openai.client.OpenAIClient;
import com.openai.core.ObjectMappers;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionCreateParams;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JMeterAgentOpenAiCompatibleTest {

    @Test
    void openAiCompatibleProviders_areAvailableToAgentMode() {
        GrokAiService grok = new GrokAiService(mock(OpenAIClient.class), "http://localhost", "grok-2",
                0.7f, 10, 4096L, "test");
        MetaMuseAiService metaMuse = new MetaMuseAiService(mock(OpenAIClient.class), "http://localhost",
                "muse-spark-1.1", 0.7f, 10, 4096L, "test");
        DeepseekAiService deepseek = new DeepseekAiService(mock(OpenAIClient.class), null, false,
                "http://localhost", "deepseek-chat", 0.7f, 10, 4096L, "test");

        assertNotNull(JMeterAgent.forService(grok));
        assertNotNull(JMeterAgent.forService(metaMuse));
        assertNotNull(JMeterAgent.forService(deepseek));
        assertNotNull(JMeterAgent.chatModelFactoryFor(grok));
        assertNotNull(JMeterAgent.chatModelFactoryFor(metaMuse));
        assertNotNull(JMeterAgent.chatModelFactoryFor(deepseek));
    }

    @Test
    void deepseekAnthropicFormat_isAvailableToAgentMode() {
        DeepseekAiService deepseek = new DeepseekAiService(null, mock(AnthropicClient.class), true,
                "http://localhost", "deepseek-chat", 0.7f, 10, 4096L, "test");

        assertNotNull(JMeterAgent.forService(deepseek));
        assertNotNull(JMeterAgent.chatModelFactoryFor(deepseek));
    }

    @Test
    void deepseekOpenAiFormatReplaysReasoningWithTheToolResult() throws Exception {
        var mapper = ObjectMappers.jsonMapper();
        var toolReply = mapper.readValue("""
                {"choices":[{"message":{"role":"assistant","content":null,"reasoning_content":"Inspect first",
                    "tool_calls":[{"id":"call_1","type":"function","function":{
                        "name":"get_tree_state","arguments":"{}"}}]}}]}
                """, ChatCompletion.class);
        var finalReply = mapper.readValue("""
                {"choices":[{"message":{"role":"assistant","content":"Inspected."}}]}
                """, ChatCompletion.class);
        OpenAIClient client = mock(OpenAIClient.class, RETURNS_DEEP_STUBS);
        when(client.chat().completions().create(any(ChatCompletionCreateParams.class)))
                .thenReturn(toolReply)
                .thenAnswer(invocation -> {
                    var request = invocation.getArgument(0, ChatCompletionCreateParams.class);
                    var messages = mapper.valueToTree(request._body()).path("messages");
                    assertEquals("Inspect first", messages.at("/2/reasoning_content").asText());
                    assertEquals("call_1", messages.at("/2/tool_calls/0/id").asText());
                    assertEquals("call_1", messages.at("/3/tool_call_id").asText());
                    return finalReply;
                });
        var deepseek = new DeepseekAiService(client, null, false, "http://localhost", "deepseek-reasoner",
                0.7f, 10, 4096L, "test");
        var model = JMeterAgent.chatModelFactoryFor(deepseek).create(
                List.of(ToolSpec.builder("get_tree_state").description("Inspect the plan").build()),
                "system", List.of());

        assertEquals("call_1", model.start("inspect").getToolCalls().get(0).getId());
        assertEquals("Inspected.", model.next(List.of(new ToolOutcome("call_1", "get_tree_state", "tree", false)))
                .getText());
    }

    @Test
    void unsupportedProvider_isNotAvailableToAgentMode() {
        assertNull(JMeterAgent.forService(new AiService() {
            @Override
            public String generateResponse(List<String> conversation) {
                return "";
            }

            @Override
            public String generateResponse(List<String> conversation, String model) {
                return "";
            }

            @Override
            public String getName() {
                return "unsupported";
            }
        }));
    }
}
