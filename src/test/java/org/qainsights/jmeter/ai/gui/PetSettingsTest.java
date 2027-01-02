package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JFrame;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.pet.PetConfig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** The Pet list in Settings: what it offers and what picking does. */
class PetSettingsTest {

    @TempDir
    Path directory;
    private PetFixture pets;

    @BeforeEach
    void setUp() throws Exception {
        pets = new PetFixture(directory);
    }

    @AfterEach
    void tearDown() throws Exception {
        pets.close();
    }

    @Test
    void should_offerOnlyBuiltInPets_when_noCustomPetIsSaved() throws Exception {
        FieldComboBox<String> choice = choice();
        assertEquals(PetConfig.BUILT_IN_PETS, items(choice));
        assertEquals("quill", choice.getSelectedItem());
    }

    @Test
    void should_showTheExistingPetByName_when_onlyTheOriginalPathIsSaved() throws Exception {
        String path = pets.atlas("hex/spritesheet.png");
        pets.set(PetConfig.CUSTOM_PATH_PROPERTY, path);
        pets.set(PetSettings.NAME_KEY, "custom");

        FieldComboBox<String> choice = choice();

        assertEquals("custom", choice.getSelectedItem());
        assertEquals("Hex", shown(choice, "custom"));
        assertEquals(path, pets.live(PetConfig.CUSTOM_PATH_PROPERTY));
        assertEquals("", Files.readString(pets.properties), "opening Settings writes nothing");
    }

    @Test
    void should_switchBetweenCustomPets_when_oneIsPicked() throws Exception {
        pets.saved("custom", "Hex");
        pets.saved("custom3", "Rover");
        FieldComboBox<String> choice = choice();
        assertEquals(List.of("quill", "glim", "peacock", "monkey", "custom", "custom3"), items(choice));

        PetFixture.onEdt(() -> {
            choice.setSelectedItem("custom3");
            return null;
        });

        assertEquals("custom3", pets.live(PetSettings.NAME_KEY));
        assertEquals("custom3", pets.onDisk(PetSettings.NAME_KEY));
        assertEquals("Rover", shown(choice, "custom3"));
    }

    @Test
    void should_showANameAsTyped_when_itLooksLikeHtml() throws Exception {
        pets.saved("custom", "Hex");
        pets.set("jmeter.pet.custom.name", "<html><i>Hex");
        FieldComboBox<String> choice = choice();
        PetFixture.onEdt(() -> {
            javax.swing.JLabel shown = (javax.swing.JLabel) choice.getRenderer()
                    .getListCellRendererComponent(new javax.swing.JList<>(), "custom", 0, false, false);
            assertEquals("<html><i>Hex", shown.getText());
            assertNull(shown.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey));
            return null;
        });
    }

    @Test
    void should_keepThePet_when_thePickedOneHasABadFile() throws Exception {
        Files.writeString(directory.resolve("bad.png"), "not a png");
        pets.set(PetConfig.CUSTOM_PATH_PROPERTY, directory.resolve("bad.png").toString());
        assumeFalse(GraphicsEnvironment.isHeadless());
        // The reason shows over a window; without one it would be a dialog that waits for an answer.
        JFrame window = PetFixture.onEdt(() -> {
            JFrame frame = new JFrame();
            frame.setSize(320, 200);
            frame.setVisible(true);
            return frame;
        });
        FieldComboBox<String> choice = choice(window);

        PetFixture.onEdt(() -> {
            choice.setSelectedItem("custom");
            window.dispose();
            return null;
        });

        assertEquals("quill", choice.getSelectedItem());
        assertNull(pets.live(PetSettings.NAME_KEY));
    }

    @Test
    void should_notSave_when_theChoicesAreRefreshed() throws Exception {
        pets.saved("custom", "Hex");
        pets.set(PetSettings.NAME_KEY, "custom");
        FieldComboBox<String> choice = choice();
        pets.saved("custom2", "Rover");
        PetFixture.onEdt(() -> {
            PetSettings.refreshChoices(choice);
            return null;
        });
        assertTrue(items(choice).contains("custom2"));
        assertEquals("custom", choice.getSelectedItem());

        pets.set(PetConfig.CUSTOM_PATH_PROPERTY, "");
        PetFixture.onEdt(() -> {
            PetSettings.refreshChoices(choice);
            return null;
        });
        assertEquals("quill", choice.getSelectedItem(), "a pet without a file is not on the list");
        assertEquals("", Files.readString(pets.properties));
    }

    private FieldComboBox<String> choice() throws Exception {
        return choice(null);
    }

    private FieldComboBox<String> choice(Component window) throws Exception {
        return PetFixture.onEdt(() -> {
            SettingsDialog.Setting row = PetSettings.rows(window, pets.properties).stream()
                    .filter(setting -> "Pet".equals(setting.title()))
                    .findFirst()
                    .orElseThrow();
            @SuppressWarnings("unchecked")
            FieldComboBox<String> combo = (FieldComboBox<String>) ((DsField) row.control()).control();
            return combo;
        });
    }

    private static List<String> items(FieldComboBox<String> choice) {
        List<String> items = new ArrayList<>();
        for (int index = 0; index < choice.getItemCount(); index++) {
            items.add(choice.getItemAt(index));
        }
        return items;
    }

    private static String shown(FieldComboBox<String> choice, String pet) throws Exception {
        return PetFixture.onEdt(() -> ((javax.swing.JLabel) choice.getRenderer()
                .getListCellRendererComponent(new javax.swing.JList<>(), pet, 0, false, false)).getText());
    }
}
