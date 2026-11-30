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
    void lintActionStripsUnicodePaddingWithoutRewritingInternalSpaces() {
        assertEquals("strict naming", LintCommandHandler.lintAction("\u3000@lint\u3000strict naming"));
        assertEquals("rename", LintCommandHandler.lintAction("@lint\u3000\u3000"));
        assertEquals("rename Login\u3000API",
                LintCommandHandler.lintAction("\u3000@lint\u3000rename Login\u3000API\u3000"));
    }

    @Test
    void lintActionDefaultsToRename() {
        assertEquals("rename", LintCommandHandler.lintAction("@lint"));
    }
}
