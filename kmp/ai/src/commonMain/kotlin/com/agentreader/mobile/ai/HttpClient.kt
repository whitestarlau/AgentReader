package com.agentreader.mobile.ai

import io.ktor.client.HttpClient

internal expect fun createChatHttpClient(): HttpClient

/** The provider for [config]; the only factory the UI needs. */
fun createChatProvider(config: AiConfig): ChatProvider = when (config.api.lowercase()) {
    "anthropic" -> AnthropicProvider(createChatHttpClient(), config)
    else -> OpenAiProvider(createChatHttpClient(), config)
}
