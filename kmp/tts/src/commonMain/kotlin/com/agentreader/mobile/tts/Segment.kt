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
) {
    /**
     * What the voice is actually given: [text] with the page's line wraps folded away.
     *
     * A page reports one `\n` wherever its layout wrapped a line, so a sentence that runs over
     * three lines would otherwise reach the engine with line breaks inside it and be read with a
     * pause in the middle of a thought — or worse, spoken as three "sentences". CJK halves join
     * with nothing, Latin halves with a single space, and a word the layout hyphenated across two
     * lines is joined again. [text] stays the exact slice of the page so highlighting still lands.
     */
    val speech: String by lazy(LazyThreadSafetyMode.NONE) { foldWraps(text) }
}

/** Options for [splitSentences]. */
data class SegmentOptions(
    /**
     * Hard ceiling per segment; longer sentences are split at secondary punctuation.
     *
     * Matches the desktop player's `READ_MAX_CHARS`: past this length a single utterance takes so
     * long that pause and "下一句" feel unresponsive.
     */
    val maxChars: Int = 220,
    /**
     * Extra hard boundaries (UTF-16 offsets). Paged reading uses these to cut a paragraph where
     * it crosses a page, so the second half gets its own segment and the page turns first.
     */
    val breaks: List<Int> = emptyList(),
)

private val SENTENCE_END = setOf(
    '。', '！', '？', '；', '…', '!', '?', ';',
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
 * sentence; a **blank** line always does; anything longer than [SegmentOptions.maxChars] is split
 * again at secondary punctuation.
 *
 * One line break is not a sentence end. The page text this runs on comes from a laid-out page
 * (KitePDF's `plainText`, lines joined with `\n`, blocks with `\n\n`), so a single `\n` sits
 * wherever the renderer wrapped a line — roughly every 25 characters on a phone. Treating it as a
 * paragraph break is what turned one sentence into two or three clipped ones. A blank line is the
 * real paragraph boundary, and that still ends the sentence.
 */
fun splitSentences(text: String, options: SegmentOptions = SegmentOptions()): List<Segment> {
    val maxChars = maxOf(40, options.maxChars)
    val breaks = options.breaks
        .filter { it > 0 && it < text.length }
        .sorted()

    // A line break only wraps when the line that ended was a full measure; a short line ends a
    // paragraph (or holds a heading the extractor put inside the paragraph's block).
    val measure = typicalLineLength(text)
    val out = ArrayList<Segment>()
    var start = 0
    var index = 0
    var lineStart = 0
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
                lineStart = at
            }
        }
        if (index >= text.length) break

        val ch = text[index]
        when {
            ch == '\n' || ch == '\r' -> {
                val run = lineBreakRun(text, index)
                // Two breaks (a blank line, or `\n\n` between blocks) end the paragraph. One
                // break is the layout wrapping, and the sentence carries on across it — unless
                // the line it ended was too short to be a full line, which makes it a real
                // break: a heading, a line of verse, a paragraph the extractor ran together.
                val wrapped = run.breaks < 2 && isFullLine(text, lineStart, index, measure)
                if (!wrapped) flush(run.end)
                index = run.end
                lineStart = run.end
            }

            ch in SENTENCE_END -> {
                var j = index + 1
                // "？！", "……", "!!" are one boundary, not several empty sentences.
                while (j < text.length && text[j] in SENTENCE_END) j++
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

/** The median length of the page's non-empty lines: what one full line of this page looks like. */
private fun typicalLineLength(text: String): Int {
    val lengths = ArrayList<Int>()
    var i = 0
    var lineStart = 0
    while (i <= text.length) {
        if (i == text.length || text[i] == '\n' || text[i] == '\r') {
            val length = lineLength(text, lineStart, i)
            if (length > 0) lengths += length
            i++
            while (i < text.length && (text[i] == '\n' || text[i] == '\r' || text[i].isWhitespace())) i++
            lineStart = i
            if (i >= text.length) break
            continue
        }
        i++
    }
    if (lengths.isEmpty()) return 0
    lengths.sort()
    return lengths[lengths.size / 2]
}

/** True when the line `[from, toExclusive)` is long enough to have been wrapped at the margin. */
private fun isFullLine(text: String, from: Int, toExclusive: Int, measure: Int): Boolean {
    if (measure <= 0) return true
    return lineLength(text, from, toExclusive) * 5 >= measure * 3
}

private fun lineLength(text: String, from: Int, toExclusive: Int): Int {
    var a = from
    var b = toExclusive
    while (a < b && text[a].isWhitespace()) a++
    while (b > a && text[b - 1].isWhitespace()) b--
    return b - a
}

/** A run of line breaks and the whitespace between them: where it ends, and how many breaks it holds. */
private class BreakRun(val end: Int, val breaks: Int)

/**
 * Reads the line break (or blank line) starting at [from]. `\r\n` counts as one break; spaces
 * between two breaks do not turn a blank line back into a wrap.
 */
private fun lineBreakRun(text: String, from: Int): BreakRun {
    var i = from
    var breaks = 0
    while (i < text.length) {
        val c = text[i]
        if (c == '\r') {
            i++
            if (i < text.length && text[i] == '\n') i++
            breaks++
        } else if (c == '\n') {
            i++
            breaks++
        } else if (c == ' ' || c == '\t' || c == '\u00A0' || c == '\u3000') {
            i++
        } else {
            break
        }
    }
    return BreakRun(i, breaks)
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

/**
 * Cuts an over-long sentence at the nearest secondary punctuation before [maxChars], so the cut
 * lands where a reader would pause, and hard at [maxChars] when there is none.
 *
 * Three things keep the pieces usable: a comma in the first [MIN_PIECE] characters is not a
 * candidate (a "Together," of nine characters is not a sentence), a hard cut never splits a Latin
 * word or a surrogate pair, and a last scrap shorter than [WIDOW_CHARS] is kept with the piece
 * before it instead of standing alone.
 */
private fun splitLong(text: String, segment: Segment, maxChars: Int): List<Segment> {
    val pieces = ArrayList<Segment>()
    var pieceStart = segment.start

    fun cut(endExclusive: Int) {
        val piece = trimmed(text, pieceStart, endExclusive)
        if (piece != null) pieces += piece
        pieceStart = endExclusive
    }

    while (segment.end - pieceStart > maxChars) {
        val limit = pieceStart + maxChars
        var lastBreak = -1
        var i = pieceStart + MIN_PIECE
        while (i < limit) {
            if (text[i] in SECONDARY) lastBreak = i + 1
            i++
        }
        var cutAt = if (lastBreak > pieceStart) lastBreak else hardCut(text, pieceStart, limit)
        if (segment.end - cutAt < WIDOW_CHARS) cutAt = segment.end
        cut(cutAt)
    }
    if (pieceStart < segment.end) cut(segment.end)
    return pieces
}

/** [maxChars] away, backed off to the start of a Latin word and never between surrogate halves. */
private fun hardCut(text: String, from: Int, limit: Int): Int {
    var cut = safeCut(text, limit)
    var steps = 0
    while (cut > from + 1 && steps < 12 && isLatinWordChar(text[cut - 1]) && isLatinWordChar(text[cut])) {
        cut--
        steps++
    }
    return maxOf(cut, from + 1)
}

private fun isLatinWordChar(c: Char): Boolean = (c.isLetterOrDigit() || c == '\'' || c == '-') && c.code < 0x2E80

/** Never cut between the two halves of a surrogate pair: the halves would be broken text. */
private fun safeCut(text: String, cut: Int): Int =
    if (cut > 0 && cut < text.length && text[cut - 1].isHighSurrogate() && text[cut].isLowSurrogate()) cut - 1 else cut

/** A piece never gets cut at punctuation this early into it. */
private const val MIN_PIECE = 20

/** A trailing scrap shorter than this is not worth hearing on its own. */
private const val WIDOW_CHARS = 12

// ---------------------------------------------------------------------------------------------
// Folding the page's line wraps out of what gets spoken
// ---------------------------------------------------------------------------------------------

/**
 * [text] with its line wraps folded: `"属于\n美国人"` becomes `"属于美国人"` and
 * `"the\ncat"` becomes `"the cat"`. A line that ends the page (a trailing `\n`) is dropped.
 */
private fun foldWraps(text: String): String {
    if (text.indexOf('\n') < 0 && text.indexOf('\r') < 0) return text
    val out = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c != '\n' && c != '\r') {
            out.append(c)
            i++
            continue
        }
        // Drop the spaces that sit just before the wrap, and step over the wrap and the spaces
        // that sit just after it, so "the \n cat" folds to "the cat" and not "the  cat".
        while (out.isNotEmpty() && (out[out.length - 1] == ' ' || out[out.length - 1] == '\t')) {
            out.setLength(out.length - 1)
        }
        var j = i
        while (j < text.length && (text[j] == '\n' || text[j] == '\r' || text[j] == ' ' || text[j] == '\t')) j++
        val prev = out.lastOrNull()
        val next = text.getOrNull(j)
        if (prev != null && next != null) {
            val hyphenated = prev == '-' && out.length >= 2 && out[out.length - 2].isLetter() && next.isLetter()
            when {
                // A layout hyphen is not part of the word: "exam-\nple" is "example".
                hyphenated -> out.setLength(out.length - 1)
                // Latin words on two lines still need their space; CJK and closing punctuation do not.
                !isCjk(prev) && !isCjk(next) && next !in CLOSERS -> out.append(' ')
            }
        }
        i = j
    }
    return out.toString()
}

/** Han, kana, CJK punctuation and full-width forms: scripts that set no spaces between words. */
private fun isCjk(c: Char): Boolean =
    c in '\u2E80'..'\u9FFF' || c in '\u3000'..'\u303F' || c in '\uF900'..'\uFAFF' ||
        c in '\uFE30'..'\uFE4F' || c in '\uFF00'..'\uFFEF'
