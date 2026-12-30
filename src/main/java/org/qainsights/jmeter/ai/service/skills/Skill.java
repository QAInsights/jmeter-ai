package org.qainsights.jmeter.ai.service.skills;

import java.nio.file.Path;
import java.util.List;

/**
 * A reusable Agent Mode skill loaded from a {@code SKILL.md} file (either
 * bundled with the plugin or user-owned under {@code ~/.jmeter-ai/skills/}).
 */
public record Skill(
        String name,
        String description,
        String body,
        boolean builtin,
        boolean enabled,
        List<String> referenceFiles,
        Path directory) {

    public Skill {
        referenceFiles = referenceFiles == null ? List.of() : List.copyOf(referenceFiles);
    }

    /** Single-line description suitable for picker rows and summary lists. */
    public String preview() {
        if (description == null || description.isBlank()) {
            return "";
        }
        String collapsed = description.replaceAll("\\s+", " ").trim();
        return collapsed.length() <= SkillLibrary.MAX_CATALOG_DESC_CHARS
                ? collapsed
                : collapsed.substring(0, SkillLibrary.MAX_CATALOG_DESC_CHARS - 1).stripTrailing() + "\u2026";
    }

    /** Returns a copy of this skill with the given enabled flag. */
    public Skill withEnabled(boolean enabled) {
        return new Skill(name, description, body, builtin, enabled, referenceFiles, directory);
    }
}
