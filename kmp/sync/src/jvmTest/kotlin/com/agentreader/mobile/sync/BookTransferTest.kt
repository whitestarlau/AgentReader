package com.agentreader.mobile.sync

import com.agentreader.mobile.engine.ATOMIC_TEMP_SUFFIX
import com.agentreader.mobile.engine.Library
import com.agentreader.mobile.engine.systemFileSystem
import java.nio.file.Files
import okio.Path
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Original-file transfer: it must verify the hash, never replace a good local copy with a bad
 * remote one, and refuse work that would exhaust memory instead of crashing the sync.
 */
class BookTransferTest {

    private val fs = systemFileSystem()
    private val root: Path = Files.createTempDirectory("ar-books").toString().toPath()
    private val backend = MemoryBackend()

    @AfterTest
    fun cleanup() {
        fs.deleteRecursively(root, mustExist = false)
    }

    private val pdf = "%PDF-1.7 transfer".encodeToByteArray()

    @Test
    fun uploadThenDownloadOnAnotherDeviceRoundTrips() = runTest {
        val a = Library(root / "a")
        val meta = a.import("论文 [draft].pdf", pdf, now = 1L)

        val uploaded = BookTransfer(backend, a).upload(meta.id)
        assertTrue(uploaded is TransferResult.Success, uploaded.toString())
        assertTrue(backend.files.keys.any { it.contains("[${meta.id}]") }, backend.files.keys.toString())

        val b = Library(root / "b")
        // A cloud-only entry on device B: notes only, no bytes.
        b.import("论文 [draft].pdf", pdf, now = 1L).also { fs.delete(b.originalFile(it.id)!!) }
        assertTrue(!b.hasOriginal(meta.id))

        val downloaded = BookTransfer(backend, b).download(meta.id)

        assertTrue(downloaded is TransferResult.Success, downloaded.toString())
        assertEquals(pdf.toList(), b.readBytes(meta.id)?.toList())
    }

    @Test
    fun largeBookStreamsBothWays() = runTest {
        // 24 MB: big enough that the old ByteArray path would hold two copies, small enough to run fast.
        val size = 24 * 1024 * 1024
        val payload = ByteArray(size) { index -> (index % 251).toByte() }
        val a = Library(root / "large-a")
        val meta = a.import("scan.pdf", payload, now = 1L)

        val upload = BookTransfer(backend, a).upload(meta.id)
        assertTrue(upload is TransferResult.Success, upload.toString())
        val stored = backend.files.values.single()
        assertEquals(size, stored.size, "the remote must get every byte")

        val b = Library(root / "large-b")
        b.import("scan.pdf", payload, now = 1L).also { fs.delete(b.originalFile(it.id)!!) }
        val download = BookTransfer(backend, b).download(meta.id)

        assertTrue(download is TransferResult.Success, download.toString())
        assertEquals(size.toLong(), b.sizeOf(meta.id), "the local original must be complete")
        // Working copies must not survive a successful transfer.
        assertTrue(
            fs.list(b.docDir(meta.id)).none { it.name.endsWith(ATOMIC_TEMP_SUFFIX) },
            fs.list(b.docDir(meta.id)).map { it.name }.toString(),
        )
    }

    @Test
    fun oversizedBookIsSkippedWithAReason() = runTest {
        val library = Library(root / "big")
        val meta = library.import("scan.pdf", pdf, now = 1L)

        val small = BookTransfer(backend, library, maxBytes = 4)
        val upload = small.upload(meta.id)

        assertTrue(upload is TransferResult.Skipped, upload.toString())
        assertTrue((upload as TransferResult.Skipped).reason.contains("未上传"), upload.reason)
        assertTrue(backend.files.isEmpty(), "nothing may be uploaded for an oversized book")
    }

    @Test
    fun corruptRemoteFileIsRejectedAndTheLocalCopySurvives() = runTest {
        val library = Library(root / "corrupt")
        val meta = library.import("book.pdf", pdf, now = 1L)
        // Remote copy with the right name but the wrong bytes (interrupted upload, edited file).
        backend.files["books/book [${meta.id}].pdf"] = "%PDF-1.7 something else".encodeToByteArray()

        val result = BookTransfer(backend, library).download(meta.id)

        assertTrue(result is TransferResult.Failed, result.toString())
        assertTrue((result as TransferResult.Failed).reason.contains("校验"), result.reason)
        assertEquals(pdf.toList(), library.readBytes(meta.id)?.toList())
    }

    @Test
    fun missingRemoteOriginalIsReported() = runTest {
        val library = Library(root / "missing")
        val meta = library.import("book.pdf", pdf, now = 1L)

        val result = BookTransfer(backend, library).download(meta.id)

        assertTrue(result is TransferResult.Failed)
        assertTrue((result as TransferResult.Failed).reason.contains("远端"), result.reason)
    }

    @Test
    fun remoteNamesStayFilesystemSafe() {
        assertEquals("a_b_c [abc].pdf", BookTransfer.remoteName("a/b:c", "abc", "pdf"))
        assertEquals("abc [abc].epub", BookTransfer.remoteName("   ", "abc", "epub"))
    }
}
