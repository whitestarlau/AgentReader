package com.agentreader.mobile.secrets

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A credential must survive `put` → `get`. That sounds trivial; it was not.
 *
 * On macOS this store shells out to `/usr/bin/security`. It used to pass `-T /usr/libexec/securityd`
 * (a path that no longer exists), so every add failed with `UNIX[No such file or directory]` — and
 * because the exit code was ignored, `put` reported success while nothing was stored. The visible
 * symptom was "I typed my API key and the app still says there is no API key".
 *
 * These tests assert the contract, not the mechanism: they pass whether the key ends up in the
 * login keychain or in the 0600 fallback file.
 */
class DesktopSecretStoreTest {

    private val root: File = Files.createTempDirectory("ar-secrets").toFile()

    @AfterTest
    fun cleanup() {
        root.deleteRecursively()
    }

    private fun store(useKeychain: Boolean = false): DesktopSecretStore =
        DesktopSecretStore("agentreader.test", root.path, useKeychain = useKeychain)

    @Test
    fun aStoredSecretReadsBack() {
        val secrets = store()
        secrets.put(SecretKeys.AI_API_KEY, "sk-round-trip")
        assertEquals("sk-round-trip", secrets.get(SecretKeys.AI_API_KEY))
        secrets.put(SecretKeys.AI_API_KEY, null)
    }

    @Test
    fun overwritingReplacesTheValue() {
        val secrets = store()
        secrets.put(SecretKeys.AI_API_KEY, "first")
        secrets.put(SecretKeys.AI_API_KEY, "second")
        assertEquals("second", secrets.get(SecretKeys.AI_API_KEY))
        secrets.put(SecretKeys.AI_API_KEY, null)
    }

    @Test
    fun clearingRemovesTheSecret() {
        val secrets = store()
        secrets.put(SecretKeys.WEB_SEARCH_API_KEY, "tvly-1")
        assertEquals("tvly-1", secrets.get(SecretKeys.WEB_SEARCH_API_KEY))

        secrets.put(SecretKeys.WEB_SEARCH_API_KEY, null)

        assertNull(secrets.get(SecretKeys.WEB_SEARCH_API_KEY))
    }

    @Test
    fun aMissingSecretIsNullNotAnException() {
        assertNull(store().get("never-stored-anything"))
    }

    @Test
    fun whateverTheStorageTheAppCanStillReadItBackInANewInstance() {
        // The real failure mode is a restart: a key written in one session has to come back in the
        // next one. Both stores are on disk or in the keychain, so a second instance must see it.
        store().put(SecretKeys.TTS_API_KEY, "tts-value")
        assertEquals("tts-value", store().get(SecretKeys.TTS_API_KEY))
        store().put(SecretKeys.TTS_API_KEY, null)
    }

    @Test
    fun byDefaultTheCredentialGoesToTheOwnerOnlyFile() {
        // No keychain prompt, no `security` subprocess: just a 0600 file next to the library.
        val secrets = store()
        secrets.put(SecretKeys.AI_API_KEY, "sk-file-only")

        val file = File(root, "secrets.properties")
        assertTrue(file.isFile, "expected ${file.absolutePath} to hold the key")
        assertTrue(file.readText().contains("sk-file-only"))
        assertEquals("sk-file-only", store().get(SecretKeys.AI_API_KEY))

        secrets.put(SecretKeys.AI_API_KEY, null)
        assertNull(store().get(SecretKeys.AI_API_KEY))
    }

    @Test
    fun theKeychainIsOptInAndStillRoundTrips() {
        // With the opt-in the value may land in the keychain or, on a locked/sandboxed machine, in
        // the file — either way the contract is the same: it reads back.
        val secrets = store(useKeychain = true)
        secrets.put(SecretKeys.AI_API_KEY, "sk-keychain-mode")
        assertEquals("sk-keychain-mode", store(useKeychain = true).get(SecretKeys.AI_API_KEY))
        secrets.put(SecretKeys.AI_API_KEY, null)
    }
}
