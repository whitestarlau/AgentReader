package com.agentreader.mobile.engine

import io.github.yuroyami.kitepdf.core.KiteLocation
import okio.FileSystem
import okio.Path.Companion.toPath
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * EPUB path: a two-chapter book built in memory goes through import → open → text → search →
 * chapter progress. The fixture avoids committing a binary and keeps the test deterministic.
 */
class EpubEngineTest {

    private val fs: FileSystem = systemFileSystem()
    private val root: okio.Path = Files.createTempDirectory("ar-epub-test").toString().toPath()
    private val library = Library(root)
    private val engine = DocumentEngine(library)

    @AfterTest
    fun cleanup() {
        fs.deleteRecursively(root, mustExist = false)
    }

    @Test
    fun opensReadsSearchesAndTracksChapterProgress() {
        val meta = engine.import("sample.epub", buildEpub(), now = 1L)
        assertEquals("epub", meta.ext)

        engine.open(meta.id).use { doc ->
            assertEquals("epub", doc.format)
            assertEquals(2, doc.kite.chapterCount)

            val text = doc.text(KiteLocation(0, 0))
            assertTrue(text.contains("Chapter One", ignoreCase = true), text.take(120))

            val hits = doc.search("needle")
            assertTrue(hits.isNotEmpty(), "expected a hit for 'needle'")
            assertEquals(0, hits.first().chapter)
            assertEquals(0, hits.first().pageInChapter)

            val outline = doc.outline()
            assertTrue(outline.isNotEmpty(), "the nav document should produce outline entries")
        }

        library.saveReading(
            id = meta.id,
            state = ReadingState(chapter = 1, charOffset = 345, pageInChapter = 2, updatedAt = 5L),
            unit = "chapter",
        )
        val chapterFile = fs.read(library.docDir(meta.id) / "reader-chapter.json") { readUtf8() }
        assertTrue(chapterFile.contains("\"chapter\":2"), chapterFile)
        assertEquals(1, library.reading(meta.id)?.chapter)
        assertEquals(345, library.reading(meta.id)?.charOffset, "the exact in-chapter position is lost")
        val docJson = fs.read(library.docDir(meta.id) / "doc.json") { readUtf8() }
        assertTrue(docJson.contains("\"unit\":\"chapter\""), docJson)
    }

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
            add(zip, "OEBPS/nav.xhtml", nav)
            add(zip, "OEBPS/ch1.xhtml", chapter("One", "A needle hides in this line."))
            add(zip, "OEBPS/ch2.xhtml", chapter("Two", "The second chapter has prose."))
        }
        return out.toByteArray()
    }

    private fun add(zip: ZipOutputStream, name: String, text: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(text.toByteArray())
        zip.closeEntry()
    }

    private fun chapter(title: String, body: String): String = """
        <?xml version="1.0" encoding="UTF-8"?>
        <html xmlns="http://www.w3.org/1999/xhtml">
          <head><title>Chapter $title</title></head>
          <body>
            <h1>Chapter $title</h1>
            <p>$body</p>
            <p>Reflowable text, chapter $title, paragraph two.</p>
          </body>
        </html>
    """.trimIndent()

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
            <dc:identifier id="id">urn:uuid:agentreader-test</dc:identifier>
            <dc:title>Test Book</dc:title>
            <dc:language>en</dc:language>
          </metadata>
          <manifest>
            <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
            <item id="c1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
            <item id="c2" href="ch2.xhtml" media-type="application/xhtml+xml"/>
          </manifest>
          <spine>
            <itemref idref="c1"/>
            <itemref idref="c2"/>
          </spine>
        </package>
    """.trimIndent()

    private val nav = """
        <?xml version="1.0" encoding="UTF-8"?>
        <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
          <head><title>Contents</title></head>
          <body>
            <nav epub:type="toc">
              <ol>
                <li><a href="ch1.xhtml">Chapter One</a></li>
                <li><a href="ch2.xhtml">Chapter Two</a></li>
              </ol>
            </nav>
          </body>
        </html>
    """.trimIndent()
}
