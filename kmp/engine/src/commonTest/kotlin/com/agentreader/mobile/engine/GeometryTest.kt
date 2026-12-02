package com.agentreader.mobile.engine

import io.github.yuroyami.kitepdf.core.KiteRectangle
import kotlin.test.Test
import kotlin.test.assertEquals

class GeometryTest {

    private val width = 595.0
    private val height = 842.0

    @Test
    fun normalizeMapsDisplayRectToUnitSquare() {
        val quad = KiteRectangle(left = 72.0, bottom = 700.0, right = 300.0, top = 720.0)
        val rect = Geometry.normalize(listOf(quad), width, height)
        assertEquals(72.0 / width, rect.x, 1e-12)
        assertEquals(700.0 / height, rect.y, 1e-12)
        assertEquals(228.0 / width, rect.w, 1e-12)
        assertEquals(20.0 / height, rect.h, 1e-12)
    }

    @Test
    fun toDisplayIsTheInverse() {
        val quad = KiteRectangle(left = 72.0, bottom = 700.0, right = 300.0, top = 720.0)
        val back = Geometry.toDisplay(Geometry.normalize(listOf(quad), width, height), width, height)
        assertEquals(quad.left, back.left, 1e-9)
        assertEquals(quad.bottom, back.bottom, 1e-9)
        assertEquals(quad.right, back.right, 1e-9)
        assertEquals(quad.top, back.top, 1e-9)
    }

    @Test
    fun unionCoversEveryLine() {
        val lines = listOf(
            KiteRectangle(72.0, 700.0, 300.0, 720.0),
            KiteRectangle(80.0, 680.0, 400.0, 698.0),
        )
        val rect = Geometry.normalize(lines, width, height)
        assertEquals(72.0 / width, rect.x, 1e-12)
        assertEquals(680.0 / height, rect.y, 1e-12)
        assertEquals((400.0 - 72.0) / width, rect.w, 1e-12)
        assertEquals((720.0 - 680.0) / height, rect.h, 1e-12)
    }

    @Test
    fun factoryKeepsDesktopCompatibleFields() {
        val quads = listOf(
            KiteRectangle(72.0, 700.0, 300.0, 720.0),
            KiteRectangle(80.0, 680.0, 380.0, 698.0),
        )
        val row = AnnotationFactory.fromSelection(
            id = "ann-1",
            quads = quads,
            pageWidth = width,
            pageHeight = height,
            page = 3,
            chapter = 0,
            pageInChapter = 2,
            text = "Hello KitePDF",
            color = "#ffeb3b61",
        )
        requireNotNull(row)
        assertEquals("highlight", row.type)
        assertEquals(3, row.page)
        assertEquals("#ffeb3b61", row.color)
        assertEquals(2, row.quads?.size)
        assertEquals(2, row.rects?.size)
        assertEquals(2, row.pageInChapter)
        assertEquals(width, row.pageWidth)
    }

    @Test
    fun factoryRejectsEmptyQuads() {
        assertEquals(
            null,
            AnnotationFactory.fromSelection("x", emptyList(), width, height, 1, null, null, "t", "#ffeb3b61"),
        )
    }

    @Test
    fun clampedKeepsRectInsideThePage() {
        val rect = Rect(x = 0.9, y = 0.9, w = 0.5, h = 0.5).clamped()
        assertEquals(0.9, rect.x, 1e-12)
        assertEquals(0.1, rect.w, 1e-12)
        assertEquals(0.1, rect.h, 1e-12)
    }
}
