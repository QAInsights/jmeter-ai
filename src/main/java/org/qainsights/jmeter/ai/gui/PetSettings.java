package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Stream;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.filechooser.FileNameExtensionFilter;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.pet.PetBootstrap;
import org.qainsights.jmeter.ai.pet.PetConfig;
import org.qainsights.jmeter.ai.pet.PetSpriteSheet;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/**
 * Settings rows for the JMeter pet: enable, which pet, custom atlas, and how big.
 * Saving any of them calls {@link PetBootstrap#applyConfig()}, which starts, stops or
 * restarts the pet without a restart.
 */
final class PetSettings {

    static final String ENABLE_KEY = "jmeter.pet.enable";
    static final String NAME_KEY = "jmeter.pet.name";
    static final String SCALE_KEY = "jmeter.pet.scale";
    static final String CUSTOM_PATH_KEY = PetConfig.CUSTOM_PATH_PROPERTY;

    private PetSettings() {
    }

    static List<SettingsDialog.Setting> rows(Component dialog, Path propertiesPath) {
        String[] pets = Stream.concat(PetConfig.BUILT_IN_PETS.stream(), Stream.of(PetConfig.CUSTOM_PET))
                .toArray(String[]::new);

        PlaceholderTextField scale = SettingsControls.decimalField(dialog, propertiesPath,
                SCALE_KEY, String.valueOf(PetConfig.DEFAULT_SCALE),
                PetConfig.MIN_SCALE, PetConfig.MAX_SCALE, PetBootstrap::applyConfig);
        scale.setColumns(5);
        scale.getAccessibleContext().setAccessibleName("Pet size");
        FieldComboBox<String> petChoice = SettingsControls.choiceCombo(dialog, propertiesPath, NAME_KEY,
                PetConfig.DEFAULT_PET, pets, PetSettings::capitalize, s -> s,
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
                new SettingsDialog.Setting(SettingsDialog.Section.INTERFACE, "Custom pet atlas",
                        "Transparent PNG sprite atlas, such as a Feather Wand export from robots.dosa.dev.",
                        "custom pet atlas sprite robots png transparent",
                        customAtlasControl(dialog, propertiesPath, petChoice)),
                new SettingsDialog.Setting(SettingsDialog.Section.INTERFACE, "Pet size",
                        "Render scale; 1.0 is full size.",
                        "pet scale size", new DsField(scale)));
    }

    private static JComponent customAtlasControl(Component dialog, Path propertiesPath,
                                                 FieldComboBox<String> petChoice) {
        PlaceholderTextField field = new PlaceholderTextField();
        field.setColumns(24);
        field.setText(SettingsControls.read(CUSTOM_PATH_KEY, "").trim());
        field.setPlaceholder("/path/to/spritesheet.png");
        field.getAccessibleContext().setAccessibleName("Custom pet atlas path");
        field.addActionListener(event -> commitCustomAtlas(dialog, propertiesPath, field, petChoice, true));
        field.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent event) {
                commitCustomAtlas(dialog, propertiesPath, field, petChoice, false);
            }
        });

        DsButton choose = new DsButton("Choose...", DsButton.Kind.OUTLINED).compact();
        choose.getAccessibleContext().setAccessibleName("Choose custom pet atlas");
        choose.addActionListener(event -> chooseCustomAtlas(dialog, propertiesPath, field, petChoice));
        return new DsField(field, choose);
    }

    private static void chooseCustomAtlas(Component dialog, Path propertiesPath, PlaceholderTextField field,
                                          FieldComboBox<String> petChoice) {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new FileNameExtensionFilter("PNG images", "png"));
        if (chooser.showOpenDialog(dialog) == JFileChooser.APPROVE_OPTION) {
            field.setText(chooser.getSelectedFile().getAbsolutePath());
            commitCustomAtlas(dialog, propertiesPath, field, petChoice, true);
        }
    }

    private static void commitCustomAtlas(Component dialog, Path propertiesPath, PlaceholderTextField field,
                                          FieldComboBox<String> petChoice, boolean explicit) {
        String configured = SettingsControls.read(CUSTOM_PATH_KEY, "").trim();
        String value = field.getText().trim();
        String currentPet = SettingsControls.read(NAME_KEY, PetConfig.DEFAULT_PET).trim();
        boolean customActive = PetConfig.CUSTOM_PET.equalsIgnoreCase(currentPet);
        if (value.equals(configured)) {
            if (value.isEmpty() || !explicit) {
                return;
            }
            if (customActive) {
                ValidatedAtlas validation = validateCustomAtlas(value);
                if (validation.error() != null) {
                    DsToast.error(dialog, validation.error());
                    return;
                }
                PetBootstrap.reloadConfig(validation.sheet());
                return;
            }
        }
        ValidatedAtlas validation = validateCustomAtlas(value);
        if (validation.error() != null) {
            field.setText(configured);
            DsToast.error(dialog, validation.error());
            return;
        }

        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        values.put(CUSTOM_PATH_KEY, value);
        if (!value.isEmpty()) {
            values.put(NAME_KEY, PetConfig.CUSTOM_PET);
        } else if (customActive) {
            values.put(NAME_KEY, PetConfig.DEFAULT_PET);
        }
        if (SettingsControls.save(dialog, propertiesPath, values)) {
            petChoice.setSelectedItem(values.getOrDefault(NAME_KEY,
                    SettingsControls.read(NAME_KEY, PetConfig.DEFAULT_PET).trim()));
            PetBootstrap.applyConfig(validation.sheet());
        } else {
            field.setText(configured);
        }
    }

    private static String validatePetChoice(String pet) {
        if (!PetConfig.CUSTOM_PET.equals(pet)) {
            return null;
        }
        String path = SettingsControls.read(CUSTOM_PATH_KEY, "").trim();
        if (path.isEmpty()) {
            return "Choose a custom pet atlas PNG first.";
        }
        return validateCustomAtlas(path).error();
    }

    private static ValidatedAtlas validateCustomAtlas(String value) {
        if (value.isEmpty()) {
            return new ValidatedAtlas(null, null);
        }
        try {
            return new ValidatedAtlas(null, PetSpriteSheet.loadCustom(value));
        } catch (IOException e) {
            return new ValidatedAtlas(e.getMessage(), null);
        } catch (RuntimeException e) {
            return new ValidatedAtlas("Pet atlas could not be validated.", null);
        }
    }

    private record ValidatedAtlas(String error, PetSpriteSheet sheet) {
    }

    private static String capitalize(String name) {
        return name.isEmpty() ? name : Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }
}
