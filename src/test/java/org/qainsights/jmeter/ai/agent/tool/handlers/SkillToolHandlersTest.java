package org.qainsights.jmeter.ai.agent.tool.handlers;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.service.skills.SkillLibrary;

class SkillToolHandlersTest {

    @TempDir
    Path tempDir;

    @Test
    void loadSkillReturnsBodyAndReferenceListForEnabledSkill() {
        SkillLibrary library = SkillLibrary.load(tempDir);
        Tool tool = new LoadSkillHandler(library).tool();

        ToolResult ok = tool.execute(Map.of("name", "oauth2-token-refresh"));
        assertTrue(ok.isSuccess());
        assertTrue(ok.getData().contains("OAuth2 Token Refresh"));
        assertTrue(ok.getData().contains("groovy-refresh.md"));

        assertFalse(tool.execute(Map.of("name", "")).isSuccess());
        assertEquals(LoadSkillHandler.ERR_NOT_FOUND,
                tool.execute(Map.of("name", "does-not-exist")).getErrorCode());

        assertTrue(library.setEnabled("oauth2-token-refresh", false));
        assertEquals(LoadSkillHandler.ERR_DISABLED,
                tool.execute(Map.of("name", "oauth2-token-refresh")).getErrorCode());
    }

    @Test
    void readSkillFileReadsBundledReferenceAndBlocksTraversal() {
        SkillLibrary library = SkillLibrary.load(tempDir);
        Tool tool = new ReadSkillFileHandler(library).tool();

        ToolResult ok = tool.execute(Map.of("skill", "load-profile-design", "path", "profiles.md"));
        assertTrue(ok.isSuccess());
        assertTrue(ok.getData().contains("Smoke"));

        ToolResult prefixed = tool.execute(Map.of(
                "skill", "load-profile-design", "path", "references/profiles.md"));
        assertTrue(prefixed.isSuccess());
        assertEquals(ok.getData(), prefixed.getData());

        assertEquals(ReadSkillFileHandler.ERR_INVALID_ARGS,
                tool.execute(Map.of("skill", "load-profile-design", "path", "../SKILL.md")).getErrorCode());

        assertEquals(ReadSkillFileHandler.ERR_NOT_FOUND,
                tool.execute(Map.of("skill", "load-profile-design", "path", "missing.md")).getErrorCode());

        assertTrue(library.setEnabled("load-profile-design", false));
        assertEquals(ReadSkillFileHandler.ERR_DISABLED,
                tool.execute(Map.of("skill", "load-profile-design", "path", "profiles.md")).getErrorCode());
    }

    @Test
    void readSkillFileStripsReferencesPrefixOnlyOnce() {
        SkillLibrary library = SkillLibrary.load(tempDir);
        assertTrue(library.saveUserSkill("nested-skill", "Nested refs", "Body"));
        assertTrue(library.saveReference("nested-skill", "nested.md", "TOP"));
        assertTrue(library.saveReference("nested-skill", "references/nested.md", "INNER"));

        Tool tool = new ReadSkillFileHandler(library).tool();
        ToolResult res = tool.execute(Map.of(
                "skill", "nested-skill", "path", "references/references/nested.md"));
        assertTrue(res.isSuccess());
        assertEquals("INNER", res.getData());
    }
}
