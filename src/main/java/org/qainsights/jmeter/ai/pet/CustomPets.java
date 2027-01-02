package org.qainsights.jmeter.ai.pet;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.qainsights.jmeter.ai.utils.AiConfig;

/**
 * The user's own pets, up to {@link #LIMIT}. Each has a fixed id, which is also its
 * {@code jmeter.pet.name} value, and two properties:
 * <ul>
 *   <li>{@code jmeter.pet.<id>.path} - the PNG atlas; empty means the place is free</li>
 *   <li>{@code jmeter.pet.<id>.name} - the name to show; empty means one taken from the file</li>
 * </ul>
 * The first id is {@code custom}, so a pet saved when only one was possible keeps working as it is.
 */
public final class CustomPets {

    /** Ids in the order they are filled and listed. */
    public static final List<String> IDS = List.of(PetConfig.CUSTOM_PET, "custom2", "custom3");
    public static final int LIMIT = IDS.size();
    public static final int MAX_NAME_LENGTH = 20;

    /** What exporters call every atlas, so the folder says more about the pet than the file. */
    private static final String GENERIC_FILE_NAME = "spritesheet";
    private static final String FALLBACK_NAME = "Custom pet";

    /** A saved pet. {@code name} is never blank; {@code named} tells whether the user chose it. */
    public record CustomPet(String id, String name, boolean named, String path) {
    }

    private CustomPets() {
    }

    public static boolean isCustomId(String petName) {
        return IDS.contains(petName);
    }

    public static String pathKey(String id) {
        return "jmeter.pet." + id + ".path";
    }

    public static String nameKey(String id) {
        return "jmeter.pet." + id + ".name";
    }

    /** The saved pets, read from the live JMeter properties. */
    public static List<CustomPet> load() {
        return load(key -> AiConfig.getProperty(key, ""));
    }

    static List<CustomPet> load(UnaryOperator<String> properties) {
        Set<String> taken = new HashSet<>();
        PetConfig.BUILT_IN_PETS.forEach(pet -> taken.add(key(pet)));
        // Names the user chose come first, so a name taken from a file never takes one away. They can
        // still clash with each other when user.properties was edited by hand.
        Map<String, String> chosenNames = new HashMap<>();
        for (String id : IDS) {
            String name = read(properties, nameKey(id));
            if (!name.isEmpty() && !read(properties, pathKey(id)).isEmpty()) {
                chosenNames.put(id, unique(name, taken));
            }
        }
        List<CustomPet> pets = new ArrayList<>();
        for (String id : IDS) {
            String path = read(properties, pathKey(id));
            if (!path.isEmpty()) {
                String chosen = chosenNames.get(id);
                pets.add(new CustomPet(id, chosen == null ? unique(nameFromFile(path), taken) : chosen,
                        chosen != null, path));
            }
        }
        return List.copyOf(pets);
    }

    /** The first id without a pet, or null when all {@link #LIMIT} are used. */
    public static String freeId(List<CustomPet> pets) {
        return IDS.stream()
                .filter(id -> pets.stream().noneMatch(pet -> pet.id().equals(id)))
                .findFirst()
                .orElse(null);
    }

    /**
     * Why {@code name} cannot be given to the pet {@code id}, or null when it can. A blank name is
     * fine: the pet is then named after its file.
     */
    public static String nameError(String name, String id, List<CustomPet> pets) {
        String value = name == null ? "" : name.trim();
        if (value.length() > MAX_NAME_LENGTH) {
            return "Use a name of up to " + MAX_NAME_LENGTH + " characters.";
        }
        boolean used = PetConfig.BUILT_IN_PETS.stream().anyMatch(pet -> key(pet).equals(key(value)))
                || pets.stream().anyMatch(pet -> !pet.id().equals(id) && key(pet.name()).equals(key(value)));
        return used ? "Another pet is already called " + value + "." : null;
    }

    /** The name to give the pet {@code id} when the user leaves it blank; never one already used. */
    public static String suggestedName(String path, String id, List<CustomPet> pets) {
        Set<String> taken = new HashSet<>();
        PetConfig.BUILT_IN_PETS.forEach(pet -> taken.add(key(pet)));
        pets.stream().filter(pet -> !pet.id().equals(id)).forEach(pet -> taken.add(key(pet.name())));
        return unique(nameFromFile(path), taken);
    }

    /** A readable name for the atlas at {@code path}: its file name, or its folder for a generic one. */
    static String nameFromFile(String path) {
        try {
            Path file = Path.of(path);
            String name = withoutPng(text(file.getFileName()));
            if (name.equalsIgnoreCase(GENERIC_FILE_NAME) && file.getParent() != null) {
                String folder = text(file.getParent().getFileName());
                name = folder.isBlank() ? name : folder;
            }
            name = name.replace('-', ' ').replace('_', ' ').trim();
            return name.isEmpty() ? FALLBACK_NAME
                    : name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1);
        } catch (InvalidPathException e) {
            return FALLBACK_NAME;
        }
    }

    /** {@code name}, shortened to the limit and numbered when it is already taken; adds it to {@code taken}. */
    private static String unique(String name, Set<String> taken) {
        String candidate = cut(name, MAX_NAME_LENGTH);
        for (int number = 2; !taken.add(key(candidate)); number++) {
            String suffix = " " + number;
            candidate = cut(name, MAX_NAME_LENGTH - suffix.length()) + suffix;
        }
        return candidate;
    }

    private static String cut(String text, int length) {
        if (text.length() <= length) {
            return text;
        }
        int end = Character.isHighSurrogate(text.charAt(length - 1)) ? length - 1 : length;
        return text.substring(0, end).trim();
    }

    private static String withoutPng(String fileName) {
        return fileName.toLowerCase(Locale.ROOT).endsWith(".png")
                ? fileName.substring(0, fileName.length() - ".png".length()) : fileName;
    }

    private static String text(Path part) {
        return part == null ? "" : part.toString();
    }

    private static String read(UnaryOperator<String> properties, String key) {
        String value = properties.apply(key);
        return value == null ? "" : value.trim();
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
