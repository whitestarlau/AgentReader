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

/**
 * Edge 朗读（微软 read-aloud 端点）：免费、免 Key，中文音色比多数系统语音自然。
 *
 * 它把句子发到微软的服务器，所以设置里给了开关；关掉之后这条链里就只剩本机和付费引擎。
 */
fun createEdgeTtsEngine(
    config: () -> EdgeTtsConfig,
    cacheDirectory: String,
    maxCacheBytes: Long = AudioCache.DEFAULT_MAX_BYTES,
): TtsEngine = EdgeTtsEngine(
    config = config,
    client = createTtsHttpClient(),
    cache = AudioCache(cacheDirectory, maxCacheBytes),
)

/** The platform HTTP client for speech synthesis (OkHttp on Android/JVM, Darwin on iOS). */
internal expect fun createTtsHttpClient(): io.ktor.client.HttpClient
