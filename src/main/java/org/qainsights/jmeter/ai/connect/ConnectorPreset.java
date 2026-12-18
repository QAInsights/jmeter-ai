package org.qainsights.jmeter.ai.connect;

import java.util.List;

/**
 * A known MCP server the Connectors screen can prefill.
 *
 * @param id          default connector id
 * @param name        label
 * @param command     default stdio launch command
 * @param environment names of the environment variables the server reads; secret ones are masked
 * @param hint        one line on what to install or create first
 */
public record ConnectorPreset(String id, String name, String command, List<Variable> environment, String hint) {

    /** One environment variable a preset asks for. */
    public record Variable(String name, String placeholder, boolean secret) {
    }

    public static final ConnectorPreset GRAFANA = new ConnectorPreset("grafana", "Grafana", "uvx mcp-grafana",
            List.of(new Variable("GRAFANA_URL", "http://localhost:3000", false),
                    new Variable("GRAFANA_SERVICE_ACCOUNT_TOKEN", "Service account token", true)),
            "Needs uv on the PATH and a Grafana service account token with Viewer access.");

    public static final ConnectorPreset CUSTOM = new ConnectorPreset("", "Custom MCP server", "", List.of(),
            "Any MCP server that runs as a local command over stdio.");

    public static List<ConnectorPreset> all() {
        return List.of(GRAFANA, CUSTOM);
    }
}
