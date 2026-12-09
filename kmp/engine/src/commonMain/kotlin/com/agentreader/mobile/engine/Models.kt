package com.agentreader.mobile.engine

import kotlinx.serialization.Serializable

/**
 * The on-disk identity of one book, mirroring the desktop app's `library/{docId}/doc.json`.
 *
 * The desktop app owns the canonical schema (`packages/app/src/main/library.ts`), and the
 * mobile app reads and writes the same files, so a synced library opens on either platform.
 * Fields the desktop app adds later are preserved on write (see [Library.updatePosition]) and
 * ignored on read, which is why every field except [id] has a default.
 */
@Serializable
data class DocMeta(
    val id: String = "",
    /** The imported file name, extension included, exactly as the desktop app stores it. */
    val title: String = "",
    val ext: String? = null,
    val hash: String? = null,
    val importedAt: Long? = null,
    val originalPath: String? = null,
    val numPages: Int? = null,
    /** 1-based page of the reading position; PDF only, as in the desktop app. */
    val lastPage: Int? = null,
    /** 1-based current chapter; EPUB only, mirrored into `reader-chapter.json`. */
    val chapter: Int? = null,
    val unit: String? = null,
    val positionUpdatedAt: Long? = null,
    val sizeBytes: Long? = null,
) {
    /** Title without the extension, for a shelf card. */
    fun displayTitle(): String = title.substringBeforeLast('.').ifEmpty { title }
}

/** A rectangle normalized to the page: [x] and [y] in `0..1`, [w] and [h] as fractions. */
@Serializable
data class Rect(
    val x: Double,
    val y: Double,
    val w: Double,
    val h: Double,
) {
    fun clamped(): Rect {
        val nx = x.coerceIn(0.0, 1.0)
        val ny = y.coerceIn(0.0, 1.0)
        return Rect(
            x = nx,
            y = ny,
            w = w.coerceIn(0.0, 1.0 - nx),
            h = h.coerceIn(0.0, 1.0 - ny),
        )
    }
}

/** A rectangle in a page's display space (points, top-left origin), as KitePDF reports quads. */
@Serializable
data class Quad(val x: Double, val y: Double, val w: Double, val h: Double)

/**
 * One highlight or rectangle selection, shaped exactly like the desktop app's annotation rows
 * (`packages/app/src/renderer/components/AnnotationLayer.tsx`) so both apps read each other's
 * files. The `chapter`/`pageInChapter`/`quads`/`pageWidth`/`pageHeight` fields are additions:
 * they let the mobile reader rebuild exact display-space quads (and survive a reflow) where the
 * normalized [rect] alone would only be enough for a fixed-layout PDF.
 */
@Serializable
data class Annotation(
    val id: String,
    /** 1-based page number, as the desktop app stores it. */
    val page: Int,
    /** `"highlight"` (text selection) or `"rect"` (drag rectangle). */
    val type: String = "highlight",
    val rect: Rect,
    /** Per-line boxes for a multi-line text selection; [rect] is their union. */
    val rects: List<Rect>? = null,
    val text: String? = null,
    /** Desktop colour format: `#rrggbbaa`. */
    val color: String = "#ffeb3b61",
    /** EPUB only, for the desktop's epub.js reader. */
    val cfi: String? = null,
    // --- mobile additions (ignored by the desktop app) ---
    val chapter: Int? = null,
    val pageInChapter: Int? = null,
    val pageWidth: Double? = null,
    val pageHeight: Double? = null,
    val quads: List<Quad>? = null,
    /**
     * EPUB only: the selection as a reflow-proof `KiteTextRange` (`kiterange:1;...`), so a
     * highlight follows its words when the font or page size changes. Null for PDFs and for
     * rectangles, whose coordinates do not move.
     */
    val textRange: String? = null,
    // --- sync stamps written by the desktop app; preserved verbatim ---
    val updatedAt: Long? = null,
    val deviceId: String? = null,
)

/** Where the reader stopped, per book, in the engine's own `reading.json`. */
@Serializable
data class ReadingState(
    val version: Int = 1,
    val chapter: Int = 0,
    val pageInChapter: Int = 0,
    /** 1-based global page; null until the document has been laid out far enough to know. */
    val page: Int? = null,
    /**
     * EPUB only: how far into [chapter] the reader is, in characters of reading order.
     *
     * A reflowable book has no stable page number, so this is the only thing that brings the
     * reader back to the same words after reopening (or after a reflow/font change). Older
     * `reading.json` files do not have it; they resume at the chapter start as before.
     */
    val charOffset: Int = 0,
    /** EPUB only: the element id the position came from (a TOC/link anchor), when known. */
    val fragment: String? = null,
    val offsetPx: Int = 0,
    val updatedAt: Long = 0,
)

/** One hit of a document-wide search. */
@Serializable
data class SearchResult(
    /** 1-based global page, or 0 when the hit's chapter has not been laid out yet. */
    val page: Int,
    val chapter: Int? = null,
    val pageInChapter: Int? = null,
    val snippet: String,
    val quads: List<Quad> = emptyList(),
)

/** One entry of a document's outline (PDF bookmarks / EPUB table of contents). */
@Serializable
data class OutlineEntry(
    val title: String,
    val depth: Int,
    val page: Int? = null,
    val chapter: Int? = null,
    val pageInChapter: Int? = null,
    val charOffset: Int? = null,
)

/** What a viewer needs to describe an opened document. */
@Serializable
data class BookInfo(
    val id: String,
    val title: String,
    /** `pdf`, `epub`, `cbz`, `svg`, `xps`, `fb2`, `mobi`, `html` or `text`. */
    val format: String,
    val pageCount: Int,
    val isComplete: Boolean,
    val authors: List<String> = emptyList(),
    val language: String? = null,
)
