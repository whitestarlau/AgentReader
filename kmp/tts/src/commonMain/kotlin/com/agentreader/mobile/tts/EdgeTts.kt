package com.agentreader.mobile.tts

import com.agentreader.mobile.engine.currentTimeMillis
import com.agentreader.mobile.engine.newUuid
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.url
import io.ktor.http.HttpHeaders
import io.ktor.websocket.Frame
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlin.math.roundToInt

/** Which Edge voice to use, and whether the engine takes part in the chain at all. */
data class EdgeTtsConfig(
    val voice: String = DEFAULT_EDGE_VOICE,
    val enabled: Boolean = true,
) {
    val isConfigured: Boolean get() = enabled && voice.isNotBlank()
}

const val DEFAULT_EDGE_VOICE: String = "zh-CN-XiaoxiaoNeural"

/** One entry of the settings picker. Edge has ~300 voices; these are the Mandarin ones. */
data class EdgeVoice(val id: String, val label: String)

object EdgeVoices {
    val mandarin: List<EdgeVoice> = listOf(
        EdgeVoice(DEFAULT_EDGE_VOICE, "晓晓 · 女声（默认）"),
        EdgeVoice("zh-CN-XiaoyiNeural", "晓伊 · 女声"),
        EdgeVoice("zh-CN-YunxiNeural", "云希 · 男声"),
        EdgeVoice("zh-CN-YunjianNeural", "云健 · 男声"),
        EdgeVoice("zh-CN-YunyangNeural", "云扬 · 男声"),
        EdgeVoice("zh-CN-YunxiaNeural", "云夏 · 男声"),
    )

    fun labelOf(id: String): String = mandarin.firstOrNull { it.id == id }?.label ?: id
}

/**
 * Microsoft's free "read aloud" endpoint — the one Edge's own read-aloud uses.
 *
 * Free, no key, and its Chinese voices sound better than most device voices. It is an
 * **unofficial** endpoint: the token scheme has changed twice, there is no SLA, and Microsoft's
 * terms do not bless third-party use. So it behaves like a free tier: a failure is reported to the
 * chain (which falls back to the device voice) rather than retried forever, and the result is
 * cached exactly like the paid engine's.
 *
 * The protocol is a WebSocket session: a `speech.config` frame, an SSML frame, then binary frames
 * whose payload starts after a `Path:audio\r\n` header. `Path:turn.end` closes it.
 */
class EdgeTtsEngine(
    private val config: () -> EdgeTtsConfig,
    private val client: HttpClient,
    private val cache: AudioCache,
    private val player: AudioSink = AudioPlayer(),
    private val clock: () -> Long = { currentTimeMillis() },
) : TtsEngine {

    override val id: String = "edge"
    override val label: String = "Edge 朗读（免费在线）"
    override val offline: Boolean = false

    private val speakLock = Mutex()

    /** Set by [stop] so a session that is mid-flight stops collecting audio. */
    @Volatile
    private var stopping: Boolean = false

    /** Learned from the server's `Date` header when the token is rejected as stale. */
    @Volatile
    private var clockOffsetMs: Long = 0L

    override suspend fun isAvailable(): Boolean = config().isConfigured

    override suspend fun speak(request: SpeakRequest): SpeakOutcome {
        val settings = config()
        if (!settings.isConfigured) {
            return SpeakOutcome.Failed(TtsError(TtsErrorCode.Unavailable, "Edge 朗读没有启用"))
        }
        if (request.text.isBlank()) {
            return SpeakOutcome.Failed(TtsError(TtsErrorCode.BadInput, "没有可朗读的文字"))
        }

        val key = cacheKey(settings, request)
        val path = cache.pathFor(key, EDGE_CACHE_EXTENSION)
        if (cache.get(key, EDGE_CACHE_EXTENSION) == null) {
            stopping = false
            val audio = when (val result = synthesize(settings, request, cancelled = ::isStopping)) {
                is Synthesis.Audio -> result.bytes
                is Synthesis.Failed -> return SpeakOutcome.Failed(result.error)
            }
            // The user pressed stop while the audio was still arriving: a half file must not be
            // cached, and it must not start playing after the fact.
            if (stopping) return SpeakOutcome.Stopped
            if (!cache.put(key, audio, EDGE_CACHE_EXTENSION)) {
                return SpeakOutcome.Failed(TtsError(TtsErrorCode.Engine, "音频缓存写入失败"))
            }
        }

        return speakLock.withLock {
            stopping = false
            val played = runCatching { player.play(path.toString()) }.getOrDefault(false)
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
        if (cache.get(key, EDGE_CACHE_EXTENSION) != null) return
        val audio = when (val result = synthesize(settings, request, cancelled = { false })) {
            is Synthesis.Audio -> result.bytes
            // Warming is silent: the sentence's own speak() reports a failure in the UI.
            is Synthesis.Failed -> return
        }
        cache.put(key, audio, EDGE_CACHE_EXTENSION)
    }

    private fun isStopping(): Boolean = stopping

    private fun cacheKey(settings: EdgeTtsConfig, request: SpeakRequest): String = AudioCache.key(
        engineId = id,
        tag = "edge|$EDGE_SEC_MS_GEC_VERSION",
        voiceId = settings.voice,
        rate = request.rate,
        pitch = request.pitch,
        format = "mp3",
        text = request.text,
    )

    override fun stop() {
        stopping = true
        player.stop()
    }

    override fun close() {
        stop()
    }

    private sealed interface Synthesis {
        data class Audio(val bytes: ByteArray) : Synthesis
        data class Failed(val error: TtsError) : Synthesis
    }

    /** @param cancelled polled while the frames arrive, so a stop also stops the prefetch. */
    private suspend fun synthesize(
        settings: EdgeTtsConfig,
        request: SpeakRequest,
        cancelled: () -> Boolean,
    ): Synthesis {
        return try {
            val audio = runCatching { withTimeout(SYNTHESIS_TIMEOUT_MS) { requestOnce(settings, request, cancelled) } }
                .getOrElse { failure ->
                    // A 403 usually means the local clock drifted out of the five-minute window.
                    // The voices endpoint's Date header is a cheap reference clock.
                    if (failure is CancellationException) throw failure
                    val retry = runCatching {
                        clockOffsetMs = serverTimeMs() - clock()
                        withTimeout(SYNTHESIS_TIMEOUT_MS) { requestOnce(settings, request, cancelled) }
                    }.getOrElse { second ->
                        return Synthesis.Failed(edgeError(second))
                    }
                    retry
                }
            if (audio.isEmpty()) {
                Synthesis.Failed(TtsError(TtsErrorCode.Engine, "Edge 没有返回音频"))
            } else {
                Synthesis.Audio(audio)
            }
        } catch (timeout: TimeoutCancellationException) {
            Synthesis.Failed(TtsError(TtsErrorCode.Network, "Edge 朗读超时"))
        } catch (aborted: CancellationException) {
            throw aborted
        } catch (failure: Throwable) {
            Synthesis.Failed(edgeError(failure))
        }
    }

    private fun edgeError(failure: Throwable): TtsError =
        TtsError(TtsErrorCode.Network, "Edge 朗读失败：${failure.message ?: failure::class.simpleName ?: "未知错误"}")

    private suspend fun requestOnce(
        settings: EdgeTtsConfig,
        request: SpeakRequest,
        cancelled: () -> Boolean,
    ): ByteArray {
        val url = buildString {
            append(EDGE_WSS_URL)
            append("?TrustedClientToken=").append(EDGE_TRUSTED_TOKEN)
            append("&Sec-MS-GEC=").append(edgeSecMsGec(clockOffsetMs = clockOffsetMs, nowMs = clock()))
            append("&Sec-MS-GEC-Version=").append(EDGE_SEC_MS_GEC_VERSION)
            append("&ConnectionId=").append(newUuid().replace("-", ""))
        }
        val chunks = ArrayList<ByteArray>()
        client.webSocket(request = {
            url(url)
            header(HttpHeaders.UserAgent, EDGE_USER_AGENT)
            header("Origin", EDGE_ORIGIN)
        }) {
            send(Frame.Text(speechConfigFrame(clock())))
            send(Frame.Text(ssmlFrame(settings.voice, request, clock())))
            for (frame in incoming) {
                if (cancelled()) break
                when (frame) {
                    is Frame.Text -> if (frame.readText().contains("Path:turn.end")) break
                    is Frame.Binary -> {
                        val bytes = frame.readBytes()
                        val at = indexOfMarker(bytes, EDGE_AUDIO_MARKER)
                        if (at >= 0) {
                            chunks += bytes.copyOfRange(at + EDGE_AUDIO_MARKER.size, bytes.size)
                        }
                    }
                    else -> Unit
                }
            }
        }
        return concat(chunks)
    }

    /** The `speech.config` frame: output format, and no boundary metadata (we speak per sentence). */
    internal fun speechConfigFrame(nowMs: Long): String = buildString {
        append("X-Timestamp:").append(edgeTimestamp(nowMs)).append("\r\n")
        append("Content-Type:application/json; charset=utf-8\r\n")
        append("Path:speech.config\r\n\r\n")
        append(
            """{"context":{"synthesis":{"audio":{"metadataoptions":{""" +
                """"sentenceBoundaryEnabled":"false","wordBoundaryEnabled":"false"},""" +
                """"outputFormat":"$EDGE_OUTPUT_FORMAT"}}}}""",
        )
    }

    /** The SSML frame: the text, the voice, and the speed as a percentage. */
    internal fun ssmlFrame(voice: String, request: SpeakRequest, nowMs: Long): String {
        val language = if (voice.startsWith("zh")) "zh-CN" else request.languageTag
        val rate = request.rate.coerceIn(0.5f, 2f)
        val percent = ((rate - 1f) * 100).roundToInt()
        val rateAttr = if (percent >= 0) "+$percent%" else "$percent%"
        return buildString {
            append("X-RequestId:").append(newUuid().replace("-", "")).append("\r\n")
            append("Content-Type:application/ssml+xml\r\n")
            append("X-Timestamp:").append(edgeTimestamp(nowMs)).append("\r\n")
            append("Path:ssml\r\n\r\n")
            append("<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='")
            append(language)
            append("'><voice name='")
            append(escapeXml(voice))
            append("'><prosody rate='")
            append(rateAttr)
            append("'>")
            append(escapeXml(request.text))
            append("</prosody></voice></speak>")
        }
    }

    /** Reference time from the voices endpoint, used only after a rejected token. */
    private suspend fun serverTimeMs(): Long {
        val response = client.get(EDGE_VOICES_URL) {
            header(HttpHeaders.UserAgent, EDGE_USER_AGENT)
            header("Origin", EDGE_ORIGIN)
        }
        val date = response.headers[HttpHeaders.Date] ?: return clock()
        return parseHttpDateMs(date) ?: clock()
    }
}

internal const val EDGE_WSS_URL =
    "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1"

internal const val EDGE_VOICES_URL =
    "https://speech.platform.bing.com/consumer/speech/synthesize/readaloud/voices/list" +
        "?trustedclienttoken=6A5AA1D4EAFF4E9FB37E23D68491D6F4"

private const val EDGE_OUTPUT_FORMAT = "audio-24khz-48kbitrate-mono-mp3"
private const val EDGE_CACHE_EXTENSION = "mp3"
private const val EDGE_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0"
private const val EDGE_ORIGIN = "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold"
private const val SYNTHESIS_TIMEOUT_MS = 45_000L

/** Every binary frame carries its own little header; the audio starts right after this. */
internal val EDGE_AUDIO_MARKER: ByteArray = "Path:audio\r\n".encodeToByteArray()

internal fun indexOfMarker(haystack: ByteArray, marker: ByteArray): Int {
    if (marker.isEmpty() || haystack.size < marker.size) return -1
    outer@ for (start in 0..haystack.size - marker.size) {
        for (offset in marker.indices) {
            if (haystack[start + offset] != marker[offset]) continue@outer
        }
        return start
    }
    return -1
}

internal fun concat(chunks: List<ByteArray>): ByteArray {
    if (chunks.isEmpty()) return ByteArray(0)
    if (chunks.size == 1) return chunks[0]
    val total = chunks.sumOf { it.size }
    val out = ByteArray(total)
    var at = 0
    for (chunk in chunks) {
        chunk.copyInto(out, at)
        at += chunk.size
    }
    return out
}

internal fun escapeXml(text: String): String = buildString(text.length) {
    for (char in text) {
        when (char) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '\'' -> append("&apos;")
            '"' -> append("&quot;")
            else -> append(char)
        }
    }
}

/** `Thu, 01 Jan 1970 00:00:00 GMT`, the only shape the endpoint's header has to accept. */
internal fun edgeTimestamp(nowMs: Long): String = httpDate(nowMs)

/** Parses the `Date` header of an HTTP response (RFC 1123). */
internal fun parseHttpDateMs(date: String): Long? = parseHttpDate(date)
