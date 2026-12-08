package com.agentreader.mobile.ui

import com.agentreader.mobile.sync.HlcClock
import com.agentreader.mobile.sync.SettingsFile
import com.agentreader.mobile.tts.TtsEngineMode

/**
 * Read-aloud settings, stored as ordinary keys in `settings.json` so they sync with everything
 * else: speaking speed and the engine policy (auto / local-only / online-only …).
 */
object ReadAloudPreference {

    private const val RATE_KEY = "ttsRate"
    private const val MODE_KEY = "ttsEngineMode"
    private const val BASE_URL_KEY = "ttsBaseUrl"
    private const val MODEL_KEY = "ttsModel"
    private const val VOICE_KEY = "ttsVoice"
    private const val EDGE_ENABLED_KEY = "ttsEdgeEnabled"
    private const val EDGE_VOICE_KEY = "ttsEdgeVoice"
    private const val SYSTEM_VOICE_KEY = "ttsSystemVoice"

    /** Voices every OpenAI-compatible server understands. */
    val VOICES: List<String> = listOf("alloy", "echo", "fable", "onyx", "nova", "shimmer")

    fun baseUrl(settings: SettingsFile): String = settings.readValues()[BASE_URL_KEY].orEmpty()
    fun model(settings: SettingsFile): String =
        settings.readValues()[MODEL_KEY].orEmpty().ifEmpty { "tts-1" }
    fun voice(settings: SettingsFile): String =
        settings.readValues()[VOICE_KEY].orEmpty().ifEmpty { "alloy" }

    fun writeOnline(settings: SettingsFile, baseUrl: String, model: String, voice: String) {
        val values = settings.readValues().toMutableMap()
        values[BASE_URL_KEY] = baseUrl.trim()
        values[MODEL_KEY] = model.trim().ifEmpty { "tts-1" }
        values[VOICE_KEY] = voice.trim().ifEmpty { "alloy" }
        settings.writeValuesChanging(values, HlcClock(values["syncDeviceId"] ?: "local"))
    }

    /**
     * Edge 朗读默认开启：和桌面版一样，免费的那层先试，失败再退回本机语音。
     * 它会把这句正文发到微软的服务器，所以给了一个开关。
     */
    fun edgeEnabled(settings: SettingsFile): Boolean =
        settings.readValues()[EDGE_ENABLED_KEY] != "0"

    fun edgeVoice(settings: SettingsFile): String =
        settings.readValues()[EDGE_VOICE_KEY].orEmpty()
            .ifEmpty { com.agentreader.mobile.tts.DEFAULT_EDGE_VOICE }

    fun writeEdge(settings: SettingsFile, enabled: Boolean, voice: String) {
        write(
            settings,
            mapOf(
                EDGE_ENABLED_KEY to if (enabled) "1" else "0",
                EDGE_VOICE_KEY to voice.trim().ifEmpty { com.agentreader.mobile.tts.DEFAULT_EDGE_VOICE },
            ),
        )
    }

    /**
     * The device voice the user picked, by the platform's own id (Android `Voice.name`, iOS voice
     * identifier, macOS `say` voice name). Null keeps the system default.
     */
    fun systemVoice(settings: SettingsFile): String? =
        settings.readValues()[SYSTEM_VOICE_KEY]?.takeIf { it.isNotBlank() }

    fun writeSystemVoice(settings: SettingsFile, id: String?) {
        write(settings, mapOf(SYSTEM_VOICE_KEY to (id ?: "")))
    }

    /** 0.5× … 2.5×, defaulting to normal speed. Out-of-range values are clamped, not rejected. */
    fun rate(settings: SettingsFile): Float =
        settings.readValues()[RATE_KEY]?.toFloatOrNull()?.coerceIn(MIN_RATE, MAX_RATE) ?: 1f

    fun mode(settings: SettingsFile): TtsEngineMode =
        TtsEngineMode.fromId(settings.readValues()[MODE_KEY])

    fun writeRate(settings: SettingsFile, rate: Float) {
        write(settings, mapOf(RATE_KEY to clamp(rate).toString()))
    }

    fun writeMode(settings: SettingsFile, mode: TtsEngineMode) {
        write(settings, mapOf(MODE_KEY to mode.id))
    }

    fun write(settings: SettingsFile, rate: Float, mode: TtsEngineMode) {
        write(settings, mapOf(RATE_KEY to clamp(rate).toString(), MODE_KEY to mode.id))
    }

    private fun write(settings: SettingsFile, changes: Map<String, String>) {
        val values = settings.readValues().toMutableMap()
        values.putAll(changes)
        // Stamped like any other setting, so a change on the phone reaches the desktop.
        settings.writeValuesChanging(values, HlcClock(values["syncDeviceId"] ?: "local"))
    }

    private fun clamp(rate: Float): Float = rate.coerceIn(MIN_RATE, MAX_RATE).let {
        // One decimal is all the UI offers; storing 1.3000001 would look odd in settings.json.
        kotlin.math.round(it * 10f) / 10f
    }

    const val MIN_RATE: Float = 0.5f
    const val MAX_RATE: Float = 2.5f
}
