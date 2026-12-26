package org.qainsights.jmeter.ai.chaos;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.qainsights.jmeter.ai.chaos.ChaosStatus.State;
import static org.junit.jupiter.api.Assertions.*;

class ChaosModelTest {

    private static final ChaosTarget TARGET = new ChaosTarget("shop", Map.of("app", "payment", "rev", "12e4"), 2);

    @Test
    void yaml_isACompleteExperiment() {
        var experiment = new ChaosExperiment("staging", "fault-1", TARGET, new ChaosFault.PacketLoss(30),
                Duration.ofMinutes(2));
        assertEquals("""
                apiVersion: chaos-mesh.org/v1alpha1
                kind: NetworkChaos
                metadata:
                  name: fault-1
                  namespace: shop
                  labels:
                    app.kubernetes.io/managed-by: feather-wand
                spec:
                  action: loss
                  loss:
                    loss: "30"
                  duration: "120s"
                  mode: fixed
                  value: "2"
                  selector:
                    namespaces:
                    - shop
                    labelSelectors:
                      app: payment
                      rev: "12e4"
                    podPhaseSelectors:
                    - Running
                """, experiment.yaml());
    }

    @Test
    void cpuStress_namesTheContainersItHits() {
        assertThrows(IllegalArgumentException.class, () -> new ChaosFault.CpuStress(1, 50, List.of()));
        String yaml = ChaosExperiment.create("c", TARGET, new ChaosFault.CpuStress(1, 50, List.of("app", "proxy")),
                Duration.ofSeconds(5)).yaml();
        assertTrue(yaml.contains("  containerNames:\n  - app\n  - proxy\n"), yaml);
    }

    @Test
    void duration_isRequiredForFaultsThatLastAndRefusedForPodKill() {
        var delay = new ChaosFault.NetworkDelay(100);
        for (Duration bad : new Duration[]{null, Duration.ZERO, Duration.ofMinutes(61)}) {
            assertThrows(IllegalArgumentException.class, () -> ChaosExperiment.create("c", TARGET, delay, bad));
        }
        var kill = new ChaosFault.PodKill();
        assertThrows(IllegalArgumentException.class,
                () -> ChaosExperiment.create("c", TARGET, kill, Duration.ofSeconds(5)));
        assertFalse(ChaosExperiment.create("c", TARGET, kill, null).yaml().contains("duration"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "--all-namespaces", "Shop", "a b"})
    void target_refusesBadNamespaces(String namespace) {
        assertThrows(IllegalArgumentException.class, () -> new ChaosTarget(namespace, Map.of("app", "a"), 1));
    }

    @Test
    void target_refusesSelectorsThatWouldMatchTooMuch() {
        assertThrows(IllegalArgumentException.class, () -> new ChaosTarget("shop", Map.of(), 1));
        assertThrows(IllegalArgumentException.class, () -> new ChaosTarget("shop", Map.of("app", "a,b!=c"), 1));
        assertThrows(IllegalArgumentException.class, () -> new ChaosTarget("shop", Map.of("app", "a"), 0));
        assertEquals("app.kubernetes.io/name=pay",
                new ChaosTarget("shop", Map.of("app.kubernetes.io/name", "pay"), 1).selector());
    }

    @ParameterizedTest
    @CsvSource({"shop-prod,true", "prod1,true", "arn:aws:eks:us-east-1:1:cluster/production,true", "PRD-eu,true",
            "live,true", "pre-prod,true", "non-prod,false", "nonprod,false", "staging,false", "product-catalog,false",
            "delivery,false"})
    void policy_recognisesProductionNames(String name, boolean production) {
        assertEquals(production, ChaosPolicy.looksLikeProduction(name));
    }

    @Test
    void policy_needsOptInNamespaceAndNonProduction() {
        assertThrows(ChaosException.class, () -> ChaosPolicy.fromProperties().check("staging", "shop"));
        assertThrows(ChaosException.class, () -> new ChaosPolicy(true, Set.of(), false).check("staging", "shop"));
        assertThrows(ChaosException.class, () -> new ChaosPolicy(true, Set.of("shop"), false).check("prod", "shop"));
        assertDoesNotThrow(() -> new ChaosPolicy(true, Set.of("shop"), true).check("prod", "shop"));
        assertDoesNotThrow(() -> new ChaosPolicy(true, Set.of("shop"), false).check("staging", "shop"));
    }

    @ParameterizedTest
    @CsvSource({
            "Run,  False, False, 0, PENDING,    false",
            "Run,  True,  False, 1, INJECTED,   true",
            "Stop, True,  False, 1, RECOVERING, true",
            "Stop, False, True,  1, RECOVERED,  true",
            "Stop, False, True,  0, RECOVERED,  false"})
    void status_followsTheExperiment(String phase, String injected, String recovered, int count, State state,
                                     boolean landed) throws Exception {
        ChaosStatus status = parse(phase, injected, recovered,
                "{'id':'shop/pay-1/web','injectedCount':" + count + "}");
        assertEquals(state, status.state());
        assertEquals(landed, status.landed());
        assertEquals(landed ? Set.of("pay-1") : Set.of(), status.affectedPods());
    }

    @Test
    void status_reportsPartialInjectionAndItsLatestError() throws Exception {
        ChaosStatus status = parse("Run", "False", "False", "{'id':'shop/a','injectedCount':1,'events':["
                + "{'type':'Failed','message':'old'},{'type':'Succeeded'}]},"
                + "{'id':'shop/b','injectedCount':0,'events':[{'type':'Failed','message':'no daemon'}]}");
        assertEquals(State.PENDING, status.state());
        assertFalse(status.landed());
        assertEquals(Set.of("a"), status.affectedPods());
        assertEquals("no daemon", status.problem());
    }

    private static ChaosStatus parse(String phase, String injected, String recovered, String records) throws Exception {
        String json = "{'status':{'conditions':[{'type':'AllInjected','status':'" + injected
                + "'},{'type':'AllRecovered','status':'" + recovered + "'}],'experiment':{'desiredPhase':'" + phase
                + "','containerRecords':[" + records + "]}}}";
        return ChaosStatus.parse(new ObjectMapper().readTree(json.replace('\'', '"')));
    }
}
