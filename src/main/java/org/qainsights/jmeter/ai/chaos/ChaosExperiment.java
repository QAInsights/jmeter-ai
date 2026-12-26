package org.qainsights.jmeter.ai.chaos;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.Tag;
import org.yaml.snakeyaml.representer.Representer;

/**
 * One fault against one target. The cluster context is part of it, so switching the current
 * kubectl context mid-run cannot redirect a start or a cleanup to another cluster.
 *
 * @param duration how long the fault lasts, or null for faults that are not reversible
 */
public record ChaosExperiment(String context, String name, ChaosTarget target, ChaosFault fault, Duration duration) {

    public static final Duration MAX_DURATION = Duration.ofHours(1);

    public ChaosExperiment {
        if (context == null || context.isBlank()) {
            throw new IllegalArgumentException("A cluster context is needed");
        }
        if (fault.reversible()) {
            if (duration == null || duration.toSeconds() < 1 || duration.compareTo(MAX_DURATION) > 0) {
                throw new IllegalArgumentException("Fault duration must be between 1 second and "
                        + MAX_DURATION.toMinutes() + " minutes");
            }
        } else if (duration != null) {
            throw new IllegalArgumentException("This fault happens once and has no duration");
        }
    }

    public static ChaosExperiment create(String context, ChaosTarget target, ChaosFault fault, Duration duration) {
        String name = "feather-wand-" + UUID.randomUUID().toString().substring(0, 13);
        return new ChaosExperiment(context, name, target, fault, duration);
    }

    /** Fully qualified resource name, such as {@code networkchaos.chaos-mesh.org}. */
    String resource() {
        return resource(fault);
    }

    static String resource(ChaosFault fault) {
        return fault.kind().toLowerCase(Locale.ROOT) + "." + ChaosMesh.API_GROUP;
    }

    /** Exactly what is sent to the cluster. */
    public String yaml() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("name", name);
        metadata.put("namespace", target.namespace());
        metadata.put("labels", Map.of("app.kubernetes.io/managed-by", "feather-wand"));

        Map<String, Object> selector = new LinkedHashMap<>();
        selector.put("namespaces", List.of(target.namespace()));
        selector.put("labelSelectors", target.labels());
        selector.put("podPhaseSelectors", List.of("Running"));

        Map<String, Object> spec = new LinkedHashMap<>(new TreeMap<>(fault.spec()));
        if (duration != null) {
            spec.put("duration", duration.toSeconds() + "s");
        }
        spec.put("mode", "fixed");
        spec.put("value", Integer.toString(target.pods()));
        spec.put("selector", selector);

        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("apiVersion", ChaosMesh.API_GROUP + "/v1alpha1");
        manifest.put("kind", fault.kind());
        manifest.put("metadata", metadata);
        manifest.put("spec", spec);

        DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        return new Yaml(new QuotingRepresenter(options), options).dump(manifest);
    }

    /** Quotes strings that kubectl's YAML parser could read as a number or boolean, such as {@code 12e4}. */
    private static final class QuotingRepresenter extends Representer {
        QuotingRepresenter(DumperOptions options) {
            super(options);
        }

        @Override
        protected Node representScalar(Tag tag, String value, DumperOptions.ScalarStyle style) {
            boolean ambiguous = Tag.STR.equals(tag) && (value.length() == 1 || value.matches("[0-9].*"));
            return super.representScalar(tag, value, ambiguous ? DumperOptions.ScalarStyle.DOUBLE_QUOTED : style);
        }
    }
}
