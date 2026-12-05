package com.agentreader.mobile.ui

import com.agentreader.mobile.sync.HlcClock
import com.agentreader.mobile.sync.SettingsFile

/**
 * The reading layout lives in `settings.json` under `readerLayout`, so it follows the user across
 * launches (and, being an ordinary setting, across devices through sync).
 */
object ReaderLayoutPreference {

    private const val KEY = "readerLayout"

    fun read(settings: SettingsFile): ReaderLayoutMode =
        when (settings.readValues()[KEY]?.lowercase()) {
            "paged", "single" -> ReaderLayoutMode.Paged
            "spread", "double" -> ReaderLayoutMode.Spread
            "continuous" -> ReaderLayoutMode.Continuous
            else -> ReaderLayoutMode.Paged
        }

    /** False when the settings file could not be written; see `SettingsFile.lastWriteError`. */
    fun write(settings: SettingsFile, mode: ReaderLayoutMode): Boolean {
        val values = settings.readValues().toMutableMap()
        values[KEY] = mode.name.lowercase()
        return settings.writeValuesChanging(values, HlcClock(values["syncDeviceId"] ?: "local"))
    }
}
