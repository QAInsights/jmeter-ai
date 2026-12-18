package org.qainsights.jmeter.ai.connect;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import org.apache.jmeter.util.JMeterUtils;
import org.qainsights.jmeter.ai.utils.UserPropertiesWriter;

/**
 * Reads and writes connectors as {@code jmeter.ai.connector.*} properties, next to the provider API keys in
 * {@code user.properties}. A removed value is written blank, because the properties writer has no delete.
 */
public final class ConnectorStore {

    /** Persists property values and makes them visible to {@link #ConnectorStore(Properties, Sink)}'s source. */
    @FunctionalInterface
    public interface Sink {
        void write(LinkedHashMap<String, String> values) throws IOException;
    }

    static final String IDS = "jmeter.ai.connectors";
    static final String PREFIX = "jmeter.ai.connector.";
    private static final String NONE = "-";

    private final Properties properties;
    private final Sink sink;

    public ConnectorStore(Properties properties, Sink sink) {
        this.properties = properties;
        this.sink = sink;
    }

    /** The store backed by JMeter's live properties and {@code user.properties}. */
    public static ConnectorStore user() {
        return new ConnectorStore(JMeterUtils.getJMeterProperties(),
                values -> UserPropertiesWriter.apply(UserPropertiesWriter.resolve(), values));
    }

    public List<ConnectorConfig> load() {
        List<ConnectorConfig> connectors = new ArrayList<>();
        if (properties == null) {
            return connectors;
        }
        for (String id : split(properties.getProperty(IDS, ""))) {
            if (!id.matches("[a-z0-9]{1,24}") || connectors.stream().anyMatch(c -> c.id().equals(id))) {
                continue;
            }
            String base = PREFIX + id + ".";
            Map<String, String> environment = new TreeMap<>();
            String envPrefix = base + "env.";
            for (String key : properties.stringPropertyNames()) {
                String value = properties.getProperty(key, "");
                if (key.startsWith(envPrefix) && key.length() > envPrefix.length() && !value.isEmpty()) {
                    environment.put(key.substring(envPrefix.length()), value);
                }
            }
            String tools = properties.getProperty(base + "tools", "").strip();
            connectors.add(new ConnectorConfig(id, properties.getProperty(base + "name", id),
                    properties.getProperty(base + "command", ""), environment,
                    Boolean.parseBoolean(properties.getProperty(base + "enabled", "true")),
                    tools.isEmpty() ? null : split(tools), split(properties.getProperty(base + "always", ""))));
        }
        return connectors;
    }

    public ConnectorConfig find(String id) {
        return load().stream().filter(c -> c.id().equals(id)).findFirst().orElse(null);
    }

    public void save(ConnectorConfig connector) throws IOException {
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        Set<String> ids = new LinkedHashSet<>(split(properties.getProperty(IDS, "")));
        ids.add(connector.id());
        values.put(IDS, String.join(",", ids));
        String base = PREFIX + connector.id() + ".";
        values.put(base + "name", connector.name());
        values.put(base + "command", connector.command());
        values.put(base + "enabled", String.valueOf(connector.enabled()));
        values.put(base + "tools", connector.allowedTools() == null ? ""
                : connector.allowedTools().isEmpty() ? NONE : String.join(",", connector.allowedTools()));
        values.put(base + "always", String.join(",", connector.alwaysAllowed()));
        for (String key : properties.stringPropertyNames()) {
            if (key.startsWith(base + "env.")) {
                values.put(key, "");
            }
        }
        connector.environment().forEach((name, value) -> values.put(base + "env." + name, value));
        sink.write(values);
    }

    public void remove(String id) throws IOException {
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        Set<String> ids = new LinkedHashSet<>(split(properties.getProperty(IDS, "")));
        ids.remove(id);
        values.put(IDS, String.join(",", ids));
        for (String key : properties.stringPropertyNames()) {
            if (key.startsWith(PREFIX + id + ".")) {
                values.put(key, "");
            }
        }
        sink.write(values);
    }

    private static Set<String> split(String list) {
        Set<String> items = new LinkedHashSet<>();
        for (String item : list.split(",")) {
            if (!item.isBlank() && !NONE.equals(item.strip())) {
                items.add(item.strip());
            }
        }
        return items;
    }
}
