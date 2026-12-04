package com.agentreader.mobile.sync

import com.agentreader.mobile.secrets.SecretKeys
import com.agentreader.mobile.secrets.SecretStore

/**
 * Moves credentials out of `settings.json` and into the platform store.
 *
 * Older builds wrote the AI key, the search key and the WebDAV password into `settings.json` as
 * plain text. This runs once per launch: every credential key found in the file is copied to the
 * store (unless the store already has a newer value) and then **removed** from the file. Nothing
 * else is touched, so unknown keys and sync stamps survive.
 *
 * Safe to call on every start: a file with no credentials costs one read and no write.
 */
object SecretMigration {

    /** Returns the keys that were moved, so a caller can log or test the effect. */
    fun migrate(settings: SettingsFile, store: SecretStore): List<String> {
        val values = settings.readValues()
        val present = SecretKeys.ALL.filter { values[it] != null }
        if (present.isEmpty()) return emptyList()

        val migrated = ArrayList<String>()
        for (key in present) {
            val plaintext = values[key].orEmpty()
            if (plaintext.isNotBlank() && store.get(key).isNullOrBlank()) {
                store.put(key, plaintext)
                migrated += key
            }
        }

        // Only the credential keys are dropped; the rest of the file is rewritten as it was.
        val cleaned = values.filterKeys { !SecretKeys.isSecret(it) }
        settings.writeValues(cleaned)
        return migrated
    }
}
