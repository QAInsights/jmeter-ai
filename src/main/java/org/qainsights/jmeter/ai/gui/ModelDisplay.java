package org.qainsights.jmeter.ai.gui;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.qainsights.jmeter.ai.service.StarterAiService;

/**
 * Pure display-name utilities for prefixed model ids: splits a raw id into
 * bare id and provider ({@code "openai:gpt-4o" -> ["gpt-4o", "OpenAI"]}),
 * derives human-friendly titles ({@code "deepseek:deepseek-flash" -> "DeepSeek Flash"}),
 * and formats standard labels. Model routing always keys off the original id.
 */
final class ModelDisplay {

    /** Prefix-to-provider display names, ordered longest-first for matching. */
    private static final String[][] PROVIDERS = {
        { "openrouter:", "OpenRouter" },
        { "openai:", "OpenAI" },
        { "ollama:", "Ollama" },
        { "deepseek:", "DeepSeek" },
        { "google:", "Google" },
        { "grok:", "Grok" },
        { "meta:", "Meta" },
        { "bedrock:", "AWS Bedrock" },
        { "apple:", "Apple" },
        { "codex:", "ChatGPT / Codex" },
        { "claude-code:", "Claude Code" },
        { "opencode:", "OpenCode" },
    };

    private static final Map<String, String> SPECIAL_TOKENS = Map.ofEntries(
            Map.entry("deepseek", "DeepSeek"),
            Map.entry("gpt", "GPT"),
            Map.entry("claude", "Claude"),
            Map.entry("gemini", "Gemini"),
            Map.entry("grok", "Grok"),
            Map.entry("llama", "Llama"),
            Map.entry("qwen", "Qwen"),
            Map.entry("mistral", "Mistral"),
            Map.entry("mixtral", "Mixtral"),
            Map.entry("codex", "Codex"),
            Map.entry("tts", "TTS"),
            Map.entry("o1", "o1"),
            Map.entry("o3", "o3"),
            Map.entry("o4", "o4"));

    /** Unprefixed model ids route to Claude (see CommandDispatcher). */
    private static final String DEFAULT_PROVIDER = "Anthropic";
    private static final Pattern SNAPSHOT_DATE = Pattern.compile("-(\\d{4})-?(\\d{2})-?(\\d{2})$");

    private ModelDisplay() {
    }

    /**
     * Splits a raw model id into bare model id and provider, e.g.
     * {@code "openai:gpt-4o" -> ["gpt-4o", "OpenAI"]} and
     * {@code "claude-sonnet" -> ["claude-sonnet", "Anthropic"]}.
     */
    static String[] parse(String modelId) {
        if (StarterAiService.MODEL_ID.equals(modelId)) {
            return new String[] { "Feather Wand Free", "Feather Wand" };
        }
        if (modelId == null || modelId.isEmpty()) {
            return new String[] { "Loading available models\u2026", "" };
        }
        for (String[] entry : PROVIDERS) {
            if (modelId.startsWith(entry[0])) {
                return new String[] {
                    modelId.substring(entry[0].length()),
                    entry[1],
                };
            }
        }
        return new String[] { modelId, DEFAULT_PROVIDER };
    }

    /**
     * Converts a raw model id into a readable display name, e.g.
     * {@code "deepseek:deepseek-flash" -> "DeepSeek Flash"},
     * {@code "deepseek:deepseek-v4-pro" -> "DeepSeek V4 Pro"},
     * {@code "openai:gpt-5.1" -> "GPT-5.1"},
     * {@code "claude-sonnet-4-6" -> "Claude Sonnet 4.6"}.
     */
    static String friendlyName(String modelId) {
        if (StarterAiService.MODEL_ID.equals(modelId)) {
            return "Feather Wand Free";
        }
        if (modelId == null || modelId.isEmpty()) {
            return "Loading available models\u2026";
        }
        String[] parsed = parse(modelId);
        String bare = parsed[0];
        int slash = bare.lastIndexOf('/');
        String core = slash >= 0 && slash < bare.length() - 1 ? bare.substring(slash + 1) : bare;
        if ("AWS Bedrock".equals(parsed[1])) {
            core = core.replaceFirst("-v\\d+(?::\\d+)?$", "");
        }
        core = core.replaceFirst("^[a-z]+\\.(?=[a-z])", "");
        String snapshot = "";
        Matcher snapshotDate = SNAPSHOT_DATE.matcher(core);
        if (snapshotDate.find()) {
            snapshot = " (" + snapshotDate.group(1) + "-" + snapshotDate.group(2)
                    + "-" + snapshotDate.group(3) + ")";
            core = core.substring(0, snapshotDate.start());
        }
        int colon = core.indexOf(':');
        String suffix = "";
        if (colon > 0) {
            suffix = " (" + core.substring(colon + 1) + ")";
            core = core.substring(0, colon);
        }
        String[] tokens = core.split("[-_]+");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < tokens.length; i++) {
            String raw = tokens[i];
            if (raw.isEmpty()) {
                continue;
            }
            String formatted = formatToken(raw);
            if (out.length() > 0) {
                String prev = tokens[i - 1].toLowerCase(Locale.ROOT);
                if ("gpt".equals(prev) && Character.isDigit(raw.charAt(0))) {
                    out.append('-');
                } else if (isShortNumber(prev) && isShortNumber(raw)) {
                    out.append('.');
                } else {
                    out.append(' ');
                }
            }
            out.append(formatted);
        }
        return out.isEmpty() ? bare : out.append(suffix).append(snapshot).toString();
    }

    /** The standard one-line label: {@code "gpt-4o  ·  OpenAI"}. */
    static String formatLabel(String modelId) {
        String[] parts = parse(modelId);
        return parts[1].isEmpty() ? parts[0] : parts[0] + "  ·  " + parts[1];
    }

    private static String formatToken(String token) {
        String lower = token.toLowerCase(Locale.ROOT);
        String special = SPECIAL_TOKENS.get(lower);
        if (special != null) {
            return special;
        }
        if (lower.length() >= 2 && lower.charAt(0) == 'v' && Character.isDigit(lower.charAt(1))) {
            return "V" + lower.substring(1);
        }
        if (Character.isDigit(lower.charAt(0))) {
            return lower;
        }
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    private static boolean isShortNumber(String token) {
        if (token.isEmpty() || token.length() > 2) {
            return false;
        }
        for (int i = 0; i < token.length(); i++) {
            if (!Character.isDigit(token.charAt(i))) {
                return false;
            }
        }
        return true;
    }
}
