package org.qainsights.jmeter.ai.service.prompts;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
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
        assertEquals(Set.of("AGENTS.md"), fileNames(tempDir));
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
        assertTrue(AgentsMd.loadForEditor().failed());
        assertFalse(AgentsMd.save("replacement"));
        assertTrue(Files.isDirectory(tempDir.resolve("AGENTS.md")));
    }

    @Test
    void missingOrEmptyFileIsNotAnEditorFailure() throws Exception {
        AgentsMd.EditorLoad missing = AgentsMd.loadForEditor();
        assertFalse(missing.failed());
        assertEquals("", missing.content());

        Files.writeString(tempDir.resolve("AGENTS.md"), "");
        AgentsMd.EditorLoad empty = AgentsMd.loadForEditor();
        assertFalse(empty.failed());
        assertEquals("", empty.content());
    }

    @Test
    void unreadableFileIsEmptyForTheAgentAndBlockedForTheEditor() throws Exception {
        Path file = tempDir.resolve("AGENTS.md");
        byte[] original = new byte[] {(byte) 0xFF, (byte) 0xFE, 'h', 0};
        Files.write(file, original);

        assertEquals("", AgentsMd.load());
        assertEquals("", AgentsMd.promptBlock());
        AgentsMd.EditorLoad loaded = AgentsMd.loadForEditor();
        assertTrue(loaded.failed());
        assertEquals("", loaded.content());
        assertArrayEquals(original, Files.readAllBytes(file));
    }

    @Test
    void saveLeavesAnExistingTmpSiblingUntouched() throws Exception {
        Path sibling = tempDir.resolve("AGENTS.md.tmp");
        Files.writeString(sibling, "draft to keep");
        assertTrue(AgentsMd.save("live instructions"));
        assertEquals("draft to keep", Files.readString(sibling));
        assertEquals("live instructions", Files.readString(tempDir.resolve("AGENTS.md")));
        assertEquals(Set.of("AGENTS.md", "AGENTS.md.tmp"), fileNames(tempDir));
    }

    @Test
    void saveFailsWhenTheDestinationCannotBeReplaced() throws Exception {
        assertTrue(AgentsMd.save("original"));
        Path file = tempDir.resolve("AGENTS.md");
        PosixFileAttributeView posix = Files.getFileAttributeView(tempDir, PosixFileAttributeView.class);
        Set<PosixFilePermission> permissions = posix == null ? null : posix.readAttributes().permissions();
        DosFileAttributeView dos = posix == null
                ? Files.getFileAttributeView(file, DosFileAttributeView.class) : null;
        if (posix != null) {
            posix.setPermissions(PosixFilePermissions.fromString("r-x------"));
            Assumptions.assumeFalse(Files.isWritable(tempDir), "directory stayed writable");
        } else {
            Assumptions.assumeTrue(dos != null, "no way to block the write");
            dos.setReadOnly(true);
        }
        try {
            assertFalse(AgentsMd.save("replacement"));
            assertEquals("original", Files.readString(file));
            assertEquals(Set.of("AGENTS.md"), fileNames(tempDir));
        } finally {
            if (posix != null) {
                posix.setPermissions(permissions);
            } else if (dos != null) {
                dos.setReadOnly(false);
            }
        }
    }

    @Test
    void saveThroughSymbolicLinkUpdatesTheTarget() throws Exception {
        Path target = tempDir.resolve("repo").resolve("AGENTS.md");
        Files.createDirectories(target.getParent());
        Files.writeString(target, "from repo");
        Path link = tempDir.resolve("AGENTS.md");
        assumeSymbolicLink(link, target);

        assertTrue(AgentsMd.save("from settings"));

        assertTrue(Files.isSymbolicLink(link));
        assertEquals("from settings", Files.readString(target));
        assertEquals("from settings", AgentsMd.load());
        assertFalse(fileNames(target.getParent()).stream().anyMatch(name -> name.startsWith(".agents-md-")));
    }

    @Test
    void blankSaveRemovesASymbolicLinkWithoutDeletingItsTarget() throws Exception {
        Path target = tempDir.resolve("repo").resolve("AGENTS.md");
        Files.createDirectories(target.getParent());
        Files.writeString(target, "dotfiles copy");
        Path link = tempDir.resolve("AGENTS.md");
        assumeSymbolicLink(link, target);

        assertTrue(AgentsMd.save("   "));

        assertTrue(Files.notExists(link));
        assertFalse(Files.isSymbolicLink(link));
        assertEquals("dotfiles copy", Files.readString(target));
    }

    @Test
    void saveDoesNotReplaceABrokenSymbolicLink() throws Exception {
        Path missing = tempDir.resolve("missing").resolve("AGENTS.md");
        Path link = tempDir.resolve("AGENTS.md");
        assumeSymbolicLink(link, missing);

        assertTrue(AgentsMd.loadForEditor().failed());
        assertEquals("", AgentsMd.load());
        assertFalse(AgentsMd.save("replacement"));
        assertTrue(Files.isSymbolicLink(link));
        assertTrue(Files.notExists(missing));
    }

    private static void assumeSymbolicLink(Path link, Path target) {
        try {
            Files.createSymbolicLink(link, target);
        } catch (UnsupportedOperationException | IOException e) {
            Assumptions.assumeTrue(false, "Symbolic links are unavailable: " + e.getMessage());
        }
    }

    private static Set<String> fileNames(Path directory) throws IOException {
        try (Stream<Path> children = Files.list(directory)) {
            return children.map(path -> path.getFileName().toString()).collect(Collectors.toSet());
        }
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