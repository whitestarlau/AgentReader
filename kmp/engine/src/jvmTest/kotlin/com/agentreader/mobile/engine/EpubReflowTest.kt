package com.agentreader.mobile.engine

import io.github.yuroyami.kitepdf.core.KiteLocation
import io.github.yuroyami.kitepdf.document.KiteDoc
import io.github.yuroyami.kitepdf.epub.EpubDocument
import io.github.yuroyami.kitepdf.epub.EpubSettings
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Reflowable EPUB layout is a function of the page size KitePDF is asked to lay out into, not of the
 * book alone. That is the property the reader needs to follow the window: a phone-width page and a
 * desktop-width page must break the same chapter differently, while the reading position and the
 * highlights, which are anchored to characters rather than to pages, have to land on the same words.
 *
 * The numbers are not asserted (they depend on the fonts available to the machine); the shape of the
 * relationship is: narrower page → more pages, and a text range found before a re-layout is found
 * again after it.
 */
class EpubReflowTest {

    private val narrow = EpubSettings(pageWidth = 390.0, pageHeight = 760.0)
    private val wide = EpubSettings(pageWidth = 790.0, pageHeight = 854.0)

    @Test
    fun pageSizeChangesPagination() {
        val bytes = buildEpub()
        val narrowDoc = open(bytes, narrow)
        val wideDoc = open(bytes, wide)
        try {
            val narrowPages = narrowDoc.pageCount
            val widePages = wideDoc.pageCount
            assertTrue(narrowPages > widePages, "narrow=$narrowPages wide=$widePages")

            // Same first page (the title), different content on the second: the break moved.
            val narrowSecond = narrowDoc.page(KiteLocation(0, 1)).textContent().plainText
            val wideSecond = wideDoc.page(KiteLocation(0, 1)).textContent().plainText
            assertNotEquals(narrowSecond, wideSecond)

            // The narrow page holds less text than the wide one.
            assertTrue(
                narrowSecond.length < wideSecond.length,
                "narrow=${narrowSecond.length} wide=${wideSecond.length}",
            )
        } finally {
            narrowDoc.close()
            wideDoc.close()
        }
    }

    @Test
    fun textRangeSurvivesAReflow() {
        val bytes = buildEpub()
        val doc = open(bytes, narrow)
        try {
            doc.prepareChapter(0)
            val pageText = doc.page(KiteLocation(0, 1)).textContent().plainText
            assertTrue(pageText.length > 120, "the fixture should be long enough to cut")

            val start = 40
            val end = 100
            val quoted = pageText.substring(start, end)
            val range = assertNotNull(doc.textRangeOf(KiteLocation(0, 1), start, end), "no text range")

            // Re-layout the already parsed book at a desktop width, as a resize would.
            val wider = doc.withPageSize(790.0, 854.0)
            try {
                val hits = assertNotNull(wider.locate(range), "the range was lost")
                assertTrue(hits.hits.isNotEmpty(), "no hit for the remembered range")
                assertTrue(!hits.repaired, "the range had to be repaired, so it did not match exactly")

                val hitPage = assertNotNull(hits.hits.first().location).page
                val found = wider.page(KiteLocation(0, hitPage)).textContent().plainText
                assertTrue(
                    squash(found).contains(squash(quoted)),
                    "the quoted words are not on the page the range landed on",
                )
            } finally {
                wider.close()
            }
        } finally {
            doc.close()
        }
    }

    @Test
    fun scrolledFlowIsOneColumnPerChapter() {
        val bytes = buildEpub()
        for (width in listOf(390.0, 790.0)) {
            val doc = KiteDoc.open(
                bytes,
                "",
                EpubSettings(pageWidth = width, pageHeight = 760.0, scrolled = true),
            ) as EpubDocument
            try {
                doc.prepareChapter(0)
                assertEquals(1, doc.pageCountIn(0), "a scrolled chapter is one continuous column")
                assertTrue(
                    doc.page(KiteLocation(0, 0)).displayHeight > 760.0,
                    "a scrolled column is taller than the viewport",
                )
            } finally {
                doc.close()
            }
        }
    }

    private fun open(bytes: ByteArray, settings: EpubSettings): EpubDocument =
        KiteDoc.open(bytes, "", settings) as EpubDocument

    private fun squash(text: String): String = text.replace(Regex("\\s+"), "")

    /** One chapter of ~300 paragraphs: long enough that a page break has to happen somewhere. */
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
            add(zip, "OEBPS/ch1.xhtml", chapter())
        }
        return out.toByteArray()
    }

    private fun add(zip: ZipOutputStream, name: String, text: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(text.toByteArray())
        zip.closeEntry()
    }

    private fun chapter(): String {
        val paragraphs = (1..300).joinToString("\n") { index ->
            "<p>第 $index 段：重排的意思是同一段文字随着纸张的宽窄换行，" +
                "页码会变，段落不会。选中的句子也要跟着它自己的字走，而不是跟着第几页走。</p>"
        }
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <html xmlns="http://www.w3.org/1999/xhtml">
              <head><title>Reflow</title></head>
              <body>
                <h1>Reflow</h1>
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
            <dc:identifier id="id">urn:uuid:agentreader-reflow</dc:identifier>
            <dc:title>Reflow Book</dc:title>
            <dc:language>zh</dc:language>
          </metadata>
          <manifest>
            <item id="c1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
          </manifest>
          <spine>
            <itemref idref="c1"/>
          </spine>
        </package>
    """.trimIndent()
}
