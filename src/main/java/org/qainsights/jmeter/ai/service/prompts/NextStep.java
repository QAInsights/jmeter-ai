package org.qainsights.jmeter.ai.service.prompts;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.qainsights.jmeter.ai.utils.AiConfig;

/**
 * The message the user is likely to send next, written by the model at the end of its reply inside a
 * {@code <next>} tag. The tag is removed before the reply is shown or stored, and its content is offered
 * in the chat input.
 */
public final class NextStep {

    public static final String ENABLED_KEY = "jmeter.ai.next.step.suggestions";

    public static final String INSTRUCTIONS = "Reply format: end your final answer with one last line "
            + "<next>MESSAGE</next>, where MESSAGE is what the user would most likely send you next, written "
            + "in the user's own voice as a specific request or question they can send unchanged (for example "
            + "<next>Run it with 5 users and show me the failed samples</next>). Base it on this conversation "
            + "and on what you just did or found, not on a generic tip. Keep it under 150 characters. You may "
            + "give up to three alternatives, one per line inside the same tag, most likely first. Leave the "
            + "tag out when your answer asks the user a question, or when nothing useful follows. The tag is "
            + "hidden from the user, so never mention it.";

    static final int MAX_SUGGESTIONS = 3;
    static final int MAX_LENGTH = 300;
    private static final String OPEN = "<next>";
    private static final String CLOSE = "</next>";

    private NextStep() {
    }

    public static boolean enabled() {
        return Boolean.parseBoolean(AiConfig.getProperty(ENABLED_KEY, "true"));
    }

    /** A reply without its tag, and the suggestions the tag held, most likely first. */
    public record Reply(String text, List<String> suggestions) {
    }

    /** Adds the instructions to the last turn of a provider history that ends with the user's message. */
    public static List<String> withInstructions(List<String> history) {
        if (!enabled() || history.isEmpty() || history.size() % 2 == 0) {
            return history;
        }
        List<String> turns = new ArrayList<>(history);
        int last = turns.size() - 1;
        turns.set(last, turns.get(last) + "\n\n[" + INSTRUCTIONS + "]");
        return turns;
    }

    public static Reply parse(String reply) {
        if (reply == null) {
            return new Reply(null, List.of());
        }
        String lower = reply.toLowerCase(Locale.ROOT);
        int open = lower.lastIndexOf(OPEN);
        if (open < 0) {
            return new Reply(reply, List.of());
        }
        int close = lower.indexOf(CLOSE, open);
        if (close >= 0 && !reply.substring(close + CLOSE.length()).isBlank()) {
            return new Reply(reply, List.of());
        }
        String content = reply.substring(open + OPEN.length(), close < 0 ? reply.length() : close);
        List<String> suggestions = new ArrayList<>();
        if (enabled()) {
            for (String line : content.split("\\R")) {
                String suggestion = line.replaceFirst("^\\s*(?:[-*\u2022]|\\d+[.)])\\s+", "")
                        .replaceAll("\\s+", " ").strip();
                if (!suggestion.isEmpty() && suggestion.length() <= MAX_LENGTH
                        && !suggestions.contains(suggestion) && suggestions.size() < MAX_SUGGESTIONS) {
                    suggestions.add(suggestion);
                }
            }
        }
        return new Reply(reply.substring(0, open).stripTrailing(), List.copyOf(suggestions));
    }

    /** Removes the tag from a reply that arrives in pieces, so it never shows while streaming. */
    public static final class StreamFilter {
        private final StringBuilder held = new StringBuilder();
        private boolean inTag;

        /** The part of the stream so far that can be shown now that {@code token} has arrived. */
        public String accept(String token) {
            if (token == null || inTag) {
                return "";
            }
            held.append(token);
            String lower = held.toString().toLowerCase(Locale.ROOT);
            int open = lower.indexOf(OPEN);
            int keep = 0;
            if (open >= 0) {
                inTag = true;
            } else {
                open = held.length();
                for (int length = Math.min(OPEN.length() - 1, lower.length()); length > 0; length--) {
                    if (OPEN.startsWith(lower.substring(lower.length() - length))) {
                        keep = length;
                        break;
                    }
                }
                open -= keep;
            }
            String shown = held.substring(0, open);
            held.delete(0, open);
            return shown;
        }
    }
}
