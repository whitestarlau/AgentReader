package com.agentreader.mobile.tts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Where the read-aloud session currently is. */
enum class ReadAloudState { Idle, Speaking, Paused }

/** How many pages read-aloud may turn over looking for something to say before it gives up. */
private const val MAX_SILENT_PAGE_TURNS = 5

/** How many sentences are synthesized ahead while one is playing (the desktop player's look-ahead). */
private const val PREFETCH_AHEAD = 2

/** What the reader shows: the sentence being spoken plus one-line status. */
data class ReadAloudStatus(
    val state: ReadAloudState = ReadAloudState.Idle,
    val text: String = "",
    val index: Int = 0,
    val total: Int = 0,
    val error: String? = null,
    /**
     * Offsets of the current sentence inside the text the controller was given. The reader uses
     * them to paint the sentence in place; they are -1 when nothing is being spoken.
     */
    val start: Int = -1,
    val end: Int = -1,
)

/**
 * Sentence-by-sentence read-aloud over whatever text the reader hands it.
 *
 * Reading one sentence at a time is what makes practical sense on mobile: pause/stop land between
 * sentences (so they feel immediate), the UI can highlight the exact sentence, and a long page
 * never blocks on one giant synthesis call.
 *
 * The controller owns no platform code: it talks to a [TtsChain], so the same logic runs on
 * Android (system voice), iOS (AVSpeechSynthesizer) and desktop (macOS `say`).
 */
class ReadAloudController(
    private val scope: CoroutineScope,
    private val chain: TtsChain,
    /** Pulls the text for the current position; called when a page/chapter starts. */
    textProvider: () -> String,
    /** Called when the current page's sentences run out (turn the page and continue). */
    onRequestNextPage: (suspend () -> Boolean)? = null,
    var rate: Float = 1f,
) {
    /**
     * Both of these are reassigned by the reader whenever it opens a document: the controller
     * outlives the composition (a foreground service keeps it speaking with the screen off), so it
     * cannot take them once at construction.
     */
    var textProvider: () -> String = textProvider

    var onRequestNextPage: (suspend () -> Boolean)? = onRequestNextPage

    /** Called on every status change; the notification and the MediaSession listen here. */
    var onStatusChanged: ((ReadAloudStatus) -> Unit)? = null

    /**
     * Tells the controller which segments are page furniture rather than prose — the page number
     * or running head the page text carries in its margin. Only the document knows where a line
     * sits, so the reader supplies this; such a segment is never spoken, and the reader never has
     * to listen to "807" at the end of every page.
     */
    var skipSegment: ((Segment) -> Boolean)? = null

    /** Engine policy changes take effect on the next sentence, without restarting playback. */
    fun updateEngineMode(mode: TtsEngineMode) {
        chain.mode = mode
    }
    var status by mutableStateOf(ReadAloudStatus())
        private set

    private fun update(next: ReadAloudStatus) {
        status = next
        onStatusChanged?.invoke(next)
    }

    private var job: Job? = null

    /** The look-ahead synthesis for the next sentences; cancelled whenever the cursor moves. */
    private var prefetchJob: Job? = null

    private val lock = Mutex()

    /** Segments of the current page, in reading order. */
    private var segments: List<Segment> = emptyList()
    private var cursor = 0

    /**
     * True while speaking a passage picked in the selection toolbar rather than the page at the
     * cursor. Offsets are then relative to that passage, so the reader must not try to highlight
     * them inside the page — see [segmentStart]/[segmentEnd].
     */
    private var oneOff = false

    /** Offsets are negative for a one-off passage: there is no page range to paint. */
    private fun segmentStart(segment: Segment): Int = if (oneOff) -1 else segment.start
    private fun segmentEnd(segment: Segment): Int = if (oneOff) -1 else segment.end

    /**
     * Sentences of the page at the cursor. [skipSegment] drops the page number and running head
     * the page text carries in its margin: they are on the page, but not read aloud.
     */
    private fun loadSegments(): List<Segment> {
        val parts = splitSentences(textProvider())
        val skip = skipSegment ?: return parts
        return parts.filterNot(skip)
    }

    /**
     * Speaks exactly [text] once, for the selection toolbar's 朗读. It does not touch the page
     * cursor and does not turn pages when the passage ends.
     */
    fun speakOnce(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val parts = splitSentences(trimmed)
        if (parts.isEmpty()) return
        job?.cancel()
        job = null
        chain.stop()
        oneOff = true
        segments = parts
        cursor = 0
        update(
            ReadAloudStatus(
                state = ReadAloudState.Speaking,
                text = parts.first().speech,
                index = 0,
                total = parts.size,
                start = -1,
                end = -1,
            ),
        )
        runLoop()
    }

    /** True when the current playback came from 朗读选中文本 rather than 朗读这一页. */
    val speakingSelection: Boolean get() = oneOff

    /** Starts (or resumes) speaking from the current sentence. */
    fun start() {
        when (status.state) {
            ReadAloudState.Speaking -> return
            ReadAloudState.Paused -> {
                // Resume continues with the sentence we stopped at, not the one after it.
                update(status.copy(state = ReadAloudState.Speaking, error = null))
                runLoop()
            }

            ReadAloudState.Idle -> {
                oneOff = false
                segments = loadSegments()
                cursor = 0
                if (segments.isEmpty()) {
                    update(ReadAloudStatus(error = "这一页没有可朗读的文字"))
                    return
                }
                update(ReadAloudStatus(
                    state = ReadAloudState.Speaking,
                    text = segments.first().speech,
                    index = 0,
                    total = segments.size,
                    start = segments.first().start,
                    end = segments.first().end,
                ))
                runLoop()
            }
        }
    }

    fun pause() {
        if (status.state != ReadAloudState.Speaking) return
        job?.cancel()
        job = null
        prefetchJob?.cancel()
        prefetchJob = null
        chain.stop()
        update(status.copy(state = ReadAloudState.Paused))
    }

    fun stop() {
        job?.cancel()
        job = null
        prefetchJob?.cancel()
        prefetchJob = null
        chain.stop()
        segments = emptyList()
        cursor = 0
        oneOff = false
        update(ReadAloudStatus())
    }

    /** Re-reads the current page from its first sentence. */
    fun restart() {
        stop()
        start()
    }

    /**
     * Skips to the next sentence (or back one) and keeps speaking.
     *
     * Walking sentences rather than seconds is what makes a reader usable while washing dishes:
     * "I missed that, back one" is one tap, and it always lands on a sentence boundary.
     */
    // Relative to what the user sees, not to the internal cursor: once playback ran off the end of
    // the page the cursor is past the last sentence, and "上一句" must land on that last sentence.
    fun nextSentence() = moveTo(status.index + 1)

    fun previousSentence() = moveTo(status.index - 1)

    private fun moveTo(target: Int) {
        if (segments.isEmpty()) return
        val bounded = target.coerceIn(0, segments.lastIndex)
        val wasSpeaking = status.state == ReadAloudState.Speaking
        job?.cancel()
        job = null
        prefetchJob?.cancel()
        prefetchJob = null
        chain.stop()
        cursor = bounded
        val segment = segments[bounded]
        update(status.copy(
            text = segment.speech,
            index = bounded,
            total = segments.size,
            start = segmentStart(segment),
            end = segmentEnd(segment),
            error = null,
        ))
        // Stepping while playing keeps playing; stepping while paused stays paused, like every
        // audiobook player — otherwise "let me hear that again" would race the voice.
        if (wasSpeaking) {
            update(status.copy(state = ReadAloudState.Speaking))
            runLoop()
        }
    }

    private fun runLoop() {
        job?.cancel()
        job = scope.launch {
            lock.withLock {
                while (true) {
                    if (status.state != ReadAloudState.Speaking) return@withLock
                    val segment = segments.getOrNull(cursor) ?: break

                    update(status.copy(
                        text = segment.speech,
                        index = cursor,
                        total = segments.size,
                        start = segmentStart(segment),
                        end = segmentEnd(segment),
                    ))
                    // Start the next sentences synthesizing now: the voice should not sit in
                    // silence at a sentence boundary while the endpoint answers.
                    prefetchAhead(cursor + 1)
                    val outcome = chain.speak(SpeakRequest(segment.speech, rate = rate))

                    when (outcome) {
                        SpeakOutcome.Spoken -> cursor++
                        SpeakOutcome.Stopped -> return@withLock
                        is SpeakOutcome.Failed -> {
                            update(status.copy(
                                state = ReadAloudState.Idle,
                                error = outcome.error.message,
                            ))
                            return@withLock
                        }
                    }
                }

                // A passage picked with 朗读选中文本 ends where it ends: no page turn, no restart.
                if (oneOff) {
                    oneOff = false
                    update(status.copy(state = ReadAloudState.Idle, error = null))
                    return@withLock
                }

                // Page finished: ask the reader to turn and continue, if it can. A page that has
                // nothing to say (a plate, a blank, a page that is only its number) is skipped the
                // same way, so a book with a section of images does not stop the reading.
                val advance = onRequestNextPage
                if (advance != null && status.state == ReadAloudState.Speaking) {
                    var turns = 0
                    while (turns++ < MAX_SILENT_PAGE_TURNS && advance()) {
                        prefetchJob?.cancel()
                        segments = loadSegments()
                        cursor = 0
                        if (segments.isNotEmpty()) {
                            update(status.copy(
                                total = segments.size,
                                index = 0,
                                text = segments.first().speech,
                                start = segments.first().start,
                                end = segments.first().end,
                            ))
                            runLoop()
                            return@withLock
                        }
                    }
                }
                update(status.copy(state = ReadAloudState.Idle, error = null))
            }
        }
    }

    /**
     * Synthesizes the next [PREFETCH_AHEAD] sentences while this one is still being spoken.
     *
     * Reading one sentence at a time costs a network round trip per sentence on the online
     * engines, and paying it *after* the voice stops is what makes the reader pause a second or
     * two between sentences. The desktop player does the same thing; this is its mobile twin.
     * Best effort: engines that stream from the device have nothing to warm and ignore it.
     */
    private fun prefetchAhead(from: Int) {
        prefetchJob?.cancel()
        if (from >= segments.size) return
        val page = segments
        val speechRate = rate
        prefetchJob = scope.launch {
            for (index in from until minOf(from + PREFETCH_AHEAD, page.size)) {
                if (status.state != ReadAloudState.Speaking) return@launch
                chain.prepare(SpeakRequest(page[index].speech, rate = speechRate))
            }
        }
    }

    fun close() {
        job?.cancel()
        prefetchJob?.cancel()
        chain.close()
    }
}
