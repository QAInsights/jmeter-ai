package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.Mockito.mockStatic;

/** The Custom pets list in Settings. */
class CustomPetsPanelTest {

    private static final String CREATE = "Create a pet (opens in your browser)";

    @TempDir
    Path directory;
    private PetFixture pets;
    private final AtomicInteger changes = new AtomicInteger();

    @BeforeEach
    void setUp() throws Exception {
        pets = new PetFixture(directory);
    }

    @AfterEach
    void tearDown() throws Exception {
        pets.close();
    }

    @Test
    void should_sayWhatToDo_when_thereAreNoPets() throws Exception {
        CustomPetsPanel panel = panel(true);
        assertTrue(text(panel).contains("No custom pets yet"));
        assertTrue(text(panel).contains("Download for Feather Wand"));
        assertTrue(button(panel, "Add pet").isEnabled());
        assertTrue(button(panel, CREATE).isEnabled());
    }

    @Test
    void should_nameEachButtonAfterItsPet_when_petsAreListed() throws Exception {
        pets.saved("custom", "Hex");
        pets.saved("custom2", "Rover");
        CustomPetsPanel panel = panel(true);
        assertEquals(List.of(CREATE, "Add pet", "Edit Hex", "Remove Hex", "Edit Rover", "Remove Rover"),
                buttons(panel).stream().map(button -> button.getAccessibleContext().getAccessibleName()).toList());
        assertTrue(text(panel).contains("2 of 3."));
        assertFalse(text(panel).contains("Remove one to add another"));
        assertFalse(text(panel).contains("No custom pets yet"));
    }

    @Test
    void should_stopAddingButStillCreate_when_threePetsAreSaved() throws Exception {
        pets.saved("custom", "Hex");
        pets.saved("custom2", "Rover");
        pets.saved("custom3", "Pixel");
        CustomPetsPanel panel = panel(true);
        assertFalse(button(panel, "Add pet").isEnabled());
        assertTrue(button(panel, CREATE).isEnabled());
        assertTrue(text(panel).contains("3 of 3. Remove one to add another."));

        click(panel, "Remove Rover");

        assertTrue(button(panel, "Add pet").isEnabled());
        assertTrue(text(panel).contains("2 of 3."));
    }

    @Test
    void should_goBackToQuill_when_theSelectedPetIsRemoved() throws Exception {
        pets.saved("custom", "Hex");
        String kept = pets.saved("custom2", "Rover");
        pets.set(PetSettings.NAME_KEY, "custom");
        CustomPetsPanel panel = panel(true);

        click(panel, "Remove Hex");

        assertEquals("quill", pets.onDisk(PetSettings.NAME_KEY));
        assertEquals("", pets.onDisk("jmeter.pet.custom.path"));
        assertEquals("", pets.onDisk("jmeter.pet.custom.name"));
        assertEquals(kept, pets.live("jmeter.pet.custom2.path"));
        assertEquals(1, changes.get());
        assertTrue(Files.exists(directory.resolve("hex.png")), "the user's file is never touched");
    }

    @Test
    void should_keepTheSelectedPet_when_anotherIsRemoved() throws Exception {
        pets.saved("custom", "Hex");
        pets.saved("custom2", "Rover");
        pets.set(PetSettings.NAME_KEY, "custom2");
        click(panel(true), "Remove Hex");
        assertEquals("custom2", pets.live(PetSettings.NAME_KEY));
        assertEquals("", pets.live("jmeter.pet.custom.path"));
    }

    @Test
    void should_keepThePet_when_theQuestionIsDeclined() throws Exception {
        String path = pets.saved("custom", "Hex");
        CustomPetsPanel panel = panel(false);
        click(panel, "Remove Hex");
        assertEquals(path, pets.live("jmeter.pet.custom.path"));
        assertEquals(0, changes.get());
        button(panel, "Edit Hex");
    }

    @Test
    void should_openTheSite_when_createIsClickedOrEnterIsPressed() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        PetFixture.onEdt(() -> {
            CustomPetsPanel panel = new CustomPetsPanel(null, pets.properties, () -> { }, pet -> true);
            AbstractButton create = button(panel, CREATE);
            assertEquals("https://robots.dosa.dev/", create.getToolTipText());
            try (var chat = mockStatic(AiChatPanel.class)) {
                create.doClick(0);
                for (int id : new int[]{KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED}) {
                    SwingUtilities.processKeyBindings(new KeyEvent(
                            create, id, System.currentTimeMillis(), 0, KeyEvent.VK_ENTER, '\n'));
                }
                chat.verify(() -> AiChatPanel.openLink(null, "https://robots.dosa.dev/", "create a pet"),
                        org.mockito.Mockito.times(2));
            }
            return null;
        });
    }

    @Test
    void should_showAPictureOrTheProblem_when_theFilesWereRead() throws Exception {
        pets.saved("custom", "Hex");
        String gone = pets.saved("custom2", "Rover");
        Files.delete(Path.of(gone));
        Path bad = Path.of(pets.saved("custom3", "Pixel"));
        Files.writeString(bad, "not a png");
        CustomPetsPanel panel = panel(true);
        assertFalse(text(panel).contains(PetPicture.MISSING), "nothing is claimed before the files were read");

        PetFixture.onEdt(() -> {
            panel.checkFiles();
            return null;
        });
        await(() -> text(panel).contains(PetPicture.MISSING) && text(panel).contains(PetPicture.UNUSABLE));

        List<PetPicture.Tile> tiles = tiles(panel);
        assertNotNull(tiles.get(0).image());
        assertNull(tiles.get(1).image());
        assertNull(tiles.get(2).image());
        assertNull(button(panel, "Edit Hex").getAccessibleContext().getAccessibleDescription());
        assertEquals("Pet atlas file does not exist: " + gone,
                button(panel, "Edit Rover").getAccessibleContext().getAccessibleDescription());
        assertEquals("Pet atlas must be a PNG image: " + bad,
                button(panel, "Edit Pixel").getAccessibleContext().getAccessibleDescription());

        click(panel, "Remove Rover");
        assertNotNull(tiles(panel).get(0).image(), "the rows that stay keep their pictures");
        assertTrue(text(panel).contains(PetPicture.UNUSABLE));
        assertFalse(text(panel).contains(PetPicture.MISSING));
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!PetFixture.onEdt(condition)) {
            assertTrue(System.nanoTime() < deadline, "the files were not read in time");
            Thread.sleep(20);
        }
    }

    private static List<PetPicture.Tile> tiles(Container root) {
        List<PetPicture.Tile> found = new ArrayList<>();
        for (Component child : root.getComponents()) {
            if (child instanceof PetPicture.Tile tile) {
                found.add(tile);
            } else if (child instanceof Container container) {
                found.addAll(tiles(container));
            }
        }
        return found;
    }

    @Test
    void should_showFolderAndFile_when_thePathIsLong() {
        assertEquals(Path.of("hex", "spritesheet.png").toString(),
                CustomPetsPanel.shortPath("/home/me/pets/hex/spritesheet.png"));
        assertEquals("/hex.png", CustomPetsPanel.shortPath("/hex.png"));
    }

    private CustomPetsPanel panel(boolean confirm) throws Exception {
        return PetFixture.onEdt(() ->
                new CustomPetsPanel(null, pets.properties, changes::incrementAndGet, pet -> confirm));
    }

    private static void click(CustomPetsPanel panel, String name) throws Exception {
        PetFixture.onEdt(() -> {
            button(panel, name).doClick(0);
            return null;
        });
    }

    private static AbstractButton button(Container root, String name) {
        return buttons(root).stream()
                .filter(button -> name.equals(button.getAccessibleContext().getAccessibleName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no button " + name));
    }

    private static List<JButton> buttons(Container root) {
        List<JButton> found = new ArrayList<>();
        for (Component child : root.getComponents()) {
            if (child instanceof JButton button) {
                found.add(button);
            } else if (child instanceof Container container) {
                found.addAll(buttons(container));
            }
        }
        return found;
    }

    private static String text(Container root) {
        StringBuilder text = new StringBuilder();
        for (Component child : root.getComponents()) {
            if (!child.isVisible()) {
                continue;
            }
            if (child instanceof JLabel label) {
                text.append(label.getText()).append('\n');
            } else if (child instanceof JTextComponent area) {
                text.append(area.getText()).append('\n');
            } else if (child instanceof Container container) {
                text.append(text(container));
            }
        }
        return text.toString();
    }
}
