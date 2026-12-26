package org.qainsights.jmeter.ai.chaos;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Up to {@code pods} running pods in one namespace that carry all of {@code labels}. */
public record ChaosTarget(String namespace, Map<String, String> labels, int pods) {

    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?");
    private static final String NAME = "[A-Za-z0-9]([A-Za-z0-9._-]{0,61}[A-Za-z0-9])?";
    private static final Pattern LABEL_KEY = Pattern.compile("([a-z0-9]([a-z0-9.-]{0,251}[a-z0-9])?/)?" + NAME);
    private static final Pattern LABEL_VALUE = Pattern.compile(NAME);

    public ChaosTarget {
        if (namespace == null || !NAMESPACE.matcher(namespace).matches()) {
            throw new IllegalArgumentException("Not a valid namespace: " + namespace);
        }
        // An empty selector would match every pod in the namespace.
        if (labels == null || labels.isEmpty()) {
            throw new IllegalArgumentException("At least one label is needed to pick the pods");
        }
        labels.forEach((key, value) -> {
            if (!LABEL_KEY.matcher(key).matches() || !LABEL_VALUE.matcher(value).matches()) {
                throw new IllegalArgumentException("Not a valid label: " + key + "=" + value);
            }
        });
        if (pods < 1) {
            throw new IllegalArgumentException("At least one pod must be targeted");
        }
        labels = Collections.unmodifiableMap(new TreeMap<>(labels));
    }

    String selector() {
        return labels.entrySet().stream()
                .map(label -> label.getKey() + "=" + label.getValue())
                .collect(Collectors.joining(","));
    }
}
