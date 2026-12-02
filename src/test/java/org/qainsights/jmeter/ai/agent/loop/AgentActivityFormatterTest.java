package org.qainsights.jmeter.ai.agent.loop;

import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentActivityFormatterTest {

    @Test
    void formatsCommonPlanToolsWithoutRawMapSyntax() {
        assertEquals("\u2192 Inspect test plan tree",
                AgentActivityFormatter.formatCall(new AssistantTurn.ToolCall("1", "get_tree_state", Map.of())));

        assertEquals("\u2192 Add HTTP Request 'Login' under Thread Group",
                AgentActivityFormatter.formatCall(new AssistantTurn.ToolCall("2", "add_element", Map.of(
                        "element_type", "HTTP Request",
                        "name", "Login",
                        "parent_id", "Test Plan/Thread Group"))));

        assertEquals("\u2192 Update num_threads = 50 on Thread Group",
                AgentActivityFormatter.formatCall(new AssistantTurn.ToolCall("3", "update_element_property", Map.of(
                        "element_id", "Test Plan/Thread Group",
                        "property_name", "num_threads",
                        "value", "50"))));

        assertEquals("\u2192 Move Checkout Sampler under Thread Group",
                AgentActivityFormatter.formatCall(new AssistantTurn.ToolCall("4", "move_element", Map.of(
                        "element_id", "Test Plan/Thread Group/Controller/Checkout Sampler",
                        "new_parent_id", "Test Plan/Thread Group"))));
    }

    @Test
    void humanizesUnknownToolsCleanly() {
        String formatted = AgentActivityFormatter.formatCall(new AssistantTurn.ToolCall(
                "5", "custom_check_tool", Map.of("element_id", "Test Plan/Sampler")));
        assertEquals("\u2192 Custom check tool (Sampler)", formatted);
        assertTrue(formatted.startsWith("\u2192 "));
    }
}
