package org.qainsights.jmeter.ai.chaos;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** What a chaos test is going to do, checked against the cluster but not started. */
public record ChaosReview(ChaosLevels levels, List<ChaosExperiment> experiments, List<String> pods,
                          List<String> servers) {

    /**
     * Fails with a message for the user when the test could not run. Blocks on the cluster and the servers.
     *
     * @param servers JMeter servers that send the load, or empty for this machine
     */
    public static ChaosReview check(ChaosMesh mesh, ChaosLevels levels, List<String> servers) {
        ChaosPlan plan = levels.first();
        List<ChaosExperiment> experiments = levels.plans().stream().map(ChaosPlan::experiment).toList();
        if (!servers.isEmpty()) {
            RemoteServers.requireReachable(servers);
        }
        List<String> problems = mesh.problems(plan.context(), plan.target().namespace(), plan.kind());
        if (!problems.isEmpty()) {
            throw new ChaosException(String.join("\n", problems));
        }
        List<String> pods = mesh.matchingPods(plan.context(), plan.target());
        if (pods.isEmpty()) {
            throw new ChaosException("No running pod matches this target.");
        }
        experiments.forEach(mesh::validate);
        return new ChaosReview(levels, experiments, pods, servers);
    }

    public ChaosPlan plan() {
        return levels.first();
    }

    public String yaml() {
        return experiments.stream().map(ChaosExperiment::yaml).collect(Collectors.joining("---\n"));
    }

    /** One line per fact, for the user to check. */
    public List<String> facts(String faultName) {
        ChaosPlan plan = plan();
        List<String> facts = new ArrayList<>(List.of(
                "Cluster: " + plan.context(),
                "Namespace: " + plan.target().namespace(),
                levels.isSearch() ? faultName + ": " + levels.describe() + ", one at a time until the SLA breaks"
                        : "Fault: " + plan.kind().describe(),
                "Hits " + Math.min(plan.target().pods(), pods.size()) + " of these " + pods.size() + ": "
                        + String.join(", ", pods),
                "Timeline: " + plan.warmUp().toSeconds() + " s warm-up, " + plan.baseline().toSeconds()
                        + " s baseline, " + (levels.isSearch() ? "then per level " : "")
                        + plan.fault().toSeconds() + " s fault, " + plan.recovery().toSeconds() + " s recovery"
                        + (levels.isSearch() ? ". Up to " + clock(levels.total().toSeconds()) + " minutes in all" : ""),
                "SLA: p95 up to " + plan.sla().p95Millis() + " ms and errors up to "
                        + ChaosVerdict.percent(plan.sla().maxErrorPercent()) + ", "
                        + plan.sla().scope().toString().toLowerCase(java.util.Locale.ROOT)));
        if (!servers.isEmpty()) {
            facts.add("Load: JMeter " + (servers.size() == 1 ? "server " : "servers ") + String.join(", ", servers)
                    + (servers.size() == 1 ? "" : ". Each runs the full plan, so the load is " + servers.size()
                            + " times what the plan says"));
        }
        if (plan.timeLimit() != null) {
            facts.add("If JMeter crashes, Chaos Mesh ends the fault by itself after " + plan.timeLimit().toSeconds()
                    + " s.");
        }
        return facts;
    }

    /** Minutes and seconds, as in 2:05. */
    public static String clock(long seconds) {
        return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }
}
