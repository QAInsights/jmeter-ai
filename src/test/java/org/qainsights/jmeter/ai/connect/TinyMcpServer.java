package org.qainsights.jmeter.ai.connect;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A dependency-free stdio MCP server started as a real child process by the connector tests. It offers one
 * read tool, one write tool and echoes the {@code TINY_TOKEN} environment variable so tests can prove the
 * configured environment reached the process.
 */
public final class TinyMcpServer {

    private static final Pattern ID = Pattern.compile("\"id\"\\s*:\\s*(\\d+)");

    private TinyMcpServer() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && "fail".equals(args[0])) {
            System.err.println("tiny server refused to start: bad token");
            System.exit(3);
        }
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line;
        while ((line = in.readLine()) != null) {
            Matcher id = ID.matcher(line);
            if (!id.find()) {
                continue;
            }
            String result;
            if (line.contains("\"initialize\"")) {
                result = "{\"protocolVersion\":\"2024-11-05\",\"capabilities\":{},"
                        + "\"serverInfo\":{\"name\":\"tiny\",\"version\":\"1\"}}";
            } else if (line.contains("\"tools/list\"")) {
                result = "{\"tools\":["
                        + "{\"name\":\"query_metrics\",\"description\":\"Query metrics\",\"inputSchema\":"
                        + "{\"type\":\"object\",\"properties\":{\"expr\":{\"type\":\"string\"}},"
                        + "\"required\":[\"expr\"]},\"annotations\":{\"readOnlyHint\":true}},"
                        + "{\"name\":\"purge\",\"description\":\"Purge data\",\"inputSchema\":"
                        + "{\"type\":\"object\",\"properties\":{}},\"annotations\":{\"readOnlyHint\":false}}]}";
            } else {
                result = "{\"content\":[{\"type\":\"text\",\"text\":\"token="
                        + System.getenv("TINY_TOKEN") + "\"}],\"isError\":false}";
            }
            System.out.println("{\"jsonrpc\":\"2.0\",\"id\":" + id.group(1) + ",\"result\":" + result + "}");
            System.out.flush();
        }
    }
}
