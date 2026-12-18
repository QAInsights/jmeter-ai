package org.qainsights.jmeter.ai.connect;

import java.util.Locale;
import java.util.regex.Pattern;
import org.qainsights.jmeter.ai.mcp.McpTool;

/** Naming and read/write classification of connector tools. */
public final class ConnectorTools {

    /** Providers cap tool names at 64 characters. */
    static final int MAX_NAME = 64;
    private static final Pattern READ_NAME = Pattern.compile(
            "^(get|list|search|query|find|fetch|read|describe|show|check|count|view|lookup|generate_deeplink)"
                    + "(_|$).*");

    private ConnectorTools() {
    }

    /**
     * True when the tool only reads. The server's own {@code readOnlyHint} wins; without one, a name that
     * starts with a read verb counts as read-only and anything else as a write.
     */
    public static boolean readOnly(McpTool tool) {
        if (tool.readOnlyHint() != null) {
            return tool.readOnlyHint();
        }
        return READ_NAME.matcher(tool.name().toLowerCase(Locale.ROOT)).matches();
    }

    /** The name the Agent sees: the connector id, an underscore, then the server's tool name. */
    public static String agentName(String connectorId, String toolName) {
        String name = (connectorId + "_" + toolName).replaceAll("[^A-Za-z0-9_-]", "_");
        return name.length() <= MAX_NAME ? name
                : name.substring(0, MAX_NAME - 9) + "_" + String.format("%08x", name.hashCode());
    }
}
