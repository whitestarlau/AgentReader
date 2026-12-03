package com.agentreader.mobile.tts

/**
 * One spoken unit: a sentence (or a paragraph fragment that was too long to be one).
 *
 * [start]/[end] are UTF-16 offsets into the text handed to [splitSentences], and
 * `text.substring(start, end) == text` always holds — the reader relies on that to highlight
 * exactly what the voice is saying, on engines that report no timestamps at all.
 */
data class Segment(
    val text: String,
    val start: Int,
    val end: Int,
)

/** Options for [splitSentences]. */
data class SegmentOptions(
    /** Hard ceiling per segment; longer sentences are split at secondary punctuation. */
    val maxChars: Int = 400,
    /**
     * Extra hard boundaries (UTF-16 offsets). Paged reading uses these to cut a paragraph where
     * it crosses a page, so the second half gets its own segment and the page turns first.
     */
    val breaks: List<Int> = emptyList(),
)

private val SENTENCE_END = setOf(
    '。', '！', '？', '；', '…', '!', '?', ';', '\n', '\r',
)
private val CLOSERS = setOf(
    '」', '』', '”', '’', '）', ')', ']', '】', '》', '〉', '»',
)
private val SECONDARY = setOf('，', '、', ',', '：', ':', '—', '－')

/** Latin abbreviations whose trailing period must not end a sentence. */
private val ABBREVIATIONS = listOf(
    "mr.", "mrs.", "ms.", "dr.", "prof.", "st.", "jr.", "sr.", "vs.", "etc.",
    "e.g.", "i.e.", "fig.", "no.", "inc.", "ltd.", "al.",
)

/**
 * Splits mixed Chinese/English book text into sentences, keeping every range exact.
 *
 * Rules (ported from the desktop app, so both platforms break at the same places):
 * CJK terminators plus `.!?;` end a sentence; trailing closing quotes and repeated punctuation
 * stay with the sentence they close; Latin decimal points and common abbreviations do not end a
 * sentence; paragraph breaks always do; anything longer than [SegmentOptions.maxChars] is split
 * again at secondary punctuation.
 */
fun splitSentences(text: String, options: SegmentOptions = SegmentOptions()): List<Segment> {
    val maxChars = maxOf(40, options.maxChars)
    val breaks = options.breaks
        .filter { it > 0 && it < text.length }
        .sorted()

    val out = ArrayList<Segment>()
    var start = 0
    var index = 0
    var breakIndex = 0

    fun flush(endExclusive: Int) {
        val piece = trimmed(text, start, endExclusive)
        if (piece != null) out += piece
        start = endExclusive
    }

    while (index < text.length) {
        // A forced boundary (page break) cuts here even mid-sentence.
        while (breakIndex < breaks.size && breaks[breakIndex] <= index) {
            val at = breaks[breakIndex++]
            if (at > start) {
                flush(at)
                index = at
            }
        }
        if (index >= text.length) break

        val ch = text[index]
        when {
            ch == '\n' || ch == '\r' -> {
                var j = index
                while (j < text.length && (text[j] == '\n' || text[j] == '\r')) j++
                flush(j)
                index = j
            }

            ch in SENTENCE_END -> {
                var j = index + 1
                // "？！", "……", "!!" are one boundary, not several empty sentences.
                while (j < text.length && text[j] in SENTENCE_END && !text[j].isWhitespace()) j++
                j = consumeClosers(text, j)
                flush(j)
                index = j
            }

            ch == '.' && isDotTerminator(text, index) -> {
                val j = consumeClosers(text, index + 1)
                flush(j)
                index = j
            }

            else -> index++
        }
    }
    if (start < text.length) flush(text.length)

    if (out.all { it.text.length <= maxChars }) return out
    return out.flatMap { splitLong(text, it, maxChars) }
}

private fun consumeClosers(text: String, from: Int): Int {
    var j = from
    while (j < text.length && text[j] in CLOSERS) j++
    return j
}

/** A `.` ends a sentence unless it is a decimal point, an ellipsis, or a known abbreviation. */
private fun isDotTerminator(text: String, index: Int): Boolean {
    if (index + 1 < text.length && text[index + 1] == '.') return false // "..." handled by '…' rules
    if (index > 0 && text[index - 1].isDigit() && index + 1 < text.length && text[index + 1].isDigit()) {
        return false
    }
    if (index + 1 < text.length && !text[index + 1].isWhitespace() && text[index + 1] !in CLOSERS) {
        // "e.g.x" / "3.5" style: no space after the dot means it is not a sentence end.
        if (!text[index + 1].isUpperCase()) return false
    }
    val tail = text.substring(maxOf(0, index - 8), index + 1).lowercase()
    return ABBREVIATIONS.none { tail.endsWith(it) }
}

private fun trimmed(text: String, start: Int, endExclusive: Int): Segment? {
    var from = start
    var to = endExclusive
    while (from < to && text[from].isWhitespace()) from++
    while (to > from && text[to - 1].isWhitespace()) to--
    if (from >= to) return null
    return Segment(text.substring(from, to), from, to)
}

/** Cuts an over-long sentence at secondary punctuation, then hard at [maxChars]. */
private fun splitLong(text: String, segment: Segment, maxChars: Int): List<Segment> {
    val pieces = ArrayList<Segment>()
    var pieceStart = segment.start
    var lastBreak = -1

    fun cut(endExclusive: Int) {
        val piece = trimmed(text, pieceStart, endExclusive)
        if (piece != null) pieces += piece
        pieceStart = endExclusive
        lastBreak = -1
    }

    var i = segment.start
    while (i < segment.end) {
        val ch = text[i]
        if (ch in SECONDARY) lastBreak = i + 1
        if (i - pieceStart + 1 >= maxChars) {
            val cutAt = if (lastBreak > pieceStart) lastBreak else i + 1
            cut(cutAt)
            i = cutAt
            continue
        }
        i++
    }
    if (pieceStart < segment.end) cut(segment.end)
    return pieces
}
