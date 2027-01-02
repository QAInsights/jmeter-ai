package org.qainsights.jmeter.ai.pet;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import javax.swing.JLayeredPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * Unit tests for {@link PetBootstrap}.
 */
class PetBootstrapTest {

    @TempDir
    java.nio.file.Path tempDir;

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
                config -> {
                    assertEquals("monkey", config.getPetName());
                    return PetTestSupport.uniformSheet(4);
                });
        assertTrue(started);
    }

    @Test
    void should_fallBackToDefaultPetLoader_when_customAtlasFails() {
        assumeFalse(GraphicsEnvironment.isHeadless());
        AtomicInteger customLoads = new AtomicInteger();
        AtomicInteger fallbackLoads = new AtomicInteger();
        PetBootstrap.resetForTest();
        try {
            boolean started = PetBootstrap.start(
                    PetConfig.parse("true", "custom", "0.5", "/missing/atlas.png"),
                    config -> {
                        if (config.isCustom()) {
                            customLoads.incrementAndGet();
                            throw new IOException("missing custom atlas");
                        }
                        assertEquals(PetConfig.DEFAULT_PET, config.getPetName());
                        fallbackLoads.incrementAndGet();
                        return PetTestSupport.uniformSheet(4);
                    });
            assertTrue(started);
            assertEquals(1, customLoads.get());
            assertEquals(1, fallbackLoads.get());
        } finally {
            PetBootstrap.resetForTest();
        }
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
        Map<String, String> savedProperties = PetTestSupport.petProperties();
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
            PetTestSupport.restore(savedProperties);
        }
    }

    @Test
    void shouldRestartLivePet_when_customAtlasPathChanges() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        if (org.apache.jmeter.util.JMeterUtils.getJMeterProperties() == null) {
            java.nio.file.Path props = java.nio.file.Files.createTempFile("pet-bootstrap", ".properties");
            org.apache.jmeter.util.JMeterUtils.loadJMeterProperties(props.toString());
        }
        java.nio.file.Path atlas = tempDir.resolve("custom-atlas.png");
        assertTrue(ImageIO.write(PetTestSupport.uniformAtlas(3), "png", atlas.toFile()));
        PetBootstrap.resetForTest();
        assertTrue(PetBootstrap.start(PetConfig.parse("true", "custom", "1.0", "/missing/old-atlas.png"),
                config -> PetTestSupport.uniformSheet(4)));
        PetAnimator before = PetBootstrap.animator();
        Map<String, String> savedProperties = PetTestSupport.petProperties();
        try {
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.enable", "true");
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.name", "custom");
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.scale", "1.0");
            org.apache.jmeter.util.JMeterUtils.setProperty(PetConfig.CUSTOM_PATH_PROPERTY, atlas.toString());
            PetBootstrap.applyConfig();
            PetAnimator replacement = PetBootstrap.animator();
            assertNotNull(replacement, "the replacement pet is still running");
            assertNotSame(before, replacement,
                    "a custom atlas path change replaces the live pet without a restart");
        } finally {
            PetBootstrap.resetForTest();
            PetTestSupport.restore(savedProperties);
        }
    }

    @Test
    void should_restartOnlyForTheActivePet_when_severalCustomPetsAreSaved() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        Map<String, String> savedProperties = PetTestSupport.petProperties();
        String first = atlas("first.png", 3);
        String second = atlas("second.png", 4);
        PetBootstrap.resetForTest();
        try {
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.enable", "true");
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.scale", "1.0");
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.name", "custom2");
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.custom.path", first);
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.custom2.path", second);
            PetBootstrap.applyConfig();
            PetAnimator running = PetBootstrap.animator();
            assertNotNull(running);

            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.custom.path", "");
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.custom2.name", "Rover");
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.custom3.path", first);
            PetBootstrap.applyConfig();
            assertSame(running, PetBootstrap.animator(), "other pets and names leave the live pet alone");

            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.name", "custom3");
            PetBootstrap.applyConfig();
            assertNotNull(PetBootstrap.animator());
            assertNotSame(running, PetBootstrap.animator(), "picking another custom pet replaces it");
        } finally {
            PetBootstrap.resetForTest();
            PetTestSupport.restore(savedProperties);
        }
    }

    private String atlas(String name, int frames) throws IOException {
        java.nio.file.Path file = tempDir.resolve(name);
        assertTrue(ImageIO.write(PetTestSupport.uniformAtlas(frames), "png", file.toFile()));
        return file.toString();
    }

    @Test
    void shouldUsePrevalidatedSheet_when_applyingCustomConfig() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        if (org.apache.jmeter.util.JMeterUtils.getJMeterProperties() == null) {
            java.nio.file.Path props = java.nio.file.Files.createTempFile("pet-bootstrap", ".properties");
            org.apache.jmeter.util.JMeterUtils.loadJMeterProperties(props.toString());
        }
        PetBootstrap.resetForTest();
        Map<String, String> savedProperties = PetTestSupport.petProperties();
        try {
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.enable", "true");
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.name", "custom");
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.scale", "1.0");
            org.apache.jmeter.util.JMeterUtils.setProperty(PetConfig.CUSTOM_PATH_PROPERTY, "/missing/atlas.png");
            PetSpriteSheet preloaded = PetSpriteSheet.fromImage(
                    PetTestSupport.atlasWithFrameCounts(3, 3, 3, 3, 0, 3, 3, 3, 3));

            PetBootstrap.applyConfig(preloaded);
            PetAnimator animator = PetBootstrap.animator();
            assertNotNull(animator, "the prevalidated sheet starts without reading the missing path");
            synchronized (animator) {
                animator.onBusyStarted();
                assertEquals(PetState.REVIEW, animator.currentState(),
                        "the prevalidated sheet has no jumping row, so review starts immediately");
            }
        } finally {
            PetBootstrap.resetForTest();
            PetTestSupport.restore(savedProperties);
        }
    }

    @Test
    void shouldRestartLivePet_when_customAtlasReloadIsRequested() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        if (org.apache.jmeter.util.JMeterUtils.getJMeterProperties() == null) {
            java.nio.file.Path props = java.nio.file.Files.createTempFile("pet-bootstrap", ".properties");
            org.apache.jmeter.util.JMeterUtils.loadJMeterProperties(props.toString());
        }
        java.nio.file.Path atlas = tempDir.resolve("custom-atlas.png");
        assertTrue(ImageIO.write(PetTestSupport.uniformAtlas(3), "png", atlas.toFile()));
        PetBootstrap.resetForTest();
        assertTrue(PetBootstrap.start(PetConfig.parse("true", "custom", "1.0", atlas.toString()),
                config -> PetTestSupport.uniformSheet(4)));
        PetAnimator before = PetBootstrap.animator();
        Map<String, String> savedProperties = PetTestSupport.petProperties();
        try {
            assertTrue(ImageIO.write(PetTestSupport.atlasWithFrameCounts(3, 3, 3, 3, 0, 3, 3, 3, 3),
                    "png", atlas.toFile()));
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.enable", "true");
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.name", "custom");
            org.apache.jmeter.util.JMeterUtils.setProperty("jmeter.pet.scale", "1.0");
            org.apache.jmeter.util.JMeterUtils.setProperty(PetConfig.CUSTOM_PATH_PROPERTY, atlas.toString());
            PetBootstrap.reloadConfig();
            PetAnimator replacement = PetBootstrap.animator();
            assertNotNull(replacement, "the reloaded pet is still running");
            assertNotSame(before, replacement,
                    "explicitly committing the same atlas path reloads the live pet artwork");
            synchronized (replacement) {
                replacement.onBusyStarted();
                assertEquals(PetState.REVIEW, replacement.currentState(),
                        "the edited atlas has no jumping row, so review starts immediately");
            }
        } finally {
            PetBootstrap.resetForTest();
            PetTestSupport.restore(savedProperties);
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
        Map<String, String> savedProperties = PetTestSupport.petProperties();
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
            PetTestSupport.restore(savedProperties);
        }
    }

    private static PetTestMonitor sharedMonitor() throws Exception {
        java.lang.reflect.Field field = PetBootstrap.class.getDeclaredField("sharedMonitor");
        field.setAccessible(true);
        return (PetTestMonitor) field.get(null);
    }
}
