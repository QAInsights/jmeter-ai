package org.qainsights.jmeter.ai.mcpserver;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.agent.AgentReviewMode;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.agent.tool.ToolConfirmationGate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The MCP server's confirmation gate reads the configured review mode on every call, so switching
 * between Full auto and a confirming mode applies while the server keeps running.
 */
class FeatherWandMcpServerGateTest {

    @TempDir
    Path tempDir;

    private void ensureProperties() throws Exception {
        if (JMeterUtils.getJMeterProperties() == null) {
            Path props = tempDir.resolve("user.properties");
            Files.writeString(props, "");
            JMeterUtils.loadJMeterProperties(props.toString());
        }
    }

    private static void clearMode() {
        if (JMeterUtils.getJMeterProperties() != null) {
            JMeterUtils.getJMeterProperties().remove(AgentReviewMode.KEY);
            JMeterUtils.getJMeterProperties().remove(JMeterAgent.CONFIRM_DESTRUCTIVE_KEY);
        }
    }

    @Test
    void should_consultSwingGateOnEveryCall_when_modeIsReview() throws Exception {
        ensureProperties();
        clearMode();
        try {
            JMeterUtils.setProperty(AgentReviewMode.KEY, "review");
            boolean[] consulted = {false};
            ToolConfirmationGate swing = (tool, args) -> {
                consulted[0] = true;
                return true;
            };
            ToolConfirmationGate gate = FeatherWandMcpServer.destructiveGate(swing);

            assertTrue(gate.confirm("delete_element", Map.of()));
            assertTrue(consulted[0], "review mode must ask before destructive edits");
        } finally {
            clearMode();
        }
    }

    @Test
    void should_skipAndReconsultSwingGate_when_modeSwitchesAtRuntime() throws Exception {
        ensureProperties();
        clearMode();
        try {
            boolean[] consulted = {false};
            ToolConfirmationGate swing = (tool, args) -> {
                consulted[0] = true;
                return true;
            };
            ToolConfirmationGate gate = FeatherWandMcpServer.destructiveGate(swing);

            JMeterUtils.setProperty(AgentReviewMode.KEY, "full-auto");
            assertTrue(gate.confirm("delete_element", Map.of()));
            assertFalse(consulted[0], "full auto proceeds without a prompt");

            // Switching back to a confirming mode applies to the very next call,
            // without restarting the server.
            JMeterUtils.setProperty(AgentReviewMode.KEY, "review");
            assertTrue(gate.confirm("delete_element", Map.of()));
            assertTrue(consulted[0], "after switching to review, destructive edits ask again");
        } finally {
            clearMode();
        }
    }

    @Test
    void should_declineCall_when_swingGateDeclines() throws Exception {
        ensureProperties();
        clearMode();
        try {
            JMeterUtils.setProperty(AgentReviewMode.KEY, "review");
            ToolConfirmationGate gate = FeatherWandMcpServer.destructiveGate((tool, args) -> false);

            assertFalse(gate.confirm("delete_element", Map.of()));
        } finally {
            clearMode();
        }
    }
}
