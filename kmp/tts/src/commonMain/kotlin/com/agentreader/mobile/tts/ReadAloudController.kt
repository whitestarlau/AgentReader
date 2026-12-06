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
                text = parts.first().text,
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
                segments = splitSentences(textProvider())
                cursor = 0
                if (segments.isEmpty()) {
                    update(ReadAloudStatus(error = "这一页没有可朗读的文字"))
                    return
                }
                update(ReadAloudStatus(
                    state = ReadAloudState.Speaking,
                    text = segments.first().text,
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
        chain.stop()
        update(status.copy(state = ReadAloudState.Paused))
    }

    fun stop() {
        job?.cancel()
        job = null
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
        chain.stop()
        cursor = bounded
        val segment = segments[bounded]
        update(status.copy(
            text = segment.text,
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
                        text = segment.text,
                        index = cursor,
                        total = segments.size,
                        start = segmentStart(segment),
                        end = segmentEnd(segment),
                    ))
                    val outcome = chain.speak(SpeakRequest(segment.text, rate = rate))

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

                // Page finished: ask the reader to turn and continue, if it can.
                val advance = onRequestNextPage
                if (advance != null && status.state == ReadAloudState.Speaking) {
                    if (advance()) {
                        segments = splitSentences(textProvider())
                        cursor = 0
                        if (segments.isNotEmpty()) {
                            update(status.copy(
                                total = segments.size,
                                index = 0,
                                text = segments.first().text,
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

    fun close() {
        job?.cancel()
        chain.close()
    }
}
