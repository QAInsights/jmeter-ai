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
 * The {@code load_skill} agent tool. Returns the full markdown body (plus any
 * bundled reference filenames) of an enabled skill on demand so routine turns
 * keep only the compact skill catalog in the system prompt.
 */
public final class LoadSkillHandler {

    public static final String LOAD_SKILL = "load_skill";
    public static final String ERR_INVALID_NAME = "invalid_skill_name";
    public static final String ERR_NOT_FOUND = "skill_not_found";
    public static final String ERR_DISABLED = "skill_disabled";

    private final SkillLibrary library;

    public LoadSkillHandler(SkillLibrary library) {
        if (library == null) {
            throw new IllegalArgumentException("library must not be null");
        }
        this.library = library;
    }

    public Tool tool() {
        ToolSpec spec = ToolSpec.builder(LOAD_SKILL)
                .description("Loads the full instructions for an available skill by its exact name. "
                        + "Call this when a skill listed in the system prompt catalog matches the user's task.")
                .addParameter(ToolParameter.builder("name", ParamType.STRING)
                        .description("Exact skill name from the available skills catalog.")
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
        Object rawName = args == null ? null : args.get("name");
        String name = rawName == null ? "" : String.valueOf(rawName).trim();
        if (name.isEmpty()) {
            return ToolResult.error(ERR_INVALID_NAME, "Parameter 'name' must not be empty.");
        }
        Optional<Skill> found = library.find(name);
        if (found.isEmpty()) {
            return ToolResult.error(ERR_NOT_FOUND, "No skill found with name '" + name + "'.");
        }
        Skill skill = found.get();
        if (!skill.enabled()) {
            return ToolResult.error(ERR_DISABLED, "Skill '" + name + "' is currently disabled.");
        }
        return ToolResult.ok(SkillLibrary.formatSkillContent(skill));
    }
}
