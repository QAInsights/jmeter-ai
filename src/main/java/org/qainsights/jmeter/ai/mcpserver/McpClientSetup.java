package org.qainsights.jmeter.ai.mcpserver;

/** Ready-to-paste setup for the MCP clients Feather Wand documents. */
public final class McpClientSetup {

    public static final String SERVER_KEY = "feather-wand";

    /** Each client's own page on MCP setup, opened from its tab. */
    public static final String CLAUDE_CODE_GUIDE = "https://code.claude.com/docs/en/mcp";
    public static final String GROK_BUILD_GUIDE = "https://docs.grok.com/build/agents-window/mcp";
    public static final String VS_CODE_GUIDE =
            "https://code.visualstudio.com/docs/agents/reference/mcp-configuration";
    public static final String DEVIN_GUIDE = "https://docs.devin.ai/cli/extensibility/mcp/configuration";
    public static final String CHATGPT_GUIDE = "https://learn.chatgpt.com/docs/extend/mcp";

    private McpClientSetup() {
    }

    /** Claude Code: one command, run in a terminal. */
    public static String claudeCode(String url, String token) {
        return "claude mcp add --transport http " + SERVER_KEY + " " + url
                + " --header \"Authorization: Bearer " + token + "\"";
    }

    /**
     * Grok Build, formerly Cursor: an entry for {@code ~/.cursor/mcp.json} or a project's {@code .cursor/mcp.json}.
     * The new name kept the old folder, and its editor and terminal both read that file. The terminal also has
     * {@code ~/.grok/config.toml} of its own.
     */
    public static String grokBuild(String url, String token) {
        return mcpServers(url, token);
    }

    /**
     * VS Code: an entry for {@code ~/.copilot/mcp-config.json}, which Copilot reads in every workspace. Only the
     * deprecated local agent reads {@code .vscode/mcp.json}, whose key is {@code servers}.
     */
    public static String vsCode(String url, String token) {
        return "{\n"
                + "  \"mcpServers\": {\n"
                + "    \"" + SERVER_KEY + "\": {\n"
                + "      \"type\": \"http\",\n"
                + "      \"url\": \"" + url + "\",\n"
                + "      \"headers\": { \"Authorization\": \"Bearer " + token + "\" },\n"
                + "      \"tools\": [\"*\"]\n"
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

    /**
     * ChatGPT: a block for {@code ~/.codex/config.toml}. The desktop app, the Codex CLI and the Codex IDE
     * extension share that file.
     */
    public static String chatGpt(String url, String token) {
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
