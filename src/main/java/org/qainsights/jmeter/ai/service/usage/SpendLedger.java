package org.qainsights.jmeter.ai.service.usage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.TreeMap;
import java.util.function.Supplier;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.qainsights.jmeter.ai.service.reasoning.ModelCapabilityCatalog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Estimated spend on paid model calls, kept per day and model in
 * {@code ~/.jmeter-ai/spend.json} so daily and monthly totals survive a
 * JMeter restart. The conversation total is held in memory only.
 * <p>
 * Costs are list prices from the vendored model catalog; calls to models
 * without a catalog price are counted separately and add no cost.
 */
public final class SpendLedger {

    /** JVM system property that overrides the ledger file. */
    public static final String FILE_PROPERTY = "jmeter.ai.spend.file";

    private static final Logger log = LoggerFactory.getLogger(SpendLedger.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int KEEP_DAYS = 62;
    private static final ThreadLocal<String> RUN_MODEL = new ThreadLocal<>();
    private static volatile SpendLedger instance;

    private final Path file;
    private final Supplier<LocalDate> clock;
    private final TreeMap<LocalDate, Map<String, Double>> days = new TreeMap<>();
    private long loadedStamp = Long.MIN_VALUE;
    private double conversationUsd;
    private int unpricedCalls;

    public SpendLedger(Path file, Supplier<LocalDate> clock) {
        this.file = file;
        this.clock = clock;
    }

    public static SpendLedger getInstance() {
        SpendLedger current = instance;
        if (current == null) {
            synchronized (SpendLedger.class) {
                current = instance;
                if (current == null) {
                    String override = System.getProperty(FILE_PROPERTY, "").trim();
                    Path path = override.isEmpty()
                            ? Path.of(System.getProperty("user.home"), ".jmeter-ai", "spend.json")
                            : Path.of(override);
                    current = new SpendLedger(path, LocalDate::now);
                    instance = current;
                }
            }
        }
        return current;
    }

    /** List-price cost of one call, or empty when the catalog has no price for the model. */
    public static OptionalDouble price(String model, long inputTokens, long outputTokens) {
        var caps = ModelCapabilityCatalog.getInstance().capabilities(model);
        if (caps.isEmpty() || !caps.get().hasCost()) {
            return OptionalDouble.empty();
        }
        return OptionalDouble.of(
                (inputTokens * caps.get().getCostIn() + outputTokens * caps.get().getCostOut()) / 1_000_000.0);
    }

    /**
     * Prices the agent turns made on the calling thread against {@code model}
     * until the returned handle is closed.
     */
    public static AutoCloseable pricingRunAs(String model) {
        RUN_MODEL.set(model);
        return RUN_MODEL::remove;
    }

    /** Records one agent turn made inside {@link #pricingRunAs}; ignored elsewhere. */
    public static void recordRunTurn(long inputTokens, long outputTokens) {
        String model = RUN_MODEL.get();
        if (model != null) {
            getInstance().record(model, inputTokens, outputTokens);
        }
    }

    /** Records one completed call. Returns its cost, or empty when the model has no price. */
    public OptionalDouble record(String model, long inputTokens, long outputTokens) {
        if (inputTokens < 0 || outputTokens < 0 || (inputTokens == 0 && outputTokens == 0)) {
            return OptionalDouble.empty();
        }
        OptionalDouble cost = price(model, inputTokens, outputTokens);
        synchronized (this) {
            if (cost.isEmpty()) {
                unpricedCalls++;
                return cost;
            }
            load();
            conversationUsd += cost.getAsDouble();
            days.computeIfAbsent(clock.get(), day -> new LinkedHashMap<>())
                    .merge(model == null ? "" : model, cost.getAsDouble(), Double::sum);
            save();
        }
        return cost;
    }

    public synchronized double conversationUsd() {
        return conversationUsd;
    }

    public synchronized double todayUsd() {
        load();
        return sum(days.getOrDefault(clock.get(), Map.of()));
    }

    public synchronized double monthUsd() {
        return monthByModel().values().stream().mapToDouble(Double::doubleValue).sum();
    }

    /** This calendar month's spend per model, highest first. */
    public synchronized Map<String, Double> monthByModel() {
        load();
        YearMonth month = YearMonth.from(clock.get());
        Map<String, Double> totals = new LinkedHashMap<>();
        days.forEach((day, models) -> {
            if (YearMonth.from(day).equals(month)) {
                models.forEach((model, usd) -> totals.merge(model, usd, Double::sum));
            }
        });
        Map<String, Double> sorted = new LinkedHashMap<>();
        totals.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .forEach(entry -> sorted.put(entry.getKey(), entry.getValue()));
        return sorted;
    }

    /** Calls since the last conversation reset that could not be priced. */
    public synchronized int unpricedCalls() {
        return unpricedCalls;
    }

    public synchronized void resetConversation() {
        conversationUsd = 0;
        unpricedCalls = 0;
    }

    private static double sum(Map<String, Double> models) {
        return models.values().stream().mapToDouble(Double::doubleValue).sum();
    }

    /** Re-reads the file when another JMeter instance has written it since the last read. */
    private void load() {
        long stamp = stamp();
        if (stamp == loadedStamp) {
            return;
        }
        loadedStamp = stamp;
        days.clear();
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            JsonNode root = MAPPER.readTree(Files.readString(file, StandardCharsets.UTF_8));
            Iterator<Map.Entry<String, JsonNode>> dayIt = root.path("days").fields();
            while (dayIt.hasNext()) {
                Map.Entry<String, JsonNode> day = dayIt.next();
                Map<String, Double> models = new LinkedHashMap<>();
                day.getValue().fields().forEachRemaining(model -> {
                    double usd = model.getValue().asDouble(0);
                    if (usd > 0 && Double.isFinite(usd)) {
                        models.put(model.getKey(), usd);
                    }
                });
                try {
                    days.put(LocalDate.parse(day.getKey()), models);
                } catch (DateTimeParseException e) {
                    // skip a day key that is not a date
                }
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Could not read the spend ledger {}: {}", file, e.getMessage());
        }
    }

    private long stamp() {
        try {
            return Files.isRegularFile(file)
                    ? Files.getLastModifiedTime(file).toMillis() * 31 + Files.size(file) : -1;
        } catch (IOException e) {
            return -1;
        }
    }

    private void save() {
        LocalDate oldest = clock.get().minusDays(KEEP_DAYS);
        days.headMap(oldest).clear();
        ObjectNode root = MAPPER.createObjectNode();
        ObjectNode daysNode = root.putObject("days");
        days.forEach((day, models) -> {
            ObjectNode dayNode = daysNode.putObject(day.toString());
            models.forEach(dayNode::put);
        });
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temp, MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(root),
                    StandardCharsets.UTF_8);
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            loadedStamp = stamp();
        } catch (IOException | RuntimeException e) {
            log.warn("Could not save the spend ledger {}: {}", file, e.getMessage());
        }
    }
}
