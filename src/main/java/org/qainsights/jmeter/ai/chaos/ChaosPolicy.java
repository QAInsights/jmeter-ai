package org.qainsights.jmeter.ai.chaos;

import java.util.Arrays;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.qainsights.jmeter.ai.utils.AiConfig;

/** Where faults may be injected. Nothing is allowed until the user opts in. */
public record ChaosPolicy(boolean enabled, Set<String> namespaces, boolean allowProduction) {

    public static final String ENABLED_KEY = "jmeter.ai.chaos.enabled";
    public static final String NAMESPACES_KEY = "jmeter.ai.chaos.namespaces";
    public static final String ALLOW_PRODUCTION_KEY = "jmeter.ai.chaos.allow.production";

    private static final Pattern PRODUCTION = Pattern.compile(
            "(?<![a-z0-9])(?<!non[-_])(prod|production|prd|live)[0-9]*(?![a-z0-9])", Pattern.CASE_INSENSITIVE);

    public ChaosPolicy {
        namespaces = Set.copyOf(namespaces);
    }

    public static ChaosPolicy fromProperties() {
        Set<String> namespaces = Arrays.stream(AiConfig.getProperty(NAMESPACES_KEY, "").split(","))
                .map(String::trim)
                .filter(name -> !name.isEmpty())
                .collect(Collectors.toSet());
        return new ChaosPolicy(isTrue(ENABLED_KEY), namespaces, isTrue(ALLOW_PRODUCTION_KEY));
    }

    /** @throws ChaosException when a fault must not be injected there */
    public void check(String context, String namespace) {
        if (!enabled) {
            throw new ChaosException("Chaos testing is off. Set " + ENABLED_KEY + "=true to turn it on.");
        }
        if (!namespaces.contains(namespace)) {
            throw new ChaosException("Namespace '" + namespace + "' is not allowed. Add it to " + NAMESPACES_KEY + ".");
        }
        if (!allowProduction && (looksLikeProduction(context) || looksLikeProduction(namespace))) {
            throw new ChaosException("'" + context + "' / '" + namespace + "' looks like production. Set "
                    + ALLOW_PRODUCTION_KEY + "=true to allow it.");
        }
    }

    static boolean looksLikeProduction(String name) {
        return PRODUCTION.matcher(name).find();
    }

    private static boolean isTrue(String key) {
        return Boolean.parseBoolean(AiConfig.getProperty(key, "false").trim());
    }
}
