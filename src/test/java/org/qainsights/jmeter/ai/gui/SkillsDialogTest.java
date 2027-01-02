package org.qainsights.jmeter.ai.gui;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;

import java.awt.Component;
import java.awt.Container;
import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.util.stream.Stream;

import javax.swing.JButton;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.qainsights.jmeter.ai.gui.ds.DsCheckBox;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.service.skills.SkillLibrary;

class SkillsDialogTest {

    private static final String DIRECTORY_LINK = "Browse more skills on jmeter.ai";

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

    @Test
    @DisabledIfSystemProperty(named = "java.awt.headless", matches = "true")
    void directoryLinkOpensTheSkillsPageAndNamesItForScreenReaders() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            SkillsDialog dialog = new SkillsDialog(null, SkillLibrary.load(tempDir));
            try (var panel = mockStatic(AiChatPanel.class)) {
                JButton link = button(dialog.getContentPane(), DIRECTORY_LINK);
                assertTrue(link.isFocusable());
                assertEquals("https://jmeter.ai/skills/", link.getToolTipText());
                assertEquals(DIRECTORY_LINK + " (opens in your browser)",
                        link.getAccessibleContext().getAccessibleName());

                link.doClick(0);

                panel.verify(() -> AiChatPanel.openLink(
                        dialog, "https://jmeter.ai/skills/", "skills directory"));
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    @DisabledIfSystemProperty(named = "java.awt.headless", matches = "true")
    void enterOnTheDirectoryLinkOpensItInsteadOfClosingTheDialog() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            SkillsDialog dialog = new SkillsDialog(null, SkillLibrary.load(tempDir));
            try (var panel = mockStatic(AiChatPanel.class)) {
                JButton link = button(dialog.getContentPane(), DIRECTORY_LINK);
                for (int id : new int[]{KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED}) {
                    SwingUtilities.processKeyBindings(new KeyEvent(
                            link, id, System.currentTimeMillis(), 0, KeyEvent.VK_ENTER, '\n'));
                }

                panel.verify(() -> AiChatPanel.openLink(
                        dialog, "https://jmeter.ai/skills/", "skills directory"));
                assertTrue(dialog.isDisplayable());
            } finally {
                dialog.dispose();
            }
        });
    }

    @ParameterizedTest
    @ValueSource(ints = {80, 100, 130})
    @DisabledIfSystemProperty(named = "java.awt.headless", matches = "true")
    void directoryLinkFitsAtTheSmallestSizeAndKeepsItsColorOnThemeChange(int zoom) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Object previous = UIManager.get("FeatherWand.zoom");
            SkillsDialog dialog = null;
            try {
                UIManager.put("FeatherWand.zoom", zoom);
                dialog = new SkillsDialog(null, SkillLibrary.load(tempDir));
                SwingUtilities.updateComponentTreeUI(dialog);
                dialog.setSize(dialog.getMinimumSize());
                dialog.validate();
                JButton link = button(dialog.getContentPane(), DIRECTORY_LINK);
                JButton openFolder = button(dialog.getContentPane(), "Open folder");

                assertEquals(ThemeColors.accentText(), link.getForeground());
                assertEquals(link.getPreferredSize(), link.getSize());
                assertTrue(link.getParent().contains(
                        link.getX() + link.getWidth() - 1, link.getY() + link.getHeight() - 1));
                int linkBottom = SwingUtilities.convertPoint(link, 0, link.getHeight(), dialog).y;
                assertTrue(linkBottom <= SwingUtilities.convertPoint(openFolder, 0, 0, dialog).y);
            } finally {
                UIManager.put("FeatherWand.zoom", previous);
                if (dialog != null) {
                    dialog.dispose();
                }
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
