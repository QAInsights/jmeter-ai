package org.qainsights.jmeter.ai.gui;

import java.awt.Cursor;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

class HeaderShortcutTest {

    @TempDir
    Path tempDir;

    private Path properties() throws Exception {
        Path props = tempDir.resolve("user.properties");
        if (!Files.exists(props)) {
            Files.writeString(props, "");
        }
        if (JMeterUtils.getJMeterProperties() == null) {
            JMeterUtils.loadJMeterProperties(props.toString());
        }
        return props;
    }

    private String previousOrder;
    private String previousHidden;

    @BeforeEach
    void rememberHeaderLayout() throws Exception {
        properties();
        previousOrder = JMeterUtils.getJMeterProperties().getProperty(HeaderShortcut.ORDER_KEY);
        previousHidden = JMeterUtils.getJMeterProperties().getProperty(HeaderShortcut.HIDDEN_KEY);
    }

    @AfterEach
    void restoreHeaderLayout() {
        restore(HeaderShortcut.ORDER_KEY, previousOrder);
        restore(HeaderShortcut.HIDDEN_KEY, previousHidden);
    }

    private static void restore(String key, String value) {
        if (value == null) {
            JMeterUtils.getJMeterProperties().remove(key);
        } else {
            JMeterUtils.getJMeterProperties().setProperty(key, value);
        }
    }

    /** A header on which the person has turned everything on. */
    private static HeaderShortcut.State allVisible() {
        return HeaderShortcut.parse("", "none");
    }

    @Test
    void newInstallShowsThreeToolsAndKeepsTheRestInOrder() {
        HeaderShortcut.State state = HeaderShortcut.parse("", "");
        assertEquals(HeaderShortcut.State.defaults(), state);
        assertEquals(List.of(HeaderShortcut.values()), state.order());
        assertEquals(List.of(HeaderShortcut.WORKLOAD, HeaderShortcut.THEME, HeaderShortcut.SETTINGS),
                state.visible());
    }

    @Test
    void showingEverythingSurvivesARestart() throws Exception {
        Path props = properties();
        assertTrue(HeaderShortcut.save(null, props, allVisible()));
        assertEquals(List.of(HeaderShortcut.values()), HeaderShortcut.load().visible());

        var written = new java.util.Properties();
        try (var input = Files.newInputStream(props)) {
            written.load(input);
        }
        assertEquals(List.of(HeaderShortcut.values()), HeaderShortcut.parse(
                written.getProperty(HeaderShortcut.ORDER_KEY, ""),
                written.getProperty(HeaderShortcut.HIDDEN_KEY, "")).visible());
    }

    @Test
    void parseKeepsKnownOrderAndAppendsNewTools() {
        HeaderShortcut.State state = HeaderShortcut.parse(
                "settings,cli,unknown,cli", "mcp,settings,unknown");

        assertEquals(List.of(
                HeaderShortcut.SETTINGS,
                HeaderShortcut.CLI,
                HeaderShortcut.MCP,
                HeaderShortcut.CHAOS,
                HeaderShortcut.WORKLOAD,
                HeaderShortcut.ENHANCED_UI,
                HeaderShortcut.THEME,
                HeaderShortcut.APPEARANCE), state.order());
        assertEquals(Set.of(HeaderShortcut.SETTINGS, HeaderShortcut.MCP), state.hidden());
        assertEquals("settings,mcp", state.hiddenValue());
    }

    @Test
    void moveAndHidePreserveTheOrderOfOtherTools() {
        HeaderShortcut.State state = allVisible()
                .move(0, 2)
                .withVisibility(HeaderShortcut.CHAOS, false);

        assertEquals(List.of(
                HeaderShortcut.MCP,
                HeaderShortcut.CHAOS,
                HeaderShortcut.CLI,
                HeaderShortcut.WORKLOAD,
                HeaderShortcut.ENHANCED_UI,
                HeaderShortcut.THEME,
                HeaderShortcut.APPEARANCE,
                HeaderShortcut.SETTINGS), state.order());
        assertFalse(state.isVisible(HeaderShortcut.CHAOS));
        assertEquals(List.of(
                HeaderShortcut.MCP,
                HeaderShortcut.CLI,
                HeaderShortcut.WORKLOAD,
                HeaderShortcut.ENHANCED_UI,
                HeaderShortcut.THEME,
                HeaderShortcut.APPEARANCE,
                HeaderShortcut.SETTINGS), state.visible());
    }

    @Test
    void savedLayoutRoundTripsThroughUserProperties() throws Exception {
        Path props = properties();
        HeaderShortcut.State saved = allVisible()
                .move(6, 0)
                .withVisibility(HeaderShortcut.ENHANCED_UI, false)
                .withVisibility(HeaderShortcut.THEME, false);

        assertTrue(HeaderShortcut.save(null, props, saved));

        String text = Files.readString(props);
        assertTrue(text.contains(HeaderShortcut.ORDER_KEY + "="));
        assertTrue(text.contains(HeaderShortcut.HIDDEN_KEY + "=enhanced,theme"));
        assertEquals(saved, HeaderShortcut.load());
        assertEquals(saved.order(), HeaderShortcut.load().order());
        assertFalse(HeaderShortcut.load().isVisible(HeaderShortcut.ENHANCED_UI));
        assertFalse(HeaderShortcut.load().isVisible(HeaderShortcut.THEME));
    }

    @Test
    void settingsEditorPersistsReorderingAndVisibility() throws Exception {
        Path props = properties();
        assertTrue(HeaderShortcut.save(null, props, allVisible()));
        SettingsDialog.Setting setting = HeaderShortcutSettings.setting(null, props);
        HeaderShortcutSettings.Editor editor = (HeaderShortcutSettings.Editor) setting.footer();
        assertEquals(allVisible(), editor.state());

        editor.move(HeaderShortcut.CLI, 2);
        assertEquals(List.of(
                HeaderShortcut.MCP,
                HeaderShortcut.CHAOS,
                HeaderShortcut.CLI,
                HeaderShortcut.WORKLOAD,
                HeaderShortcut.ENHANCED_UI,
                HeaderShortcut.THEME,
                HeaderShortcut.APPEARANCE,
                HeaderShortcut.SETTINGS), editor.state().order());

        editor.setVisible(HeaderShortcut.MCP, false);
        assertFalse(editor.state().isVisible(HeaderShortcut.MCP));
        assertFalse(HeaderShortcut.load().isVisible(HeaderShortcut.MCP));
        assertTrue(Files.readString(props).contains(HeaderShortcut.HIDDEN_KEY + "=mcp"));
    }

    @Test
    void menuBarAndSettingsUseTheSameSizedIcons() throws Exception {
        Path props = properties();
        assertTrue(HeaderShortcut.save(null, props, allVisible()));
        HeaderShortcutMenu menu = new HeaderShortcutMenu(null, () -> { });
        SettingsDialog.Setting setting = HeaderShortcutSettings.setting(null, props);
        HeaderShortcutSettings.Editor editor = (HeaderShortcutSettings.Editor) setting.footer();

        for (HeaderShortcut shortcut : HeaderShortcut.values()) {
            javax.swing.Icon menuIcon = menu.iconFor(shortcut);
            javax.swing.Icon settingsIcon = editor.rowIcon(shortcut);
            assertTrue(menuIcon != null && settingsIcon != null, shortcut.title());
            assertEquals(menuIcon.getIconWidth(), settingsIcon.getIconWidth(), shortcut.title());
            assertEquals(menuIcon.getIconHeight(), settingsIcon.getIconHeight(), shortcut.title());
        }
    }

    @Test
    void menuBarShowsExactlyTheEnabledToolsAndNeverStretches() throws Exception {
        Path props = properties();
        assertTrue(HeaderShortcut.save(null, props,
                allVisible().withVisibility(HeaderShortcut.MCP, false)));
        SwingUtilities.invokeAndWait(() -> {
            HeaderShortcutMenu menu = new HeaderShortcutMenu(null, () -> { });
            assertEquals(HeaderShortcut.values().length - 1, menu.bar().visibleShortcutCount());
            assertEquals(null, menu.iconFor(HeaderShortcut.MCP));

            // As installed in JMeter: the glue, not the group, must take all the spare width,
            // or the title bar pushes the last icons off the edge.
            javax.swing.JMenuBar bar = new javax.swing.JMenuBar();
            bar.add(new javax.swing.JMenu("File"));
            java.awt.Component glue = bar.add(javax.swing.Box.createHorizontalGlue());
            bar.add(menu);
            bar.setSize(1_000, 30);
            bar.doLayout();

            assertEquals(menu.getPreferredSize().width, menu.getWidth());
            assertTrue(glue.getWidth() > 500, "glue width " + glue.getWidth());
            assertTrue(menu.getX() + menu.getWidth() <= bar.getWidth());
        });
    }

    @Test
    void headerBarMovesOverflowIntoMoreAndRestoresItWhenSpaceAllows() {
        Object previousZoom = UIManager.get("FeatherWand.zoom");
        try {
            UIManager.put("FeatherWand.zoom", 100);
            HeaderShortcutBar bar = new HeaderShortcutBar(ignored -> { }, allVisible());

            assertEquals(8, bar.visibleShortcutCount());
            assertEquals(0, bar.overflowCount());
            assertFalse(bar.moreButtonVisible());
            assertTrue(bar.minimumWidth() < bar.getPreferredSize().width);

            bar.fitToWidth(150);
            assertEquals(3, bar.visibleShortcutCount());
            assertEquals(5, bar.overflowCount());
            assertTrue(bar.moreButtonVisible());

            bar.fitToWidth(0);
            assertEquals(0, bar.visibleShortcutCount());
            assertEquals(8, bar.overflowCount());
            assertTrue(bar.moreButtonVisible());

            bar.fitToWidth(1_000);
            assertEquals(8, bar.visibleShortcutCount());
            assertEquals(0, bar.overflowCount());
            assertFalse(bar.moreButtonVisible());
        } finally {
            UIManager.put("FeatherWand.zoom", previousZoom);
        }
    }

    @Test
    void narrowMenuBarCompressesShortcutsInsteadOfPushingThemOffscreen() throws Exception {
        Path props = properties();
        assertTrue(HeaderShortcut.save(null, props, allVisible()));
        SwingUtilities.invokeAndWait(() -> {
            HeaderShortcutMenu menu = new HeaderShortcutMenu(null, () -> { });
            javax.swing.JMenuBar bar = new javax.swing.JMenuBar();
            bar.add(new javax.swing.JMenu("File"));
            bar.add(javax.swing.Box.createHorizontalGlue());
            bar.add(menu);
            bar.setSize(150, 30);
            bar.doLayout();

            assertTrue(menu.getWidth() <= bar.getWidth(), "shortcut group width " + menu.getWidth());
            assertTrue(menu.getX() + menu.getWidth() <= bar.getWidth(),
                    "shortcut group ends at " + (menu.getX() + menu.getWidth()));
            assertTrue(menu.bar().visibleShortcutCount() < HeaderShortcut.values().length);
            assertTrue(menu.bar().moreButtonVisible());
            assertEquals(HeaderShortcut.values().length - menu.bar().visibleShortcutCount(),
                    menu.bar().overflowCount());

            bar.setSize(1_000, 30);
            bar.doLayout();
            assertEquals(HeaderShortcut.values().length, menu.bar().visibleShortcutCount());
            assertEquals(0, menu.bar().overflowCount());
            assertFalse(menu.bar().moreButtonVisible());
        });
    }

    @Test
    void cliShortcutTogglesTheTerminal() {
        try (MockedStatic<org.qainsights.jmeter.ai.claudecode.ClaudeCodeMenuItem> cli =
                     mockStatic(org.qainsights.jmeter.ai.claudecode.ClaudeCodeMenuItem.class)) {
            HeaderShortcutMenu menu = new HeaderShortcutMenu(null, () -> { });
            menu.activate(HeaderShortcut.CLI);
            cli.verify(org.qainsights.jmeter.ai.claudecode.ClaudeCodeMenuItem::toggleTerminal);
        }
    }

    @Test
    void draggingARowByItsTitleShowsWhereItWillLandAndSavesOnDrop() throws Exception {
        Path props = properties();
        assertTrue(HeaderShortcut.save(null, props, allVisible()));
        SwingUtilities.invokeAndWait(() -> {
            HeaderShortcutSettings.Editor editor = laidOutEditor(props);
            javax.swing.JComponent row = editor.row(0);
            javax.swing.JLabel title = titleLabel(row, "AI CLI Terminal");

            mouse(title, MouseEvent.MOUSE_PRESSED, 0);
            assertFalse(editor.dragList().isDragging(), "a click alone must not start a drag");
            mouse(title, MouseEvent.MOUSE_DRAGGED, row.getHeight() * 2);

            assertTrue(editor.dragList().isDragging());
            assertEquals(2, editor.dragList().getComponentZOrder(row), "the slot follows the pointer");
            assertEquals(allVisible(), editor.state(), "nothing saved before the drop");

            mouse(title, MouseEvent.MOUSE_RELEASED, row.getHeight() * 2);
            assertFalse(editor.dragList().isDragging());
            assertEquals(List.of(HeaderShortcut.MCP, HeaderShortcut.CHAOS, HeaderShortcut.CLI),
                    editor.state().order().subList(0, 3));
        });
        assertEquals(HeaderShortcut.CLI, HeaderShortcut.load().order().get(2));
    }

    @Test
    void cancellingADragPutsTheRowBack() throws Exception {
        Path props = properties();
        assertTrue(HeaderShortcut.save(null, props, allVisible()));
        SwingUtilities.invokeAndWait(() -> {
            HeaderShortcutSettings.Editor editor = laidOutEditor(props);
            javax.swing.JComponent row = editor.row(0);
            javax.swing.JLabel title = titleLabel(row, "AI CLI Terminal");

            mouse(title, MouseEvent.MOUSE_PRESSED, 0);
            mouse(title, MouseEvent.MOUSE_DRAGGED, row.getHeight() * 3);
            editor.dragList().cancel();
            mouse(title, MouseEvent.MOUSE_RELEASED, row.getHeight() * 3);

            assertEquals(0, editor.dragList().getComponentZOrder(row));
            assertEquals(allVisible(), editor.state());
        });
    }

    @Test
    void onlyTheDraggablePartsOfARowShowTheMoveCursor() throws Exception {
        Path props = properties();
        SwingUtilities.invokeAndWait(() -> {
            javax.swing.JComponent row = laidOutEditor(props).row(0);
            javax.swing.JCheckBox checkbox = find(row, javax.swing.JCheckBox.class);

            assertEquals(Cursor.MOVE_CURSOR, titleLabel(row, "AI CLI Terminal").getCursor().getType());
            assertEquals(Cursor.HAND_CURSOR, checkbox.getCursor().getType());
            assertEquals(Cursor.DEFAULT_CURSOR, checkbox.getParent().getCursor().getType());
        });
    }

    @Test
    void aShortDragDownKeepsTheRowInItsSlot() throws Exception {
        Path props = properties();
        assertTrue(HeaderShortcut.save(null, props, allVisible()));
        SwingUtilities.invokeAndWait(() -> {
            HeaderShortcutSettings.Editor editor = laidOutEditor(props);
            javax.swing.JComponent row = editor.row(0);
            javax.swing.JLabel title = titleLabel(row, "AI CLI Terminal");
            int next = editor.row(1).getHeight();

            mouse(title, MouseEvent.MOUSE_PRESSED, 0);
            mouse(title, MouseEvent.MOUSE_DRAGGED, next / 4);
            assertEquals(0, editor.dragList().getComponentZOrder(row), "a quarter row is not a move");
            mouse(title, MouseEvent.MOUSE_DRAGGED, next / 2 + 2);
            assertEquals(1, editor.dragList().getComponentZOrder(row), "past half a row moves one slot");
            editor.dragList().cancel();
        });
    }

    @Test
    void buttonsFollowTheUiZoom() throws Exception {
        Path props = properties();
        assertTrue(HeaderShortcut.save(null, props, allVisible()));
        SwingUtilities.invokeAndWait(() -> {
            Object previous = UIManager.get("FeatherWand.zoom");
            try {
                UIManager.put("FeatherWand.zoom", 100);
                HeaderShortcutMenu menu = new HeaderShortcutMenu(null, () -> { });
                UIManager.put("FeatherWand.zoom", 130);
                menu.refreshTheme();
                int side = Math.round(UiTokens.HEADER_CONTROL_HEIGHT * 1.3f);
                int glyph = Math.round(HeaderShortcut.ICON_SIZE * 1.3f);
                for (java.awt.Component button : menu.bar().getComponents()) {
                    assertEquals(new java.awt.Dimension(side, side), button.getPreferredSize());
                    assertEquals(new java.awt.Dimension(side, side), button.getMaximumSize());
                    if (button instanceof javax.swing.AbstractButton abstractButton) {
                        assertEquals(glyph, abstractButton.getIcon().getIconWidth());
                        assertEquals(glyph, abstractButton.getIcon().getIconHeight());
                    }
                }
            } finally {
                UIManager.put("FeatherWand.zoom", previous);
            }
        });
    }

    @Test
    void iconsAreRedrawnWhenTheLookAndFeelChanges() throws Exception {
        Path props = properties();
        assertTrue(HeaderShortcut.save(null, props, allVisible()));
        SwingUtilities.invokeAndWait(() -> {
            HeaderShortcutMenu menu = new HeaderShortcutMenu(null, () -> { });
            javax.swing.Icon before = menu.iconFor(HeaderShortcut.CLI);
            SwingUtilities.updateComponentTreeUI(menu);
            assertNotSame(before, menu.iconFor(HeaderShortcut.CLI));
        });
    }

    @Test
    void previewUsesItsWholeWidthForMenusWhenNothingIsEnabled() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            HeaderShortcutPreview preview = new HeaderShortcutPreview();
            HeaderShortcut.State none = allVisible();
            for (HeaderShortcut shortcut : HeaderShortcut.values()) {
                none = none.withVisibility(shortcut, false);
            }
            preview.refresh(none);
            preview.setSize(360, preview.getPreferredSize().height);
            var image = new java.awt.image.BufferedImage(
                    preview.getWidth(), preview.getHeight(), java.awt.image.BufferedImage.TYPE_INT_RGB);
            var graphics = image.createGraphics();
            preview.paint(graphics);
            graphics.dispose();

            int background = image.getRGB(preview.getWidth() - 10, preview.getHeight() / 2);
            boolean textPastTheMiddle = false;
            for (int x = preview.getWidth() / 2 + 10; x < preview.getWidth() - 10; x++) {
                for (int y = 6; y < preview.getHeight() - 6; y++) {
                    textPastTheMiddle |= image.getRGB(x, y) != background;
                }
            }
            assertTrue(textPastTheMiddle, "menu labels stop at the middle");
        });
    }

    private static <T> T find(java.awt.Container parent, Class<T> type) {
        for (java.awt.Component child : parent.getComponents()) {
            if (type.isInstance(child)) {
                return type.cast(child);
            }
            if (child instanceof java.awt.Container container) {
                T found = find(container, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static HeaderShortcutSettings.Editor laidOutEditor(Path props) {
        HeaderShortcutSettings.Editor editor =
                (HeaderShortcutSettings.Editor) HeaderShortcutSettings.setting(null, props).footer();
        editor.setSize(500, 900);
        layout(editor);
        return editor;
    }

    private static void layout(java.awt.Component component) {
        if (component instanceof java.awt.Container container) {
            container.doLayout();
            for (java.awt.Component child : container.getComponents()) {
                layout(child);
            }
        }
    }

    private static javax.swing.JLabel titleLabel(java.awt.Container parent, String text) {
        for (java.awt.Component child : parent.getComponents()) {
            if (child instanceof javax.swing.JLabel label && text.equals(label.getText())) {
                return label;
            }
            if (child instanceof java.awt.Container container) {
                javax.swing.JLabel found = titleLabel(container, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void mouse(java.awt.Component target, int id, int dy) {
        int modifiers = id == MouseEvent.MOUSE_RELEASED ? 0 : java.awt.event.InputEvent.BUTTON1_DOWN_MASK;
        target.dispatchEvent(new MouseEvent(target, id, System.currentTimeMillis(), modifiers,
                2, 2 + dy, 1, false, MouseEvent.BUTTON1));
    }
}
