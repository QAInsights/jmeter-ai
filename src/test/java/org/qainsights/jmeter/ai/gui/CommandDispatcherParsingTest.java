package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CommandDispatcherParsingTest {

    @Test
    void nonBreakingWhitespaceSeparatesCommandsFromArguments() {
        assertEquals("@testplan", CommandDispatcher.getCommand("@testplan\u00A0what can be improved?"));
        assertEquals("what can be improved?",
                CommandDispatcher.commandArguments("@testplan\u00A0what can be improved?"));
    }

    @Test
    void ordinaryWhitespaceAndLineBreaksStillSeparateCommands() {
        assertEquals("@lint", CommandDispatcher.getCommand("@lint\tstrict"));
        assertEquals("strict", CommandDispatcher.commandArguments("@lint\nstrict"));
    }

    @Test
    void fullWidthSpacesNormalizeForStructuredCommandHandlers() {
        assertEquals("@lint", CommandDispatcher.getCommand("@lint\u3000strict"));
        assertEquals("@lint strict", CommandDispatcher.normalizeUnicodeSpaces("@lint\u3000strict"));
        assertEquals("@sla status 200", CommandDispatcher.normalizeUnicodeSpaces("@sla\u3000status 200"));
    }
}
