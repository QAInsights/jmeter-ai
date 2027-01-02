package org.qainsights.jmeter.ai.pet;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Immutable pet settings parsed from JMeter properties:
 * <ul>
 *   <li>{@code jmeter.pet.enable} - feature gate, default {@code false}</li>
 *   <li>{@code jmeter.pet.name} - one of {@link #ALLOWED_PETS}, default {@code quill}</li>
 *   <li>{@code jmeter.pet.<id>.path} - PNG atlas of each custom pet, see {@link CustomPets}</li>
 *   <li>{@code jmeter.pet.scale} - render scale, default {@code 0.5}, clamped to [0.25, 2.0]</li>
 * </ul>
 * Invalid values never fail: they log a warning and fall back to defaults.
 */
public final class PetConfig {
    private static final Logger log = LoggerFactory.getLogger(PetConfig.class);

    public static final String CUSTOM_PET = "custom";
    public static final List<String> BUILT_IN_PETS = List.of("quill", "glim", "peacock", "monkey");
    public static final List<String> ALLOWED_PETS =
            Stream.concat(BUILT_IN_PETS.stream(), CustomPets.IDS.stream()).toList();
    public static final String CUSTOM_PATH_PROPERTY = CustomPets.pathKey(CUSTOM_PET);
    public static final String DEFAULT_PET = "quill";
    public static final double DEFAULT_SCALE = 0.5;
    public static final double MIN_SCALE = 0.25;
    public static final double MAX_SCALE = 2.0;

    private final boolean enabled;
    private final String petName;
    private final String customPath;
    private final double scale;

    private PetConfig(boolean enabled, String petName, String customPath, double scale) {
        this.enabled = enabled;
        this.petName = petName;
        this.customPath = customPath;
        this.scale = scale;
    }

    /** Reads the pet configuration from the live JMeter properties. */
    public static PetConfig fromJMeterProperties() {
        String name = AiConfig.getProperty("jmeter.pet.name", DEFAULT_PET);
        String id = normalize(name);
        return parse(
                AiConfig.getProperty("jmeter.pet.enable", "false"),
                name,
                AiConfig.getProperty("jmeter.pet.scale", String.valueOf(DEFAULT_SCALE)),
                CustomPets.isCustomId(id) ? AiConfig.getProperty(CustomPets.pathKey(id), "") : "");
    }

    /** Parses raw property values, falling back to safe defaults on invalid input. */
    static PetConfig parse(String enabledRaw, String nameRaw, String scaleRaw) {
        return parse(enabledRaw, nameRaw, scaleRaw, "");
    }

    /** Parses raw property values, falling back to safe defaults on invalid input. */
    static PetConfig parse(String enabledRaw, String nameRaw, String scaleRaw, String customPathRaw) {
        boolean enabled = Boolean.parseBoolean(enabledRaw == null ? "" : enabledRaw.trim());
        String name = parseName(nameRaw);
        String customPath = customPathRaw == null || !CustomPets.isCustomId(name) ? "" : customPathRaw.trim();
        return new PetConfig(enabled, name, customPath, parseScale(scaleRaw));
    }

    private static String parseName(String raw) {
        String name = normalize(raw);
        if (ALLOWED_PETS.contains(name)) {
            return name;
        }
        if (!name.isEmpty()) {
            log.warn("Unknown jmeter.pet.name '{}'; allowed values are {}. Falling back to '{}'.",
                    raw, ALLOWED_PETS, DEFAULT_PET);
        }
        return DEFAULT_PET;
    }

    private static String normalize(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }

    private static double parseScale(String raw) {
        try {
            double scale = Double.parseDouble(raw == null ? "" : raw.trim());
            return Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale));
        } catch (NumberFormatException e) {
            log.warn("Invalid jmeter.pet.scale '{}'; falling back to {}.", raw, DEFAULT_SCALE);
            return DEFAULT_SCALE;
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public String getPetName() {
        return petName;
    }

    public boolean isCustom() {
        return CustomPets.isCustomId(petName);
    }

    /** The atlas of the selected custom pet; empty for a built-in pet. */
    public String getCustomPath() {
        return customPath;
    }

    public double getScale() {
        return scale;
    }
}
