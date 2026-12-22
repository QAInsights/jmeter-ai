package org.qainsights.jmeter.ai.service.prompts;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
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
    private static final Pattern XML_MARKUP = Pattern.compile("<[!?]|</?[\\p{L}_:][^<>]*>");
    private static final Pattern FENCE = Pattern.compile(" {0,3}(`{3,}|~{3,})");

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
        return history.size() % 2 == 0 ? history : withInstruction(history);
    }

    /** Adds the instructions to the last turn, which must be the user's message being sent. */
    public static List<String> withInstruction(List<String> history) {
        if (!enabled() || history.isEmpty()) {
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
        String trimmed = reply.stripTrailing();
        // Some providers truncate the last '>' of the closing tag. Require the full tag name.
        int closeLength = trimmed.endsWith(">") ? CLOSE.length() : CLOSE.length() - 1;
        int close = trimmed.length() - closeLength;
        if (!trimmed.regionMatches(true, close, CLOSE, 0, closeLength)) {
            return new Reply(reply, List.of());
        }
        int open = lastIndexOf(trimmed, OPEN, close - OPEN.length());
        if (open < 0) {
            return new Reply(reply, List.of());
        }
        String content = trimmed.substring(open + OPEN.length(), close);
        String answer = reply.substring(0, open).stripTrailing();
        // Only recover a missing bracket on a separate suggestion line after an answer.
        // Inline XML and unfinished code samples can also end in "</next".
        if (closeLength < CLOSE.length() && (answer.isEmpty() || trimmed.charAt(open - 1) != '\n'
                || content.isBlank() || XML_MARKUP.matcher(content).find() || insideCodeFence(answer))) {
            return new Reply(reply, List.of());
        }
        List<String> suggestions = new ArrayList<>();
        if (enabled()) {
            for (String line : content.split("\\R")) {
                String suggestion = line.replaceFirst("^\\s*(?:[-*\u2022]|\\d+[.)])\\s+", "")
                        .replaceAll("\\s+", " ").strip();
                if (!suggestion.isEmpty() && suggestion.charAt(0) != '<' && suggestion.length() <= MAX_LENGTH
                        && !suggestions.contains(suggestion) && suggestions.size() < MAX_SUGGESTIONS) {
                    suggestions.add(suggestion);
                }
            }
        }
        return new Reply(answer, List.copyOf(suggestions));
    }

    private static boolean insideCodeFence(String answer) {
        String fence = null;
        for (String line : answer.split("\\R")) {
            var marker = FENCE.matcher(line);
            if (!marker.lookingAt()) {
                continue;
            }
            if (fence == null) {
                fence = marker.group(1);
            } else if (marker.group(1).startsWith(fence) && line.substring(marker.end()).isBlank()) {
                fence = null;
            }
        }
        return fence != null;
    }

    private static int lastIndexOf(String text, String tag, int from) {
        for (int index = from; index >= 0; index--) {
            if (text.regionMatches(true, index, tag, 0, tag.length())) {
                return index;
            }
        }
        return -1;
    }

    /** Removes the tag from a reply that arrives in pieces, so it never shows while streaming. */
    public static final class StreamFilter {
        private final StringBuilder held = new StringBuilder();

        /** The part of the stream so far that can be shown now that {@code token} has arrived. */
        public String accept(String token) {
            if (token == null) {
                return "";
            }
            held.append(token);
            StringBuilder shown = new StringBuilder();
            while (true) {
                String text = held.toString();
                int open = indexOf(text, OPEN, 0);
                if (open < 0) {
                    int keep = 0;
                    for (int length = Math.min(OPEN.length() - 1, text.length()); length > 0 && keep == 0; length--) {
                        if (OPEN.regionMatches(true, 0, text, text.length() - length, length)) {
                            keep = length;
                        }
                    }
                    shown.append(text, 0, text.length() - keep);
                    held.delete(0, text.length() - keep);
                    return shown.toString();
                }
                int close = indexOf(text, CLOSE, open);
                int end = close < 0 ? -1 : close + CLOSE.length();
                if (end < 0 || text.substring(end).isBlank()) {
                    shown.append(text, 0, open);
                    held.delete(0, open);
                    return shown.toString();
                }
                // Text follows the closed tag, so it was part of the answer and not the hidden last line.
                shown.append(text, 0, end);
                held.delete(0, end);
            }
        }

        private static int indexOf(String text, String tag, int from) {
            for (int index = from; index <= text.length() - tag.length(); index++) {
                if (text.regionMatches(true, index, tag, 0, tag.length())) {
                    return index;
                }
            }
            return -1;
        }
    }
}
