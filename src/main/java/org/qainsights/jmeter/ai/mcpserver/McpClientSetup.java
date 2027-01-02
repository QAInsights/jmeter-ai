package org.qainsights.jmeter.ai.mcpserver;

/** Ready-to-paste setup for the MCP clients Feather Wand documents. */
public final class McpClientSetup {

    public static final String SERVER_KEY = "feather-wand";

    private McpClientSetup() {
    }

    /** Claude Code: one command, run in a terminal. */
    public static String claudeCode(String url, String token) {
        return "claude mcp add --transport http " + SERVER_KEY + " " + url
                + " --header \"Authorization: Bearer " + token + "\"";
    }

    /**
     * Grok Build, formerly Cursor: an entry for {@code ~/.cursor/mcp.json} or a project's {@code .cursor/mcp.json}.
     * The new name kept the old folder, and its editor and terminal both read it.
     */
    public static String grokBuild(String url, String token) {
        return mcpServers(url, token);
    }

    /** VS Code: an entry for {@code .vscode/mcp.json} or user MCP settings. */
    public static String vsCode(String url, String token) {
        return "{\n"
                + "  \"servers\": {\n"
                + "    \"" + SERVER_KEY + "\": {\n"
                + "      \"type\": \"http\",\n"
                + "      \"url\": \"" + url + "\",\n"
                + "      \"headers\": { \"Authorization\": \"Bearer " + token + "\" }\n"
                + "    }\n"
                + "  }\n"
                + "}";
    }

    /** Where Devin, formerly Windsurf, keeps its MCP servers on this operating system. */
    public static String devinFile(String osName) {
        return osName != null && osName.startsWith("Windows")
                ? "%APPDATA%\\devin\\mcp_config.json" : "~/.config/devin/mcp_config.json";
    }

    /** Devin: an entry for {@link #devinFile}. Its local agent reads {@code url} only, not {@code serverUrl}. */
    public static String devin(String url, String token) {
        return mcpServers(url, token);
    }

    /** Codex: a block for {@code ~/.codex/config.toml}. */
    public static String codex(String url, String token) {
        return "[mcp_servers." + SERVER_KEY + "]\n"
                + "url = \"" + url + "\"\n"
                + "http_headers = { \"Authorization\" = \"Bearer " + token + "\" }";
    }

    private static String mcpServers(String url, String token) {
        return "{\n"
                + "  \"mcpServers\": {\n"
                + "    \"" + SERVER_KEY + "\": {\n"
                + "      \"url\": \"" + url + "\",\n"
                + "      \"headers\": { \"Authorization\": \"Bearer " + token + "\" }\n"
                + "    }\n"
                + "  }\n"
                + "}";
    }
}
