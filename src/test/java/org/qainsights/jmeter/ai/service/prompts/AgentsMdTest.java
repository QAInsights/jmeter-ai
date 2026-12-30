package org.qainsights.jmeter.ai.service.prompts;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link AgentsMd}: OS-agnostic default location, save/load
 * round-trip, blank-clears semantics, prompt truncation, and resilience to
 * missing or unreadable files. The file location is redirected to a temp
 * directory via the override property.
 */
class AgentsMdTest {

    @TempDir
    Path tempDir;

    private String previousOverride;

    @BeforeEach
    void redirectAgentsFile() {
        previousOverride = System.getProperty(AgentsMd.PATH_PROPERTY);
        System.setProperty(AgentsMd.PATH_PROPERTY, tempDir.resolve("AGENTS.md").toString());
    }

    @AfterEach
    void restoreOverride() {
        if (previousOverride == null) {
            System.clearProperty(AgentsMd.PATH_PROPERTY);
        } else {
            System.setProperty(AgentsMd.PATH_PROPERTY, previousOverride);
        }
    }

    @Test
    void missingFileYieldsNoInstructions() {
        assertEquals("", AgentsMd.load());
        assertEquals("", AgentsMd.promptBlock());
        assertEquals("base prompt", AgentsMd.appendTo("base prompt"));
    }

    @Test
    void defaultPathLivesUnderUserHome() {
        System.clearProperty(AgentsMd.PATH_PROPERTY);
        assertEquals(Path.of(System.getProperty("user.home"), ".jmeter-ai", "AGENTS.md"), AgentsMd.path());
    }

    @Test
    void saveLoadRoundTripPreservesContent() throws Exception {
        String content = "Always name thread groups after the scenario.\nUse 0 ramp-up for spike tests.";
        assertTrue(AgentsMd.save(content));
        assertEquals(content, AgentsMd.load());
        assertEquals(content, Files.readString(tempDir.resolve("AGENTS.md")));
    }

    @Test
    void saveCreatesParentDirectories() {
        Path nested = tempDir.resolve("nested").resolve("deep").resolve("AGENTS.md");
        System.setProperty(AgentsMd.PATH_PROPERTY, nested.toString());
        assertTrue(AgentsMd.save("instructions"));
        assertTrue(Files.exists(nested));
    }

    @Test
    void blankSaveRemovesTheFile() {
        assertTrue(AgentsMd.save("instructions"));
        assertTrue(AgentsMd.save("   "));
        assertTrue(Files.notExists(tempDir.resolve("AGENTS.md")));
        assertEquals("", AgentsMd.load());
    }

    @Test
    void nullSaveRemovesTheFile() {
        assertTrue(AgentsMd.save("instructions"));
        assertTrue(AgentsMd.save(null));
        assertTrue(Files.notExists(tempDir.resolve("AGENTS.md")));
    }

    @Test
    void promptBlockIncludesContentAndDefersToOperatingRules() {
        AgentsMd.save("Name thread groups after the scenario.");
        String block = AgentsMd.promptBlock();
        assertTrue(block.contains("Name thread groups after the scenario."));
        assertTrue(block.contains("AGENTS.md"));
        assertTrue(block.contains("operating rules"));
        assertEquals("base" + block, AgentsMd.appendTo("base"));
    }

    @Test
    void longFileIsTruncatedInPromptOnly() {
        String content = "x".repeat(AgentsMd.MAX_CHARS + 500);
        assertTrue(AgentsMd.save(content));
        assertEquals(content.length(), AgentsMd.load().length());
        String block = AgentsMd.promptBlock();
        assertTrue(block.contains("[Truncated"));
        assertTrue(block.length() < content.length());
    }

    @Test
    void directoryAtFilePathYieldsNoInstructions() throws Exception {
        Files.createDirectory(tempDir.resolve("AGENTS.md"));
        assertEquals("", AgentsMd.load());
        assertEquals("", AgentsMd.promptBlock());
    }

    @Test
    void saveFailsWhenTempPathIsBlocked() throws Exception {
        assertTrue(AgentsMd.save("original"));
        Files.createDirectory(tempDir.resolve("AGENTS.md.tmp"));
        assertFalse(AgentsMd.save("replacement"));
        assertEquals("original", AgentsMd.load());
    }

    @Test
    void starterTemplateListsTheReferenceSites() {
        for (String site : new String[] {
                "https://docs.jmeter.ai", "https://plugins.jmeter.ai",
                "https://p95.qainsights.com", "https://perf.jmeter.ai",
                "https://qainsights.com", "https://youtube.com/qainsights"}) {
            assertTrue(AgentsMd.STARTER_TEMPLATE.contains(site), site);
        }
    }
}