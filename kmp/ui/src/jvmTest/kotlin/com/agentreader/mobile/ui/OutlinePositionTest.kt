package com.agentreader.mobile.ui

import com.agentreader.mobile.engine.OutlineEntry
import kotlin.test.Test
import kotlin.test.assertEquals

/** The outline marks the section the reader is inside; being off by one is a visible bug. */
class OutlinePositionTest {

    private fun pageEntry(title: String, page: Int, depth: Int = 0) =
        OutlineEntry(title = title, page = page, depth = depth)

    private fun chapterEntry(title: String, chapter: Int, depth: Int = 0) =
        OutlineEntry(title = title, chapter = chapter, depth = depth)

    private val pdf = listOf(
        pageEntry("前言", 1),
        pageEntry("第一章", 10),
        pageEntry("第二章", 40),
        pageEntry("附录", 90),
    )

    @Test
    fun insideASectionMarksItsEntry() {
        assertEquals(0, currentOutlineIndex(pdf, chapter = null, page = 1))
        assertEquals(0, currentOutlineIndex(pdf, chapter = null, page = 9))
        assertEquals(1, currentOutlineIndex(pdf, chapter = null, page = 10))
        assertEquals(1, currentOutlineIndex(pdf, chapter = null, page = 39))
        assertEquals(2, currentOutlineIndex(pdf, chapter = null, page = 40))
        assertEquals(3, currentOutlineIndex(pdf, chapter = null, page = 910))
    }

    @Test
    fun beforeTheFirstEntryMarksNothing() {
        assertEquals(-1, currentOutlineIndex(pdf, chapter = null, page = null))
        assertEquals(-1, currentOutlineIndex(emptyList(), chapter = null, page = 3))
    }

    @Test
    fun epubUsesChaptersNotPages() {
        val epub = listOf(
            chapterEntry("Titlepage", 0),
            chapterEntry("I", 2),
            chapterEntry("II", 5),
        )
        assertEquals(0, currentOutlineIndex(epub, chapter = 0, page = null))
        assertEquals(0, currentOutlineIndex(epub, chapter = 1, page = null))
        assertEquals(1, currentOutlineIndex(epub, chapter = 2, page = null))
        assertEquals(2, currentOutlineIndex(epub, chapter = 7, page = null))
    }

    @Test
    fun entriesWithoutAPositionAreSkipped() {
        val mixed = listOf(
            OutlineEntry(title = "无位置", page = null, depth = 0),
            pageEntry("有位置", 5),
        )
        assertEquals(1, currentOutlineIndex(mixed, chapter = null, page = 6))
    }
}
