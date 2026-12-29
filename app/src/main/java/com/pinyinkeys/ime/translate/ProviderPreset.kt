package com.pinyinkeys.ime.translate

/**
 * Built-in non-Claude provider presets. Every preset uses the standard OpenAI-compatible
 * /chat/completions wire format so switching providers needs no extra client code.
 */
enum class ProviderPreset(
    val id: String,
    val displayName: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val keyPrefixHint: String?,
    val supportsStrictJsonSchema: Boolean,
    val sendReasoningEffortNone: Boolean,
) {
    DEEPSEEK_US(
        id = "deepseek_us",
        displayName = "DeepSeek-Flash (US / OpenRouter)",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        defaultModel = "deepseek/deepseek-chat",
        keyPrefixHint = "sk-or-",
        supportsStrictJsonSchema = true,
        sendReasoningEffortNone = true,
    ),
    OPENAI(
        id = "openai",
        displayName = "OpenAI (GPT-4.1 Nano)",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4.1-nano",
        keyPrefixHint = "sk-",
        supportsStrictJsonSchema = true,
        sendReasoningEffortNone = false,
    ),
    GEMINI(
        id = "gemini",
        displayName = "Google Gemini (2.5 Flash-Lite)",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        defaultModel = "gemini-2.5-flash-lite",
        keyPrefixHint = "AIza",
        supportsStrictJsonSchema = true,
        sendReasoningEffortNone = false,
    ),
    QWEN(
        id = "qwen",
        displayName = "Qwen Turbo (DashScope Intl)",
        defaultBaseUrl = "https://dashscope-intl.aliyuncs.com/compatible-mode/v1",
        defaultModel = "qwen-turbo",
        keyPrefixHint = "sk-",
        supportsStrictJsonSchema = false,
        sendReasoningEffortNone = false,
    ),
    DEEPSEEK_DIRECT(
        id = "deepseek_direct",
        displayName = "DeepSeek Direct",
        defaultBaseUrl = "https://api.deepseek.com/v1",
        defaultModel = "deepseek-flash",
        keyPrefixHint = "sk-",
        supportsStrictJsonSchema = false,
        sendReasoningEffortNone = true,
    ),
    CUSTOM(
        id = "custom",
        displayName = "Custom OpenAI-Compatible / Proxy",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4.1-nano",
        keyPrefixHint = null,
        supportsStrictJsonSchema = true,
        sendReasoningEffortNone = false,
    );

    companion object {
        val DEFAULT = DEEPSEEK_US
        fun byId(id: String?): ProviderPreset = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}
