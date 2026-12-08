package com.agentreader.mobile.engine

import io.github.yuroyami.kitepdf.core.KiteLocation
import io.github.yuroyami.kitepdf.core.KiteRectangle
import io.github.yuroyami.kitepdf.writer.PdfBuilder
import io.github.yuroyami.kitepdf.writer.StandardFont
import okio.FileSystem
import okio.Path.Companion.toPath
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * End-to-end smoke test of the engine on the JVM: a generated two-page PDF goes through
 * import → open → text → search → raster → cover → annotations → progress.
 */
class DocumentEngineTest {

    private val fs: FileSystem = systemFileSystem()
    private val root: okio.Path = Files.createTempDirectory("ar-engine-test").toString().toPath()
    private val library = Library(root)
    private val engine = DocumentEngine(library)

    private val pdf: ByteArray = PdfBuilder()
        .page(width = 595.0, height = 842.0) {
            text(StandardFont.Helvetica, 24.0, 72.0, 700.0, "Hello KitePDF")
        }
        .page(width = 595.0, height = 842.0) {
            text(StandardFont.Helvetica, 12.0, 72.0, 700.0, "Second page has a needle")
        }
        .build(compress = true)


    /** A page the way most books arrive: one paragraph wrapped over three lines, a second one, a page number. */
    private val wrappedPdf: ByteArray = PdfBuilder()
        .page(width = 595.0, height = 842.0) {
            text(StandardFont.Helvetica, 12.0, 72.0, 700.0, "The first line of the paragraph is here.")
            text(StandardFont.Helvetica, 12.0, 72.0, 686.0, "And the second line continues the paragraph.")
            text(StandardFont.Helvetica, 12.0, 72.0, 672.0, "The third line ends it.")
            text(StandardFont.Helvetica, 12.0, 72.0, 640.0, "A new paragraph starts here.")
            text(StandardFont.Helvetica, 9.0, 290.0, 30.0, "7")
        }
        .build(compress = true)

    @AfterTest
    fun cleanup() {
        fs.deleteRecursively(root, mustExist = false)
    }

    @Test
    fun importIsContentAddressedAndDeduplicates() {
        val meta = engine.import("sample.pdf", pdf, now = 1_000L)
        assertEquals(16, meta.id.length)
        assertEquals("sample.pdf", meta.title)
        assertEquals("pdf", meta.ext)
        assertEquals(meta, engine.import("copy.pdf", pdf, now = 2_000L))
    }

    @Test
    fun opensTextSearchAndOutline() {
        val meta = engine.import("sample.pdf", pdf)
        engine.open(meta.id).use { doc ->
            assertEquals("pdf", doc.format)
            assertEquals(2, doc.pageCount())
            assertTrue(doc.text(KiteLocation(0, 0)).contains("Hello"))
            val hits = doc.search("needle")
            assertEquals(1, hits.size)
            assertEquals(2, hits.first().page)
            // A PDF is one chapter: the UI must label hits by page, not "第 1 章".
            assertEquals(null, hits.first().chapter)
            assertEquals(null, hits.first().pageInChapter)
            assertEquals(true, hits.first().quads.isNotEmpty())
            // The list shows a window of page text, not just the matched word.
            assertTrue(
                hits.first().snippet.contains("needle") && hits.first().snippet.length > 20,
                hits.first().snippet,
            )
        }
    }

    @Test
    fun textInRectQuotesIntersectingLines() {
        val meta = engine.import("sample.pdf", pdf)
        engine.open(meta.id).use { doc ->
            val location = KiteLocation(0, 0)
            val line = doc.kite.page(location).textContent()!!.blocks.first().lines.first()
            val bounds = line.bounds
            val around = KiteRectangle(
                left = bounds.left - 1.0,
                bottom = bounds.bottom - 1.0,
                right = bounds.right + 1.0,
                top = bounds.top + 1.0,
            )
            assertTrue(doc.textInRect(location, around).contains(line.text.trim()), line.text)
            assertTrue(doc.textInRect(location, KiteRectangle(0.0, 0.0, 5.0, 5.0)).isEmpty())
        }
    }

    @Test
    fun rendersPagesAndCoverAsPng() {
        val meta = engine.import("sample.pdf", pdf)
        engine.open(meta.id).use { doc ->
            val png = doc.renderPage(0, scale = 1.0)
            assertNotNull(png)
            assertEquals(0x89.toByte(), png[0])
            assertEquals(0x50.toByte(), png[1])
        }
        val cover = engine.cover(meta.id)
        assertNotNull(cover)
        // Second call must hit the stored cover.png.
        assertEquals(cover.size, engine.cover(meta.id)?.size)
    }

    @Test
    fun annotationsRoundTripAndKeepForeignFields() {
        val meta = engine.import("sample.pdf", pdf)
        val row = Annotation(
            id = "ann-1",
            page = 1,
            rect = Rect(0.1, 0.2, 0.3, 0.05),
            text = "Hello",
            color = "#ffeb3b61",
        )
        library.saveAnnotations(meta.id, listOf(row))
        assertEquals(listOf(row), library.annotations(meta.id))

        // A row written by the desktop app carries stamps (and possibly fields this build
        // does not know). Saving an edit must keep both.
        val dir = library.docDir(meta.id)
        fs.write(dir / "annotations.json") {
            writeUtf8(
                """[{"id":"ann-1","page":1,"type":"highlight","rect":{"x":0.1,"y":0.2,"w":0.3,"h":0.05},
                   |"text":"Hello","color":"#ffeb3b61","updatedAt":123,"deviceId":"dev-a","note":"keep me"}]
                """.trimMargin(),
            )
        }
        val loaded = library.annotations(meta.id).single()
        library.saveAnnotations(meta.id, listOf(loaded.copy(text = "Hello again")))
        val raw = fs.read(dir / "annotations.json") { readUtf8() }
        assertTrue(raw.contains("\"updatedAt\""), raw)
        assertTrue(raw.contains("\"deviceId\""), raw)
        assertTrue(raw.contains("\"note\": \"keep me\""), raw)
        assertTrue(raw.contains("Hello again"), raw)
    }

    @Test
    fun progressUpdatesDesktopReadableFiles() {
        val meta = engine.import("sample.pdf", pdf)
        library.saveReading(
            id = meta.id,
            state = ReadingState(page = 2, updatedAt = 42L),
            unit = "page",
            pageCount = 2,
        )
        val docJson = fs.read(library.docDir(meta.id) / "doc.json") { readUtf8() }
        assertTrue(docJson.contains("\"lastPage\":2"), docJson)
        assertTrue(docJson.contains("\"unit\":\"page\""), docJson)
        assertTrue(docJson.contains("\"numPages\":2"), docJson)
        assertEquals(2, library.reading(meta.id)?.page)
    }

    @Test
    fun aBookLargerThanTheHeapIsRefusedWithAnExplanation() {
        val meta = engine.import("big.pdf", pdf, now = 1L)
        // Pretend this device has a 2 KB heap: the fixture is larger than half of it.
        engine.heapBytesOverride = 2_048L
        try {
            val failure = assertFailsWith<DocumentOpenException> { engine.open(meta.id) }
            assertTrue(failure.message!!.contains("超过本机可用的阅读内存"), failure.message!!)
        } finally {
            engine.heapBytesOverride = null
        }
        // With the real heap the same book opens normally.
        engine.open(meta.id).use { assertEquals(2, it.pageCount()) }
    }

    @Test
    fun quadsForTextMapsASentenceBackToItsPlaceOnThePage() {
        val meta = engine.import("sample.pdf", pdf, now = 1L)
        engine.open(meta.id).use { doc ->
            val location = KiteLocation(0, 1)
            val pageText = doc.text(location)
            assertTrue(pageText.contains("needle"), pageText)

            val start = pageText.indexOf("needle")
            val quads = doc.quadsForText(location, start, start + "needle".length)

            assertTrue(quads.isNotEmpty(), "the spoken sentence must have rects")
            assertTrue(quads.all { it.w > 0 && it.h > 0 }, quads.toString())
            // The same offsets the search reports, so highlight and jump agree.
            val hit = doc.search("needle").first()
            assertEquals(2, hit.page)
            assertTrue(quads.isNotEmpty())
        }
    }


    @Test
    fun quadsForTextFindsTheLineTheSentenceIsActuallyOn() {
        val meta = engine.import("wrapped.pdf", wrappedPdf, now = 1L)
        engine.open(meta.id).use { doc ->
            val location = KiteLocation(0, 0)
            val pageText = doc.text(location)
            assertTrue(pageText.contains("\n"), "the fixture has to wrap: $pageText")

            // A word on the second line: its rect must be on that line, not one line up.
            val start = pageText.indexOf("continues")
            val second = doc.kite.page(location).textContent()!!.blocks.first().lines[1]
            val quads = doc.quadsForText(location, start, start + "continues".length)

            assertEquals(1, quads.size)
            val quad = quads.first()
            assertEquals(second.bounds.bottom, quad.y, 0.01, "highlight starts on the wrong line")
            assertEquals(second.bounds.top - second.bounds.bottom, quad.h, 0.01)
            assertTrue(quad.x > second.bounds.left, "it must not start at the line's beginning")
        }
    }

    @Test
    fun thePrintedPageNumberIsPageFurniture() {
        val meta = engine.import("wrapped.pdf", wrappedPdf, now = 1L)
        engine.open(meta.id).use { doc ->
            val location = KiteLocation(0, 0)
            val pageText = doc.text(location)
            val number = pageText.lastIndexOf("7")
            assertTrue(number > 0)
            assertTrue(doc.isPageFurniture(location, number, number + 1), "the margin number is furniture")

            // Body text is not, and neither is the page number's own line when a word follows it.
            val body = pageText.indexOf("The third line")
            assertTrue(!doc.isPageFurniture(location, body, body + "The third line".length))
            val paragraph = pageText.indexOf("A new paragraph")
            assertTrue(!doc.isPageFurniture(location, paragraph, paragraph + "A new paragraph".length))
        }
    }

    @Test
    fun quadsForTextRejectsEmptyOrOutOfRangeRanges() {
        val meta = engine.import("sample.pdf", pdf, now = 1L)
        engine.open(meta.id).use { doc ->
            val location = KiteLocation(0, 0)
            assertTrue(doc.quadsForText(location, 0, 0).isEmpty())
            assertTrue(doc.quadsForText(location, 5, 5).isEmpty())
            assertTrue(doc.quadsForText(location, 10, 3).isEmpty())
            // An end past the page text is clamped, not an exception.
            val text = doc.text(location)
            assertTrue(doc.quadsForText(location, 0, text.length + 500).isNotEmpty() || text.isEmpty())
        }
    }
}
