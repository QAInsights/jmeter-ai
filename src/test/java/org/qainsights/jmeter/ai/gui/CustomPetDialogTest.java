package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.pet.CustomPets;
import org.qainsights.jmeter.ai.pet.PetAnimator;
import org.qainsights.jmeter.ai.pet.PetBootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** Adding and editing one custom pet: what is checked, and what is saved. */
class CustomPetDialogTest {

    @TempDir
    Path directory;
    private PetFixture pets;

    @BeforeEach
    void setUp() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        pets = new PetFixture(directory);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (pets != null) {
            pets.close();
        }
    }

    @Test
    void should_saveAndSelectThePet_when_oneIsAdded() throws Exception {
        String path = pets.atlas("hex/spritesheet.png");

        CustomPetDialog dialog = add("custom", path, "");

        assertEquals("Hex", dialog.saved().name());
        assertEquals(path, pets.onDisk("jmeter.pet.custom.path"));
        assertEquals("Hex", pets.onDisk("jmeter.pet.custom.name"));
        assertEquals("custom", pets.onDisk(PetSettings.NAME_KEY));
        assertEquals("custom", pets.live(PetSettings.NAME_KEY));
    }

    @Test
    void should_leaveTheFirstPetAlone_when_aSecondIsAdded() throws Exception {
        String first = pets.saved("custom", "Hex");
        pets.set(PetSettings.NAME_KEY, "custom");

        CustomPetDialog dialog = add("custom2", pets.atlas("other.png"), "  Rover ");

        assertEquals("Rover", dialog.saved().name());
        assertEquals("custom2", pets.live(PetSettings.NAME_KEY));
        assertEquals(first, pets.live("jmeter.pet.custom.path"));
        assertEquals("Hex", pets.live("jmeter.pet.custom.name"));
    }

    @Test
    void should_saveNothingAndSayWhy_when_theFileIsNotUsable() throws Exception {
        Path bad = directory.resolve("bad.png");
        Files.writeString(bad, "not a png");
        pets.saved("custom", "Hex");

        assertRefused("", "", "Choose a PNG file first.");
        assertRefused(bad.toString(), "", "Pet atlas must be a PNG image: " + bad);
        assertRefused(directory.resolve("none.png").toString(), "",
                "Pet atlas file does not exist: " + directory.resolve("none.png"));
        assertRefused(directory.resolve("x/../hex.png").toString(), "", "Hex already uses this file.");
    }

    @Test
    void should_saveNothingAndSayWhy_when_theNameIsTaken() throws Exception {
        pets.saved("custom", "Hex");
        assertRefused(pets.atlas("new.png"), "HEX", "Another pet is already called HEX.");
        assertRefused(directory.resolve("new.png").toString(), "glim", "Another pet is already called glim.");
        assertRefused(directory.resolve("new.png").toString(), "x".repeat(21), "Use a name of up to 20 characters.");
    }

    @Test
    void should_clearTheProblem_when_theFieldsAreEdited() throws Exception {
        PetFixture.onEdt(() -> {
            CustomPetDialog dialog = CustomPetDialog.forNew(null, pets.properties, "custom");
            dialog.save();
            assertEquals("Choose a PNG file first.", dialog.errorText());
            assertEquals("Choose a PNG file first.",
                    dialog.fileInput().getAccessibleContext().getAccessibleDescription());
            dialog.fileInput().setText("/pets/rover.png");
            assertEquals("", dialog.errorText());
            assertNull(dialog.fileInput().getAccessibleContext().getAccessibleDescription());
            assertEquals("Rover", dialog.nameInput().placeholder(), "the name it gets when left blank");
            dialog.dispose();
            return null;
        });
    }

    @Test
    void should_previewThePet_when_theFileIsChosenOrReplaced() throws Exception {
        String path = pets.atlas("hex.png");
        CustomPetDialog dialog = PetFixture.onEdt(() -> CustomPetDialog.forNew(null, pets.properties, "custom"));
        try {
            assertNull(dialog.preview().image());
            setFile(dialog, path);
            await(() -> dialog.preview().image() != null);
            setFile(dialog, directory.resolve("none.png").toString());
            await(() -> dialog.preview().image() == null);
            assertEquals("", dialog.errorText(), "problems are shown on Save, not while typing");
        } finally {
            PetFixture.onEdt(() -> {
                dialog.dispose();
                return null;
            });
        }
    }

    private static void setFile(CustomPetDialog dialog, String path) throws Exception {
        PetFixture.onEdt(() -> {
            dialog.fileInput().setText(path);
            return null;
        });
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!PetFixture.onEdt(condition)) {
            assertTrue(System.nanoTime() < deadline, "the preview did not change in time");
            Thread.sleep(20);
        }
    }

    @Test
    void should_discardTheEdits_when_enterIsPressedOnCancel() throws Exception {
        String path = pets.atlas("hex.png");
        PetFixture.onEdt(() -> {
            CustomPetDialog dialog = CustomPetDialog.forNew(null, pets.properties, "custom");
            dialog.fileInput().setText(path);
            JButton cancel = cancelButton(dialog.getContentPane());
            for (int id : new int[]{KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED}) {
                SwingUtilities.processKeyBindings(new KeyEvent(
                        cancel, id, System.currentTimeMillis(), 0, KeyEvent.VK_ENTER, '\n'));
            }
            assertFalse(dialog.isDisplayable());
            assertNull(dialog.saved());
            return null;
        });
        assertNull(pets.live("jmeter.pet.custom.path"));
    }

    private static JButton cancelButton(Container root) {
        for (Component child : root.getComponents()) {
            if (child instanceof JButton button && "Cancel".equals(button.getText())) {
                return button;
            }
            JButton nested = child instanceof Container container ? cancelButton(container) : null;
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    @Test
    void should_stayOpenWithNothingSaved_when_thePropertiesCannotBeWritten() throws Exception {
        String path = pets.atlas("hex.png");
        PetFixture.onEdt(() -> {
            // A directory in place of the file makes every write fail.
            CustomPetDialog dialog = CustomPetDialog.forNew(null, Files.createDirectory(directory.resolve("dir")), "custom");
            // The notice shows over the dialog, so it has to be on screen.
            dialog.setModalityType(java.awt.Dialog.ModalityType.MODELESS);
            dialog.setVisible(true);
            dialog.fileInput().setText(path);
            dialog.save();
            assertNull(dialog.saved());
            assertTrue(dialog.isDisplayable());
            dialog.dispose();
            return null;
        });
        assertNull(pets.live("jmeter.pet.custom.path"));
        assertNull(pets.live(PetSettings.NAME_KEY));
    }

    @Test
    void should_keepTheSelectedPet_when_anotherIsEdited() throws Exception {
        pets.saved("custom", "Hex");
        pets.saved("custom2", "Rover");
        pets.set(PetSettings.NAME_KEY, "custom");
        pets.set(PetSettings.ENABLE_KEY, "true");
        PetAnimator running = apply();

        String path = pets.atlas("new.png");
        edit("custom2", path, "Scout");

        assertEquals(path, pets.onDisk("jmeter.pet.custom2.path"));
        assertEquals("Scout", pets.onDisk("jmeter.pet.custom2.name"));
        assertEquals("custom", pets.live(PetSettings.NAME_KEY));
        assertSame(running, PetBootstrap.animator());
    }

    @Test
    void should_reloadOnlyForArtwork_when_theSelectedPetIsEdited() throws Exception {
        String path = pets.saved("custom", "Hex");
        pets.set(PetSettings.NAME_KEY, "custom");
        pets.set(PetSettings.ENABLE_KEY, "true");
        PetAnimator running = apply();

        edit("custom", path, "Hexa");
        assertEquals("Hexa", pets.live("jmeter.pet.custom.name"));
        assertSame(running, PetBootstrap.animator(), "a new name leaves the pet where it is");

        edit("custom", path, "Hexa");
        assertNotSame(running, PetBootstrap.animator(), "saving it unchanged reloads an edited file");
    }

    private PetAnimator apply() throws Exception {
        PetAnimator animator = PetFixture.onEdt(() -> {
            PetBootstrap.applyConfig();
            return PetBootstrap.animator();
        });
        assertNotNull(animator);
        return animator;
    }

    private CustomPetDialog add(String id, String path, String name) throws Exception {
        return submit(id, null, path, name);
    }

    private void edit(String id, String path, String name) throws Exception {
        assertNotNull(submit(id, id, path, name).saved());
    }

    private void assertRefused(String path, String name, String message) throws Exception {
        String selected = pets.live(PetSettings.NAME_KEY);
        CustomPetDialog dialog = submit("custom2", null, path, name);
        assertNull(dialog.saved());
        assertEquals(message, dialog.errorText());
        assertNull(pets.live("jmeter.pet.custom2.path"));
        assertEquals(selected, pets.live(PetSettings.NAME_KEY));
        assertEquals("", Files.readString(pets.properties));
    }

    private CustomPetDialog submit(String id, String edited, String path, String name) throws Exception {
        return PetFixture.onEdt(() -> {
            CustomPetDialog dialog = edited == null ? CustomPetDialog.forNew(null, pets.properties, id)
                    : CustomPetDialog.forEdit(null, pets.properties, CustomPets.load().stream()
                            .filter(pet -> pet.id().equals(edited)).findFirst().orElseThrow());
            dialog.fileInput().setText(path);
            dialog.nameInput().setText(name);
            dialog.save();
            dialog.dispose();
            return dialog;
        });
    }
}
