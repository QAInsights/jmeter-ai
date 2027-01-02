package org.qainsights.jmeter.ai.mcpserver;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class McpClientSetupTest {

    private static final String URL = "http://127.0.0.1:7397/mcp";
    private static final String TOKEN = "f".repeat(64);

    @Test
    void claudeCodeCommand() {
        assertEquals("claude mcp add --transport http feather-wand " + URL
                + " --header \"Authorization: Bearer " + TOKEN + "\"", McpClientSetup.claudeCode(URL, TOKEN));
    }

    @Test
    void grokBuildJsonIsValid() throws Exception {
        JsonNode server = new ObjectMapper().readTree(McpClientSetup.grokBuild(URL, TOKEN))
                .path("mcpServers").path("feather-wand");
        assertEquals(URL, server.path("url").asText());
        assertEquals("Bearer " + TOKEN, server.path("headers").path("Authorization").asText());
    }

    @Test
    void vsCodeJsonIsValid() throws Exception {
        JsonNode server = new ObjectMapper().readTree(McpClientSetup.vsCode(URL, TOKEN))
                .path("mcpServers").path("feather-wand");
        assertEquals("http", server.path("type").asText());
        assertEquals("*", server.path("tools").path(0).asText());
        assertEquals(URL, server.path("url").asText());
        assertEquals("Bearer " + TOKEN, server.path("headers").path("Authorization").asText());
    }

    @Test
    void devinJsonIsValid() throws Exception {
        JsonNode server = new ObjectMapper().readTree(McpClientSetup.devin(URL, TOKEN))
                .path("mcpServers").path("feather-wand");
        assertEquals(URL, server.path("url").asText());
        assertEquals("Bearer " + TOKEN, server.path("headers").path("Authorization").asText());
    }

    @Test
    void devinFileFollowsTheOperatingSystem() {
        assertEquals("%APPDATA%\\devin\\mcp_config.json", McpClientSetup.devinFile("Windows 11"));
        assertEquals("~/.config/devin/mcp_config.json", McpClientSetup.devinFile("Mac OS X"));
        assertEquals("~/.config/devin/mcp_config.json", McpClientSetup.devinFile("Linux"));
    }

    @Test
    void chatGptToml() {
        assertEquals("[mcp_servers.feather-wand]\nurl = \"" + URL + "\"\n"
                + "http_headers = { \"Authorization\" = \"Bearer " + TOKEN + "\" }",
                McpClientSetup.chatGpt(URL, TOKEN));
    }
}
