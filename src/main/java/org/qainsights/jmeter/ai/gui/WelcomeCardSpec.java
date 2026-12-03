package org.qainsights.jmeter.ai.gui;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.net.URI;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.qainsights.jmeter.ai.utils.Constants;

/** Immutable descriptor for a welcome panel link card. */
record WelcomeCardSpec(String id, String icon, String title, String description, Action action,
                       String expiresAt) {

    static final int MAX_ID_LENGTH = 28;
    private static final int MAX_TITLE_LENGTH = 120;
    private static final int MAX_DESCRIPTION_LENGTH = 280;
    private static final int MAX_CTA_LENGTH = 60;
    private static final Set<String> KNOWN_ICONS = Set.of("benchmark", "feedback", "announcement", "docs");

    record Action(String label, String url) {
    }

    static List<WelcomeCardSpec> defaults() {
        return List.of(
                new WelcomeCardSpec(
                        "p95_bench",
                        "benchmark",
                        "Which LLM should you use for JMeter?",
                        "Compare models on JMeter tasks by quality, speed, and cost.",
                        new Action("Explore P95 Bench", Constants.P95_BENCH_LINK), null),
                new WelcomeCardSpec(
                        "feedback",
                        "feedback",
                        "Help shape Feather Wand",
                        "Tell us what works, what is missing, and what to fix next.",
                        new Action("Share feedback", Constants.FEEDBACK_LINK), null));
    }

    static Optional<WelcomeCardSpec> sanitize(String rawId, String rawIcon, String rawTitle,
                                              String rawDescription, String rawCta, String rawUrl,
                                              String expiresAt) {
        String id = normalizeId(rawId);
        String title = boundedText(rawTitle, MAX_TITLE_LENGTH);
        String description = boundedText(rawDescription, MAX_DESCRIPTION_LENGTH);
        String cta = boundedText(rawCta, MAX_CTA_LENGTH);
        String url = rawUrl == null ? "" : rawUrl.trim();
        if (id.isEmpty() || title.isEmpty() || description.isEmpty() || cta.isEmpty() || !isSafeHttpsUrl(url)) {
            return Optional.empty();
        }
        String icon = normalizeIcon(rawIcon);
        return Optional.of(new WelcomeCardSpec(id, icon, title, description, new Action(cta, url), expiresAt));
    }

    static String normalizeId(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String cleaned = raw.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_]+", "_")
                .replaceAll("^_+|_+$", "");
        return cleaned.length() > MAX_ID_LENGTH ? cleaned.substring(0, MAX_ID_LENGTH) : cleaned;
    }

    static String normalizeIcon(String raw) {
        if (raw == null || raw.isBlank()) {
            return "announcement";
        }
        String key = raw.trim().toLowerCase(Locale.ROOT);
        return KNOWN_ICONS.contains(key) ? key : "announcement";
    }

    static boolean isSafeHttpsUrl(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        try {
            URI uri = URI.create(url.trim());
            return "https".equalsIgnoreCase(uri.getScheme())
                    && uri.getHost() != null && !uri.getHost().isBlank();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    static String escapeHtml(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    private static String boundedText(String raw, int maxLen) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        return trimmed.length() > maxLen ? trimmed.substring(0, maxLen) : trimmed;
    }

    static List<WelcomeCardSpec> sanitizeAll(List<RawCard> rawCards, int maxCards, Instant now) {
        List<WelcomeCardSpec> result = new ArrayList<>();
        for (RawCard raw : rawCards) {
            if (result.size() >= maxCards || raw == null || isExpired(raw.expiresAt, now)) {
                continue;
            }
            sanitize(raw.id, raw.icon, raw.title, raw.description, raw.cta, raw.url, raw.expiresAt)
                    .ifPresent(result::add);
        }
        return List.copyOf(result);
    }

    private static boolean isExpired(String expiresAt, Instant now) {
        if (expiresAt == null) {
            return false;
        }
        try {
            return !now.isBefore(Instant.parse(expiresAt.trim()));
        } catch (DateTimeParseException e) {
            return true;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static final class RawCard {
        public String id;
        public String icon;
        public String title;
        public String description;
        public String cta;
        public String url;
        public String expiresAt;

        static RawCard fromSpec(WelcomeCardSpec spec) {
            RawCard raw = new RawCard();
            raw.id = spec.id();
            raw.icon = spec.icon();
            raw.title = spec.title();
            raw.description = spec.description();
            raw.cta = spec.action().label();
            raw.url = spec.action().url();
            raw.expiresAt = spec.expiresAt();
            return raw;
        }
    }
}
