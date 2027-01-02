package org.qainsights.jmeter.ai.gui;

import java.awt.Toolkit;
import java.net.URL;

import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.LineEvent;

import org.qainsights.jmeter.ai.utils.AiConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The bundled response chimes. */
enum ChimeSound {

    FEATHER_TOUCH("feather-touch", "Feather Touch"),
    RAMP_UP("ramp-up", "Ramp-Up");

    static final String KEY = "jmeter.ai.response.chime.sound";

    private static final Logger log = LoggerFactory.getLogger(ChimeSound.class);

    /** The value saved in {@code user.properties}, also the WAV file name. */
    final String value;
    final String label;

    ChimeSound(String value, String label) {
        this.value = value;
        this.label = label;
    }

    /** The saved choice; {@link #FEATHER_TOUCH} when unset or unknown. */
    static ChimeSound configured() {
        String saved = AiConfig.getProperty(KEY, FEATHER_TOUCH.value);
        for (ChimeSound sound : values()) {
            if (saved != null && sound.value.equalsIgnoreCase(saved.trim())) {
                return sound;
            }
        }
        return FEATHER_TOUCH;
    }

    URL resource() {
        return ChimeSound.class.getResource("/org/qainsights/jmeter/ai/sound/" + value + ".wav");
    }

    /**
     * Plays on a background thread, because opening an audio device can stall the event thread.
     * A machine that cannot play audio only logs the reason. Returns the started thread.
     */
    Thread play() {
        Thread thread = new Thread(this::playNow, "feather-wand-chime");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private void playNow() {
        try {
            URL resource = resource();
            if (resource == null) {
                log.debug("Chime {} not found, falling back to system beep", value);
                Toolkit.getDefaultToolkit().beep();
                return;
            }
            try (AudioInputStream audio = AudioSystem.getAudioInputStream(resource)) {
                Clip clip = AudioSystem.getClip();
                // Release the audio line once the chime ends.
                clip.addLineListener(event -> {
                    if (event.getType() == LineEvent.Type.STOP) {
                        clip.close();
                    }
                });
                clip.open(audio);
                clip.start();
            }
        } catch (Exception e) {
            log.debug("Could not play response chime {}", value, e);
        }
    }
}
