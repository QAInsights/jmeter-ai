package org.qainsights.jmeter.ai.pet;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.qainsights.jmeter.ai.pet.CustomPets.CustomPet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How the user's own pets are read from the JMeter properties. */
class CustomPetsTest {

    private static List<CustomPet> load(Map<String, String> properties) {
        return CustomPets.load(key -> properties.getOrDefault(key, ""));
    }

    @Test
    void should_keepTheSinglePetAsTheFirst_when_onlyTheOriginalPropertyIsSet() {
        assertEquals("jmeter.pet.custom.path", CustomPets.pathKey(CustomPets.IDS.get(0)));
        assertEquals(List.of(new CustomPet("custom", "Hex", false, "/pets/hex/spritesheet.png")),
                load(Map.of("jmeter.pet.custom.path", " /pets/hex/spritesheet.png ")));
    }

    @Test
    void should_listSavedPetsInOrder_when_aPlaceBetweenThemIsFree() {
        List<CustomPet> pets = load(Map.of(
                "jmeter.pet.custom3.path", "/pets/pixel.png",
                "jmeter.pet.custom3.name", "Pix",
                "jmeter.pet.custom2.name", "Name without a file",
                "jmeter.pet.custom.path", "/pets/rover.png"));
        assertEquals(List.of("custom", "custom3"), pets.stream().map(CustomPet::id).toList());
        assertEquals(List.of("Rover", "Pix"), pets.stream().map(CustomPet::name).toList());
        assertFalse(pets.get(0).named());
        assertTrue(pets.get(1).named());
        assertEquals("custom2", CustomPets.freeId(pets));
    }

    @Test
    void should_haveNoFreePlace_when_threePetsAreSaved() {
        assertEquals(3, CustomPets.LIMIT);
        List<CustomPet> pets = load(Map.of(
                "jmeter.pet.custom.path", "/a.png",
                "jmeter.pet.custom2.path", "/b.png",
                "jmeter.pet.custom3.path", "/c.png"));
        assertEquals(3, pets.size());
        assertNull(CustomPets.freeId(pets));
        assertEquals("custom", CustomPets.freeId(List.of()));
    }

    @Test
    void should_keepNamesApart_when_filesAreCalledTheSame() {
        List<CustomPet> pets = load(Map.of(
                "jmeter.pet.custom.path", "/a/hex.png",
                "jmeter.pet.custom2.path", "/b/quill.png",
                "jmeter.pet.custom3.path", "/c/other.png",
                "jmeter.pet.custom3.name", "hex"));
        assertEquals(List.of("Hex 2", "Quill 2", "hex"), pets.stream().map(CustomPet::name).toList(),
                "a chosen name and the built-in names come first");
    }

    @ParameterizedTest
    @CsvSource({
            "/pets/hex.png, Hex",
            "/pets/my-blue_robot.PNG, My blue robot",
            "/pets/rover/spritesheet.png, Rover",
            "/pets/rover/SpriteSheet.png, Rover",
            "/spritesheet.png, Spritesheet",
            "/pets/.png, Custom pet"})
    void should_nameThePetAfterItsFile_when_noNameIsSaved(String path, String name) {
        assertEquals(name, CustomPets.nameFromFile(path));
    }

    @Test
    void should_keepNamesApart_when_userPropertiesWasEditedByHand() {
        List<CustomPet> pets = load(Map.of(
                "jmeter.pet.custom.path", "/a.png",
                "jmeter.pet.custom.name", "Hex",
                "jmeter.pet.custom2.path", "/b.png",
                "jmeter.pet.custom2.name", "HEX",
                "jmeter.pet.custom3.path", "/c.png",
                "jmeter.pet.custom3.name", "Monkey"));
        assertEquals(List.of("Hex", "HEX 2", "Monkey 2"), pets.stream().map(CustomPet::name).toList());
        assertTrue(pets.stream().allMatch(CustomPet::named));
    }

    @Test
    void should_shortenNames_when_theyAreOverTheLimit() {
        List<CustomPet> pets = load(Map.of(
                "jmeter.pet.custom.path", "/pets/a-very-long-robot-name-indeed.png",
                "jmeter.pet.custom2.path", "/b.png",
                "jmeter.pet.custom2.name", "Typed by hand and far too long"));
        assertEquals(List.of("A very long robot na", "Typed by hand and fa"),
                pets.stream().map(CustomPet::name).toList());
    }

    @Test
    void should_fitTheLimit_when_aLongNameNeedsANumber() {
        List<CustomPet> pets = load(Map.of(
                "jmeter.pet.custom.path", "/a/a-very-long-robot-name.png",
                "jmeter.pet.custom2.path", "/b/a-very-long-robot-name.png"));
        assertEquals("A very long robot 2", pets.get(1).name());
        assertTrue(pets.get(1).name().length() <= CustomPets.MAX_NAME_LENGTH);
    }

    @Test
    void should_refuseNames_when_tooLongOrAlreadyUsed() {
        List<CustomPet> pets = List.of(
                new CustomPet("custom", "Hex", true, "/hex.png"),
                new CustomPet("custom2", "Rover", false, "/rover.png"));
        assertNull(CustomPets.nameError("", "custom3", pets));
        assertNull(CustomPets.nameError(null, "custom3", pets));
        assertNull(CustomPets.nameError("Pixel", "custom3", pets));
        assertNull(CustomPets.nameError("HEX", "custom", pets), "a pet can keep its own name");
        assertEquals("Another pet is already called hex.", CustomPets.nameError(" hex ", "custom3", pets));
        assertEquals("Another pet is already called rover.", CustomPets.nameError("rover", "custom", pets));
        assertEquals("Another pet is already called Quill.", CustomPets.nameError("Quill", "custom", pets));
        assertNull(CustomPets.nameError("x".repeat(20), "custom3", pets));
        assertNotNull(CustomPets.nameError("x".repeat(21), "custom3", pets));
    }
}
