package org.qainsights.jmeter.ai.chaos;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.threads.ThreadGroup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class ChaosInputTest {

    private static final String YAML = """
            apiVersion: chaos-mesh.org/v1alpha1
            kind: NetworkChaos
            metadata:
              name: mine
              namespace: elsewhere
            spec:
              action: corrupt
              mode: fixed
              value: "2"
              duration: 24h
              selector:
                namespaces: [shop]
                labelSelectors:
                  app: payment
              corrupt:
                corrupt: "40"
            """;

    @Test
    void request_readsEveryPart() {
        ChaosRequest request = ChaosRequest.parse(
                "@chaos 300 ms delay on payment for 2 min, p95 under 1.5 s and errors under 2%");
        assertEquals(new ChaosRequest(Optional.of(ChaosPreset.DELAY), Optional.of(300), Optional.of("payment"),
                Optional.of(Duration.ofMinutes(2)), Optional.of(1500L), Optional.of(2.0), Optional.empty(), ""), request);
    }

    @ParameterizedTest
    @CsvSource({"20% packet loss on cart,LOSS,20", "packet loss of 5% on cart,LOSS,5", "2 s latency on cart,DELAY,2000",
            "cpu load at 80% on cart,CPU,80", "kill a pod on cart,POD_KILL,", "pod failure on cart,POD_FAILURE,"})
    void request_readsEachFault(String text, ChaosPreset preset, Integer amount) {
        ChaosRequest request = ChaosRequest.parse("@chaos " + text);
        assertEquals(Optional.of(preset), request.preset());
        assertEquals(Optional.ofNullable(amount), request.amount());
        assertEquals(Optional.of("cart"), request.app());
        assertEquals("", request.unread());
    }

    @Test
    void request_doesNotReadTheFaultFromTheAppName() {
        ChaosRequest request = ChaosRequest.parse("@chaos pod failure on cpu-service");
        assertEquals(Optional.of(ChaosPreset.POD_FAILURE), request.preset());
        assertEquals(Optional.of("cpu-service"), request.app());
        assertEquals(Optional.of(300), ChaosRequest.parse("@chaos raise latency to 300 ms on cart").amount());
    }

    @ParameterizedTest
    @ValueSource(strings = {"3scale", "3s-api", "5m.api", "2048"})
    void request_readsAppsThatStartLikeADuration(String app) {
        ChaosRequest request = ChaosRequest.parse("@chaos 300 ms delay on " + app + " for 2 min");
        assertEquals(Optional.of(app), request.app());
        assertEquals(Optional.of(300), request.amount());
    }

    @Test
    void yaml_refusesPodsThatAreNotRunning() {
        String pending = YAML.replace("  selector:\n", "  selector:\n    podPhaseSelectors: [Pending]\n");
        assertThrows(IllegalArgumentException.class, () -> ChaosYaml.parse(pending));
    }

    @ParameterizedTest
    @CsvSource({"find the breaking point of payment,DELAY,100,100,500",
            "find breaking point for delay on payment up to 1 s,DELAY,200,200,1000",
            "breaking point for 50 ms delay on payment by 50 ms up to 200 ms,DELAY,50,50,200",
            "breaking point for 50 ms delay on payment,DELAY,50,50,250",
            "find the breaking point for packet loss on payment in steps of 5% up to 30%,LOSS,5,5,30",
            "find the breaking point for cpu load on payment,CPU,20,20,100"})
    void request_readsASearch(String text, ChaosPreset preset, int from, int step, int to) {
        ChaosRequest request = ChaosRequest.parse("@chaos " + text + ", p95 up to 800 ms");
        assertEquals(Optional.of(preset), request.preset());
        assertEquals(Optional.of("payment"), request.app());
        assertEquals(Optional.of(new ChaosLevels.Range(from, step, to)), request.search());
        assertEquals(Optional.empty(), request.fault());
        assertEquals(Optional.of(800L), request.p95Millis());
        assertEquals("", request.unread());
    }

    @Test
    void search_alwaysTriesTheHighestLevel() {
        assertEquals(List.of(20, 40, 60, 80, 97), ChaosLevels.Range.spread(ChaosPreset.CPU, 0, 0, 97).amounts());
        assertEquals(List.of(100, 200, 300), new ChaosLevels.Range(100, 100, 300).amounts());
        assertThrows(IllegalArgumentException.class, () -> new ChaosLevels.Range(1, 10, 92));
    }

    @Test
    void request_refusesASearchWithoutLevels() {
        ChaosRequest request = ChaosRequest.parse("@chaos find the breaking point for pod failure on payment");
        assertEquals(Optional.empty(), request.search());
        assertEquals("breaking point", request.unread());
        assertThrows(IllegalArgumentException.class, () -> new ChaosLevels.Range(1, 1, 100));
        assertThrows(IllegalArgumentException.class, () -> new ChaosLevels.Range(100, 100, 150));
    }

    @ParameterizedTest
    @CsvSource({"by 10 ms up to 105 ms,by 10 ms up to 105 ms", "up to 30%,up to 30%"})
    void request_staysASearchWhenItsLevelsAreRefused(String levels, String unread) {
        ChaosRequest request = ChaosRequest.parse("@chaos breaking point for 5 ms delay on payment " + levels);
        assertEquals(Optional.of(new ChaosLevels.Range(5, 5, 25)), request.search());
        assertEquals(unread, request.unread());
    }

    @ParameterizedTest
    @ValueSource(strings = {"breaking point for 2 min on payment", "breaking point for 2 min for delay on payment",
            "breaking point for delay on payment for 2 min"})
    void request_readsHowLongEachLevelLasts(String text) {
        ChaosRequest request = ChaosRequest.parse("@chaos " + text);
        assertEquals(Optional.of(Duration.ofMinutes(2)), request.fault());
        assertEquals(Optional.of(ChaosPreset.DELAY.searchRange()), request.search());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"breaking point for 50 ms, delay on payment for 2 min|50|120",
            "breaking point for 2 s delay on payment for 2 min|2000|120", "for 3 min delay of 300 ms on payment|300|180",
            "for 30 s delay of 300 ms on payment|300|30", "for 300 ms delay on payment|300|"})
    void request_tellsTheDelayFromHowLongItLasts(String text, int delay, Long seconds) {
        ChaosRequest request = ChaosRequest.parse("@chaos " + text);
        assertEquals(Optional.of(delay), request.amount());
        assertEquals(Optional.ofNullable(seconds).map(Duration::ofSeconds), request.fault());
        assertEquals("", request.unread());
    }

    @Test
    void request_saysWhenASearchCannotStartWhereAsked() {
        ChaosRequest request = ChaosRequest.parse("@chaos breaking point for 100% cpu load on payment");
        assertEquals(Optional.of(ChaosPreset.CPU.searchRange()), request.search());
        assertEquals("breaking point from 100 %", request.unread());
        for (ChaosPreset preset : List.of(ChaosPreset.DELAY, ChaosPreset.LOSS, ChaosPreset.CPU)) {
            for (int from = 1; from < preset.maxAmount(); from++) {
                assertEquals(from, ChaosLevels.Range.spread(preset, from, 0, 0).from());
            }
        }
    }

    @Test
    void request_reportsWhatItCouldNotRead() {
        assertEquals("disk", ChaosRequest.parse("@chaos fill disk on cart").unread().replace("fill ", ""));
        assertEquals("", ChaosRequest.parse("@chaos").unread());
    }

    @Test
    void yaml_keepsTheFaultButNotItsNameOrDuration() {
        ChaosYaml mine = ChaosYaml.parse(YAML);
        assertEquals(new ChaosTarget("shop", Map.of("app", "payment"), 2), mine.target());
        String sent = ChaosExperiment.create("staging", mine.target(), mine.fault(), Duration.ofSeconds(60)).yaml();
        assertTrue(sent.contains("corrupt: \"40\""), sent);
        assertTrue(sent.contains("duration: \"60s\"") || sent.contains("duration: 60s"), sent);
        assertTrue(sent.contains("namespace: shop"), sent);
        assertFalse(sent.contains("24h") || sent.contains("mine") || sent.contains("elsewhere"), sent);
    }

    @Test
    void yaml_treatsContainerKillAsOneShot() {
        String kill = YAML.replace("NetworkChaos", "PodChaos").replace("corrupt\n  mode", "container-kill\n  mode");
        assertFalse(ChaosYaml.parse(kill).fault().reversible());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "namespaces: [shop]|namespaces: [shop, prod]|exactly one namespace",
            "namespaces: [shop]|{}|",
            "app: payment|{}|",
            "mode: fixed|mode: all|mode must be",
            "kind: NetworkChaos|kind: AWSChaos|Not a supported",
            "kind: NetworkChaos|kind: Schedule|Not a supported",
            "action: corrupt|remoteCluster: other|remoteCluster",
            "action: corrupt|direction: both\\n  target: {mode: all}|direction",
            "labelSelectors:|expressionSelectors: []\\n    labelSelectors:|expressionSelectors",
            "apiVersion:|a: [|not valid YAML",
            "spec:|---\\nspec:|exactly one"})
    void yaml_refusesWhatTheChecksCannotCover(String from, String to, String message) {
        String text = YAML.replace(from, to.replace("\\n", "\n"));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> ChaosYaml.parse(text));
        assertTrue(message == null || e.getMessage().contains(message), e.getMessage());
    }

    @Test
    void plan_limitsWindowsAndAddsASafetyMargin() {
        ChaosPlan plan = plan(120, 1, 50);
        assertEquals(Duration.ofSeconds(180), plan.experiment().duration());
        assertThrows(IllegalArgumentException.class, () -> plan(5, 1, 50));
        assertThrows(IllegalArgumentException.class, () -> plan(3600, 1, 50));
        assertThrows(IllegalArgumentException.class, () -> plan(120, 10, 5));
    }

    private static ChaosPlan plan(int fault, double errors, double stop) {
        return new ChaosPlan("staging", new ChaosTarget("shop", Map.of("app", "payment"), 1),
                new ChaosFault.PodFailure(), new ChaosSla(800, errors, ChaosSla.Scope.REQUESTS), Duration.ZERO,
                Duration.ofSeconds(60), Duration.ofSeconds(fault), Duration.ofSeconds(60), stop);
    }

    @Test
    void apps_groupPodsByNameLabelAndCollectContainers() throws Exception {
        String pods = """
                [{"metadata":{"labels":{"app":"payment"}},"spec":{"containers":[{"name":"web"}]}},
                 {"metadata":{"labels":{"app":"payment"}},"spec":{"containers":[{"name":"web"},{"name":"proxy"}]}},
                 {"metadata":{"labels":{"app":"x","app.kubernetes.io/name":"cart"}},"spec":{"containers":[]}},
                 {"metadata":{},"spec":{}}]""";
        assertEquals(List.of(new ChaosApp("app.kubernetes.io/name", "cart", 1, List.of()),
                        new ChaosApp("app", "payment", 2, List.of("web", "proxy"))),
                ChaosApp.group(new ObjectMapper().readTree(pods)));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 10})
    void loadCheck_warnsWhenThreadsStopTooSoon(int loops) {
        ThreadGroup group = new ThreadGroup();
        group.setName("Users");
        LoopController loop = new LoopController();
        loop.setLoops(loops);
        group.setSamplerController(loop);
        assertEquals(loops > 0, LoadCheck.warnings(List.of(group), Duration.ofSeconds(60)).stream()
                .anyMatch(warning -> warning.contains("fixed number of loops")));
        group.setScheduler(true);
        group.setDuration(30);
        assertTrue(LoadCheck.warnings(List.of(group), Duration.ofSeconds(60)).get(0).contains("stops after 30 s"));
    }
}
