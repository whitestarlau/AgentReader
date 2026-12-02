package com.agentreader.mobile.sync

import com.agentreader.mobile.engine.Library
import okio.ByteString.Companion.toByteString

/**
 * The original files, kept beside the notes as `books/{title} [{docId}].{ext}`.
 *
 * The upload is opt-in (the desktop app defaults it off): notes are tiny, books are not.
 * A download verifies the content hash against the doc id, so a half-uploaded or rewritten
 * file never replaces the local original.
 */
class BookTransfer(
    private val backend: SyncBackend,
    private val library: Library,
) {
    suspend fun upload(docId: String): Boolean {
        val meta = library.meta(docId) ?: return false
        val bytes = library.readBytes(docId) ?: return false
        val ext = meta.ext ?: "pdf"
        backend.mkdir("books")
        backend.put("books/${remoteName(meta.displayTitle(), docId, ext)}", bytes)
        return true
    }

    suspend fun download(docId: String): Boolean {
        val meta = library.meta(docId)
        val ext = meta?.ext ?: "pdf"
        val entries = backend.list("books").filter { !it.isDirectory }
        val match = entries.firstOrNull { it.path.endsWith("[$docId].$ext") }
            ?: entries.firstOrNull { it.path.contains("[$docId]") }
            ?: entries.firstOrNull { it.path.substringAfterLast('/') == "$docId.$ext" }
            ?: return false
        val bytes = backend.get(match.path) ?: return false
        if (bytes.toByteString().sha256().hex().take(16) != docId) return false
        val actualExt = match.path.substringAfterLast('.', ext)
        library.writeOriginal(docId, bytes, actualExt)
        return true
    }

    companion object {
        /** Windows-safe, and never empty; the doc id keeps it unique. */
        fun remoteName(title: String, docId: String, ext: String): String {
            val safe = title
                .replace(Regex("""[\\/:*?"<>|]"""), "_")
                .trim()
                .ifEmpty { docId }
            return "$safe [$docId].$ext"
        }
    }
}
