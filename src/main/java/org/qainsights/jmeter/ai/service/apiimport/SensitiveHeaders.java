package org.qainsights.jmeter.ai.service.apiimport;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Decides which recorded headers are dropped or replaced by a JMeter variable. */
final class SensitiveHeaders {

    private static final Set<String> DROPPED = Set.of("host", "content-length", "connection", "cookie",
            "accept-encoding", "transfer-encoding", "upgrade-insecure-requests", "pragma", "cache-control",
            "if-none-match", "if-modified-since", "priority");
    private static final Pattern SECRET = Pattern.compile(
            "(?i)(authorization|token|secret|api[-_]?key|password|session|csrf|xsrf|signature)");

    private SensitiveHeaders() {
    }

    /** True for headers JMeter sets itself, browser noise, and cookies (handled by a Cookie Manager). */
    static boolean dropped(String name) {
        String lower = name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
        return lower.isEmpty() || lower.startsWith(":") || lower.startsWith("sec-") || DROPPED.contains(lower);
    }

    static boolean secret(String name) {
        return name != null && SECRET.matcher(name).find();
    }

    /** JMeter variable name standing in for a credential header, e.g. Authorization becomes authorization. */
    static String variableFor(String name) {
        String cleaned = name.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
        return cleaned.isEmpty() ? "secret" : cleaned;
    }
}
