package org.qainsights.jmeter.ai.gui;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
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
    private static final String CORRUPT_FILE_NAME = FILE_NAME + ".corrupt";
    private static final String LOCK_FILE_NAME = FILE_NAME + ".lock";
    private static final Object FILE_IO_LOCK = new Object();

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
                    "Saved %s (%s, ~%d clicks avoided) across %d actions with Feather Wand Super Key.",
                    formatDuration(totalSavedMs),
                    formatSpeedupPhrase(speedupFactor()),
                    totalClicksSaved,
                    totalRuns);
        }
    }

    private record Delta(
            Category category,
            int units,
            long baselineMs,
            long actualMs,
            long savedMs,
            long clicksSaved) { }

    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FeatherWand-SuperKey-Stats");
        t.setDaemon(true);
        return t;
    });

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            IO_EXECUTOR.shutdown();
            try {
                IO_EXECUTOR.awaitTermination(2, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "FeatherWand-SuperKey-Stats-Shutdown"));
    }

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
    private long mutationSeq;
    private long resetSeq;
    private boolean pendingReset;
    private Stored pendingDelta = emptyStored();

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

    /** Package-private test seam: replaces the shared singleton and returns the previous instance. */
    static CommandCenterStats setSharedForTest(CommandCenterStats replacement) {
        synchronized (CommandCenterStats.class) {
            CommandCenterStats previous = sharedInstance;
            sharedInstance = replacement;
            return previous;
        }
    }

    /** Warms up stats off the EDT so opening Super Key never blocks on disk I/O. */
    static void warmupAsync() {
        try {
            IO_EXECUTOR.submit(CommandCenterStats::shared);
        } catch (RejectedExecutionException ignored) {
            // JVM shutting down.
        }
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
        Delta delta = new Delta(category, safeUnits, baseline, clampedActual, saved, clicks);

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

            applyDelta(pendingDelta, delta);
            mutationSeq++;
        }
        scheduleSave(this::flushPending);
    }

    /** Resets both all-time and session statistics. */
    void reset() {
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
            pendingReset = true;
            pendingDelta = emptyStored();
            resetSeq++;
            mutationSeq++;
        }
        scheduleSave(this::flushPending);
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

    static String formatSpeedupPhrase(double factor) {
        String formatted = formatSpeedup(factor);
        return factor > 1.0 ? formatted + " faster" : formatted;
    }

    private void readFromDisk() {
        if (!Files.isRegularFile(file)) {
            return;
        }
        synchronized (FILE_IO_LOCK) {
            Stored stored = readStoredFile();
            if (stored == null) {
                return;
            }
            synchronized (this) {
                applyStoredLocked(stored);
            }
        }
    }

    private Stored readStoredFile() {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            return MAPPER.readValue(file.toFile(), Stored.class);
        } catch (Exception e) {
            log.debug("Super Key stats file unreadable; starting fresh", e);
            return null;
        }
    }

    private void applyStoredLocked(Stored stored) {
        totalRuns = Math.max(0L, stored.totalRuns);
        totalUnits = Math.max(0L, stored.totalUnits);
        totalBaselineMs = Math.max(0L, stored.totalBaselineMs);
        totalActualMs = Math.max(0L, stored.totalActualMs);
        totalSavedMs = Math.max(0L, stored.totalSavedMs);
        totalClicksSaved = Math.max(0L, stored.totalClicksSaved);
        for (Category c : Category.values()) {
            long[] bucket = categoryCounters.get(c);
            StoredCategory sc = stored.categories != null ? stored.categories.get(c.name()) : null;
            if (sc != null) {
                bucket[0] = Math.max(0L, sc.runs);
                bucket[1] = Math.max(0L, sc.units);
                bucket[2] = Math.max(0L, sc.savedMs);
            } else {
                bucket[0] = 0;
                bucket[1] = 0;
                bucket[2] = 0;
            }
        }
    }

    private static Stored emptyStored() {
        Stored s = new Stored();
        Map<String, StoredCategory> cats = new LinkedHashMap<>();
        for (Category c : Category.values()) {
            cats.put(c.name(), new StoredCategory());
        }
        s.categories = cats;
        return s;
    }

    private static Stored normalizeStored(Stored raw) {
        Stored s = emptyStored();
        if (raw == null) {
            return s;
        }
        s.totalRuns = Math.max(0L, raw.totalRuns);
        s.totalUnits = Math.max(0L, raw.totalUnits);
        s.totalBaselineMs = Math.max(0L, raw.totalBaselineMs);
        s.totalActualMs = Math.max(0L, raw.totalActualMs);
        s.totalSavedMs = Math.max(0L, raw.totalSavedMs);
        s.totalClicksSaved = Math.max(0L, raw.totalClicksSaved);
        if (raw.categories != null) {
            for (Category c : Category.values()) {
                StoredCategory src = raw.categories.get(c.name());
                if (src != null) {
                    StoredCategory dst = s.categories.get(c.name());
                    dst.runs = Math.max(0L, src.runs);
                    dst.units = Math.max(0L, src.units);
                    dst.savedMs = Math.max(0L, src.savedMs);
                }
            }
        }
        return s;
    }

    private static void applyDelta(Stored target, Delta delta) {
        target.totalRuns += 1;
        target.totalUnits += delta.units();
        target.totalBaselineMs += delta.baselineMs();
        target.totalActualMs += delta.actualMs();
        target.totalSavedMs += delta.savedMs();
        target.totalClicksSaved += delta.clicksSaved();
        StoredCategory sc = target.categories.computeIfAbsent(delta.category().name(), k -> new StoredCategory());
        sc.runs += 1;
        sc.units += delta.units();
        sc.savedMs += delta.savedMs();
    }

    private void scheduleSave(Runnable persistTask) {
        if (persistAsync) {
            try {
                IO_EXECUTOR.submit(persistTask);
            } catch (RejectedExecutionException e) {
                persistTask.run();
            }
        } else {
            persistTask.run();
        }
    }

    private Stored readStoredForMerge() throws IOException {
        if (!Files.exists(file)) {
            return emptyStored();
        }
        try {
            Stored parsed = MAPPER.readValue(file.toFile(), Stored.class);
            if (parsed != null) {
                return normalizeStored(parsed);
            }
            quarantineCorruptFileLocked(null);
            return emptyStored();
        } catch (JsonProcessingException e) {
            quarantineCorruptFileLocked(e);
            return emptyStored();
        }
    }

    private void quarantineCorruptFileLocked(Exception cause) throws IOException {
        Path backup = file.resolveSibling(CORRUPT_FILE_NAME);
        Files.move(file, backup, StandardCopyOption.REPLACE_EXISTING);
        log.warn("Backed up malformed Super Key stats file to {}", backup, cause);
    }

    private static void addStored(Stored target, Stored delta) {
        target.totalRuns += delta.totalRuns;
        target.totalUnits += delta.totalUnits;
        target.totalBaselineMs += delta.totalBaselineMs;
        target.totalActualMs += delta.totalActualMs;
        target.totalSavedMs += delta.totalSavedMs;
        target.totalClicksSaved += delta.totalClicksSaved;
        for (Category c : Category.values()) {
            StoredCategory src = delta.categories.get(c.name());
            if (src != null) {
                StoredCategory dst = target.categories.computeIfAbsent(c.name(), k -> new StoredCategory());
                dst.runs += src.runs;
                dst.units += src.units;
                dst.savedMs += src.savedMs;
            }
        }
    }

    private static void subtractStored(Stored target, Stored flushed) {
        target.totalRuns = Math.max(0L, target.totalRuns - flushed.totalRuns);
        target.totalUnits = Math.max(0L, target.totalUnits - flushed.totalUnits);
        target.totalBaselineMs = Math.max(0L, target.totalBaselineMs - flushed.totalBaselineMs);
        target.totalActualMs = Math.max(0L, target.totalActualMs - flushed.totalActualMs);
        target.totalSavedMs = Math.max(0L, target.totalSavedMs - flushed.totalSavedMs);
        target.totalClicksSaved = Math.max(0L, target.totalClicksSaved - flushed.totalClicksSaved);
        for (Category c : Category.values()) {
            StoredCategory src = flushed.categories.get(c.name());
            if (src != null) {
                StoredCategory dst = target.categories.computeIfAbsent(c.name(), k -> new StoredCategory());
                dst.runs = Math.max(0L, dst.runs - src.runs);
                dst.units = Math.max(0L, dst.units - src.units);
                dst.savedMs = Math.max(0L, dst.savedMs - src.savedMs);
            }
        }
    }

    private void flushPending() {
        withInterprocessLock(() -> {
            boolean doReset;
            Stored deltaToFlush;
            long capturedResetSeq;
            long capturedMutationSeq;
            synchronized (this) {
                if (!pendingReset && pendingDelta.totalRuns <= 0) {
                    return;
                }
                doReset = pendingReset;
                deltaToFlush = normalizeStored(pendingDelta);
                capturedResetSeq = resetSeq;
                capturedMutationSeq = mutationSeq;
            }

            Stored merged;
            if (doReset) {
                merged = normalizeStored(deltaToFlush);
            } else {
                merged = readStoredForMerge();
                addStored(merged, deltaToFlush);
            }
            writeAtomicallyLocked(merged);

            synchronized (this) {
                if (resetSeq == capturedResetSeq) {
                    if (doReset) {
                        pendingReset = false;
                    }
                    subtractStored(pendingDelta, deltaToFlush);
                    if (mutationSeq == capturedMutationSeq) {
                        applyStoredLocked(merged);
                    }
                }
            }
        });
    }

    @FunctionalInterface
    private interface IoAction {
        void run() throws IOException;
    }

    private void withInterprocessLock(IoAction action) {
        synchronized (FILE_IO_LOCK) {
            try {
                Path parent = file.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                Path lockFile = file.resolveSibling(LOCK_FILE_NAME);
                try (FileChannel channel = FileChannel.open(
                        lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                        FileLock ignored = channel.lock()) {
                    action.run();
                }
            } catch (IOException e) {
                log.debug("Could not persist Super Key stats", e);
            }
        }
    }

    private void writeAtomicallyLocked(Stored snapshot) throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmp = Files.createTempFile(parent != null ? parent : Path.of("."), FILE_NAME + ".", ".tmp");
        try {
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), snapshot);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            try {
                Files.deleteIfExists(tmp);
            } catch (IOException ignored) {
                // Best-effort cleanup of temp file.
            }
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
