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
    void superKeyWidthsGrowWithZoomStayDistinctAndFitTheJMeterWindow() {
        CommandCenterConfig.SuperKeyWidth compact = CommandCenterConfig.SuperKeyWidth.COMPACT;
        CommandCenterConfig.SuperKeyWidth standard = CommandCenterConfig.SuperKeyWidth.DEFAULT;
        CommandCenterConfig.SuperKeyWidth wide = CommandCenterConfig.SuperKeyWidth.WIDE;

        // Base widths at 100%.
        assertEquals(440, CommandPalette.paletteWidth(compact, 1.0f, 0, 0));
        assertEquals(600, CommandPalette.paletteWidth(standard, 1.0f, 0, 0));
        assertEquals(720, CommandPalette.paletteWidth(wide, 1.0f, 0, 0));
        // Each grows with zoom up to 150% of its base, so the three never collapse into one size.
        assertEquals(550, CommandPalette.paletteWidth(compact, 1.25f, 0, 0));
        assertEquals(750, CommandPalette.paletteWidth(standard, 1.25f, 0, 0));
        assertEquals(900, CommandPalette.paletteWidth(wide, 1.25f, 0, 0));
        assertEquals(660, CommandPalette.paletteWidth(compact, 2.0f, 0, 0));
        assertEquals(900, CommandPalette.paletteWidth(standard, 2.0f, 0, 0));
        assertEquals(1080, CommandPalette.paletteWidth(wide, 2.0f, 0, 0));
        for (float zoom : new float[] {1.0f, 1.15f, 1.25f, 1.3f, 1.5f, 2.0f}) {
            int c = CommandPalette.paletteWidth(compact, zoom, 0, 0);
            int d = CommandPalette.paletteWidth(standard, zoom, 0, 0);
            int w = CommandPalette.paletteWidth(wide, zoom, 0, 0);
            assertTrue(c < d && d < w, "sizes overlap at zoom " + zoom);
        }
        // A drop shadow adds its padding on top of the same content width.
        assertEquals(624, CommandPalette.paletteWidth(standard, 1.0f, 24, 0));
        assertEquals(924, CommandPalette.paletteWidth(standard, 2.0f, 24, 0));
        // A narrower JMeter window keeps 16 px free on each side, down to a 300 px palette.
        assertEquals(600, CommandPalette.paletteWidth(standard, 1.0f, 0, 1000));
        assertEquals(688, CommandPalette.paletteWidth(wide, 1.0f, 0, 720));
        assertEquals(468, CommandPalette.paletteWidth(standard, 1.0f, 0, 500));
        assertEquals(300, CommandPalette.paletteWidth(wide, 1.0f, 0, 200));
        // The plain palette (Super Key turned off) keeps its width.
        assertEquals(440, CommandPalette.paletteWidth(null, 1.0f, 0, 0));
        assertEquals(660, CommandPalette.paletteWidth(null, 1.5f, 0, 0));
    }

    @Test
    void superKeyCentersOnTheWindowAndThePlainPaletteFollowsItsPanel() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            frame.setUndecorated(true);
            javax.swing.JPanel side = new javax.swing.JPanel();
            side.setPreferredSize(new java.awt.Dimension(300, 700));
            frame.getContentPane().add(new javax.swing.JPanel(), BorderLayout.CENTER);
            frame.getContentPane().add(side, BorderLayout.EAST);
            frame.setBounds(0, 0, 1400, 800);
            frame.setVisible(true);
            frame.validate();
            float zoom = org.qainsights.jmeter.ai.gui.theme.UiTokens.zoom();
            java.awt.Point frameAt = frame.getLocationOnScreen();
            java.awt.Point sideAt = side.getLocationOnScreen();
            CommandPalette superKey = null;
            CommandPalette plain = null;
            try {
                // Super Key opened from a narrow side panel keeps its full width and sits in the
                // middle of the JMeter window.
                superKey = CommandPalette.openUnified(side, List.of(command("HTTP Request")), true,
                        CommandCenterConfig.DialogStyle.SHARP, CommandCenterConfig.OpenMode.EXPANDED, false, null);
                int width = CommandPalette.paletteWidth(CommandCenterConfig.superKeyWidth(), zoom, 0, 0);
                assertEquals(width, superKey.getWidth());
                assertEquals(frameAt.x + (frame.getWidth() - width) / 2, superKey.getX());
                assertEquals(frameAt.y + Math.max(org.qainsights.jmeter.ai.gui.theme.UiTokens.SPACE_6,
                        (frame.getHeight() - superKey.getHeight()) / 2), superKey.getY());
                superKey.dispose();
                superKey = null;

                // The plain palette (Super Key off) keeps its panel-based width and position.
                plain = CommandPalette.open(side, List.of(command("HTTP Request")));
                int plainWidth = CommandPalette.paletteWidth(null, zoom, 0, side.getWidth());
                assertEquals(plainWidth, plain.getWidth());
                assertEquals(sideAt.x + (side.getWidth() - plainWidth) / 2, plain.getX());
                assertEquals(sideAt.y + org.qainsights.jmeter.ai.gui.theme.UiTokens.SPACE_8 * 2, plain.getY());
            } finally {
                if (superKey != null) {
                    superKey.dispose();
                }
                if (plain != null) {
                    plain.dispose();
                }
                frame.dispose();
            }
        });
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
                CommandPalette.HighlightedLabel label = renderedLabel(list);
                assertEquals(title, label.getText());
                assertTrue(label.highlightPositions().get(0) && label.highlightPositions().get(7),
                        "Expected 'S' and 'm' to be highlighted");
                assertEquals(2, label.highlightPositions().cardinality());

                palette.searchField().setText("MODE");
                label = renderedLabel(list);
                assertEquals(title, label.getText());
                assertTrue(label.highlightPositions().get(7) && label.highlightPositions().get(10),
                        "Expected 'mode' in 'model' to be highlighted");
                assertEquals(4, label.highlightPositions().cardinality());

                list.setSize(100, 36);
                label = renderedLabel(list);
                assertEquals(title, label.getText());
                assertTrue(label.highlightPositions().isEmpty(),
                        "Narrow rows should fall back to Swing's single-line ellipsis");

                palette.searchField().setText("");
                label = renderedLabel(list);
                assertEquals(title, label.getText());
                assertTrue(label.highlightPositions().isEmpty());
            } finally {
                palette.dispose();
            }
        });
    }

    @Test
    void highlightedTitleSizesToThePaintedLineAndNeverHighlightsSpaces() {
        var label = new CommandPalette.HighlightedLabel();
        label.setFont(new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, 14));
        label.setText("GraphQL HTTP Request");
        java.util.BitSet match = new java.util.BitSet();
        match.set(8, 14); // "HTTP R", the prefix match for "http r"
        label.setHighlightPositions(match);

        java.util.BitSet expected = new java.util.BitSet();
        expected.set(8, 12);
        expected.set(13);
        assertEquals(expected, label.highlightPositions(), "the space between HTTP and R is not a match");

        var layout = label.titleLayout();
        assertEquals((int) Math.ceil(layout.advance()), label.getPreferredSize().width,
                "preferred width must be the width that is painted");
        double space = layout.layout().getLogicalHighlightShape(7, 8).getBounds2D().getWidth();
        assertTrue(space > 1.0, "the space after GraphQL keeps its width, was " + space);
    }

    @Test
    void fuzzyMatchesHighlightWordStartsAndSkipSpaces() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            CommandPalette palette = new CommandPalette(null, List.of(
                    command("HTTP Request"), command("HTTP Authorization Manager"), command("Start recorder")));
            try {
                var scroll = (javax.swing.JScrollPane) ((BorderLayout) palette.getContentPane().getLayout())
                        .getLayoutComponent(BorderLayout.CENTER);
                var list = (javax.swing.JList<?>) scroll.getViewport().getView();
                list.setSize(600, 36);

                palette.searchField().setText("http r");
                assertEquals(positions(0, 1, 2, 3, 5), renderedLabel(list, 0).highlightPositions(),
                        "HTTP and the R of Request, not the space between them");
                assertEquals(positions(0, 1, 2, 3, 10), renderedLabel(list, 1).highlightPositions(),
                        "HTTP and the r of Authorization, with no highlighted space");

                palette.searchField().setText("sr");
                assertEquals(positions(0, 6), renderedLabel(list, 0).highlightPositions(),
                        "prefer the R that starts 'recorder' over the one inside 'Start'");
            } finally {
                palette.dispose();
            }
        });
    }

    private static java.util.BitSet positions(int... indexes) {
        java.util.BitSet bits = new java.util.BitSet();
        for (int index : indexes) {
            bits.set(index);
        }
        return bits;
    }

    private static <T> CommandPalette.HighlightedLabel renderedLabel(javax.swing.JList<T> list) {
        return renderedLabel(list, 0);
    }

    private static <T> CommandPalette.HighlightedLabel renderedLabel(javax.swing.JList<T> list, int index) {
        var row = (javax.swing.JPanel) list.getCellRenderer().getListCellRendererComponent(
                list, list.getModel().getElementAt(index), index, true, false);
        var label = (CommandPalette.HighlightedLabel) row.getComponent(0);
        assertSame(SettingsIcon.MODEL, label.getIcon());
        return label;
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
