package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Save/rollback behaviour of the shared Settings controls: a failed write reverts the control and
 * never touches the live properties, because {@code UserPropertiesWriter.apply} is all or nothing.
 */
class SettingsControlsTest {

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

    private static void removeJMeterProp(String key) {
        if (JMeterUtils.getJMeterProperties() != null) {
            JMeterUtils.getJMeterProperties().remove(key);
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

    private static void onEdt(ThrowingRunnable action) throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                action.run();
            } catch (Throwable throwable) {
                failure.set(throwable);
            }
        });
        Throwable throwable = failure.get();
        if (throwable instanceof Exception exception) {
            throw exception;
        }
        if (throwable instanceof Error error) {
            throw error;
        }
        if (throwable != null) {
            throw new AssertionError(throwable);
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    @Test
    void should_saveToggleToFileAndLiveProperties_when_writeSucceeds() throws Exception {
        Path props = newProps();
        removeJMeterProp(PetSettings.ENABLE_KEY);
        try {
            onEdt(() -> {
                DsCheckBox box = SettingsControls.toggle(null, props, PetSettings.ENABLE_KEY, false,
                        null, null, null);
                assertFalse(box.isSelected());

                box.doClick(0);

                assertTrue(box.isSelected());
                assertTrue(Files.readString(props).contains("jmeter.pet.enable=true"));
                assertEquals("true", JMeterUtils.getProperty(PetSettings.ENABLE_KEY));
            });
        } finally {
            removeJMeterProp(PetSettings.ENABLE_KEY);
        }
    }

    @Test
    void should_revertToggleAndKeepLiveValue_when_writeFails() throws Exception {
        newProps();
        // A regular file where the properties' parent directory should be: the write must fail.
        Path blocker = tempDir.resolve("blocker");
        Files.writeString(blocker, "x");
        Path brokenProps = blocker.resolve("user.properties");
        removeJMeterProp(PetSettings.ENABLE_KEY);
        Component parent = noticeParent();
        try {
            onEdt(() -> {
                DsCheckBox box = SettingsControls.toggle(parent, brokenProps, PetSettings.ENABLE_KEY, false,
                        null, null, null);

                box.doClick(0);

                assertFalse(box.isSelected(), "a failed save reverts the checkbox");
                assertNotEquals("true", JMeterUtils.getProperty(PetSettings.ENABLE_KEY),
                        "the live property must not change when the file write fails");
            });
        } finally {
            disposeNoticeParent(parent);
            removeJMeterProp(PetSettings.ENABLE_KEY);
        }
    }

    @Test
    void should_rejectOutOfRangeValue_when_intFieldCommits() throws Exception {
        Path props = newProps();
        removeJMeterProp("jmeter.ai.fix.max.rounds");
        Component parent = noticeParent();
        try {
            onEdt(() -> {
                PlaceholderTextField field = SettingsControls.intField(parent, props,
                        "jmeter.ai.fix.max.rounds", "5", 1, 10, null);
                assertEquals("5", field.getText());

                field.setText("42");
                field.postActionEvent();
                assertEquals("5", field.getText(), "invalid input restores the configured value");
                assertFalse(Files.readString(props).contains("max.rounds=42"));

                field.setText("7");
                field.postActionEvent();
                assertTrue(Files.readString(props).contains("jmeter.ai.fix.max.rounds=7"));
                assertEquals("7", JMeterUtils.getProperty("jmeter.ai.fix.max.rounds"));
            });
        } finally {
            disposeNoticeParent(parent);
            removeJMeterProp("jmeter.ai.fix.max.rounds");
        }
    }

    @Test
    void should_rejectNonNumericValue_when_decimalFieldCommits() throws Exception {
        Path props = newProps();
        removeJMeterProp("jmeter.ai.correlation.min_entropy");
        Component parent = noticeParent();
        try {
            onEdt(() -> {
                PlaceholderTextField field = SettingsControls.decimalField(parent, props,
                        "jmeter.ai.correlation.min_entropy", "2.8", 0, 8, null);

                field.setText(".");
                field.postActionEvent();
                assertEquals("2.8", field.getText());

                field.setText("3.5");
                field.postActionEvent();
                assertTrue(Files.readString(props).contains("jmeter.ai.correlation.min_entropy=3.5"));
            });
        } finally {
            disposeNoticeParent(parent);
            removeJMeterProp("jmeter.ai.correlation.min_entropy");
        }
    }

    @Test
    void should_restoreConfiguredChoice_when_comboSaveFails() throws Exception {
        newProps();
        Path blocker = tempDir.resolve("blocker2");
        Files.writeString(blocker, "x");
        Path brokenProps = blocker.resolve("user.properties");
        removeJMeterProp(PetSettings.NAME_KEY);
        Component parent = noticeParent();
        try {
            onEdt(() -> {
                String[] pets = {"quill", "glim"};
                FieldComboBox<String> combo = SettingsControls.choiceCombo(parent, brokenProps,
                        PetSettings.NAME_KEY, "quill", pets, value -> value, value -> value, null);
                assertEquals("quill", combo.getSelectedItem());

                combo.setSelectedItem("glim");

                assertEquals("quill", combo.getSelectedItem(), "a failed save reselects the configured choice");
                assertNotEquals("glim", JMeterUtils.getProperty(PetSettings.NAME_KEY));
            });
        } finally {
            disposeNoticeParent(parent);
            removeJMeterProp(PetSettings.NAME_KEY);
        }
    }

    @Test
    void should_matchPetNameIgnoringCase_and_fallBackToDefaultWhenUnknown() throws Exception {
        newProps();
        String previous = JMeterUtils.getProperty(PetSettings.NAME_KEY);
        String[] pets = {"quill", "glim"};
        try {
            onEdt(() -> {
                JMeterUtils.setProperty(PetSettings.NAME_KEY, "GLIM");
                FieldComboBox<String> matched = SettingsControls.choiceCombo(null,
                        tempDir.resolve("unused.properties"), PetSettings.NAME_KEY, "quill", pets,
                        value -> value, value -> value, null);
                assertEquals("glim", matched.getSelectedItem());

                JMeterUtils.setProperty(PetSettings.NAME_KEY, "not-a-pet");
                FieldComboBox<String> fallback = SettingsControls.choiceCombo(null,
                        tempDir.resolve("unused.properties"), PetSettings.NAME_KEY, "quill", pets,
                        value -> value, value -> value, null);
                assertEquals("quill", fallback.getSelectedItem());
            });
        } finally {
            if (previous == null) {
                removeJMeterProp(PetSettings.NAME_KEY);
            } else {
                JMeterUtils.setProperty(PetSettings.NAME_KEY, previous);
            }
        }
    }
}
