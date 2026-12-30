package org.qainsights.jmeter.ai.agent.tool.handlers;

import java.util.Map;
import java.util.Optional;

import org.qainsights.jmeter.ai.agent.tool.ParamType;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolParameter;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.ToolSpec;
import org.qainsights.jmeter.ai.service.skills.Skill;
import org.qainsights.jmeter.ai.service.skills.SkillLibrary;

/**
 * The {@code read_skill_file} agent tool. Reads a bundled read-only reference
 * file from an enabled skill's {@code references/} directory, rejecting path
 * traversal and symlinks that escape that directory.
 */
public final class ReadSkillFileHandler {

    public static final String READ_SKILL_FILE = "read_skill_file";
    public static final String ERR_INVALID_ARGS = "invalid_arguments";
    public static final String ERR_NOT_FOUND = "skill_file_not_found";
    public static final String ERR_DISABLED = "skill_disabled";

    private final SkillLibrary library;

    public ReadSkillFileHandler(SkillLibrary library) {
        if (library == null) {
            throw new IllegalArgumentException("library must not be null");
        }
        this.library = library;
    }

    public Tool tool() {
        ToolSpec spec = ToolSpec.builder(READ_SKILL_FILE)
                .description("Reads a read-only reference file bundled with an enabled skill. "
                        + "Only files listed by load_skill under that skill's references/ folder can be read.")
                .addParameter(ToolParameter.builder("skill", ParamType.STRING)
                        .description("Exact skill name.")
                        .required(true)
                        .build())
                .addParameter(ToolParameter.builder("path", ParamType.STRING)
                        .description("Relative path inside the skill's references/ folder "
                                + "(e.g. 'groovy-refresh.md' or 'references/groovy-refresh.md').")
                        .required(true)
                        .build())
                .build();

        return new Tool() {
            @Override
            public ToolSpec getSpec() {
                return spec;
            }

            @Override
            public ToolResult execute(Map<String, Object> arguments) {
                return handle(arguments);
            }
        };
    }

    private ToolResult handle(Map<String, Object> args) {
        Object rawSkill = args == null ? null : args.get("skill");
        Object rawPath = args == null ? null : args.get("path");
        String skillName = rawSkill == null ? "" : String.valueOf(rawSkill).trim();
        String path = rawPath == null ? "" : String.valueOf(rawPath).trim();
        if (skillName.isEmpty() || path.isEmpty()) {
            return ToolResult.error(ERR_INVALID_ARGS, "Parameters 'skill' and 'path' are required.");
        }
        String normalized = SkillLibrary.normalizeReferencePath(path);
        if (normalized == null) {
            return ToolResult.error(ERR_INVALID_ARGS,
                    "Invalid reference path '" + path + "'. Path must stay inside the skill's references/ folder.");
        }
        Optional<Skill> skillOpt = library.find(skillName);
        if (skillOpt.isEmpty()) {
            return ToolResult.error(ERR_NOT_FOUND, "No skill found with name '" + skillName + "'.");
        }
        if (!skillOpt.get().enabled()) {
            return ToolResult.error(ERR_DISABLED, "Skill '" + skillName + "' is currently disabled.");
        }
        Optional<String> content = library.readReference(skillName, normalized);
        if (content.isEmpty()) {
            return ToolResult.error(ERR_NOT_FOUND,
                    "Reference file '" + normalized + "' not found in skill '" + skillName + "'.");
        }
        return ToolResult.ok(content.get());
    }
}
