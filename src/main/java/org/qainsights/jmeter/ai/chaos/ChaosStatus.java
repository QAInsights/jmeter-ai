package org.qainsights.jmeter.ai.chaos;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Set;
import java.util.TreeSet;

/**
 * What Chaos Mesh reports about an experiment.
 *
 * @param landed       true once every selected target was hit, even if the fault has since ended
 * @param affectedPods pods hit so far
 * @param problem      why the fault has not landed or recovered, or empty
 */
public record ChaosStatus(State state, boolean landed, Set<String> affectedPods, String problem) {

    public enum State {
        /** Not confirmed on every selected pod yet. */
        PENDING,
        INJECTED,
        RECOVERING,
        RECOVERED,
        /** The experiment no longer exists in the cluster. */
        GONE
    }

    public ChaosStatus {
        affectedPods = Set.copyOf(affectedPods);
    }

    static ChaosStatus gone() {
        return new ChaosStatus(State.GONE, false, Set.of(), "");
    }

    ChaosStatus withProblem(String newProblem) {
        return new ChaosStatus(state, landed, affectedPods, newProblem);
    }

    static ChaosStatus parse(JsonNode resource) {
        JsonNode experiment = resource.path("status").path("experiment");
        JsonNode records = experiment.path("containerRecords");
        Set<String> pods = new TreeSet<>();
        boolean landed = !records.isEmpty();
        String problem = "";
        for (JsonNode entry : records) {
            if (entry.path("injectedCount").asInt() > 0) {
                pods.add(podName(entry.path("id").asText()));
            } else {
                landed = false;
            }
            JsonNode events = entry.path("events");
            JsonNode last = events.path(events.size() - 1);
            if ("Failed".equals(last.path("type").asText())) {
                problem = last.path("message").asText();
            }
        }

        State state;
        if ("Stop".equals(experiment.path("desiredPhase").asText())) {
            state = condition(resource, "AllRecovered") ? State.RECOVERED : State.RECOVERING;
        } else {
            state = landed && condition(resource, "AllInjected") ? State.INJECTED : State.PENDING;
        }
        return new ChaosStatus(state, landed, pods, problem);
    }

    private static boolean condition(JsonNode resource, String type) {
        for (JsonNode condition : resource.path("status").path("conditions")) {
            if (type.equals(condition.path("type").asText())) {
                return "True".equals(condition.path("status").asText());
            }
        }
        return false;
    }

    /** Record ids look like {@code namespace/pod} or {@code namespace/pod/container}. */
    private static String podName(String id) {
        String[] parts = id.split("/");
        return parts.length > 1 ? parts[1] : id;
    }
}
