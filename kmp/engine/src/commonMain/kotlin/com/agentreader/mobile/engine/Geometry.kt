package com.agentreader.mobile.engine

import io.github.yuroyami.kitepdf.core.KiteRectangle
import kotlin.math.max
import kotlin.math.min

/**
 * Conversions between the two coordinate forms the app deals in:
 *
 *  - **display space**, points measured from the top-left of a page, which is what KitePDF
 *    reports for selection quads and what a rasterizer draws into; and
 *  - **normalized rectangles** (`0..1` of the page), which is what the desktop app stores in
 *    `annotations.json`.
 *
 * KitePDF's [KiteRectangle] keeps PDF naming (`bottom`/`top`) even in display space: there,
 * `bottom` is the y-min (the edge nearest the page top) and `top` is the y-max, exactly as
 * `KiteStructuredText` documents. These functions are the only place that naming is translated.
 */
object Geometry {

    /** The smallest display-space rectangle holding every quad. */
    fun union(quads: List<KiteRectangle>): KiteRectangle {
        require(quads.isNotEmpty()) { "union of no quads" }
        var left = Double.MAX_VALUE
        var right = -Double.MAX_VALUE
        var bottom = Double.MAX_VALUE
        var top = -Double.MAX_VALUE
        for (q in quads) {
            left = min(left, q.left)
            right = max(right, q.right)
            bottom = min(bottom, q.bottom)
            top = max(top, q.top)
        }
        return KiteRectangle(left, bottom, right, top)
    }

    /** The union of [quads], normalized against a page of [pageWidth] x [pageHeight] points. */
    fun normalize(quads: List<KiteRectangle>, pageWidth: Double, pageHeight: Double): Rect {
        require(pageWidth > 0.0 && pageHeight > 0.0) { "page must have a positive size" }
        val u = union(quads)
        return Rect(
            x = u.left / pageWidth,
            y = u.bottom / pageHeight,
            w = (u.right - u.left) / pageWidth,
            h = (u.top - u.bottom) / pageHeight,
        ).clamped()
    }

    /** One normalized rectangle per display quad, for per-line highlights. */
    fun normalizeEach(quads: List<KiteRectangle>, pageWidth: Double, pageHeight: Double): List<Rect> =
        quads.map { normalize(listOf(it), pageWidth, pageHeight) }

    /** The display-space rectangles an annotation covers on a page of the given size. */
    fun annotationQuads(annotation: Annotation, pageWidth: Double, pageHeight: Double): List<KiteRectangle> {
        require(pageWidth > 0.0 && pageHeight > 0.0) { "page must have a positive size" }
        annotation.quads?.takeIf { it.isNotEmpty() }?.let { exact ->
            return exact.map { KiteRectangle(it.x, it.y, it.x + it.w, it.y + it.h) }
        }
        val rects = annotation.rects?.takeIf { it.isNotEmpty() } ?: listOf(annotation.rect)
        return rects.map { toDisplay(it, pageWidth, pageHeight) }
    }

    fun toDisplay(rect: Rect, pageWidth: Double, pageHeight: Double): KiteRectangle =
        KiteRectangle(
            left = rect.x * pageWidth,
            bottom = rect.y * pageHeight,
            right = (rect.x + rect.w) * pageWidth,
            top = (rect.y + rect.h) * pageHeight,
        )

    fun toQuad(rect: KiteRectangle): Quad = Quad(
        x = rect.left,
        y = rect.bottom,
        w = rect.right - rect.left,
        h = rect.top - rect.bottom,
    )
}

/** Builds annotation rows out of the selection the KitePDF viewer reports. */
object AnnotationFactory {

    /**
     * @param quads display-space quads, one per line touched.
     * @param page 1-based page number, the desktop app's field.
     * @param color `#rrggbbaa`, the desktop app's field.
     */
    fun fromSelection(
        id: String,
        quads: List<KiteRectangle>,
        pageWidth: Double,
        pageHeight: Double,
        page: Int,
        chapter: Int?,
        pageInChapter: Int?,
        text: String,
        color: String,
        type: String = "highlight",
    ): Annotation? {
        if (quads.isEmpty() || pageWidth <= 0.0 || pageHeight <= 0.0) return null
        val normalized = Geometry.normalizeEach(quads, pageWidth, pageHeight)
        return Annotation(
            id = id,
            page = page,
            type = type,
            rect = Geometry.normalize(quads, pageWidth, pageHeight),
            rects = normalized.takeIf { it.size > 1 },
            text = text.takeIf { it.isNotBlank() },
            color = color,
            chapter = chapter,
            pageInChapter = pageInChapter,
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            quads = quads.map(Geometry::toQuad),
        )
    }
}
