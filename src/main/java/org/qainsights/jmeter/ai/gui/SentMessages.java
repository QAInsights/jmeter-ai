package org.qainsights.jmeter.ai.gui;

import java.util.ArrayList;
import java.util.List;

import org.qainsights.jmeter.ai.service.attach.AttachmentMarkerParser;

/**
 * The messages the user sent in the current conversation, oldest first, with a
 * position that Up and Down in the chat input move through.
 */
final class SentMessages {

    private final List<String> messages = new ArrayList<>();
    /** Index of the message on show; {@code messages.size()} when none is. */
    private int position;

    void add(String message) {
        String clean = message == null ? "" : AttachmentMarkerParser.stripMarkers(message).trim();
        if (!clean.isEmpty() && (messages.isEmpty() || !messages.get(messages.size() - 1).equals(clean))) {
            messages.add(clean);
        }
        position = messages.size();
    }

    void clear() {
        messages.clear();
        position = 0;
    }

    /** Goes back to having no message on show, for when the user empties the input. */
    void rewind() {
        position = messages.size();
    }

    /** The message before the one on show, or null at the oldest. */
    String older() {
        return position > 0 ? messages.get(--position) : null;
    }

    /** The message after the one on show, an empty string past the newest, or null when none is on show. */
    String newer() {
        if (position >= messages.size()) {
            return null;
        }
        return ++position < messages.size() ? messages.get(position) : "";
    }
}
