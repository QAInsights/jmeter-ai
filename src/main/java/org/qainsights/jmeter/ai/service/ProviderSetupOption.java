package org.qainsights.jmeter.ai.service;

public enum ProviderSetupOption {
    FREE(
            "Feather Wand Free",
            "25 free messages/month, no key",
            "Try chat with 25 free messages/month (resets monthly) plus a Guided First Run demo. No key needed.",
            null,
            null,
            null),
    ANTHROPIC(
            "Anthropic Claude",
            "Chat and Agent Mode",
            "Connect Claude models for chat and Agent Mode.",
            "anthropic.api.key",
            "anthropic",
            "https://console.anthropic.com/settings/keys"),
    OPENAI(
            "OpenAI",
            "Chat and Agent Mode",
            "Connect GPT models for chat and Agent Mode.",
            "openai.api.key",
            "openai",
            "https://platform.openai.com/api-keys"),
    GEMINI(
            "Google Gemini",
            "Chat and Agent Mode, AI Studio key",
            "Connect Gemini models with an AI Studio key.",
            "google.api.key",
            "google",
            "https://aistudio.google.com/apikey"),
    DEEPSEEK(
            "DeepSeek",
            "Chat and Agent Mode",
            "Connect DeepSeek models through its OpenAI-compatible API.",
            "deepseek.api.key",
            "deepseek",
            "https://platform.deepseek.com/api_keys"),
    GROK(
            "Grok",
            "Chat and Agent Mode",
            "Connect xAI models through its OpenAI-compatible API.",
            "grok.api.key",
            null,
            "https://console.x.ai"),
    META_MUSE(
            "Meta Muse",
            "Chat and Agent Mode",
            "Connect Muse Spark through its OpenAI-compatible API.",
            "meta.api.key",
            null,
            null),
    OPENROUTER(
            "OpenRouter",
            "Chat and Agent Mode, 300+ models",
            "One key for hundreds of tool-capable models from every major lab.",
            "openrouter.api.key",
            null,
            "https://openrouter.ai/settings/keys"),
    OPENCODE(
            "OpenCode",
            "Chat and Agent Mode, free models, no key",
            "Use OpenCode's free models, or any provider you've signed into in OpenCode.",
            null,
            null,
            "https://opencode.ai"),
    CODEX(
            "ChatGPT / Codex",
            "Chat and Agent Mode via Codex CLI",
            "Use your ChatGPT subscription through the locally installed Codex CLI.",
            null,
            null,
            null),
    CLAUDE_CODE(
            "Claude Code",
            "Chat and Agent Mode via Claude CLI",
            "Use your Claude subscription through the locally installed Claude Code CLI.",
            null,
            null,
            null),
    OLLAMA(
            "Ollama",
            "Local models, no API key",
            "Run models locally with no API key.",
            null,
            "ollama",
            null),
    SMART_ROUTING(
            "Smart routing",
            "Off",
            "Choose how Agent Mode selects a focused tool set.",
            null,
            null,
            null),
    APPLE_ON_DEVICE(
            "Apple on-device",
            "No key, runs on this Mac",
            "Use Apple Intelligence locally on this Mac.",
            null,
            null,
            null);

    private final String displayName;
    private final String listHint;
    private final String description;
    private final String keyProperty;
    private final String serviceType;
    private final String consoleUrl;

    ProviderSetupOption(
            String displayName,
            String listHint,
            String description,
            String keyProperty,
            String serviceType,
            String consoleUrl) {
        this.displayName = displayName;
        this.listHint = listHint;
        this.description = description;
        this.keyProperty = keyProperty;
        this.serviceType = serviceType;
        this.consoleUrl = consoleUrl;
    }

    public String displayName() {
        return displayName;
    }

    public String listHint() {
        return listHint;
    }

    public String description() {
        return description;
    }

    public String keyProperty() {
        return keyProperty;
    }

    public String serviceType() {
        return serviceType;
    }

    public String consoleUrl() {
        return consoleUrl;
    }

    public boolean requiresKey() {
        return keyProperty != null;
    }

    public boolean isChatProvider() {
        return this != SMART_ROUTING && this != APPLE_ON_DEVICE;
    }
}
