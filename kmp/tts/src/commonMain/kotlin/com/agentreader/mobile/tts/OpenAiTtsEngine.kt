package com.agentreader.mobile.tts

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.readBuffer
import kotlinx.io.readByteArray
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Endpoint settings for an OpenAI-compatible speech API. */
data class OpenAiTtsConfig(
    /** Base URL up to and including `/v1`, e.g. `https://api.openai.com/v1`. */
    val baseUrl: String,
    val apiKey: String,
    /** `tts-1`, `tts-1-hd`, or whatever the compatible server offers. */
    val model: String = "tts-1",
    /** `alloy`, `echo`, `fable`, `onyx`, `nova`, `shimmer`. */
    val voice: String = "alloy",
    /** WAV keeps every platform's playback path dependency-free. */
    val format: String = "wav",
) {
    val isConfigured: Boolean get() = baseUrl.isNotBlank() && apiKey.isNotBlank()
}

/**
 * Speech through an OpenAI-compatible `/audio/speech` endpoint.
 *
 * One sentence per request: the controller already speaks sentence by sentence, and asking for the
 * whole page at once would make the first sound arrive seconds late. Results are cached by content,
 * so re-reading a page costs nothing.
 */
class OpenAiTtsEngine(
    private val config: () -> OpenAiTtsConfig,
    private val client: HttpClient,
    private val cache: AudioCache,
    private val player: AudioSink = AudioPlayer(),
) : TtsEngine {

    override val id: String = "openai-tts"
    override val label: String = "在线语音（OpenAI 兼容）"
    override val offline: Boolean get() = false

    private val speakLock = Mutex()

    override suspend fun isAvailable(): Boolean = config().isConfigured

    override suspend fun speak(request: SpeakRequest): SpeakOutcome {
        val settings = config()
        if (!settings.isConfigured) {
            return SpeakOutcome.Failed(TtsError(TtsErrorCode.Unavailable, "在线语音还没有配置地址或 Key"))
        }
        if (request.text.isBlank()) {
            return SpeakOutcome.Failed(TtsError(TtsErrorCode.BadInput, "没有可朗读的文字"))
        }

        val key = cacheKey(settings, request)
        val path = cache.pathFor(key)
        val cached = cache.get(key)
        if (cached == null) {
            val audio = when (val fetched = synthesize(settings, request)) {
                is Synthesis.Audio -> fetched.bytes
                is Synthesis.Failed -> return SpeakOutcome.Failed(fetched.error)
            }
            if (!cache.put(key, audio)) {
                return SpeakOutcome.Failed(TtsError(TtsErrorCode.Engine, "音频缓存写入失败"))
            }
        }

        return speakLock.withLock {
            val played = runCatching { player.play(path.toString()) }.getOrDefault(false)
            // `play` also returns false when stop() cut it short, which is not a failure.
            if (played) SpeakOutcome.Spoken else SpeakOutcome.Stopped
        }
    }

    /**
     * Synthesizes the next sentence while this one plays, so the reader does not sit in silence
     * waiting for the endpoint. [speak] then finds the file in the cache and starts at once.
     */
    override suspend fun prepare(request: SpeakRequest) {
        val settings = config()
        if (!settings.isConfigured || request.text.isBlank()) return
        val key = cacheKey(settings, request)
        if (cache.get(key) != null) return
        val audio = when (val fetched = synthesize(settings, request)) {
            is Synthesis.Audio -> fetched.bytes
            // Warming is silent: the sentence's own speak() reports a failure in the UI.
            is Synthesis.Failed -> return
        }
        cache.put(key, audio)
    }

    /** The cached file is keyed by everything that changes the sound, including the endpoint. */
    private fun cacheKey(settings: OpenAiTtsConfig, request: SpeakRequest): String = AudioCache.key(
        engineId = id,
        tag = "${settings.baseUrl}|${settings.model}",
        voiceId = settings.voice,
        rate = request.rate,
        pitch = request.pitch,
        format = settings.format,
        text = request.text,
    )

    override fun stop() = player.stop()

    override fun close() {
        player.stop()
    }

    private sealed interface Synthesis {
        data class Audio(val bytes: ByteArray) : Synthesis
        data class Failed(val error: TtsError) : Synthesis
    }

    private suspend fun synthesize(settings: OpenAiTtsConfig, request: SpeakRequest): Synthesis {
        val url = settings.baseUrl.trimEnd('/') + "/audio/speech"
        val body = buildString {
            append("{")
            append("\"model\":\"").append(settings.model.escape()).append("\",")
            append("\"voice\":\"").append(settings.voice.escape()).append("\",")
            append("\"input\":\"").append(request.text.escape()).append("\",")
            append("\"response_format\":\"").append(settings.format.escape()).append("\",")
            append("\"speed\":").append(request.rate.coerceIn(0.25f, 4f))
            append("}")
        }
        return try {
            val response = client.post(url) {
                contentType(ContentType.Application.Json)
                header(HttpHeaders.Authorization, "Bearer ${settings.apiKey}")
                setBody(body.encodeToByteArray())
            }
            if (!response.status.isSuccess()) {
                val detail = runCatching { response.bodyAsChannel().readBuffer().readByteArray().decodeToString() }
                    .getOrDefault("")
                    .take(200)
                Synthesis.Failed(
                    TtsError(
                        if (response.status.value == 401 || response.status.value == 403) {
                            TtsErrorCode.Unavailable
                        } else {
                            TtsErrorCode.Engine
                        },
                        "在线语音返回 ${response.status.value}${if (detail.isEmpty()) "" else "：$detail"}",
                    ),
                )
            } else {
                val bytes = response.bodyAsChannel().readBuffer().readByteArray()
                if (bytes.isEmpty()) {
                    Synthesis.Failed(TtsError(TtsErrorCode.Engine, "在线语音返回了空音频"))
                } else {
                    Synthesis.Audio(bytes)
                }
            }
        } catch (t: Throwable) {
            Synthesis.Failed(TtsError(TtsErrorCode.Network, t.message ?: "在线语音请求失败"))
        }
    }

    private fun String.escape(): String = replace("\\", "\\\\").replace("\"", "\\\"")
}
