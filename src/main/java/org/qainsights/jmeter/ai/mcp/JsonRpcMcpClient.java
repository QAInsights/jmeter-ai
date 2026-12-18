package org.qainsights.jmeter.ai.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.slf4j.LoggerFactory;

/** The MCP calls every transport shares; a subclass only sends and receives JSON-RPC messages. */
abstract class JsonRpcMcpClient implements McpClient {

    /** Protocol revision this client implements. Servers may negotiate a different one. */
    static final String PROTOCOL_VERSION = "2025-06-18";

    static final String CLIENT_NAME = "feather-wand";
    static final String CLIENT_VERSION = "1.0.0";

    protected final ObjectMapper mapper = new ObjectMapper();

    /**
     * Sends a request and blocks until the matching response arrives.
     *
     * @return the {@code result} object
     * @throws McpException on timeout, transport failure, or a JSON-RPC error response
     */
    protected abstract JsonNode request(String method, JsonNode params);

    /** Called with the agreed protocol revision before any further message is sent. */
    protected void negotiated(String protocolVersion) {
    }

    /** Sends a notification, which carries no id and expects no response. */
    protected abstract void notifyServer(String method, JsonNode params);

    @Override
    public String initialize() {
        ObjectNode params = mapper.createObjectNode();
        params.put("protocolVersion", PROTOCOL_VERSION);
        params.set("capabilities", mapper.createObjectNode());
        ObjectNode clientInfo = params.putObject("clientInfo");
        clientInfo.put("name", CLIENT_NAME);
        clientInfo.put("version", CLIENT_VERSION);

        JsonNode result = request("initialize", params);

        String negotiated = result.path("protocolVersion").asText(PROTOCOL_VERSION);
        negotiated(negotiated);

        // Per spec the server is not ready for requests until it receives this notification.
        notifyServer("notifications/initialized", mapper.createObjectNode());

        LoggerFactory.getLogger(getClass()).info("MCP session initialised with {} (protocol {})",
                result.path("serverInfo").path("name").asText("unknown server"), negotiated);
        return negotiated;
    }

    @Override
    public List<McpTool> listTools() {
        List<McpTool> tools = new ArrayList<>();
        String cursor = null;
        do {
            ObjectNode params = mapper.createObjectNode();
            if (cursor != null) {
                params.put("cursor", cursor);
            }
            JsonNode result = request("tools/list", params);
            for (JsonNode tool : result.path("tools")) {
                tools.add(new McpTool(
                        tool.path("name").asText(),
                        tool.path("description").asText(""),
                        tool.get("inputSchema"),
                        tool.path("annotations").path("readOnlyHint").isBoolean()
                                ? tool.path("annotations").path("readOnlyHint").asBoolean() : null));
            }
            JsonNode next = result.get("nextCursor");
            cursor = next == null || next.isNull() ? null : next.asText();
        } while (cursor != null && !cursor.isEmpty());
        return Collections.unmodifiableList(tools);
    }

    @Override
    public McpToolResult callTool(String name, Map<String, Object> arguments) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Tool name must not be blank");
        }
        ObjectNode params = mapper.createObjectNode();
        params.put("name", name);
        params.set("arguments", arguments == null
                ? mapper.createObjectNode()
                : mapper.valueToTree(arguments));

        JsonNode result = request("tools/call", params);
        return new McpToolResult(result.path("isError").asBoolean(false), flattenContent(result));
    }

    /**
     * Concatenates the text parts of an MCP content array. Non-text parts (images, audio,
     * embedded resources) are summarised by type rather than dropped silently, so a model
     * seeing an empty result knows something was returned that we cannot render.
     */
    private static String flattenContent(JsonNode result) {
        JsonNode content = result.path("content");
        if (!content.isArray() || content.isEmpty()) {
            JsonNode structured = result.path("structuredContent");
            return structured.isMissingNode() || structured.isNull() ? "" : structured.toString();
        }
        StringBuilder text = new StringBuilder();
        for (JsonNode part : content) {
            String type = part.path("type").asText("");
            if ("text".equals(type)) {
                if (text.length() > 0) {
                    text.append('\n');
                }
                text.append(part.path("text").asText(""));
            } else if (!type.isEmpty()) {
                if (text.length() > 0) {
                    text.append('\n');
                }
                text.append('[').append(type).append(" content omitted]");
            }
        }
        return text.toString();
    }
}
