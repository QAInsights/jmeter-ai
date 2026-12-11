package org.qainsights.jmeter.ai.gui;

import java.awt.Font;

import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.agent.AgentRequestRouter;
import org.qainsights.jmeter.ai.agent.TriageNotice;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TranscriptViewTest {

    @Test
    void stoppedReplyCanBeRetriedAndOldCardLosesRetry() {
        TranscriptView view = view();
        view.setRetryHandler(() -> { });
        view.addAssistantMessage("Previous");
        assertTrue(hasVisibleRetry(view.getCard(0)));
        view.setRetryHandler(null);
        org.junit.jupiter.api.Assertions.assertFalse(hasVisibleRetry(view.getCard(0)));
        view.setRetryHandler(() -> { });
        view.appendStreamToken("Partial");
        assertEquals("Partial", view.abandonStream(true));
        assertTrue(hasVisibleRetry(view.getCard(1)));
    }

    private static boolean hasVisibleRetry(java.awt.Container container) {
        for (java.awt.Component component : container.getComponents()) {
            if (component instanceof javax.swing.JButton button && "Retry".equals(button.getText())
                    && button.isVisible()) {
                return true;
            }
            if (component instanceof java.awt.Container child && hasVisibleRetry(child)) {
                return true;
            }
        }
        return false;
    }

    @Test
    void refreshThemeUpdatesTheMakeItPassButton() {
        TranscriptView view = view();
        view.addMakeItPassOffer(() -> { });
        QuietButton offer = new ComponentFinder<>(QuietButton.class).findComponentIn(view);
        assertEquals("Make it pass", offer.getText());
        offer.setForeground(java.awt.Color.MAGENTA);

        view.refreshTheme();

        assertEquals(org.qainsights.jmeter.ai.gui.theme.ThemeColors.onAccent(), offer.getForeground());
    }

    private TranscriptView view() {
        return new TranscriptView(
            new Font(Font.DIALOG, Font.PLAIN, 13)
        );
    }

    @Test
    void welcomeStateDismissesWhenConversationStarts() {
        TranscriptView view = view();
        view.showWelcome("# Welcome\n\nAsk anything.");
        assertTrue(view.isWelcomeShowing());

        view.addUserMessage("hello");
        org.junit.jupiter.api.Assertions.assertFalse(view.isWelcomeShowing());
        assertEquals(1, view.getCardCount());
    }

    @Test
    void userAndAssistantMessagesBecomeCards() {
        TranscriptView view = view();
        view.addUserMessage("hello");
        view.addAssistantMessage("# hi there");

        assertEquals(2, view.getCardCount());
        assertEquals(MessageCard.Role.USER, view.getCard(0).getRole());
        assertEquals(MessageCard.Role.ASSISTANT, view.getCard(1).getRole());
        assertEquals("hello", view.getCard(0).getText());
        assertEquals("# hi there", view.getCard(1).getText());
    }

    @Test
    void streamingFlowAppendsThenReRendersInOneCard() {
        TranscriptView view = view();
        view.beginAssistantStream();
        view.appendStreamToken("Hello ");
        view.appendStreamToken("world");
        view.completeStream("Hello **world**");

        assertEquals(1, view.getCardCount());
        assertEquals("Hello **world**", view.getCard(0).getText());
    }

    @Test
    void appendTokenWithoutBeginStartsCardImplicitly() {
        TranscriptView view = view();
        view.appendStreamToken("token");
        assertEquals(1, view.getCardCount());
        assertEquals("token", view.getCard(0).getText());
    }

    @Test
    void completeStreamWithoutCardFallsBackToFullMessage() {
        TranscriptView view = view();
        view.completeStream("full answer");
        assertEquals(1, view.getCardCount());
        assertEquals("full answer", view.getCard(0).getText());
    }

    @Test
    void toolActivityGroupsAndFinishesOnNextMessage() {
        TranscriptView view = view();
        view.addToolActivity("tool one");
        view.addToolActivity("tool two");
        // Next assistant turn must close the running group
        view.addAssistantMessage("answer");
        assertEquals(1, view.getCardCount());

        // A second run opens a fresh group
        view.addToolActivity("tool three");
        view.addUserMessage("next");
        assertEquals(2, view.getCardCount());
    }

    @Test
    void jevRouteUsesDedicatedCardAndParticipatesInThemeAndClear() {
        TranscriptView view = view();
        AgentRequestRouter.Notice notice = new AgentRequestRouter.Notice(
                AgentRequestRouter.Decision.focused(
                        AgentRequestRouter.Route.RUN_DIAGNOSE, java.util.Map.of(), 0.9),
                java.util.List.of("get_tree_state", "run_test"), 22);

        view.addJevRoute(notice, "google:gemini");

        assertEquals(1, view.getRouteCardCount());
        assertTrue(view.getRouteCard(0).getHeaderText().contains("Jev"));
        assertDoesNotThrow(view::refreshTheme);
        view.clearTranscript();
        assertEquals(0, view.getRouteCardCount());
    }

    @Test
    void jevTriageUsesDedicatedCardAndParticipatesInThemeAndClear() {
        TranscriptView view = view();
        TriageNotice notice = new TriageNotice(2, 2, "TIMEOUT", java.util.List.of(
                new TriageNotice.Row("Login POST", "TIMEOUT", 0.9),
                new TriageNotice.Row("Search GET", "TIMEOUT", 0.8)));

        view.addJevTriage(notice, "meta:muse");

        assertEquals(1, view.getTriageCardCount());
        assertTrue(view.getTriageCard(0).getHeaderText().contains("Jev Failure Triage"));
        assertDoesNotThrow(view::refreshTheme);
        view.clearTranscript();
        assertEquals(0, view.getTriageCardCount());
    }

    @Test
    void thinkingRowShowsAndHides() {
        TranscriptView view = view();
        view.showThinking();
        view.showThinking(); // idempotent
        view.hideThinking();
        view.hideThinking(); // safe when not showing
        assertEquals(0, view.getCardCount());
    }

    @Test
    void clearRemovesEverything() {
        TranscriptView view = view();
        view.addUserMessage("hello");
        view.addAssistantMessage("hi");
        view.addToolActivity("tool");
        view.showThinking();

        view.clearTranscript();

        assertEquals(0, view.getCardCount());
        assertEquals(1, view.getComponentCount()); // only the glue remains
    }

    @Test
    void tracksViewportWidthSoCardsWrapInsteadOfOverflowing() {
        TranscriptView view = view();
        assertTrue(view.getScrollableTracksViewportWidth());
        org.junit.jupiter.api.Assertions.assertFalse(
            view.getScrollableTracksViewportHeight()
        );
        assertEquals(16, view.getScrollableUnitIncrement(
            new java.awt.Rectangle(0, 0, 300, 200),
            javax.swing.SwingConstants.VERTICAL, 1));
        assertTrue(view.getScrollableBlockIncrement(
            new java.awt.Rectangle(0, 0, 300, 200),
            javax.swing.SwingConstants.VERTICAL, 1) > 0);
    }

    @Test
    void systemMessagesAndThemeAndFontApisDoNotThrow() {
        TranscriptView view = view();
        assertDoesNotThrow(() -> {
            view.addSystemMessage("[Stream cancelled]", null);
            view.addSystemMessage("error!", java.awt.Color.RED);
            view.applyFont(new Font(Font.DIALOG, Font.PLAIN, 16));
            view.refreshTheme();
        });
    }

    @Test void connectActionIsReplacedAndCanBeRecreatedAfterClearing() {
        TranscriptView view = view();
        java.util.concurrent.atomic.AtomicInteger clicks = new java.util.concurrent.atomic.AtomicInteger();
        view.addConnectProviderAction(() -> { throw new AssertionError("old action"); });
        view.addAssistantMessage("Hello");
        view.addConnectProviderAction(clicks::incrementAndGet);
        var buttons = java.util.Arrays.stream(view.getComponents()).filter(QuietButton.class::isInstance).toList();
        assertEquals(1, buttons.size());
        ((QuietButton) buttons.get(0)).doClick();
        assertEquals(1, clicks.get());
        view.clearTranscript();
        view.addConnectProviderAction(clicks::incrementAndGet);
        buttons = java.util.Arrays.stream(view.getComponents()).filter(QuietButton.class::isInstance).toList();
        assertEquals(1, buttons.size());
        ((QuietButton) buttons.get(0)).doClick();
        assertEquals(2, clicks.get());
    }

    @Test
    void applyFontScalesThinkingStreamAndToolActivity() {
        TranscriptView view = view();
        view.showThinking();
        view.appendReasoningToken("Evaluating thread group ramp-up");
        view.addToolActivity("\u2192 inspect_test_plan()");

        Font zoomed = new Font(Font.DIALOG, Font.PLAIN, 22);
        view.applyFont(zoomed);

        int expectedMono = 20;
        java.util.List<javax.swing.JTextArea> areas = java.util.Arrays.stream(view.getComponents())
                .filter(c -> c instanceof ThinkingCard || c instanceof ToolActivityGroup)
                .flatMap(c -> descendants((java.awt.Container) c))
                .filter(javax.swing.JTextArea.class::isInstance)
                .map(javax.swing.JTextArea.class::cast)
                .toList();
        assertEquals(1, areas.size(), "expected the ThinkingCard text area");
        javax.swing.JLabel activityRow = java.util.Arrays.stream(view.getComponents())
                .filter(ToolActivityGroup.class::isInstance)
                .flatMap(c -> descendants((java.awt.Container) c))
                .filter(javax.swing.JLabel.class::isInstance)
                .map(javax.swing.JLabel.class::cast)
                .filter(label -> "Inspect test plan()".equals(label.getText())
                        || label.getText().contains("inspect_test_plan"))
                .findFirst().orElseThrow();
        assertEquals(zoomed.getSize(), activityRow.getFont().getSize(),
                "activity rows must scale with zoom");
        for (javax.swing.JTextArea area : areas) {
            assertEquals(expectedMono, area.getFont().getSize(),
                    "thinking/activity body font must scale with zoom");
        }

        ThinkingRow row = java.util.Arrays.stream(view.getComponents())
                .filter(ThinkingRow.class::isInstance)
                .map(ThinkingRow.class::cast)
                .findFirst().orElseThrow();
        javax.swing.JLabel thinkingLabel = (javax.swing.JLabel) row.getComponent(0);
        assertEquals(org.qainsights.jmeter.ai.gui.theme.UiTokens.caption(zoomed).getSize(),
                thinkingLabel.getFont().getSize());
    }

    private static java.util.stream.Stream<java.awt.Component> descendants(java.awt.Container root) {
        return java.util.Arrays.stream(root.getComponents()).flatMap(child ->
                child instanceof java.awt.Container nested
                        ? java.util.stream.Stream.concat(java.util.stream.Stream.of(child), descendants(nested))
                        : java.util.stream.Stream.of(child));
    }

    @Test
    void errorRecoveryActionsGrowToASecondRowWhenTheyWrap() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            TranscriptView view = new TranscriptView(new java.awt.Font("SansSerif", java.awt.Font.PLAIN, 13));
            view.addErrorRecoveryActions(java.util.List.of(
                    java.util.Map.entry("Set up Claude Code CLI", () -> { }),
                    java.util.Map.entry("Retry", () -> { })));
            javax.swing.JButton retry = descendants(view)
                    .filter(javax.swing.JButton.class::isInstance).map(javax.swing.JButton.class::cast)
                    .filter(button -> "Retry".equals(button.getText())).findFirst().orElseThrow();
            java.awt.Container strip = retry.getParent();

            view.setSize(1000, 600);
            layoutTree(view);
            int oneRow = strip.getHeight();
            view.setSize(retry.getPreferredSize().width + 150, 600);
            layoutTree(view);
            layoutTree(view);

            assertTrue(strip.getHeight() > oneRow, "strip should grow when actions wrap");
            assertTrue(retry.getY() + retry.getHeight() <= strip.getHeight(), "Retry must be fully visible");
        });
    }

    private static void layoutTree(java.awt.Container root) {
        descendants(root).forEach(java.awt.Component::invalidate);
        root.invalidate();
        layoutRecursively(root);
    }

    private static void layoutRecursively(java.awt.Container container) {
        container.doLayout();
        for (java.awt.Component child : container.getComponents()) {
            if (child instanceof java.awt.Container nested) {
                layoutRecursively(nested);
            }
        }
    }
}
