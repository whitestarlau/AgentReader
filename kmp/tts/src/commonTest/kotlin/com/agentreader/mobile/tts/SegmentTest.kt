package com.agentreader.mobile.tts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The splitter decides where the voice pauses *and* what gets highlighted, so the tests are the
 * same cases the desktop app pins: exact offsets, quotes, decimals, abbreviations, page breaks.
 */
class SegmentTest {

    private fun texts(input: String, options: SegmentOptions = SegmentOptions()): List<String> =
        splitSentences(input, options).map { it.text }

    private fun assertOffsetsExact(input: String, segments: List<Segment>) {
        for (segment in segments) {
            assertEquals(segment.text, input.substring(segment.start, segment.end), "offset drift: ${segment.text}")
        }
    }

    @Test
    fun splitsOnCjkTerminatorsAndKeepsOffsetsExact() {
        val input = "第一句。第二句！第三句？"
        val segments = splitSentences(input)

        assertEquals(listOf("第一句。", "第二句！", "第三句？"), segments.map { it.text })
        assertOffsetsExact(input, segments)
    }

    @Test
    fun keepsClosingQuotesWithTheirSentence() {
        val input = "他说：“走。”然后离开。"
        assertEquals(listOf("他说：“走。”", "然后离开。"), texts(input))
    }

    @Test
    fun treatsRepeatedPunctuationAsOneBoundary() {
        assertEquals(
            listOf("真的吗？！", "好吧……", "我们继续。"),
            texts("真的吗？！好吧……我们继续。"),
        )
    }

    @Test
    fun doesNotSplitDecimalsOrLatinAbbreviations() {
        assertEquals(
            listOf("Pi is 3.14 today.", "Mr. Smith agreed.", "Done."),
            texts("Pi is 3.14 today. Mr. Smith agreed. Done."),
        )
    }

    @Test
    fun splitsParagraphsOnNewlinesAndTrims() {
        val input = "第一段。\n\n第二段。\n  第三段"
        val segments = splitSentences(input)

        assertEquals(listOf("第一段。", "第二段。", "第三段"), segments.map { it.text })
        assertOffsetsExact(input, segments)
    }

    @Test
    fun splitsOverLongSentencesAtSecondaryPunctuation() {
        val long = "甲".repeat(60) + "，" + "乙".repeat(60) + "，" + "丙".repeat(60) + "。"
        val segments = splitSentences(long, SegmentOptions(maxChars = 100))

        assertTrue(segments.size >= 2, "expected the sentence to be split")
        assertTrue(segments.all { it.text.length <= 100 }, segments.map { it.text.length }.toString())
        assertOffsetsExact(long, segments)
        assertTrue(segments.last().text.endsWith("。"), "the terminator stays with the last piece")
    }

    @Test
    fun hardSplitsTextWithNoSecondaryPunctuation() {
        val long = "丙".repeat(250)
        val segments = splitSentences(long, SegmentOptions(maxChars = 100))

        assertTrue(segments.size >= 3, segments.size.toString())
        assertTrue(segments.all { it.text.length <= 100 })
        assertEquals(long, segments.joinToString("") { it.text })
        assertOffsetsExact(long, segments)
    }

    @Test
    fun neverSplitsASurrogatePair() {
        // An emoji is two UTF-16 units: cutting between them would produce broken text.
        val long = "😀".repeat(60)
        val segments = splitSentences(long, SegmentOptions(maxChars = 61))

        assertOffsetsExact(long, segments)
        assertEquals(long, segments.joinToString("") { it.text })
        // A broken pair shows up as a piece that starts on a low half or ends on a high half.
        assertTrue(
            segments.none { it.text.first().isLowSurrogate() || it.text.last().isHighSurrogate() },
            segments.map { it.text.length }.toString(),
        )
    }

    @Test
    fun aWrappedPageLineDoesNotEndTheSentence() {
        // A laid-out page puts one "\n" wherever the renderer wrapped a line, roughly every 25
        // characters on a phone. Only a blank line is a paragraph break.
        val input = "甲甲甲甲甲甲甲甲甲甲，\n乙乙乙乙乙乙乙乙乙乙。\n\n丙丙丙丙丙丙丙丙丙丙。"
        val segments = splitSentences(input)

        assertEquals(2, segments.size, segments.map { it.text }.toString())
        assertEquals("甲甲甲甲甲甲甲甲甲甲，\n乙乙乙乙乙乙乙乙乙乙。", segments[0].text)
        assertEquals("丙丙丙丙丙丙丙丙丙丙。", segments[1].text)
        assertOffsetsExact(input, segments)
    }

    @Test
    fun speechFoldsTheWrapOutOfWhatIsSpoken() {
        val input = "甲甲甲甲甲甲甲甲甲甲，\n乙乙乙乙乙乙乙乙乙乙。"
        val segment = splitSentences(input).single()

        // The slice has to stay exact for the highlight; the voice gets it without the wrap.
        assertEquals(input, segment.text)
        assertEquals("甲甲甲甲甲甲甲甲甲甲，乙乙乙乙乙乙乙乙乙乙。", segment.speech)
    }

    @Test
    fun speechJoinsWrappedLatinLinesWithASingleSpace() {
        val input = "The quick brown\nfox jumps over\nthe lazy dog."
        val segment = splitSentences(input).single()

        assertEquals("The quick brown fox jumps over the lazy dog.", segment.speech)
    }

    @Test
    fun speechRejoinsAWordHyphenatedAcrossALineBreak() {
        val segment = splitSentences("Reading a long compres-\nsion test.").single()

        assertEquals("Reading a long compression test.", segment.speech)
    }

    @Test
    fun aRealPageBreaksAtSentencesNotAtLines() {
        // The first page of a real EPUB laid out on a phone (see 资治通鉴): every line ends
        // mid-sentence, and every paragraph but the last ends with a blank line.
        val page = "臣光曰：臣闻天子之职莫大于礼，礼莫大于分，分莫大于\n" +
            "名。何谓礼？纪纲是也；何谓分？君臣是也；何谓名？\n" +
            "公、侯、卿、大夫是也。\n\n" +
            "文王序《易》，以乾坤为首。"
        val segments = splitSentences(page)

        assertEquals(
            listOf(
                "臣光曰：臣闻天子之职莫大于礼，礼莫大于分，分莫大于名。",
                "何谓礼？",
                "纪纲是也；",
                "何谓分？",
                "君臣是也；",
                "何谓名？",
                "公、侯、卿、大夫是也。",
                "文王序《易》，以乾坤为首。",
            ),
            segments.map { it.speech },
        )
        assertOffsetsExact(page, segments)
    }

    @Test
    fun returnsNothingForWhitespaceOnlyInput() {
        assertTrue(splitSentences("   \n\n  ").isEmpty())
    }

    @Test
    fun forcedBreaksCutASentenceWhereAsked() {
        val text = "这一句话被分页切开了前后两半。"
        val segments = splitSentences(text, SegmentOptions(breaks = listOf(8)))

        assertEquals(2, segments.size)
        assertEquals("这一句话被分页切", segments[0].text)
        assertEquals("开了前后两半。", segments[1].text)
        assertEquals(0, segments[0].start)
        assertEquals(8, segments[0].end)
        assertOffsetsExact(text, segments)
    }

    @Test
    fun everySegmentMapsBackToTheOriginalText() {
        val text = "巴菲特致股东的信 2016。\n\n伯克希尔·哈撒韦的每股账面价值增长了 10.7%。" +
            "他说：“复利是第八大奇迹。”然后笑了笑！"
        val segments = splitSentences(text)

        assertTrue(segments.isNotEmpty())
        assertOffsetsExact(text, segments)
        assertTrue(segments.all { it.text.isNotBlank() }, "no blank segments")
        // Concatenating the pieces in order reproduces the text apart from trimmed whitespace.
        assertEquals(
            text.filterNot { it.isWhitespace() },
            segments.joinToString("") { it.text }.filterNot { it.isWhitespace() },
        )
    }
}
