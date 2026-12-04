package com.agentreader.mobile.tts

/**
 * Builds the online engine and its cache, so hosts do not have to know about HTTP clients.
 *
 * Returning null when nothing is configured keeps the "no engine available" path honest: the chain
 * then contains only the device voice, and `online-only` says so instead of timing out.
 */
fun createOpenAiTtsEngine(
    config: () -> OpenAiTtsConfig,
    cacheDirectory: String,
    maxCacheBytes: Long = AudioCache.DEFAULT_MAX_BYTES,
): TtsEngine {
    val client = createTtsHttpClient()
    return OpenAiTtsEngine(
        config = config,
        client = client,
        cache = AudioCache(cacheDirectory, maxCacheBytes),
    )
}

/** The platform HTTP client for speech synthesis (OkHttp on Android/JVM, Darwin on iOS). */
internal expect fun createTtsHttpClient(): io.ktor.client.HttpClient
