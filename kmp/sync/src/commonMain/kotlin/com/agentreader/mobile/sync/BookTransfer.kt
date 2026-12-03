package com.agentreader.mobile.sync

import com.agentreader.mobile.engine.Library
import okio.ByteString.Companion.toByteString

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
 * Transfers currently go through a `ByteArray` end to end, so [maxBytes] keeps a 400 MB scan from
 * turning a sync into an out-of-memory crash: the book is skipped and reported instead. Streaming
 * (Ktor channel ↔ okio) is the real fix and is tracked in `docs/kmp-plan.md`.
 */
class BookTransfer(
    private val backend: SyncBackend,
    private val library: Library,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
) {
    suspend fun upload(docId: String): TransferResult {
        val meta = library.meta(docId) ?: return TransferResult.Failed("找不到这本书的元数据")
        val size = library.sizeOf(docId)
        if (size == null) return TransferResult.Skipped("本机没有原书")
        if (size > maxBytes) return TransferResult.Skipped("原书 ${humanSize(size)} 超过 ${humanSize(maxBytes)}，本次未上传")
        val bytes = library.readBytes(docId) ?: return TransferResult.Failed("读取原书失败")
        val ext = meta.ext ?: "pdf"
        return runCatching {
            backend.mkdir("books")
            backend.put("books/${remoteName(meta.displayTitle(), docId, ext)}", bytes)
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
        if (remoteSize != null && remoteSize > maxBytes) {
            return TransferResult.Skipped("原书 ${humanSize(remoteSize)} 超过 ${humanSize(maxBytes)}，本次未下载")
        }
        val bytes = backend.get(match.path) ?: return TransferResult.Failed("下载失败")
        if (bytes.toByteString().sha256().hex().take(16) != docId) {
            return TransferResult.Failed("校验失败：远端文件与书籍指纹不符")
        }
        val actualExt = match.path.substringAfterLast('.', ext)
        return runCatching {
            library.writeOriginal(docId, bytes, actualExt)
            TransferResult.Success
        }.getOrElse { TransferResult.Failed(it.message ?: "写入原书失败") }
    }

    private fun humanSize(bytes: Long): String =
        if (bytes >= 1024 * 1024) "${bytes / (1024 * 1024)} MB" else "${bytes / 1024} KB"

    companion object {
        /** ~150 MB: what a phone can hold in one `ByteArray` while it is already holding a book. */
        const val DEFAULT_MAX_BYTES: Long = 150L * 1024 * 1024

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
