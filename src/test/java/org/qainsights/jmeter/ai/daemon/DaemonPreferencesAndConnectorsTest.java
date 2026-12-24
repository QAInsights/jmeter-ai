package org.qainsights.jmeter.ai.daemon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.service.prompts.PromptLibrary;

class DaemonPreferencesAndConnectorsTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @BeforeAll
    static void init() throws Exception {
        Path jmeterHome = Path.of("/tmp/apache-jmeter-5.6.3");
        HeadlessJMeterBootstrap.initialize(Files.isDirectory(jmeterHome) ? jmeterHome : null, null);
    }

    @Test
    void connectorsCrudPreservesMaskedSecretsAndRemovesCleanly(@TempDir Path tmp) throws Exception {
        Path props = tmp.resolve("user.properties");
        Files.writeString(props, "");
        DaemonPreferencesAndConnectors facade = new DaemonPreferencesAndConnectors(props, tmp.resolve("qr.json"));

        ObjectNode initial = facade.listConnectorsJson();
        assertTrue(initial.path("presets").size() >= 5, "Expected Grafana, GitHub, Slack, Jira, and Custom presets");

        ObjectNode saveReq = JSON.createObjectNode();
        saveReq.put("id", "grafana");
        saveReq.put("name", "Grafana");
        saveReq.put("command", "uvx mcp-grafana");
        saveReq.put("enabled", true);
        ObjectNode env = saveReq.putObject("environment");
        env.put("GRAFANA_URL", "http://localhost:3000");
        env.put("GRAFANA_SERVICE_ACCOUNT_TOKEN", "glsa_super_secret");

        ObjectNode saved = facade.saveConnector(saveReq);
        assertEquals("grafana", saved.path("savedId").asText());
        JsonNode grafana = saved.path("connectors").get(0);
        assertEquals("http://localhost:3000", grafana.path("environment").path("GRAFANA_URL").asText());
        assertEquals("__KEEP_SECRET__", grafana.path("environment").path("GRAFANA_SERVICE_ACCOUNT_TOKEN").asText());

        // Re-saving with __KEEP_SECRET__ preserves the original token on disk
        ObjectNode updateReq = saveReq.deepCopy();
        ((ObjectNode) updateReq.get("environment")).put("GRAFANA_SERVICE_ACCOUNT_TOKEN", "__KEEP_SECRET__");
        ((ObjectNode) updateReq.get("environment")).put("GRAFANA_URL", "https://grafana.internal");
        facade.saveConnector(updateReq);
        var loaded = facade.connectorStore().find("grafana");
        assertEquals("glsa_super_secret", loaded.environment().get("GRAFANA_SERVICE_ACCOUNT_TOKEN"));
        assertEquals("https://grafana.internal", loaded.environment().get("GRAFANA_URL"));

        ObjectNode removed = facade.removeConnector("grafana");
        assertEquals("grafana", removed.path("removedId").asText());
        assertEquals(0, removed.path("connectors").size());
    }

    @Test
    void settingsPersistAndValidateValues(@TempDir Path tmp) throws Exception {
        Path props = tmp.resolve("user.properties");
        Files.writeString(props, "");
        DaemonPreferencesAndConnectors facade = new DaemonPreferencesAndConnectors(props, tmp.resolve("qr.json"));

        ObjectNode req = JSON.createObjectNode();
        req.put("streamingEnabled", false);
        req.put("defaultReviewMode", "auto-edits");
        req.put("reduceMotion", true);
        req.put("messageDelivery", "steer");
        ObjectNode res = facade.saveSettings(req);
        assertFalse(res.path("streamingEnabled").asBoolean());
        assertEquals("auto-edits", res.path("defaultReviewMode").asText());
        assertTrue(res.path("reduceMotion").asBoolean());
        assertEquals("steer", res.path("messageDelivery").asText());

        ObjectNode bad = JSON.createObjectNode();
        bad.put("defaultReviewMode", "invalid-mode");
        assertThrows(IllegalArgumentException.class, () -> facade.saveSettings(bad));
    }

    @Test
    void quickRepliesSaveAndReloadWithSendImmediatelyFlag(@TempDir Path tmp) throws Exception {
        Path props = tmp.resolve("user.properties");
        Files.writeString(props, "");
        Path qrPath = tmp.resolve("quick-replies.json");
        DaemonPreferencesAndConnectors facade = new DaemonPreferencesAndConnectors(props, qrPath);

        ObjectNode defaults = facade.getQuickRepliesJson();
        assertEquals(7, defaults.path("replies").size());
        assertTrue(defaults.path("sendImmediately").asBoolean());

        ObjectNode saveReq = JSON.createObjectNode();
        saveReq.put("sendImmediately", false);
        var arr = saveReq.putArray("replies");
        ObjectNode item = arr.addObject();
        item.put("symbol", "CHART");
        item.put("label", "P95 Check");
        item.put("message", "Compare p95 latency across samplers.");

        ObjectNode updated = facade.saveQuickReplies(saveReq);
        assertFalse(updated.path("sendImmediately").asBoolean());
        assertEquals(1, updated.path("replies").size());
        assertEquals("P95 Check", updated.path("replies").get(0).path("label").asText());
    }

    @Test
    void promptLibraryCrudAndBuiltinProtection(@TempDir Path tmp) throws Exception {
        String prev = System.getProperty(PromptLibrary.PATH_PROPERTY);
        System.setProperty(PromptLibrary.PATH_PROPERTY, tmp.resolve("prompts.json").toString());
        try {
            Path props = tmp.resolve("user.properties");
            Files.writeString(props, "");
            DaemonPreferencesAndConnectors facade = new DaemonPreferencesAndConnectors(props, tmp.resolve("qr.json"));

            ObjectNode saveReq = JSON.createObjectNode();
            saveReq.put("name", "Custom Latency Audit");
            saveReq.put("body", "Audit tail latency spikes.");
            ObjectNode afterSave = facade.savePrompt(saveReq);
            boolean found = false;
            for (JsonNode p : afterSave.path("prompts")) {
                if ("Custom Latency Audit".equals(p.path("name").asText())) {
                    found = true;
                }
            }
            assertTrue(found);

            ObjectNode afterDelete = facade.deletePrompt("Custom Latency Audit");
            boolean stillThere = false;
            for (JsonNode p : afterDelete.path("prompts")) {
                if ("Custom Latency Audit".equals(p.path("name").asText())) {
                    stillThere = true;
                }
            }
            assertFalse(stillThere);

            assertThrows(IllegalArgumentException.class, () -> facade.deletePrompt("Analyze results"));
        } finally {
            if (prev == null) {
                System.clearProperty(PromptLibrary.PATH_PROPERTY);
            } else {
                System.setProperty(PromptLibrary.PATH_PROPERTY, prev);
            }
        }
    }

    @Test
    void connectorCreateRejectsExistingAndReservedPresetIds(@TempDir Path tmp) throws Exception {
        Path props = tmp.resolve("user.properties");
        Files.writeString(props, "");
        DaemonPreferencesAndConnectors facade = new DaemonPreferencesAndConnectors(props, tmp.resolve("qr.json"));

        ObjectNode reserved = JSON.createObjectNode();
        reserved.put("id", "grafana");
        reserved.put("name", "My Grafana");
        reserved.put("command", "uvx mcp-grafana");
        reserved.put("create", true);
        assertThrows(IllegalArgumentException.class, () -> facade.saveConnector(reserved));

        ObjectNode custom = JSON.createObjectNode();
        custom.put("id", "datadog");
        custom.put("name", "Datadog");
        custom.put("command", "npx @datadog/mcp");
        custom.put("create", true);
        facade.saveConnector(custom);
        try {
            ObjectNode duplicate = JSON.createObjectNode();
            duplicate.put("id", "DataDog");
            duplicate.put("name", "Datadog 2");
            duplicate.put("command", "npx other-mcp");
            duplicate.put("create", true);
            assertThrows(IllegalArgumentException.class, () -> facade.saveConnector(duplicate));
        } finally {
            facade.removeConnector("datadog");
        }
    }

    @Test
    void promptUniquenessAndSpecialCharacterDeletion(@TempDir Path tmp) throws Exception {
        String prev = System.getProperty(PromptLibrary.PATH_PROPERTY);
        System.setProperty(PromptLibrary.PATH_PROPERTY, tmp.resolve("prompts-special.json").toString());
        try {
            Path props = tmp.resolve("user.properties");
            Files.writeString(props, "");
            DaemonPreferencesAndConnectors facade = new DaemonPreferencesAndConnectors(props, tmp.resolve("qr.json"));

            for (String name : new String[]{"A+B", "A B", "100% check", ".", ".."}) {
                ObjectNode req = JSON.createObjectNode();
                req.put("name", name);
                req.put("body", "Body for " + name);
                facade.savePrompt(req);
            }

            // Creating a duplicate name must fail
            ObjectNode dupCreate = JSON.createObjectNode();
            dupCreate.put("name", "A+B");
            dupCreate.put("body", "Overwrite attempt");
            assertThrows(IllegalArgumentException.class, () -> facade.savePrompt(dupCreate));

            // Renaming onto another existing name must fail
            ObjectNode dupRename = JSON.createObjectNode();
            dupRename.put("name", "A B");
            dupRename.put("originalName", "A+B");
            dupRename.put("body", "Rename collision");
            assertThrows(IllegalArgumentException.class, () -> facade.savePrompt(dupRename));

            // In-place edit (same originalName) must succeed
            ObjectNode editSame = JSON.createObjectNode();
            editSame.put("name", "A+B");
            editSame.put("originalName", "A+B");
            editSame.put("body", "Updated body for A+B");
            facade.savePrompt(editSame);

            // Deleting A+B must remove only A+B and keep A B intact
            ObjectNode afterDeletePlus = facade.deletePrompt("A+B");
            boolean hasPlus = false;
            boolean hasSpace = false;
            for (JsonNode p : afterDeletePlus.path("prompts")) {
                if ("A+B".equals(p.path("name").asText())) {
                    hasPlus = true;
                }
                if ("A B".equals(p.path("name").asText())) {
                    hasSpace = true;
                }
            }
            assertFalse(hasPlus);
            assertTrue(hasSpace);

            // Special dot and percent names delete cleanly
            facade.deletePrompt("100% check");
            facade.deletePrompt(".");
            facade.deletePrompt("..");
        } finally {
            if (prev == null) {
                System.clearProperty(PromptLibrary.PATH_PROPERTY);
            } else {
                System.setProperty(PromptLibrary.PATH_PROPERTY, prev);
            }
        }
    }
}
