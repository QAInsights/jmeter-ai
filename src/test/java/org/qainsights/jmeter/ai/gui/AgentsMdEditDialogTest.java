package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.service.prompts.AgentsMd;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for {@link AgentsMdEditDialog}. The dialog is modal and never shown;
 * tests drive its text area and Save/Cancel buttons directly, with the
 * AGENTS.md location redirected to a temp file.
 */
class AgentsMdEditDialogTest {

    @TempDir
    Path tempDir;

    private String previousOverride;

    @BeforeEach
    void redirectAgentsFile() {
        previousOverride = System.getProperty(AgentsMd.PATH_PROPERTY);
        System.setProperty(AgentsMd.PATH_PROPERTY, tempDir.resolve("AGENTS.md").toString());
    }

    @AfterEach
    void restoreOverride() {
        if (previousOverride == null) {
            System.clearProperty(AgentsMd.PATH_PROPERTY);
        } else {
            System.setProperty(AgentsMd.PATH_PROPERTY, previousOverride);
        }
    }

    @Test
    @DisabledIfSystemProperty(named = "java.awt.headless", matches = "true")
    void prefillsFromDiskAndSaveWritesBack() throws Exception {
        AgentsMd.save("original instructions");
        SwingUtilities.invokeAndWait(() -> {
            AgentsMdEditDialog dialog = new AgentsMdEditDialog(null);
            try {
                JTextArea area = findArea(dialog.getContentPane());
                assertEquals("original instructions", area.getText());
                area.setText("updated instructions");
                button(dialog.getContentPane(), "Save").doClick();
                assertTrue(dialog.wasSaved());
                assertEquals("updated instructions", AgentsMd.load());
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    @DisabledIfSystemProperty(named = "java.awt.headless", matches = "true")
    void blankSaveClearsTheInstructions() throws Exception {
        AgentsMd.save("original");
        SwingUtilities.invokeAndWait(() -> {
            AgentsMdEditDialog dialog = new AgentsMdEditDialog(null);
            try {
                findArea(dialog.getContentPane()).setText("");
                button(dialog.getContentPane(), "Save").doClick();
                assertTrue(dialog.wasSaved());
                assertEquals("", AgentsMd.load());
                assertTrue(Files.notExists(tempDir.resolve("AGENTS.md")));
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    @DisabledIfSystemProperty(named = "java.awt.headless", matches = "true")
    void failedSaveShowsErrorAndKeepsFileIntact() throws Exception {
        AgentsMd.save("original");
        Path file = tempDir.resolve("AGENTS.md");
        PosixFileAttributeView posix = Files.getFileAttributeView(tempDir, PosixFileAttributeView.class);
        Set<PosixFilePermission> permissions = posix == null ? null : posix.readAttributes().permissions();
        DosFileAttributeView dos = posix == null
                ? Files.getFileAttributeView(file, DosFileAttributeView.class) : null;
        if (posix != null) {
            posix.setPermissions(PosixFilePermissions.fromString("r-x------"));
            Assumptions.assumeFalse(Files.isWritable(tempDir), "directory stayed writable");
        } else {
            Assumptions.assumeTrue(dos != null, "no way to block the write");
            dos.setReadOnly(true);
        }
        try {
            SwingUtilities.invokeAndWait(() -> {
                AgentsMdEditDialog dialog = new AgentsMdEditDialog(null);
                try {
                    findArea(dialog.getContentPane()).setText("replacement");
                    button(dialog.getContentPane(), "Save").doClick();
                    assertFalse(dialog.wasSaved());
                    assertEquals("original", AgentsMd.load());
                    assertTrue(labels(dialog.getContentPane()).stream()
                            .anyMatch(text -> text.contains("Could not save AGENTS.md")));
                } finally {
                    dialog.dispose();
                }
            });
        } finally {
            if (posix != null) {
                posix.setPermissions(permissions);
            } else if (dos != null) {
                dos.setReadOnly(false);
            }
        }
    }

    @Test
    @DisabledIfSystemProperty(named = "java.awt.headless", matches = "true")
    void unreadableFileDisablesSaveAndKeepsTheBytes() throws Exception {
        Path file = tempDir.resolve("AGENTS.md");
        byte[] original = new byte[] {(byte) 0xFF, (byte) 0xFE, 'h', 0};
        Files.write(file, original);
        SwingUtilities.invokeAndWait(() -> {
            AgentsMdEditDialog dialog = new AgentsMdEditDialog(null);
            try {
                JButton save = button(dialog.getContentPane(), "Save");
                assertFalse(save.isEnabled());
                assertFalse(button(dialog.getContentPane(), "Reset to template").isEnabled());
                assertFalse(findArea(dialog.getContentPane()).isEnabled());
                save.doClick();
                assertFalse(dialog.wasSaved());
                assertTrue(labels(dialog.getContentPane()).stream()
                        .anyMatch(text -> text.contains("Could not read AGENTS.md")));
            } finally {
                dialog.dispose();
            }
        });
        assertTrue(Arrays.equals(original, Files.readAllBytes(file)));
    }

    @Test
    @DisabledIfSystemProperty(named = "java.awt.headless", matches = "true")
    void cancelLeavesTheFileUntouched() throws Exception {
        AgentsMd.save("original");
        SwingUtilities.invokeAndWait(() -> {
            AgentsMdEditDialog dialog = new AgentsMdEditDialog(null);
            try {
                findArea(dialog.getContentPane()).setText("discarded");
                button(dialog.getContentPane(), "Cancel").doClick();
                assertFalse(dialog.wasSaved());
                assertEquals("original", AgentsMd.load());
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    @DisabledIfSystemProperty(named = "java.awt.headless", matches = "true")
    void emptyFileShowsStarterAndSavePersistsIt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AgentsMdEditDialog dialog = new AgentsMdEditDialog(null);
            try {
                JTextArea area = findArea(dialog.getContentPane());
                assertEquals(AgentsMd.STARTER_TEMPLATE, area.getText());
                button(dialog.getContentPane(), "Save").doClick();
                assertTrue(dialog.wasSaved());
                assertEquals(AgentsMd.STARTER_TEMPLATE, AgentsMd.load());
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    @DisabledIfSystemProperty(named = "java.awt.headless", matches = "true")
    void cancelWithStarterLeavesNoFile() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AgentsMdEditDialog dialog = new AgentsMdEditDialog(null);
            try {
                assertEquals(AgentsMd.STARTER_TEMPLATE, findArea(dialog.getContentPane()).getText());
                button(dialog.getContentPane(), "Cancel").doClick();
                assertFalse(dialog.wasSaved());
                assertTrue(Files.notExists(tempDir.resolve("AGENTS.md")));
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    @DisabledIfSystemProperty(named = "java.awt.headless", matches = "true")
    void resetRefillsTheStarterAndOnlySavePersistsIt() throws Exception {
        AgentsMd.save("my rules");
        SwingUtilities.invokeAndWait(() -> {
            AgentsMdEditDialog dialog = new AgentsMdEditDialog(null);
            try {
                JTextArea area = findArea(dialog.getContentPane());
                assertEquals("my rules", area.getText());
                button(dialog.getContentPane(), "Reset to template").doClick();
                assertEquals(AgentsMd.STARTER_TEMPLATE, area.getText());
                assertEquals("my rules", AgentsMd.load());
                button(dialog.getContentPane(), "Save").doClick();
                assertTrue(dialog.wasSaved());
                assertEquals(AgentsMd.STARTER_TEMPLATE, AgentsMd.load());
            } finally {
                dialog.dispose();
            }
        });
    }

    private static JTextArea findArea(Container root) {
        // DsDescription is also a JTextArea; the editor is the editable one.
        return descendants(root).filter(JTextArea.class::isInstance).map(JTextArea.class::cast)
                .filter(JTextArea::isEditable).findFirst().orElseThrow();
    }

    private static JButton button(Container root, String text) {
        return descendants(root).filter(JButton.class::isInstance).map(JButton.class::cast)
                .filter(button -> text.equals(button.getText())).findFirst().orElseThrow();
    }

    private static List<String> labels(Container root) {
        return descendants(root).filter(JLabel.class::isInstance).map(JLabel.class::cast)
                .map(JLabel::getText).toList();
    }

    private static Stream<Component> descendants(Container parent) {
        return Arrays.stream(parent.getComponents()).flatMap(component -> component instanceof Container child
                ? Stream.concat(Stream.of(component), descendants(child)) : Stream.of(component));
    }
}