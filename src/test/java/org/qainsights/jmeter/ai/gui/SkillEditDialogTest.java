package org.qainsights.jmeter.ai.gui;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.awt.Container;
import java.nio.file.Path;
import java.util.stream.Stream;

import javax.swing.JButton;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.service.skills.Skill;
import org.qainsights.jmeter.ai.service.skills.SkillLibrary;

class SkillEditDialogTest {

    @TempDir
    Path tempDir;

    @Test
    void validateRejectsBadNamesBuiltInsDuplicatesAndBlankFields() {
        SkillLibrary library = SkillLibrary.load(tempDir);
        assertNotNull(SkillEditDialog.validate(library, "Bad_Name", "desc", "body", false));
        assertNotNull(SkillEditDialog.validate(library, "oauth2-token-refresh", "desc", "body", false));
        assertNotNull(SkillEditDialog.validate(library, "valid-name", "   ", "body", false));
        assertNotNull(SkillEditDialog.validate(library, "valid-name", "desc", "   ", false));
        assertNull(SkillEditDialog.validate(library, "valid-name", "desc", "body", false));

        assertTrue(library.saveUserSkill("valid-name", "desc", "body"));
        assertNotNull(SkillEditDialog.validate(library, "valid-name", "desc", "body", false));
        assertNull(SkillEditDialog.validate(library, "valid-name", "desc", "body", true));
    }

    @Test
    void suggestCopyNameAndNewNameAvoidExistingAndBuiltinNames() {
        SkillLibrary library = SkillLibrary.load(tempDir);
        assertEquals(SkillLibrary.STARTER_NAME, SkillEditDialog.suggestNewName(library));
        assertTrue(library.saveUserSkill(SkillLibrary.STARTER_NAME, "Starter", "Body"));
        assertEquals(SkillLibrary.STARTER_NAME + "-2", SkillEditDialog.suggestNewName(library));

        assertEquals("oauth2-token-refresh-custom",
                SkillEditDialog.suggestCopyName(library, "oauth2-token-refresh"));
        assertTrue(library.saveUserSkill("oauth2-token-refresh-custom", "Custom", "Body"));
        assertEquals("oauth2-token-refresh-custom-2",
                SkillEditDialog.suggestCopyName(library, "oauth2-token-refresh"));
    }

    @Test
    @DisabledIfSystemProperty(named = "java.awt.headless", matches = "true")
    void duplicateBuiltInCopiesReferencesEvenWhenDisabled() throws Exception {
        SkillLibrary library = SkillLibrary.load(tempDir);
        assertTrue(library.setEnabled("oauth2-token-refresh", false));
        Skill builtin = library.find("oauth2-token-refresh").orElseThrow();
        SwingUtilities.invokeAndWait(() -> {
            SkillEditDialog dialog = SkillEditDialog.forDuplicate(null, library, builtin);
            try {
                button(dialog.getContentPane(), "Save").doClick();
                assertTrue(dialog.wasSaved());
                Skill copy = SkillLibrary.load(tempDir).find("oauth2-token-refresh-custom").orElseThrow();
                assertFalse(copy.builtin());
                assertEquals(builtin.referenceFiles(), copy.referenceFiles());
                assertTrue(SkillLibrary.load(tempDir)
                        .readReference("oauth2-token-refresh-custom", "groovy-refresh.md").isPresent());
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    @DisabledIfSystemProperty(named = "java.awt.headless", matches = "true")
    void forNewPrefillsStarterAndSavePersists() throws Exception {
        SkillLibrary library = SkillLibrary.load(tempDir);
        SwingUtilities.invokeAndWait(() -> {
            SkillEditDialog dialog = SkillEditDialog.forNew(null, library);
            try {
                ListOfFields fields = new ListOfFields(dialog.getContentPane());
                assertEquals(SkillLibrary.STARTER_NAME, fields.name.getText());
                fields.name.setText("kafka-smoke");
                fields.description.setText("Kafka smoke test checks");
                JTextArea body = descendants(dialog.getContentPane())
                        .filter(JTextArea.class::isInstance)
                        .map(JTextArea.class::cast)
                        .filter(a -> "Skill instructions".equals(a.getAccessibleContext().getAccessibleName()))
                        .findFirst()
                        .orElseThrow();
                body.setText("# Kafka checks\nVerify producer latency.");
                button(dialog.getContentPane(), "Save").doClick();
                assertTrue(dialog.wasSaved());
                Skill created = SkillLibrary.load(tempDir).find("kafka-smoke").orElseThrow();
                assertEquals("Kafka smoke test checks", created.description());
                assertTrue(created.body().contains("Verify producer latency."));
            } finally {
                dialog.dispose();
            }
        });
    }

    private static final class ListOfFields {
        final JTextField name;
        final JTextField description;

        ListOfFields(Container root) {
            var fields = descendants(root)
                    .filter(JTextField.class::isInstance)
                    .map(JTextField.class::cast)
                    .toList();
            this.name = fields.get(0);
            this.description = fields.get(1);
        }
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
