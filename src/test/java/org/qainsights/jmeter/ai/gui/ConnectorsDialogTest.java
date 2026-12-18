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
    void grafanaPresetBuildsAConnectorWithReadOnlyDefaults() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ConnectorEditDialog dialog = new ConnectorEditDialog(null, null, ConnectorPreset.GRAFANA, List.of(),
                    connector -> List.of());
            try {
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
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void editingKeepsTokensAndDropsAlwaysAllowForUntickedTools() throws Exception {
        ConnectorConfig existing = new ConnectorConfig("grafana", "Grafana", "uvx mcp-grafana",
                Map.of("GRAFANA_URL", "http://g", "GRAFANA_SERVICE_ACCOUNT_TOKEN", "glsa", "EXTRA", "1"), true,
                Set.of("query_prometheus", "update_dashboard"), Set.of("update_dashboard"));
        SwingUtilities.invokeAndWait(() -> {
            ConnectorEditDialog dialog = new ConnectorEditDialog(null, existing, ConnectorPreset.GRAFANA,
                    List.of("grafana"), connector -> List.of());
            try {
                assertEquals(existing, dialog.build());
                dialog.showTools(List.of(tool("query_prometheus"), tool("update_dashboard")), existing);
                dialog.toolBox("update_dashboard").setSelected(false);
                ConnectorConfig built = dialog.build();
                assertEquals(Set.of("query_prometheus"), built.allowedTools());
                assertTrue(built.alwaysAllowed().isEmpty());
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void pointingAConnectorAtAnotherServerForgetsAlwaysAllow() throws Exception {
        ConnectorConfig existing = new ConnectorConfig("x", "X", "run-a", Map.of("URL", "http://a"), true,
                Set.of("update"), Set.of("update"));
        SwingUtilities.invokeAndWait(() -> {
            ConnectorEditDialog dialog = new ConnectorEditDialog(null, existing, ConnectorPreset.CUSTOM,
                    List.of("x"), connector -> List.of());
            try {
                assertEquals(Set.of("update"), dialog.build().alwaysAllowed());
                dialog.setExtraEnvironment("URL=http://b\nEMPTY=");
                ConnectorConfig moved = dialog.build();
                assertEquals(Map.of("URL", "http://b"), moved.environment());
                assertEquals(Set.of("update"), moved.allowedTools());
                assertTrue(moved.alwaysAllowed().isEmpty());
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void customConnectorIdsAreUniqueAndSafe() {
        assertEquals("datadog2", ConnectorEditDialog.newId("Datadog", List.of("datadog")));
        assertEquals("mygrafanaprod", ConnectorEditDialog.newId("My Grafana (prod)", List.of()));
        assertEquals("connector", ConnectorEditDialog.newId("???", List.of()));
    }

    @Test
    void listShowsSavedConnectorsAndTheirState() throws Exception {
        Properties properties = new Properties();
        ConnectorStore store = new ConnectorStore(properties, values -> values.forEach(properties::setProperty));
        store.save(new ConnectorConfig("grafana", "Grafana", "uvx mcp-grafana", Map.of(), true,
                Set.of("a", "b"), Set.of("b")));
        SwingUtilities.invokeAndWait(() -> {
            ConnectorsDialog dialog = new ConnectorsDialog(null, store);
            try {
                assertEquals(1, dialog.connectorCount());
                assertEquals("On, 2 tools, 1 always allowed", ConnectorsDialog.summary(store.find("grafana")));
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void approvalShowsEveryArgumentInFull() {
        assertTrue(ConnectorApprovalDialog.argumentText(Map.of("title", "p95")).contains("\"title\" : \"p95\""));
        String longText = ConnectorApprovalDialog.argumentText(Map.of("body", "x".repeat(9000) + "END"));
        assertTrue(longText.contains("x".repeat(9000) + "END"));
    }
}
