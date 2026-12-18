package org.qainsights.jmeter.ai.connect;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.qainsights.jmeter.ai.mcp.HttpMcpClient;
import org.qainsights.jmeter.ai.mcp.McpClient;
import org.qainsights.jmeter.ai.mcp.McpException;
import org.qainsights.jmeter.ai.mcp.McpTool;
import org.qainsights.jmeter.ai.mcp.StdioMcpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** A running MCP server and the client connected to it. */
public final class ConnectorSession implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(ConnectorSession.class);
    static final long TIMEOUT_MILLIS = 60_000;
    private static final int STDERR_TAIL = 2000;

    private final McpClient client;
    private final Process process;
    private final List<McpTool> tools;

    ConnectorSession(McpClient client, Process process, List<McpTool> tools) {
        this.client = client;
        this.process = process;
        this.tools = List.copyOf(tools);
    }

    /**
     * Starts the connector's command, performs the MCP handshake and lists its tools.
     *
     * @throws McpException with the server's last error output when it cannot be started or does not answer
     */
    public static ConnectorSession start(ConnectorConfig connector) {
        if (connector.remote()) {
            return connect(connector);
        }
        List<String> command = commandLine(connector.command(), isWindows());
        if (command.isEmpty()) {
            throw new McpException("No command is set for " + connector.name() + ".");
        }
        Process process;
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(false);
            builder.environment().putAll(connector.environment());
            process = builder.start();
        } catch (IOException e) {
            throw new McpException("Could not start '" + command.get(isWindows() ? 2 : 0)
                    + "'. Check that it is installed and on the PATH. Cause: " + e.getMessage(), e);
        }
        StringBuffer stderr = new StringBuffer();
        Thread drain = new Thread(() -> drain(process, stderr), "connector-stderr-" + connector.id());
        drain.setDaemon(true);
        drain.start();
        McpClient client = new StdioMcpClient(process.getInputStream(), process.getOutputStream(), TIMEOUT_MILLIS);
        try {
            client.initialize();
            ConnectorSession session = new ConnectorSession(client, process, client.listTools());
            log.info("Connector {} started with {} tools", connector.id(), session.tools.size());
            return session;
        } catch (RuntimeException e) {
            process.destroyForcibly();
            client.close();
            String detail = stderr.toString().strip();
            throw new McpException(connector.name() + " did not start: " + e.getMessage()
                    + (detail.isEmpty() ? "" : " Server output: " + detail), e);
        }
    }

    /** Connects to a server reached by URL; the connector's variables are sent as request headers. */
    private static ConnectorSession connect(ConnectorConfig connector) {
        URI endpoint = endpoint(connector.command());
        McpClient client = new HttpMcpClient(endpoint, connector.environment(), TIMEOUT_MILLIS);
        try {
            client.initialize();
            ConnectorSession session = new ConnectorSession(client, null, client.listTools());
            log.info("Connector {} connected to {} with {} tools", connector.id(), endpoint.getHost(),
                    session.tools.size());
            return session;
        } catch (RuntimeException e) {
            client.close();
            throw new McpException(connector.name() + " did not connect: " + e.getMessage(), e);
        }
    }

    /**
     * The address of a remote server. Tokens travel in its headers, so it must be https; plain http is
     * accepted only for this machine.
     */
    static URI endpoint(String url) {
        URI endpoint;
        try {
            endpoint = new URI(url.strip());
        } catch (URISyntaxException | RuntimeException e) {
            throw new McpException("'" + url + "' is not a valid address.");
        }
        String host = endpoint.getHost() == null ? "" : endpoint.getHost().toLowerCase(Locale.ROOT);
        if (host.isEmpty() || endpoint.getUserInfo() != null) {
            throw new McpException("'" + url + "' is not a valid address.");
        }
        boolean local = host.equals("localhost") || host.equals("127.0.0.1") || host.equals("[::1]");
        if (!"https".equalsIgnoreCase(endpoint.getScheme()) && !local) {
            throw new McpException("Use an https address. Plain http is only accepted for localhost.");
        }
        return endpoint;
    }

    public McpClient client() {
        return client;
    }

    public List<McpTool> tools() {
        return tools;
    }

    public boolean alive() {
        return process != null ? process.isAlive()
                : !(client instanceof HttpMcpClient remote && remote.sessionEnded());
    }

    @Override
    public void close() {
        // The process goes first: closing the client waits on its reader, which a live server can block.
        if (process != null) {
            process.destroy();
            try {
                if (!process.waitFor(2, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                }
            } catch (InterruptedException e) {
                process.destroyForcibly();
                Thread.currentThread().interrupt();
            }
        }
        client.close();
    }

    /** Splits a command line on spaces, keeping single- or double-quoted parts together. */
    static List<String> commandLine(String command, boolean windows) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        char quote = 0;
        boolean open = false;
        for (char c : (command == null ? "" : command.strip()).toCharArray()) {
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                } else {
                    current.append(c);
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
                open = true;
            } else if (Character.isWhitespace(c)) {
                if (open || current.length() > 0) {
                    parts.add(current.toString());
                    current.setLength(0);
                    open = false;
                }
            } else {
                current.append(c);
            }
        }
        if (open || current.length() > 0) {
            parts.add(current.toString());
        }
        if (windows && !parts.isEmpty()) {
            // npx, uvx and similar launchers are .cmd shims that ProcessBuilder cannot run directly.
            parts.add(0, "/c");
            parts.add(0, "cmd");
        }
        return parts;
    }

    private static void drain(Process process, StringBuffer tail) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                tail.append(line).append('\n');
                if (tail.length() > STDERR_TAIL) {
                    tail.delete(0, tail.length() - STDERR_TAIL);
                }
            }
        } catch (IOException e) {
            // The process ended; nothing more to read.
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }
}
