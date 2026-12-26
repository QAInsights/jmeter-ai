package org.qainsights.jmeter.ai.chaos;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

/**
 * Reads the user's own Chaos Mesh experiment. Only its target and fault are kept: the name, duration and
 * pod limit are set by Feather Wand, so a file gets the same time limit and cleanup as a preset. Anything
 * that could reach pods the namespace rules did not approve is refused rather than dropped.
 */
public record ChaosYaml(ChaosTarget target, ChaosFault fault) {

    private static final Set<String> KINDS = Set.of("NetworkChaos", "PodChaos", "StressChaos", "HTTPChaos",
            "IOChaos", "TimeChaos", "DNSChaos");
    private static final Set<String> SELECTOR_KEYS = Set.of("namespaces", "labelSelectors", "podPhaseSelectors");
    private static final Set<String> OWN_KEYS = Set.of("selector", "mode", "value", "duration");

    public static ChaosYaml parse(String text) {
        List<Object> documents = new ArrayList<>();
        try {
            new Yaml(new SafeConstructor(new LoaderOptions())).loadAll(text).forEach(document -> {
                if (document != null) {
                    documents.add(document);
                }
            });
        } catch (YAMLException e) {
            throw new IllegalArgumentException("The file is not valid YAML: " + e.getMessage(), e);
        }
        if (documents.size() != 1) {
            throw new IllegalArgumentException("The file must hold exactly one experiment");
        }
        Map<String, Object> root = map(documents.get(0), "The file");
        String kind = String.valueOf(root.get("kind"));
        if (!(ChaosMesh.API_GROUP + "/v1alpha1").equals(root.get("apiVersion")) || !KINDS.contains(kind)) {
            throw new IllegalArgumentException("Not a supported Chaos Mesh experiment. Supported kinds: "
                    + String.join(", ", KINDS.stream().sorted().toList()));
        }

        Map<String, Object> spec = new LinkedHashMap<>(map(root.get("spec"), "spec"));
        if (spec.containsKey("remoteCluster")) {
            throw new IllegalArgumentException("remoteCluster is not supported: the fault would run in another cluster");
        }
        if (spec.containsKey("target") && !"to".equals(spec.getOrDefault("direction", "to"))) {
            throw new IllegalArgumentException("Only direction 'to' is supported with target: any other direction "
                    + "also affects the target's pods");
        }
        ChaosTarget target = target(map(spec.get("selector"), "selector"), spec);
        OWN_KEYS.forEach(spec::remove);
        return new ChaosYaml(target, new ChaosFault.FromYaml(kind, spec));
    }

    private static ChaosTarget target(Map<String, Object> selector, Map<String, Object> spec) {
        for (String key : selector.keySet()) {
            if (!SELECTOR_KEYS.contains(key)) {
                throw new IllegalArgumentException("selector." + key + " is not supported. Pick pods with one "
                        + "namespace and labelSelectors");
            }
        }
        if (!(selector.get("namespaces") instanceof List<?> namespaces) || namespaces.size() != 1) {
            throw new IllegalArgumentException("selector.namespaces must name exactly one namespace");
        }
        if (!List.of("Running").equals(selector.getOrDefault("podPhaseSelectors", List.of("Running")))) {
            throw new IllegalArgumentException("selector.podPhaseSelectors must be Running: only running pods can be "
                    + "tested");
        }
        Map<String, String> labels = new LinkedHashMap<>();
        map(selector.get("labelSelectors"), "selector.labelSelectors")
                .forEach((key, value) -> labels.put(key, String.valueOf(value)));
        String mode = String.valueOf(spec.get("mode"));
        int pods;
        try {
            pods = switch (mode) {
                case "one" -> 1;
                case "fixed" -> Integer.parseInt(String.valueOf(spec.get("value")));
                default -> throw new IllegalArgumentException(
                        "mode must be 'one' or 'fixed', so the number of pods is known before the test");
            };
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("value must be the number of pods", e);
        }
        return new ChaosTarget(String.valueOf(namespaces.get(0)), labels, pods);
    }

    private static Map<String, Object> map(Object value, String name) {
        if (!(value instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(name + " is missing or is not a block of settings");
        }
        Map<String, Object> copy = new LinkedHashMap<>();
        map.forEach((key, item) -> copy.put(String.valueOf(key), item));
        return copy;
    }
}
