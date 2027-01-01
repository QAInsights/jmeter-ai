package org.qainsights.jmeter.ai.pet;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JLayeredPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * Unit tests for {@link PetBootstrap}.
 */
class PetBootstrapTest {

    @Test
    void should_notStart_when_disabled() {
        AtomicInteger loads = new AtomicInteger();
        boolean started = PetBootstrap.start(
                PetConfig.parse("false", "glim", "0.5"),
                name -> {
                    loads.incrementAndGet();
                    return PetTestSupport.uniformSheet(4);
                });
        assertFalse(started);
        assertEquals(0, loads.get());
    }

    @Test
    void should_notStart_when_spritesheetMissing() {
        assumeFalse(GraphicsEnvironment.isHeadless());
        boolean started = PetBootstrap.start(
                PetConfig.parse("true", "glim", "0.5"),
                name -> {
                    throw new IOException("no spritesheet for " + name);
                });
        assertFalse(started);
    }

    @Test
    void should_start_when_enabledAndSheetLoads() {
        assumeFalse(GraphicsEnvironment.isHeadless());
        boolean started = PetBootstrap.start(
                PetConfig.parse("true", "monkey", "0.5"),
                name -> {
                    assertEquals("monkey", name);
                    return PetTestSupport.uniformSheet(4);
                });
        assertTrue(started);
    }

    @Test
    void should_beIdempotent_when_initializedTwice() {
        PetBootstrap.resetForTest();
        assertDoesNotThrow(PetBootstrap::initialize);
        assertDoesNotThrow(PetBootstrap::initialize);
        PetBootstrap.resetForTest();
    }

    @Test
    void should_installOverlay_when_paneBecomesAvailable() throws Exception {
        PetBootstrap.resetForTest();
        PetSpriteSheet sheet = PetTestSupport.uniformSheet(4);
        PetView view = new PetView(sheet, new PetAnimator(sheet::frameCount), 1.0);
        PetOverlay overlay = new PetOverlay(view);
        JLayeredPane pane = new JLayeredPane();
        pane.setSize(300, 200);

        PetBootstrap.scheduleInstall(overlay, () -> pane, 0);
        SwingUtilities.invokeAndWait(() -> { });

        assertSame(pane, view.getParent());
        overlay.uninstall();
    }

    @Test
    void should_resolvePaneSafely_when_guiMayBeAbsent() {
        // GuiPackage may or may not exist depending on which suites ran first in this
        // JVM; either way the lookup must not throw.
        assertDoesNotThrow(PetBootstrap::findMainFrameLayeredPane);
    }

    @Test
    void should_cancelDeferredChange_when_revertingToRunningPet() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        if (org.apache.jmeter.util.JMeterUtils.getJMeterProperties() == null) {
            java.nio.file.Path props = java.nio.file.Files.createTempFile("pet-bootstrap", ".properties");
            org.apache.jmeter.util.JMeterUtils.loadJMeterProperties(props.toString());
        }
        PetBootstrap.resetForTest();
        // Synthetic sheet so the running pet needs no real spritesheet on disk.
        assertTrue(PetBootstrap.start(PetConfig.parse("true", "quill", "1.0"),
                name -> PetTestSupport.uniformSheet(4)));
        PetAnimator before = PetBootstrap.animator();
        PetTestMonitor monitor = sharedMonitor();
        monitor.testStarted();
        Map<String, String> savedProperties = petPropertySnapshot();
        try {
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.enable", "true");
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.name", "glim");
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.scale", "1.0");
            PetBootstrap.applyConfig(); // run active: the glim change is deferred
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.name", "quill");
            PetBootstrap.applyConfig(); // back to the running pet: cancels the deferral
            PetBootstrap.runEnded(monitor);
            assertSame(before, PetBootstrap.animator(),
                    "reverting to the running pet must not apply the stale deferred choice");
        } finally {
            monitor.retire();
            monitor.testEnded();
            PetBootstrap.resetForTest();
            restorePetProperties(savedProperties);
        }
    }

    @Test
    void should_finishDeferredRestartBeforeTestEndReturns_andKeepChatBusy() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        if (org.apache.jmeter.util.JMeterUtils.getJMeterProperties() == null) {
            java.nio.file.Path props = java.nio.file.Files.createTempFile("pet-bootstrap", ".properties");
            org.apache.jmeter.util.JMeterUtils.loadJMeterProperties(props.toString());
        }
        PetBootstrap.resetForTest();
        assertTrue(PetBootstrap.start(PetConfig.parse("true", "quill", "1.0"),
                name -> PetTestSupport.uniformSheet(4)));
        PetAnimator before = PetBootstrap.animator();
        PetBootstrap.setChatBusy(true);
        PetTestMonitor monitor = sharedMonitor();
        monitor.testStarted();
        Map<String, String> savedProperties = petPropertySnapshot();
        try {
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.enable", "true");
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.name", "glim");
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.scale", "1.0");
            PetBootstrap.applyConfig();

            monitor.testEnded();

            PetAnimator after = PetBootstrap.animator();
            assertNotSame(before, after, "the deferred pet is replaced before testEnded returns");
            assertTrue(after.isChatBusy(), "the replacement keeps the in-flight AI request state");
            assertEquals(PetState.REVIEW, after.currentState());
            PetBootstrap.setChatBusy(false);
            assertFalse(after.isChatBusy(), "the finish callback reaches the replacement animator");
        } finally {
            PetBootstrap.resetForTest();
            restorePetProperties(savedProperties);
        }
    }

    private static Map<String, String> petPropertySnapshot() {
        Map<String, String> saved = new LinkedHashMap<>();
        for (String key : new String[] {"jmeter.pet.enable", "jmeter.pet.name", "jmeter.pet.scale"}) {
            saved.put(key, org.apache.jmeter.util.JMeterUtils.getProperty(key));
        }
        return saved;
    }

    private static void restorePetProperties(Map<String, String> saved) {
        saved.forEach((key, value) -> {
            if (value == null) {
                org.apache.jmeter.util.JMeterUtils.getJMeterProperties().remove(key);
            } else {
                org.apache.jmeter.util.JMeterUtils.setProperty(key, value);
            }
        });
    }

    private static PetTestMonitor sharedMonitor() throws Exception {
        java.lang.reflect.Field field = PetBootstrap.class.getDeclaredField("sharedMonitor");
        field.setAccessible(true);
        return (PetTestMonitor) field.get(null);
    }
}
