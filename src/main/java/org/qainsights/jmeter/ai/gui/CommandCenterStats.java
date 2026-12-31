package org.qainsights.jmeter.ai.gui;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Local, privacy-preserving productivity stats for Super Key.
 * <p>
 * Measures each real Super Key invocation duration against conservative manual JMeter baselines
 * (KLM-GOMS menu/tree/terminal timings) and persists all-time totals atomically at
 * {@code ~/.jmeter-ai/superkey-stats.json} on a background thread (zero EDT I/O).
 */
final class CommandCenterStats {

    private static final Logger log = LoggerFactory.getLogger(CommandCenterStats.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String FILE_NAME = "superkey-stats.json";

    static final long MIN_ACTUAL_MS = 250L;
    static final long MAX_ACTUAL_MS = 15_000L;
    static final long FOOTER_BADGE_THRESHOLD_MS = 5_000L;

    enum Category {
        ELEMENTS("JMeter Elements", 4_500L, 3),
        ACTIONS("JMeter Actions", 3_000L, 2),
        PLAN_JUMPS("In-Plan Jumps", 3_500L, 2),
        GIT("Git Commands", 8_000L, 3),
        FEATHER_WAND("Feather Wand", 3_000L, 2);

        final String label;
        final long baselineMsPerUnit;
        final int clicksPerUnit;

        Category(String label, long baselineMsPerUnit, int clicksPerUnit) {
            this.label = label;
            this.baselineMsPerUnit = baselineMsPerUnit;
            this.clicksPerUnit = clicksPerUnit;
        }

        static Category fromKind(CommandPalette.Kind kind) {
            if (kind == null) {
                return FEATHER_WAND;
            }
            return switch (kind) {
                case JMETER_ELEMENT -> ELEMENTS;
                case JMETER_ACTION -> ACTIONS;
                case PLAN_NODE -> PLAN_JUMPS;
                case GIT -> GIT;
                case FEATHER_WAND, ASK_AI -> FEATHER_WAND;
            };
        }
    }

    record CategorySnapshot(Category category, long runs, long units, long savedMs) { }

    record Snapshot(
            long totalRuns,
            long totalUnits,
            long totalBaselineMs,
            long totalActualMs,
            long totalSavedMs,
            long totalClicksSaved,
            long sessionRuns,
            long sessionSavedMs,
            Map<Category, CategorySnapshot> byCategory) {

        double speedupFactor() {
            if (totalRuns <= 0 || totalActualMs <= 0) {
                return 0.0;
            }
            return (double) totalBaselineMs / (double) totalActualMs;
        }

        long avgActualMs() {
            return totalRuns <= 0 ? 0L : totalActualMs / totalRuns;
        }

        String footerBadgeText() {
            if (totalSavedMs < FOOTER_BADGE_THRESHOLD_MS || totalRuns <= 0) {
                return "";
            }
            return formatCompactDuration(totalSavedMs) + " saved \u00B7 " + formatSpeedup(speedupFactor());
        }

        String shareableSummary() {
            if (totalRuns <= 0) {
                return "No Super Key actions recorded yet.";
            }
            return String.format(Locale.US,
                    "Saved %s (%s faster, ~%d clicks avoided) across %d actions with Feather Wand Super Key.",
                    formatDuration(totalSavedMs),
                    formatSpeedup(speedupFactor()),
                    totalClicksSaved,
                    totalRuns);
        }
    }

    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FeatherWand-SuperKey-Stats");
        t.setDaemon(true);
        return t;
    });

    private static volatile CommandCenterStats sharedInstance;

    private final Path file;
    private final boolean persistAsync;

    private long totalRuns;
    private long totalUnits;
    private long totalBaselineMs;
    private long totalActualMs;
    private long totalSavedMs;
    private long totalClicksSaved;

    private long sessionRuns;
    private long sessionSavedMs;

    private final EnumMap<Category, long[]> categoryCounters = new EnumMap<>(Category.class);

    private CommandCenterStats(Path file, boolean persistAsync) {
        this.file = file;
        this.persistAsync = persistAsync;
        for (Category c : Category.values()) {
            // [0]=runs, [1]=units, [2]=savedMs
            categoryCounters.put(c, new long[3]);
        }
    }

    /** Returns the shared singleton, loading lazily from {@code ~/.jmeter-ai/superkey-stats.json}. */
    static CommandCenterStats shared() {
        CommandCenterStats inst = sharedInstance;
        if (inst == null) {
            synchronized (CommandCenterStats.class) {
                inst = sharedInstance;
                if (inst == null) {
                    inst = load(defaultDir(), true);
                    sharedInstance = inst;
                }
            }
        }
        return inst;
    }

    /** Warms up stats off the EDT so opening Super Key never blocks on disk I/O. */
    static void warmupAsync() {
        IO_EXECUTOR.submit(CommandCenterStats::shared);
    }

    /** Package-private seam for tests (synchronous persistence in a temp dir). */
    static CommandCenterStats load(Path dir) {
        return load(dir, false);
    }

    private static CommandCenterStats load(Path dir, boolean persistAsync) {
        CommandCenterStats stats = new CommandCenterStats(dir.resolve(FILE_NAME), persistAsync);
        stats.readFromDisk();
        return stats;
    }

    private static Path defaultDir() {
        return Path.of(System.getProperty("user.home"), ".jmeter-ai");
    }

    /** Records one completed Super Key invocation. */
    void record(Category category, int units, long rawActualMs) {
        if (category == null) {
            return;
        }
        int safeUnits = Math.max(1, units);
        long clampedActual = Math.max(MIN_ACTUAL_MS, Math.min(MAX_ACTUAL_MS, rawActualMs));
        long baseline = category.baselineMsPerUnit * safeUnits;
        long saved = Math.max(0L, baseline - clampedActual);
        long clicks = (long) category.clicksPerUnit * safeUnits;

        Stored toSave;
        synchronized (this) {
            totalRuns++;
            totalUnits += safeUnits;
            totalBaselineMs += baseline;
            totalActualMs += clampedActual;
            totalSavedMs += saved;
            totalClicksSaved += clicks;

            sessionRuns++;
            sessionSavedMs += saved;

            long[] bucket = categoryCounters.get(category);
            bucket[0] += 1;
            bucket[1] += safeUnits;
            bucket[2] += saved;

            toSave = toStoredLocked();
        }
        scheduleSave(toSave);
    }

    /** Resets both all-time and session statistics. */
    void reset() {
        Stored toSave;
        synchronized (this) {
            totalRuns = 0;
            totalUnits = 0;
            totalBaselineMs = 0;
            totalActualMs = 0;
            totalSavedMs = 0;
            totalClicksSaved = 0;
            sessionRuns = 0;
            sessionSavedMs = 0;
            for (long[] bucket : categoryCounters.values()) {
                bucket[0] = 0;
                bucket[1] = 0;
                bucket[2] = 0;
            }
            toSave = toStoredLocked();
        }
        scheduleSave(toSave);
    }

    synchronized Snapshot snapshot() {
        EnumMap<Category, CategorySnapshot> map = new EnumMap<>(Category.class);
        for (Category c : Category.values()) {
            long[] bucket = categoryCounters.get(c);
            map.put(c, new CategorySnapshot(c, bucket[0], bucket[1], bucket[2]));
        }
        return new Snapshot(
                totalRuns,
                totalUnits,
                totalBaselineMs,
                totalActualMs,
                totalSavedMs,
                totalClicksSaved,
                sessionRuns,
                sessionSavedMs,
                map);
    }

    static String formatDuration(long ms) {
        long totalSeconds = Math.max(0L, Math.round(ms / 1000.0));
        if (totalSeconds < 60) {
            return totalSeconds + "s";
        }
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        if (hours > 0) {
            return minutes > 0 ? hours + "h " + minutes + "m" : hours + "h";
        }
        return seconds > 0 ? minutes + "m " + seconds + "s" : minutes + "m";
    }

    static String formatCompactDuration(long ms) {
        long totalSeconds = Math.max(0L, Math.round(ms / 1000.0));
        if (totalSeconds < 60) {
            return totalSeconds + "s";
        }
        if (totalSeconds < 3600) {
            return (totalSeconds / 60) + "m";
        }
        double hours = totalSeconds / 3600.0;
        return String.format(Locale.US, "%.1fh", hours);
    }

    static String formatSpeedup(double factor) {
        if (factor <= 0.0) {
            return "\u2014";
        }
        return String.format(Locale.US, "%.1f\u00D7", factor);
    }

    private synchronized void readFromDisk() {
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            Stored stored = MAPPER.readValue(file.toFile(), Stored.class);
            if (stored == null) {
                return;
            }
            totalRuns = Math.max(0L, stored.totalRuns);
            totalUnits = Math.max(0L, stored.totalUnits);
            totalBaselineMs = Math.max(0L, stored.totalBaselineMs);
            totalActualMs = Math.max(0L, stored.totalActualMs);
            totalSavedMs = Math.max(0L, stored.totalSavedMs);
            totalClicksSaved = Math.max(0L, stored.totalClicksSaved);
            if (stored.categories != null) {
                for (Category c : Category.values()) {
                    StoredCategory sc = stored.categories.get(c.name());
                    if (sc != null) {
                        long[] bucket = categoryCounters.get(c);
                        bucket[0] = Math.max(0L, sc.runs);
                        bucket[1] = Math.max(0L, sc.units);
                        bucket[2] = Math.max(0L, sc.savedMs);
                    }
                }
            }
        } catch (Exception e) {
            log.debug("Super Key stats file unreadable; starting fresh", e);
        }
    }

    private Stored toStoredLocked() {
        Stored s = new Stored();
        s.totalRuns = totalRuns;
        s.totalUnits = totalUnits;
        s.totalBaselineMs = totalBaselineMs;
        s.totalActualMs = totalActualMs;
        s.totalSavedMs = totalSavedMs;
        s.totalClicksSaved = totalClicksSaved;
        Map<String, StoredCategory> cats = new LinkedHashMap<>();
        for (Category c : Category.values()) {
            long[] bucket = categoryCounters.get(c);
            StoredCategory sc = new StoredCategory();
            sc.runs = bucket[0];
            sc.units = bucket[1];
            sc.savedMs = bucket[2];
            cats.put(c.name(), sc);
        }
        s.categories = cats;
        return s;
    }

    private void scheduleSave(Stored snapshot) {
        if (persistAsync) {
            IO_EXECUTOR.submit(() -> writeAtomically(snapshot));
        } else {
            writeAtomically(snapshot);
        }
    }

    private void writeAtomically(Stored snapshot) {
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = file.resolveSibling(FILE_NAME + ".tmp");
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), snapshot);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.debug("Could not persist Super Key stats", e);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static final class Stored {
        public long totalRuns;
        public long totalUnits;
        public long totalBaselineMs;
        public long totalActualMs;
        public long totalSavedMs;
        public long totalClicksSaved;
        public Map<String, StoredCategory> categories;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static final class StoredCategory {
        public long runs;
        public long units;
        public long savedMs;
    }
}
