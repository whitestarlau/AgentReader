package com.agentreader.mobile.secrets

/**
 * Where credentials live.
 *
 * They must **not** live in `settings.json`: that file is plain JSON, it is read by the sync layer
 * on every run, and it is the one file a user might copy around. The platform store is the
 * Keychain (iOS), the Android Keystore, or the macOS login keychain; on any other desktop it falls
 * back to a `0600` file with a loud note in the docs.
 */
interface SecretStore {
    fun get(key: String): String?

    /** Stores [value]; `null` (or blank) deletes the entry. */
    fun put(key: String, value: String?)
}

/** The credential names the app uses. Kept in one place so migration and readers agree. */
object SecretKeys {
    const val AI_API_KEY = "aiApiKey"
    const val WEB_SEARCH_API_KEY = "webSearchApiKey"
    const val SYNC_PASSWORD = "syncPassword"
    const val TTS_API_KEY = "ttsApiKey"

    val ALL = listOf(AI_API_KEY, WEB_SEARCH_API_KEY, SYNC_PASSWORD, TTS_API_KEY)

    /** True when a setting key is a credential that belongs in the store, not in `settings.json`. */
    fun isSecret(key: String): Boolean = key in ALL
}

/**
 * The platform's store.
 *
 * @param namespace separates this app's entries from anything else in a shared store.
 * @param directory a data directory for the platforms that keep secrets in a file; ignored by
 *   the ones with a real keystore.
 */
expect fun createSecretStore(namespace: String, directory: String): SecretStore

/**
 * A store that keeps everything in memory. Tests only — nothing here is encrypted or persistent,
 * which is exactly what makes it useless in the app.
 */
class InMemorySecretStore(initial: Map<String, String> = emptyMap()) : SecretStore {
    private val values = initial.toMutableMap()

    override fun get(key: String): String? = values[key]

    override fun put(key: String, value: String?) {
        if (value.isNullOrBlank()) values.remove(key) else values[key] = value
    }

    fun snapshot(): Map<String, String> = values.toMap()
}
