package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.nio.file.Path;
import java.util.List;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.pet.PetBootstrap;
import org.qainsights.jmeter.ai.pet.PetConfig;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/**
 * Settings rows for the JMeter pet: enable, which pet, and how big. Saving any of them calls
 * {@link PetBootstrap#applyConfig()}, which starts, stops or restarts the pet without a restart.
 */
final class PetSettings {

    static final String ENABLE_KEY = "jmeter.pet.enable";
    static final String NAME_KEY = "jmeter.pet.name";
    static final String SCALE_KEY = "jmeter.pet.scale";

    private PetSettings() {
    }

    static List<SettingsDialog.Setting> rows(Component dialog, Path propertiesPath) {
        String[] pets = PetConfig.ALLOWED_PETS.toArray(String[]::new);

        PlaceholderTextField scale = SettingsControls.decimalField(dialog, propertiesPath,
                SCALE_KEY, String.valueOf(PetConfig.DEFAULT_SCALE),
                PetConfig.MIN_SCALE, PetConfig.MAX_SCALE, PetBootstrap::applyConfig);
        scale.setColumns(5);
        scale.getAccessibleContext().setAccessibleName("Pet size");

        return List.of(
                new SettingsDialog.Setting(SettingsDialog.Section.INTERFACE, "JMeter pet",
                        "A small companion in the bottom-left corner that reacts to test runs and chat.",
                        "pet companion sprite quill glim peacock monkey animation fun",
                        SettingsControls.toggle(dialog, propertiesPath, ENABLE_KEY, false,
                                TelemetryFeature.PREF_PET_ON, TelemetryFeature.PREF_PET_OFF,
                                PetBootstrap::applyConfig)),
                new SettingsDialog.Setting(SettingsDialog.Section.INTERFACE, "Pet",
                        "Which pet keeps you company.",
                        "quill glim peacock monkey",
                        new DsField(SettingsControls.choiceCombo(dialog, propertiesPath, NAME_KEY,
                                PetConfig.DEFAULT_PET, pets, PetSettings::capitalize, s -> s,
                                PetBootstrap::applyConfig))),
                new SettingsDialog.Setting(SettingsDialog.Section.INTERFACE, "Pet size",
                        "Render scale; 1.0 is full size.",
                        "pet scale size", new DsField(scale)));
    }

    private static String capitalize(String name) {
        return name.isEmpty() ? name : Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }
}
