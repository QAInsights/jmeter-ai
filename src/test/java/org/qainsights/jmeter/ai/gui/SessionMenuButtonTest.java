package org.qainsights.jmeter.ai.gui;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.service.session.ConversationSession;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link SessionMenuButton}: popup contents. The file-save
 * dialog flow is manual-smoke territory; export rendering itself is covered
 * by {@code ConversationExporterTest}.
 */
class SessionMenuButtonTest {

    @Test
    void popupOffersBothExportFormats() {
        ConversationSession session = ConversationSession.fromHistory(
                "s1", 0L, "", List.of("hello"), List.of(1L), List.of());
        SessionMenuButton button = new SessionMenuButton(null, () -> session, () -> { });

        assertEquals(10, button.menuItemCount());
        assertEquals("Connect a provider…", button.menuItemLabel(0));
        assertEquals("Preferences", button.menuItemLabel(5));
        assertEquals("Send anonymous usage telemetry", button.menuItemLabel(6));
        assertEquals("Keyboard shortcuts", button.menuItemLabel(8));
        assertEquals("About Feather Wand", button.menuItemLabel(9));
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
    void aboutSiteLinkOpensQAInsights() {
        var visited = new java.util.ArrayList<String>();
        var link = SessionMenuButton.aboutSiteLink(visited::add);

        assertEquals("QAInsights.com", link.getText());
        link.doClick();
        assertEquals(List.of("https://qainsights.com"), visited);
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

        assertEquals(14, button.menuItemCount());
        assertEquals("Help & docs", button.menuItemLabel(8));
        assertEquals("Keyboard shortcuts", button.menuItemLabel(9));
        assertEquals("What's new", button.menuItemLabel(10));
        assertEquals("Share a testimonial", button.menuItemLabel(11));
        assertEquals("Support Feather Wand", button.menuItemLabel(12));
        assertEquals("About Feather Wand", button.menuItemLabel(13));
        for (int i = 0; i < button.menuItemCount(); i++) {
            assertNotEquals("Recent chats", button.menuItemLabel(i));
        }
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

        activateByLabel(button, "Guided first run (60s demo)");
        assertEquals(1, replay.get());
    }

    private static void activateByLabel(SessionMenuButton button, String label) {
        for (int index = 0; index < button.menuItemCount(); index++) {
            if (label.equals(button.menuItemLabel(index))) {
                button.activateMenuItem(index);
                return;
            }
        }
        fail("No menu item labeled " + label);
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
