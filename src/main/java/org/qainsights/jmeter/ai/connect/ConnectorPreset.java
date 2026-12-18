package org.qainsights.jmeter.ai.connect;

import java.util.List;

/**
 * A known MCP server the Connectors window lists.
 *
 * @param id          default connector id; empty for a custom server
 * @param name        label
 * @param summary     a few words on what the Agent gets from it
 * @param logo        name of the logo resource, or null
 * @param command     default stdio launch command, or the URL of a remote server
 * @param environment the environment variables (or, for a URL, request headers) the server needs; secret
 *                    ones are masked
 * @param hint        one line on what to install or create first
 * @param available   false for a connector that is listed but cannot be set up yet
 */
public record ConnectorPreset(String id, String name, String summary, String logo, String command,
                              List<Variable> environment, String hint, boolean available) {

    /**
     * One value a preset asks for: an environment variable of a local server, or a request header of a
     * remote one.
     *
     * @param label     what the field is called; the variable or header name when there is no better word
     * @param prefix    text put in front of what the user types, such as {@code "Bearer "} for a token header
     * @param userLabel when set, a second field with this label is shown first and the two are sent together
     *                  as HTTP Basic credentials; leaving it empty falls back to {@code prefix}
     */
    public record Variable(String name, String placeholder, boolean secret, String label, String prefix,
                           String userLabel) {
        public Variable(String name, String placeholder, boolean secret) {
            this(name, placeholder, secret, name, "", null);
        }

        public Variable(String name, String placeholder, boolean secret, String label, String prefix) {
            this(name, placeholder, secret, label, prefix, null);
        }
    }

    public static final ConnectorPreset GRAFANA = new ConnectorPreset("grafana", "Grafana",
            "Metrics, logs and dashboards", "grafana", "uvx mcp-grafana",
            List.of(new Variable("GRAFANA_URL", "http://localhost:3000", false),
                    new Variable("GRAFANA_SERVICE_ACCOUNT_TOKEN", "Service account token", true)),
            "Needs uv on the PATH and a Grafana service account token with Viewer access.", true);

    public static final ConnectorPreset GITHUB = new ConnectorPreset("github", "GitHub",
            "Issues, pull requests and code", "github", "https://api.githubcopilot.com/mcp/",
            List.of(new Variable("Authorization", "", true, "Personal access token", "Bearer ")),
            "Uses GitHub's hosted MCP server. Needs a personal access token; a fine-grained, read-only one "
                    + "is enough to read issues, pull requests and code.", true);

    public static final ConnectorPreset SLACK = new ConnectorPreset("slack", "Slack",
            "Messages and channels", "slack", "https://mcp.slack.com/mcp",
            List.of(new Variable("Authorization", "", true, "User token", "Bearer ")),
            "Uses Slack's hosted MCP server. Needs a user token (xoxp-...) from your own internal Slack app, "
                    + "with the scopes for what the agent should do.", true);

    public static final ConnectorPreset JIRA = new ConnectorPreset("jira", "Jira",
            "Issues and load-test defects", "jira", "https://mcp.atlassian.com/v2/mcp",
            List.of(new Variable("Authorization", "", true, "API token", "Bearer ", "Atlassian email")),
            "Uses Atlassian's hosted MCP server for Jira Cloud. Needs your Atlassian email and an API token, "
                    + "and an org admin must allow API token sign-in for the MCP server. For a service "
                    + "account key, leave the email empty.", true);

    public static final ConnectorPreset CUSTOM = new ConnectorPreset("", "Custom MCP server",
            "A command or a URL", null, "", List.of(),
            "Any MCP server that runs as a local command over stdio or is reached by an https URL.", true);

    /** The named connectors, in the order they are listed. Custom servers follow them. */
    public static List<ConnectorPreset> named() {
        return List.of(GRAFANA, GITHUB, SLACK, JIRA);
    }
}
