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

        assertEquals("\u2192 Add HTTP Request 'Login' under Test Plan/Thread Group",
                AgentActivityFormatter.formatCall(new AssistantTurn.ToolCall("2", "add_element", Map.of(
                        "element_type", "HTTP Request",
                        "name", "Login",
                        "parent_id", "Test Plan/Thread Group"))));

        assertEquals("\u2192 Update num_threads = 50 on Test Plan/Thread Group",
                AgentActivityFormatter.formatCall(new AssistantTurn.ToolCall("3", "update_element_property", Map.of(
                        "element_id", "Test Plan/Thread Group",
                        "property_name", "num_threads",
                        "value", "50"))));

        assertEquals("\u2192 Move Test Plan/Thread Group/Controller/Checkout Sampler under Test Plan/Thread Group",
                AgentActivityFormatter.formatCall(new AssistantTurn.ToolCall("4", "move_element", Map.of(
                        "element_id", "Test Plan/Thread Group/Controller/Checkout Sampler",
                        "new_parent_id", "Test Plan/Thread Group"))));
    }

    @Test
    void usesGuiLabelsForAddElementClassNamesAndResults() {
        var call = new AssistantTurn.ToolCall("1", "add_element", Map.of(
                "element_type", "HTTPSamplerProxy", "name", "Login", "parent_id", "Test Plan/API/v2"));
        String httpRequest = org.apache.jmeter.util.JMeterUtils.getResString("web_testing_title", "HTTP Request");
        assertEquals("→ Add " + httpRequest + " 'Login' under Test Plan/API/v2",
                AgentActivityFormatter.formatCall(call));
        assertEquals("Added " + httpRequest + " 'Login' under 'Test Plan/API/v2'.",
                AgentActivityFormatter.formatResult(call, new ToolOutcome("1", "add_element",
                        "Added HTTPSamplerProxy 'Login' under 'Test Plan/API/v2'.", false)));
        assertEquals("→ Add " + org.apache.jmeter.util.JMeterUtils.getResString("threadgroup", "Thread Group"),
                AgentActivityFormatter.formatCall(new AssistantTurn.ToolCall("2", "add_element",
                        Map.of("element_type", "org.apache.jmeter.threads.ThreadGroup"))));
        assertEquals("→ Add CustomSampler", AgentActivityFormatter.formatCall(
                new AssistantTurn.ToolCall("3", "add_element", Map.of("element_type", "CustomSampler"))));
    }

    @Test
    void usesNativeLabelsForAcronymsAndTestBeans() {
        assertEquals("→ Add TCP Sampler", AgentActivityFormatter.formatCall(
                new AssistantTurn.ToolCall("1", "add_element", Map.of("element_type", "TCPSampler"))));
        assertEquals("→ Add RegEx User Parameters", AgentActivityFormatter.formatCall(
                new AssistantTurn.ToolCall("2", "add_element", Map.of("element_type", "RegExUserParameters"))));
        assertEquals("→ Add CSV Data Set Config", AgentActivityFormatter.formatCall(
                new AssistantTurn.ToolCall("3", "add_element", Map.of("element_type", "CSVDataSet"))));
        assertEquals("→ Add element", AgentActivityFormatter.formatCall(
                new AssistantTurn.ToolCall("4", "add_element", Map.of("test_class", "ThreadGroup"))));
    }

    @Test
    void humanizesUnknownToolsCleanly() {
        String formatted = AgentActivityFormatter.formatCall(new AssistantTurn.ToolCall(
                "5", "custom_check_tool", Map.of("element_id", "Test Plan/Sampler")));
        assertEquals("\u2192 Custom check tool (Test Plan/Sampler)", formatted);
        assertTrue(formatted.startsWith("\u2192 "));
    }

    @Test
    void formatsSkillToolsCleanly() {
        assertEquals("\u2192 Load skill oauth2-token-refresh",
                AgentActivityFormatter.formatCall(new AssistantTurn.ToolCall(
                        "6", "load_skill", Map.of("name", "oauth2-token-refresh"))));
        assertEquals("\u2192 Read skill reference oauth2-token-refresh/groovy-refresh.md",
                AgentActivityFormatter.formatCall(new AssistantTurn.ToolCall(
                        "7", "read_skill_file",
                        Map.of("skill", "oauth2-token-refresh", "path", "groovy-refresh.md"))));
    }

    @Test
    void preservesSlashNamesAndHidesSensitiveAndLongPropertyValues() {
        assertEquals("→ Inspect Test Plan/Thread Group//login",
                AgentActivityFormatter.formatCall(new AssistantTurn.ToolCall("1", "get_element_details",
                        Map.of("element_id", "Test Plan/Thread Group//login"))));
        assertEquals("→ Update DB.password on /login",
                AgentActivityFormatter.formatCall(new AssistantTurn.ToolCall("2", "update_element_property",
                        Map.of("element_id", "/login", "property_name", "DB.password", "value", "fake secret text"))));
        assertEquals("→ Update comment on /login",
                AgentActivityFormatter.formatCall(new AssistantTurn.ToolCall("3", "update_element_property",
                        Map.of("element_id", "/login", "property_name", "comment", "value", "x".repeat(41)))));
    }

    @Test
    void toleratesMissingNameAndArgumentsAndBoundsLongNames() {
        assertEquals("→ Run tool",
                AgentActivityFormatter.formatCall(new AssistantTurn.ToolCall("1", null, null)));
        assertEquals("→ Add element '" + "x".repeat(60) + "…'",
                AgentActivityFormatter.formatCall(new AssistantTurn.ToolCall("2", "add_element",
                        Map.of("name", "x".repeat(65)))));
    }

    @Test
    void sensitiveResultsDoNotEchoTheUpdateValue() {
        var call = new AssistantTurn.ToolCall("1", "update_element_property",
                Map.of("property", "apiKey", "value", "fake secret text"));
        assertEquals("Sensitive property updated.", AgentActivityFormatter.formatResult(call,
                new ToolOutcome("1", "update_element_property", "Set 'apiKey' = 'fake secret text'", false)));
        assertEquals("ERROR [invalid_property] Invalid value '[redacted]' for apiKey. Expected a number.",
                AgentActivityFormatter.formatResult(call, new ToolOutcome("1", "update_element_property",
                        "ERROR [invalid_property] Invalid value 'fake secret text' for apiKey. Expected a number.",
                        true)));
        assertEquals("ERROR [no_plan] No test plan is currently open.",
                AgentActivityFormatter.formatResult(call, new ToolOutcome("1", "update_element_property",
                        "ERROR [no_plan] No test plan is currently open.", true)));
    }
}
