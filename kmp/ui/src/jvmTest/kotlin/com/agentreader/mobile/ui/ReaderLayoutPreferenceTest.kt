package com.agentreader.mobile.ui

import com.agentreader.mobile.sync.SettingsFile
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The reader layout has to survive a restart, and to be an ordinary (syncable) setting. */
class ReaderLayoutPreferenceTest {

    private val root: File = Files.createTempDirectory("ar-layout-pref").toFile()

    private fun settings(): SettingsFile =
        SettingsFile(File(root, "settings.json").path, File(root, "settings-stamps.json").path)

    @AfterTest
    fun cleanup() {
        root.deleteRecursively()
    }

    @Test
    fun defaultsToPagedWhenNothingIsSaved() {
        assertEquals(ReaderLayoutMode.Paged, ReaderLayoutPreference.read(settings()))
    }

    @Test
    fun roundTripsEveryMode() {
        val file = settings()
        for (mode in ReaderLayoutMode.entries) {
            ReaderLayoutPreference.write(file, mode)
            assertEquals(mode, ReaderLayoutPreference.read(file), "round trip for $mode")
        }
    }

    @Test
    fun unknownOrForeignValuesFallBackToPaged() {
        val file = settings()
        val values = file.readValues().toMutableMap()
        values["readerLayout"] = "scroll-like-thing"
        file.writeValues(values)
        assertEquals(ReaderLayoutMode.Paged, ReaderLayoutPreference.read(file))
    }

    @Test
    fun thePreferenceIsStampedSoItCanSync() {
        val file = settings()
        ReaderLayoutPreference.write(file, ReaderLayoutMode.Continuous)
        assertEquals("continuous", file.readValues()["readerLayout"])
        assertTrue(file.readStamps().containsKey("readerLayout"), "expected a sync stamp")
    }
}
