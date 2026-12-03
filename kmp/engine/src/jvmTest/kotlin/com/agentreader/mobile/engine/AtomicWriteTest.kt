package com.agentreader.mobile.engine

import java.nio.file.Files
import okio.ByteString.Companion.toByteString
import okio.Path
import okio.Path.Companion.toPath
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The library is shared with the Electron build, so a torn write is a corrupt book for every
 * device (and a sync would carry the corruption around). These tests pin the crash-safety rules.
 */
class AtomicWriteTest {

    private val fs = systemFileSystem()
    private val root: Path = Files.createTempDirectory("ar-atomic").toString().toPath()

    @AfterTest
    fun cleanup() {
        fs.deleteRecursively(root, mustExist = false)
    }

    private fun workingCopies(dir: Path): List<Path> =
        if (!fs.exists(dir)) emptyList() else fs.list(dir).filter { it.name.endsWith(ATOMIC_TEMP_SUFFIX) }

    @Test
    fun writeLeavesNoWorkingCopyBehind() {
        val target = root / "doc.json"
        fs.writeAtomicallyUtf8(target, """{"title":"书"}""")

        assertEquals("""{"title":"书"}""", fs.read(target) { readUtf8() })
        assertTrue(workingCopies(root).isEmpty(), "no ${ATOMIC_TEMP_SUFFIX} may survive a write")
    }

    @Test
    fun writeCreatesMissingDirectories() {
        val target = root / "abc123" / "annotations.json"
        fs.writeAtomicallyUtf8(target, "[]")
        assertEquals("[]", fs.read(target) { readUtf8() })
    }

    @Test
    fun aLeftoverWorkingCopyDoesNotAffectReaders() {
        // Simulate the crash: the working copy exists, the rename never happened.
        val target = root / "doc.json"
        fs.writeAtomicallyUtf8(target, """{"v":1}""")
        fs.write(root / ("doc.json" + ATOMIC_TEMP_SUFFIX)) { writeUtf8("""{"v":2""") }

        assertEquals("""{"v":1}""", fs.read(target) { readUtf8() }, "readers must see the last complete write")
    }

    @Test
    fun openingTheLibrarySweepsLeftoverWorkingCopies() {
        val docDir = root / "abc123"
        fs.createDirectories(docDir)
        fs.writeAtomicallyUtf8(docDir / "original.pdf", "%PDF-1.7")
        fs.write(docDir / ("doc.json" + ATOMIC_TEMP_SUFFIX)) { writeUtf8("""{"hal""" ) }
        fs.write(root / ("stray" + ATOMIC_TEMP_SUFFIX)) { writeUtf8("junk") }

        Library(root)

        assertTrue(workingCopies(docDir).isEmpty(), "the library should clean its own directory")
        assertTrue(fs.exists(docDir / "original.pdf"), "real files are untouched")
    }

    @Test
    fun importingFromAPathMatchesImportingFromBytes() {
        val library = Library(root.resolve("from-path"))
        val payload = "%PDF-1.7 streamed import".encodeToByteArray()
        val source = root / "incoming.pdf"
        fs.write(source) { write(payload) }

        val meta = library.import("streamed.pdf", source)

        assertEquals(payload.toByteString().sha256().hex().take(16), meta.id)
        assertEquals("pdf", meta.ext)
        assertEquals(payload.size.toLong(), meta.sizeBytes)
        assertEquals(payload.toList(), library.readBytes(meta.id)?.toList())
        assertTrue(workingCopies(library.docDir(meta.id)).isEmpty(), "no working copy may survive")

        // Same content, different file name: the hash is the identity, so this is the same book.
        val again = library.import("renamed.pdf", source)
        assertEquals(meta.id, again.id)
        assertEquals(1, library.list().size)
    }

    @Test
    fun savingProgressAndAnnotationsStayReadableAfterManyWrites() {
        val library = Library(root)
        val meta = library.import("book.pdf", "%PDF-1.7 fake".encodeToByteArray(), now = 1L)

        repeat(20) { round ->
            library.saveReading(
                meta.id,
                ReadingState(chapter = 0, page = round + 1, updatedAt = round.toLong()),
                unit = "page",
                pageCount = 20,
            )
            library.saveAnnotations(
                meta.id,
                listOf(
                    Annotation(
                        id = "a$round",
                        page = round + 1,
                        rect = Rect(0.1, 0.1, 0.2, 0.02),
                        updatedAt = round.toLong(),
                    ),
                ),
            )
        }

        assertEquals(20, library.reading(meta.id)?.page)
        assertEquals(1, library.annotations(meta.id).size)
        assertTrue(workingCopies(library.docDir(meta.id)).isEmpty())
        assertFalse(fs.exists(library.docDir(meta.id) / ("doc.json" + ATOMIC_TEMP_SUFFIX)))
    }
}
