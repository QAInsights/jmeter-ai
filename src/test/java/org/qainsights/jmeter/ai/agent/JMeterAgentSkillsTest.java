package org.qainsights.jmeter.ai.agent;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.qainsights.jmeter.ai.agent.loop.AssistantTurn;
import org.qainsights.jmeter.ai.agent.loop.ChatModel;
import org.qainsights.jmeter.ai.agent.loop.ToolOutcome;
import org.qainsights.jmeter.ai.agent.tool.Tool;
import org.qainsights.jmeter.ai.agent.tool.ToolRegistry;
import org.qainsights.jmeter.ai.agent.tool.ToolResult;
import org.qainsights.jmeter.ai.agent.tool.ToolSpec;
import org.qainsights.jmeter.ai.agent.tool.handlers.LoadSkillHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ReadSkillFileHandler;
import org.qainsights.jmeter.ai.agent.tool.handlers.ReadToolHandlers;
import org.qainsights.jmeter.ai.service.skills.Skill;
import org.qainsights.jmeter.ai.service.skills.SkillLibrary;

class JMeterAgentSkillsTest {

    @TempDir
    Path tempDir;

    private String previousSkillsDir;

    @BeforeEach
    void setUp() {
        previousSkillsDir = System.getProperty(SkillLibrary.PATH_PROPERTY);
        System.setProperty(SkillLibrary.PATH_PROPERTY, tempDir.toString());
    }

    @AfterEach
    void tearDown() {
        if (previousSkillsDir == null) {
            System.clearProperty(SkillLibrary.PATH_PROPERTY);
        } else {
            System.setProperty(SkillLibrary.PATH_PROPERTY, previousSkillsDir);
        }
    }

    @Test
    void catalogAndSkillToolsArePresentWhenEnabledAndAbsentWhenAllDisabled() {
        AtomicReference<String> capturedPrompt = new AtomicReference<>();
        AtomicReference<List<ToolSpec>> capturedSpecs = new AtomicReference<>();
        JMeterAgent agent = new JMeterAgent(capturingFactory(capturedPrompt, capturedSpecs), 2, null,
                msg -> AgentRequestRouter.Decision.focused(
                        AgentRequestRouter.Route.INSPECT_EXPLAIN, Map.of("inspect_explain", 0.99), 0.99),
                sinks -> minimalReadRegistry());

        agent.run("inspect the plan", List.of(), null);
        List<String> enabledTools = capturedSpecs.get().stream().map(ToolSpec::getName).toList();
        assertTrue(enabledTools.contains(LoadSkillHandler.LOAD_SKILL));
        assertTrue(enabledTools.contains(ReadSkillFileHandler.READ_SKILL_FILE));
        assertTrue(capturedPrompt.get().contains("Available skills"));
        assertTrue(capturedPrompt.get().contains("oauth2-token-refresh"));

        SkillLibrary lib = SkillLibrary.load(tempDir);
        for (Skill skill : lib.all()) {
            assertTrue(lib.setEnabled(skill.name(), false));
        }

        agent.run("inspect the plan", List.of(), null);
        List<String> disabledTools = capturedSpecs.get().stream().map(ToolSpec::getName).toList();
        assertFalse(disabledTools.contains(LoadSkillHandler.LOAD_SKILL));
        assertFalse(disabledTools.contains(ReadSkillFileHandler.READ_SKILL_FILE));
        assertFalse(capturedPrompt.get().contains("Available skills"));
    }

    @Test
    void explicitSkillMentionPreloadsSkillBodyIntoSystemPrompt() {
        SkillLibrary lib = SkillLibrary.load(tempDir);
        assertTrue(lib.saveUserSkill("custom-playbook", "My custom playbook", "SPECIAL_SENTINEL_RULE_42"));

        AtomicReference<String> capturedPrompt = new AtomicReference<>();
        AtomicReference<List<ToolSpec>> capturedSpecs = new AtomicReference<>();
        JMeterAgent agent = new JMeterAgent(capturingFactory(capturedPrompt, capturedSpecs), 2, null,
                null, sinks -> minimalReadRegistry());

        agent.run("Please apply @skill:custom-playbook to this test plan", List.of(), null);
        assertTrue(capturedPrompt.get().contains("Explicitly requested skill `custom-playbook`"));
        assertTrue(capturedPrompt.get().contains("SPECIAL_SENTINEL_RULE_42"));
    }

    private static AgentChatModelFactory capturingFactory(AtomicReference<String> promptSink,
                                                          AtomicReference<List<ToolSpec>> specsSink) {
        return (specs, systemPrompt, priorTurns) -> {
            promptSink.set(systemPrompt);
            specsSink.set(new ArrayList<>(specs));
            return new ChatModel() {
                @Override
                public AssistantTurn start(String userMessage) {
                    return new AssistantTurn("done", List.of());
                }

                @Override
                public AssistantTurn next(List<ToolOutcome> toolOutcomes) {
                    return new AssistantTurn("done", List.of());
                }
            };
        };
    }

    private static ToolRegistry minimalReadRegistry() {
        ToolRegistry registry = new ToolRegistry();
        for (String name : List.of(
                ReadToolHandlers.GET_TREE_STATE,
                ReadToolHandlers.GET_ELEMENT_CONFIG,
                ReadToolHandlers.GET_ELEMENT_CHILDREN,
                ReadToolHandlers.GET_ELEMENT_SCHEMA,
                ReadToolHandlers.LIST_JAVA_SAMPLER_CLIENTS,
                ReadToolHandlers.GET_VARIABLE_DEPENDENCIES)) {
            registry.register(stubTool(name));
        }
        return registry;
    }

    private static Tool stubTool(String name) {
        ToolSpec spec = ToolSpec.builder(name).description("stub " + name).build();
        return new Tool() {
            @Override
            public ToolSpec getSpec() {
                return spec;
            }

            @Override
            public ToolResult execute(Map<String, Object> arguments) {
                return ToolResult.ok("ok");
            }
        };
    }
}
