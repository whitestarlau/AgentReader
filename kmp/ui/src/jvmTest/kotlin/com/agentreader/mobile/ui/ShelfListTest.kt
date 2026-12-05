package com.agentreader.mobile.ui

import com.agentreader.mobile.engine.DocMeta
import com.agentreader.mobile.sync.SettingsFile
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Shelf order and search are pure functions; a wrong order is a "where is my book" bug. */
class ShelfListTest {

    private val root: File = Files.createTempDirectory("ar-shelf").toFile()

    private fun settings(): SettingsFile =
        SettingsFile(File(root, "settings.json").path, File(root, "settings-stamps.json").path)

    @AfterTest
    fun cleanup() {
        root.deleteRecursively()
    }

    private fun doc(
        id: String,
        title: String,
        importedAt: Long? = null,
        positionUpdatedAt: Long? = null,
        sizeBytes: Long? = null,
    ) = DocMeta(
        id = id,
        title = title,
        importedAt = importedAt,
        positionUpdatedAt = positionUpdatedAt,
        sizeBytes = sizeBytes,
    )

    private val docs = listOf(
        doc("a", "Paper.pdf", importedAt = 100, positionUpdatedAt = 300, sizeBytes = 900),
        doc("b", "buffett.pdf", importedAt = 300, positionUpdatedAt = null, sizeBytes = 27_000),
        doc("c", "Summer.epub", importedAt = 200, positionUpdatedAt = 200, sizeBytes = 700),
    )

    @Test
    fun recentCountsReadingAndImportingAsActivity() {
        // a: read at 300. b: imported at 300 (never opened). c: read at 200.
        // Both a and b are "activity at 300"; the tie falls to import time, so b comes first.
        assertEquals(listOf("b", "a", "c"), ShelfList.apply(docs, "", ShelfSort.Recent).map { it.id })
    }

    @Test
    fun aFreshlyImportedBookBeatsAnOlderOneThatWasRead() {
        val old = doc("old", "Old.pdf", importedAt = 10, positionUpdatedAt = 500)
        val fresh = doc("fresh", "New.pdf", importedAt = 600)
        assertEquals(listOf("fresh", "old"), ShelfList.apply(listOf(old, fresh), "", ShelfSort.Recent).map { it.id })
    }

    @Test
    fun titleIsCaseInsensitive() {
        assertEquals(listOf("b", "a", "c"), ShelfList.apply(docs, "", ShelfSort.Title).map { it.id })
    }

    @Test
    fun importOrderIsNewestFirst() {
        assertEquals(listOf("b", "c", "a"), ShelfList.apply(docs, "", ShelfSort.Imported).map { it.id })
    }

    @Test
    fun sizeFindsTheScans() {
        assertEquals(listOf("b", "a", "c"), ShelfList.apply(docs, "", ShelfSort.Size).map { it.id })
    }

    @Test
    fun searchMatchesTheDisplayTitleAndTheFileName() {
        // "paper" appears without its extension in the display title…
        assertEquals(listOf("a"), ShelfList.apply(docs, "paper", ShelfSort.Recent).map { it.id })
        // …and "pdf" only in the stored file name.
        assertEquals(listOf("a", "b"), ShelfList.apply(docs, ".pdf", ShelfSort.Title).map { it.id }.sorted())
        assertEquals(listOf("c"), ShelfList.apply(docs, "SUMMER", ShelfSort.Recent).map { it.id })
    }

    @Test
    fun searchThatMatchesNothingYieldsAnEmptyList() {
        assertTrue(ShelfList.apply(docs, "zzz", ShelfSort.Recent).isEmpty())
    }

    @Test
    fun filtersSplitStartedUnreadAndFinishedBooks() {
        val finished = DocMeta(id = "done", title = "Done.pdf", lastPage = 10, numPages = 10)
        val shelf = docs + finished

        assertEquals(
            listOf("a", "c"),
            ShelfList.apply(shelf, "", ShelfSort.Title, ShelfFilter.Reading).map { it.id },
        )
        assertEquals(
            listOf("b"),
            ShelfList.apply(shelf, "", ShelfSort.Title, ShelfFilter.Unread).map { it.id },
        )
        assertEquals(
            listOf("done"),
            ShelfList.apply(shelf, "", ShelfSort.Title, ShelfFilter.Finished).map { it.id },
        )
    }

    @Test
    fun cloudFilterIsDecidedByTheCallerAndRespectsSearch() {
        val cloud = ShelfList.apply(
            docs = docs,
            query = "pdf",
            sort = ShelfSort.Title,
            filter = ShelfFilter.Cloud,
            isCloudOnly = { it.id == "b" },
        )
        assertEquals(listOf("b"), cloud.map { it.id })
    }

    @Test
    fun sortPreferenceRoundTripsAndStamps() {
        val file = settings()
        assertEquals(ShelfSort.Recent, ShelfPreference.read(file), "default order")

        ShelfPreference.write(file, ShelfSort.Size)
        assertEquals(ShelfSort.Size, ShelfPreference.read(file))
        assertEquals("size", file.readValues()["shelfSort"])
        assertTrue(file.readStamps().containsKey("shelfSort"))

        val values = file.readValues().toMutableMap()
        values["shelfSort"] = "banana"
        file.writeValues(values)
        assertEquals(ShelfSort.Recent, ShelfPreference.read(file))
    }
}
