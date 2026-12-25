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
        assertTrue(prompt.endsWith("Excerpt:\n  <hashTree>\n  <unclosed>"));
    }

    @Test
    void promptRejectsMissingOrOversizedInput() {
        assertThrows(IllegalArgumentException.class, () -> JmxRepair.prompt(" ", "problem"));
        assertThrows(IllegalArgumentException.class, () -> JmxRepair.prompt("<a/>", ""));
        assertThrows(IllegalArgumentException.class,
                () -> JmxRepair.prompt("x".repeat(JmxRepair.MAX_TEXT_LENGTH + 1), "problem"));
    }

    private static String edit(String find, String replacement) {
        return "<<<<<<< FIND\n" + find + "\n=======\n" + (replacement.isEmpty() ? "" : replacement + "\n") + ">>>>>>> REPLACE";
    }

    @Test
    void applyChangesOnlyTheQuotedText() {
        String text = "<a>\n  <b><c/></x>\n</a>\n";
        assertEquals("<a>\n  <b><c/></b>\n</a>\n", JmxRepair.apply(text, edit("</x>", "</b>")));
        assertEquals("<a>\n  <b><c/>\n</a>\n", JmxRepair.apply(text, "```\n" + edit("</x>", "") + "\n```"));
        assertEquals("<A>\n  <b><c/></b>\n</a>\n", JmxRepair.apply(text, edit("<a>", "<A>") + "\n" + edit("</x>", "</b>")));
        assertEquals("<a>\r\n</b>", JmxRepair.apply("<a>\r\n</x>", edit("<a>\n</x>", "<a>\n</b>")));
    }

    @Test
    void applyRejectsErrorsCutOffRepliesAndAmbiguousText() {
        String text = "<a>\n<b/>\n<b/>\n</a>";
        for (String reply : new String[] {
            null, "Error: invalid API key", "<<<<<<< FIND\n<a>\n=======\n<A", edit("<b/>", "<c/>"), edit("<z/>", "<c/>"),
            edit("<a>", "<A>") + "\n<<<<<<< FIND\n</a>"}) {
            assertThrows(IllegalStateException.class, () -> JmxRepair.apply(text, reply), reply);
        }
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> JmxRepair.apply("<a>", "Error: invalid API key"));
        assertTrue(error.getMessage().contains("Error: invalid API key"));
    }
}
