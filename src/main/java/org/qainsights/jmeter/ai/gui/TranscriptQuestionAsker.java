package org.qainsights.jmeter.ai.gui;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.BooleanSupplier;

import javax.swing.SwingUtilities;

import org.qainsights.jmeter.ai.agent.tool.UserQuestionGate;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import org.qainsights.jmeter.ai.telemetry.TelemetryFeature;

/** Shows {@code ask_user} questions as a transcript card and blocks the agent thread for the answers. */
final class TranscriptQuestionAsker implements UserQuestionGate {
    private final CommandCallback callback;
    private final BooleanSupplier stopped;

    TranscriptQuestionAsker(CommandCallback callback, BooleanSupplier stopped) {
        this.callback = callback;
        this.stopped = stopped;
    }

    @Override
    public List<Answer> ask(List<Question> questions) {
        if (SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Questions must wait off the EDT.");
        }
        CompletableFuture<List<Answer>> answer = new CompletableFuture<>();
        QuestionCard[] shown = new QuestionCard[1];
        SwingUtilities.invokeLater(() -> {
            if (stopped.getAsBoolean() || answer.isDone()) {
                answer.complete(null);
                return;
            }
            shown[0] = new QuestionCard(questions, answer::complete);
            Telemetry.record(TelemetryFeature.ASK_USER_SHOWN);
            callback.appendQuestionCard(shown[0]);
        });
        try {
            return answer.get();
        } catch (InterruptedException interrupted) {
            answer.complete(null);
            SwingUtilities.invokeLater(() -> {
                if (shown[0] != null) {
                    shown[0].stopped();
                }
            });
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException unexpected) {
            throw new IllegalStateException(unexpected.getCause());
        }
    }
}
