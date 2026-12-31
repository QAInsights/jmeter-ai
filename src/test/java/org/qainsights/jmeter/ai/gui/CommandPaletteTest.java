package org.qainsights.jmeter.ai.gui;

import java.awt.BorderLayout;
import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class CommandPaletteTest {

    private static CommandPalette.Command command(String title) {
        return new CommandPalette.Command(title, "", SettingsIcon.MODEL, () -> { });
    }

    private static List<String> titles(List<CommandPalette.Command> commands) {
        return commands.stream().map(CommandPalette.Command::title).toList();
    }

    @Test
    void filterRanksPrefixThenWordThenSubstringThenLettersInOrder() {
        List<CommandPalette.Command> all = List.of(
                command("Toggle sessions sidebar"), command("Unexpected"), command("Export chat as HTML"),
                command("New conversation"), command("Help & docs"));

        assertEquals(List.of("Export chat as HTML", "Unexpected"), titles(CommandPalette.filter(all, "ex")));
        assertEquals(List.of("Toggle sessions sidebar"), titles(CommandPalette.filter(all, "  SIDE ")));
        assertEquals(List.of("New conversation"), titles(CommandPalette.filter(all, "nwc")));
        assertEquals(titles(all), titles(CommandPalette.filter(all, " ")));
        assertEquals(List.of("Default agent mode: Auto-accept edits", "Default agent mode: Review"),
                titles(CommandPalette.filter(List.of(command("Default agent mode: Review"),
                        command("Default agent mode: Auto-accept edits")), "au")));
        assertTrue(CommandPalette.filter(all, "zzz").isEmpty());
    }

    @Test
    void fromMenuFlattensSubmenusShowsToggleStateAndSkipsDisabledItems() {
        JPopupMenu menu = new JPopupMenu();
        List<String> ran = new ArrayList<>();
        JMenuItem connect = new JMenuItem("Connect a provider\u2026");
        connect.setIcon(SettingsIcon.PROVIDER);
        connect.addActionListener(e -> ran.add("connect"));
        menu.add(connect);
        menu.addSeparator();
        JMenu preferences = new JMenu("Preferences");
        preferences.setIcon(SettingsIcon.SETTINGS);
        JCheckBoxMenuItem toggle = new JCheckBoxMenuItem("Show reasoning", true);
        preferences.add(toggle);
        menu.add(preferences);
        JMenuItem disabled = new JMenuItem("Unavailable");
        disabled.setEnabled(false);
        menu.add(disabled);

        List<CommandPalette.Command> commands = CommandPalette.fromMenu(menu);

        assertEquals(List.of("Connect a provider", "Preferences: Show reasoning (on)"), titles(commands));
        assertSame(SettingsIcon.PROVIDER, commands.get(0).icon());
        assertSame(SettingsIcon.SETTINGS, commands.get(1).icon());
        commands.get(0).action().run();
        commands.get(1).action().run();
        assertEquals(List.of("connect"), ran);
        assertFalse(toggle.isSelected());
    }

    @Test
    void highlightsTheRankedMatchAndKeepsAccessibleNamesPlain() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            String title = "Switch model & <mode>";
            CommandPalette palette = new CommandPalette(null, List.of(command(title)));
            try {
                var scroll = (javax.swing.JScrollPane) ((BorderLayout) palette.getContentPane().getLayout())
                        .getLayoutComponent(BorderLayout.CENTER);
                var list = (javax.swing.JList<?>) scroll.getViewport().getView();
                palette.searchField().setText("sm");
                assertEquals(title, list.getAccessibleContext().getAccessibleChild(0)
                        .getAccessibleContext().getAccessibleName());
                assertEquals("<html><b><u>S</u></b>witch&nbsp;<b><u>m</u></b>odel&nbsp;&amp;&nbsp;&lt;mode&gt;</html>",
                        renderedTitle(list));
                palette.searchField().setText("MODE");
                assertTrue(renderedTitle(list).contains("<b><u>mode</u></b>l"));
                list.setSize(100, 36);
                assertEquals(title, renderedTitle(list), "Narrow rows should use Swing's single-line ellipsis");
                palette.searchField().setText("");
                assertEquals(title, renderedTitle(list));
            } finally {
                palette.dispose();
            }
        });
    }

    private static <T> String renderedTitle(javax.swing.JList<T> list) {
        var row = (javax.swing.JPanel) list.getCellRenderer().getListCellRendererComponent(
                list, list.getModel().getElementAt(0), 0, true, false);
        var label = (javax.swing.JLabel) row.getComponent(0);
        assertSame(SettingsIcon.MODEL, label.getIcon());
        return label.getText();
    }

    @Test
    void typingNarrowsTheListAndAnUnmatchedQueryShowsNoRows() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            CommandPalette palette = new CommandPalette(frame, List.of(
                    command("New conversation"), command("Switch model"), command("About Feather Wand")));
            try {
                assertEquals(3, palette.visibleCommands().size());
                javax.swing.JList<?> list = (javax.swing.JList<?>) ((javax.swing.JScrollPane)
                        ((java.awt.BorderLayout) palette.getContentPane().getLayout())
                                .getLayoutComponent(java.awt.BorderLayout.CENTER)).getViewport().getView();
                assertEquals("New conversation", list.getAccessibleContext().getAccessibleChild(0)
                        .getAccessibleContext().getAccessibleName());
                palette.searchField().setText("model");
                assertEquals(List.of("Switch model"), titles(palette.visibleCommands()));
                palette.searchField().setText("nothing like this");
                assertTrue(palette.visibleCommands().isEmpty());
            } finally {
                palette.dispose();
                frame.dispose();
            }
        });
    }

    @Test
    void longCommandRowsTrackTheViewportWidthAndKeepTheirShortcutVisible() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            CommandPalette palette = new CommandPalette(null, List.of(
                    new CommandPalette.Command("A".repeat(80), "Ctrl+Shift+N", SettingsIcon.NEW_CHAT, null)));
            try {
                palette.setSize(300, palette.getPreferredSize().height);
                palette.setVisible(true);
                palette.validate();
                javax.swing.JScrollPane scrollPane = (javax.swing.JScrollPane)
                        ((BorderLayout) palette.getContentPane().getLayout())
                                .getLayoutComponent(BorderLayout.CENTER);
                javax.swing.JList<Object> list = (javax.swing.JList<Object>) scrollPane.getViewport().getView();
                assertTrue(scrollPane.getViewport().getWidth() > 0);
                java.awt.Component renderedRow = list.getCellRenderer().getListCellRendererComponent(
                        list, list.getModel().getElementAt(0), 0, false, false);
                assertTrue(renderedRow.getPreferredSize().width > scrollPane.getViewport().getWidth(),
                        "the long title must exceed the viewport width so tracking is exercised");
                assertEquals(scrollPane.getViewport().getWidth(), list.getWidth(),
                        "the list must track its viewport width so the shortcut pill stays visible");
            } finally {
                palette.dispose();
            }
        });
    }
}
