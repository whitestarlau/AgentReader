package com.agentreader.mobile.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.agentreader.mobile.sync.SettingsFile

/**
 * AI endpoint settings, kept in the same `settings.json` as the sync options so a synced
 * library carries them (the API key is excluded by the sync sanitizer and stays local).
 */
class AiSettingsController(private val settings: SettingsFile) {

    var baseUrl by mutableStateOf(settings.readValues()["aiBaseUrl"].orEmpty())
    var model by mutableStateOf(settings.readValues()["aiModel"].orEmpty())
    var apiKey by mutableStateOf(settings.readValues()["aiApiKey"].orEmpty())
    var api by mutableStateOf(settings.readValues()["aiApi"].orEmpty().ifEmpty { "openai" })

    fun save() {
        val values = settings.readValues().toMutableMap()
        values["aiBaseUrl"] = baseUrl.trim()
        values["aiModel"] = model.trim()
        values["aiApiKey"] = apiKey.trim()
        values["aiApi"] = api.trim().ifEmpty { "openai" }
        settings.writeValues(values)
    }
}
