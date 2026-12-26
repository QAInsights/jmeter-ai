package org.qainsights.jmeter.ai.chaos;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.qainsights.jmeter.ai.chaos.ChaosStatus.State;
import org.qainsights.jmeter.ai.cli.DefaultCliProcessRunner;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Opt-in test against a real, disposable Chaos Mesh cluster. It needs {@code kubectl} on the PATH,
 * and two {@code app=payment} pods, with a container named {@code web}, in the namespace
 * {@code shop}, served over HTTP at {@code chaos.url}. It injects faults into them.
 * <pre>
 * mvn -Dtest=ChaosMeshIntegrationTest -Dchaos.integration=true -Dchaos.url=http://localhost:30080 test
 * </pre>
 */
@EnabledIfSystemProperty(named = "chaos.integration", matches = "true")
class ChaosMeshIntegrationTest {

    private final ChaosMesh mesh = new ChaosMesh(new DefaultCliProcessRunner(), "kubectl",
            new ChaosPolicy(true, Set.of("shop"), false));
    private final String context = mesh.currentContext();
    private ChaosExperiment experiment;

    /** The first request also pays for loading the HTTP client. */
    @BeforeAll
    static void warmUp() throws Exception {
        requestMillis();
    }

    @AfterEach
    void cleanUp() {
        if (experiment != null) {
            mesh.stop(experiment);
        }
    }

    @Test
    void delay_slowsRequestsUntilItIsStopped() throws Exception {
        experiment = experiment("payment", 2, new ChaosFault.NetworkDelay(300), 60);
        assertEquals(List.of(), mesh.problems(context, "shop", experiment.fault()));
        assertEquals(2, mesh.matchingPods(context, experiment.target()).size());
        mesh.validate(experiment);
        assertEquals(State.GONE, mesh.status(experiment).state(), "validating must not start the fault");
        assertTrue(requestMillis() < 200);

        mesh.start(experiment);
        assertEquals(2, await(s -> s.state() == State.INJECTED).affectedPods().size());
        assertTrue(requestMillis() >= 300);

        mesh.stop(experiment);
        assertEquals(State.GONE, mesh.status(experiment).state());
        assertTrue(requestMillis() < 200);
        mesh.stop(experiment);
    }

    @Test
    void fault_endsByItselfAtItsTimeLimit() throws Exception {
        experiment = experiment("payment", 2, new ChaosFault.NetworkDelay(300), 5);
        mesh.start(experiment);
        assertTrue(await(s -> s.state() == State.RECOVERED).landed());
        assertTrue(requestMillis() < 200);
    }

    @Test
    void everyOtherFault_lands() throws Exception {
        for (ChaosFault fault : List.of(new ChaosFault.PacketLoss(30), new ChaosFault.CpuStress(1, 50, List.of("web")),
                new ChaosFault.PodFailure(), new ChaosFault.PodKill())) {
            assertEquals(List.of(), mesh.problems(context, "shop", fault));
            experiment = experiment("payment", 1, fault, 60);
            mesh.start(experiment);
            assertEquals(1, await(ChaosStatus::landed).affectedPods().size(), fault.toString());
            mesh.stop(experiment);
        }
    }

    @Test
    void noMatchingPod_neverLandsAndSaysWhy() throws Exception {
        experiment = experiment("nothing-here", 1, new ChaosFault.NetworkDelay(300), 60);
        assertEquals(List.of(), mesh.matchingPods(context, experiment.target()));
        mesh.start(experiment);
        ChaosStatus status = await(s -> !s.problem().isEmpty());
        assertFalse(status.landed());
        assertTrue(status.problem().contains("no pod is selected"), status.problem());
    }

    private ChaosExperiment experiment(String app, int pods, ChaosFault fault, int seconds) {
        return ChaosExperiment.create(context, new ChaosTarget("shop", Map.of("app", app), pods), fault,
                fault.reversible() ? Duration.ofSeconds(seconds) : null);
    }

    private ChaosStatus await(Predicate<ChaosStatus> condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        ChaosStatus status;
        do {
            status = mesh.status(experiment);
            if (condition.test(status)) {
                return status;
            }
            Thread.sleep(300);
        } while (System.nanoTime() < deadline);
        return fail("Timed out at " + status);
    }

    private static long requestMillis() throws Exception {
        var request = HttpRequest.newBuilder(URI.create(System.getProperty("chaos.url"))).build();
        long start = System.nanoTime();
        HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding());
        return Duration.ofNanos(System.nanoTime() - start).toMillis();
    }
}
