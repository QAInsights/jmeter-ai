package org.qainsights.jmeter.ai.daemon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class JmxRepairTest {

    @Test
    void promptCarriesTheProblemAndTheExactText() {
        String prompt = JmxRepair.prompt("  <hashTree>\n  <unclosed>", "Tag <unclosed> is never closed");
        assertTrue(prompt.contains("Problem: Tag <unclosed> is never closed"));
        assertTrue(prompt.endsWith("```xml\n  <hashTree>\n  <unclosed>\n```"));
    }

    @Test
    void promptRejectsMissingOrOversizedInput() {
        assertThrows(IllegalArgumentException.class, () -> JmxRepair.prompt(" ", "problem"));
        assertThrows(IllegalArgumentException.class, () -> JmxRepair.prompt("<a/>", ""));
        assertThrows(IllegalArgumentException.class,
                () -> JmxRepair.prompt("x".repeat(JmxRepair.MAX_TEXT_LENGTH + 1), "problem"));
    }

    @Test
    void parseReturnsTheFencedTextWithItsIndentationAndInnerFences() {
        assertEquals("  <a>\n  </a>", JmxRepair.parse("Here you go:\n```xml\n  <a>\n  </a>\n```\nDone."));
        assertEquals("<a>\n```\nx\n```\n</a>", JmxRepair.parse("```xml\n<a>\n```\nx\n```\n</a>\n```"));
    }

    @Test
    void parseReportsAReplyWithoutAFix() {
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> JmxRepair.parse("Error: invalid API key"));
        assertTrue(error.getMessage().contains("Error: invalid API key"));
        assertThrows(IllegalStateException.class, () -> JmxRepair.parse(null));
    }
}
