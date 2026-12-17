package org.qainsights.jmeter.ai.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.qainsights.jmeter.ai.agent.tool.UserQuestionGate.Answer;
import org.qainsights.jmeter.ai.agent.tool.UserQuestionGate.Question;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuestionCardTest {
    private static final Question SINGLE = new Question("Which environment?", List.of("Staging", "Production"),
            false, true);
    private static final Question MULTI = new Question("Which methods?", List.of("GET", "POST", "PUT"), true, false);
    private static final Question FREE = new Question("How many users?", List.of(), false, true);

    private final List<List<Answer>> answers = new ArrayList<>();

    private QuestionCard card(Question... questions) {
        return new QuestionCard(List.of(questions), answers::add);
    }

    @Test
    void singleQuestionSubmitsWhenAnOptionIsClicked() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            QuestionCard card = card(SINGLE);
            assertFalse(card.submitButton().isEnabled());

            card.optionButtons(0).get(1).doClick();

            assertEquals(List.of(new Answer(List.of("Production"), "", false)), answers.get(0));
            assertFalse(card.isPending());
            assertEquals("Answered", card.statusText());
            assertEquals(List.of("Which environment?", "Production"), card.summaryLines());
        });
    }

    @Test
    void severalQuestionsCollectButtonsCheckboxesAndTextOnSubmit() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            QuestionCard card = card(SINGLE, MULTI, FREE);
            assertNull(card.textField(1));

            card.optionButtons(0).get(0).doClick();
            assertTrue(card.isPending());
            assertTrue(card.optionButtons(0).get(0).getText().endsWith("Staging"));
            card.checkBoxes(1).get(0).doClick();
            card.checkBoxes(1).get(2).doClick();
            card.submitButton().doClick();

            assertEquals(List.of(
                    new Answer(List.of("Staging"), "", false),
                    new Answer(List.of("GET", "PUT"), "", false),
                    Answer.skip()), answers.get(0));
            assertEquals(List.of("Which environment?", "Staging", "Which methods?", "GET, PUT",
                    "How many users?", "Skipped"), card.summaryLines());
        });
    }

    @Test
    void freeTextAnswersAlongsideOptions() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            QuestionCard card = card(SINGLE);
            card.textField(0).setText("  the QA cluster ");
            assertTrue(card.submitButton().isEnabled());

            card.submitButton().doClick();

            assertEquals(List.of(new Answer(List.of(), "the QA cluster", false)), answers.get(0));
        });
    }

    @Test
    void skipReportsEveryQuestionAsSkipped() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            QuestionCard card = card(SINGLE, FREE);

            card.skipButton().doClick();
            card.skipButton().doClick();

            assertEquals(1, answers.size());
            assertEquals(List.of(Answer.skip(), Answer.skip()), answers.get(0));
            assertEquals("Skipped", card.statusText());
        });
    }

    @Test
    void composerTextFillsTheFirstUnansweredFreeFormQuestion() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            QuestionCard card = card(MULTI, FREE);
            assertFalse(card.answerWithText("  "));

            assertTrue(card.answerWithText("50 users\nramp 5 min"));

            assertEquals(List.of(Answer.skip(), new Answer(List.of(), "50 users\nramp 5 min", false)),
                    answers.get(0));
            assertFalse(card.answerWithText("again"));
        });
    }

    @Test
    void composerTextIsNotConsumedWithoutAFreeFormField() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            QuestionCard card = card(MULTI);
            assertFalse(card.answerWithText("anything"));
            assertTrue(card.isPending());
        });
    }

    @Test
    void optionLabelsNeverRenderAsHtml() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String html = "<html><img src='http://example.invalid/x.png'>";
            QuestionCard card = card(new Question("Pick", List.of(html), false, true),
                    new Question("Pick many", List.of(html), true, true));
            assertNull(card.optionButtons(0).get(0).getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey));
            assertNull(card.checkBoxes(1).get(0).getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey));
        });
    }

    @Test
    void stoppedCardCollapsesWithoutAnswering() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            QuestionCard card = card(SINGLE);
            card.stopped();
            assertEquals("Stopped", card.statusText());
            assertEquals(List.of("Which environment?", "Not answered"), card.summaryLines());
            assertTrue(answers.isEmpty());
        });
    }

    @Test
    void askerBlocksTheAgentThreadUntilTheCardIsAnswered() throws Exception {
        AtomicReference<QuestionCard> shown = new AtomicReference<>();
        CommandCallback callback = callbackShowing(shown);
        CompletableFuture<List<Answer>> result = CompletableFuture.supplyAsync(
                () -> new TranscriptQuestionAsker(callback, () -> false).ask(List.of(SINGLE)));

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (shown.get() == null && System.nanoTime() < deadline) {
            SwingUtilities.invokeAndWait(() -> { });
            Thread.sleep(5);
        }
        assertNotNull(shown.get());
        assertFalse(result.isDone());
        SwingUtilities.invokeAndWait(() -> shown.get().optionButtons(0).get(0).doClick());

        assertEquals(List.of(new Answer(List.of("Staging"), "", false)), result.get(5, TimeUnit.SECONDS));
    }

    @Test
    void askerReturnsNullWhenTheRunIsStopped() throws Exception {
        AtomicReference<QuestionCard> shown = new AtomicReference<>();
        AtomicBoolean stopped = new AtomicBoolean(true);
        assertNull(CompletableFuture.supplyAsync(
                () -> new TranscriptQuestionAsker(callbackShowing(shown), stopped::get).ask(List.of(SINGLE)))
                .get(5, TimeUnit.SECONDS));
        assertNull(shown.get());

        stopped.set(false);
        AtomicReference<List<Answer>> interrupted = new AtomicReference<>(List.of());
        Thread agent = new Thread(() -> interrupted.set(
                new TranscriptQuestionAsker(callbackShowing(shown), stopped::get).ask(List.of(SINGLE))));
        agent.start();
        while (shown.get() == null) {
            SwingUtilities.invokeAndWait(() -> { });
        }
        agent.interrupt();
        agent.join(5000);
        SwingUtilities.invokeAndWait(() -> { });

        assertNull(interrupted.get());
        assertEquals("Stopped", shown.get().statusText());
    }

    private static CommandCallback callbackShowing(AtomicReference<QuestionCard> shown) {
        return (CommandCallback) java.lang.reflect.Proxy.newProxyInstance(
                CommandCallback.class.getClassLoader(), new Class<?>[] {CommandCallback.class},
                (proxy, method, args) -> {
                    if ("appendQuestionCard".equals(method.getName())) {
                        shown.set((QuestionCard) args[0]);
                    }
                    return null;
                });
    }
}
