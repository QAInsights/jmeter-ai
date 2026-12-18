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
 * @param hint        a few lines on what to install or create first, and what goes in each field
 * @param helpLabel   text of the link to the setup guide
 * @param helpUrl     the vendor's page that explains how to get the values
 * @param available   false for a connector that is listed but cannot be set up yet
 */
public record ConnectorPreset(String id, String name, String summary, String logo, String command,
                              List<Variable> environment, String hint, String helpLabel, String helpUrl,
                              boolean available) {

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
            "Runs Grafana's MCP server on this machine, so uv must be on the PATH.\n"
                    + "GRAFANA_URL is the address of your Grafana: local, internal, or Grafana Cloud "
                    + "(for example https://myinstance.grafana.net).\n"
                    + "Create the token in Grafana under Administration > Users and access > Service accounts. "
                    + "The Viewer role is enough to read metrics, logs and dashboards.",
            "How to create a service account token",
            "https://grafana.com/docs/grafana/latest/administration/service-accounts/", true);

    public static final ConnectorPreset GITHUB = new ConnectorPreset("github", "GitHub",
            "Issues, pull requests and code", "github", "https://api.githubcopilot.com/mcp/",
            List.of(new Variable("Authorization", "", true, "Personal access token", "Bearer ")),
            "Uses GitHub's hosted MCP server, so nothing needs installing.\n"
                    + "Create the token in GitHub under Settings > Developer settings > Personal access tokens.\n"
                    + "A fine-grained, read-only token is enough to read issues, pull requests and code. Add "
                    + "write access to Issues only if the Agent should file them.",
            "How to create a personal access token",
            "https://docs.github.com/en/authentication/keeping-your-account-and-data-secure/"
                    + "managing-your-personal-access-tokens", true);

    public static final ConnectorPreset SLACK = new ConnectorPreset("slack", "Slack",
            "Messages and channels", "slack", "https://mcp.slack.com/mcp",
            List.of(new Variable("Authorization", "", true, "User token", "Bearer ")),
            "Uses Slack's hosted MCP server, which only accepts internal or Marketplace Slack apps.\n"
                    + "Paste a user token (it starts with xoxp-) from your own internal Slack app.\n"
                    + "The token's scopes decide what the Agent can read and post.",
            "Slack MCP server setup", "https://docs.slack.dev/ai/slack-mcp-server/", true);

    public static final ConnectorPreset JIRA = new ConnectorPreset("jira", "Jira",
            "Issues and load-test defects", "jira", "https://mcp.atlassian.com/v2/mcp",
            List.of(new Variable("Authorization", "", true, "API token", "Bearer ", "Atlassian email")),
            "Uses Atlassian's hosted MCP server. Jira Cloud only.\n"
                    + "Enter your Atlassian email and an API token from your Atlassian account's security "
                    + "settings. For a service account key, leave the email empty.\n"
                    + "An organization admin must first allow API token sign-in for the MCP server.",
            "How to sign in with an API token",
            "https://support.atlassian.com/atlassian-ai-gateway/docs/configure-authentication-via-api-token/",
            true);

    public static final ConnectorPreset CUSTOM = new ConnectorPreset("", "Custom MCP server",
            "A command or a URL", null, "", List.of(),
            "Any MCP server that runs as a local command or is reached by an https URL.\n"
                    + "For a command, the box below holds environment variables. For a URL, it holds request "
                    + "headers such as Authorization.\n"
                    + "The server's own documentation lists the values it needs.",
            "What an MCP server is", "https://modelcontextprotocol.io/docs/learn/architecture", true);

    /** The named connectors, in the order they are listed. Custom servers follow them. */
    public static List<ConnectorPreset> named() {
        return List.of(GRAFANA, GITHUB, SLACK, JIRA);
    }
}
