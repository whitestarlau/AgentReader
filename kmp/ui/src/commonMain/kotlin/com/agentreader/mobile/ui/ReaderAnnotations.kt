package com.agentreader.mobile.ui

import androidx.compose.ui.graphics.Color
import com.agentreader.mobile.engine.Annotation
import com.agentreader.mobile.engine.AnnotationFactory
import com.agentreader.mobile.engine.DocumentEngine
import com.agentreader.mobile.engine.Geometry
import com.agentreader.mobile.engine.LoadedDocument
import com.agentreader.mobile.engine.SearchResult
import com.agentreader.mobile.engine.newUuid
import io.github.yuroyami.kitepdf.compose.KiteDocViewState
import io.github.yuroyami.kitepdf.compose.KiteTextSelection
import io.github.yuroyami.kitepdf.compose.KiteHighlight
import io.github.yuroyami.kitepdf.compose.KitePageHit
import io.github.yuroyami.kitepdf.core.KiteLocation
import io.github.yuroyami.kitepdf.core.KiteRectangle
import io.github.yuroyami.kitepdf.core.KiteSearchHit
import io.github.yuroyami.kitepdf.core.KiteTextRange

/** The one highlight colour the desktop app uses; `#rrggbbaa`. */
const val HIGHLIGHT_COLOR_HEX: String = "#ffeb3b61"

fun defaultHighlightColor(): Color = parseHexColor(HIGHLIGHT_COLOR_HEX) ?: Color(0xFFFFEB3B)

/** Parses `#rrggbb` or `#rrggbbaa`, the desktop annotation colour format. */
fun parseHexColor(hex: String): Color? {
    val digits = hex.removePrefix("#")
    val value = digits.toLongOrNull(16) ?: return null
    return when (digits.length) {
        6 -> Color(
            red = ((value shr 16) and 0xFF).toInt(),
            green = ((value shr 8) and 0xFF).toInt(),
            blue = (value and 0xFF).toInt(),
        )
        8 -> Color(
            red = ((value shr 24) and 0xFF).toInt(),
            green = ((value shr 16) and 0xFF).toInt(),
            blue = ((value shr 8) and 0xFF).toInt(),
            alpha = (value and 0xFF).toInt(),
        )
        else -> null
    }
}

/** The sentence being read aloud: painted in place, never saved, never synced. */
const val SPOKEN_HIGHLIGHT_ID: String = "tts-spoken"

/**
 * Builds the highlight that follows the voice.
 *
 * Both the offsets and the page text come from the same `doc.text(location)` string the speaker
 * was given, so the painted rects match what is actually being said.
 */
fun LoadedDocument.spokenHighlight(location: KiteLocation, start: Int, end: Int): KiteHighlight? {
    if (start < 0 || end <= start) return null
    val quads = quadsForText(location, start, end)
    if (quads.isEmpty()) return null
    // `quadsForText` already returns display-space rects (KitePDF reports them that way), which is
    // exactly what `KiteSearchHit` wants.
    val rects = quads.map { com.agentreader.mobile.engine.Rect(it.x, it.y, it.w, it.h) }
    val spoken = runCatching {
        val pageText = text(location)
        pageText.substring(start, minOf(end, pageText.length))
    }.getOrNull().orEmpty()
    return KiteHighlight(
        hit = KiteSearchHit(
            location = location,
            quads = rects.map { io.github.yuroyami.kitepdf.core.KiteRectangle(it.x, it.y, it.x + it.w, it.y + it.h) },
            text = spoken,
        ),
        color = Color(0x66FF9800),
        id = SPOKEN_HIGHLIGHT_ID,
    )
}

/** Rebuilds a saved annotation as something the viewer can paint. */
fun LoadedDocument.toKiteHighlight(annotation: Annotation): KiteHighlight? {
    val chapter = annotation.chapter
    val pageInChapter = annotation.pageInChapter ?: 0
    val location = when {
        isPdf && annotation.page >= 1 -> KiteLocation(0, annotation.page - 1)
        !isPdf && chapter != null -> KiteLocation(chapter, pageInChapter)
        else -> return null
    }
    annotation.textRange?.let { encoded ->
        val range = KiteTextRange.decode(encoded) ?: return@let
        return KiteHighlight(
            range = range,
            color = parseHexColor(annotation.color),
            id = annotation.id,
        )
    }
    val page = runCatching { kite.page(location) }.getOrNull() ?: return null
    val quads = runCatching {
        Geometry.annotationQuads(annotation, page.displayWidth, page.displayHeight)
    }.getOrNull() ?: return null
    if (quads.isEmpty()) return null
    return KiteHighlight(
        hit = KiteSearchHit(location, quads, annotation.text ?: ""),
        color = parseHexColor(annotation.color),
        id = annotation.id,
    )
}

/**
 * Runs a save the UI just triggered. A library that cannot be written (read-only volume, sandboxed
 * shell) reports itself here instead of throwing on the AWT event thread, which used to take the
 * whole desktop app down when the user merely highlighted a sentence.
 */
internal fun saveOrReport(what: String, onError: (String) -> Unit, block: () -> Unit) {
    runCatching(block).onFailure { failure ->
        onError("$what 没能保存：${failure.message ?: failure::class.simpleName}")
    }
}

/**
 * Turns the viewer's current text selection into a desktop-compatible annotation, appends it,
 * saves it, and repaints. Returns the new annotation, or null when it cannot be placed.
 */
fun addHighlight(
    document: LoadedDocument,
    engine: DocumentEngine,
    annotations: MutableList<Annotation>,
    view: KiteDocViewState,
    selection: KiteTextSelection,
    onError: (String) -> Unit = {},
): Annotation? {
    val location = selection.location ?: return null
    val page = runCatching { document.kite.page(location) }.getOrNull() ?: return null
    val globalIndex = document.kite.pageIndexOf(location)
    val pageNumber = if (document.isPdf) {
        (globalIndex ?: -1) + 1
    } else {
        // The desktop app stores the chapter number in `page` for EPUB annotations.
        location.chapter + 1
    }
    if (pageNumber < 1) return null
    val annotation = AnnotationFactory.fromSelection(
        id = newUuid(),
        quads = selection.quads,
        pageWidth = page.displayWidth,
        pageHeight = page.displayHeight,
        page = pageNumber,
        // A PDF is one chapter; keeping chapter 0 would make the annotation list say "第 1 章".
        chapter = if (document.isPdf) null else location.chapter,
        pageInChapter = if (document.isPdf) null else location.page,
        text = selection.text,
        color = HIGHLIGHT_COLOR_HEX,
    ) ?: return null
    val withRange = if (document.isPdf) {
        annotation
    } else {
        annotation.copy(textRange = view.textRangeOf(selection)?.encode())
    }
    annotations += withRange
    saveOrReport("标注", onError) { engine.library.saveAnnotations(document.meta.id, annotations.toList()) }
    view.highlights = annotations.mapNotNull { document.toKiteHighlight(it) }
    return withRange
}

/**
 * Turns a drag rectangle into a `type = "rect"` annotation, quoting whatever text the rectangle
 * covers. Coordinates arrive in display space from `KiteDocViewState.hitTestDisplay`.
 */
fun addRectAnnotation(
    document: LoadedDocument,
    engine: DocumentEngine,
    annotations: MutableList<Annotation>,
    view: KiteDocViewState,
    start: KitePageHit,
    end: KitePageHit,
    onError: (String) -> Unit = {},
): Annotation? {
    if (start.pageIndex != end.pageIndex) return null
    val location = start.location ?: return null
    val left = minOf(start.x, end.x)
    val right = maxOf(start.x, end.x)
    val bottom = minOf(start.y, end.y)
    val top = maxOf(start.y, end.y)
    if (right - left < 4.0 || top - bottom < 4.0) return null
    val page = runCatching { document.kite.page(location) }.getOrNull() ?: return null
    val rect = KiteRectangle(left, bottom, right, top)
    val pageNumber = if (document.isPdf) {
        (document.kite.pageIndexOf(location) ?: -1) + 1
    } else {
        location.chapter + 1
    }
    if (pageNumber < 1) return null
    val annotation = AnnotationFactory.fromSelection(
        id = newUuid(),
        quads = listOf(rect),
        pageWidth = page.displayWidth,
        pageHeight = page.displayHeight,
        page = pageNumber,
        chapter = if (document.isPdf) null else location.chapter,
        pageInChapter = if (document.isPdf) null else location.page,
        text = document.textInRect(location, rect),
        color = HIGHLIGHT_COLOR_HEX,
        type = "rect",
    ) ?: return null
    annotations += annotation
    saveOrReport("标注", onError) { engine.library.saveAnnotations(document.meta.id, annotations.toList()) }
    view.highlights = annotations.mapNotNull { document.toKiteHighlight(it) }
    return annotation
}

/** Where an annotation lives, for the list panel and jumps. */
fun Annotation.toLocation(document: LoadedDocument): KiteLocation? {
    val chapter = chapter
    return when {
        document.isPdf && page >= 1 -> KiteLocation(0, page - 1)
        chapter != null -> KiteLocation(chapter, pageInChapter ?: 0)
        else -> null
    }
}

/** Maps one engine search result back to a viewer hit. */
fun SearchResult.toKiteSearchHit(): KiteSearchHit? {
    val hitChapter = chapter
    val location = when {
        hitChapter != null -> KiteLocation(hitChapter, pageInChapter ?: 0)
        page >= 1 -> KiteLocation(0, page - 1)
        else -> return null
    }
    val rects = quads.map { KiteRectangle(it.x, it.y, it.x + it.w, it.y + it.h) }
    return KiteSearchHit(location, rects, snippet)
}
