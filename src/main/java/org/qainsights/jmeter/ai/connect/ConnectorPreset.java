package org.qainsights.jmeter.ai.connect;

import java.util.List;

/**
 * A known MCP server the Connectors window lists.
 *
 * @param id          default connector id; empty for a custom server
 * @param name        label
 * @param summary     a few words on what the Agent gets from it
 * @param logo        name of the logo resource, or null
 * @param command     default stdio launch command
 * @param environment names of the environment variables the server reads; secret ones are masked
 * @param hint        one line on what to install or create first
 * @param available   false for a connector that is listed but cannot be set up yet
 */
public record ConnectorPreset(String id, String name, String summary, String logo, String command,
                              List<Variable> environment, String hint, boolean available) {

    /** One environment variable a preset asks for. */
    public record Variable(String name, String placeholder, boolean secret) {
    }

    public static final ConnectorPreset GRAFANA = new ConnectorPreset("grafana", "Grafana",
            "Metrics, logs and dashboards", "grafana", "uvx mcp-grafana",
            List.of(new Variable("GRAFANA_URL", "http://localhost:3000", false),
                    new Variable("GRAFANA_SERVICE_ACCOUNT_TOKEN", "Service account token", true)),
            "Needs uv on the PATH and a Grafana service account token with Viewer access.", true);

    public static final ConnectorPreset GITHUB = planned("github", "GitHub", "Issues and pull requests");

    public static final ConnectorPreset SLACK = planned("slack", "Slack", "Run summaries to a channel");

    public static final ConnectorPreset JIRA = planned("jira", "Jira", "Load-test defects");

    public static final ConnectorPreset CUSTOM = new ConnectorPreset("", "Custom MCP server",
            "Any server run as a command", null, "", List.of(),
            "Any MCP server that runs as a local command over stdio.", true);

    /** The named connectors, in the order they are listed. Custom servers follow them. */
    public static List<ConnectorPreset> named() {
        return List.of(GRAFANA, GITHUB, SLACK, JIRA);
    }

    private static ConnectorPreset planned(String id, String name, String summary) {
        return new ConnectorPreset(id, name, summary, id, "", List.of(), "Not available in this version yet.",
                false);
    }
}
