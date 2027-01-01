package org.qainsights.jmeter.ai.correlation;

import org.qainsights.jmeter.ai.utils.AiConfig;

import java.util.*;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public class CorrelationConfig {

    public static final String KNOWN_TOKENS_KEY = "jmeter.ai.correlation.known_tokens";
    public static final String EXCLUDE_VALUES_KEY = "jmeter.ai.correlation.exclude_values";
    public static final String BUILTIN_PATTERNS_KEY = "jmeter.ai.correlation.builtin_patterns";
    public static final String MIN_VALUE_LENGTH_KEY = "jmeter.ai.correlation.min_value_length";
    public static final String MIN_ENTROPY_KEY = "jmeter.ai.correlation.min_entropy";
    public static final String CUSTOM_PATTERN_PREFIX = "jmeter.ai.correlation.custom.";
    public static final int MAX_CUSTOM_PATTERNS = 50;
    public static final String DEFAULT_EXCLUDE_VALUES =
            "true,false,null,undefined,application/json,text/html,utf-8,en-us";
    public static final String DEFAULT_MIN_VALUE_LENGTH = "3";
    public static final String DEFAULT_MIN_ENTROPY = "2.8";

    public static final String DEFAULT_KNOWN_TOKENS = String.join(",",
            // Session & cookies
            "JSESSIONID", "jsessionid", "PHPSESSID", "ASPSESSIONID", "ASP.NET_SessionId",
            "sessionId", "session_id", "sid", "connect.sid",
            // CSRF, anti-forgery & form state
            "_sourcePage", "__fp", "_token", "csrf", "csrf_token", "csrfToken",
            "xsrf", "xsrf_token", "xsrfToken", "authenticity_token",
            "__RequestVerificationToken", "__VIEWSTATE", "__VIEWSTATEGENERATOR",
            "__EVENTVALIDATION", "form_key",
            // Auth, OAuth, OIDC & API tokens
            "access_token", "accessToken", "refresh_token", "refreshToken",
            "id_token", "idToken", "auth_token", "authToken", "token", "jwt", "bearer",
            "code", "state", "nonce", "ticket", "api_key", "apiKey",
            // Common dynamic IDs & workflow codes
            "id", "cartId", "cart_id", "orderId", "order_id", "itemId", "item_id",
            "productId", "product_id", "userId", "user_id", "accountId", "account_id",
            "customerId", "customer_id", "checkoutId", "checkout_id",
            "paymentId", "payment_id", "transactionId", "transaction_id",
            "bookingId", "booking_id", "reservationId", "reservation_id",
            "requestId", "request_id", "correlationId", "correlation_id",
            "traceId", "trace_id", "jobId", "job_id",
            "offerCode", "offer_code", "promoCode", "promo_code", "couponCode", "coupon_code"
    );

    private static final Set<String> NON_DYNAMIC_CODE_KEYS = Set.of(
            "statuscode", "status_code", "status-code",
            "httpcode", "http_code", "http-code",
            "errorcode", "error_code", "error-code",
            "responsecode", "response_code", "response-code",
            "resultcode", "result_code", "result-code",
            "countrycode", "country_code", "country-code",
            "currencycode", "currency_code", "currency-code",
            "languagecode", "language_code", "language-code",
            "zipcode", "zip_code", "zip-code",
            "postalcode", "postal_code", "postal-code",
            "areacode", "area_code", "area-code",
            "exitcode", "exit_code", "exit-code"
    );

    private static final List<CustomPattern> BUILTIN_PATTERNS = List.of(
            new CustomPattern("uuid", "\\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\b"),
            new CustomPattern("jwt", "(?<![A-Za-z0-9_-])[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}(?![A-Za-z0-9_-])"),
            new CustomPattern("hex", "\\b(?=[0-9a-fA-F]*[a-fA-F])(?=[0-9a-fA-F]*[0-9])[0-9a-fA-F]{16,}\\b")
    );

    private final Set<String> knownTokens;
    private final List<CustomPattern> customPatterns;
    private final Set<String> excludeValues;
    private final int minValueLength;
    private final double minEntropy;

    public CorrelationConfig() {
        this.knownTokens = parseKnownTokens();
        this.customPatterns = parseCustomPatterns();
        this.excludeValues = parseExcludeValues();
        this.minValueLength = parseInt(MIN_VALUE_LENGTH_KEY, Integer.parseInt(DEFAULT_MIN_VALUE_LENGTH));
        this.minEntropy = parseDouble(MIN_ENTROPY_KEY, Double.parseDouble(DEFAULT_MIN_ENTROPY));
    }

    public Set<String> getKnownTokens() { return knownTokens; }
    public List<CustomPattern> getCustomPatterns() { return customPatterns; }
    public Set<String> getExcludeValues() { return excludeValues; }
    public int getMinValueLength() { return minValueLength; }
    public double getMinEntropy() { return minEntropy; }

    /**
     * Returns true when a parameter or JSON key name matches a configured known token or a
     * common dynamic identifier/token naming convention (e.g. {@code id}, {@code *Id}, {@code *_id},
     * {@code *token*}, {@code *csrf*}, {@code *code}, {@code *ticket}), while excluding static
     * status/error/locale codes.
     */
    public boolean isDynamicKeyName(String key) {
        if (key == null || key.isEmpty()) {
            return false;
        }
        String lower = key.toLowerCase(Locale.ROOT);
        if (knownTokens.contains(lower)) {
            return true;
        }
        if (NON_DYNAMIC_CODE_KEYS.contains(lower)) {
            return false;
        }
        if (isIdKey(key)) {
            return true;
        }
        if (lower.contains("token") || lower.contains("csrf") || lower.contains("xsrf")
                || lower.contains("nonce") || lower.contains("session")) {
            return true;
        }
        if (hasWordSuffix(key, "code") || hasWordSuffix(key, "ticket")) {
            return true;
        }
        return false;
    }

    /** Returns true for {@code id}, {@code *_id}, {@code *-id}, or camelCase {@code *Id}. */
    public boolean isIdKey(String key) {
        if (key == null || key.isEmpty()) {
            return false;
        }
        String lower = key.toLowerCase(Locale.ROOT);
        if ("id".equals(lower)) {
            return true;
        }
        return hasWordSuffix(key, "id");
    }

    private static boolean hasWordSuffix(String key, String suffix) {
        String lower = key.toLowerCase(Locale.ROOT);
        if (lower.equals(suffix)) {
            return true;
        }
        if (lower.endsWith("_" + suffix) || lower.endsWith("-" + suffix)) {
            return true;
        }
        int suffixLen = suffix.length();
        if (key.length() > suffixLen && lower.endsWith(suffix)) {
            char firstOfSuffix = key.charAt(key.length() - suffixLen);
            char beforeSuffix = key.charAt(key.length() - suffixLen - 1);
            return Character.isUpperCase(firstOfSuffix) && Character.isLowerCase(beforeSuffix);
        }
        return false;
    }

    private Set<String> parseKnownTokens() {
        String raw = AiConfig.getProperty(KNOWN_TOKENS_KEY, DEFAULT_KNOWN_TOKENS);
        Set<String> tokens = new LinkedHashSet<>();
        for (String token : raw.split(",")) {
            String trimmed = token.trim();
            if (!trimmed.isEmpty()) {
                tokens.add(trimmed.toLowerCase(Locale.ROOT));
            }
        }
        return tokens;
    }

    private List<CustomPattern> parseCustomPatterns() {
        List<CustomPattern> patterns = new ArrayList<>();
        Set<String> configuredNames = new HashSet<>();
        for (int i = 1; i <= MAX_CUSTOM_PATTERNS; i++) {
            String raw = AiConfig.getProperty(CUSTOM_PATTERN_PREFIX + i, null);
            if (raw == null || raw.trim().isEmpty()) {
                continue;
            }
            String[] parts = raw.split("::", 2);
            if (parts.length != 2) {
                continue;
            }
            String name = parts[0].trim();
            String regex = parts[1].trim();
            if (name.isEmpty() || regex.isEmpty()) {
                continue;
            }
            try {
                Pattern.compile(regex);
                patterns.add(new CustomPattern(name, regex));
                configuredNames.add(name.toLowerCase(Locale.ROOT));
            } catch (PatternSyntaxException ignored) {
            }
        }
        boolean includeBuiltins = Boolean.parseBoolean(
                AiConfig.getProperty(BUILTIN_PATTERNS_KEY, "true"));
        if (includeBuiltins) {
            for (CustomPattern builtin : BUILTIN_PATTERNS) {
                if (!configuredNames.contains(builtin.getName().toLowerCase(Locale.ROOT))) {
                    patterns.add(builtin);
                }
            }
        }
        return patterns;
    }

    private Set<String> parseExcludeValues() {
        String raw = AiConfig.getProperty(EXCLUDE_VALUES_KEY, DEFAULT_EXCLUDE_VALUES);
        Set<String> values = new HashSet<>();
        for (String v : raw.split(",")) {
            String trimmed = v.trim().toLowerCase(Locale.ROOT);
            if (!trimmed.isEmpty()) {
                values.add(trimmed);
            }
        }
        return values;
    }

    private int parseInt(String key, int defaultValue) {
        try {
            return Integer.parseInt(AiConfig.getProperty(key, String.valueOf(defaultValue)));
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private double parseDouble(String key, double defaultValue) {
        try {
            return Double.parseDouble(AiConfig.getProperty(key, String.valueOf(defaultValue)));
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public static class CustomPattern {
        private final String name;
        private final Pattern pattern;

        CustomPattern(String name, String regex) {
            this.name = name;
            this.pattern = Pattern.compile(regex);
        }

        public String getName() { return name; }
        public Pattern getPattern() { return pattern; }
    }
}
