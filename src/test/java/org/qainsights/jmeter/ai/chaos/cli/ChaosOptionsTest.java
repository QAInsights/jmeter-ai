package org.qainsights.jmeter.ai.chaos.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.qainsights.jmeter.ai.chaos.ChaosApp;
import org.qainsights.jmeter.ai.chaos.ChaosFault;
import org.qainsights.jmeter.ai.chaos.ChaosLevels;
import org.qainsights.jmeter.ai.chaos.ChaosPlan;
import org.qainsights.jmeter.ai.chaos.ChaosVerdict;

class ChaosOptionsTest {
    private static final List<ChaosApp> APPS = List.of(new ChaosApp("app", "payment", 2, List.of("nginx", "proxy")));

    @TempDir
    private Path folder;
    private Path plan;

    @BeforeEach
    void savePlan() throws Exception {
        plan = Files.createFile(folder.resolve("plan.jmx"));
    }

    private ChaosOptions options(String fault, String... more) {
        List<String> args = new ArrayList<>(List.of("-t", plan.toString(), "--context", "staging", "--namespace",
                "shop", "--fault", fault));
        args.addAll(List.of(more));
        return ChaosOptions.parse(args);
    }

    private String problem(String fault, String... more) {
        return assertThrows(IllegalArgumentException.class, () -> options(fault, more).levels(APPS)).getMessage();
    }

    @Test
    void readsOneLevel() {
        ChaosOptions options = options("300 ms delay on payment for 90 s, p95 under 800 ms, errors under 2%",
                "--warm-up", "5", "--baseline", "20s", "--recovery", "1m", "--pods", "2", "-Jremote_hosts=a,b",
                "-Gusers=5", "-r");
        ChaosPlan first = options.levels(APPS).first();
        assertEquals(new ChaosFault.NetworkDelay(300), first.kind());
        assertEquals(List.of(5L, 20L, 90L, 60L), List.of(first.warmUp(), first.baseline(), first.fault(),
                first.recovery()).stream().map(Duration::toSeconds).toList());
        assertEquals(800, first.sla().p95Millis());
        assertEquals(2, first.sla().maxErrorPercent());
        assertEquals(2, first.target().pods());
        assertEquals("a,b", options.properties().getProperty("remote_hosts"));
        assertEquals("{users=5}", options.serverProperties().toString());
        assertTrue(options.configuredServers());
    }

    @Test
    void readsASearch() {
        ChaosLevels levels = options("find the breaking point for delay on payment up to 300 ms, p95 under 800 ms")
                .levels(APPS);
        assertTrue(levels.isSearch());
        assertEquals("300 ms", levels.plans().get(levels.plans().size() - 1).kind().level());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "300 ms delay on payment quickly, p95 under 800 ms|Not understood in --fault: \"quickly\"",
            "slow on payment, p95 under 800 ms|Not understood in --fault: \"slow\"",
            "delay on payment, p95 under 800 ms|does not say how much",
            "300 ms delay, p95 under 800 ms|does not name the app",
            "300 ms delay on payment|has no p95 limit",
            "300 ms delay on cart, p95 under 800 ms|'cart' is not running in 'shop'. Running there: payment",
            "80% cpu load on payment, p95 under 800 ms|--container must be one of: nginx, proxy",
            "300 ms delay on payment for 5 s, p95 under 800 ms|Fault must be from 10 seconds"})
    void refusesWhatItCannotRunExactly(String fault, String message) {
        String problem = problem(fault);
        assertTrue(problem.contains(message), problem);
    }

    @Test
    void refusesOtherMistakes() {
        String fault = "300 ms delay on payment, p95 under 800 ms";
        assertEquals("Unknown option: --verbose", problem(fault, "--verbose"));
        assertEquals("--pods needs a value", problem(fault, "--pods"));
        assertTrue(problem(fault, "--baseline", "soon").startsWith("--baseline needs a time"));
        assertEquals("-t is missing", assertThrows(IllegalArgumentException.class,
                () -> ChaosOptions.parse(List.of("--context", "a"))).getMessage());
    }

    @Test
    void everyOutcomeHasItsOwnExitCode() {
        assertEquals(List.of(0, 1, 2), List.of(ChaosCommand.exitCode(ChaosVerdict.Outcome.PASSED),
                ChaosCommand.exitCode(ChaosVerdict.Outcome.FAILED),
                ChaosCommand.exitCode(ChaosVerdict.Outcome.INCONCLUSIVE)));
    }
}
