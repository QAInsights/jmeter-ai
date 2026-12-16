package org.qainsights.jmeter.ai.gui;

import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import org.qainsights.jmeter.ai.mcpserver.FeatherWandMcpServer;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

class McpServerMenuItemTest {

    @TempDir
    Path tempDir;

    private Properties savedProps;
    private String savedHome;

    @BeforeAll
    static void initJMeter() {
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties("nonexistent.properties");
        }
    }

    @BeforeEach
    void setUp() {
        savedProps = (Properties) JMeterUtils.getJMeterProperties().clone();
        savedHome = System.getProperty("user.home");
        System.setProperty("user.home", tempDir.toString());
    }

    @AfterEach
    void tearDown() {
        FeatherWandMcpServer.stop();
        if (savedHome == null) {
            System.clearProperty("user.home");
        } else {
            System.setProperty("user.home", savedHome);
        }
        JMeterUtils.getJMeterProperties().clear();
        JMeterUtils.getJMeterProperties().putAll(savedProps);
    }

    @Test
    void saveAutoStartPreferencePersistsPropertyAndUpdatesLiveState() throws Exception {
        Path userProps = tempDir.resolve("user.properties");
        assertFalse(McpServerMenuItem.McpServerDialog.isAutoStartEnabled());

        assertTrue(McpServerMenuItem.McpServerDialog.saveAutoStartPreference(true, userProps));
        assertTrue(McpServerMenuItem.McpServerDialog.isAutoStartEnabled());
        String contentAfterEnable = Files.readString(userProps);
        assertTrue(contentAfterEnable.contains(FeatherWandMcpServer.ENABLED_KEY + "=true"));

        assertTrue(McpServerMenuItem.McpServerDialog.saveAutoStartPreference(false, userProps));
        assertFalse(McpServerMenuItem.McpServerDialog.isAutoStartEnabled());
        String contentAfterDisable = Files.readString(userProps);
        assertTrue(contentAfterDisable.contains(FeatherWandMcpServer.ENABLED_KEY + "=false"));
    }

    @Test
    void manualStartRecordsManualEngagementWhileBootAutoStartDoesNot() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        JMeterUtils.setProperty(FeatherWandMcpServer.PORT_KEY, String.valueOf(port));
        JMeterUtils.setProperty(FeatherWandMcpServer.ENABLED_KEY, "true");

        try (MockedStatic<Telemetry> telemetry = mockStatic(Telemetry.class)) {
            FeatherWandMcpServer.startIfEnabled();
            assertTrue(FeatherWandMcpServer.isRunning());
            telemetry.verify(() -> Telemetry.record(TelemetryFeature.MCP_SERVER_START));
            telemetry.verifyNoMoreInteractions();
        }

        FeatherWandMcpServer.stop();
        assertFalse(FeatherWandMcpServer.isRunning());

        try (MockedStatic<Telemetry> telemetry = mockStatic(Telemetry.class)) {
            String liveUrl = FeatherWandMcpServer.startManually();
            assertEquals("http://127.0.0.1:" + port + "/mcp", liveUrl);
            assertTrue(FeatherWandMcpServer.isRunning());
            telemetry.verify(() -> Telemetry.record(TelemetryFeature.MCP_SERVER_START));
            telemetry.verify(() -> Telemetry.record(TelemetryFeature.MCP_SERVER_MANUAL_START));

            // Subsequent call while already running must not double-record manual start.
            FeatherWandMcpServer.startManually();
            telemetry.verifyNoMoreInteractions();
        }
    }
}
