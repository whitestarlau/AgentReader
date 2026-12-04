package com.agentreader.mobile.sync

import com.agentreader.mobile.secrets.InMemorySecretStore
import com.agentreader.mobile.secrets.SecretKeys
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Credentials used to live in `settings.json` as plain text. They must move to the keystore and
 * never come back — a half-migrated file is worse than either state.
 */
class SecretMigrationTest {

    private val root: File = Files.createTempDirectory("ar-secrets").toFile()

    private fun settings(): SettingsFile =
        SettingsFile(File(root, "settings.json").path, File(root, "settings-stamps.json").path)

    @AfterTest
    fun cleanup() {
        root.deleteRecursively()
    }

    @Test
    fun movesCredentialsOutOfTheFileAndIntoTheStore() {
        val file = settings()
        file.writeValues(
            mapOf(
                "aiBaseUrl" to "https://api.example.com/v1",
                "aiApiKey" to "sk-live-123",
                "webSearchApiKey" to "tvly-456",
                "syncPassword" to "dav-pass",
            ),
        )
        val store = InMemorySecretStore()

        val moved = SecretMigration.migrate(file, store)

        assertEquals(listOf("aiApiKey", "webSearchApiKey", "syncPassword"), moved)
        assertEquals("sk-live-123", store.get(SecretKeys.AI_API_KEY))
        assertEquals("tvly-456", store.get(SecretKeys.WEB_SEARCH_API_KEY))
        assertEquals("dav-pass", store.get(SecretKeys.SYNC_PASSWORD))

        val onDisk = file.readValues()
        assertNull(onDisk["aiApiKey"], "the key must not stay in settings.json")
        assertNull(onDisk["webSearchApiKey"])
        assertNull(onDisk["syncPassword"])
        assertEquals("https://api.example.com/v1", onDisk["aiBaseUrl"], "non-secret settings stay")
    }

    @Test
    fun leavesAnExistingStoreValueAlone() {
        val file = settings()
        file.writeValues(mapOf("aiApiKey" to "old-from-file"))
        // The store already has a newer value (e.g. the user re-entered it after a restore).
        val store = InMemorySecretStore(mapOf(SecretKeys.AI_API_KEY to "new-in-store"))

        SecretMigration.migrate(file, store)

        assertEquals("new-in-store", store.get(SecretKeys.AI_API_KEY))
        assertNull(file.readValues()["aiApiKey"], "the stale copy is still removed from the file")
    }

    @Test
    fun isIdempotentAndCheapWhenThereIsNothingToMove() {
        val file = settings()
        file.writeValues(mapOf("aiBaseUrl" to "https://x/v1"))
        val store = InMemorySecretStore()

        assertTrue(SecretMigration.migrate(file, store).isEmpty())
        assertTrue(SecretMigration.migrate(file, store).isEmpty())
        assertEquals(mapOf("aiBaseUrl" to "https://x/v1"), file.readValues())
    }

    @Test
    fun blankCredentialsAreDroppedNotStored() {
        val file = settings()
        file.writeValues(mapOf("aiApiKey" to "", "syncPassword" to "   "))
        val store = InMemorySecretStore()

        SecretMigration.migrate(file, store)

        assertNull(store.get(SecretKeys.AI_API_KEY))
        assertNull(file.readValues()["syncPassword"])
    }
}
