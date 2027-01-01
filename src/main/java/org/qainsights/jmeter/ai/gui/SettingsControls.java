package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.function.Function;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;
import org.qainsights.jmeter.ai.utils.AiConfig;
import org.qainsights.jmeter.ai.utils.UserPropertiesWriter;

/**
 * The controls behind Settings rows. Each one reads the configured value, validates edits,
 * saves to {@code user.properties} at once and reverts itself when the write fails, because
 * {@link UserPropertiesWriter#apply} is all or nothing: a failed write never reaches the live
 * properties, so only the control needs rolling back.
 */
final class SettingsControls {

    private SettingsControls() {
    }

    /** The configured value of {@code key}; {@code defaultValue} when unset or not loaded yet. */
    static String read(String key, String defaultValue) {
        String value = AiConfig.getProperty(key, null);
        return value == null ? defaultValue : value;
    }

    static boolean readBoolean(String key, boolean defaultValue) {
        return Boolean.parseBoolean(read(key, Boolean.toString(defaultValue)).trim());
    }

    /** Writes {@code values}; on failure shows the cause on {@code noticeParent}. True when saved. */
    static boolean save(Component noticeParent, Path propertiesPath, LinkedHashMap<String, String> values) {
        try {
            UserPropertiesWriter.apply(propertiesPath, values);
            return true;
        } catch (IOException | IllegalArgumentException ex) {
            DsToast.error(noticeParent, "Could not save preference to user.properties:\n" + ex.getMessage());
            return false;
        }
    }

    static boolean save(Component noticeParent, Path propertiesPath, String key, String value) {
        LinkedHashMap<String, String> values = new LinkedHashMap<>();
        values.put(key, value);
        return save(noticeParent, propertiesPath, values);
    }

    /** A checkbox bound to a boolean property; {@code afterSave} runs after a successful save. */
    static DsCheckBox toggle(Component noticeParent, Path propertiesPath, String key, boolean defaultValue,
                             TelemetryFeature onCounter, TelemetryFeature offCounter, Runnable afterSave) {
        DsCheckBox box = new DsCheckBox();
        box.setSelected(readBoolean(key, defaultValue));
        box.addActionListener(event -> {
            boolean enabled = box.isSelected();
            if (save(noticeParent, propertiesPath, key, Boolean.toString(enabled))) {
                if (onCounter != null && offCounter != null) {
                    Telemetry.record(enabled ? onCounter : offCounter);
                }
                if (afterSave != null) {
                    afterSave.run();
                }
            } else {
                box.setSelected(!enabled);
            }
        });
        return box;
    }

    static DsCheckBox toggle(Component noticeParent, Path propertiesPath, String key, boolean defaultValue,
                             Runnable afterSave) {
        return toggle(noticeParent, propertiesPath, key, defaultValue, null, null, afterSave);
    }

    /**
     * A text field saved on Enter and on focus loss. {@code validate} returns an error message
     * when the value must not be saved, or {@code null} when it is fine; empty input saves as empty.
     */
    static PlaceholderTextField textField(Component noticeParent, Path propertiesPath, String key,
                                          String defaultValue, Function<String, String> validate,
                                          Runnable afterSave) {
        PlaceholderTextField field = new PlaceholderTextField();
        field.setText(read(key, defaultValue).trim());
        Runnable commit = () -> {
            String configured = read(key, defaultValue).trim();
            String value = field.getText().trim();
            if (value.equals(configured)) {
                return;
            }
            String error = validate == null ? null : validate.apply(value);
            if (error != null) {
                field.setText(configured);
                DsToast.error(noticeParent, error);
                return;
            }
            if (save(noticeParent, propertiesPath, key, value)) {
                if (afterSave != null) {
                    afterSave.run();
                }
            } else {
                field.setText(configured);
            }
        };
        field.addActionListener(event -> commit.run());
        field.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent event) {
                commit.run();
            }
        });
        return field;
    }

    static PlaceholderTextField textField(Component noticeParent, Path propertiesPath, String key,
                                          String defaultValue) {
        return textField(noticeParent, propertiesPath, key, defaultValue, null, null);
    }

    /** A whole-number field that only accepts values in {@code [min, max]}. */
    static PlaceholderTextField intField(Component noticeParent, Path propertiesPath, String key,
                                         String defaultValue, int min, int max, Runnable afterSave) {
        PlaceholderTextField field = textField(noticeParent, propertiesPath, key, defaultValue, value -> {
            try {
                int parsed = Integer.parseInt(value);
                return parsed >= min && parsed <= max ? null
                        : "Enter a whole number between " + min + " and " + max + ".";
            } catch (NumberFormatException e) {
                return "Enter a whole number between " + min + " and " + max + ".";
            }
        }, afterSave);
        NumericDocumentFilter.install(field, NumericDocumentFilter.Mode.WHOLE);
        return field;
    }

    /** A decimal field that only accepts values in {@code [min, max]}. */
    static PlaceholderTextField decimalField(Component noticeParent, Path propertiesPath, String key,
                                             String defaultValue, double min, double max, Runnable afterSave) {
        PlaceholderTextField field = textField(noticeParent, propertiesPath, key, defaultValue, value -> {
            try {
                double parsed = Double.parseDouble(value);
                return parsed >= min && parsed <= max ? null
                        : "Enter a number between " + min + " and " + max + ".";
            } catch (NumberFormatException e) {
                return "Enter a number between " + min + " and " + max + ".";
            }
        }, afterSave);
        NumericDocumentFilter.install(field, NumericDocumentFilter.Mode.DECIMAL);
        return field;
    }

    /**
     * A combo bound to a property; {@code valueOf} maps a choice to the saved value. A failed save
     * reselects the configured choice.
     */
    static <T> FieldComboBox<T> choiceCombo(Component noticeParent, Path propertiesPath, String key,
                                            String defaultValue, T[] items, Function<T, String> labeler,
                                            Function<T, String> valueOf, Runnable afterSave) {
        return choiceCombo(noticeParent, propertiesPath, key, defaultValue, items, labeler, valueOf, afterSave, null);
    }

    /**
     * A combo bound to a property, with an optional validation error that blocks saving.
     */
    static <T> FieldComboBox<T> choiceCombo(Component noticeParent, Path propertiesPath, String key,
                                            String defaultValue, T[] items, Function<T, String> labeler,
                                            Function<T, String> valueOf, Runnable afterSave,
                                            Function<T, String> validate) {
        FieldComboBox<T> combo = new FieldComboBox<>(items, labeler);
        selectConfigured(combo, key, defaultValue, valueOf);
        boolean[] syncing = {false};
        combo.addActionListener(event -> {
            if (syncing[0]) {
                return;
            }
            T selected = (T) combo.getSelectedItem();
            if (selected == null) {
                return;
            }
            String configured = read(key, defaultValue).trim();
            String value = valueOf.apply(selected);
            if (value.equals(configured)) {
                return;
            }
            String error = validate == null ? null : validate.apply(selected);
            if (error != null) {
                DsToast.error(noticeParent, error);
                syncing[0] = true;
                try {
                    selectConfigured(combo, key, defaultValue, valueOf);
                } finally {
                    syncing[0] = false;
                }
                return;
            }
            if (save(noticeParent, propertiesPath, key, value)) {
                if (afterSave != null) {
                    afterSave.run();
                }
            } else {
                syncing[0] = true;
                try {
                    selectConfigured(combo, key, defaultValue, valueOf);
                } finally {
                    syncing[0] = false;
                }
            }
        });
        return combo;
    }

    private static <T> void selectConfigured(FieldComboBox<T> combo, String key, String defaultValue,
                                             Function<T, String> valueOf) {
        String configured = read(key, defaultValue).trim();
        int caseInsensitive = -1;
        int fallback = -1;
        for (int index = 0; index < combo.getItemCount(); index++) {
            String itemValue = valueOf.apply(combo.getItemAt(index));
            if (itemValue.equals(configured)) {
                combo.setSelectedIndex(index);
                return;
            }
            if (caseInsensitive < 0 && itemValue.equalsIgnoreCase(configured)) {
                caseInsensitive = index;
            }
            if (fallback < 0 && itemValue.equals(defaultValue)) {
                fallback = index;
            }
        }
        if (caseInsensitive >= 0) {
            combo.setSelectedIndex(caseInsensitive);
            return;
        }
        if (fallback >= 0) {
            combo.setSelectedIndex(fallback);
        }
    }
}
