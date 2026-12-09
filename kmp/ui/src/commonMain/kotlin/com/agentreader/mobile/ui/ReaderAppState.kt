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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    /**
     * The reading area the last reflowable book was laid out into, in points (1 dp = 1 pt).
     *
     * A reflowable book is typeset into its page, so this is the page: the reader measures itself
     * and calls [reflow] when the measurement changes. It is remembered for the session so the next
     * book of the same shape opens correctly at the first attempt.
     */
    var pageSize by mutableStateOf<ReaderPageSize?>(null)
        private set

    /** A bookmark to restore the next time [id] is opened; set by [reflow], read once by the reader. */
    private var restoreAt: Pair<String, KiteBookmark>? = null

    /**
     * The reader's live position, installed by [ReaderScreen] while it is on screen.
     *
     * Saving only when a scroll settles loses the last page when the reader presses back within
     * the debounce window. [backToShelf] therefore asks the view for its bookmark *before* the
     * document is closed; the same path flushes a reflow and a typography reopen.
     */
    private var positionSource: Pair<LoadedDocument, () -> KiteBookmark>? = null

    /** Serialises [reflow]; see the comment there for why two at once is a leak. */
    private val reflowLock = Mutex()

    /**
     * The position to come back to when [id] is (re)opened for a reflow, or null when the document
     * is opening for some other reason and `reading.json` is the right source.
     *
     * Reflow moves every page break, so the page number cannot survive it — the bookmark is a
     * chapter plus a character offset, which is exactly what does.
     */
    fun takeRestoreBookmark(id: String): KiteBookmark? {
        val pending = restoreAt ?: return null
        restoreAt = null
        return pending.second.takeIf { pending.first == id }
    }

    /** [typography] narrowed to a page of [size], or the same settings when no size is known yet. */
    private fun typographyFor(size: ReaderPageSize?): DocumentEngine.EpubTypography? {
        if (size == null && typography == null) return null
        val base = typography ?: DocumentEngine.EpubTypography()
        // Margins follow the page: a fixed 36 pt is a tenth of a phone page and a sliver of a
        // desktop one, which is why the same setting cannot serve both.
        val margin = size?.let { (it.width * 0.055).coerceIn(18.0, 72.0) }
        return base.copy(
            pageWidth = size?.width ?: base.pageWidth,
            pageHeight = size?.height ?: base.pageHeight,
            margin = margin ?: base.margin,
        )
    }

    /** Downloads a cloud-only original before opening; provided by the sync layer. */
    var downloader: (suspend (String) -> Boolean)? = null

    fun refresh() {
        docs = engine.list()
    }

    /** Lets [backToShelf]/[reopen]/[reflow] read the live position from the mounted reader. */
    internal fun attachPositionSource(doc: LoadedDocument, source: () -> KiteBookmark) {
        positionSource = doc to source
    }

    internal fun detachPositionSource(doc: LoadedDocument) {
        if (positionSource?.first === doc) positionSource = null
    }

    /** Flushes the mounted reader's bookmark to `reading.json` before its document is closed. */
    private fun saveCurrentPosition() {
        val source = positionSource ?: return
        val doc = opened ?: return
        if (source.first !== doc) return
        val bookmark = runCatching { source.second() }.getOrNull() ?: return
        saveProgress(doc, bookmark)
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
            val first = runCatching {
                withContext(Dispatchers.Default) { engine.open(id, null, typographyFor(pageSize)) }
            }
            first.getOrElse { failure ->
                val missingOriginal = failure is DocumentOpenException &&
                    failure.message?.contains("Missing original", ignoreCase = true) == true
                if (!missingOriginal) throw failure
                val downloaded = downloader?.invoke(id) ?: false
                if (!downloaded) throw failure
                withContext(Dispatchers.Default) { engine.open(id, null, typographyFor(pageSize)) }
            }
        }
            .onSuccess { doc ->
                // Opening another book replaces the current one the same way "back" does; do not
                // lose the page just read while the new document was being parsed.
                saveCurrentPosition()
                positionSource = null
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
        saveCurrentPosition()
        val id = current.meta.id
        scope.launch {
            busy = true
            runCatching { withContext(Dispatchers.Default) { engine.open(id, null, typographyFor(pageSize)) } }
                .onSuccess { doc ->
                    current.close()
                    opened = doc
                }
                .onFailure { error = it.message ?: "重新打开失败" }
            busy = false
        }
    }

    /**
     * Lays the open reflowable book out again into [width] × [height] points, keeping [at].
     *
     * This is what makes an EPUB follow the window: the same text wraps to the new width and the
     * chapter is paginated afresh, so pages are not a property of the book any more but of the
     * reading area. A new document means a new viewer state, so the position and every highlight
     * travel as character ranges and are re-found in the new layout (KitePDF's `locate` takes a
     * `KiteBookmark` / `KiteTextRange`, not a page number).
     *
     * Fixed-layout documents are left alone — their page is the page.
     */
    suspend fun reflow(width: Double, height: Double, at: KiteBookmark) {
        if (width <= 0.0 || height <= 0.0) return
        // One reflow at a time: two of them racing would each capture the same document, and the
        // loser's freshly opened handle would never be closed.
        reflowLock.withLock {
            // The callers are Compose effects, which are cancelled when the size changes again. A
            // half-finished reflow would leave an open document behind, so finish it.
            withContext(NonCancellable) { reflowNow(width, height, at) }
        }
    }

    private suspend fun reflowNow(width: Double, height: Double, at: KiteBookmark) {
        val current = opened ?: return
        if (!current.isEpub) return
        val size = ReaderPageSize(width, height)
        if (size == pageSize) return
        // Keep the position on disk even if the new layout fails or the app goes away while the
        // replacement document is being parsed.
        saveCurrentPosition()
        val next = try {
            withContext(Dispatchers.Default) { engine.open(current.meta.id, null, typographyFor(size)) }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Throwable) {
            error = (failure as? DocumentOpenException)?.message ?: failure.message ?: "重新排版失败"
            return
        }
        pageSize = size
        restoreAt = current.meta.id to at
        opened = next
        // The old handle owns a parsed book and its layout cache; dropping it without closing it
        // would keep both alive for every window size the user drags through.
        withContext(Dispatchers.Default) { current.close() }
    }

    fun backToShelf() {
        // Before `close()`: a reader that turned a page and pressed back immediately would
        // otherwise reopen at the position saved before that page.
        saveCurrentPosition()
        positionSource = null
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
                    // The page number is a property of the current layout; the character offset
                    // is the actual position inside a reflowable chapter. Without it, reopening
                    // an EPUB always lands at the start of the chapter.
                    charOffset = bookmark.charOffset,
                    fragment = bookmark.fragment,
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

/**
 * The reading area a reflowable book is typeset into, in points.
 *
 * KitePDF lays a book out into whatever page it is given, and the reader passes the size of the
 * area the page will be drawn in, so the text wraps to the window instead of being scaled to fit a
 * page of a different shape. Compose measures in dp and KitePDF lays out in pt; at 1:1 a dp is a pt,
 * which keeps a 12 pt book the size a 12 sp one would be.
 */
data class ReaderPageSize(val width: Double, val height: Double)

/**
 * The bookmark a document should reopen at, from the engine's `reading.json` / `doc.json`.
 *
 * `reading.json` is the exact local position (chapter + character offset for EPUBs). `doc.json`
 * is the desktop-compatible summary that sync also carries, so when it is newer — another device
 * read further, or this device was killed before the engine's own file was written — it wins.
 */
fun reopenBookmark(engine: DocumentEngine, meta: DocMeta, isEpub: Boolean): KiteBookmark {
    val reading = engine.library.reading(meta.id)
    // `reading.json` is only authoritative while it is at least as new as the synced summary.
    val exact = reading?.takeIf { it.updatedAt >= (meta.positionUpdatedAt ?: 0L) }
    return if (isEpub) {
        if (exact != null) {
            KiteBookmark.Flow(exact.chapter, exact.charOffset, exact.fragment)
        } else {
            // `doc.json`/`reader-chapter.json` only carry the 1-based chapter; resume at its start.
            KiteBookmark.Flow(((meta.chapter ?: 1) - 1).coerceAtLeast(0), 0)
        }
    } else {
        val page = (exact?.page ?: meta.lastPage ?: reading?.page ?: 1).coerceAtLeast(1)
        KiteBookmark.Page(page - 1)
    }
}
