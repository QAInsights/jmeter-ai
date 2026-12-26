package org.qainsights.jmeter.ai.chaos;

import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What {@code @chaos 300 ms delay on payment for 2 min, p95 under 800 ms} asks for. Read without AI.
 * Values that were not given are empty; {@code unread} is the part that was not understood.
 */
public record ChaosRequest(Optional<ChaosPreset> preset, Optional<Integer> amount, Optional<String> app,
                           Optional<Duration> fault, Optional<Long> p95Millis, Optional<Double> maxErrorPercent,
                           String unread) {

    private static final String NUMBER = "(\\d+(?:\\.\\d+)?)\\s*";
    private static final String TIME = NUMBER + "(ms|milliseconds?|s|secs?|seconds?|m|mins?|minutes?|h|hours?)\\b";
    private static final String LIMIT = "(?:<=?|under|below|less than|at most|up to|within|max)\\s*";
    private static final Pattern P95 = Pattern.compile("\\bp95\\s*(?:is\\s+)?" + LIMIT + TIME);
    private static final Pattern ERRORS = Pattern.compile("\\berrors?(?:\\s+rate)?\\s*" + LIMIT + NUMBER + "%");
    private static final Pattern DURATION = Pattern.compile("\\bfor\\s+" + TIME);
    private static final Pattern APP = Pattern.compile("\\b(?:on|in|to|against)\\s+(?:the\\s+)?"
            + "(?!\\d+(?:\\.\\d+)?\\s*(?:%|(?:ms|s|m|h|secs?|mins?|milli|seconds?|minutes?|hours?)))([a-z0-9][a-z0-9._-]*)");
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
        // Before the fault, so that an app called cpu-service does not ask for CPU load.
        Optional<String> app = reader.take(APP).map(m -> m.group(1));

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
        if (preset != null && preset.hasAmount()) {
            Optional<Long> value = preset == ChaosPreset.DELAY
                    ? reader.take(MILLIS).map(m -> millis(m.group(1), m.group(2)))
                    : reader.take(PERCENT).map(m -> (long) Double.parseDouble(m.group(1)));
            int max = preset.maxAmount();
            amount = value.map(v -> (int) Math.max(1, Math.min(max, v)));
        }
        return new ChaosRequest(Optional.ofNullable(preset), amount, app, fault, p95, errors, reader.leftover());
    }

    private static long millis(String amount, String unit) {
        double value = Double.parseDouble(amount);
        if (unit.startsWith("ms") || unit.startsWith("milli")) {
            return (long) value;
        }
        return (long) (value * switch (unit.charAt(0)) {
            case 's' -> 1000;
            case 'm' -> 60_000;
            default -> 3_600_000;
        });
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
            return rest.replaceAll("[,.;]", " ").replaceAll("\\b(?:and|with|a|an|add|inject|the|pods?)\\b", " ")
                    .replaceAll("\\s+", " ").trim();
        }
    }
}
