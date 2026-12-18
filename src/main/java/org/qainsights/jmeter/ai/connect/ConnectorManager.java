package org.qainsights.jmeter.ai.connect;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.mcp.McpException;
import org.qainsights.jmeter.ai.mcp.McpTool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps one running server per enabled connector for the life of JMeter and hands the Agent their tools.
 * Servers start the first time an Agent run needs them.
 */
public final class ConnectorManager {

    private static final Logger log = LoggerFactory.getLogger(ConnectorManager.class);
    private static final long RETRY_AFTER_MILLIS = 60_000;
    private static final ConnectorManager INSTANCE = new ConnectorManager(ConnectorSession::start);

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(INSTANCE::shutdown, "connector-shutdown"));
    }

    private record Live(String launchKey, ConnectorSession session) {
    }

    private record Failure(String launchKey, String message, long at) {
    }

    private final Function<ConnectorConfig, ConnectorSession> starter;
    private final Map<String, Live> live = new HashMap<>();
    private final Map<String, Failure> failures = new HashMap<>();

    ConnectorManager(Function<ConnectorConfig, ConnectorSession> starter) {
        this.starter = starter;
    }

    public static ConnectorManager get() {
        return INSTANCE;
    }

    /**
     * The tools of every enabled connector that the user allowed, starting servers as needed.
     *
     * @param notice receives one line per connector that could not be started
     */
    public synchronized List<Tool> agentTools(ConnectorStore store, ConnectorApproval approval,
                                              Consumer<String> notice) {
        List<Tool> tools = new ArrayList<>();
        List<ConnectorConfig> connectors = store.load();
        live.entrySet().removeIf(entry -> {
            boolean keep = connectors.stream().anyMatch(c -> c.id().equals(entry.getKey()) && c.enabled()
                    && c.launchKey().equals(entry.getValue().launchKey()));
            if (!keep) {
                entry.getValue().session().close();
            }
            return !keep;
        });
        for (ConnectorConfig connector : connectors) {
            if (!connector.enabled() || connector.command().isEmpty()) {
                continue;
            }
            ConnectorSession session = session(connector, notice);
            if (session == null) {
                continue;
            }
            for (McpTool tool : session.tools()) {
                if (connector.allows(tool.name(), ConnectorTools.readOnly(tool))) {
                    tools.add(new ConnectorTool(connector, tool, session.client(), store, approval));
                }
            }
        }
        return tools;
    }

    private ConnectorSession session(ConnectorConfig connector, Consumer<String> notice) {
        Live running = live.get(connector.id());
        if (running != null && running.session().alive()) {
            return running.session();
        }
        if (running != null) {
            running.session().close();
            live.remove(connector.id());
        }
        Failure failure = failures.get(connector.id());
        if (failure != null && failure.launchKey().equals(connector.launchKey())
                && System.currentTimeMillis() - failure.at() < RETRY_AFTER_MILLIS) {
            report(notice, failure.message());
            return null;
        }
        try {
            ConnectorSession session = starter.apply(connector);
            live.put(connector.id(), new Live(connector.launchKey(), session));
            failures.remove(connector.id());
            return session;
        } catch (McpException e) {
            log.warn("Connector {} is unavailable: {}", connector.id(), e.getMessage());
            failures.put(connector.id(),
                    new Failure(connector.launchKey(), e.getMessage(), System.currentTimeMillis()));
            report(notice, e.getMessage());
            return null;
        }
    }

    /** Stops the connector's server and forgets a failed start, so the next Agent run starts it afresh. */
    public synchronized void restart(String connectorId) {
        failures.remove(connectorId);
        Live running = live.remove(connectorId);
        if (running != null) {
            running.session().close();
        }
    }

    public synchronized void shutdown() {
        live.values().forEach(entry -> entry.session().close());
        live.clear();
    }

    private static void report(Consumer<String> notice, String message) {
        if (notice != null) {
            notice.accept(message);
        }
    }
}
