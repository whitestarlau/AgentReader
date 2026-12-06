package com.agentreader.mobile.desktop

import com.agentreader.mobile.sync.SettingsFile
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The Electron build keeps its provider in `models.json` and only the selection in `settings.json`'s
 * `model` (`"opencode-go/mimo-v2.6-flash"`). The KMP settings use `aiBaseUrl` / `aiModel` / `aiApi`,
 * so without this migration a long-time desktop user opens the KMP app and is told there is no AI
 * configuration — which is exactly the report that started this.
 */
class LegacyAiSettingsTest {

    private val root: File = Files.createTempDirectory("ar-legacy-ai").toFile()

    @AfterTest
    fun cleanup() {
        root.deleteRecursively()
    }

    private fun settings(values: Map<String, String>): SettingsFile {
        val file = SettingsFile(
            File(root, "settings.json").path,
            File(root, "settings-stamps.json").path,
        )
        if (values.isNotEmpty()) file.writeValues(values)
        return file
    }

    @Test
    fun theElectronSelectionBecomesAKmpConfiguration() {
        val file = settings(mapOf("model" to "opencode-go/mimo-v2.6-flash"))

        migrateLegacyAiSettings(file)

        val values = file.readValues()
        assertEquals("https://opencode.ai/zen/go/v1", values["aiBaseUrl"])
        assertEquals("mimo-v2.6-flash", values["aiModel"])
        assertEquals("openai", values["aiApi"])
    }

    @Test
    fun anExistingKmpConfigurationIsNeverTouched() {
        val file = settings(
            mapOf(
                "model" to "opencode-go/mimo-v2.6-flash",
                "aiBaseUrl" to "https://api.deepseek.com/v1",
                "aiModel" to "deepseek-chat",
                "aiApi" to "openai",
            ),
        )

        migrateLegacyAiSettings(file)

        assertEquals("https://api.deepseek.com/v1", file.readValues()["aiBaseUrl"])
        assertEquals("deepseek-chat", file.readValues()["aiModel"])
    }

    @Test
    fun aModelWithoutAProviderIsLeftAlone() {
        val file = settings(mapOf("model" to "gpt-4o-mini"))

        migrateLegacyAiSettings(file)

        assertNull(file.readValues()["aiBaseUrl"], "a bare model name says nothing about the endpoint")
        assertEquals("gpt-4o-mini", file.readValues()["model"])
    }

    @Test
    fun anUnknownProviderIsLeftAlone() {
        val file = settings(mapOf("model" to "my-local-proxy/some-model"))

        migrateLegacyAiSettings(file)

        assertNull(file.readValues()["aiBaseUrl"])
    }

    @Test
    fun runningItTwiceChangesNothingTheSecondTime() {
        val file = settings(mapOf("model" to "deepseek/deepseek-reasoner"))

        migrateLegacyAiSettings(file)
        val first = file.readValues()
        migrateLegacyAiSettings(file)

        assertEquals(first, file.readValues(), "the migration must be idempotent")
        assertEquals("deepseek-reasoner", first["aiModel"])
    }
}
