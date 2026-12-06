package com.agentreader.mobile.ui

import com.agentreader.mobile.secrets.InMemorySecretStore
import com.agentreader.mobile.sync.SettingsFile
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A key exported in the shell should be enough to chat, the same way the Electron build reads
 * `OPENAI_API_KEY`. What the user types in the field always wins over the environment.
 */
class AiSettingsEnvironmentKeyTest {

    private val root: File = Files.createTempDirectory("ar-ai-env").toFile()

    @AfterTest
    fun cleanup() {
        root.deleteRecursively()
    }

    private fun controller(environmentKey: String = ""): AiSettingsController {
        val settings = SettingsFile(
            File(root, "settings.json").path,
            File(root, "settings-stamps.json").path,
        )
        return AiSettingsController(settings, InMemorySecretStore(), environmentKey)
    }

    @Test
    fun theEnvironmentKeyIsUsedWhileTheFieldIsEmpty() {
        val ai = controller(environmentKey = "env-key")
        assertEquals("env-key", ai.effectiveApiKey())
    }

    @Test
    fun aTypedKeyBeatsTheEnvironment() {
        val ai = controller(environmentKey = "env-key")
        ai.apiKey = "  typed-key  "
        assertEquals("typed-key", ai.effectiveApiKey())
    }

    @Test
    fun withNeitherThereIsNoKey() {
        assertEquals("", controller().effectiveApiKey())
    }
}
