package org.qainsights.jmeter.ai.gui;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.awt.Container;
import java.nio.file.Path;
import java.util.stream.Stream;

import javax.swing.JButton;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.service.skills.SkillLibrary;

class SkillsDialogTest {

    @TempDir
    Path tempDir;

    @Test
    @DisabledIfSystemProperty(named = "java.awt.headless", matches = "true")
    void togglesPersistAndBuiltInUsesDuplicateInsteadOfDelete() throws Exception {
        SkillLibrary library = SkillLibrary.load(tempDir);
        SwingUtilities.invokeAndWait(() -> {
            SkillsDialog dialog = new SkillsDialog(null, library);
            try {
                assertNotNull(dialog.selectedSkill());
                assertTrue(dialog.selectedSkill().builtin());
                assertTrue(button(dialog.getContentPane(), "Duplicate\u2026").isEnabled());
                assertFalse(button(dialog.getContentPane(), "Delete").isEnabled());

                DsCheckBox firstToggle = descendants(dialog.getContentPane())
                        .filter(DsCheckBox.class::isInstance)
                        .map(DsCheckBox.class::cast)
                        .findFirst()
                        .orElseThrow();
                assertTrue(firstToggle.isSelected());
                firstToggle.doClick();
                assertFalse(SkillLibrary.load(tempDir).find(dialog.selectedSkill().name()).orElseThrow().enabled());
            } finally {
                dialog.dispose();
            }
        });
    }

    private static JButton button(Container root, String text) {
        return descendants(root)
                .filter(JButton.class::isInstance)
                .map(JButton.class::cast)
                .filter(b -> text.equals(b.getText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No button named " + text));
    }

    private static Stream<Component> descendants(Container root) {
        return java.util.Arrays.stream(root.getComponents())
                .flatMap(c -> c instanceof Container sub
                        ? Stream.concat(Stream.of(c), descendants(sub))
                        : Stream.of(c));
    }
}
