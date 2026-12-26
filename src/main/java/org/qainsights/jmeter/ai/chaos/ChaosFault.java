package org.qainsights.jmeter.ai.chaos;

import java.util.List;
import java.util.Map;

/** A fault Chaos Mesh can inject into a set of pods. */
public sealed interface ChaosFault {

    /** Kubernetes kind of the experiment, such as {@code NetworkChaos}. */
    String kind();

    /** The part of the experiment's {@code spec} that is specific to this fault. */
    Map<String, Object> spec();

    /** The fault in a few words, such as "300 ms network delay". */
    String describe();

    /** How strong the fault is, such as "300 ms"; the whole description when it has no strength. */
    default String level() {
        return describe();
    }

    /** False for one-shot faults, which cannot be timed, paused or undone. */
    default boolean reversible() {
        return true;
    }

    record NetworkDelay(int millis) implements ChaosFault {
        public NetworkDelay {
            requireRange("Delay", millis, 1, 60_000, "ms");
        }

        @Override
        public String describe() {
            return level() + " network delay";
        }

        @Override
        public String level() {
            return millis + " ms";
        }

        @Override
        public String kind() {
            return "NetworkChaos";
        }

        @Override
        public Map<String, Object> spec() {
            return Map.of("action", "delay", "delay", Map.of("latency", millis + "ms"));
        }
    }

    record PacketLoss(int percent) implements ChaosFault {
        public PacketLoss {
            requireRange("Packet loss", percent, 1, 100, "%");
        }

        @Override
        public String describe() {
            return level() + " packet loss";
        }

        @Override
        public String level() {
            return percent + "%";
        }

        @Override
        public String kind() {
            return "NetworkChaos";
        }

        @Override
        public Map<String, Object> spec() {
            return Map.of("action", "loss", "loss", Map.of("loss", Integer.toString(percent)));
        }
    }

    /**
     * Keeps {@code workers} CPU cores busy at {@code percent} in the named containers of each pod.
     * Containers must be named: by default Chaos Mesh stresses only the first, which may be a sidecar.
     */
    record CpuStress(int workers, int percent, List<String> containers) implements ChaosFault {
        public CpuStress {
            if (containers == null || containers.isEmpty()) {
                throw new IllegalArgumentException("At least one container must be named for CPU stress");
            }
            containers = List.copyOf(containers);
            requireRange("CPU workers", workers, 1, 64, "");
            requireRange("CPU load", percent, 1, 100, "%");
        }

        @Override
        public String describe() {
            return level() + " CPU load on " + workers + (workers == 1 ? " core" : " cores");
        }

        @Override
        public String level() {
            return percent + "%";
        }

        @Override
        public String kind() {
            return "StressChaos";
        }

        @Override
        public Map<String, Object> spec() {
            return Map.of("containerNames", containers,
                    "stressors", Map.of("cpu", Map.of("workers", workers, "load", percent)));
        }
    }

    /** Makes pods unavailable until the experiment ends. */
    record PodFailure() implements ChaosFault {
        @Override
        public String describe() {
            return "Pod failure";
        }

        @Override
        public String kind() {
            return "PodChaos";
        }

        @Override
        public Map<String, Object> spec() {
            return Map.of("action", "pod-failure");
        }
    }

    record PodKill() implements ChaosFault {
        @Override
        public String describe() {
            return "Pod kill";
        }

        @Override
        public String kind() {
            return "PodChaos";
        }

        @Override
        public Map<String, Object> spec() {
            return Map.of("action", "pod-kill");
        }

        @Override
        public boolean reversible() {
            return false;
        }
    }

    /** Any other supported fault, taken from the user's own experiment by {@link ChaosYaml}. */
    record FromYaml(String kind, Map<String, Object> spec) implements ChaosFault {
        public FromYaml {
            spec = Map.copyOf(spec);
        }

        @Override
        public String describe() {
            Object action = spec.get("action");
            return kind + (action == null ? "" : " " + action) + " from a YAML file";
        }

        @Override
        public boolean reversible() {
            return !String.valueOf(spec.get("action")).endsWith("-kill");
        }
    }

    private static void requireRange(String name, int value, int min, int max, String unit) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " must be between " + min + " and " + max + unit);
        }
    }
}
