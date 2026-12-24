package org.qainsights.jmeter.ai.daemon;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import org.apache.jmeter.save.SaveService;
import org.apache.jmeter.util.JMeterUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Initializes Apache JMeter in headless mode (no Swing {@code MainFrame} or
 * {@code GuiPackage}) so the daemon can load, mutate, save, and execute real
 * {@code .jmx} test plans using JMeter's own core runtime.
 */
public final class HeadlessJMeterBootstrap {

    private static final Logger log = LoggerFactory.getLogger(HeadlessJMeterBootstrap.class);
    private static boolean initialized;
    private static boolean initializedWithHome;

    private HeadlessJMeterBootstrap() {
    }

    /**
     * Initializes JMeter properties, locale, and {@link SaveService} against
     * {@code jmeterHome}. Idempotent; subsequent calls only merge any newly
     * supplied {@code userPropertiesOverride} (or upgrade a home-less init when
     * a valid {@code jmeterHome} is later supplied).
     */
    public static synchronized void initialize(Path jmeterHome, Path userPropertiesOverride) throws IOException {
        boolean hasValidHome = jmeterHome != null && Files.isDirectory(jmeterHome);
        if (!initialized || (!initializedWithHome && hasValidHome)) {
            Path fwUserProps = Path.of(System.getProperty("user.home"), ".jmeter-ai", "user.properties");
            if (hasValidHome) {
                Path normalizedHome = jmeterHome.toAbsolutePath().normalize();
                Path propsFile = normalizedHome.resolve("bin").resolve("jmeter.properties");
                JMeterUtils.setJMeterHome(normalizedHome.toString());
                if (Files.isRegularFile(propsFile)) {
                    JMeterUtils.loadJMeterProperties(propsFile.toString());
                } else {
                    JMeterUtils.loadJMeterProperties("nonexistent.properties");
                }
                mergeProperties(fwUserProps);
                Path jmeterUserProps = normalizedHome.resolve("bin").resolve("user.properties");
                mergeProperties(jmeterUserProps);
                initializedWithHome = true;
            } else {
                JMeterUtils.loadJMeterProperties("nonexistent.properties");
                mergeProperties(fwUserProps);
            }
            try {
                JMeterUtils.initLocale();
            } catch (RuntimeException e) {
                log.debug("Could not initialize JMeter locale cleanly in headless mode: {}", e.getMessage());
            }
            if (hasValidHome) {
                try {
                    SaveService.loadProperties();
                } catch (RuntimeException e) {
                    log.debug("SaveService properties not loaded during bootstrap: {}", e.getMessage());
                }
            }
            initialized = true;
        }
        if (userPropertiesOverride != null) {
            mergeProperties(userPropertiesOverride);
        }
    }

    /** Reloads user properties from {@code jmeterHome/bin/user.properties}, {@code ~/.jmeter-ai/user.properties}, and override. */
    public static synchronized void mergeProperties(Path file) throws IOException {
        if (file == null || !Files.isRegularFile(file)) {
            return;
        }
        Properties target = JMeterUtils.getJMeterProperties();
        if (target == null) {
            return;
        }
        Properties extra = new Properties();
        try (InputStream in = Files.newInputStream(file)) {
            extra.load(in);
        }
        for (String name : extra.stringPropertyNames()) {
            target.setProperty(name, extra.getProperty(name));
        }
    }

    /** Returns the user.properties file that Feather Wand persists provider changes to. */
    public static Path resolveUserPropertiesPath(Path jmeterHome, Path override) {
        if (override != null) {
            return override.toAbsolutePath().normalize();
        }
        if (jmeterHome != null && Files.isDirectory(jmeterHome.resolve("bin"))) {
            return jmeterHome.toAbsolutePath().normalize().resolve("bin").resolve("user.properties");
        }
        return Path.of(System.getProperty("user.home"), ".jmeter-ai", "user.properties");
    }
}
