package org.qainsights.jmeter.ai.gui;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.qainsights.jmeter.ai.gui.ds.DsPopup;
import org.qainsights.jmeter.ai.gui.ds.DsToast;
import org.qainsights.jmeter.ai.service.session.ConversationSession;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.Mockito.mockStatic;

/**
 * Unit tests for {@link SessionMenuButton}: popup contents. The file-save
 * dialog flow is manual-smoke territory; export rendering itself is covered
 * by {@code ConversationExporterTest}.
 */
class SessionMenuButtonTest {

    @Test
    void menuOpensRightAlignedUnderTheButtonAndStaysInsideTheWindow() {
        assertEquals(-172, SessionMenuButton.menuX(28, 200, 500), "right edges line up");
        assertEquals(-90, SessionMenuButton.menuX(28, 200, 90), "never past the window's left edge");
        assertEquals(0, SessionMenuButton.menuX(28, 200, 0));
        assertEquals(0, SessionMenuButton.menuX(300, 200, 500), "a menu narrower than the button opens at its left");
    }

    @Test
    void popupOffersBothExportFormats() {
        ConversationSession session = ConversationSession.fromHistory(
                "s1", 0L, "", List.of("hello"), List.of(1L), List.of());
        SessionMenuButton button = new SessionMenuButton(null, () -> session, () -> { });

        assertEquals(List.of("Connect a provider\u2026", "Export chat as Markdown\u2026", "Export chat as HTML\u2026",
                        "Connectors\u2026", "Settings\u2026", "Help", "Keyboard shortcuts", "About Feather Wand",
                        "Share with team"),
                items(button).stream().map(JMenuItem::getText).toList());
        assertTrue(button.commands().stream().anyMatch(
                command -> command.title().startsWith("Preferences: Reduce motion")));
        assertEquals("", button.getText());
        assertNotNull(button.getIcon());
        assertEquals("More actions", button.getToolTipText());
        assertEquals("More actions", button.getAccessibleContext().getAccessibleName());
        assertEquals(org.qainsights.jmeter.ai.gui.theme.UiTokens.HEADER_CONTROL_HEIGHT,
                button.getPreferredSize().width);
        assertEquals(org.qainsights.jmeter.ai.gui.theme.UiTokens.HEADER_CONTROL_HEIGHT,
                button.getPreferredSize().height);
    }

    @Test
    void moreMenuItemsReceiveUniqueMnemonics() throws ReflectiveOperationException {
        SessionMenuButton button = new SessionMenuButton(null, () -> null, () -> { });
        var menuField = SessionMenuButton.class.getDeclaredField("menu");
        menuField.setAccessible(true);
        JPopupMenu menu = (JPopupMenu) menuField.get(button);

        DsPopup.styleMenu(menu);

        List<JMenuItem> items = Arrays.stream(menu.getComponents())
                .filter(JMenuItem.class::isInstance)
                .map(JMenuItem.class::cast)
                .toList();
        String mnemonics = String.join(", ", items.stream()
                .map(item -> item.getText() + "=" + (char) item.getMnemonic())
                .toList());
        System.out.println("More menu mnemonics: " + mnemonics);
        assertTrue(items.stream().allMatch(item -> item.getMnemonic() != 0));
        assertEquals(items.size(), items.stream().map(JMenuItem::getMnemonic).distinct().count());
    }

    @Test
    void aboutSiteLinkOpensQAInsights() {
        var visited = new java.util.ArrayList<String>();
        var link = SessionMenuButton.aboutSiteLink(visited::add);

        assertEquals("QAInsights.com", link.getText());
        link.doClick();
        assertEquals(List.of("https://qainsights.com"), visited);
    }

    @ParameterizedTest
    @CsvSource({"2025,2025", "2028,2025–2028"})
    void aboutCopyrightUsesTheCurrentYear(int currentYear, String expectedYears) {
        var content = SessionMenuButton.aboutContent("1.2.3", () -> currentYear, url -> { }, text -> { },
                new DsButton("Close"));

        assertTrue(labels(content).contains("·  © " + expectedYears + " NaveenKumar Namachivayam"));
    }

    @Test
    void aboutLinksOpenTheirDestinationsAndCopyIncludesProductAndVersion() {
        var visited = new ArrayList<String>();
        var clipboard = new ArrayList<String>();
        var content = SessionMenuButton.aboutContent("1.2.3", () -> 2025, visited::add, clipboard::add,
                new DsButton("Close"));

        for (String label : List.of("jmeter.ai", "QAInsights.com", "GitHub", "Donate", "MIT")) {
            findButton(content, label).doClick();
        }
        assertEquals(List.of("https://jmeter.ai", "https://qainsights.com",
                "https://github.com/QAInsights/jmeter-ai", "https://www.buymeacoffee.com/qainsights",
                "https://github.com/QAInsights/jmeter-ai/blob/main/LICENSE"), visited);
        assertTrue(labels(content).contains("Version 1.2.3"));
        findButton(content, "Copy version info").doClick();
        assertEquals(List.of("Feather Wand 1.2.3"), clipboard);
        assertTrue(labels(content).contains("Copied"));
    }

    @Test
    void aboutReportsWhenTheClipboardIsUnavailable() {
        var content = SessionMenuButton.aboutContent("1.2.3", () -> 2025, url -> { }, text -> {
            throw new IllegalStateException();
        }, new DsButton("Close"));

        findButton(content, "Copy version info").doClick();
        assertTrue(labels(content).contains("Copy failed"));
    }

    @Test
    void quickRepliesHasSeparateCustomizeAndPrompticonActionsInSettings() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AtomicInteger edits = new AtomicInteger();
            var row = SettingsDialog.quickReplies(edits::incrementAndGet);
            assertTrue(row.matches("prompticon"));
            DsButton customize = assertInstanceOf(DsButton.class, row.control());
            DsButton install = findButton(row.footer(), "Get Prompticon for browser chats");
            assertSame(SettingsIcon.EXTERNAL, install.getIcon());
            try (var links = mockStatic(MarkdownLinkSupport.class)) {
                customize.doClick(0);
                links.verifyNoInteractions();
                install.doClick(0);
                links.verify(() -> MarkdownLinkSupport.openUrl(
                        "https://chromewebstore.google.com/detail/prompticon/niofgdlmoogjllonnpdhmajdginmcnke"));
                assertEquals(1, edits.get());
            }
        });
    }

    @Test
    void customInstructionsRowOpensTheEditorFromSettings() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AtomicInteger edits = new AtomicInteger();
            var row = SettingsDialog.customInstructions(edits::incrementAndGet);
            assertTrue(row.matches("agents md"));
            DsButton edit = assertInstanceOf(DsButton.class, row.control());
            edit.doClick(0);
            assertEquals(1, edits.get());
        });
    }

    @Test
    void skillsRowOpensManagerFromSettings() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AtomicInteger opens = new AtomicInteger();
            var row = SettingsDialog.skills(opens::incrementAndGet);
            assertTrue(row.matches("skills"));
            assertTrue(row.matches("@skills"));
            DsButton manage = assertInstanceOf(DsButton.class, row.control());
            manage.doClick(0);
            assertEquals(1, opens.get());
        });
    }

    private static List<String> labels(Container content) {
        return descendants(content).filter(JLabel.class::isInstance).map(JLabel.class::cast)
                .map(JLabel::getText).toList();
    }

    private static DsButton findButton(Container content, String text) {
        return descendants(content).filter(DsButton.class::isInstance).map(DsButton.class::cast)
                .filter(button -> text.equals(button.getText())).findFirst().orElseThrow();
    }

    private static Stream<Component> descendants(Container parent) {
        return Arrays.stream(parent.getComponents()).flatMap(component -> component instanceof Container child
                ? Stream.concat(Stream.of(component), descendants(child)) : Stream.of(component));
    }

    @Test
    void firstMenuItemInvokesProviderSetupAction() {
        AtomicInteger invoked = new AtomicInteger();
        SessionMenuButton button = new SessionMenuButton(null, () -> null, invoked::incrementAndGet);

        button.activateMenuItem(0);

        assertEquals(1, invoked.get());
    }

    @Test
    void extraActionsAddHelpWhatsNewTestimonialAndSupport() {
        SessionMenuButton button = new SessionMenuButton(
                null, () -> null, () -> { },
                new SessionMenuButton.ExtraActions(() -> { }, () -> { }, () -> { }, () -> { }));

        assertEquals(List.of("Connect a provider\u2026", "Export chat as Markdown\u2026", "Export chat as HTML\u2026",
                        "Connectors\u2026", "Settings\u2026", "Help", "Documentation", "Keyboard shortcuts",
                        "What's new", "Share a testimonial", "Support Feather Wand", "About Feather Wand",
                        "Share with team"),
                items(button).stream().map(JMenuItem::getText).toList());
    }

    @Test
    void helpKeepsItsItemsInItsOwnMenuWithTheSameHighlight() throws ReflectiveOperationException {
        SessionMenuButton button = new SessionMenuButton(
                null, () -> null, () -> { },
                new SessionMenuButton.ExtraActions(() -> { }, () -> { }, () -> { }, () -> { }));
        var menuField = SessionMenuButton.class.getDeclaredField("menu");
        menuField.setAccessible(true);
        JPopupMenu menu = (JPopupMenu) menuField.get(button);

        assertEquals(List.of("Connect a provider\u2026", "Export chat as Markdown\u2026", "Export chat as HTML\u2026",
                "Connectors\u2026", "Settings\u2026", "Help"), labels(menu));
        JPopupMenu help = ((javax.swing.JMenu) menu.getComponent(menu.getComponentCount() - 1)).getPopupMenu();
        assertEquals(List.of("Documentation", "Keyboard shortcuts", "What's new", "Share a testimonial",
                "Support Feather Wand", "About Feather Wand", "Share with team"), labels(help));
        assertEquals(menu.getClientProperty(DsPopup.ACCENT_SELECTION), help.getClientProperty(DsPopup.ACCENT_SELECTION));
    }

    private static List<String> labels(JPopupMenu menu) {
        return java.util.Arrays.stream(menu.getComponents()).filter(JMenuItem.class::isInstance)
                .map(item -> ((JMenuItem) item).getText()).toList();
    }

    @Test
    void extraActionsInvokeOnlyTheirOwnCallbackOnce() {
        AtomicInteger whatsNew = new AtomicInteger();
        AtomicInteger testimonial = new AtomicInteger();
        AtomicInteger donate = new AtomicInteger();
        SessionMenuButton button = new SessionMenuButton(
                null, () -> null, () -> { },
                new SessionMenuButton.ExtraActions(
                        () -> { }, whatsNew::incrementAndGet,
                        testimonial::incrementAndGet, donate::incrementAndGet));

        activateByLabel(button, "What's new");
        assertEquals(1, whatsNew.get());
        assertEquals(0, testimonial.get());
        assertEquals(0, donate.get());

        activateByLabel(button, "Share a testimonial");
        assertEquals(1, whatsNew.get());
        assertEquals(1, testimonial.get());
        assertEquals(0, donate.get());

        activateByLabel(button, "Support Feather Wand");
        assertEquals(1, whatsNew.get());
        assertEquals(1, testimonial.get());
        assertEquals(1, donate.get());
    }

    @Test
    void guidedFirstRunExtraActionAddsAndInvokesMenuItem() {
        AtomicInteger replay = new AtomicInteger();
        SessionMenuButton button = new SessionMenuButton(
                null, () -> null, () -> { },
                new SessionMenuButton.ExtraActions(
                        () -> { }, () -> { }, () -> { }, () -> { },
                        replay::incrementAndGet));

        activateByLabel(button, "Guided first run");
        assertEquals(1, replay.get());
    }

    @Test
    void mcpServerExtraActionAddsPaletteCommandInvokesCallbackAndKeepsUniqueMnemonics()
            throws ReflectiveOperationException {
        AtomicInteger mcp = new AtomicInteger();
        SessionMenuButton button = new SessionMenuButton(
                null, () -> null, () -> { },
                new SessionMenuButton.ExtraActions(
                        () -> { }, () -> { }, () -> { }, () -> { },
                        () -> { }, mcp::incrementAndGet));

        assertTrue(button.commands().stream().anyMatch(cmd -> "MCP Server".equals(cmd.title())));
        button.commands().forEach(command -> assertNotNull(command.icon(), command.title()));
        activateByLabel(button, "MCP Server…");
        assertEquals(1, mcp.get());

        var menuField = SessionMenuButton.class.getDeclaredField("menu");
        menuField.setAccessible(true);
        JPopupMenu menu = (JPopupMenu) menuField.get(button);
        DsPopup.styleMenu(menu);
        List<JMenuItem> items = Arrays.stream(menu.getComponents())
                .filter(JMenuItem.class::isInstance)
                .map(JMenuItem.class::cast)
                .toList();
        items.forEach(item -> assertInstanceOf(SettingsIcon.class, item.getIcon(), item.getText()));
        if (mnemonicsEnabled()) {
            assertTrue(items.stream().allMatch(item -> item.getMnemonic() != 0));
            assertEquals(items.size(), items.stream().map(JMenuItem::getMnemonic).distinct().count());
        }
    }

    @Test
    void availableUpdateMenuItemIsAddedUpdatedClearedAndKeepsUniqueMnemonics()
            throws ReflectiveOperationException {
        AtomicInteger clicks = new AtomicInteger();
        SessionMenuButton button = new SessionMenuButton(
                null, () -> null, () -> { },
                new SessionMenuButton.ExtraActions(
                        () -> { }, () -> { }, () -> { }, () -> { },
                        () -> { }, () -> { }));
        int baseCount = button.menuItemCount();

        button.setAvailableUpdate("4.0.7", clicks::incrementAndGet);
        assertEquals(baseCount + 2, button.menuItemCount());
        assertEquals("Update available (v4.0.7)…", button.menuItemLabel(0));
        assertTrue(button.commands().stream().anyMatch(cmd -> "Update available (v4.0.7)".equals(cmd.title())));
        activateByLabel(button, "Update available (v4.0.7)…");
        assertEquals(1, clicks.get());

        var menuField = SessionMenuButton.class.getDeclaredField("menu");
        menuField.setAccessible(true);
        JPopupMenu menu = (JPopupMenu) menuField.get(button);
        List<JMenuItem> items = Arrays.stream(menu.getComponents())
                .filter(JMenuItem.class::isInstance)
                .map(JMenuItem.class::cast)
                .toList();
        items.forEach(item -> assertInstanceOf(SettingsIcon.class, item.getIcon(), item.getText()));
        if (mnemonicsEnabled()) {
            assertTrue(items.stream().allMatch(item -> item.getMnemonic() != 0));
            assertEquals(items.size(), items.stream().map(JMenuItem::getMnemonic).distinct().count());
        }

        button.setAvailableUpdate("4.0.8", clicks::incrementAndGet);
        assertEquals(baseCount + 2, button.menuItemCount());
        assertEquals("Update available (v4.0.8)…", button.menuItemLabel(0));

        button.setAvailableUpdate(null, null);
        assertEquals(baseCount, button.menuItemCount());
        assertFalse(button.commands().stream().anyMatch(cmd -> cmd.title().startsWith("Update available")));
    }

    private static boolean mnemonicsEnabled() throws ReflectiveOperationException {
        var enabled = org.qainsights.jmeter.ai.gui.ds.DsMnemonics.class.getDeclaredField("enabled");
        enabled.setAccessible(true);
        return enabled.getBoolean(null);
    }

    @Test
    void shareWithTeamCopiesInstallSnippetAndShowsConfirmation() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            SessionMenuButton button = new SessionMenuButton(null, () -> null, () -> { });
            try (var toast = mockStatic(DsToast.class)) {
                activateByLabel(button, "Share with team");
                toast.verify(() -> DsToast.success(button, "Install instructions copied. Paste them into Slack or Teams."));
            }
        });

        var clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
        String snippet = (String) clipboard.getData(DataFlavor.stringFlavor);
        assertTrue(snippet.contains("Feather Wand for Apache JMeter"));
        assertTrue(snippet.contains("25 free"));
        assertTrue(snippet.contains("irm https://jmeter.ai/install.ps1 | iex"));
        assertTrue(snippet.contains("curl -fsSL https://jmeter.ai/install.sh | sh"));
        assertTrue(snippet.contains("Options → Plugins Manager → Available Plugins"));
        assertTrue(snippet.endsWith("https://jmeter.ai"));
    }

    @Test
    void shareWithTeamCopiesWindowsFirstSnippetAndRecordsTelemetry() {
        var copied = new java.util.concurrent.atomic.AtomicReference<String>();
        try (var toast = mockStatic(DsToast.class);
             var telemetry = mockStatic(org.qainsights.jmeter.ai.telemetry.Telemetry.class)) {
            SessionMenuButton.shareWithTeamItem(null, copied::set).doClick();
            String snippet = copied.get();
            assertNotNull(snippet);
            assertTrue(snippet.contains("25 free"));
            assertTrue(snippet.contains("irm https://jmeter.ai/install.ps1 | iex"));
            assertTrue(snippet.contains("curl -fsSL https://jmeter.ai/install.sh | sh"));
            assertTrue(snippet.contains("Options → Plugins Manager → Available Plugins"));
            assertTrue(snippet.endsWith("https://jmeter.ai"));
            telemetry.verify(() -> org.qainsights.jmeter.ai.telemetry.Telemetry.record(
                    org.qainsights.jmeter.ai.telemetry.TelemetryFeature.SHARE_TEAM_CLICK));
            toast.verify(() -> DsToast.success(null, "Install instructions copied. Paste them into Slack or Teams."));
        }
    }

    @Test
    void shareWithTeamReportsClipboardFailure() {
        try (var toast = mockStatic(DsToast.class);
             var telemetry = mockStatic(org.qainsights.jmeter.ai.telemetry.Telemetry.class)) {
            SessionMenuButton.shareWithTeamItem(null, text -> {
                throw new IllegalStateException();
            }).doClick();
            toast.verify(() -> DsToast.warning(null, "Could not copy the install instructions to the clipboard."));
            toast.verifyNoMoreInteractions();
            telemetry.verifyNoInteractions();
        }
    }

    @Test
    void aboutRecentersOnItsOwnerAfterInitialWindowPlacement() throws Exception {
        assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        var frame = new javax.swing.JFrame();
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                frame.setBounds(100, 90, 720, 540);
                frame.setVisible(true);
                var button = new SessionMenuButton(frame, () -> null, () -> { });
                activateByLabel(button, "About Feather Wand");
                var about = aboutWindow(frame);
                // Simulate a window manager resetting the location before WINDOW_OPENED.
                about.setLocation(0, 0);
            });
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                var about = aboutWindow(frame);
                assertEquals(frame.getBounds().getCenterX(), about.getBounds().getCenterX(), 1);
                assertEquals(frame.getBounds().getCenterY(), about.getBounds().getCenterY(), 1);
            });
        } finally {
            javax.swing.SwingUtilities.invokeAndWait(frame::dispose);
        }
    }

    private static java.awt.Window aboutWindow(javax.swing.JFrame owner) {
        return java.util.Arrays.stream(owner.getOwnedWindows())
                .filter(window -> window instanceof javax.swing.JDialog dialog
                        && "About Feather Wand".equals(dialog.getTitle()) && dialog.isShowing())
                .findFirst().orElseThrow();
    }

    private static void activateByLabel(SessionMenuButton button, String label) {
        items(button).stream().filter(item -> label.equals(item.getText())).findFirst().orElseThrow().doClick(0);
    }

    /** The menu's items, with those in Help after the top level. */
    private static List<JMenuItem> items(SessionMenuButton button) {
        try {
            var menuField = SessionMenuButton.class.getDeclaredField("menu");
            menuField.setAccessible(true);
            List<JMenuItem> items = new java.util.ArrayList<>();
            for (var component : ((JPopupMenu) menuField.get(button)).getComponents()) {
                if (component instanceof JMenuItem item) {
                    items.add(item);
                }
            }
            for (JMenuItem item : List.copyOf(items)) {
                if (item instanceof javax.swing.JMenu help) {
                    for (var component : help.getMenuComponents()) {
                        if (component instanceof JMenuItem child) {
                            items.add(child);
                        }
                    }
                }
            }
            return items;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    @org.junit.jupiter.api.condition.DisabledIfSystemProperty(
            named = "java.awt.headless", matches = "true")
    void resolveOwnerWindowFindsAncestorWindowEvenWhenDialogParentIsNullOrWindow() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            javax.swing.JFrame frame = new javax.swing.JFrame();
            try {
                SessionMenuButton withFrameParent = new SessionMenuButton(
                        frame, () -> null, () -> { }, null);
                assertEquals(frame, withFrameParent.resolveOwnerWindow());

                SessionMenuButton mounted = new SessionMenuButton(
                        null, () -> null, () -> { }, null);
                frame.add(mounted);
                assertEquals(frame, mounted.resolveOwnerWindow());
            } finally {
                frame.dispose();
            }
        });
    }
}
