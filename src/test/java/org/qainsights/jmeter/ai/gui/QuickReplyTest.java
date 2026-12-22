package org.qainsights.jmeter.ai.gui;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Font;
import java.awt.event.FocusEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QuickReplyTest {
    @Test
    void savesCustomOrderAndMultilineMessagesAndFallsBackOnInvalidSettings(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("quick-replies.json");
        var store = new QuickReplyStore(file);
        assertTrue(store.load().sendImmediately());
        assertEquals(7, store.load().replies().size());
        assertEquals("Yes", store.load().replies().get(0).label());
        assertEquals("No", store.load().replies().get(1).label());
        QuickReply custom = new QuickReply(QuickReply.Symbol.CODE, "Sample", "Show me an example.\nUse Groovy.");
        List<QuickReply> replies = List.of(custom, QuickReply.DEFAULTS.get(1));
        Files.writeString(file, new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(replies));
        assertEquals(new QuickReplyStore.Settings(replies, true), store.load());
        var settings = new QuickReplyStore.Settings(replies, false);
        store.save(settings);
        assertEquals(settings, new QuickReplyStore(file).load());
        assertThrows(IllegalArgumentException.class,
                () -> new QuickReplyStore.Settings(Collections.nCopies(8, custom), false));
        assertEquals(settings, store.load());
        Files.writeString(file, "[null]");
        assertEquals(QuickReplyStore.Settings.DEFAULTS, store.load());
        Files.writeString(file, "{");
        assertEquals(QuickReplyStore.Settings.DEFAULTS, store.load());
    }

    @Test
    void validatesPlainMessagesAndQuotesAtMost140CodePoints() {
        var icon = QuickReply.Symbol.TEST;
        assertThrows(IllegalArgumentException.class, () -> new QuickReply(icon, " ", "test"));
        assertThrows(IllegalArgumentException.class, () -> new QuickReply(icon, "ok", "x".repeat(281)));
        assertThrows(IllegalArgumentException.class, () -> new QuickReply(icon, "ok", " @load"));
        assertThrows(IllegalArgumentException.class, () -> new QuickReply(icon, "ok", "Send [file:1]"));
        assertFalse(QuickReply.DEFAULTS.get(0).forEarlierAnswer("See [file:1]").contains("[file:1]"));
        String excerpt = "a".repeat(139) + Character.toString(0x1D7D9);
        assertEquals("Regarding your earlier answer “" + excerpt + "…”:\nYes.",
                QuickReply.DEFAULTS.get(0).forEarlierAnswer(excerpt + "more"));
    }

    @Test
    void rejectedCommandsAndRestoredFailurePlaceholdersDoNotOfferShortcuts() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var view = new TranscriptView(new Font(Font.DIALOG, Font.PLAIN, 14));
            view.setQuickReplies(QuickReplyStore.Settings.DEFAULTS, (text, edit) -> {});
            view.addAssistantMessage("Select a sampler first.", false);
            view.restoreAssistantMessage(AiChatPanel.STOPPED_REPLY);
            view.restoreAssistantMessage(org.qainsights.jmeter.ai.service.HistoryWindow.FAILED_REPLY);
            view.restoreAssistantMessage("Error: model unavailable");
            view.restoreAssistantMessage("Recording failed: no session");
            view.restoreAssistantMessage("Here are the metrics.");
            for (int index = 0; index < 5; index++) {
                assertFalse(view.getCard(index).actionsBar().hasQuickReplies());
            }
            assertTrue(view.getCard(5).actionsBar().hasQuickReplies());
            view.beginAssistantStream();
            view.completeStream("Error: connection refused. Check the sampler port.");
            assertTrue(view.getCard(6).actionsBar().hasQuickReplies());
            view.beginAssistantStream();
            view.completeStream("Error: The agent stopped while editing the test plan.", false);
            assertFalse(view.getCard(7).actionsBar().hasQuickReplies());
            view.completeStream("Partial progress", false);
            assertFalse(view.getCard(8).actionsBar().hasQuickReplies());
        });
    }

    @Test
    void onlyCompletedAnswersOfferRepliesAndRatingsNeverSend() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var view = new TranscriptView(new Font(Font.DIALOG, Font.PLAIN, 14));
            var sent = new ArrayList<String>();
            view.setQuickReplies(QuickReplyStore.Settings.DEFAULTS, (text, edit) -> {
                assertFalse(edit);
                sent.add(text);
            });
            view.addUserMessage("Show p95");
            assertFalse(view.getCard(0).actionsBar().hasQuickReplies());
            view.beginAssistantStream();
            view.appendStreamToken("Partial");
            assertFalse(view.getCard(1).actionsBar().hasQuickReplies());
            view.completeStream("First\n  answer");
            MessageActionsBar bar = view.getCard(1).actionsBar();
            bar.goodButton().doClick(0);
            bar.badButton().doClick(0);
            assertTrue(sent.isEmpty());
            var strip = strip(bar);
            var yes = (JButton) strip.getComponent(0);
            assertFalse(strip.contains(1, 1));
            strip.setSize(strip.getPreferredSize());
            bar.setHovered(true);
            assertTrue(strip.contains(1, 1));
            bar.setHovered(false);
            assertFalse(strip.contains(1, 1));
            for (var listener : yes.getFocusListeners()) {
                listener.focusGained(new FocusEvent(yes, FocusEvent.FOCUS_GAINED));
            }
            assertTrue(strip.contains(1, 1));
            yes.doClick(0);
            assertEquals(List.of("Yes."), sent);
            view.addAssistantMessage("Second answer");
            assertTrue(yes.getToolTipText().contains("First answer"));
            yes.doClick(0);
            assertEquals("Regarding your earlier answer “First answer”:\nYes.", sent.get(1));
            var immediate = view.beginImmediateReply("Chat", () -> {});
            view.finishImmediateReply(immediate, "Failed", false);
            var draftOnly = new QuickReplyStore.Settings(List.of(QuickReply.DEFAULTS.get(1)), false);
            var edits = new ArrayList<String>();
            view.setQuickReplies(draftOnly, (text, edit) -> {
                assertTrue(edit);
                edits.add(text);
            });
            assertFalse(immediate.actionsBar().hasQuickReplies());
            assertEquals(1, strip(bar).getComponentCount());
            var no = (JButton) strip(bar).getComponent(0);
            assertTrue(no.getToolTipText().contains("Add to draft"));
            assertTrue(no.getAccessibleContext().getAccessibleName().contains("Add to draft"));
            no.doClick(0);
            assertEquals("Regarding your earlier answer “First answer”:\nNo.", edits.get(0));
            view.addAssistantMessage("New answer");
            ((JButton) strip(view.getCard(4).actionsBar()).getComponent(0)).doClick(0);
            assertEquals("No.", edits.get(1));
        });
    }

    @Test
    void shiftSpaceEditsTheFocusedShortcutInsteadOfSending() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var edits = new ArrayList<String>();
            var strip = new QuickReplyStrip(QuickReplyStore.Settings.DEFAULTS, QuickReply::message, (text, edit) -> {
                assertTrue(edit);
                edits.add(text);
            }, new Font(Font.DIALOG, Font.PLAIN, 14));
            var button = (JButton) strip.getComponent(1);
            Object binding = button.getInputMap().get(javax.swing.KeyStroke.getKeyStroke("shift SPACE"));
            button.getActionMap().get(binding).actionPerformed(
                    new java.awt.event.ActionEvent(button, java.awt.event.ActionEvent.ACTION_PERFORMED, "edit"));
            assertEquals(List.of("No."), edits);
        });
    }

    @Test
    void shiftSpaceTargetsOnlyTheVisibleReplyUnderThePointer() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var edits = new ArrayList<String>();
            var strip = new QuickReplyStrip(QuickReplyStore.Settings.DEFAULTS, QuickReply::message, (text, edit) -> {
                assertTrue(edit);
                edits.add(text);
            }, new Font(Font.DIALOG, Font.PLAIN, 14));
            strip.setSize(strip.getPreferredSize());
            strip.doLayout();
            var no = strip.getComponent(1);
            var pointer = new java.awt.Point(no.getX() + no.getWidth() / 2, no.getY() + no.getHeight() / 2);
            assertFalse(QuickReplyStrip.editAt(strip, pointer));
            strip.setRevealed(true);
            assertFalse(QuickReplyStrip.editAt(strip, null));
            assertFalse(QuickReplyStrip.editAt(strip, new java.awt.Point(0, 0)));
            assertTrue(QuickReplyStrip.editAt(strip, pointer));
            no.setEnabled(false);
            assertFalse(QuickReplyStrip.editAt(strip, pointer));
            assertEquals(List.of("No."), edits);
        });
    }

    @Test
    void allLucideIconsLoadAndButtonsFitNarrowPanelsAtBothZoomLevels() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (var symbol : QuickReply.Symbol.values()) {
                assertNotNull(symbol.icon(14), symbol.name());
            }
            for (int size : List.of(14, 18)) {
                var view = new TranscriptView(new Font(Font.DIALOG, Font.PLAIN, size));
                view.setQuickReplies(QuickReplyStore.Settings.DEFAULTS, (text, edit) -> {});
                view.setRetryHandler(() -> {});
                view.addAssistantMessage("Show more?");
                var bar = view.getCard(0).actionsBar();
                var strip = strip(bar);
                assertEquals(7, strip.getComponentCount());
                for (int width : List.of(496, 366, 296, 216)) {
                    bar.setSize(width, bar.getPreferredSize().height);
                    bar.setSize(width, bar.getPreferredSize().height);
                    bar.doLayout();
                    strip.doLayout();
                    assertTrue(bar.getBounds().contains(strip.getBounds()));
                    double center = bar.goodButton().getBounds().getCenterY();
                    for (var action : bar.getComponents()) {
                        if (action.isVisible() && action instanceof JButton) {
                            assertEquals(center, action.getBounds().getCenterY(), 0.5);
                        }
                    }
                    for (var button : strip.getComponents()) {
                        assertTrue(button.getWidth() >= 24);
                        assertTrue(button.getHeight() >= 24);
                        assertTrue(button.getX() + button.getWidth() <= strip.getWidth());
                        assertTrue(button.getY() + button.getHeight() <= strip.getHeight());
                        if (width >= 296) {
                            assertEquals(strip.getComponent(0).getY(), button.getY());
                        }
                    }
                }
            }
        });
    }

    private static QuickReplyStrip strip(MessageActionsBar bar) {
        return Arrays.stream(bar.getComponents()).filter(QuickReplyStrip.class::isInstance)
                .map(QuickReplyStrip.class::cast).findFirst().orElseThrow();
    }
}
