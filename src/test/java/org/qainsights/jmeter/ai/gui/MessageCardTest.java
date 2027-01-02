package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.InvocationInterceptor;
import org.junit.jupiter.api.extension.ReflectiveInvocationContext;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Font;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.text.StyleConstants;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(MessageCardTest.OnEdt.class)
class MessageCardTest {

    static class OnEdt implements InvocationInterceptor {
        @Override
        public void interceptTestMethod(Invocation<Void> invocation,
                ReflectiveInvocationContext<Method> method, ExtensionContext context) throws Throwable {
            CompletableFuture<Void> result = new CompletableFuture<>();
            SwingUtilities.invokeLater(() -> {
                try {
                    invocation.proceed();
                    result.complete(null);
                } catch (Throwable failure) {
                    result.completeExceptionally(failure);
                }
            });
            try {
                result.get(10, TimeUnit.SECONDS);
            } catch (ExecutionException failure) {
                throw failure.getCause();
            } catch (TimeoutException timeout) {
                throw new AssertionError(method.getExecutable().getName() + " did not finish on the EDT", timeout);
            }
        }
    }

    private MessageCard card(MessageCard.Role role) {
        return new MessageCard(role, null, new MessageProcessor());
    }

    @Test
    void userCardHasBubbleDisplayNameAndRoundedPaint() {
        MessageCard card = card(MessageCard.Role.USER);
        // Non-opaque: the rounded bubble is custom-painted in paintComponent
        assertFalse(card.isOpaque());
        assertEquals(MessageCard.Role.USER, card.getRole());
        assertEquals("You", MessageCard.Role.USER.displayName());
    }

    @Test
    void userBubblePaintsRoundedBackground() {
        MessageCard card = card(MessageCard.Role.USER);
        card.setPlainContent("hello");
        card.setSize(400, 100);
        card.doLayout();
        for (Component c : card.getComponents()) {
            c.doLayout();
        }

        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(
            400, 100, java.awt.image.BufferedImage.TYPE_INT_ARGB
        );
        java.awt.Graphics2D g2 = img.createGraphics();
        card.paint(g2);
        g2.dispose();

        int bubble = org.qainsights.jmeter.ai.gui.theme.ThemeColors
            .userBubbleBackground().getRGB();
        // Inside the right-aligned bubble (near right edge, top half) is filled with the bubble color
        assertEquals(bubble, img.getRGB(340, 18));
        // Left side of a short user message stays transparent (bubble is right-aligned)
        assertEquals(0, img.getRGB(20, 18) >>> 24);
        // Bottom band where MessageActionsBar sits is outside the bubble (stays transparent)
        assertEquals(0, img.getRGB(300, 92) >>> 24);
        // The outer corner (inside the spacing margin) stays transparent
        assertEquals(0, img.getRGB(1, 1) >>> 24);
    }

    @Test
    void assistantCardIsFlatWithDisplayName() {
        MessageCard card = card(MessageCard.Role.ASSISTANT);
        assertFalse(card.isOpaque());
        assertEquals("Feather Wand", MessageCard.Role.ASSISTANT.displayName());
    }

    @Test
    void plainContentKeepsTextVerbatim() {
        MessageCard card = card(MessageCard.Role.USER);
        card.setPlainContent("add a thread group with *stars*");
        assertEquals("add a thread group with *stars*", card.getText());
    }

    @Test
    void markdownContentIsParsedAndSourceRetained() {
        MessageCard card = card(MessageCard.Role.ASSISTANT);
        card.setMarkdownContent("# Title\n- item one");

        // Raw markdown source is retained for Copy
        assertEquals("# Title\n- item one", card.getText());

        // Rendered body drops the markdown markers
        String rendered = bodyText(card);
        assertTrue(rendered.contains("Title"));
        assertTrue(rendered.contains("•\u00A0item one"));
        assertFalse(rendered.contains("# Title"));
    }

    @Test
    void streamedTokensRenderMarkdownLive() {
        MessageCard card = card(MessageCard.Role.ASSISTANT);
        card.appendRawText("**bol");
        card.appendRawText("d** text");
        assertEquals("**bold** text", card.getText());

        card.finishStreamingText("**bold** text");
        assertTrue(bodyText(card).contains("bold text"));
        assertFalse(bodyText(card).contains("**"));
    }

    @Test
    void themeRefreshRecolorsMarkdownAndAttachmentChipsWithoutLosingSelection() {
        Object old = UIManager.put("Panel.background", Color.WHITE);
        try {
            MessageCard assistant = card(MessageCard.Role.ASSISTANT);
            assistant.setMarkdownContent("[example](https://example.com)\n\n```text\ncode\n```");
            var body = findBody(assistant);
            body.select(1, 4);
            var document = body.getStyledDocument();
            Color oldLink = StyleConstants.getForeground(document.getCharacterElement(0).getAttributes());

            MessageCard user = card(MessageCard.Role.USER);
            user.setPlainContent("Hello [file:sample]");
            JLabel chip = descendants(user).filter(JLabel.class::isInstance).map(JLabel.class::cast)
                    .filter(label -> "[file:sample]".equals(label.getText())).findFirst().orElseThrow();

            UIManager.put("Panel.background", Color.BLACK);
            assistant.applyTheme();
            user.applyTheme();

            assertFalse(oldLink.equals(ThemeColors.accentText()));
            assertEquals(ThemeColors.accentText(),
                    StyleConstants.getForeground(document.getCharacterElement(0).getAttributes()));
            Component code = java.util.stream.IntStream.range(0, document.getLength())
                    .mapToObj(i -> StyleConstants.getComponent(document.getCharacterElement(i).getAttributes()))
                    .filter(java.util.Objects::nonNull).findFirst().orElseThrow();
            assertEquals(ThemeColors.codeBackground(), code.getBackground());
            assertEquals(ThemeColors.secondaryText(), chip.getForeground());
            assertEquals("xam", body.getSelectedText());
        } finally {
            UIManager.put("Panel.background", old);
        }
    }

    @Test
    void themeRebuildPreservesEachCodeSelectionAndResizesTheCard() {
        Object old = UIManager.put("TextField.font", new Font(Font.DIALOG, Font.PLAIN, 12));
        try {
            MessageCard card = card(MessageCard.Role.ASSISTANT);
            card.setMarkdownContent("```text\nfirst line\nsecond line\nthird line\n```\n\n"
                    + "```text\nother block\n```");
            int oldHeight = card.getPreferredSize().height;
            card.setMaximumSize(new Dimension(Integer.MAX_VALUE, oldHeight));
            List<JTextArea> before = codeAreas(card);
            assertEquals(2, before.size());
            before.get(0).getCaret().setDot(5);
            before.get(0).getCaret().moveDot(0);
            before.get(0).getCaret().setSelectionVisible(true);
            before.get(1).select(6, 11);

            UIManager.put("TextField.font", new Font(Font.DIALOG, Font.PLAIN, 32));
            card.applyTheme();

            List<JTextArea> after = codeAreas(card);
            assertEquals("first", after.get(0).getSelectedText());
            assertEquals(0, after.get(0).getCaret().getDot());
            assertTrue(after.get(0).getCaret().isSelectionVisible());
            assertEquals("block", after.get(1).getSelectedText());
            assertTrue(card.getPreferredSize().height > oldHeight);
            assertEquals(card.getPreferredSize().height, card.getMaximumSize().height);
        } finally {
            UIManager.put("TextField.font", old);
        }
    }

    private static List<JTextArea> codeAreas(MessageCard card) {
        var doc = findBody(card).getStyledDocument();
        return IntStream.range(0, doc.getLength())
                .mapToObj(i -> StyleConstants.getComponent(doc.getCharacterElement(i).getAttributes()))
                .filter(Container.class::isInstance).distinct().map(Container.class::cast)
                .flatMap(MessageCardTest::descendants)
                .filter(JTextArea.class::isInstance).map(JTextArea.class::cast).toList();
    }

    @Test
    void zoomScalesEditAndSavePromptButtons() {
        MessageCard card = card(MessageCard.Role.USER);
        JButton savePrompt = action(card, "Save prompt");
        int initialWidth = savePrompt.getPreferredSize().width;
        Font zoom = new Font(Font.DIALOG, Font.PLAIN, 24);

        card.applyFont(zoom);

        assertEquals(UiTokens.caption(zoom), action(card, "Edit").getFont());
        assertEquals(UiTokens.caption(zoom), savePrompt.getFont());
        assertTrue(savePrompt.getPreferredSize().width > initialWidth);
    }

    @Test
    void newlyRenderedAttachmentChipsUseCurrentZoomFont() {
        Font zoom = new Font(Font.DIALOG, Font.PLAIN, 22);
        MessageCard user = new MessageCard(MessageCard.Role.USER, zoom, new MessageProcessor());
        user.setPlainContent("See [file:sample]");

        JLabel chip = descendants(user).filter(JLabel.class::isInstance).map(JLabel.class::cast)
                .filter(label -> "[file:sample]".equals(label.getText())).findFirst().orElseThrow();
        assertEquals(UiTokens.caption(zoom), chip.getFont());
    }

    @Test
    void zoomDuringActiveSelectionKeepsDeferredStreamTokensPending() {
        assertTrue(SwingUtilities.isEventDispatchThread(), "zoom must not race Swing's document updates");
        MessageCard assistant = card(MessageCard.Role.ASSISTANT);
        assistant.setMarkdownContent("hello world");
        var body = findBody(assistant);
        body.select(0, 5);

        assistant.appendRawText(" **bold**");
        assistant.applyFont(new Font(Font.DIALOG, Font.PLAIN, 20));

        assertTrue(bodyText(assistant).contains("**bold**"),
                "deferred stream tokens should stay raw while selection is active");
        assertEquals("hello", body.getSelectedText());
    }

    private static JButton action(MessageCard card, String text) {
        return descendants(card).filter(JButton.class::isInstance).map(JButton.class::cast)
                .filter(button -> text.equals(button.getText())).findFirst().orElseThrow();
    }

    private static Stream<Component> descendants(Container root) {
        return Arrays.stream(root.getComponents()).flatMap(child ->
                child instanceof Container container ? Stream.concat(Stream.of(child), descendants(container))
                        : Stream.of(child));
    }

    @Test
    void applyFontDoesNotThrowOnNull() {
        MessageCard card = card(MessageCard.Role.ASSISTANT);
        card.applyFont(null); // must be tolerated
        card.applyFont(new java.awt.Font(java.awt.Font.DIALOG, java.awt.Font.PLAIN, 14));
    }

    @Test
    void relativeTimestampFormatsAndShowsFullDateTimeInTooltip() {
        java.time.ZoneId utc = java.time.ZoneId.of("UTC");
        java.time.Instant base = java.time.Instant.parse("2026-12-07T14:00:00Z");

        assertEquals("just now", MessageCard.formatRelativeTime(base, base.plusSeconds(30), utc));
        assertEquals("1m ago", MessageCard.formatRelativeTime(base, base.plusSeconds(60), utc));
        assertEquals("2h ago", MessageCard.formatRelativeTime(base, base.plusSeconds(2 * 3600 + 10), utc));
        assertEquals("3d ago", MessageCard.formatRelativeTime(base, base.plusSeconds(3 * 86400L), utc));
        assertEquals("Dec 7, 2026", MessageCard.formatRelativeTime(base, base.plusSeconds(10 * 86400L), utc));

        MessageCard user = card(MessageCard.Role.USER);
        user.setTimestamp(base, null);
        user.refreshRelativeTimestamp(base.plusSeconds(120), utc);
        JLabel userMeta = descendants(user).filter(JLabel.class::isInstance).map(JLabel.class::cast)
                .filter(l -> l.getText().contains("2m ago")).findFirst().orElseThrow();
        assertEquals("Dec 7, 2026, 2:00:00 PM", userMeta.getToolTipText());

        MessageCard assistant = card(MessageCard.Role.ASSISTANT);
        assistant.setTimestamp(base, "gpt-4o \u00B7 Chat");
        assistant.refreshRelativeTimestamp(base.plusSeconds(7200), utc);
        JLabel asstMeta = descendants(assistant).filter(JLabel.class::isInstance).map(JLabel.class::cast)
                .filter(l -> l.getText().contains("gpt-4o") && l.getText().contains("2h ago")).findFirst().orElseThrow();
        assertEquals("gpt-4o \u00B7 Chat \u00B7 Dec 7, 2026, 2:00:00 PM", asstMeta.getToolTipText());
    }

    private static String bodyText(MessageCard card) {
        try {
            javax.swing.JTextPane body = findBody(card);
            return body.getDocument().getText(0, body.getDocument().getLength());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static javax.swing.JTextPane findBody(MessageCard card) {
        for (java.awt.Component c : card.getComponents()) {
            if (c instanceof javax.swing.JTextPane) {
                return (javax.swing.JTextPane) c;
            }
        }
        throw new AssertionError("no body JTextPane found");
    }
}
