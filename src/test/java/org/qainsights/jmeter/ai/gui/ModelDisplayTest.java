package org.qainsights.jmeter.ai.gui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Unit tests for {@link ModelDisplay}: prefix parsing (incl. the Anthropic
 * default and the loading placeholder) and the standard label format.
 */
class ModelDisplayTest {

    @Test
    void parsesPrefixedModels() {
        assertArrayEquals(new String[] { "gpt-4o", "OpenAI" },
            ModelDisplay.parse("openai:gpt-4o"));
        assertArrayEquals(new String[] { "llama3.1", "Ollama" },
            ModelDisplay.parse("ollama:llama3.1"));
        assertArrayEquals(new String[] { "deepseek-chat", "DeepSeek" },
            ModelDisplay.parse("deepseek:deepseek-chat"));
        assertArrayEquals(new String[] { "gemini-2.5-flash", "Google" },
            ModelDisplay.parse("google:gemini-2.5-flash"));
        assertArrayEquals(new String[] { "grok-2", "Grok" },
            ModelDisplay.parse("grok:grok-2"));
        assertArrayEquals(new String[] { "qwen/qwen3.8-flash:free", "OpenRouter" },
            ModelDisplay.parse("openrouter:qwen/qwen3.8-flash:free"));
        assertArrayEquals(new String[] { "llama-3", "Meta" },
            ModelDisplay.parse("meta:llama-3"));
        assertArrayEquals(new String[] { "claude-3-7", "AWS Bedrock" },
            ModelDisplay.parse("bedrock:claude-3-7"));
        assertArrayEquals(new String[] { "on-device", "Apple" },
            ModelDisplay.parse("apple:on-device"));
        assertArrayEquals(new String[] { "opencode/big-pickle", "OpenCode" },
            ModelDisplay.parse("opencode:opencode/big-pickle"));
    }

    @Test
    void unprefixedModelsDefaultToAnthropic() {
        assertArrayEquals(new String[] { "claude-sonnet-4", "Anthropic" },
            ModelDisplay.parse("claude-sonnet-4"));
    }

    @Test
    void nullAndEmptyModelsShowLoadingPlaceholder() {
        assertArrayEquals(new String[] { "Loading available models\u2026", "" },
            ModelDisplay.parse(null));
        assertArrayEquals(new String[] { "Loading available models\u2026", "" },
            ModelDisplay.parse(""));
    }

    @Test
    void formatLabelJoinsNameAndProvider() {
        assertEquals("gpt-4o  ·  OpenAI", ModelDisplay.formatLabel("openai:gpt-4o"));
        assertEquals("on-device  ·  Apple", ModelDisplay.formatLabel("apple:on-device"));
        assertEquals("opencode/big-pickle  ·  OpenCode",
            ModelDisplay.formatLabel("opencode:opencode/big-pickle"));
        assertEquals("claude-sonnet-4  ·  Anthropic", ModelDisplay.formatLabel("claude-sonnet-4"));
    }

    @Test
    void formatLabelFallsBackToNameOnly() {
        assertEquals("Loading available models\u2026", ModelDisplay.formatLabel(null));
    }

    @Test
    void friendlyNameHumanisesRawModelIds() {
        assertEquals("DeepSeek Flash", ModelDisplay.friendlyName("deepseek:deepseek-flash"));
        assertEquals("DeepSeek V4 Pro", ModelDisplay.friendlyName("deepseek:deepseek-v4-pro"));
        assertEquals("GPT-5.1", ModelDisplay.friendlyName("openai:gpt-5.1"));
        assertEquals("GPT-4o", ModelDisplay.friendlyName("openai:gpt-4o"));
        assertEquals("Claude Sonnet 4.6", ModelDisplay.friendlyName("claude-sonnet-4-6"));
        assertEquals("Gemini 2.5 Flash", ModelDisplay.friendlyName("google:gemini-2.5-flash"));
        assertEquals("GPT-4 0613", ModelDisplay.friendlyName("openai:gpt-4-0613"));
        assertEquals("Claude Opus 4.8 (2025-11-01)",
                ModelDisplay.friendlyName("claude-opus-4-8-20251101"));
        assertEquals("GPT-4o (2024-08-06)",
                ModelDisplay.friendlyName("openai:gpt-4o-2024-08-06"));
        assertEquals("Claude Opus 4.6",
                ModelDisplay.friendlyName("bedrock:anthropic.claude-opus-4-6-v1:0"));
        assertEquals("Llama3 (8b)", ModelDisplay.friendlyName("ollama:llama3:8b"));
        assertEquals("Feather Wand Free",
                ModelDisplay.friendlyName(org.qainsights.jmeter.ai.service.StarterAiService.MODEL_ID));
    }
}
