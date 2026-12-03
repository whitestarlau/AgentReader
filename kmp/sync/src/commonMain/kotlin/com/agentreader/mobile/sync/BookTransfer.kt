package com.agentreader.mobile.sync

import com.agentreader.mobile.engine.Library
import okio.HashingSink
import okio.buffer

/** What happened to one original file, so the sync report can say "uploaded / skipped / failed". */
sealed interface TransferResult {
    data object Success : TransferResult
    /** Deliberately not transferred (too large for the current in-memory path, or missing). */
    data class Skipped(val reason: String) : TransferResult
    data class Failed(val reason: String) : TransferResult

    val ok: Boolean get() = this is Success
}

/**
 * The original files, kept beside the notes as `books/{title} [{docId}].{ext}`.
 *
 * The upload is opt-in (the desktop app defaults it off): notes are tiny, books are not.
 * A download verifies the content hash against the doc id, so a half-uploaded or rewritten
 * file never replaces the local original.
 *
 * Both directions stream (Ktor channel ↔ okio), so a 400 MB scan costs a buffer, not a copy of the
 * whole file in memory. [maxBytes] is a guard for hosts that want a cap (0 = no cap); the real
 * limit is on the reading side, where opening a document still needs it in memory.
 */
class BookTransfer(
    private val backend: SyncBackend,
    private val library: Library,
    private val maxBytes: Long = 0L,
) {
    suspend fun upload(docId: String): TransferResult {
        val meta = library.meta(docId) ?: return TransferResult.Failed("找不到这本书的元数据")
        val size = library.sizeOf(docId) ?: return TransferResult.Skipped("本机没有原书")
        if (maxBytes > 0 && size > maxBytes) {
            return TransferResult.Skipped("原书 ${humanSize(size)} 超过 ${humanSize(maxBytes)}，本次未上传")
        }
        val ext = meta.ext ?: "pdf"
        return runCatching {
            backend.mkdir("books")
            val source = library.openOriginalSource(docId)
                ?: return TransferResult.Failed("读取原书失败")
            // No `use {}`: Kotlin/Native's `use` wants AutoCloseable, which okio's Closeable is not.
            try {
                backend.putFrom("books/${remoteName(meta.displayTitle(), docId, ext)}", source, length = size)
            } finally {
                runCatching { source.close() }
            }
            TransferResult.Success
        }.getOrElse { TransferResult.Failed(it.message ?: "上传失败") }
    }

    suspend fun download(docId: String): TransferResult {
        val meta = library.meta(docId)
        val ext = meta?.ext ?: "pdf"
        val entries = backend.list("books").filter { !it.isDirectory }
        val match = entries.firstOrNull { it.path.endsWith("[$docId].$ext") }
            ?: entries.firstOrNull { it.path.contains("[$docId]") }
            ?: entries.firstOrNull { it.path.substringAfterLast('/') == "$docId.$ext" }
            ?: return TransferResult.Failed("远端没有这本书的原书")
        val remoteSize = match.size
        if (maxBytes > 0 && remoteSize != null && remoteSize > maxBytes) {
            return TransferResult.Skipped("原书 ${humanSize(remoteSize)} 超过 ${humanSize(maxBytes)}，本次未下载")
        }
        val actualExt = match.path.substringAfterLast('.', ext)
        // Stream into a working copy while hashing it: a truncated download or a rewritten remote
        // file must never replace the original the user already has.
        return runCatching {
            val sink = library.beginOriginalWrite(docId, actualExt)
                ?: return TransferResult.Failed("无法写入原书")
            val hashing = HashingSink.sha256(sink)
            val buffered = hashing.buffer()
            val found = try {
                backend.getTo(match.path, buffered)
            } catch (t: Throwable) {
                runCatching { buffered.close() }
                library.abortOriginalWrite(docId, actualExt)
                throw t
            }
            buffered.close()
            if (!found) {
                library.abortOriginalWrite(docId, actualExt)
                return TransferResult.Failed("下载失败")
            }
            val digest = hashing.hash.hex().take(16)
            if (digest != docId) {
                library.abortOriginalWrite(docId, actualExt)
                return TransferResult.Failed("校验失败：远端文件与书籍指纹不符")
            }
            library.commitOriginalWrite(docId, actualExt)
            TransferResult.Success
        }.getOrElse { TransferResult.Failed(it.message ?: "写入原书失败") }
    }

    private fun humanSize(bytes: Long): String =
        if (bytes >= 1024 * 1024) "${bytes / (1024 * 1024)} MB" else "${bytes / 1024} KB"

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
