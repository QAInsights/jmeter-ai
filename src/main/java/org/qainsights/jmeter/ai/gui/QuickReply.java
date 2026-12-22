package org.qainsights.jmeter.ai.gui;

import java.awt.Color;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import javax.swing.Icon;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.service.attach.AttachmentMarkerParser;

/** A prompt, distinct from the thumbs-up/down feedback actions. */
record QuickReply(Symbol symbol, String label, String message) {
    enum Symbol {
        CHECK("Check", "check", ThemeColors::success),
        CROSS("Cross", "x", ThemeColors::error),
        CONTINUE("Continue", "chevronsright", ThemeColors::accent),
        SEARCH("Search", "search", ThemeColors::foreground),
        TEST("Test tube", "testtubediagonal", ThemeColors::success),
        CHART("Chart", "chartcolumn", ThemeColors::accent),
        TIMER("Timer", "timer", ThemeColors::warning),
        ASSERT("Shield", "shieldcheck", ThemeColors::success),
        USERS("Users", "users", ThemeColors::accent),
        CODE("Code", "code", ThemeColors::foreground);

        final String title;
        private final String resource;
        private final Supplier<Color> color;

        Symbol(String title, String resource, Supplier<Color> color) {
            this.title = title;
            this.resource = resource;
            this.color = color;
        }

        Icon icon(int size) {
            return BrandLogo.actionIcon(resource, size, color.get());
        }
    }

    static final int LIMIT = 7;
    static final List<QuickReply> DEFAULTS = List.of(
            new QuickReply(Symbol.CHECK, "Yes", "Yes."),
            new QuickReply(Symbol.CROSS, "No", "No."),
            new QuickReply(Symbol.CONTINUE, "Continue", "Continue from where you left off."),
            new QuickReply(Symbol.SEARCH, "More detail", "Explain that in more detail with a concrete example."),
            new QuickReply(Symbol.TEST, "JMeter steps",
                    "Walk me through this in JMeter, including where to click and which fields to set."),
            new QuickReply(Symbol.CHART, "Analyze metrics",
                    "Which metrics should I compare to isolate the bottleneck?"),
            new QuickReply(Symbol.TIMER, "Check load model",
                    "How can I check whether the ramp-up, pacing and thread count match my target workload?"));

    QuickReply {
        Objects.requireNonNull(symbol);
        label = label.strip();
        message = message.strip();
        if (label.isEmpty() || label.length() > 20) {
            throw new IllegalArgumentException("Enter a label of 1 to 20 characters.");
        }
        if (message.isEmpty() || message.length() > 280) {
            throw new IllegalArgumentException("Enter a message of 1 to 280 characters.");
        }
        if (!CommandDispatcher.getCommand(message).isEmpty()) {
            throw new IllegalArgumentException("Enter a message without a leading command.");
        }
        if (AttachmentMarkerParser.hasMarkers(message)) {
            throw new IllegalArgumentException("Remove file references from the message.");
        }
    }

    String forEarlierAnswer(String answer) {
        // Quoted model output must never resolve a pending file from the composer.
        String quote = AttachmentMarkerParser.MARKER_PATTERN.matcher(answer).replaceAll("[attachment]")
                .strip().replaceAll("\\s+", " ");
        if (quote.codePointCount(0, quote.length()) > 140) {
            quote = quote.substring(0, quote.offsetByCodePoints(0, 140)) + "…";
        }
        return "Regarding your earlier answer “" + quote + "”:\n" + message;
    }
}
