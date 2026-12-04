package com.agentreader.mobile.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.agentreader.mobile.secrets.InMemorySecretStore
import com.agentreader.mobile.secrets.SecretKeys
import com.agentreader.mobile.secrets.SecretStore
import com.agentreader.mobile.sync.HlcClock
import com.agentreader.mobile.sync.SettingsFile

/**
 * AI endpoint settings, kept in the same `settings.json` as the sync options so a synced
 * library carries them (the API key is excluded by the sync sanitizer and stays local).
 */
class AiSettingsController(
    private val settings: SettingsFile,
    /** Credentials live here, not in settings.json. */
    private val secrets: SecretStore = InMemorySecretStore(),
) {

    var baseUrl by mutableStateOf(settings.readValues()["aiBaseUrl"].orEmpty())
    var model by mutableStateOf(settings.readValues()["aiModel"].orEmpty())
    var apiKey by mutableStateOf(secrets.get(SecretKeys.AI_API_KEY).orEmpty())
    var api by mutableStateOf(settings.readValues()["aiApi"].orEmpty().ifEmpty { "openai" })
    var webSearchEnabled by mutableStateOf(settings.readValues()["webSearchEnabled"] == "1")
    var webSearchBackend by mutableStateOf(settings.readValues()["webSearchBackend"].orEmpty().ifEmpty { "duckduckgo" })
    var webSearchApiKey by mutableStateOf(secrets.get(SecretKeys.WEB_SEARCH_API_KEY).orEmpty())

    fun save() {
        val values = settings.readValues().toMutableMap()
        values["aiBaseUrl"] = baseUrl.trim()
        values["aiModel"] = model.trim()

        values["aiApi"] = api.trim().ifEmpty { "openai" }
        values["webSearchEnabled"] = if (webSearchEnabled) "1" else "0"
        values["webSearchBackend"] = webSearchBackend.trim().ifEmpty { "duckduckgo" }

        // Stamp the keys that changed: the sync merge needs a clock to know this edit is newer.
        settings.writeValuesChanging(values, HlcClock(values["syncDeviceId"] ?: "local"))
        // The keys never touch settings.json; the store is the only copy.
        secrets.put(SecretKeys.AI_API_KEY, apiKey.trim())
        secrets.put(SecretKeys.WEB_SEARCH_API_KEY, webSearchApiKey.trim())
        // Drop anything an older build left behind in the file.
        val cleaned = settings.readValues().filterKeys { !SecretKeys.isSecret(it) }
        if (cleaned.size != settings.readValues().size) settings.writeValues(cleaned)
    }
}
