package org.qainsights.jmeter.ai.mcpserver;

import org.qainsights.jmeter.ai.agent.AgentReviewMode;
import org.qainsights.jmeter.ai.agent.JMeterAgent;
import org.qainsights.jmeter.ai.agent.jmeter.SwingToolConfirmationGate;
import org.qainsights.jmeter.ai.agent.tool.AgentToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.ToolConfirmationGate;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryClient;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.swing.SwingUtilities;

/** Starts and stops the one MCP server that runs inside the JMeter GUI. */
public final class FeatherWandMcpServer {

    private static final Logger log = LoggerFactory.getLogger(FeatherWandMcpServer.class);

    public static final String ENABLED_KEY = "jmeter.ai.mcp.server.enabled";
    public static final String PORT_KEY = "jmeter.ai.mcp.server.port";
    public static final int DEFAULT_PORT = 7397;

    private static McpHttpServer running;
    private static final List<Runnable> stateListeners = new CopyOnWriteArrayList<>();

    private FeatherWandMcpServer() {
    }

    /** Starts the server at JMeter start-up when {@value #ENABLED_KEY} is true. Never throws. */
    public static void startIfEnabled() {
        if (!Boolean.parseBoolean(AiConfig.getProperty(ENABLED_KEY, "false"))) {
            return;
        }
        try {
            start();
        } catch (IOException | RuntimeException e) {
            log.warn("Feather Wand MCP server could not start on port {}: {}", configuredPort(), e.toString());
        }
    }

    /** Starts the server if it is not running and returns its URL. */
    public static synchronized String start() throws IOException {
        if (running == null) {
            String token = McpServerToken.loadOrCreate(McpServerToken.defaultPath());
            McpServerProtocol protocol = new McpServerProtocol(AgentToolRegistry.createDefault(),
                    JMeterAgent.destructiveTools(), destructiveGate(), TelemetryClient.pluginVersion());
            running = McpHttpServer.start(configuredPort(), token, protocol);
            Telemetry.record(TelemetryFeature.MCP_SERVER_START);
            log.info("Feather Wand MCP server listening on {}", url(running.port()));
            fireStateChanged();
        }
        return url(running.port());
    }

    /** Starts the server in response to an explicit user action and records manual-start engagement. */
    public static synchronized String startManually() throws IOException {
        boolean wasRunning = running != null;
        String liveUrl = start();
        if (!wasRunning) {
            Telemetry.record(TelemetryFeature.MCP_SERVER_MANUAL_START);
        }
        return liveUrl;
    }

    public static synchronized void stop() {
        if (running != null) {
            running.close();
            running = null;
            log.info("Feather Wand MCP server stopped");
            fireStateChanged();
        }
    }

    /** Notified on the Swing thread after the server starts or stops. */
    public static void addStateListener(Runnable listener) {
        if (listener != null) {
            stateListeners.add(listener);
        }
    }

    public static void removeStateListener(Runnable listener) {
        stateListeners.remove(listener);
    }

    public static synchronized boolean isRunning() {
        return running != null;
    }

    /** The URL clients connect to: the live port when running, otherwise the configured one. */
    public static synchronized String url() {
        return url(running != null ? running.port() : configuredPort());
    }

    /** The token clients must send: the live server's when running, otherwise the stored one. */
    public static synchronized String token() throws IOException {
        return running != null ? running.token() : McpServerToken.loadOrCreate(McpServerToken.defaultPath());
    }

    /** Whether destructive MCP tools need the existing confirmation dialog. */
    public static boolean confirmsDestructive() {
        return AgentReviewMode.configured().confirmsDestructive();
    }

    /**
     * Replaces the token so old client setups stop working. A running server switches to the new token
     * in place; if the new token cannot be written, the old one and the listener stay as they were.
     */
    public static synchronized String regenerateToken() throws IOException {
        String token = McpServerToken.regenerate(McpServerToken.defaultPath());
        if (running != null) {
            running.setToken(token);
        }
        return token;
    }

    static int configuredPort() {
        try {
            int port = Integer.parseInt(AiConfig.getProperty(PORT_KEY, String.valueOf(DEFAULT_PORT)).trim());
            return port > 0 && port <= 65535 ? port : DEFAULT_PORT;
        } catch (NumberFormatException e) {
            return DEFAULT_PORT;
        }
    }

    static String url(int port) {
        return "http://127.0.0.1:" + port + McpHttpServer.PATH;
    }

    private static void fireStateChanged() {
        for (Runnable listener : stateListeners) {
            if (SwingUtilities.isEventDispatchThread()) {
                listener.run();
            } else {
                SwingUtilities.invokeLater(listener);
            }
        }
    }

    private static ToolConfirmationGate destructiveGate() {
        return destructiveGate(new SwingToolConfirmationGate(false));
    }

    /**
     * A gate that reads the configured review mode on every call, so switching between
     * Full auto and a confirming mode takes effect while the server keeps running, instead of
     * only when it restarts. In Full auto the call proceeds without a prompt.
     */
    static ToolConfirmationGate destructiveGate(ToolConfirmationGate swingGate) {
        return (toolName, arguments) -> !confirmsDestructive() || swingGate.confirm(toolName, arguments);
    }
}
