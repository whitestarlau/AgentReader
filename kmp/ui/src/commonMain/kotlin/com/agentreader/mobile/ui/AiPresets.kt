package com.agentreader.mobile.ui

/**
 * The endpoints the Electron build ships with, so a new user only has to paste a key.
 *
 * The desktop app keeps a `models.json` with these as built-ins (`packages/ai/src/config/builtin.ts`);
 * the KMP build has a single `aiBaseUrl` string instead, which used to mean typing
 * `https://api.openai.com/v1` from memory. These presets restore the old behaviour: pick a provider,
 * the address and API flavour are filled in, and the model list is one tap away.
 */
data class AiProviderPreset(
    val id: String,
    val name: String,
    val baseUrl: String,
    /** `openai` (OpenAI-compatible) or `anthropic`. */
    val api: String,
    /** Most useful first; the first one becomes the default model when none is set. */
    val models: List<String>,
    /** Where users usually keep the key, shown as a hint. */
    val keyEnv: String,
)

val AiProviderPresets: List<AiProviderPreset> = listOf(
    AiProviderPreset(
        id = "openai",
        name = "OpenAI",
        baseUrl = "https://api.openai.com/v1",
        api = "openai",
        models = listOf(
            "gpt-5.1", "gpt-5", "gpt-5-mini", "gpt-4.1", "gpt-4.1-mini",
            "gpt-4o", "gpt-4o-mini", "o4-mini", "o3",
        ),
        keyEnv = "OPENAI_API_KEY",
    ),
    AiProviderPreset(
        id = "anthropic",
        name = "Anthropic",
        baseUrl = "https://api.anthropic.com/v1",
        api = "anthropic",
        models = listOf(
            "claude-opus-4-7", "claude-opus-4-6", "claude-sonnet-4-6",
            "claude-sonnet-4-5", "claude-haiku-4-5",
        ),
        keyEnv = "ANTHROPIC_API_KEY",
    ),
    AiProviderPreset(
        id = "deepseek",
        name = "DeepSeek",
        baseUrl = "https://api.deepseek.com/v1",
        api = "openai",
        models = listOf("deepseek-chat", "deepseek-reasoner"),
        keyEnv = "DEEPSEEK_API_KEY",
    ),
    AiProviderPreset(
        id = "opencode",
        name = "OpenCode Zen",
        baseUrl = "https://opencode.ai/zen/v1",
        api = "openai",
        // Fallback for when /models cannot be reached; the settings page prefers the live list.
        models = listOf(
            "claude-sonnet-4-6", "claude-opus-4-7", "claude-haiku-4-5", "gpt-5.1",
            "gpt-5", "gemini-3.5-flash", "glm-5.3", "deepseek-v4-pro",
            "grok-4.7", "kimi-k3", "minimax-m3", "qwen3.8-max",
        ),
        keyEnv = "OPENCODE_API_KEY",
    ),
    AiProviderPreset(
        id = "opencode-go",
        name = "OpenCode Go",
        baseUrl = "https://opencode.ai/zen/go/v1",
        api = "openai",
        // Fallback only — OpenCode Go serves 30+ chat models at /models, see fetchModelIds.
        models = listOf(
            "deepseek-v4.1-flash", "deepseek-v4-pro", "glm-5.3", "grok-4.7",
            "kimi-k3", "mimo-v2.6-flash", "mimo-v2.6-pro", "minimax-m3",
            "qwen3.8-max", "qwen3.8-flash", "claude-haiku-5-5", "gpt-5.6-luna",
        ),
        keyEnv = "OPENCODE_API_KEY",
    ),
)

/** The preset with this id, e.g. from the Electron build's `model: "opencode-go/mimo-v2.6-flash"`. */
fun providerPresetById(id: String): AiProviderPreset? =
    AiProviderPresets.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) }

/** The preset a configured address belongs to, or null for a hand-typed endpoint. */
fun matchProviderPreset(baseUrl: String): AiProviderPreset? {
    val normalised = baseUrl.trim().trimEnd('/').lowercase()
    if (normalised.isEmpty()) return null
    return AiProviderPresets.firstOrNull { it.baseUrl.trimEnd('/').lowercase() == normalised }
}

/**
 * The URL a message will actually be posted to. Showing this under the address field is what turns
 * "fill in a base URL" into something a user can check at a glance — `/v1` twice or a missing `/v1`
 * are the two mistakes this line makes obvious.
 */
fun aiChatEndpoint(baseUrl: String, api: String): String {
    val base = baseUrl.trim().trimEnd('/')
    if (base.isEmpty()) return ""
    val path = if (api.equals("anthropic", ignoreCase = true)) "/messages" else "/chat/completions"
    return base + path
}

/** A web-search backend: DuckDuckGo needs no key, the rest do. */
data class SearchBackendPreset(
    val id: String,
    val name: String,
    val needsKey: Boolean,
    val hint: String,
)

val SearchBackendPresets: List<SearchBackendPreset> = listOf(
    SearchBackendPreset("duckduckgo", "DuckDuckGo", needsKey = false, hint = "免 Key，开箱可用"),
    SearchBackendPreset("tavily", "Tavily", needsKey = true, hint = "专为 AI 的搜索，免费额度够用"),
    SearchBackendPreset("brave", "Brave", needsKey = true, hint = "独立索引，需要订阅 Key"),
    SearchBackendPreset("exa", "Exa", needsKey = true, hint = "语义搜索，适合找资料"),
)

/** The backend entry matching a stored id, or null for a hand-typed one. */
fun matchSearchBackend(id: String): SearchBackendPreset? {
    val normalised = id.trim().lowercase()
    if (normalised.isEmpty()) return null
    return SearchBackendPresets.firstOrNull { it.id == normalised }
}

/**
 * The environment variable a desktop build should consult for a given endpoint, so a user who
 * already exports `OPENAI_API_KEY` has nothing to fill in. Mirrors the Electron app's `apiKeyEnv`.
 */
fun providerKeyEnv(baseUrl: String, api: String): String =
    matchProviderPreset(baseUrl)?.keyEnv
        ?: if (api.equals("anthropic", ignoreCase = true)) "ANTHROPIC_API_KEY" else "OPENAI_API_KEY"

/** The environment variable a search backend reads, or null when it needs no key. */
fun searchKeyEnv(backend: String): String? = when (backend.trim().lowercase()) {
    "tavily" -> "TAVILY_API_KEY"
    "brave" -> "BRAVE_API_KEY"
    "exa" -> "EXA_API_KEY"
    else -> null
}
