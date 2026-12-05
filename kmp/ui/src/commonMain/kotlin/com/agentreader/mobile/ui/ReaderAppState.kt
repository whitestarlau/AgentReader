package com.agentreader.mobile.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.agentreader.mobile.engine.DocMeta
import com.agentreader.mobile.engine.DocumentEngine
import com.agentreader.mobile.engine.DocumentOpenException
import com.agentreader.mobile.engine.LoadedDocument
import com.agentreader.mobile.engine.ReadingState
import io.github.yuroyami.kitepdf.core.KiteBookmark
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Screen state for the shelf/reader pair. The engine does the blocking work on
 * [Dispatchers.Default]; the UI only reads Compose state.
 */
class ReaderAppState(
    val engine: DocumentEngine,
    private val scope: CoroutineScope,
) {
    var docs by mutableStateOf(engine.list())
        private set

    var opened by mutableStateOf<LoadedDocument?>(null)
        private set

    var busy by mutableStateOf(false)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    /**
     * Typography applied to reflowable books on open. The reader sets it from settings, and calls
     * [reopen] when the user changes it, so a font/theme change lands without restarting the app.
     */
    var typography: DocumentEngine.EpubTypography? = null

    /** Downloads a cloud-only original before opening; provided by the sync layer. */
    var downloader: (suspend (String) -> Boolean)? = null

    fun refresh() {
        docs = engine.list()
    }

    /** Surfaces a problem the host noticed (a failed settings write, say) in the app's banner. */
    fun reportError(message: String) {
        error = message
    }

    fun clearError() {
        error = null
    }

    fun import(fileName: String, bytes: ByteArray) {
        if (bytes.isEmpty()) return
        scope.launch {
            busy = true
            error = null
            runCatching {
                val meta = withContext(Dispatchers.Default) { engine.import(fileName, bytes) }
                refresh()
                meta
            }.onSuccess { open(it.id) }
                .onFailure { error = it.message ?: "导入失败" }
            busy = false
        }
    }

    /**
     * Imports a file that is already on disk (picker / drag-and-drop). The whole book is never
     * loaded into memory, and [deleteSource] removes the caller's temporary copy afterwards.
     */
    fun importPath(fileName: String, path: String, deleteSource: Boolean = false) {
        scope.launch {
            busy = true
            error = null
            runCatching {
                val meta = withContext(Dispatchers.Default) { engine.importFile(fileName, path) }
                if (deleteSource) withContext(Dispatchers.Default) {
                    runCatching { javaDelete(path) }
                }
                refresh()
                meta
            }.onSuccess { open(it.id) }
                .onFailure { error = it.message ?: "导入失败" }
            busy = false
        }
    }

    fun open(id: String) {
        scope.launch { openNow(id) }
    }

    /**
     * Opens [id] inline. Hosts that must show a document on the very first composition (and the
     * desktop screenshot harness) call this before the UI exists; the shelf uses [open].
     */
    suspend fun openNow(id: String) {
        busy = true
        error = null
        runCatching {
            val first = runCatching { withContext(Dispatchers.Default) { engine.open(id) } }
            first.getOrElse { failure ->
                val missingOriginal = failure is DocumentOpenException &&
                    failure.message?.contains("Missing original", ignoreCase = true) == true
                if (!missingOriginal) throw failure
                val downloaded = downloader?.invoke(id) ?: false
                if (!downloaded) throw failure
                withContext(Dispatchers.Default) { engine.open(id) }
            }
        }
            .onSuccess { doc ->
                opened?.close()
                opened = doc
            }
            .onFailure { error = (it as? DocumentOpenException)?.message ?: it.message ?: "打开失败" }
        busy = false
    }

    /**
     * Closes and reopens the current book so a typography change takes effect.
     *
     * The reading position is already in `reading.json` (the reader saves it when scrolling
     * stops), so the book comes back at the same place.
     */
    fun reopen() {
        val current = opened ?: return
        val id = current.meta.id
        scope.launch {
            busy = true
            runCatching { withContext(Dispatchers.Default) { engine.open(id, null, typography) } }
                .onSuccess { doc ->
                    current.close()
                    opened = doc
                }
                .onFailure { error = it.message ?: "重新打开失败" }
            busy = false
        }
    }

    fun backToShelf() {
        opened?.close()
        opened = null
        refresh()
    }

    fun remove(id: String) {
        engine.delete(id)
        if (opened?.meta?.id == id) {
            opened?.close()
            opened = null
        }
        refresh()
    }

    /** Persists the reader position in the desktop-compatible files. */
    fun saveProgress(doc: LoadedDocument, bookmark: KiteBookmark) {
        val meta = doc.meta
        val unit = if (doc.isEpub) "chapter" else "page"
        val state = when (bookmark) {
            is KiteBookmark.Page -> ReadingState(
                chapter = 0,
                pageInChapter = bookmark.pageIndex,
                page = bookmark.pageIndex + 1,
                updatedAt = now(),
            )
            is KiteBookmark.Flow -> {
                val location = doc.kite.locate(bookmark)
                ReadingState(
                    chapter = bookmark.chapter,
                    pageInChapter = location.page,
                    page = doc.kite.pageIndexOf(location)?.plus(1),
                    updatedAt = now(),
                )
            }
        }
        saveOrReport("阅读进度", ::reportError) {
            engine.library.saveReading(meta.id, state, unit, doc.knownPageCount())
        }
    }

    private fun now(): Long = com.agentreader.mobile.engine.currentTimeMillis()

    private fun javaDelete(path: String) {
        com.agentreader.mobile.engine.deleteFileIfExists(path)
    }
}

/** The bookmark a document should reopen at, from the engine's `reading.json` / `doc.json`. */
fun reopenBookmark(engine: DocumentEngine, meta: DocMeta, isEpub: Boolean): KiteBookmark {
    val reading = engine.library.reading(meta.id)
    return if (isEpub) {
        KiteBookmark.Flow(reading?.chapter ?: 0, 0)
    } else {
        val page = (reading?.page ?: meta.lastPage ?: 1).coerceAtLeast(1)
        KiteBookmark.Page(page - 1)
    }
}
