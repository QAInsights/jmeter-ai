package org.qainsights.jmeter.ai.gui;

import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.mcpserver.FeatherWandMcpServer;
import org.qainsights.jmeter.ai.mcpserver.McpClientSetup;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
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

    @Test
    void everyClientTabHasItsNameLogoAndGuide() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        withDialog(dialog -> {
            JTabbedPane clients = find(dialog, JTabbedPane.class, tabs -> true);
            Map<String, String> guides = new LinkedHashMap<>();
            for (int i = 0; i < clients.getTabCount(); i++) {
                String client = clients.getTitleAt(i);
                JButton guide = find((Container) clients.getComponentAt(i), JButton.class,
                        button -> button.getText().equals(client + " MCP guide"));
                assertNotNull(clients.getIconAt(i), client + " logo");
                assertEquals(client, clients.getAccessibleContext().getAccessibleChild(i)
                        .getAccessibleContext().getAccessibleName());
                guides.put(client, guide.getToolTipText().replace("Opens ", ""));
                assertEquals(client + " MCP guide", guide.getAccessibleContext().getAccessibleName());
            }
            assertEquals(Map.of(
                    "Claude Code", McpClientSetup.CLAUDE_CODE_GUIDE,
                    "Grok Build", McpClientSetup.GROK_BUILD_GUIDE,
                    "VS Code", McpClientSetup.VS_CODE_GUIDE,
                    "Devin", McpClientSetup.DEVIN_GUIDE,
                    "ChatGPT", McpClientSetup.CHATGPT_GUIDE), guides);
        });
    }

    @Test
    void aGuideThatCannotOpenShowsItsAddress() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        withDialog(dialog -> {
            JTabbedPane clients = find(dialog, JTabbedPane.class, tabs -> true);
            JButton guide = find((Container) clients.getComponentAt(0), JButton.class,
                    button -> button.getText().endsWith("MCP guide"));
            try (MockedStatic<MarkdownLinkSupport> links = mockStatic(MarkdownLinkSupport.class);
                    MockedStatic<DsToast> toasts = mockStatic(DsToast.class)) {
                links.when(() -> MarkdownLinkSupport.openUrl(McpClientSetup.CLAUDE_CODE_GUIDE)).thenReturn(true);
                guide.doClick();
                links.verify(() -> MarkdownLinkSupport.openUrl(McpClientSetup.CLAUDE_CODE_GUIDE));
                toasts.verifyNoInteractions();

                links.when(() -> MarkdownLinkSupport.openUrl(McpClientSetup.CLAUDE_CODE_GUIDE)).thenReturn(false);
                guide.doClick();
                toasts.verify(() -> DsToast.warning(dialog,
                        "Could not open a browser. The guide is at " + McpClientSetup.CLAUDE_CODE_GUIDE));
            }
        });
    }

    @Test
    void chatGptTabNamesTheFileItSharesWithCodex() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        withDialog(dialog -> {
            JTabbedPane clients = find(dialog, JTabbedPane.class, tabs -> true);
            Container tab = (Container) clients.getComponentAt(clients.indexOfTab("ChatGPT"));
            assertTrue(find(tab, JLabel.class, label -> true).getText().contains("~/.codex/config.toml"));
        });
    }

    private static void withDialog(Consumer<McpServerMenuItem.McpServerDialog> check) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            McpServerMenuItem.McpServerDialog dialog = new McpServerMenuItem.McpServerDialog(null);
            try {
                check.accept(dialog);
            } finally {
                dialog.dispose();
            }
        });
    }

    private static <T extends Component> T find(Container parent, Class<T> type, Predicate<T> wanted) {
        for (Component child : parent.getComponents()) {
            if (type.isInstance(child) && wanted.test(type.cast(child))) {
                return type.cast(child);
            }
            T nested = child instanceof Container container ? find(container, type, wanted) : null;
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }
}
