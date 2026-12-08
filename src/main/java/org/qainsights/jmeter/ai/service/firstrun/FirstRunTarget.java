package org.qainsights.jmeter.ai.service.firstrun;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

import org.qainsights.jmeter.ai.utils.AiConfig;

/**
 * Validated HTTP(S) target for H1 Guided First Run — either the default live
 * demo URL ({@link #DEFAULT_DEMO_URL}) or a user-pasted HTTP(S) URL.
 */
public final class FirstRunTarget {

    public static final String DEMO_URL_PROPERTY = "jmeter.ai.firstRun.demo.url";
    public static final String DEFAULT_DEMO_URL = "https://jmeter.ai/";

    private static final Pattern EXPLICIT_SCHEME = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*:.*");
    private static final Pattern BARE_HOST_PORT = Pattern.compile("^[a-zA-Z0-9.-]+:\\d{1,5}(?:[/?#].*)?$");
    private static final Pattern SINGLE_LABEL_HOST = Pattern.compile("^[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?$");
    private static final Pattern IPV4 = Pattern.compile(
            "^(\\d{1,3}\\.){3}\\d{1,3}$");

    public enum Kind {
        DEMO,
        CUSTOM_URL
    }

    public record ValidationResult(FirstRunTarget target, String error) {
        public boolean isValid() {
            return target != null && error == null;
        }
    }

    private final Kind kind;
    private final String protocol;
    private final String host;
    private final int port;
    private final String path;
    private final String displayUrl;

    private FirstRunTarget(Kind kind, String protocol, String host, int port, String path, String displayUrl) {
        this.kind = kind;
        this.protocol = protocol;
        this.host = host;
        this.port = port;
        this.path = path;
        this.displayUrl = displayUrl;
    }

    public Kind kind() {
        return kind;
    }

    public String protocol() {
        return protocol;
    }

    public String host() {
        return host;
    }

    public int port() {
        return port;
    }

    public String path() {
        return path;
    }

    public String displayUrl() {
        return displayUrl;
    }

    public static FirstRunTarget demoTarget() {
        String configured = AiConfig.getProperty(DEMO_URL_PROPERTY, DEFAULT_DEMO_URL);
        ValidationResult parsed = parse(configured, Kind.DEMO);
        if (parsed.isValid()) {
            return parsed.target();
        }
        return parse(DEFAULT_DEMO_URL, Kind.DEMO).target();
    }

    public static ValidationResult parseCustomUrl(String raw) {
        return parse(raw, Kind.CUSTOM_URL);
    }

    private static ValidationResult parse(String raw, Kind kind) {
        if (raw == null || raw.isBlank()) {
            return new ValidationResult(null, "Enter a valid HTTP or HTTPS URL (for example https://example.com).");
        }
        String trimmed = raw.trim();
        for (int i = 0; i < trimmed.length(); i++) {
            char ch = trimmed.charAt(i);
            if (ch <= 0x20 || ch == 0x7F) {
                return new ValidationResult(null, "URL must not contain spaces or control characters.");
            }
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("//")) {
            return new ValidationResult(null, "Include http:// or https:// at the start of the URL.");
        }
        boolean hasHttpScheme = lower.startsWith("http://") || lower.startsWith("https://");
        if (!hasHttpScheme
                && EXPLICIT_SCHEME.matcher(trimmed).matches()
                && !BARE_HOST_PORT.matcher(trimmed).matches()) {
            return new ValidationResult(null, "Only http:// and https:// URLs are supported.");
        }
        String candidate = hasHttpScheme ? trimmed : "https://" + trimmed;
        URI uri;
        try {
            uri = URI.create(candidate);
        } catch (IllegalArgumentException e) {
            return new ValidationResult(null, "Enter a valid HTTP or HTTPS URL (for example https://example.com).");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            return new ValidationResult(null, "Only http:// and https:// URLs are supported.");
        }
        if (uri.getRawUserInfo() != null) {
            return new ValidationResult(null, "URLs must not include embedded usernames or passwords.");
        }
        String authority = uri.getRawAuthority();
        String host = uri.getHost();
        if (host == null || host.isBlank() || authority == null || authority.isBlank()) {
            return new ValidationResult(null, "Enter a valid hostname (for example https://example.com).");
        }
        int port = uri.getPort();
        boolean hasPort = hasPortDelimiter(authority);
        if (hasPort && (port < 1 || port > 65535)) {
            return new ValidationResult(null, "Port must be between 1 and 65535.");
        }
        boolean allowSingleLabel = hasHttpScheme || hasPort;
        if (!isValidHost(host, allowSingleLabel)) {
            return new ValidationResult(null, "Enter a valid domain (like api.example.com), IP, or localhost.");
        }
        String rawPath = uri.getRawPath();
        String normalizedPath = (rawPath == null || rawPath.isEmpty()) ? "/" : rawPath;
        String rawQuery = uri.getRawQuery();
        String samplerPath = rawQuery == null ? normalizedPath : normalizedPath + "?" + rawQuery;
        String display = scheme + "://" + host + (port > 0 ? ":" + port : "") + samplerPath;
        return new ValidationResult(
                new FirstRunTarget(kind, scheme, host, port, samplerPath, display),
                null);
    }

    private static boolean hasPortDelimiter(String authority) {
        int bracketClose = authority.lastIndexOf(']');
        int colon = authority.lastIndexOf(':');
        return colon > bracketClose;
    }

    private static boolean isValidHost(String host, boolean allowSingleLabel) {
        if ("localhost".equalsIgnoreCase(host)) {
            return true;
        }
        if (host.startsWith("[") && host.endsWith("]") && host.length() > 2) {
            return true;
        }
        if (IPV4.matcher(host).matches()) {
            String[] octets = host.split("\\.");
            for (String octet : octets) {
                try {
                    int val = Integer.parseInt(octet);
                    if (val < 0 || val > 255) {
                        return false;
                    }
                } catch (NumberFormatException e) {
                    return false;
                }
            }
            return true;
        }
        if (!host.contains(".")) {
            return allowSingleLabel && SINGLE_LABEL_HOST.matcher(host).matches();
        }
        if (host.startsWith(".") || host.endsWith(".") || host.contains("..")) {
            return false;
        }
        String[] labels = host.split("\\.");
        return labels.length >= 2 && labels[labels.length - 1].length() >= 2;
    }
}
