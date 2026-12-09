package com.agentreader.mobile.engine

import kotlin.math.min
import okio.Path.Companion.toPath

import io.github.yuroyami.kitepdf.PdfDocument
import io.github.yuroyami.kitepdf.PdfPage
import io.github.yuroyami.kitepdf.core.KiteBookmark
import io.github.yuroyami.kitepdf.core.KiteDocument
import io.github.yuroyami.kitepdf.core.KiteLocation
import io.github.yuroyami.kitepdf.core.KiteOutlineItem
import io.github.yuroyami.kitepdf.core.KiteRectangle
import io.github.yuroyami.kitepdf.core.KiteSearchHit
import io.github.yuroyami.kitepdf.core.KiteStructuredText
import io.github.yuroyami.kitepdf.document.KiteDoc
import io.github.yuroyami.kitepdf.document.KiteDocFormat
import io.github.yuroyami.kitepdf.epub.EpubDocument
import io.github.yuroyami.kitepdf.text.search

/** A page number as it is printed in a margin: "807", "xiv", "第 12 页", "- 7 -". */
private val PAGE_NUMBER = Regex(
    """^(?:\d{1,4}|[ivxlcdm]{1,7}|第\s*\d{1,5}\s*页|[—–-]\s*\d{1,4}\s*[—–-])$""",
    RegexOption.IGNORE_CASE,
)

/** How much of the page's top and bottom counts as a margin, as a fraction of its height. */
private const val PAGE_MARGIN = 0.10

/** A document that could not be opened: missing file, wrong password, or a parse error. */
class DocumentOpenException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * One opened document: the KitePDF handle plus the library metadata it was opened from.
 *
 * This is the engine's whole reading surface for now: page count, text, search, outline,
 * covers and page rasters. Compose state (selection, highlights, scroll position) lives in
 * the viewer, not here.
 */
class LoadedDocument internal constructor(
    val meta: DocMeta,
    val kite: KiteDocument,
) : AutoCloseable {

    val isPdf: Boolean get() = kite is PdfDocument
    val isEpub: Boolean get() = kite is EpubDocument

    val format: String
        get() = when (kite) {
            is PdfDocument -> "pdf"
            is EpubDocument -> "epub"
            else -> "doc"
        }

    /** Final page count. Lays out every chapter of a reflowable EPUB, so prefer [knownPageCount]. */
    fun pageCount(): Int = kite.pageCount

    /** Pages laid out so far; equals [pageCount] once [isComplete]. */
    fun knownPageCount(): Int = kite.knownPageCount

    val isComplete: Boolean get() = kite.isComplete

    /** Plain text of the page at [location]. */
    fun text(location: KiteLocation): String =
        runCatching { kite.page(location).textContent()?.plainText.orEmpty() }.getOrDefault("")

    /**
     * The text of the lines that intersect [rect] (display space, y-down). This is what a
     * rectangular selection quotes; OCR is only needed when it comes back empty.
     */
    fun textInRect(location: KiteLocation, rect: KiteRectangle): String {
        val structured = runCatching { kite.page(location).textContent() }.getOrNull() ?: return ""
        val parts = ArrayList<String>()
        for (block in structured.blocks) {
            for (line in block.lines) {
                val bounds = line.bounds
                val intersects = !(
                    bounds.right < rect.left || bounds.left > rect.right ||
                        bounds.top < rect.bottom || bounds.bottom > rect.top
                    )
                if (intersects && line.text.isNotBlank()) parts += line.text.trim()
            }
        }
        return parts.joinToString(" ").replace(Regex("\\s+"), " ").trim()
    }

    /**
     * Rects for `[start, end)` in the page's plain text, for the read-aloud highlight.
     *
     * The offsets come from the same string [text] returns, so the sentence being spoken can be
     * painted exactly where it sits on the page — no search, no fuzzy matching.
     *
     * KitePDF's `quadsFor` takes its own flattened char index, which counts only the characters:
     * the `\n` between two lines and the `\n\n` between two blocks are not in it. So the plain
     * offsets have to be translated first; asking with them straight would paint a range that
     * drifts one character left for every line above it.
     */
    fun quadsForText(location: KiteLocation, start: Int, end: Int): List<Quad> {
        if (start < 0 || end <= start) return emptyList()
        val structured = runCatching { kite.page(location).textContent() }.getOrNull() ?: return emptyList()
        if (start >= structured.plainText.length || structured.charCount == 0) return emptyList()
        val clampedEnd = min(end, structured.plainText.length)
        val from = flatIndexOf(structured, start) ?: return emptyList()
        val to = flatIndexOf(structured, clampedEnd - 1) ?: (structured.charCount - 1)
        if (to < from) return emptyList()
        val rects = runCatching { structured.quadsFor(from, to) }.getOrNull() ?: return emptyList()
        return rects.map(Geometry::toQuad)
    }

    /**
     * True when `[start, end)` of the page text is page furniture rather than prose: a lone page
     * number or running head that sits in the page margin (the top or bottom tenth of the page).
     *
     * KitePDF's page text keeps those lines — they are printed on the page, which is right for
     * search and copy — but reading them aloud means the voice announces "807" after every page.
     * Only a whole block that is nothing but a number counts, so a number that merely ends a
     * paragraph in the margin is left alone.
     */
    fun isPageFurniture(location: KiteLocation, start: Int, end: Int): Boolean {
        if (start < 0 || end <= start) return false
        val page = runCatching { kite.page(location) }.getOrNull() ?: return false
        val structured = runCatching { page.textContent() }.getOrNull() ?: return false
        val text = structured.plainText
        if (end > text.length) return false
        if (!PAGE_NUMBER.matches(text.substring(start, end).trim())) return false
        val yRange = blockRange(structured, start, end) ?: return false
        val height = page.displayHeight
        if (height <= 0.0) return false
        // Display space grows downwards and KiteRectangle keeps the y-min in `bottom`.
        return yRange.second < height * PAGE_MARGIN || yRange.first > height * (1.0 - PAGE_MARGIN)
    }

    /**
     * Index of the character at plain-text [offset] in KitePDF's flattened char space, where the
     * line and block separators `plainText` inserts do not exist. An offset that lands on a
     * separator maps to the next character; past the end returns null.
     */
    private fun flatIndexOf(structured: KiteStructuredText, offset: Int): Int? {
        if (offset < 0) return null
        var plain = 0
        var flat = 0
        for ((blockIndex, block) in structured.blocks.withIndex()) {
            if (blockIndex > 0) plain += 2 // the "\n\n" between blocks
            for ((lineIndex, line) in block.lines.withIndex()) {
                if (lineIndex > 0) plain += 1 // the "\n" between lines
                val length = line.text.length
                if (offset < plain + length) {
                    return flat + (offset - plain).coerceIn(0, maxOf(0, length - 1))
                }
                plain += length
                flat += length
            }
        }
        return null
    }

    /** Display-space y range (y-min, y-max) of the block that is exactly `[start, end)`, if any. */
    private fun blockRange(structured: KiteStructuredText, start: Int, end: Int): Pair<Double, Double>? {
        var plain = 0
        for ((blockIndex, block) in structured.blocks.withIndex()) {
            if (blockIndex > 0) plain += 2
            val blockEnd = plain + block.lines.sumOf { it.text.length } + maxOf(0, block.lines.size - 1)
            if (start >= plain && end <= blockEnd) {
                if (start != plain || end != blockEnd) return null
                val yMin = block.lines.minOfOrNull { it.bounds.bottom } ?: return null
                val yMax = block.lines.maxOfOrNull { it.bounds.top } ?: return null
                return yMin to yMax
            }
            plain = blockEnd
        }
        return null
    }

    /**
     * Flattened outline, depth-first, in reading order.
     *
     * KitePDF 0.14.0 leaves [KiteOutlineItem.title] empty for some PDFs (UTF-16 bookmark
     * strings it does not decode). Rather than show blank rows, such entries borrow the first
     * text line of their target page.
     *
     * That fallback extracts the text of *every* untitled entry's page — a 296-chapter EPUB costs 296
     * extractions — so the result is cached per document and callers must ask for it off the main
     * thread (`TocPanel` in `:ui` does that and shows a spinner meanwhile). It used to be recomputed
     * inline by any panel that happened to sit next to the outline, which put the whole TOC build on
     * the frame of a tap — on a big book, that is seconds of frozen UI.
     */
    fun outline(): List<OutlineEntry> {
        outlineCache?.let { return it }
        val computed = buildList { flatten(kite.outline, 0, this) }.map { entry ->
            if (entry.title.isNotBlank()) entry else entry.copy(title = fallbackTitle(entry))
        }
        outlineCache = computed
        return computed
    }

    private var outlineCache: List<OutlineEntry>? = null

    private fun fallbackTitle(entry: OutlineEntry): String {
        val location = when {
            entry.chapter != null -> KiteLocation(entry.chapter, entry.pageInChapter ?: 0)
            entry.page != null -> KiteLocation(0, entry.page - 1)
            else -> return "未命名条目"
        }
        val text = runCatching { kite.page(location).textContent()?.plainText }.getOrNull()
        val line = text?.lineSequence()
            ?.map { it.trim() }
            ?.firstOrNull { it.isNotEmpty() }
        return line?.take(60) ?: "第 ${entry.page ?: "?"} 页"
    }

    private fun flatten(items: List<KiteOutlineItem>, depth: Int, out: MutableList<OutlineEntry>) {
        for (item in items) {
            val target = item.target
            out += OutlineEntry(
                title = item.title,
                depth = depth,
                page = item.pageIndex?.let { it + 1 },
                chapter = target?.let { kite.locate(it).chapter },
                pageInChapter = target?.let { kite.locate(it).page },
                charOffset = (target as? KiteBookmark.Flow)?.charOffset,
            )
            flatten(item.children, depth + 1, out)
        }
    }

    /**
     * Document-wide search; at most [limit] hits.
     *
     * KitePDF reports only the matched text for a hit, so the list would read "climate, climate,
     * climate…". We re-locate each hit in its page text and take a window around it, walking a
     * per-page cursor so several hits on one page get different windows.
     */
    fun search(query: String, limit: Int = 200): List<SearchResult> {
        val needle = query.trim()
        if (needle.isEmpty()) return emptyList()
        val hits: Sequence<KiteSearchHit> = when (val doc = kite) {
            is PdfDocument -> doc.search(needle)
            is EpubDocument -> doc.search(needle)
            else -> emptySequence()
        }
        val pageTexts = mutableMapOf<KiteLocation, String>()
        val cursors = mutableMapOf<KiteLocation, Int>()
        return hits.take(limit).map { hit ->
            val location = hit.location ?: KiteLocation(0, hit.pageIndex)
            val pageText = pageTexts.getOrPut(location) {
                runCatching { kite.page(location).textContent()?.plainText.orEmpty() }.getOrDefault("")
            }
            val from = cursors[location] ?: 0
            val index = pageText.indexOf(needle, from, ignoreCase = true)
                .takeIf { it >= 0 }
                ?: pageText.indexOf(needle, ignoreCase = true)
            if (index >= 0) cursors[location] = index + needle.length
            hit.toResult(snippet = contextWindow(pageText, index, needle.length) ?: hit.text)
        }.toList()
    }

    private fun contextWindow(text: String, index: Int, length: Int, radius: Int = 70): String? {
        if (index < 0) return null
        val start = (index - radius).coerceAtLeast(0)
        val end = (index + length + radius).coerceAtMost(text.length)
        val raw = text.substring(start, end).replace(Regex("\\s+"), " ").trim()
        if (raw.isEmpty()) return null
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < text.length) "…" else ""
        return prefix + raw + suffix
    }

    private fun KiteSearchHit.toResult(snippet: String): SearchResult {
        val global = location?.let { kite.pageIndexOf(it) } ?: pageIndex
        return SearchResult(
            page = if (global >= 0) global + 1 else 0,
            // A PDF is one chapter: reporting chapter 0 would make the UI label hits "第 1 章".
            chapter = if (isPdf) null else location?.chapter,
            pageInChapter = if (isPdf) null else location?.page,
            snippet = snippet,
            quads = quads.map(Geometry::toQuad),
        )
    }

    /** PNG of a PDF page; null for non-PDF documents or a page that cannot be drawn. */
    fun renderPage(pageIndex: Int, scale: Double = 2.0): ByteArray? {
        if (!isPdf) return null
        val page = kite.pages.getOrNull(pageIndex) as? PdfPage ?: return null
        return renderPdfPageToPng(page, scale)
    }

    /**
     * Cover image: the first PDF page rasterized, or an EPUB's `cover-image` resource.
     * Null when the document has no usable cover.
     */
    fun coverPng(maxWidth: Double = 640.0): ByteArray? = when (val doc = kite) {
        is PdfDocument -> {
            val page = doc.pages.firstOrNull() ?: return null
            val scale = (maxWidth / page.displayWidth).coerceIn(0.2, 3.0)
            renderPdfPageToPng(page, scale)
        }
        is EpubDocument -> doc.epubMetadata.coverImagePath?.let { doc.resource(it) }
        else -> null
    }

    fun info(): BookInfo {
        val metadata = kite.metadata
        return BookInfo(
            id = meta.id,
            title = meta.displayTitle(),
            format = format,
            pageCount = kite.knownPageCount,
            isComplete = kite.isComplete,
            authors = metadata.authors,
            language = metadata.language,
        )
    }

    override fun close() {
        kite.close()
    }
}

/**
 * The application-facing engine: a [Library] plus KitePDF. Everything that needs to know
 * about KitePDF types in the app goes through this class or [LoadedDocument].
 */
class DocumentEngine(val library: Library) {

    /** Test seam: pretend the heap is smaller than it is, so the guard can be exercised cheaply. */
    internal var heapBytesOverride: Long? = null

    fun list(): List<DocMeta> = library.list()

    fun import(fileName: String, bytes: ByteArray, now: Long = currentTimeMillis()): DocMeta =
        library.import(fileName, bytes, now)

    /** Streams a file from disk into the library; use this for anything the user picked. */
    fun importFile(fileName: String, path: String, now: Long = currentTimeMillis()): DocMeta =
        library.import(fileName, path.toPath(), now)

    fun delete(id: String) = library.delete(id)

    /**
     * Typography for reflowable books. `null` keeps KitePDF's defaults (12 pt, as authored).
     *
     * PDFs ignore it: their type is part of the page, which is what zoom is for.
     */
    data class EpubTypography(
        val fontSize: Double? = null,
        val lineHeightScale: Double? = null,
        /** Null keeps the publisher's fonts. */
        val fontFamily: io.github.yuroyami.kitepdf.epub.ReaderFontFamily? = null,
        val textColor: io.github.yuroyami.kitepdf.core.render.RgbColor? = null,
        val backgroundColor: io.github.yuroyami.kitepdf.core.render.RgbColor? = null,
        /**
         * The sheet a reflowable book is laid out into, in points. Pass the reading area here and
         * the lines break to its width; leave it null and every book is typeset into KitePDF's
         * 400 × 640 default, which the viewer can only scale — that is a fixed page, not reflow.
         */
        val pageWidth: Double? = null,
        val pageHeight: Double? = null,
        /** Margins on all four sides, in points. Null keeps KitePDF's 36 pt. */
        val margin: Double? = null,
    )

    /**
     * The same settings KitePDF would have used on its own, except for the fields this app sets.
     *
     * The defaults below are KitePDF 0.14.0's own (`EpubSettings`'s no-argument constructor), spelled
     * out because a partially given setting has to keep them: a caller that only changes the font
     * size must not silently change the page size as well.
     */
    private fun EpubTypography.toEpubSettings(): io.github.yuroyami.kitepdf.epub.EpubSettings =
        io.github.yuroyami.kitepdf.epub.EpubSettings(
            pageWidth = pageWidth ?: 400.0,
            pageHeight = pageHeight ?: 640.0,
            fontSize = fontSize ?: 12.0,
            margin = margin ?: 36.0,
            fontFamily = fontFamily,
            lineHeightScale = lineHeightScale ?: 1.0,
            textColor = textColor,
            backgroundColor = backgroundColor,
        )

    @Throws(DocumentOpenException::class)
    fun open(id: String, password: String? = null): LoadedDocument = open(id, password, null)

    @Throws(DocumentOpenException::class)
    fun open(id: String, password: String?, typography: EpubTypography?): LoadedDocument {
        val meta = library.meta(id) ?: throw DocumentOpenException("No such document: $id")
        checkFitsInMemory(meta)
        val bytes = library.readBytes(id) ?: throw DocumentOpenException("Missing original for $id")
        // The page size is part of the book's layout, not something that can be applied after the
        // fact without laying every chapter out twice — so it goes in at open time.
        val settings = typography?.toEpubSettings()
        val kite = try {
            when (KiteDoc.formatOf(bytes)) {
                KiteDocFormat.Pdf ->
                    if (password == null) PdfDocument.open(bytes) else PdfDocument.open(bytes, password)
                else -> if (settings == null) {
                    KiteDoc.open(bytes)
                } else {
                    KiteDoc.open(bytes, password.orEmpty(), settings)
                }
            }
        } catch (t: Throwable) {
            throw DocumentOpenException("Cannot open ${meta.title}: ${t.message}", t)
        }
        return LoadedDocument(meta, kite)
    }

    /**
     * KitePDF opens documents from a `ByteArray`, so the whole file has to fit in the heap
     * (roughly twice over once it is parsed). Failing here with an explanation beats an
     * `OutOfMemoryError` that kills the process and looks like a crash.
     */
    private fun checkFitsInMemory(meta: DocMeta) {
        val heap = heapBytesOverride ?: maxHeapBytes()
        if (heap <= 0) return
        val size = library.sizeOf(meta.id) ?: return
        val budget = heap / 2
        if (size > budget) {
            throw DocumentOpenException(
                "这本书有 ${size / (1024 * 1024)} MB，超过本机可用的阅读内存（约 ${budget / (1024 * 1024)} MB）。" +
                    "请换一台内存更大的设备，或先把它拆分成小册。",
            )
        }
    }

    /** The cached cover, generating and storing it on first use. */
    fun cover(id: String): ByteArray? {
        library.cover(id)?.let { return it }
        val doc = open(id)
        return doc.use { opened ->
            opened.coverPng()?.also { png -> library.writeCover(id, png) }
        }
    }
}
