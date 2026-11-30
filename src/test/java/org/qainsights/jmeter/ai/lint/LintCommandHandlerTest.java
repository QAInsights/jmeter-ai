package org.qainsights.jmeter.ai.lint;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LintCommandHandlerTest {

    @Test
    void lintActionPreservesMultilineInstructions() {
        assertEquals("use concise names\nkeep operation names stable",
                LintCommandHandler.lintAction("@lint\nuse concise names\nkeep operation names stable"));
    }

    @Test
    void lintActionAcceptsUnicodeSpaceAfterCommand() {
        assertEquals("strict naming", LintCommandHandler.lintAction("@lint\u3000strict naming"));
    }

    @Test
    void lintActionPreservesIdeographicSpacesInsideInstructions() {
        assertEquals("rename Login\u3000API", LintCommandHandler.lintAction("@lint rename Login\u3000API"));
    }

    @Test
    void lintActionDefaultsToRename() {
        assertEquals("rename", LintCommandHandler.lintAction("@lint"));
    }
}
