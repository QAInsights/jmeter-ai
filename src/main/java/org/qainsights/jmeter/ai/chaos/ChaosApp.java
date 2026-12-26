package org.qainsights.jmeter.ai.chaos;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Running pods that share a name label, such as {@code app=payment}. */
public record ChaosApp(String key, String value, int pods, List<String> containers) {

    private static final List<String> NAME_LABELS = List.of("app.kubernetes.io/name", "app", "k8s-app", "name");

    public ChaosApp {
        containers = List.copyOf(containers);
    }

    public Map<String, String> labels() {
        return Map.of(key, value);
    }

    @Override
    public String toString() {
        return value + " (" + pods + (pods == 1 ? " pod)" : " pods)");
    }

    static List<ChaosApp> group(JsonNode items) {
        Map<String, ChaosApp> apps = new TreeMap<>();
        for (JsonNode pod : items) {
            JsonNode labels = pod.path("metadata").path("labels");
            for (String key : NAME_LABELS) {
                String value = labels.path(key).asText();
                if (!value.isEmpty()) {
                    List<String> containers = new ArrayList<>();
                    pod.path("spec").path("containers").forEach(c -> containers.add(c.path("name").asText()));
                    apps.merge(value + "\n" + key, new ChaosApp(key, value, 1, containers), ChaosApp::merge);
                    break;
                }
            }
        }
        return List.copyOf(apps.values());
    }

    private static ChaosApp merge(ChaosApp first, ChaosApp second) {
        List<String> containers = new ArrayList<>(first.containers);
        second.containers.stream().filter(name -> !containers.contains(name)).forEach(containers::add);
        return new ChaosApp(first.key, first.value, first.pods + second.pods, containers);
    }
}
