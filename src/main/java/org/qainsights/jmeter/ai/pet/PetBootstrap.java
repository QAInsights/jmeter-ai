package org.qainsights.jmeter.ai.pet;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.util.function.Supplier;
import javax.swing.JFrame;
import javax.swing.JLayeredPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import org.apache.jmeter.gui.GuiPackage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One-time wiring for the JMeter pet. Reads {@link PetConfig} from JMeter properties,
 * loads the configured pet's spritesheet, registers the test monitor, and installs the
 * overlay on the JMeter main frame once it exists. Any problem (feature disabled,
 * headless, missing spritesheet) quietly skips the pet - it must never break startup.
 */
public final class PetBootstrap {
    private static final Logger log = LoggerFactory.getLogger(PetBootstrap.class);

    static final int INSTALL_RETRY_DELAY_MS = 1000;
    static final int MAX_INSTALL_ATTEMPTS = 120;

    private static boolean initialized;
    private static PetAnimator sharedAnimator;
    private static PetTestMonitor sharedMonitor;
    private static PetOverlay sharedOverlay;
    private static PetConfig runningConfig;
    /** Chat activity independent of whether an animator currently exists. */
    private static boolean chatBusy;
    /** A pet or scale change requested while a test run is still in progress. */
    private static PetConfig pendingConfig;
    /** Bumped by {@link #stop()} so a retry cannot install an overlay that was retired. */
    private static int installGeneration;

    private PetBootstrap() {
    }

    /** The running pet's animator, or null when the pet is disabled/headless. */
    public static synchronized PetAnimator animator() {
        return sharedAnimator;
    }

    /** Applies a chat activity callback to whichever animator is current under the bootstrap lock. */
    public static synchronized void setChatBusy(boolean busy) {
        chatBusy = busy;
        if (sharedAnimator == null) {
            return;
        }
        if (busy) {
            sharedAnimator.onBusyStarted();
        } else {
            sharedAnimator.onBusyEnded();
        }
    }

    /** Idempotent entry point, called once from the plugin's menu creator. */
    public static synchronized void initialize() {
        if (initialized) {
            return;
        }
        initialized = true;
        try {
            start(PetConfig.fromJMeterProperties(), PetSpriteSheet::load);
        } catch (RuntimeException e) {
            log.warn("Pet initialization failed: {}", e.toString());
        }
    }

    /** Resets the idempotency guard and releases any live pet; test use only. */
    static synchronized void resetForTest() {
        stop();
        chatBusy = false;
        initialized = false;
    }

    /**
     * Applies the live configuration: starts the pet when newly enabled, stops it when disabled,
     * and restarts it when the pet or its scale changed. Called when Settings saves a pet value,
     * so a change takes effect without a JMeter restart.
     */
    public static void applyConfig() {
        applyConfig(false, null);
    }

    /** Reloads the live pet even when its saved configuration values are unchanged. */
    public static void reloadConfig() {
        applyConfig(true, null);
    }

    /** Applies the live configuration using an already validated custom sheet when it matches. */
    public static void applyConfig(PetSpriteSheet preloadedCustomSheet) {
        applyConfig(false, preloadedCustomSheet);
    }

    /** Reloads the live pet using an already validated custom sheet when it matches. */
    public static void reloadConfig(PetSpriteSheet preloadedCustomSheet) {
        applyConfig(true, preloadedCustomSheet);
    }

    private static synchronized void applyConfig(boolean forceReload, PetSpriteSheet preloadedCustomSheet) {
        PetConfig config = PetConfig.fromJMeterProperties();
        SheetLoader sheetLoader = sheetLoader(preloadedCustomSheet, config.getCustomPath());
        boolean running = sharedAnimator != null;
        boolean sameConfig = !forceReload && running && runningConfig != null
                && runningConfig.getPetName().equals(config.getPetName())
                && runningConfig.getCustomPath().equals(config.getCustomPath())
                && runningConfig.getScale() == config.getScale();
        try {
            if (config.isEnabled() && !running) {
                start(config, sheetLoader);
            } else if (config.isEnabled() && !sameConfig) {
                if (sharedMonitor != null && sharedMonitor.isRunActive()) {
                    pendingConfig = config;
                    log.info("Pet change waits until the current test run ends.");
                    return;
                }
                restart(config, sheetLoader);
            } else if (config.isEnabled() && sameConfig) {
                // Reverting to the running pet cancels a change deferred earlier in this run.
                pendingConfig = null;
            } else if (!config.isEnabled() && running) {
                stop();
            }
        } catch (RuntimeException e) {
            log.warn("Pet reconfiguration failed: {}", e.toString());
        }
    }

    /** Called after a tracked run ends, so a deferred pet change can replace the monitor. */
    static void runEnded(PetTestMonitor monitor) {
        synchronized (PetBootstrap.class) {
            if (pendingConfig == null || monitor != sharedMonitor) {
                return;
            }
        }
        Runnable replace = () -> {
            synchronized (PetBootstrap.class) {
                if (monitor != sharedMonitor || pendingConfig == null) {
                    return;
                }
                PetConfig next = pendingConfig;
                pendingConfig = null;
                PetConfig current = PetConfig.fromJMeterProperties();
                if (sameConfig(next, current)) {
                    restart(next, PetSpriteSheet::load);
                }
            }
        };
        if (SwingUtilities.isEventDispatchThread()) {
            replace.run();
            return;
        }
        try {
            // PetView and PetOverlay are Swing objects; build them on the EDT while the
            // engine thread waits, so the replacement is complete before the next run can start.
            SwingUtilities.invokeAndWait(replace);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Pet restart after the test run was interrupted.");
        } catch (InvocationTargetException e) {
            log.warn("Pet restart after the test run failed: {}", e.getCause());
        }
    }

    private static boolean sameConfig(PetConfig left, PetConfig right) {
        return left.isEnabled() == right.isEnabled()
                && left.getPetName().equals(right.getPetName())
                && left.getCustomPath().equals(right.getCustomPath())
                && left.getScale() == right.getScale();
    }

    /** Replaces the running pet under the same class lock used by chat activity callbacks. */
    private static synchronized void restart(PetConfig config, SheetLoader sheetLoader) {
        boolean resumeChatBusy = chatBusy;
        stop();
        if (start(config, sheetLoader) && resumeChatBusy && sharedAnimator != null) {
            sharedAnimator.resumeChatBusy();
        }
    }

    /** Stops the pet: retires the test monitor and removes the overlay. */
    static synchronized void stop() {
        installGeneration++;
        pendingConfig = null;
        PetTestMonitor monitor = sharedMonitor;
        if (monitor != null) {
            monitor.retire();
        }
        PetOverlay overlay = sharedOverlay;
        if (overlay != null) {
            if (SwingUtilities.isEventDispatchThread()) {
                overlay.uninstall();
            } else {
                SwingUtilities.invokeLater(overlay::uninstall);
            }
        }
        sharedAnimator = null;
        sharedMonitor = null;
        sharedOverlay = null;
        runningConfig = null;
        log.info("Pet stopped.");
    }

    /** Loads the spritesheet selected by a pet configuration; indirection point for tests. */
    interface SheetLoader {
        PetSpriteSheet load(PetConfig config) throws IOException;
    }

    private static SheetLoader sheetLoader(PetSpriteSheet preloadedCustomSheet, String preloadedPath) {
        if (preloadedCustomSheet == null) {
            return PetSpriteSheet::load;
        }
        return config -> {
            if (config.isCustom() && config.getCustomPath().equals(preloadedPath)) {
                return preloadedCustomSheet;
            }
            return PetSpriteSheet.load(config);
        };
    }

    private static PetSpriteSheet loadSheet(PetConfig config, SheetLoader sheetLoader) throws IOException {
        try {
            return sheetLoader.load(config);
        } catch (IOException e) {
            if (!config.isCustom()) {
                throw e;
            }
            log.warn("Custom pet atlas could not be loaded; falling back to '{}': {}",
                    PetConfig.DEFAULT_PET, e.toString());
            return sheetLoader.load(PetConfig.parse("true", PetConfig.DEFAULT_PET,
                    Double.toString(config.getScale()), ""));
        }
    }

    /**
     * Wires up the pet for the given configuration. Returns {@code true} when the pet
     * was actually started.
     */
    static boolean start(PetConfig config, SheetLoader sheetLoader) {
        if (!config.isEnabled()) {
            return false;
        }
        if (GraphicsEnvironment.isHeadless()) {
            log.info("Pet is enabled but the environment is headless; skipping.");
            return false;
        }
        PetSpriteSheet sheet;
        try {
            sheet = loadSheet(config, sheetLoader);
        } catch (IOException e) {
            log.warn("Pet '{}' could not be loaded: {}", config.getPetName(), e.toString());
            return false;
        }
        PetAnimator animator = new PetAnimator(sheet::frameCount);
        PetSampleTap sampleTap = new PetSampleTap(animator::onSampleFailure);
        PetTestMonitor monitor = new PetTestMonitor(animator, sampleTap, PetSampleTap::findListenersInRunTree);
        PetOverlay overlay = new PetOverlay(new PetView(sheet, animator, config.getScale()));
        synchronized (PetBootstrap.class) {
            sharedAnimator = animator;
            sharedMonitor = monitor;
            sharedOverlay = overlay;
            runningConfig = config;
            if (chatBusy) {
                animator.resumeChatBusy();
            }
        }
        monitor.register();
        final int generation;
        synchronized (PetBootstrap.class) {
            generation = installGeneration;
        }
        scheduleInstall(overlay, PetBootstrap::findMainFrameLayeredPane, 0, generation);
        log.info("Pet '{}' is on its way to the bottom-left corner.", config.getPetName());
        return true;
    }

    /** The JMeter main frame's layered pane, or null while the GUI is still starting. */
    static JLayeredPane findMainFrameLayeredPane() {
        GuiPackage gui = GuiPackage.getInstance();
        JFrame mainFrame = gui == null ? null : gui.getMainFrame();
        return mainFrame == null ? null : mainFrame.getLayeredPane();
    }

    /**
     * Installs the overlay on the EDT as soon as the pane source yields a pane,
     * retrying every {@link #INSTALL_RETRY_DELAY_MS} while the GUI finishes starting.
     */
    static void scheduleInstall(PetOverlay overlay, Supplier<JLayeredPane> paneSource, int attempt) {
        final int generation;
        synchronized (PetBootstrap.class) {
            generation = installGeneration;
        }
        scheduleInstall(overlay, paneSource, attempt, generation);
    }

    private static void scheduleInstall(PetOverlay overlay, Supplier<JLayeredPane> paneSource,
                                        int attempt, int generation) {
        SwingUtilities.invokeLater(() -> {
            if (!installStillCurrent(overlay, generation)) {
                return;
            }
            JLayeredPane pane = paneSource.get();
            if (pane != null) {
                if (installStillCurrent(overlay, generation)) {
                    overlay.install(pane);
                }
            } else if (attempt < MAX_INSTALL_ATTEMPTS) {
                Timer retry = new Timer(INSTALL_RETRY_DELAY_MS,
                        e -> scheduleInstall(overlay, paneSource, attempt + 1, generation));
                retry.setRepeats(false);
                retry.start();
            } else {
                log.warn("Pet gave up waiting for the JMeter main frame.");
            }
        });
    }

    private static boolean installStillCurrent(PetOverlay overlay, int generation) {
        synchronized (PetBootstrap.class) {
            if (generation != installGeneration) {
                return false;
            }
            return sharedOverlay == null || sharedOverlay == overlay;
        }
    }
}
