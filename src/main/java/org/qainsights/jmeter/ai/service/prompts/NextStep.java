package org.qainsights.jmeter.ai.service.prompts;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.parser.Parser;
import org.qainsights.jmeter.ai.utils.AiConfig;

/**
 * The message the user is likely to send next, written by the model at the end of its reply inside a
 * {@code <next>} tag. The tag is removed before the reply is shown or stored, and its content is offered
 * in the chat input. Some models write one tag for each suggestion, so consecutive tags at the end of a
 * reply are treated alike when each one starts on its own line.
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
    private static final Pattern XML_MARKUP = Pattern.compile(
            "<!--|<!\\[CDATA\\[|<!DOCTYPE\\s|<\\?[\\p{L}_:]|</?[\\p{L}_:][^<>]*>");
    private static final Parser MARKDOWN_PARSER = Parser.builder().build();

    private NextStep() {
    }

    public static boolean enabled() {
        return Boolean.parseBoolean(AiConfig.getProperty(ENABLED_KEY, "true"));
    }

    /** A reply without its tags, and the suggestions they held, most likely first. */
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
        String answer = trimmed.substring(0, open).stripTrailing();
        // Only recover a missing bracket on a separate suggestion line after an answer.
        // Inline XML and unfinished code samples can also end in "</next".
        if (closeLength < CLOSE.length() && (answer.isEmpty() || trimmed.charAt(open - 1) != '\n'
                || content.isBlank() || XML_MARKUP.matcher(content).find()
                || MARKDOWN_PARSER.parse(trimmed.substring(0, open + OPEN.length())).getLastChild()
                        instanceof FencedCodeBlock)) {
            return new Reply(reply, List.of());
        }
        List<String> contents = new ArrayList<>();
        contents.add(content);
        while (startsLine(trimmed, open, true)) {
            int previousClose = answer.length() - CLOSE.length();
            if (!answer.regionMatches(true, previousClose, CLOSE, 0, CLOSE.length())) {
                break;
            }
            int previousOpen = lastIndexOf(answer, OPEN, previousClose - OPEN.length());
            if (previousOpen < 0 || !startsLine(answer, previousOpen, true)) {
                break;
            }
            String previous = answer.substring(previousOpen + OPEN.length(), previousClose);
            if (isMarkup(previous)) {
                break;
            }
            contents.add(0, previous);
            open = previousOpen;
            answer = answer.substring(0, open).stripTrailing();
        }
        List<String> suggestions = new ArrayList<>();
        if (enabled()) {
            for (String line : String.join("\n", contents).split("\\R")) {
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

    private static int lastIndexOf(String text, String tag, int from) {
        for (int index = from; index >= 0; index--) {
            if (text.regionMatches(true, index, tag, 0, tag.length())) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Whether only indentation precedes {@code index} on its line. {@code atStart} answers for the first
     * line of {@code text}.
     */
    private static boolean startsLine(String text, int index, boolean atStart) {
        int before = index;
        while (before > 0 && (text.charAt(before - 1) == ' ' || text.charAt(before - 1) == '\t')) {
            before--;
        }
        if (before == 0) {
            return atStart;
        }
        return text.charAt(before - 1) == '\n' || text.charAt(before - 1) == '\r';
    }

    /** A tag before the last one that holds markup is part of an XML example, not a suggestion. */
    private static boolean isMarkup(String content) {
        return content.strip().startsWith("<");
    }

    /** Removes the tags from a reply that arrives in pieces, so they never show while streaming. */
    public static final class StreamFilter {
        private final StringBuilder held = new StringBuilder();
        private boolean atLineStart = true;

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
                    release(shown, text.length() - keep);
                    return shown.toString();
                }
                int end = endOfAnswerTags(text, open);
                if (end < 0) {
                    release(shown, open);
                    return shown.toString();
                }
                // Text follows the closed tags, so they were part of the answer and not the hidden last lines.
                release(shown, end);
            }
        }

        /**
         * Follows the run of tags that starts at {@code tag}. Returns where the run ends when it turns out
         * to belong to the answer, or -1 while it may still be the hidden end of the reply.
         */
        private int endOfAnswerTags(String text, int tag) {
            while (true) {
                int close = indexOf(text, CLOSE, tag);
                if (close < 0) {
                    return -1;
                }
                int end = close + CLOSE.length();
                int next = end;
                boolean newLine = false;
                while (next < text.length() && Character.isWhitespace(text.charAt(next))) {
                    newLine |= text.charAt(next) == '\n' || text.charAt(next) == '\r';
                    next++;
                }
                if (next == text.length()) {
                    return -1;
                }
                int length = Math.min(OPEN.length(), text.length() - next);
                if (!newLine || !OPEN.regionMatches(true, 0, text, next, length)
                        || !startsLine(text, tag, atLineStart)
                        || isMarkup(text.substring(tag + OPEN.length(), close))) {
                    return end;
                }
                if (length < OPEN.length()) {
                    return -1;
                }
                tag = next;
            }
        }

        private void release(StringBuilder shown, int length) {
            String part = held.substring(0, length);
            shown.append(part);
            held.delete(0, length);
            atLineStart = startsLine(part, part.length(), atLineStart);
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
