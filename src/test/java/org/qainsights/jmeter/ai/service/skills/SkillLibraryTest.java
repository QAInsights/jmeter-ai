package org.qainsights.jmeter.ai.service.skills;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SkillLibraryTest {

    @TempDir
    Path tempDir;

    @Test
    void frontmatterParsesValidAndMultilineDescriptions() {
        String raw = """
                ---
                name: my-skill-1
                description: >
                  Configure custom headers
                  and assertions.
                ---

                # Body
                Step 1.
                """;
        Optional<SkillFrontmatter.Parsed> parsed = SkillFrontmatter.parse(raw);
        assertTrue(parsed.isPresent());
        assertEquals("my-skill-1", parsed.get().name());
        assertEquals("Configure custom headers and assertions.", parsed.get().description());
        assertTrue(parsed.get().body().startsWith("# Body"));
    }

    @Test
    void frontmatterRejectsInvalidNamesAndMalformedYaml() {
        assertTrue(SkillFrontmatter.parse("no frontmatter here").isEmpty());
        assertTrue(SkillFrontmatter.parse("---\nname: Bad_Name\ndescription: ok\n---\nbody").isEmpty());
        assertTrue(SkillFrontmatter.parse("---\nname: ../escape\ndescription: ok\n---\nbody").isEmpty());
        assertTrue(SkillFrontmatter.parse("---\nname: valid-name\n---\nmissing desc").isEmpty());
        assertTrue(SkillFrontmatter.parse("---\nname: [unclosed\n---\nbody").isEmpty());
        assertTrue(SkillFrontmatter.parse("---\nname: valid-name\ndescription: ok\nno closing fence").isEmpty());
    }

    @Test
    void frontmatterFormatRoundTripsCleanly() {
        String formatted = SkillFrontmatter.format("demo-skill", "Desc with: colon & \"quotes\"", "# Steps\nDo X.");
        Optional<SkillFrontmatter.Parsed> parsed = SkillFrontmatter.parse(formatted);
        assertTrue(parsed.isPresent());
        assertEquals("demo-skill", parsed.get().name());
        assertEquals("Desc with: colon & \"quotes\"", parsed.get().description());
        assertEquals("# Steps\nDo X.\n", parsed.get().body());
    }

    @Test
    void builtInSkillsAndReferencesLoadOutOfTheBox() {
        SkillLibrary library = SkillLibrary.load(tempDir);
        List<Skill> all = library.all();
        assertTrue(all.size() >= 3);
        assertTrue(library.isBuiltinName("oauth2-token-refresh"));
        assertTrue(library.isBuiltinName("load-profile-design"));
        assertTrue(library.isBuiltinName("groovy-jsr223-best-practices"));

        Optional<String> oauthRef = library.readReference("oauth2-token-refresh", "groovy-refresh.md");
        assertTrue(oauthRef.isPresent());
        assertTrue(oauthRef.get().contains("token_refresh_at_ms"));

        Optional<String> profileRef = library.readReference("load-profile-design", "references/profiles.md");
        assertTrue(profileRef.isPresent());
        assertTrue(profileRef.get().contains("Little's Law"));

        Optional<String> groovyRef = library.readReference("groovy-jsr223-best-practices", "snippets.md");
        assertTrue(groovyRef.isPresent());
        assertTrue(groovyRef.get().contains("JsonSlurper"));

        // Built-ins reject arbitrary classpath reads
        assertTrue(library.readReference("oauth2-token-refresh", "../load-profile-design/SKILL.md").isEmpty());
        assertTrue(library.readReference("oauth2-token-refresh", "missing.md").isEmpty());
    }

    @Test
    void userSkillCrudAndChangeNotifications() {
        SkillLibrary library = SkillLibrary.load(tempDir);
        AtomicInteger changes = new AtomicInteger();
        library.addChangeListener(changes::incrementAndGet);

        assertFalse(library.saveUserSkill("oauth2-token-refresh", "Cannot shadow built-in", "body"));
        assertFalse(library.saveUserSkill("Invalid Name", "desc", "body"));
        assertFalse(library.saveUserSkill("custom-api", "   ", "body"));

        assertTrue(library.saveUserSkill("custom-api", "API testing conventions", "# API\nUse JSON Extractor."));
        assertEquals(1, changes.get());
        assertTrue(library.saveReference("custom-api", "checklist.md", "- Check p95 < 500ms"));
        assertEquals(2, changes.get());

        SkillLibrary reloaded = SkillLibrary.load(tempDir);
        Optional<Skill> skill = reloaded.find("custom-api");
        assertTrue(skill.isPresent());
        assertFalse(skill.get().builtin());
        assertTrue(skill.get().enabled());
        assertEquals(List.of("checklist.md"), skill.get().referenceFiles());
        assertEquals("- Check p95 < 500ms", reloaded.readReference("custom-api", "checklist.md").orElse(""));

        assertTrue(reloaded.deleteReference("custom-api", "checklist.md"));
        assertTrue(reloaded.find("custom-api").orElseThrow().referenceFiles().isEmpty());

        assertFalse(reloaded.deleteUserSkill("oauth2-token-refresh"));
        assertTrue(reloaded.deleteUserSkill("custom-api"));
        assertTrue(reloaded.find("custom-api").isEmpty());
        assertFalse(Files.exists(tempDir.resolve("custom-api")));
    }

    @Test
    void malformedOrMismatchedUserSkillsAreSkippedSafely() throws Exception {
        Path badFolder = tempDir.resolve("wrong-name");
        Files.createDirectories(badFolder);
        Files.writeString(badFolder.resolve("SKILL.md"),
                SkillFrontmatter.format("other-name", "desc", "body"), StandardCharsets.UTF_8);

        Path corruptFolder = tempDir.resolve("corrupt-skill");
        Files.createDirectories(corruptFolder);
        Files.writeString(corruptFolder.resolve("SKILL.md"), "not yaml frontmatter", StandardCharsets.UTF_8);

        SkillLibrary library = SkillLibrary.load(tempDir);
        assertTrue(library.find("wrong-name").isEmpty());
        assertTrue(library.find("other-name").isEmpty());
        assertTrue(library.find("corrupt-skill").isEmpty());
    }

    @Test
    void pathTraversalAndSymlinkEscapesAreBlocked() throws Exception {
        SkillLibrary library = SkillLibrary.load(tempDir);
        assertTrue(library.saveUserSkill("sec-test", "Security test skill", "Body"));
        Path refsDir = tempDir.resolve("sec-test").resolve("references");
        Files.createDirectories(refsDir);

        Path outside = tempDir.resolve("secret.txt");
        Files.writeString(outside, "TOP_SECRET", StandardCharsets.UTF_8);

        assertNull(SkillLibrary.normalizeReferencePath("../secret.txt"));
        assertNull(SkillLibrary.normalizeReferencePath("references/../../secret.txt"));
        assertNull(SkillLibrary.normalizeReferencePath("/etc/passwd"));
        assertNull(SkillLibrary.normalizeReferencePath("a\\b.md"));

        assertFalse(library.saveReference("sec-test", "../escape.md", "nope"));
        assertTrue(library.readReference("sec-test", "../secret.txt").isEmpty());

        try {
            Path link = refsDir.resolve("evil-link.md");
            Files.createSymbolicLink(link, outside);
            assertTrue(library.readReference("sec-test", "evil-link.md").isEmpty());
            SkillLibrary reloaded = SkillLibrary.load(tempDir);
            assertFalse(reloaded.find("sec-test").orElseThrow().referenceFiles().contains("evil-link.md"));
        } catch (UnsupportedOperationException ignored) {
            // Filesystem doesn't support symlinks.
        }
    }

    @Test
    void disabledStatePersistsAndHidesFromCatalogAndMentions() {
        SkillLibrary library = SkillLibrary.load(tempDir);
        for (Skill s : library.all()) {
            assertTrue(library.setEnabled(s.name(), false));
        }

        SkillLibrary reloaded = SkillLibrary.load(tempDir);
        assertTrue(reloaded.enabled().isEmpty());
        assertEquals("", reloaded.catalogPromptBlock());
        assertEquals("", reloaded.preloadedPromptBlock(List.of("oauth2-token-refresh")));

        assertTrue(reloaded.setEnabled("load-profile-design", true));
        String catalog = reloaded.catalogPromptBlock();
        assertTrue(catalog.contains("load-profile-design"));
        assertFalse(catalog.contains("oauth2-token-refresh"));
    }

    @Test
    void explicitMentionsAndTruncationWorkAsExpected() {
        assertEquals(List.of("oauth2-token-refresh", "load-profile-design"),
                SkillLibrary.extractExplicitMentions(
                        "Use @skill:oauth2-token-refresh and (@skill:load-profile-design). "
                                + "Repeat @skill:oauth2-token-refresh; ignore email@skill:bad."));

        String big = "x".repeat(SkillLibrary.MAX_SKILL_CHARS + 500);
        String truncated = SkillLibrary.truncate(big, SkillLibrary.MAX_SKILL_CHARS, "skill big");
        assertTrue(truncated.contains("[Truncated: skill big exceeds " + SkillLibrary.MAX_SKILL_CHARS + " characters.]"));
    }

    @Test
    void editorReadsDisabledAndUntruncatedReferencesWhileAgentBoundsAndRejectsBinary() throws Exception {
        SkillLibrary library = SkillLibrary.load(tempDir);
        assertTrue(library.setEnabled("oauth2-token-refresh", false));
        assertTrue(library.readReference("oauth2-token-refresh", "groovy-refresh.md").isEmpty());
        assertTrue(library.readReferenceForEditor("oauth2-token-refresh", "groovy-refresh.md").isPresent());

        assertTrue(library.saveUserSkill("large-ref", "Large ref skill", "Body"));
        String hugeContent = "A".repeat(SkillLibrary.MAX_RESOURCE_CHARS + 1000);
        assertTrue(library.saveReference("large-ref", "huge.md", hugeContent));
        assertTrue(library.saveReference("large-ref", "binary.md", "hello\0world"));

        Optional<String> bounded = library.readReference("large-ref", "huge.md");
        assertTrue(bounded.isPresent());
        assertTrue(bounded.get().contains("[Truncated: reference large-ref/huge.md exceeds "
                + SkillLibrary.MAX_RESOURCE_CHARS + " characters.]"));
        assertTrue(library.readReference("large-ref", "binary.md").isEmpty());

        assertTrue(library.setEnabled("large-ref", false));
        assertTrue(library.readReference("large-ref", "huge.md").isEmpty());
        assertEquals(hugeContent, library.readReferenceForEditor("large-ref", "huge.md").orElse(""));
    }

    @Test
    void symlinkedReferencesDirectoryAndOversizedSkillMdAreRejected() throws Exception {
        SkillLibrary library = SkillLibrary.load(tempDir);
        assertTrue(library.saveUserSkill("sym-refs", "Symlinked refs", "Body"));
        Path externalDir = tempDir.resolve("external-refs");
        Files.createDirectories(externalDir);
        Files.writeString(externalDir.resolve("secret.md"), "SECRET", StandardCharsets.UTF_8);

        try {
            Files.createSymbolicLink(tempDir.resolve("sym-refs").resolve("references"), externalDir);
            SkillLibrary reloaded = SkillLibrary.load(tempDir);
            assertTrue(reloaded.find("sym-refs").orElseThrow().referenceFiles().isEmpty());
            assertTrue(reloaded.readReference("sym-refs", "secret.md").isEmpty());
            assertTrue(reloaded.readReferenceForEditor("sym-refs", "secret.md").isEmpty());
            assertFalse(reloaded.saveReference("sym-refs", "inject.md", "nope"));
        } catch (UnsupportedOperationException ignored) {
            // Filesystem doesn't support symlinks.
        }

        Path hugeDir = tempDir.resolve("huge-skill");
        Files.createDirectories(hugeDir);
        Files.writeString(hugeDir.resolve("SKILL.md"),
                SkillFrontmatter.format("huge-skill", "Too big", "x".repeat(1_100_000)),
                StandardCharsets.UTF_8);
        SkillLibrary reloaded = SkillLibrary.load(tempDir);
        assertTrue(reloaded.find("huge-skill").isEmpty());
    }

    @Test
    void stateFileSymlinkIsNeverFollowedOrOverwritten() throws Exception {
        Path outside = tempDir.resolve("outside-target.txt");
        Files.writeString(outside, "KEEP_ME", StandardCharsets.UTF_8);

        Path skillsDir = tempDir.resolve("skills");
        Files.createDirectories(skillsDir);
        Path stateLink = skillsDir.resolve(SkillLibrary.STATE_FILE);
        try {
            Files.createSymbolicLink(stateLink, outside);
        } catch (UnsupportedOperationException ignored) {
            return;
        }

        SkillLibrary library = SkillLibrary.load(skillsDir);
        assertFalse(library.setEnabled("oauth2-token-refresh", false));
        assertEquals("KEEP_ME", Files.readString(outside, StandardCharsets.UTF_8));
        assertTrue(library.find("oauth2-token-refresh").orElseThrow().enabled());
    }

    @Test
    void createRefusesUnlistedDraftAndSaveRefusesOversizedFrontmatter() throws Exception {
        Path draftDir = tempDir.resolve("api-checks");
        Files.createDirectories(draftDir);
        Files.writeString(draftDir.resolve("SKILL.md"), "---\nname: api-checks\n---\n# Draft\n",
                StandardCharsets.UTF_8);

        SkillLibrary library = SkillLibrary.load(tempDir);
        assertTrue(library.find("api-checks").isEmpty());
        assertTrue(library.skillExistsOnDisk("api-checks"));
        assertFalse(library.createUserSkill("api-checks", "Overwrite attempt", "Body"));
        assertTrue(Files.readString(draftDir.resolve("SKILL.md"), StandardCharsets.UTF_8).contains("# Draft"));

        // Oversized description must leave an existing usable skill untouched.
        assertTrue(library.saveUserSkill("good-skill", "Short desc", "Original body"));
        String hugeDesc = "d".repeat(20_000);
        assertTrue(SkillLibrary.validateSerialized("good-skill", hugeDesc, "New body").isPresent());
        assertFalse(library.saveUserSkill("good-skill", hugeDesc, "New body"));
        Skill preserved = SkillLibrary.load(tempDir).find("good-skill").orElseThrow();
        assertEquals("Short desc", preserved.description());
        assertTrue(preserved.body().contains("Original body"));
    }

    @Test
    void deepReferencesAreRejectedConsistentlyAndRenamePreservesSourceOnFailure() throws Exception {
        assertNull(SkillLibrary.normalizeReferencePath("api/v2/checkout/errors/examples.md"));
        assertEquals("api/v2/checkout/examples.md",
                SkillLibrary.normalizeReferencePath("api/v2/checkout/examples.md"));

        SkillLibrary library = SkillLibrary.load(tempDir);
        assertTrue(library.saveUserSkill("ren-skill", "Rename test", "Body"));
        assertFalse(library.saveReference("ren-skill", "api/v2/checkout/errors/examples.md", "deep"));
        assertTrue(library.saveReference("ren-skill", "notes.md", "ORIGINAL_NOTES"));
        assertTrue(library.saveReference("ren-skill", "docs/setup.md", "SETUP"));

        // Renaming notes.md onto existing directory 'docs' must fail without deleting notes.md.
        assertFalse(library.renameReference("ren-skill", "notes.md", "docs", "NEW_NOTES"));
        assertEquals("ORIGINAL_NOTES", library.readReference("ren-skill", "notes.md").orElse(""));
        assertEquals("SETUP", library.readReference("ren-skill", "docs/setup.md").orElse(""));

        // Valid rename writes destination and deletes source.
        assertTrue(library.renameReference("ren-skill", "notes.md", "checklist.md", "UPDATED_NOTES"));
        assertTrue(library.readReference("ren-skill", "notes.md").isEmpty());
        assertEquals("UPDATED_NOTES", library.readReference("ren-skill", "checklist.md").orElse(""));
    }

    @Test
    void builtInSkillsDoNotHardcodeOwnNameForReadSkillFile() {
        SkillLibrary library = SkillLibrary.load(tempDir);
        for (Skill skill : library.all()) {
            if (skill.builtin()) {
                assertFalse(skill.body().contains("skill=\"" + skill.name() + "\""),
                        skill.name() + " should not hardcode its own name in read_skill_file guidance");
                String formatted = SkillLibrary.formatSkillContent(skill.withEnabled(true));
                assertTrue(formatted.contains("skill=\"" + skill.name() + "\""));
            }
        }
    }

    @Test
    void emptyFrontmatterReturnsEmptyAndLeadingIndentationIsPreserved() {
        assertTrue(SkillFrontmatter.parse("---\n---\nbody").isEmpty());
        assertTrue(SkillFrontmatter.parse("---\n...\nbody").isEmpty());

        String indented = """
                ---
                name: indent-skill
                description: Preserves indented code block
                ---

                    def x = 1
                    println x
                """;
        SkillFrontmatter.Parsed parsed = SkillFrontmatter.parse(indented).orElseThrow();
        assertTrue(parsed.body().startsWith("    def x = 1"));
        String roundTripped = SkillFrontmatter.format(parsed.name(), parsed.description(), parsed.body());
        assertTrue(SkillFrontmatter.parse(roundTripped).orElseThrow().body().startsWith("    def x = 1"));

        Skill skill = new Skill(parsed.name(), parsed.description(), parsed.body(), false, true, List.of(), null);
        assertTrue(SkillLibrary.formatSkillContent(skill).startsWith("    def x = 1"));
    }

    @Test
    void unknownTopLevelFrontmatterKeysArePreservedOnSave() throws Exception {
        Path skillDir = tempDir.resolve("meta-skill");
        Files.createDirectories(skillDir);
        Files.writeString(skillDir.resolve("SKILL.md"), """
                ---
                name: meta-skill
                description: Original description
                license: Apache-2.0
                compatibility: JMeter 5.6+
                allowed-tools: get_tree_state
                metadata:
                  owner: perf-team
                ---

                # Body
                Original body.
                """, StandardCharsets.UTF_8);

        SkillLibrary library = SkillLibrary.load(tempDir);
        assertTrue(library.saveUserSkill("meta-skill", "Updated description", "# Body\nUpdated body."));

        String saved = Files.readString(skillDir.resolve("SKILL.md"), StandardCharsets.UTF_8);
        SkillFrontmatter.Parsed parsed = SkillFrontmatter.parse(saved).orElseThrow();
        assertEquals("Updated description", parsed.description());
        assertEquals("Apache-2.0", parsed.extraFields().get("license"));
        assertEquals("JMeter 5.6+", parsed.extraFields().get("compatibility"));
        assertEquals("get_tree_state", parsed.extraFields().get("allowed-tools"));
        assertEquals(java.util.Map.of("owner", "perf-team"), parsed.extraFields().get("metadata"));
    }

    @Test
    void relativeDirOverrideAndNestedReferencesFolderDoNotCollide() throws Exception {
        Path rel = Path.of(".").toAbsolutePath().normalize().relativize(tempDir.toAbsolutePath().normalize());
        SkillLibrary library = SkillLibrary.load(rel);
        assertTrue(library.dir().isAbsolute());
        assertTrue(library.saveUserSkill("nest-skill", "Nested refs", "Body"));
        assertTrue(library.saveReference("nest-skill", "foo.md", "TOP_LEVEL"));
        assertTrue(library.saveReference("nest-skill", "references/foo.md", "NESTED"));

        Skill skill = SkillLibrary.load(rel).find("nest-skill").orElseThrow();
        assertEquals(List.of("foo.md", "references/foo.md"), skill.referenceFiles());
        assertEquals("TOP_LEVEL", library.readReferenceForEditor("nest-skill", "foo.md").orElse(""));
        assertEquals("NESTED", library.readReferenceForEditor("nest-skill", "references/foo.md").orElse(""));

        // Deleting nested references/foo.md must leave top-level foo.md untouched.
        assertTrue(library.deleteReference("nest-skill", "references/foo.md"));
        assertEquals("TOP_LEVEL", library.readReferenceForEditor("nest-skill", "foo.md").orElse(""));
        assertTrue(library.readReferenceForEditor("nest-skill", "references/foo.md").isEmpty());
    }

    @Test
    void emptySkillDirAllowsCreateAndExplicitMentionMatchesPickerBoundary() throws Exception {
        Path emptyDir = tempDir.resolve("empty-dir");
        Files.createDirectories(emptyDir);
        SkillLibrary library = SkillLibrary.load(tempDir);
        assertFalse(library.skillExistsOnDisk("empty-dir"));
        assertTrue(library.createUserSkill("empty-dir", "Now valid", "Body"));

        assertEquals(List.of("foo", "bar"),
                SkillLibrary.extractExplicitMentions("@skill:foo and prefix-@skill:bar email@skill:nope @skill:baz_qux"));
    }
}
