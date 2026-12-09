package com.agentreader.mobile.ui

import com.agentreader.mobile.engine.DocumentEngine
import com.agentreader.mobile.engine.Library
import com.agentreader.mobile.engine.ReadingState
import com.agentreader.mobile.engine.systemFileSystem
import io.github.yuroyami.kitepdf.core.KiteBookmark
import io.github.yuroyami.kitepdf.core.KiteLocation
import io.github.yuroyami.kitepdf.epub.EpubDocument
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toPath
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A reflowable book is typeset into the area it will be drawn in: the reader measures the stage and
 * asks for the book again at that size. What has to hold is that the page size actually reaches
 * KitePDF, that the same text is broken differently, and that the reading position travels as a
 * bookmark rather than as a page number (a page number means nothing after a reflow).
 */
class ReaderReflowTest {

    private val root: okio.Path = Files.createTempDirectory("ar-reflow").toString().toPath()
    private val engine = DocumentEngine(Library(root))

    @AfterTest
    fun cleanup() {
        systemFileSystem().deleteRecursively(root, mustExist = false)
    }

    @Test
    fun reflowLaysTheBookOutIntoTheReadingAreaAndKeepsThePosition() = runBlocking {
        val meta = engine.import("reflow.epub", buildEpub())
        val state = ReaderAppState(engine, this)

        state.openNow(meta.id)
        val before = state.opened ?: error("the fixture did not open")
        assertTrue(before.isEpub, "the fixture is a reflowable book")
        val defaultPages = before.pageCount()
        val defaultPageChars = before.text(KiteLocation(0, 0)).length
        assertEquals(null, state.pageSize, "nothing has measured the reader yet")

        val bookmark = KiteBookmark.Flow(chapter = 1, charOffset = 120)
        state.reflow(width = 320.0, height = 640.0, at = bookmark)

        val after = state.opened ?: error("the reflow lost the document")
        assertNotSame(before, after, "a new page size means a new document")

        val settings = (after.kite as EpubDocument).settings
        assertEquals(320.0, settings.pageWidth)
        assertEquals(640.0, settings.pageHeight)
        // A tenth of a phone page would be 36 pt, so the margin follows the width, with a floor.
        assertEquals(18.0, settings.margin)

        // The book was paginated afresh: neither the page count nor the break on page one survived.
        // (Direction is not asserted: the page is narrower *and* its margins shrank with it, and both
        // move the page breaks.)
        assertNotEquals(defaultPages, after.pageCount(), "same page count, so nothing was re-laid out")
        assertNotEquals(
            defaultPageChars,
            after.text(KiteLocation(0, 0)).length,
            "the first page holds the same text, so the lines did not break differently",
        )
        assertEquals(ReaderPageSize(320.0, 640.0), state.pageSize)

        // The position comes back as the bookmark the reader handed over, once.
        assertEquals(bookmark, state.takeRestoreBookmark(meta.id))
        assertNull(state.takeRestoreBookmark(meta.id), "a restore position is handed out once")
    }

    @Test
    fun theSameSizeIsNotLaidOutTwice() = runBlocking {
        val meta = engine.import("reflow.epub", buildEpub())
        val state = ReaderAppState(engine, this)

        state.openNow(meta.id)
        state.reflow(width = 500.0, height = 800.0, at = KiteBookmark.Flow(0, 0))
        val settled = state.opened
        state.takeRestoreBookmark(meta.id)

        // The measurement repeats on every recomposition; the second one must not reopen the book.
        state.reflow(width = 500.0, height = 800.0, at = KiteBookmark.Flow(0, 40))
        assertEquals(settled, state.opened, "the same page size is already laid out")
        assertNull(state.takeRestoreBookmark(meta.id), "nothing was reopened, so nothing is pending")
    }

    @Test
    fun leavingTheReaderSavesTheEpubPositionInsideTheChapter() = runBlocking {
        val meta = engine.import("resume.epub", buildEpub())
        val state = ReaderAppState(engine, this)

        state.openNow(meta.id)
        val doc = state.opened ?: error("the fixture did not open")
        val bookmark = KiteBookmark.Flow(chapter = 1, charOffset = 120)
        state.attachPositionSource(doc) { bookmark }

        // Pressing back immediately after a page turn used to lose the position because the
        // scroll-settle save had not fired yet.
        state.backToShelf()
        assertNull(state.opened)

        val saved = engine.library.reading(meta.id)
        assertEquals(1, saved?.chapter)
        assertEquals(120, saved?.charOffset, "the in-chapter offset was not persisted")

        val refreshed = engine.library.meta(meta.id) ?: error("metadata disappeared")
        assertEquals(bookmark, reopenBookmark(engine, refreshed, isEpub = true))
    }

    @Test
    fun aDesktopOnlyChapterIsUsedWhenTheEngineHasNoReadingFile() = runBlocking {
        val meta = engine.import("synced.epub", buildEpub())
        // A book read in the desktop app has doc.json/reader-chapter.json but no reading.json.
        engine.library.saveReading(
            meta.id,
            ReadingState(chapter = 1, updatedAt = 5L),
            unit = "chapter",
        )
        systemFileSystem().delete(engine.library.docDir(meta.id) / "reading.json", mustExist = false)

        val refreshed = engine.library.meta(meta.id) ?: error("metadata disappeared")
        assertEquals(2, refreshed.chapter, "reader-chapter.json was not mirrored into the metadata")
        assertEquals(KiteBookmark.Flow(1, 0), reopenBookmark(engine, refreshed, isEpub = true))
    }

    @Test
    fun aRestorePositionBelongsToItsBook() = runBlocking {
        val meta = engine.import("reflow.epub", buildEpub())
        val state = ReaderAppState(engine, this)

        state.openNow(meta.id)
        state.reflow(width = 420.0, height = 700.0, at = KiteBookmark.Flow(0, 10))

        assertNull(state.takeRestoreBookmark("some-other-book"), "another book keeps its own position")
    }

    /** Two chapters of enough paragraphs that a page break has to fall somewhere. */
    private fun buildEpub(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            val mime = "application/epub+zip".toByteArray()
            zip.putNextEntry(
                ZipEntry("mimetype").apply {
                    method = ZipEntry.STORED
                    size = mime.size.toLong()
                    crc = CRC32().apply { update(mime) }.value
                },
            )
            zip.write(mime)
            zip.closeEntry()

            add(zip, "META-INF/container.xml", container)
            add(zip, "OEBPS/content.opf", opf)
            add(zip, "OEBPS/ch1.xhtml", chapter("一"))
            add(zip, "OEBPS/ch2.xhtml", chapter("二"))
        }
        return out.toByteArray()
    }

    private fun add(zip: ZipOutputStream, name: String, text: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(text.toByteArray())
        zip.closeEntry()
    }

    private fun chapter(title: String): String {
        val paragraphs = (1..120).joinToString("\n") { index ->
            "<p>第 $index 段：同一段文字随着纸张的宽窄换行，页码会变，段落不会。" +
                "选中的句子要跟着它自己的字走，而不是跟着第几页走。</p>"
        }
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <html xmlns="http://www.w3.org/1999/xhtml">
              <head><title>第 $title 章</title></head>
              <body>
                <h1>第 $title 章</h1>
                $paragraphs
              </body>
            </html>
        """.trimIndent()
    }

    private val container = """
        <?xml version="1.0" encoding="UTF-8"?>
        <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
          <rootfiles>
            <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
          </rootfiles>
        </container>
    """.trimIndent()

    private val opf = """
        <?xml version="1.0" encoding="UTF-8"?>
        <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">
          <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
            <dc:identifier id="id">urn:uuid:agentreader-ui-reflow</dc:identifier>
            <dc:title>Reflow Book</dc:title>
            <dc:language>zh</dc:language>
          </metadata>
          <manifest>
            <item id="c1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
            <item id="c2" href="ch2.xhtml" media-type="application/xhtml+xml"/>
          </manifest>
          <spine>
            <itemref idref="c1"/>
            <itemref idref="c2"/>
          </spine>
        </package>
    """.trimIndent()
}
