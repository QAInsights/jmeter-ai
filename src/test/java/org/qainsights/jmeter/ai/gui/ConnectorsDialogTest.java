package org.qainsights.jmeter.ai.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.GraphicsEnvironment;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.connect.ConnectorConfig;
import org.qainsights.jmeter.ai.connect.ConnectorPreset;
import org.qainsights.jmeter.ai.connect.ConnectorStore;
import org.qainsights.jmeter.ai.mcp.McpTool;

class ConnectorsDialogTest {

    @BeforeEach
    void requireDisplay() {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
    }

    private static McpTool tool(String name) {
        return new McpTool(name, name, new ObjectMapper().createObjectNode());
    }

    @Test
    void everyConnectorHasSetupTextAndAnHttpsGuideLink() throws Exception {
        List<ConnectorPreset> presets = new java.util.ArrayList<>(ConnectorPreset.named());
        presets.add(ConnectorPreset.CUSTOM);
        for (ConnectorPreset preset : presets) {
            assertTrue(preset.hint().lines().count() >= 2, preset.name());
            assertTrue(preset.helpUrl().startsWith("https://"), preset.name());
            assertTrue(!(preset.hint() + preset.helpLabel()).contains("\u2014"), preset.name());
            SwingUtilities.invokeAndWait(() -> {
                javax.swing.JComponent heading = ConnectorPane.heading(preset.name(), preset);
                assertEquals(preset.helpUrl(), link(heading).getToolTipText());
                assertEquals(preset.helpLabel(), link(heading).getText());
            });
        }
    }

    private static javax.swing.JButton link(java.awt.Container parent) {
        for (java.awt.Component child : parent.getComponents()) {
            if (child instanceof javax.swing.JButton button) {
                return button;
            }
            if (child instanceof java.awt.Container container && link(container) != null) {
                return link(container);
            }
        }
        return null;
    }

    @Test
    void grafanaPresetBuildsAConnectorWithReadOnlyDefaults() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ConnectorPane dialog = new ConnectorPane(null, ConnectorPreset.GRAFANA, List.of(),
                    connector -> List.of());
            {
                ConnectorConfig built = dialog.build();
                assertEquals("grafana", built.id());
                assertEquals("uvx mcp-grafana", built.command());
                assertNull(built.allowedTools());
                assertTrue(built.enabled());

                dialog.showTools(List.of(tool("query_prometheus"), tool("update_dashboard")), built);
                assertTrue(dialog.toolBox("query_prometheus").isSelected());
                assertFalse(dialog.toolBox("update_dashboard").isSelected());
                assertTrue(dialog.statusText().startsWith("Server started. 2 tools, 1 can change data"));

                dialog.toolBox("update_dashboard").setSelected(true);
                assertEquals(Set.of("query_prometheus", "update_dashboard"), dialog.build().allowedTools());
                assertTrue(dialog.isDirty());
                dialog.showTools(List.of(tool("query_prometheus"), tool("update_dashboard")), dialog.build());
                assertTrue(dialog.toolBox("update_dashboard").isSelected());
                assertTrue(dialog.isDirty());
            }
        });
    }

    @Test
    void editingKeepsTokensAndDropsAlwaysAllowForUntickedTools() throws Exception {
        ConnectorConfig existing = new ConnectorConfig("grafana", "Grafana", "uvx mcp-grafana",
                Map.of("GRAFANA_URL", "http://g", "GRAFANA_SERVICE_ACCOUNT_TOKEN", "glsa", "EXTRA", "1"), true,
                Set.of("query_prometheus", "update_dashboard"), Set.of("update_dashboard"));
        SwingUtilities.invokeAndWait(() -> {
            ConnectorPane dialog = new ConnectorPane(existing, ConnectorPreset.GRAFANA,
                    List.of("grafana"), connector -> List.of());
            {
                assertEquals(existing, dialog.build());
                dialog.showTools(List.of(tool("query_prometheus"), tool("update_dashboard")), existing);
                dialog.toolBox("update_dashboard").setSelected(false);
                ConnectorConfig built = dialog.build();
                assertEquals(Set.of("query_prometheus"), built.allowedTools());
                assertTrue(built.alwaysAllowed().isEmpty());
            }
        });
    }

    @Test
    void pointingAConnectorAtAnotherServerForgetsAlwaysAllow() throws Exception {
        ConnectorConfig existing = new ConnectorConfig("x", "X", "run-a", Map.of("URL", "http://a"), true,
                Set.of("update"), Set.of("update"));
        SwingUtilities.invokeAndWait(() -> {
            ConnectorPane dialog = new ConnectorPane(existing, ConnectorPreset.CUSTOM,
                    List.of("x"), connector -> List.of());
            {
                assertEquals(Set.of("update"), dialog.build().alwaysAllowed());
                dialog.setExtraEnvironment("URL=http://b\nEMPTY=");
                ConnectorConfig moved = dialog.build();
                assertEquals(Map.of("URL", "http://b"), moved.environment());
                assertEquals(Set.of("update"), moved.allowedTools());
                assertTrue(moved.alwaysAllowed().isEmpty());
            }
        });
    }

    @Test
    void customConnectorIdsAreUniqueAndSafe() {
        assertEquals("datadog2", ConnectorPane.newId("Datadog", List.of("datadog")));
        assertEquals("mygrafanaprod", ConnectorPane.newId("My Grafana (prod)", List.of()));
        assertEquals("connector", ConnectorPane.newId("???", List.of()));
    }

    @Test
    void windowOpensInsideTheScreen() throws Exception {
        Properties properties = new Properties();
        ConnectorStore store = new ConnectorStore(properties, values -> values.forEach(properties::setProperty));
        SwingUtilities.invokeAndWait(() -> {
            ConnectorsDialog dialog = new ConnectorsDialog(null, store, connector -> List.of());
            java.awt.Rectangle screen =
                    java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            assertTrue(dialog.getWidth() <= screen.width);
            assertTrue(dialog.getHeight() <= screen.height);
            dialog.dispose();
        });
    }

    @Test
    void oneWindowListsEveryConnectorAndEditsTheSelectedOne() throws Exception {
        Properties properties = new Properties();
        ConnectorStore store = new ConnectorStore(properties, values -> values.forEach(properties::setProperty));
        store.save(new ConnectorConfig("datadog", "Datadog", "run-dd", Map.of(), false, null, Set.of()));
        SwingUtilities.invokeAndWait(() -> {
            ConnectorsDialog dialog = new ConnectorsDialog(null, store, connector -> List.of());
            try {
                assertEquals(List.of("Grafana", "GitHub", "Slack", "Jira", "Datadog", "Add custom server"),
                        dialog.rowTitles());
                assertTrue(dialog.row("Grafana").isSelected());
                assertEquals("", dialog.row("Grafana").stateText());
                assertEquals("Off", dialog.row("Datadog").stateText());
                assertFalse(dialog.canRemove());

                dialog.save();
                assertEquals("uvx mcp-grafana", store.find("grafana").command());
                assertEquals("On", dialog.row("Grafana").stateText());
                assertTrue(dialog.canRemove());
                assertEquals("Saved.", dialog.pane().statusText());

                dialog.pane().setUsed(false);
                dialog.save();
                assertFalse(store.find("grafana").enabled());
                assertEquals("Off", dialog.row("Grafana").stateText());

                assertFalse(dialog.pane().isDirty());
                dialog.pane().setUsed(true);
                assertTrue(dialog.pane().isDirty());
                assertEquals(dialog.row("Grafana").getPreferredSize().width,
                        new ConnectorRow("A very long connector name ".repeat(8), "Custom MCP server",
                                ConnectorPreset.CUSTOM).getPreferredSize().width);
                javax.accessibility.AccessibleAction press =
                        dialog.row("Slack").getAccessibleContext().getAccessibleAction();
                assertEquals(1, press.getAccessibleActionCount());

                for (String named : List.of("GitHub", "Slack", "Jira")) {
                    dialog.select(named);
                    assertTrue(dialog.canSave(), named);
                    assertFalse(dialog.canRemove(), named);
                    assertEquals("", dialog.row(named).stateText());
                }

                dialog.select("Datadog");
                assertEquals("run-dd", dialog.pane().build().command());
                dialog.remove();
                assertNull(store.find("datadog"));
                assertEquals(List.of("Grafana", "GitHub", "Slack", "Jira", "Add custom server"),
                        dialog.rowTitles());
                assertTrue(dialog.row("Add custom server").isSelected());
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void gitHubPresetSendsTheTokenAsABearerHeaderToTheHostedServer() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ConnectorPane pane = new ConnectorPane(null, ConnectorPreset.GITHUB, List.of(), connector -> List.of());
            pane.setVariable("Authorization", "ghp_abc");
            ConnectorConfig built = pane.build();
            assertEquals("github", built.id());
            assertEquals("https://api.githubcopilot.com/mcp/", built.command());
            assertTrue(built.remote());
            assertEquals(Map.of("Authorization", "Bearer ghp_abc"), built.environment());

            ConnectorPane reopened = new ConnectorPane(built, ConnectorPreset.GITHUB, List.of("github"),
                    connector -> List.of());
            assertEquals("ghp_abc", reopened.variable("Authorization"));
            assertEquals(built, reopened.build());
            reopened.setVariable("Authorization", "Bearer ghp_abc");
            assertEquals(built, reopened.build());
            reopened.showTools(List.of(tool("list_issues")), built);
            assertTrue(reopened.statusText().startsWith("Connected. 1 tools"));
        });
    }

    @Test
    void slackPresetSendsTheUserTokenAsABearerHeaderToTheHostedServer() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ConnectorPane pane = new ConnectorPane(null, ConnectorPreset.SLACK, List.of(), connector -> List.of());
            pane.setVariable("Authorization", "xoxp-1");
            ConnectorConfig built = pane.build();
            assertEquals("slack", built.id());
            assertEquals("https://mcp.slack.com/mcp", built.command());
            assertEquals(Map.of("Authorization", "Bearer xoxp-1"), built.environment());
        });
    }

    @Test
    void jiraPresetSendsEmailAndTokenAsBasicCredentialsOrAKeyAlone() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ConnectorPane pane = new ConnectorPane(null, ConnectorPreset.JIRA, List.of(), connector -> List.of());
            assertFalse(pane.isDirty());
            pane.setUser("Authorization", " me@example.com ");
            assertTrue(pane.isDirty());
            assertNull(pane.build(), "an email without a token must not be saved as nothing");
            assertEquals("Enter the token that goes with me@example.com.", pane.statusText());
            pane.setVariable("Authorization", "tok:en");
            ConnectorConfig built = pane.build();
            assertEquals("jira", built.id());
            assertEquals("https://mcp.atlassian.com/v2/mcp", built.command());
            assertEquals(Map.of("Authorization", "Basic " + java.util.Base64.getEncoder().encodeToString(
                    "me@example.com:tok:en".getBytes(java.nio.charset.StandardCharsets.UTF_8))),
                    built.environment());

            ConnectorPane reopened = new ConnectorPane(built, ConnectorPreset.JIRA, List.of("jira"),
                    connector -> List.of());
            assertEquals("me@example.com", reopened.user("Authorization"));
            assertEquals("tok:en", reopened.variable("Authorization"));
            assertEquals(built, reopened.build());

            reopened.setUser("Authorization", "");
            reopened.setVariable("Authorization", "service-key");
            ConnectorConfig key = reopened.build();
            assertEquals(Map.of("Authorization", "Bearer service-key"), key.environment());
            ConnectorPane keyed = new ConnectorPane(key, ConnectorPreset.JIRA, List.of("jira"),
                    connector -> List.of());
            assertEquals("", keyed.user("Authorization"));
            assertEquals("service-key", keyed.variable("Authorization"));
        });
    }

    @Test
    void aUrlServerAcceptsHyphenatedHeaderNamesButACommandDoesNot() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ConnectorPane pane = new ConnectorPane(null, ConnectorPreset.CUSTOM, List.of(), connector -> List.of());
            pane.setCommand("https://example.com/mcp");
            pane.setExtraEnvironment("X-API-Key=abc");
            assertEquals(Map.of("X-API-Key", "abc"), pane.build().environment());
            pane.setCommand("npx some-server");
            assertNull(pane.build());
        });
    }

    @Test
    void aCustomServerCannotTakeANamedConnectorsPlace() {
        assertEquals("github2", ConnectorPane.newId("GitHub", List.of("grafana", "github", "slack", "jira")));
    }

    @Test
    void approvalShowsEveryArgumentInFull() {
        assertTrue(ConnectorApprovalDialog.argumentText(Map.of("title", "p95")).contains("\"title\" : \"p95\""));
        String longText = ConnectorApprovalDialog.argumentText(Map.of("body", "x".repeat(9000) + "END"));
        assertTrue(longText.contains("x".repeat(9000) + "END"));
    }
}
