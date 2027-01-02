package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.chaos.ChaosApp;
import org.qainsights.jmeter.ai.chaos.ChaosFault;
import org.qainsights.jmeter.ai.chaos.ChaosLevels;
import org.qainsights.jmeter.ai.chaos.ChaosMesh;
import org.qainsights.jmeter.ai.chaos.ChaosPlan;
import org.qainsights.jmeter.ai.chaos.ChaosPolicy;
import org.qainsights.jmeter.ai.chaos.ChaosPreset;
import org.qainsights.jmeter.ai.chaos.ChaosRequest;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import static org.junit.jupiter.api.Assertions.*;

class ChaosTestDialogTest {

    private final ChaosSetupPanel setup = new ChaosSetupPanel(List.of("shop"), name -> { });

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
    void setup_buildsTheLevelsOfASearch() {
        setup.prefill(ChaosRequest.parse("@chaos find the breaking point for packet loss on payment up to 30%"));
        setup.showApps(List.of(new ChaosApp("app", "payment", 2, List.of("web"))));

        ChaosLevels levels = setup.levels("staging");
        assertEquals("6%, 12%, 18%, 24%, 30%", levels.describe());
        assertEquals(Duration.ofSeconds(30 + 120 + 5 * (60 + 30)), levels.total());
        assertEquals(levels.total().plusSeconds(5 * 10), levels.loadNeeded());
        assertTrue(setup.durationPillText().startsWith("Up to "));

        setup.prefill(ChaosRequest.parse("@chaos 300 ms delay on payment"));
        assertFalse(setup.levels("staging").isSearch());
        assertEquals(Duration.ofSeconds(120), setup.plan("staging").fault());
        assertTrue(setup.durationPillText().startsWith("Total "));
    }

    @Test
    void setup_reportsAnAppThatIsNotRunning() {
        setup.prefill(ChaosRequest.parse("@chaos kill a pod on payments"));
        setup.showApps(List.of(new ChaosApp("app", "payment", 2, List.of("web"))));
        assertEquals("payments", setup.missingApp());
    }

    @Test
    void setup_namespaceReplacementEmitsOnlyTheFinalSelection() {
        List<String> selections = new ArrayList<>();
        ChaosSetupPanel panel = new ChaosSetupPanel(List.of("one", "two"), selections::add);

        panel.setNamespaces(List.of("two", "three"));
        assertEquals(List.of("two"), selections);

        selections.clear();
        panel.setNamespaces(List.of("two", "four"));
        assertEquals(List.of(), selections, "keeping the same namespace must not reload apps");
    }

    @Test
    void setup_needsAnAppBeforeItCanBreakOneAndMarksFieldInvalid() {
        ChaosSetupPanel.InvalidFieldException ex = assertThrows(
                ChaosSetupPanel.InvalidFieldException.class, () -> setup.plan("staging"));
        assertEquals("Choose the app to break", ex.getMessage());
        assertNotNull(ex.field());
        assertTrue(ex.field().isInvalid());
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
        setup.usePreset(ChaosPreset.YAML);
        setup.load(good);
        assertFalse(setup.plan("staging").kind().reversible());
        assertNull(setup.plan("staging").timeLimit());

        setup.load(Files.writeString(folder.resolve("bad.yaml"), "kind: Pod"));
        assertThrows(IllegalArgumentException.class, () -> setup.plan("staging"));
    }

    @Test
    void setup_everyVisibleFieldHasAccessibleNameAndLabelFor() {
        setup.usePreset(ChaosPreset.CPU);
        List<DsField> fields = new ArrayList<>();
        List<JLabel> labels = new ArrayList<>();
        collect(setup, fields, labels);
        assertFalse(fields.isEmpty());
        for (DsField field : fields) {
            Component control = field.control();
            String accessibleName = control.getAccessibleContext().getAccessibleName();
            assertNotNull(accessibleName, "Missing accessible name on " + control.getClass().getSimpleName());
            assertFalse(accessibleName.isBlank(), "Blank accessible name on " + control.getClass().getSimpleName());
            boolean hasLabel = labels.stream().anyMatch(lbl -> lbl.getLabelFor() == control);
            assertTrue(hasLabel, "Missing labelFor association for " + accessibleName);
        }
    }

    @Test
    void metricCell_sortsNumericallyInsteadOfAlphabetically() {
        ChaosTestDialog.MetricCell fast = ChaosTestDialog.MetricCell.parse("20 ms");
        ChaosTestDialog.MetricCell slow = ChaosTestDialog.MetricCell.parse("100 ms, 2% errors");
        ChaosTestDialog.MetricCell missing = ChaosTestDialog.MetricCell.parse("No samples");

        assertTrue(fast.compareTo(slow) < 0, "20 ms must sort before 100 ms");
        assertTrue(slow.compareTo(missing) < 0, "Measured p95 must sort before unmeasured cells");
    }

    @Test
    void setup_cpuSearchKeepsContainerSelectorAttached() {
        setup.usePreset(ChaosPreset.CPU);
        setup.prefill(ChaosRequest.parse("@chaos find the breaking point for cpu load on payment up to 80%"));
        List<DsField> fields = new ArrayList<>();
        List<JLabel> labels = new ArrayList<>();
        collect(setup, fields, labels);
        boolean hasContainer = fields.stream()
                .anyMatch(f -> "Container".equals(f.control().getAccessibleContext().getAccessibleName()));
        assertTrue(hasContainer, "Container selector must remain attached in CPU breaking-point search");
    }

    @Test
    void dialog_usesChaosFeatureIconInHeader() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            ChaosTestDialog dialog = new ChaosTestDialog(null, new ChaosPolicy(false, Set.of(), false), new ChaosMesh());
            try {
                assertInstanceOf(ZoomIcon.class, dialog.dialogHeader().icon());
                ZoomIcon zoomed = (ZoomIcon) dialog.dialogHeader().icon();
                assertInstanceOf(SettingsIcon.Sized.class, zoomed.picture());
                assertEquals(SettingsIcon.CHAOS, ((SettingsIcon.Sized) zoomed.picture()).icon());
            } finally {
                dialog.dispose();
            }
        });
    }

    private static void collect(Container root, List<DsField> fields, List<JLabel> labels) {
        for (Component child : root.getComponents()) {
            if (child instanceof DsField field) {
                fields.add(field);
            } else if (child instanceof JLabel label) {
                labels.add(label);
            }
            if (child instanceof Container container && !(child instanceof JComboBox<?>) && !(child instanceof JTextField)) {
                collect(container, fields, labels);
            }
        }
    }
}
