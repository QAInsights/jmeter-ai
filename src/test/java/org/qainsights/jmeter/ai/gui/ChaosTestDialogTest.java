package org.qainsights.jmeter.ai.gui;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.chaos.ChaosApp;
import org.qainsights.jmeter.ai.chaos.ChaosFault;
import org.qainsights.jmeter.ai.chaos.ChaosPlan;
import org.qainsights.jmeter.ai.chaos.ChaosRequest;
import static org.junit.jupiter.api.Assertions.*;

class ChaosTestDialogTest {

    private final ChaosSetupPanel setup = new ChaosSetupPanel(new ChaosStyles(), List.of("shop"), name -> { });

    @Test
    void setup_buildsThePlanFromAChatRequest() {
        setup.prefill(ChaosRequest.parse("@chaos 70% cpu load on payment for 90 s, p95 under 1 s, errors under 2%"));
        setup.showApps(List.of(new ChaosApp("app", "cart", 1, List.of("web")),
                new ChaosApp("app", "payment", 2, List.of("web", "proxy"))));

        ChaosPlan plan = setup.plan("staging");
        assertEquals("app=payment", plan.target().labels().entrySet().iterator().next().toString());
        assertEquals(new ChaosFault.CpuStress(1, 70, List.of("web", "proxy")), plan.kind());
        assertEquals(Duration.ofSeconds(90), plan.fault());
        assertEquals(1000, plan.sla().p95Millis());
        assertEquals(2, plan.sla().maxErrorPercent());
        assertEquals("", setup.missingApp());
    }

    @Test
    void setup_reportsAnAppThatIsNotRunning() {
        setup.prefill(ChaosRequest.parse("@chaos kill a pod on payments"));
        setup.showApps(List.of(new ChaosApp("app", "payment", 2, List.of("web"))));
        assertEquals("payments", setup.missingApp());
    }

    @Test
    void setup_needsAnAppBeforeItCanBreakOne() {
        assertEquals("Choose the app to break",
                assertThrows(IllegalArgumentException.class, () -> setup.plan("staging")).getMessage());
    }

    @Test
    void setup_doesNotKeepAnOlderFileWhenTheNewOneIsRefused(@TempDir Path folder) throws Exception {
        Path good = Files.writeString(folder.resolve("good.yaml"), """
                apiVersion: chaos-mesh.org/v1alpha1
                kind: PodChaos
                spec:
                  action: pod-kill
                  mode: one
                  selector: {namespaces: [shop], labelSelectors: {app: payment}}
                """);
        setup.usePreset(org.qainsights.jmeter.ai.chaos.ChaosPreset.YAML);
        setup.load(good);
        assertFalse(setup.plan("staging").kind().reversible());
        assertNull(setup.plan("staging").timeLimit());

        setup.load(Files.writeString(folder.resolve("bad.yaml"), "kind: Pod"));
        assertThrows(IllegalArgumentException.class, () -> setup.plan("staging"));
    }
}
