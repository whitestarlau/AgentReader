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
