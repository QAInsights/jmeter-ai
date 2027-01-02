package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Dimension;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JPanel;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.pet.CustomPets;
import org.qainsights.jmeter.ai.pet.CustomPets.CustomPet;
import org.qainsights.jmeter.ai.pet.PetBootstrap;
import org.qainsights.jmeter.ai.pet.PetConfig;
import org.qainsights.jmeter.ai.pet.PetSpriteSheet;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/**
 * Settings rows for the JMeter pet: enable, which pet, the custom pets, and how big.
 * Saving any of them calls {@link PetBootstrap#applyConfig()}, which starts, stops or
 * restarts the pet without a restart.
 */
final class PetSettings {

    static final String ENABLE_KEY = "jmeter.pet.enable";
    static final String NAME_KEY = "jmeter.pet.name";
    static final String SCALE_KEY = "jmeter.pet.scale";

    private PetSettings() {
    }

    static List<SettingsDialog.Setting> rows(Component dialog, Path propertiesPath) {
        PlaceholderTextField scale = SettingsControls.decimalField(dialog, propertiesPath,
                SCALE_KEY, String.valueOf(PetConfig.DEFAULT_SCALE),
                PetConfig.MIN_SCALE, PetConfig.MAX_SCALE, PetBootstrap::applyConfig);
        scale.setColumns(5);
        scale.getAccessibleContext().setAccessibleName("Pet size");
        FieldComboBox<String> petChoice = SettingsControls.choiceCombo(dialog, propertiesPath, NAME_KEY,
                PetConfig.DEFAULT_PET, petIds(), PetSettings::label, s -> s,
                PetBootstrap::applyConfig, PetSettings::validatePetChoice);

        return List.of(
                new SettingsDialog.Setting(SettingsDialog.Section.INTERFACE, "JMeter pet",
                        "A small companion in the bottom-left corner that reacts to test runs and chat.",
                        "pet companion sprite quill glim peacock monkey custom animation fun",
                        SettingsControls.toggle(dialog, propertiesPath, ENABLE_KEY, false,
                                TelemetryFeature.PREF_PET_ON, TelemetryFeature.PREF_PET_OFF,
                                PetBootstrap::applyConfig)),
                new SettingsDialog.Setting(SettingsDialog.Section.INTERFACE, "Pet",
                        "Which pet keeps you company.",
                        "quill glim peacock monkey custom",
                        new DsField(petChoice)),
                customPets(dialog, propertiesPath, petChoice),
                new SettingsDialog.Setting(SettingsDialog.Section.INTERFACE, "Pet size",
                        "Render scale; 1.0 is full size.",
                        "pet scale size", new DsField(scale)));
    }

    /** The custom pets row. The list has no control column, so it gets the full width. */
    private static SettingsDialog.Setting customPets(Component dialog, Path propertiesPath,
                                                     FieldComboBox<String> petChoice) {
        JPanel spacer = new JPanel();
        spacer.setOpaque(false);
        spacer.setPreferredSize(new Dimension(0, 0));
        spacer.putClientProperty(SettingsDialog.NO_CONTROL, Boolean.TRUE);
        return new SettingsDialog.Setting(SettingsDialog.Section.INTERFACE, "Custom pets",
                "Transparent PNG sprite atlases, such as Download for Feather Wand on robots.dosa.dev.",
                "custom pet atlas sprite robots png transparent create add edit remove", spacer,
                new CustomPetsPanel(dialog, propertiesPath, () -> refreshChoices(petChoice)));
    }

    /** The built-in pets, then the saved custom ones. */
    private static String[] petIds() {
        return Stream.concat(PetConfig.BUILT_IN_PETS.stream(), CustomPets.load().stream().map(CustomPet::id))
                .toArray(String[]::new);
    }

    /** Replaces the whole model at once, because adding items one by one would save a passing selection. */
    static void refreshChoices(FieldComboBox<String> petChoice) {
        DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>(petIds());
        String configured = PetConfig.fromJMeterProperties().getPetName();
        model.setSelectedItem(model.getIndexOf(configured) < 0 ? PetConfig.DEFAULT_PET : configured);
        petChoice.setModel(model);
    }

    private static String validatePetChoice(String pet) {
        if (!CustomPets.isCustomId(pet)) {
            return null;
        }
        try {
            PetSpriteSheet.loadCustom(SettingsControls.read(CustomPets.pathKey(pet), ""));
            return null;
        } catch (IOException e) {
            return e.getMessage();
        } catch (RuntimeException e) {
            return "Pet atlas could not be validated.";
        }
    }

    private static String label(String pet) {
        return CustomPets.load().stream()
                .filter(custom -> custom.id().equals(pet))
                .map(CustomPet::name)
                .findFirst()
                .orElseGet(() -> Character.toUpperCase(pet.charAt(0)) + pet.substring(1));
    }
}
