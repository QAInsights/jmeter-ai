package org.qainsights.jmeter.ai.connect;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * One external MCP server the Agent may use.
 *
 * @param id             stable key used in property names and as the tool-name prefix
 * @param name           label shown to the user
 * @param command        command line that starts the server over stdio, or the URL of a remote server
 * @param environment    environment variables for the server process, or request headers for a remote
 *                       server; either way this is where its tokens are
 * @param enabled        whether the Agent gets this connector's tools
 * @param allowedTools   server tool names the Agent may call; null means the read-only tools
 * @param alwaysAllowed  write tools the user chose to run without asking again
 */
public record ConnectorConfig(String id, String name, String command, Map<String, String> environment,
                              boolean enabled, Set<String> allowedTools, Set<String> alwaysAllowed) {

    public ConnectorConfig {
        if (id == null || !id.matches("[a-z0-9]{1,24}")) {
            throw new IllegalArgumentException("Connector id must be 1-24 lowercase letters or digits");
        }
        name = name == null || name.isBlank() ? id : name.strip();
        command = command == null ? "" : command.strip();
        environment = environment == null ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(environment));
        allowedTools = allowedTools == null ? null
                : Collections.unmodifiableSet(new LinkedHashSet<>(allowedTools));
        alwaysAllowed = alwaysAllowed == null ? Set.of()
                : Collections.unmodifiableSet(new LinkedHashSet<>(alwaysAllowed));
    }

    /** True when the Agent may call this server tool. */
    public boolean allows(String toolName, boolean readOnly) {
        return allowedTools == null ? readOnly : allowedTools.contains(toolName);
    }

    public ConnectorConfig withEnabled(boolean value) {
        return new ConnectorConfig(id, name, command, environment, value, allowedTools, alwaysAllowed);
    }

    public ConnectorConfig withAllowedTools(Set<String> tools) {
        return new ConnectorConfig(id, name, command, environment, enabled, tools, alwaysAllowed);
    }

    public ConnectorConfig withAlwaysAllowed(Set<String> tools) {
        return new ConnectorConfig(id, name, command, environment, enabled, allowedTools, tools);
    }

    /** True when the server is reached by URL instead of being started as a command. */
    public boolean remote() {
        String lower = command.toLowerCase(java.util.Locale.ROOT);
        return lower.startsWith("https://") || lower.startsWith("http://");
    }

    /** What decides whether a running server process can be reused. */
    String launchKey() {
        return command + "\n" + environment;
    }
}
