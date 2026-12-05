package com.agentreader.mobile.sync

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A data directory can be read-only (a locked volume, a sandboxed shell, a synced folder without
 * write access). Reading has to keep working and a write must report itself, never throw at
 * whatever the UI is doing — a thrown `FileNotFoundException` on the AWT event thread used to take
 * the whole desktop app down for the crime of opening a book.
 */
class SettingsFileReadOnlyTest {

    private val root: File = Files.createTempDirectory("ar-settings-ro").toFile()

    @AfterTest
    fun cleanup() {
        root.setWritable(true)
        root.deleteRecursively()
    }

    private fun settings(): SettingsFile =
        SettingsFile(File(root, "settings.json").path, File(root, "settings-stamps.json").path)

    @Test
    fun aReadOnlyDirectoryReportsTheFailedWriteInsteadOfThrowing() {
        val file = settings()
        assertTrue(file.writeValues(mapOf("readerLayout" to "paged")), "writable to start with")

        assertTrue(root.setWritable(false), "could not make the temp dir read-only")
        try {
            // Running as root ignores the mode bits; nothing to prove in that case.
            if (Files.isWritable(root.toPath())) return

            assertFalse(file.writeValues(mapOf("readerLayout" to "spread")))
            val failure = file.lastWriteError
            assertNotNull(failure, "expected the failure to be remembered")
            assertTrue(failure.contains("settings.json"), failure)

            // The style of failure the desktop app hit: a preference write, not a raw file call.
            assertFalse(ReaderLayoutPreferenceShim.writeLayout(file, "continuous"))
            assertNotNull(file.lastWriteError)
        } finally {
            root.setWritable(true)
        }

        // Once the directory is writable again the next write clears the error.
        assertTrue(file.writeValues(mapOf("readerLayout" to "spread")))
        assertEquals(null, file.lastWriteError)
        assertEquals("spread", file.readValues()["readerLayout"])
    }
}

/**
 * Mirrors `ReaderLayoutPreference.write` without dragging the Compose UI module into this test:
 * preference writers are ordinary settings writes, and they have to relay the Boolean.
 */
private object ReaderLayoutPreferenceShim {
    fun writeLayout(settings: SettingsFile, mode: String): Boolean {
        val values = settings.readValues().toMutableMap()
        values["readerLayout"] = mode
        return settings.writeValuesChanging(values, HlcClock(values["syncDeviceId"] ?: "local"))
    }
}
