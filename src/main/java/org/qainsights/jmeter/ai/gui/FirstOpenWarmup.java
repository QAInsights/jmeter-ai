package org.qainsights.jmeter.ai.gui;

import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.qainsights.jmeter.ai.service.reasoning.ModelCapabilityCatalog;
import org.qainsights.jmeter.ai.service.skills.SkillLibrary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Loads what the first open of Feather Wand needs on a background thread, once JMeter's window is up.
 * Otherwise Java loads it at the click, on the interface thread, and JMeter stands still for that long.
 * Opening Feather Wand sooner works as usual and only saves less time.
 */
final class FirstOpenWarmup {

    private static final Logger log = LoggerFactory.getLogger(FirstOpenWarmup.class);
    static final String CLASS_LIST = "/org/qainsights/jmeter/ai/first-open-classes.list";

    private FirstOpenWarmup() {
    }

    static void install(Window window) {
        if (window.isShowing()) {
            start();
            return;
        }
        window.addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent event) {
                window.removeWindowListener(this);
                start();
            }
        });
    }

    private static void start() {
        Thread warm = new Thread(FirstOpenWarmup::run, "FeatherWand-FirstOpen-Warmup");
        warm.setDaemon(true);
        warm.setPriority(Thread.MIN_PRIORITY);
        warm.start();
    }

    static void run() {
        try {
            long started = System.nanoTime();
            int loaded = load(classNames(), FirstOpenWarmup.class.getClassLoader());
            ModelCapabilityCatalog.getInstance();
            // Loads the parser for skill files too. The panel reads the skills itself when it opens.
            SkillLibrary.load();
            // The panel asks for models and welcome cards as it opens. Setting up TLS for that is slow the
            // first time and competes with the interface thread. Creating a client sends nothing.
            HttpClient.newHttpClient();
            log.debug("Loaded {} classes for the first open in {} ms", loaded,
                    (System.nanoTime() - started) / 1_000_000);
        } catch (IOException | RuntimeException | LinkageError e) {
            log.debug("Could not prepare the first open of Feather Wand", e);
        }
    }

    /** Loads and links the classes, and returns how many. Names that this Java or platform lacks are skipped. */
    static int load(List<String> names, ClassLoader loader) {
        int loaded = 0;
        for (String name : names) {
            try {
                // Static initializers stay on the thread that first uses the class, because Swing code
                // may not run here. Asking for the methods makes Java verify and link the class.
                Class.forName(name, false, loader).getDeclaredMethods();
                loaded++;
            } catch (ClassNotFoundException | LinkageError e) {
                log.trace("Skipped {}", name, e);
            }
        }
        return loaded;
    }

    static List<String> classNames() throws IOException {
        try (InputStream in = FirstOpenWarmup.class.getResourceAsStream(CLASS_LIST)) {
            if (in == null) {
                throw new IOException("Missing " + CLASS_LIST);
            }
            return new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines()
                    .filter(line -> !line.isBlank() && !line.startsWith("#")).toList();
        }
    }
}
