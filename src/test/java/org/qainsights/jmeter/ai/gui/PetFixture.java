package org.qainsights.jmeter.ai.gui;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.apache.jmeter.util.JMeterUtils;
import org.qainsights.jmeter.ai.pet.CustomPets;
import org.qainsights.jmeter.ai.pet.PetBootstrap;
import org.qainsights.jmeter.ai.pet.PetSpriteSheet;

/** Clean pet properties for one test, a user.properties file to save to, and atlases to add. */
final class PetFixture implements AutoCloseable {

    final Path properties;
    private final Path directory;
    private final Map<String, String> previous = new LinkedHashMap<>();

    PetFixture(Path directory) throws IOException {
        this.directory = directory;
        properties = directory.resolve("user.properties");
        Files.writeString(properties, "");
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties(properties.toString());
        }
        List<String> keys = new ArrayList<>(List.of(
                PetSettings.ENABLE_KEY, PetSettings.NAME_KEY, PetSettings.SCALE_KEY));
        for (String id : CustomPets.IDS) {
            keys.add(CustomPets.pathKey(id));
            keys.add(CustomPets.nameKey(id));
        }
        for (String key : keys) {
            previous.put(key, JMeterUtils.getProperty(key));
            JMeterUtils.getJMeterProperties().remove(key);
        }
    }

    /** A valid atlas with this file name. */
    String atlas(String fileName) {
        Path target = directory.resolve(fileName);
        try (InputStream in = PetSpriteSheet.class.getResourceAsStream(
                "/org/qainsights/jmeter/ai/pet/quill/spritesheet.png")) {
            Files.createDirectories(target.getParent());
            Files.copy(in, target);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return target.toString();
    }

    /** Saves a pet in the live properties, as if it had been there when JMeter started. */
    String saved(String id, String name) {
        String path = atlas(name.toLowerCase(java.util.Locale.ROOT) + ".png");
        set(CustomPets.pathKey(id), path);
        set(CustomPets.nameKey(id), name);
        return path;
    }

    void set(String key, String value) {
        JMeterUtils.setProperty(key, value);
    }

    String live(String key) {
        return JMeterUtils.getProperty(key);
    }

    String onDisk(String key) throws IOException {
        Properties saved = new Properties();
        try (InputStream in = Files.newInputStream(properties)) {
            saved.load(in);
        }
        return saved.getProperty(key);
    }

    static <T> T onEdt(Callable<T> task) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                result.set(task.call());
            } catch (Throwable e) {
                failure.set(e);
            }
        });
        if (failure.get() instanceof Error error) {
            throw error;
        }
        if (failure.get() instanceof Exception exception) {
            throw exception;
        }
        return result.get();
    }

    @Override public void close() throws Exception {
        previous.forEach((key, value) -> {
            if (value == null) {
                JMeterUtils.getJMeterProperties().remove(key);
            } else {
                JMeterUtils.setProperty(key, value);
            }
        });
        onEdt(() -> {
            PetBootstrap.applyConfig();
            return null;
        });
    }
}
