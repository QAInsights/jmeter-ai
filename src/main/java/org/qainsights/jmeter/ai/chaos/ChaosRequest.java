package org.qainsights.jmeter.ai.chaos;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What {@code @chaos 300 ms delay on payment for 2 min, p95 under 800 ms} asks for. Read without AI.
 * {@code search} is set when it asks for the breaking point, with levels that were not given filled in.
 * Values that were not given are empty; {@code unread} is the part that was not understood.
 */
public record ChaosRequest(Optional<ChaosPreset> preset, Optional<Integer> amount, Optional<String> app,
                           Optional<Duration> fault, Optional<Long> p95Millis, Optional<Double> maxErrorPercent,
                           Optional<ChaosLevels.Range> search, String unread) {

    private static final String NUMBER = "(\\d+(?:\\.\\d+)?)\\s*";
    private static final String TIME = NUMBER + "(ms|milliseconds?|s|secs?|seconds?|m|mins?|minutes?|h|hours?)\\b";
    private static final String LIMIT = "(?:<=?|under|below|less than|at most|up to|within|max)\\s*";
    private static final Pattern P95 = Pattern.compile("\\bp95\\s*(?:is\\s+)?" + LIMIT + TIME);
    private static final Pattern ERRORS = Pattern.compile("\\berrors?(?:\\s+rate)?\\s*" + LIMIT + NUMBER + "%");
    private static final Pattern BREAKING_POINT =
            Pattern.compile("\\b(?:find\\s+)?(?:the\\s+)?breaking[ -]point\\b(?:\\s+(?:for|with))?");
    private static final String AMOUNT = NUMBER + "(%|(?:ms|milliseconds?|s|secs?|seconds?)\\b)";
    private static final Pattern UP_TO = Pattern.compile("\\bup\\s+to\\s+" + AMOUNT);
    private static final Pattern STEP = Pattern.compile("\\b(?:in\\s+)?(?:steps\\s+of|by)\\s+" + AMOUNT);
    private static final Pattern OF_APP = Pattern.compile("\\bof\\s+(?:the\\s+)?(?!\\d)(?<app>[a-z][a-z0-9._-]*)");
    /** Not "for 50 ms", as faults last at least 1 s, and not "for 2 s delay", which is the size of the fault. */
    private static final Pattern DURATION = Pattern.compile("\\bfor\\s+(?!\\d[\\d.]*\\s*(?:(?:ms|milliseconds?)\\b"
            + "|(?:s|secs?|seconds?)\\s+(?:of\\s+)?(?:network\\s+)?(?:delay|latency)\\b(?!\\s+of\\s+\\d)))" + TIME);
    private static final Pattern APP = Pattern.compile("\\b(?:on|in|to|against)\\s+(?:the\\s+)?"
            + "(?!" + NUMBER + "%|" + TIME + "(?!-|\\.\\w))(?<app>[a-z0-9][a-z0-9._-]*)");
    private static final Pattern KILL = Pattern.compile("\\b(?:pod[ -]kill|kill(?:\\s+(?:a|one|the))?(?:\\s+pods?)?)\\b");
    private static final Pattern FAILURE = Pattern.compile("\\bpod[ -]?(?:failures?|down|outage)\\b");
    private static final Pattern DELAY = Pattern.compile("\\b(?:network\\s+)?(?:delay|latency)\\b(?:\\s+of)?");
    private static final Pattern LOSS = Pattern.compile("\\b(?:packet|network)\\s+loss\\b(?:\\s+of)?");
    private static final Pattern CPU = Pattern.compile("\\bcpu(?:\\s+(?:stress|load))?\\b(?:\\s+(?:of|at))?");
    private static final Pattern MILLIS = Pattern.compile("(?<![\\w.])" + TIME);
    private static final Pattern PERCENT = Pattern.compile("(?<![\\w.])" + NUMBER + "%");

    public static ChaosRequest parse(String text) {
        Reader reader = new Reader(text.toLowerCase(Locale.ROOT).replaceFirst("^\\s*@chaos\\b", " "));
        Optional<Long> p95 = reader.take(P95).map(m -> millis(m.group(1), m.group(2))).filter(ms -> ms > 0);
        Optional<Double> errors = reader.take(ERRORS).map(m -> Double.parseDouble(m.group(1)));
        Optional<Duration> fault = reader.take(DURATION).map(m -> Duration.ofMillis(millis(m.group(1), m.group(2))));
        boolean breakingPoint = reader.take(BREAKING_POINT).isPresent();
        Optional<Matcher> upTo = breakingPoint ? reader.take(UP_TO) : Optional.empty();
        Optional<Matcher> step = breakingPoint ? reader.take(STEP) : Optional.empty();
        // Before the fault, so that an app called cpu-service does not ask for CPU load.
        Optional<String> app = reader.take(APP).map(m -> m.group("app"));

        if (breakingPoint && app.isEmpty()) {
            app = reader.take(OF_APP).map(m -> m.group("app"));
        }

        ChaosPreset preset = null;
        if (reader.take(LOSS).isPresent()) {
            preset = ChaosPreset.LOSS;
        } else if (reader.take(DELAY).isPresent()) {
            preset = ChaosPreset.DELAY;
        } else if (reader.take(CPU).isPresent()) {
            preset = ChaosPreset.CPU;
        } else if (reader.take(FAILURE).isPresent()) {
            preset = ChaosPreset.POD_FAILURE;
        } else if (reader.take(KILL).isPresent()) {
            preset = ChaosPreset.POD_KILL;
        }
        Optional<Integer> amount = Optional.empty();
        String unusable = "";
        if (preset != null && preset.hasAmount()) {
            Optional<Matcher> given = reader.take(preset == ChaosPreset.DELAY ? MILLIS : PERCENT);
            if (given.isPresent()) {
                double value = value(given.get());
                amount = Optional.of(allowed(preset, value));
                unusable = amount.get() == value ? "" : given.get().group().trim();
            }
        }
        Optional<ChaosLevels.Range> search = Optional.empty();
        String unread = (reader.leftover() + " " + unusable).trim();
        if (breakingPoint) {
            preset = preset == null ? ChaosPreset.DELAY : preset;
            try {
                if (!preset.hasAmount()) {
                    throw new IllegalArgumentException(preset + " has no levels");
                }
                search = Optional.of(ChaosLevels.Range.spread(preset, amount.orElse(0), level(preset, step),
                        level(preset, upTo)));
            } catch (IllegalArgumentException e) {
                String levels = Stream.of(step, upTo).flatMap(Optional::stream).map(m -> m.group().trim())
                        .collect(Collectors.joining(" "));
                unread = (unread + " " + (levels.isEmpty() ? "breaking point" : levels)).trim();
                // Still a search, so the range can be corrected instead of one level being tested.
                search = preset.hasAmount() ? Optional.of(searchFrom(preset, amount.orElse(0))) : Optional.empty();
                if (amount.isPresent() && search.isPresent() && search.get().from() != amount.get()) {
                    unread += " from " + amount.get() + " " + preset.unit();
                }
            }
        }
        return new ChaosRequest(Optional.ofNullable(preset), amount, app, fault, p95, errors, search, unread);
    }

    /** The usual levels from there, or from the usual start when nothing higher is allowed. */
    private static ChaosLevels.Range searchFrom(ChaosPreset preset, int from) {
        return from < preset.maxAmount() ? ChaosLevels.Range.spread(preset, from, 0, 0) : preset.searchRange();
    }

    /** @return 0 when it was not given */
    private static int level(ChaosPreset preset, Optional<Matcher> given) {
        if (given.isEmpty()) {
            return 0;
        }
        boolean percent = given.get().group(2).equals("%");
        if (percent == (preset == ChaosPreset.DELAY)) {
            throw new IllegalArgumentException("Wrong unit");
        }
        double value = value(given.get());
        if (allowed(preset, value) != value) {
            throw new IllegalArgumentException("Not a level " + preset + " can have");
        }
        return (int) value;
    }

    /** The nearest whole amount the fault can have. */
    private static int allowed(ChaosPreset preset, double value) {
        return (int) Math.max(1, Math.min(preset.maxAmount(), value));
    }

    /** Milliseconds, or percent when there is no unit of time. */
    private static double value(Matcher given) {
        boolean percent = given.groupCount() < 2 || given.group(2).equals("%");
        return percent ? Double.parseDouble(given.group(1)) : exactMillis(given.group(1), given.group(2));
    }

    private static long millis(String amount, String unit) {
        return (long) exactMillis(amount, unit);
    }

    private static double exactMillis(String amount, String unit) {
        BigDecimal value = new BigDecimal(amount);
        if (unit.startsWith("ms") || unit.startsWith("milli")) {
            return value.doubleValue();
        }
        return value.multiply(BigDecimal.valueOf(switch (unit.charAt(0)) {
            case 's' -> 1000;
            case 'm' -> 60_000;
            default -> 3_600_000;
        })).doubleValue();
    }

    private static final class Reader {
        private String rest;

        Reader(String text) {
            rest = text;
        }

        Optional<Matcher> take(Pattern pattern) {
            Matcher matcher = pattern.matcher(rest);
            if (!matcher.find()) {
                return Optional.empty();
            }
            rest = rest.substring(0, matcher.start()) + " " + rest.substring(matcher.end());
            return Optional.of(matcher);
        }

        String leftover() {
            return rest.replaceAll("[,.;]", " ").replaceAll("\\b(?:and|with|for|a|an|add|inject|the|pods?)\\b", " ")
                    .replaceAll("\\s+", " ").trim();
        }
    }
}
