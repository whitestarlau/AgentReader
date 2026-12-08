package com.agentreader.mobile.tts

/** One sentence to speak, with the knobs every engine understands. */
data class SpeakRequest(
    val text: String,
    /** 1.0 = the engine's normal speed. */
    val rate: Float = 1f,
    /** 1.0 = the engine's normal pitch. */
    val pitch: Float = 1f,
    /** BCP-47 tag, e.g. `zh-CN`; engines that cannot switch ignore it. */
    val languageTag: String = "zh-CN",
)

/** Why speaking failed. The codes are what the UI switches on. */
enum class TtsErrorCode {
    /** No engine is available at all (nothing installed / no voice data). */
    Unavailable,

    /** The engine refused this text (empty, too long, unsupported characters). */
    BadInput,

    /** Network problem on an online engine. */
    Network,

    /** The engine reported a failure for another reason. */
    Engine,
}

data class TtsError(val code: TtsErrorCode, val message: String)

sealed interface SpeakOutcome {
    /** Playback finished normally. */
    data object Spoken : SpeakOutcome

    /** The user stopped it; not a failure, so the chain must not fall back. */
    data object Stopped : SpeakOutcome

    data class Failed(val error: TtsError) : SpeakOutcome
}

/**
 * A speech engine. Deliberately playback-shaped rather than synthesis-shaped: the platform voices
 * (Android `TextToSpeech`, iOS `AVSpeechSynthesizer`, macOS `say`) never hand back audio bytes, and
 * making them pretend to would buy nothing.
 */
interface TtsEngine {
    val id: String

    /** Shown in settings and in the "no engine" message. */
    val label: String

    /** True when speaking needs no network — the chain's local/online split. */
    val offline: Boolean

    /** Whether the engine is usable right now (voice data installed, API level, …). */
    suspend fun isAvailable(): Boolean

    /** Speaks [request] and suspends until playback finishes, fails, or is stopped. */
    suspend fun speak(request: SpeakRequest): SpeakOutcome

    /**
     * Synthesizes [request] into this engine's cache without playing it, so the sentence after the
     * one being spoken starts the moment the voice stops instead of waiting for the network.
     *
     * Called while the current sentence is playing, so it must be safe to run alongside [speak].
     * The platform voices stream from the device and have nothing to warm: they keep this empty.
     * A failure here stays silent — the real [speak] reports it in the UI.
     */
    suspend fun prepare(request: SpeakRequest) {}

    /** Stops whatever is playing; safe to call when idle. */
    fun stop()

    fun close()
}

/** How the chain chooses between engines; the same five modes as the desktop app. */
enum class TtsEngineMode(val id: String, val label: String, val desc: String) {
    Auto(
        "auto",
        "自动",
        "优先沿用上次成功的引擎；没有记录时先在线，失败自动换下一个。",
    ),
    OnlineFirst(
        "online-first",
        "在线优先",
        "先用在线引擎，失败再退回本机语音。",
    ),
    LocalFirst(
        "local-first",
        "本地优先",
        "先用本机语音，失败再试在线引擎。",
    ),
    LocalOnly(
        "local-only",
        "仅本地",
        "只用本机语音，绝不联网。",
    ),
    OnlineOnly(
        "online-only",
        "仅在线",
        "只用在线引擎；没有可用的就报错，不退回本机语音。",
    ),
    ;

    companion object {
        fun fromId(id: String?): TtsEngineMode =
            entries.firstOrNull { it.id == id?.lowercase() } ?: Auto
    }
}
