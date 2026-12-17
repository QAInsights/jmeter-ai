package org.qainsights.jmeter.ai.agent.tool;

import java.util.List;

/**
 * Seam used by the {@code ask_user} tool to put questions in front of the user
 * and wait for the answers. Production code shows a question card in the chat
 * transcript; tests inject a fake that answers without a GUI.
 */
@FunctionalInterface
public interface UserQuestionGate {

    /** One question: optional choices, single or multi select, optional free-form text. */
    record Question(String question, List<String> options, boolean allowMultiple, boolean allowFreeText) {
        public Question {
            question = question == null ? "" : question;
            options = options == null ? List.of() : List.copyOf(options);
        }
    }

    /** The user's reply to one question. A skipped answer carries no selection and no text. */
    record Answer(List<String> selected, String text, boolean skipped) {
        public Answer {
            selected = selected == null ? List.of() : List.copyOf(selected);
            text = text == null ? "" : text.trim();
        }

        public static Answer skip() {
            return new Answer(List.of(), "", true);
        }

        public static Answer of(List<String> selected, String text) {
            Answer answer = new Answer(selected, text, false);
            return answer.selected().isEmpty() && answer.text().isEmpty() ? skip() : answer;
        }
    }

    /**
     * Blocks until the user answers. Must not be called on the EDT.
     *
     * @return one answer per question in order, or {@code null} if the run was stopped
     */
    List<Answer> ask(List<Question> questions);
}
