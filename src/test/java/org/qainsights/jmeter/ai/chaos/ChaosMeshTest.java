package org.qainsights.jmeter.ai.chaos;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.cli.CliProcessResult;
import org.qainsights.jmeter.ai.cli.CliProviderException;
import static org.junit.jupiter.api.Assertions.*;

class ChaosMeshTest {

    private static final ChaosPolicy ALLOWED = new ChaosPolicy(true, Set.of("shop"), false);
    private static final ChaosFault DELAY = new ChaosFault.NetworkDelay(300);
    private static final ChaosTarget TARGET = new ChaosTarget("shop", Map.of("app", "payment"), 1);
    private static final ChaosExperiment EXPERIMENT =
            new ChaosExperiment("staging", "fault-1", TARGET, DELAY, Duration.ofSeconds(60));

    private final List<String> commands = new ArrayList<>();
    private final List<String> inputs = new ArrayList<>();

    private ChaosMesh mesh(ChaosPolicy policy, Function<String, CliProcessResult> answers) {
        return new ChaosMesh((command, stdin, timeout) -> {
            String line = String.join(" ", command);
            commands.add(line);
            inputs.add(stdin);
            return answers.apply(line);
        }, "kubectl", policy);
    }

    private static CliProcessResult ok(String stdout) {
        return new CliProcessResult(0, stdout, "", false, 1);
    }

    private static CliProcessResult fail(String stdout, String stderr) {
        return new CliProcessResult(1, stdout, stderr, false, 1);
    }

    private static CliProcessResult healthy(String command) {
        return ok(command.contains("api-resources") ? "networkchaos.chaos-mesh.org\npodchaos.chaos-mesh.org\n" : "yes\n");
    }

    @Test
    void problems_isEmptyWhenTheFaultCanRunAndBeCleanedUp() {
        assertEquals(List.of(), mesh(ALLOWED, ChaosMeshTest::healthy).problems("staging", "shop", DELAY));
        assertTrue(commands.stream().anyMatch(c -> c.contains("can-i delete networkchaos.chaos-mesh.org")));
        assertTrue(commands.stream().allMatch(c -> c.startsWith("kubectl --context=staging ")));
    }

    @Test
    void problems_reportsMissingChaosMesh() {
        List<String> problems = mesh(ALLOWED, c -> ok("")).problems("staging", "shop", DELAY);
        assertEquals(List.of("Chaos Mesh is not installed in the cluster 'staging'."), problems);
    }

    @Test
    void problems_reportsEachMissingPermission() {
        List<String> problems = mesh(ALLOWED, c -> c.contains("can-i delete") || c.contains("can-i list pods")
                ? fail("no\n", "") : healthy(c)).problems("staging", "shop", DELAY);
        assertEquals(List.of("Your cluster login cannot delete networkchaos.chaos-mesh.org in 'shop'.",
                "Your cluster login cannot list pods in 'shop'."), problems);
    }

    @Test
    void problems_reportsALoginThatCannotConfirmRecovery() {
        List<String> problems = mesh(ALLOWED, c -> c.contains("can-i list networkchaos")
                || c.contains("can-i watch networkchaos") ? fail("no\n", "") : healthy(c))
                .problems("staging", "shop", DELAY);
        assertEquals(List.of("Your cluster login cannot list networkchaos.chaos-mesh.org in 'shop'.",
                "Your cluster login cannot watch networkchaos.chaos-mesh.org in 'shop'."), problems);
    }

    @Test
    void problems_reportsAnUnreachableCluster() {
        List<String> problems = mesh(ALLOWED, c -> fail("", "connection refused")).problems("staging", "shop", DELAY);
        assertEquals(List.of("Could not reach the cluster 'staging': connection refused"), problems);
    }

    @Test
    void problems_reportsAPermissionCheckThatFailedRatherThanDenied() {
        List<String> problems = mesh(ALLOWED, c -> c.contains("can-i") ? fail("", "Unauthorized") : healthy(c))
                .problems("staging", "shop", DELAY);
        assertEquals(List.of("Could not check cluster permissions: Unauthorized"), problems);
    }

    @Test
    void start_sendsTheYamlTheUserSees() {
        mesh(ALLOWED, c -> ok("")).start(EXPERIMENT);
        assertEquals(1, commands.size());
        assertEquals(EXPERIMENT.yaml(), inputs.get(0));
    }

    @Test
    void start_neverReachesTheClusterWhenThePolicyForbidsIt() {
        ChaosMesh mesh = mesh(new ChaosPolicy(false, Set.of("shop"), false), c -> ok(""));
        assertThrows(ChaosException.class, () -> mesh.start(EXPERIMENT));
        assertEquals(List.of(), commands);
    }

    @Test
    void start_removesAFaultThatMayHaveBeenCreatedBeforeATimeout() {
        ChaosMesh mesh = mesh(ALLOWED, c -> c.contains(" create ") ? CliProcessResult.timeout(1) : ok(""));
        ChaosException e = assertThrows(ChaosException.class, () -> mesh.start(EXPERIMENT));
        assertEquals("Could not start the fault: kubectl did not answer in time", e.getMessage());
        assertTrue(commands.get(1).contains(" delete networkchaos.chaos-mesh.org fault-1 "));
    }

    @Test
    void start_saysTheFaultMayBeActiveWhenThatCleanupAlsoFails() {
        ChaosMesh mesh = mesh(ALLOWED, c -> CliProcessResult.timeout(1));
        ChaosException e = assertThrows(ChaosException.class, () -> mesh.start(EXPERIMENT));
        assertTrue(e.getMessage().contains("the fault may still be active"), e.getMessage());
    }

    @Test
    void stop_waitsForRecoveryAndNeverForcesIt() {
        mesh(ALLOWED, c -> ok("")).stop(EXPERIMENT);
        String command = commands.get(0);
        assertTrue(command.contains("--wait=true --timeout=30s"), command);
        assertFalse(command.contains("--request-timeout"), command);
        assertFalse(command.contains("force"), command);
    }

    @Test
    void stop_worksWhenTheFaultIsNoLongerAllowed() {
        mesh(new ChaosPolicy(false, Set.of(), false), c -> ok("")).stop(EXPERIMENT);
        assertEquals(1, commands.size());
    }

    @Test
    void stop_stillRunsWhenTheCallerWasCancelled() {
        ChaosMesh mesh = mesh(ALLOWED, c -> {
            if (Thread.currentThread().isInterrupted()) {
                throw new CliProviderException("cancelled");
            }
            return ok("");
        });
        Thread.currentThread().interrupt();
        mesh.stop(EXPERIMENT);
        assertTrue(Thread.interrupted(), "the cancellation is kept for the caller");
    }

    @Test
    void exit_removesOnlyFaultsThatAreStillActive() {
        ChaosMesh mesh = mesh(ALLOWED, c -> ok(""));
        ChaosExperiment stopped = ChaosExperiment.create("staging", TARGET, DELAY, Duration.ofSeconds(60));
        mesh.start(EXPERIMENT);
        mesh.start(stopped);
        mesh.stop(stopped);
        commands.clear();
        mesh.requestStopAll();
        assertEquals(1, commands.size());
        assertTrue(commands.get(0).contains("fault-1") && commands.get(0).contains("--wait=false"));
    }

    @Test
    void exit_retriesAFaultWhoseRecoveryWasNotConfirmed() {
        ChaosMesh mesh = mesh(ALLOWED, c -> c.contains("--wait=true") ? fail("", "timed out") : ok(""));
        mesh.start(EXPERIMENT);
        assertThrows(ChaosException.class, () -> mesh.stop(EXPERIMENT));
        commands.clear();
        mesh.requestStopAll();
        assertEquals(1, commands.size());
    }

    @Test
    void status_explainsWhyNothingWasSelected() {
        ChaosMesh mesh = mesh(ALLOWED, c -> ok(c.contains(" events ") ? "no pod is selected"
                : "{\"status\":{\"experiment\":{\"desiredPhase\":\"Run\"}}}"));
        ChaosStatus status = mesh.status(EXPERIMENT);
        assertEquals(ChaosStatus.State.PENDING, status.state());
        assertEquals("no pod is selected", status.problem());
    }

    @Test
    void status_saysWhenTheReasonCannotBeRead() {
        ChaosMesh mesh = mesh(ALLOWED, c -> c.contains(" events ") ? fail("", "events is forbidden")
                : ok("{\"status\":{\"experiment\":{\"desiredPhase\":\"Run\"}}}"));
        assertEquals("The fault has not landed yet, and the reason could not be read: events is forbidden",
                mesh.status(EXPERIMENT).problem());
    }

    @Test
    void status_isGoneWhenTheExperimentWasDeleted() {
        assertEquals(ChaosStatus.State.GONE, mesh(ALLOWED, c -> ok("")).status(EXPERIMENT).state());
    }

    @Test
    void matchingPods_handlesNoneAndSeveral() {
        assertEquals(List.of(), mesh(ALLOWED, c -> ok("")).matchingPods("staging", TARGET));
        assertEquals(List.of("a", "b"), mesh(ALLOWED, c -> ok("a b")).matchingPods("staging", TARGET));
    }

    @Test
    void missingKubectl_isReportedAsAProblem() {
        ChaosMesh mesh = mesh(ALLOWED, c -> {
            throw new CliProviderException("Could not start 'kubectl'.");
        });
        assertEquals(List.of("Could not start 'kubectl'."), mesh.problems("staging", "shop", DELAY));
    }
}
