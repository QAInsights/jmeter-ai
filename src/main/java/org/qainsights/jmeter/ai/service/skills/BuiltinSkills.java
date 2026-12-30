package org.qainsights.jmeter.ai.service.skills;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Curated built-in skills shipped inside the plugin JAR. Resource paths are
 * registered explicitly so loading works reliably in shaded JARs without
 * classpath directory scanning.
 */
final class BuiltinSkills {

    static final String RESOURCE_ROOT = "org/qainsights/jmeter/ai/skills/";

    private record Entry(String name, List<String> referenceFiles) {
    }

    private static final List<Entry> ENTRIES = List.of(
            new Entry("oauth2-token-refresh", List.of("groovy-refresh.md")),
            new Entry("load-profile-design", List.of("profiles.md")),
            new Entry("groovy-jsr223-best-practices", List.of("snippets.md")));

    private static final Logger log = LoggerFactory.getLogger(BuiltinSkills.class);

    private BuiltinSkills() {
    }

    static List<Skill> loadAll() {
        List<Skill> skills = new ArrayList<>();
        for (Entry entry : ENTRIES) {
            String path = RESOURCE_ROOT + entry.name() + "/SKILL.md";
            Optional<String> content = readResource(path);
            if (content.isEmpty()) {
                log.warn("Missing built-in skill resource: {}", path);
                continue;
            }
            Optional<SkillFrontmatter.Parsed> parsed = SkillFrontmatter.parse(content.get());
            if (parsed.isEmpty() || !entry.name().equals(parsed.get().name())) {
                log.warn("Invalid built-in skill frontmatter: {}", path);
                continue;
            }
            SkillFrontmatter.Parsed p = parsed.get();
            skills.add(new Skill(p.name(), p.description(), p.body(), true, true,
                    entry.referenceFiles(), null));
        }
        return Collections.unmodifiableList(skills);
    }

    static Optional<String> readReference(String skillName, String relativePath) {
        return readResource(RESOURCE_ROOT + skillName + "/references/" + relativePath);
    }

    private static Optional<String> readResource(String resourcePath) {
        ClassLoader loader = BuiltinSkills.class.getClassLoader();
        try (InputStream in = loader.getResourceAsStream(resourcePath)) {
            if (in == null) {
                return Optional.empty();
            }
            return Optional.of(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            log.warn("Could not read built-in skill resource {}", resourcePath, e);
            return Optional.empty();
        }
    }
}
