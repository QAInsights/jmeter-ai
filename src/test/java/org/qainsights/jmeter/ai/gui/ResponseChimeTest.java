package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.MockedStatic;
import org.qainsights.jmeter.ai.utils.AiConfig;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.LineUnavailableException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.JMenu;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.abort;
import static org.mockito.Mockito.*;

/** Tests for the response chimes: the bundled WAV files and the saved choice between them. */
class ResponseChimeTest {

    @TempDir
    Path tempDir;

    @ParameterizedTest
    @EnumSource(ChimeSound.class)
    void bundledChimeIsReadablePcmAudio(ChimeSound sound) throws Exception {
        URL resource = sound.resource();
        assertNotNull(resource, sound.value + ".wav must be on the classpath");

        try (AudioInputStream audio = AudioSystem.getAudioInputStream(resource)) {
            assertEquals(AudioFormat.Encoding.PCM_SIGNED, audio.getFormat().getEncoding());
            assertTrue(audio.getFrameLength() > 0, "the chime must not be empty");
        }
    }

    @ParameterizedTest
    @EnumSource(ChimeSound.class)
    void bundledChimeOpensAsAClip(ChimeSound sound) throws Exception {
        try (AudioInputStream audio = AudioSystem.getAudioInputStream(sound.resource());
             Clip clip = clipOrSkip()) {
            try {
                clip.open(audio);
            } catch (IllegalArgumentException | LineUnavailableException e) {
                abort("Audio device cannot open the chime clip: " + e.getMessage());
            }
            assertTrue(clip.isOpen());
        }
    }

    @Test
    void playOpensTheAudioDeviceOffTheCallingThread() throws Exception {
        Thread worker = ChimeSound.FEATHER_TOUCH.play();

        assertNotSame(Thread.currentThread(), worker);
        assertTrue(worker.isDaemon(), "a chime must not keep JMeter running");
        worker.join(5000);
        assertFalse(worker.isAlive());
    }

    @Test
    void savedValueSelectsTheChimeAndUnknownValuesFallBack() {
        try (MockedStatic<AiConfig> config = mockStatic(AiConfig.class)) {
            config.when(() -> AiConfig.getProperty(ChimeSound.KEY, "feather-touch"))
                    .thenReturn("feather-touch", " Ramp-Up ", "jmeter-chime", null);

            assertEquals(ChimeSound.FEATHER_TOUCH, ChimeSound.configured());
            assertEquals(ChimeSound.RAMP_UP, ChimeSound.configured());
            assertEquals(ChimeSound.FEATHER_TOUCH, ChimeSound.configured());
            assertEquals(ChimeSound.FEATHER_TOUCH, ChimeSound.configured());
        }
    }

    @Test
    void preferencesMenuOffersBothChimesAndSavesTheChoice() throws Exception {
        Path props = tempDir.resolve("user.properties");
        Files.writeString(props, "");
        if (org.apache.jmeter.util.JMeterUtils.getJMeterProperties() == null) {
            org.apache.jmeter.util.JMeterUtils.loadJMeterProperties(props.toString());
        }
        org.apache.jmeter.util.JMeterUtils.getJMeterProperties().remove(ChimeSound.KEY);
        try {
            JMenu menu = (JMenu) PreferencesMenuBuilder.build(null, props).getItem(5);
            assertEquals("Chime sound", menu.getText());
            assertEquals("Feather Touch", menu.getItem(0).getText());
            assertEquals("Ramp-Up", menu.getItem(1).getText());
            assertTrue(menu.getItem(0).isSelected(), "Feather Touch is the default");

            menu.getItem(1).doClick(0);

            assertEquals(ChimeSound.RAMP_UP, ChimeSound.configured());
            assertTrue(Files.readString(props).contains("jmeter.ai.response.chime.sound=ramp-up"));
        } finally {
            org.apache.jmeter.util.JMeterUtils.getJMeterProperties().remove(ChimeSound.KEY);
        }
    }

    @Test
    void pickingTheCurrentChimeAgainReplaysItFromSettings() throws Exception {
        Path props = tempDir.resolve("user.properties");
        Files.writeString(props, "");
        if (org.apache.jmeter.util.JMeterUtils.getJMeterProperties() == null) {
            org.apache.jmeter.util.JMeterUtils.loadJMeterProperties(props.toString());
        }
        org.apache.jmeter.util.JMeterUtils.getJMeterProperties().remove(ChimeSound.KEY);
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                JMenu preferences = PreferencesMenuBuilder.build(null, props);
                SettingsDialog.Setting setting = SettingsDialog.fromMenu(preferences, null).stream()
                        .filter(row -> row.title().equals("Chime sound")).findFirst().orElseThrow();
                javax.swing.JComboBox<?> combo = (javax.swing.JComboBox<?>)
                        ((org.qainsights.jmeter.ai.gui.ds.DsField) setting.control()).control();
                int[] played = {0};
                ((JMenu) preferences.getItem(5)).getItem(0).addActionListener(event -> played[0]++);

                combo.setSelectedIndex(combo.getSelectedIndex());

                assertEquals(1, played[0]);
            });
        } finally {
            org.apache.jmeter.util.JMeterUtils.getJMeterProperties().remove(ChimeSound.KEY);
        }
    }

    /** Headless machines (CI, containers) have no audio line; skip rather than fail. */
    private static Clip clipOrSkip() {
        try {
            return AudioSystem.getClip();
        } catch (IllegalArgumentException | LineUnavailableException | SecurityException e) {
            return abort("No audio output device available: " + e.getMessage());
        }
    }
}
