package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.event.FocusEvent;
import java.awt.Window;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.gui.ds.DsField;
import org.qainsights.jmeter.ai.pet.PetAnimator;
import org.qainsights.jmeter.ai.pet.PetBootstrap;
import org.qainsights.jmeter.ai.pet.PetConfig;
import org.qainsights.jmeter.ai.pet.PetSpriteSheet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** Persistence and validation behavior of the custom pet atlas settings rows. */
class PetSettingsTest {

    @TempDir
    Path tempDir;

    private Path newProps() throws Exception {
        Path props = tempDir.resolve("user.properties");
        Files.writeString(props, "");
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties(props.toString());
        }
        return props;
    }

    @Test
    void should_saveValidAtlasAndSelectCustomPet_when_pathCommits() throws Exception {
        Path props = newProps();
        Path atlas = copyBundledAtlas();
        removePetProperties();
        Component parent = noticeParent();
        try {
            try {
                List<SettingsDialog.Setting> rows = rowsOnEdt(parent, props);
                PlaceholderTextField atlasField = atlasField(rows);

                SwingUtilities.invokeAndWait(() -> {
                    atlasField.setText(atlas.toString());
                    atlasField.postActionEvent();
                });

                Properties saved = loadSaved(props);
                assertEquals(atlas.toString(), saved.getProperty(PetConfig.CUSTOM_PATH_PROPERTY));
                assertEquals(PetConfig.CUSTOM_PET, saved.getProperty(PetSettings.NAME_KEY));
                assertEquals(atlas.toString(), JMeterUtils.getProperty(PetConfig.CUSTOM_PATH_PROPERTY));
                assertEquals(PetConfig.CUSTOM_PET, JMeterUtils.getProperty(PetSettings.NAME_KEY));

                SwingUtilities.invokeAndWait(() -> {
                    atlasField.setText("");
                    atlasField.postActionEvent();
                });
                assertEquals(PetConfig.DEFAULT_PET, JMeterUtils.getProperty(PetSettings.NAME_KEY));
                assertEquals("", JMeterUtils.getProperty(PetConfig.CUSTOM_PATH_PROPERTY));
                assertEquals("", loadSaved(props).getProperty(PetConfig.CUSTOM_PATH_PROPERTY));
            } finally {
                disposeNoticeParent(parent);
            }
        } finally {
            removePetProperties();
        }
    }

    @Test
    void should_notSwitchPet_when_savedAtlasFieldLosesFocusWithoutEdits() throws Exception {
        Path props = newProps();
        Path atlas = copyBundledAtlas();
        removePetProperties();
        JMeterUtils.setProperty(PetConfig.CUSTOM_PATH_PROPERTY, atlas.toString());
        JMeterUtils.setProperty(PetSettings.NAME_KEY, PetConfig.DEFAULT_PET);
        try {
            Component parent = noticeParent();
            try {
                List<SettingsDialog.Setting> rows = rowsOnEdt(parent, props);
                PlaceholderTextField atlasField = atlasField(rows);
                assertEquals(atlas.toString(), atlasField.getText());

                SwingUtilities.invokeAndWait(() -> {
                    FocusEvent focusLost = new FocusEvent(atlasField, FocusEvent.FOCUS_LOST);
                    for (java.awt.event.FocusListener listener : atlasField.getFocusListeners()) {
                        listener.focusLost(focusLost);
                    }
                });
                assertEquals(PetConfig.DEFAULT_PET, JMeterUtils.getProperty(PetSettings.NAME_KEY));
                assertFalse(Files.readString(props).contains(PetSettings.NAME_KEY + "=" + PetConfig.CUSTOM_PET));

                SwingUtilities.invokeAndWait(atlasField::postActionEvent);
                assertEquals(PetConfig.CUSTOM_PET, JMeterUtils.getProperty(PetSettings.NAME_KEY));
            } finally {
                disposeNoticeParent(parent);
            }
        } finally {
            removePetProperties();
        }
    }

    @Test
    void shouldReloadLivePet_when_savedCustomAtlasPathCommitsExplicitly() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        Path props = newProps();
        Path atlas = copyBundledAtlas();
        String previousEnabled = JMeterUtils.getProperty("jmeter.pet.enable");
        String previousName = JMeterUtils.getProperty(PetSettings.NAME_KEY);
        String previousScale = JMeterUtils.getProperty("jmeter.pet.scale");
        String previousPath = JMeterUtils.getProperty(PetConfig.CUSTOM_PATH_PROPERTY);
        try {
            JMeterUtils.setProperty("jmeter.pet.enable", "true");
            JMeterUtils.setProperty(PetSettings.NAME_KEY, PetConfig.CUSTOM_PET);
            JMeterUtils.setProperty("jmeter.pet.scale", "1.0");
            JMeterUtils.setProperty(PetConfig.CUSTOM_PATH_PROPERTY, atlas.toString());
            PetBootstrap.applyConfig();
            PetAnimator before = PetBootstrap.animator();
            assertNotNull(before);

            Component parent = noticeParent();
            try {
                List<SettingsDialog.Setting> rows = rowsOnEdt(parent, props);
                PlaceholderTextField atlasField = atlasField(rows);
                assertEquals(atlas.toString(), atlasField.getText());
                SwingUtilities.invokeAndWait(atlasField::postActionEvent);
                PetAnimator replacement = PetBootstrap.animator();
                assertNotNull(replacement, "the reloaded pet is still running");
                assertNotSame(before, replacement);
            } finally {
                disposeNoticeParent(parent);
            }
        } finally {
            restoreProperty("jmeter.pet.enable", previousEnabled);
            restoreProperty(PetSettings.NAME_KEY, previousName);
            restoreProperty("jmeter.pet.scale", previousScale);
            restoreProperty(PetConfig.CUSTOM_PATH_PROPERTY, previousPath);
            PetBootstrap.applyConfig();
        }
    }

    @Test
    void should_rejectInvalidAtlasWithoutSaving_when_pathCommits() throws Exception {
        Path props = newProps();
        Path invalid = tempDir.resolve("invalid.png");
        Files.writeString(invalid, "not a png");
        removePetProperties();
        try {
            Component parent = noticeParent();
            try {
                List<SettingsDialog.Setting> rows = rowsOnEdt(parent, props);
                PlaceholderTextField atlasField = atlasField(rows);

                SwingUtilities.invokeAndWait(() -> {
                    atlasField.setText(invalid.toString());
                    atlasField.postActionEvent();
                });

                assertEquals("", atlasField.getText());
            } finally {
                disposeNoticeParent(parent);
            }
            assertFalse(Files.readString(props).contains(PetConfig.CUSTOM_PATH_PROPERTY + "=" + invalid));
            assertFalse(PetConfig.CUSTOM_PET.equals(JMeterUtils.getProperty(PetSettings.NAME_KEY)));
        } finally {
            removePetProperties();
        }
    }

    @Test
    void should_keepConfiguredPet_when_customIsChosenWithoutValidAtlas() throws Exception {
        Path props = newProps();
        removePetProperties();
        try {
            Component parent = noticeParent();
            try {
                List<SettingsDialog.Setting> rows = rowsOnEdt(parent, props);
                SettingsDialog.Setting petRow = rows.stream()
                        .filter(row -> "Pet".equals(row.title()))
                        .findFirst()
                        .orElseThrow();
                FieldComboBox<?> rawCombo = (FieldComboBox<?>) ((DsField) petRow.control()).control();
                @SuppressWarnings("unchecked")
                FieldComboBox<String> combo = (FieldComboBox<String>) rawCombo;

                SwingUtilities.invokeAndWait(() -> combo.setSelectedItem(PetConfig.CUSTOM_PET));

                assertEquals(PetConfig.DEFAULT_PET, combo.getSelectedItem());
                assertFalse(PetConfig.CUSTOM_PET.equals(JMeterUtils.getProperty(PetSettings.NAME_KEY)));
            } finally {
                disposeNoticeParent(parent);
            }
        } finally {
            removePetProperties();
        }
    }

    private static Component noticeParent() throws Exception {
        if (GraphicsEnvironment.isHeadless()) {
            return null;
        }
        Component[] parent = new Component[1];
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            JPanel content = new JPanel();
            frame.setContentPane(content);
            frame.setSize(320, 200);
            frame.setVisible(true);
            parent[0] = content;
        });
        return parent[0];
    }

    private static void disposeNoticeParent(Component parent) throws Exception {
        if (parent == null) {
            return;
        }
        SwingUtilities.invokeAndWait(() -> {
            Window window = SwingUtilities.getWindowAncestor(parent);
            if (window != null) {
                window.dispose();
            }
        });
    }

    private static PlaceholderTextField atlasField(List<SettingsDialog.Setting> rows) {
        SettingsDialog.Setting row = rows.stream()
                .filter(setting -> "Custom pet atlas".equals(setting.title()))
                .findFirst()
                .orElseThrow();
        return (PlaceholderTextField) ((DsField) row.control()).control();
    }

    private Path copyBundledAtlas() throws Exception {
        Path target = tempDir.resolve("custom-atlas.png");
        try (InputStream in = PetSpriteSheet.class.getResourceAsStream(
                "/org/qainsights/jmeter/ai/pet/quill/spritesheet.png")) {
            assertNotNull(in);
            Files.copy(in, target);
        }
        return target;
    }

    private static List<SettingsDialog.Setting> rowsOnEdt(Component parent, Path props) throws Exception {
        AtomicReference<List<SettingsDialog.Setting>> rows = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> rows.set(PetSettings.rows(parent, props)));
        return rows.get();
    }

    private static Properties loadSaved(Path props) throws Exception {
        Properties saved = new Properties();
        try (InputStream in = Files.newInputStream(props)) {
            saved.load(in);
        }
        return saved;
    }

    private static void restoreProperty(String key, String value) {
        if (value == null) {
            JMeterUtils.getJMeterProperties().remove(key);
        } else {
            JMeterUtils.setProperty(key, value);
        }
    }

    private static void removePetProperties() {
        if (JMeterUtils.getJMeterProperties() == null) {
            return;
        }
        JMeterUtils.getJMeterProperties().remove(PetSettings.NAME_KEY);
        JMeterUtils.getJMeterProperties().remove(PetConfig.CUSTOM_PATH_PROPERTY);
    }
}
