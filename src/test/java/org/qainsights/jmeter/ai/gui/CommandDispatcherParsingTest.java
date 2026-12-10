package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CommandDispatcherParsingTest {

    @Test
    void slashLoadIsAnExactAliasForTheLocalWorkloadCommand() {
        assertEquals("@load", CommandDispatcher.getCommand("/load"));
        assertEquals("@load", CommandDispatcher.getCommand("/load\u00A020 users"));
        assertEquals("", CommandDispatcher.getCommand("/load-test"));
        assertEquals("", CommandDispatcher.getCommand("/load/file.jmx"));
    }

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
