package com.agentreader.mobile.ui

import com.agentreader.mobile.sync.SettingsFile
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * 设置 → 朗读 has to keep the picked device voice across a restart — the engine only holds it in
 * memory — and the value is an ordinary syncable setting, like the rate and the engine mode.
 */
class ReadAloudPreferenceTest {

    private val root: File = Files.createTempDirectory("ar-tts-pref").toFile()

    private fun settings(): SettingsFile =
        SettingsFile(File(root, "settings.json").path, File(root, "settings-stamps.json").path)

    @AfterTest
    fun cleanup() {
        root.deleteRecursively()
    }

    @Test
    fun noDeviceVoiceMeansTheSystemDefault() {
        assertNull(ReadAloudPreference.systemVoice(settings()))
    }

    @Test
    fun thePickedDeviceVoiceSurvivesARestart() {
        val file = settings()
        ReadAloudPreference.writeSystemVoice(file, "cmn-cn-x-ccc-local")
        // A fresh handle on the same files: this is what the next launch reads.
        val reopened = settings()
        assertEquals("cmn-cn-x-ccc-local", ReadAloudPreference.systemVoice(reopened))
    }

    @Test
    fun pickingTheDefaultAgainClearsTheSetting() {
        val file = settings()
        ReadAloudPreference.writeSystemVoice(file, "Tingting")
        ReadAloudPreference.writeSystemVoice(file, null)
        assertNull(ReadAloudPreference.systemVoice(file))
    }
}
