package org.qainsights.jmeter.ai.service.session;

import java.util.List;

import org.qainsights.jmeter.ai.service.attach.AttachmentMarkerParser;

/**
 * Deterministic, zero-latency auto-titling for chat sessions. Derives a clean,
 * readable title from the first non-empty user turn without making an extra LLM
 * call, so titles work offline, on Free tier, and immediately on the first send.
 */
public final class SessionTitleGenerator {

    static final int MAX_TITLE_LENGTH = 48;
    static final String DEFAULT_TITLE = "New chat";

    private SessionTitleGenerator() {
    }

    /** Generates an auto-title from the given session's display turns and attachments. */
    public static String fromSession(ConversationSession session) {
        if (session == null) {
            return DEFAULT_TITLE;
        }
        String fromTurns = fromTurns(session.displayTurns());
        if (!fromTurns.isEmpty()) {
            return fromTurns;
        }
        List<ConversationSession.AttachmentSnapshot> attachments = session.attachments();
        if (attachments != null && !attachments.isEmpty()) {
            String fromFile = fromFileName(attachments.get(0).fileName());
            if (!fromFile.isEmpty()) {
                return fromFile;
            }
        }
        return DEFAULT_TITLE;
    }

    /** Derives a compact title directly from an attachment filename without stripping prompt markers. */
    public static String fromFileName(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return "";
        }
        String cleaned = clean(fileName);
        return cleaned.isEmpty() ? "" : truncate(cleaned);
    }

    /** Generates an auto-title from display turns, or empty string if none is usable. */
    public static String fromTurns(List<ConversationSession.Turn> turns) {
        if (turns == null || turns.isEmpty()) {
            return "";
        }
        for (ConversationSession.Turn turn : turns) {
            if ("user".equals(turn.role())) {
                String candidate = fromPrompt(turn.text());
                if (!candidate.isEmpty()) {
                    return candidate;
                }
            }
        }
        return "";
    }

    /** Derives a compact single-line title from a single user prompt, or empty if blank. */
    public static String fromPrompt(String rawPrompt) {
        if (rawPrompt == null || rawPrompt.isBlank()) {
            return "";
        }
        String stripped = AttachmentMarkerParser.stripMarkers(rawPrompt);
        String cleaned = clean(stripped);
        if (cleaned.isEmpty()) {
            return "";
        }
        return truncate(cleaned);
    }

    private static String clean(String text) {
        String singleLine = text.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ');
        String collapsed = singleLine.replaceAll("\\s+", " ").trim();
        // Strip leading markdown heading markers or bullet prefixes
        collapsed = collapsed.replaceFirst("^[#>*\\-]+\\s+", "").trim();
        // Strip surrounding quotes
        if (collapsed.length() >= 2
                && ((collapsed.startsWith("\"") && collapsed.endsWith("\""))
                || (collapsed.startsWith("'") && collapsed.endsWith("'")))) {
            collapsed = collapsed.substring(1, collapsed.length() - 1).trim();
        }
        return collapsed;
    }

    private static String truncate(String text) {
        if (text.length() <= MAX_TITLE_LENGTH) {
            return text;
        }
        int cut = text.lastIndexOf(' ', MAX_TITLE_LENGTH);
        if (cut < MAX_TITLE_LENGTH / 2) {
            cut = MAX_TITLE_LENGTH;
        }
        String head = text.substring(0, cut).replaceFirst("[,;:\\-\\s]+$", "");
        if (head.isEmpty()) {
            head = text.substring(0, MAX_TITLE_LENGTH);
        }
        return head + "\u2026";
    }
}
