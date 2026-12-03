package com.agentreader.mobile.sync

import com.agentreader.mobile.engine.Annotation
import com.agentreader.mobile.engine.Library
import com.agentreader.mobile.engine.systemFileSystem
import io.github.yuroyami.kitepdf.writer.PdfBuilder
import io.github.yuroyami.kitepdf.writer.StandardFont
import okio.Path
import okio.Path.Companion.toPath
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

private class Device(name: String, root: Path, backend: SyncBackend) {
    val fs = systemFileSystem()
    val library = Library(root / "library")
    val settings = SettingsFile(fs, root / "settings.json", root / "settings-stamps.json")
    val store = SyncStore(fs, root / "sync")
    val engine = SyncEngine(backend, library, DocPort(), settings, store, HlcClock(name))
}

class SyncEngineTest {

    private val fs = systemFileSystem()
    private val root = Files.createTempDirectory("ar-sync-engine").toString().toPath()
    private val backend = MemoryBackend()

    private val pdf: ByteArray = PdfBuilder()
        .page(width = 595.0, height = 842.0) { text(StandardFont.Helvetica, 12.0, 72.0, 700.0, "Chapter one") }
        .build(compress = true)

    private fun device(name: String): Device = Device(name, root / name, backend)

    @AfterTest
    fun cleanup() {
        fs.deleteRecursively(root, mustExist = false)
    }

    @Test
    fun settingsAndNotesPropagateToTheSecondDevice() = runTest {
        val a = device("A")
        val b = device("B")

        val meta = a.library.import("book.pdf", pdf, now = 1L)
        a.library.saveAnnotations(
            meta.id,
            listOf(
                Annotation(
                    id = "ann-1",
                    page = 1,
                    rect = com.agentreader.mobile.engine.Rect(0.1, 0.2, 0.3, 0.05),
                    text = "quoted",
                    color = "#ffeb3b61",
                    updatedAt = 100L,
                    deviceId = "A",
                ),
            ),
        )
        a.settings.writeValues(mapOf("ocrLang" to "eng", "ttsEngineMode" to "auto"))
        a.settings.writeStamps(mapOf("ocrLang" to Stamp(10, "A"), "ttsEngineMode" to Stamp(10, "A")))

        a.engine.sync()
        val report = b.engine.sync()

        assertEquals("eng", b.settings.readValues()["ocrLang"])
        assertEquals(1, b.library.list().size)
        assertEquals("quoted", b.library.annotations(meta.id).single().text)
        assertTrue(report.pulledDocs >= 1)
    }

    @Test
    fun twoSidedAnnotationEditReportsAConflictAndKeepsTheLaterStamp() = runTest {
        val a = device("A")
        val b = device("B")
        val meta = a.library.import("book.pdf", pdf, now = 1L)
        val original = Annotation(
            id = "ann-1",
            page = 1,
            rect = com.agentreader.mobile.engine.Rect(0.1, 0.2, 0.3, 0.05),
            text = "base",
            color = "#ffeb3b61",
            updatedAt = 100L,
            deviceId = "A",
        )
        a.library.saveAnnotations(meta.id, listOf(original))
        a.engine.sync()
        b.engine.sync()

        a.library.saveAnnotations(meta.id, listOf(original.copy(updatedAt = 200L, deviceId = "A", text = "from A")))
        b.library.saveAnnotations(meta.id, listOf(original.copy(updatedAt = 150L, deviceId = "B", text = "from B")))

        a.engine.sync()
        val report = b.engine.sync()

        assertEquals("from A", b.library.annotations(meta.id).single().text)
        assertTrue(report.docConflicts.any { it.kind == DocConflictKind.ANNOTATION })
    }

    @Test
    fun firstSyncNeverUploadsLocalOnlyOrSecretSettings() = runTest {
        val a = device("A")
        a.settings.writeValues(
            mapOf(
                "ocrLang" to "eng",
                "syncEndpoint" to "https://dav.example.com/",
                "syncPassword" to "s3cret-app-password",
                "aiApiKey" to "sk-live-123",
                "webSearchApiKey" to "tvly-123",
            ),
        )

        a.engine.sync()

        val body = backend.files.getValue("settings/state.json").decodeToString()
        assertTrue(body.contains("ocrLang"), body)
        // Connection details are per device; they must not travel either.
        assertTrue(!body.contains("dav.example.com"), body)
        assertTrue(!body.contains("s3cret-app-password"), body)
        assertTrue(!body.contains("sk-live-123"), body)
        assertTrue(!body.contains("tvly-123"), body)
        // The local file keeps them: they are device-only, not deleted.
        assertEquals("s3cret-app-password", a.settings.readValues()["syncPassword"])
        assertEquals("sk-live-123", a.settings.readValues()["aiApiKey"])
        assertEquals("https://dav.example.com/", a.settings.readValues()["syncEndpoint"])
    }

    @Test
    fun locallyEditedSettingWinsBecauseItCarriesAStamp() = runTest {
        val a = device("A")
        val b = device("B")
        a.settings.writeValues(mapOf("ocrLang" to "eng"))
        a.engine.sync()
        b.engine.sync()
        assertEquals("eng", b.settings.readValues()["ocrLang"])

        // What the settings screen does on save: write, stamping what changed.
        val values = a.settings.readValues().toMutableMap()
        values["ocrLang"] = "chi_sim"
        a.settings.writeValuesChanging(values, HlcClock("A"))

        a.engine.sync()
        b.engine.sync()

        assertEquals("chi_sim", b.settings.readValues()["ocrLang"])
    }

    @Test
    fun unstampedLocalSettingIsStampedOnFirstSync() = runTest {
        val a = device("A")
        a.settings.writeValues(mapOf("ocrLang" to "eng"))

        a.engine.sync()

        assertTrue(a.settings.readStamps().containsKey("ocrLang"))
        val body = backend.files.getValue("settings/state.json").decodeToString()
        assertTrue(body.contains("\"mtimes\""), body)
        assertTrue(body.contains("\"ocrLang\""), body)
    }

    @Test
    fun deletingABookOnOneDeviceDeletesItOnTheOther() = runTest {
        val a = device("A")
        val b = device("B")
        val meta = a.library.import("book.pdf", pdf, now = 1L)
        a.library.saveAnnotations(
            meta.id,
            listOf(Annotation(id = "ann-1", page = 1, rect = com.agentreader.mobile.engine.Rect(0.1, 0.2, 0.3, 0.05), updatedAt = 100L, deviceId = "A")),
        )
        a.engine.sync()
        b.engine.sync()
        assertEquals(1, b.library.list().size)

        a.library.delete(meta.id)
        val deleteReport = a.engine.sync()
        assertTrue(deleteReport.deletedDocs >= 1)

        b.engine.sync()
        assertEquals(0, b.library.list().size)
    }

    @Test
    fun settingsConflictKeepsTheLaterStampOnTheSecondDevice() = runTest {
        val a = device("A")
        val b = device("B")
        a.settings.writeValues(mapOf("ocrLang" to "chi_sim"))
        a.settings.writeStamps(mapOf("ocrLang" to Stamp(10, "A")))
        a.engine.sync()
        b.engine.sync()
        assertEquals("chi_sim", b.settings.readValues()["ocrLang"])

        a.settings.writeValues(mapOf("ocrLang" to "eng"))
        a.settings.writeStamps(mapOf("ocrLang" to Stamp(20, "A")))
        b.settings.writeValues(mapOf("ocrLang" to "jpn"))
        b.settings.writeStamps(mapOf("ocrLang" to Stamp(30, "B")))

        a.engine.sync()
        val report = b.engine.sync()

        assertEquals("jpn", b.settings.readValues()["ocrLang"])
        assertTrue(report.settingsConflicts.any { it.key == "ocrLang" })
    }

    @Test
    fun bookUploadProblemsAreReportedNotSwallowed() = runTest {
        val a = device("A")
        a.library.import("big.pdf", pdf, now = 1L)
        // A device that uploads originals but cannot hold this one in memory.
        val engine = SyncEngine(
            backend = backend,
            library = a.library,
            port = DocPort(),
            settings = a.settings,
            store = a.store,
            clock = HlcClock("A"),
            uploadBooks = true,
        )

        // The stock 150 MB limit is far above the fixture, so nothing is skipped here.
        val report = engine.sync()
        assertTrue(report.bookProblems.isEmpty(), report.bookProblems.toString())
        assertTrue(backend.files.keys.any { it.startsWith("books/") }, backend.files.keys.toString())
    }

    @Test
    fun oversizedOriginalShowsUpInTheReport() = runTest {
        val a = device("A")
        val meta = a.library.import("big.pdf", pdf, now = 1L)
        val engine = SyncEngine(
            backend = backend,
            library = a.library,
            port = DocPort(),
            settings = a.settings,
            store = a.store,
            clock = HlcClock("A"),
            uploadBooks = true,
            bookTransfer = BookTransfer(backend, a.library, maxBytes = 4),
        )

        val report = engine.sync()

        assertEquals(1, report.bookProblems.size, report.bookProblems.toString())
        assertTrue(report.bookProblems.single().contains("未上传"), report.bookProblems.single())
        assertTrue(backend.files.keys.none { it.startsWith("books/") }, "no partial uploads")
        assertTrue(meta.id.isNotEmpty())
    }
}
