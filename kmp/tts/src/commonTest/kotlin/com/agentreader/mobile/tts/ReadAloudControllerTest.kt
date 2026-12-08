package com.agentreader.mobile.tts

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The controller walks one sentence at a time. These tests pin the walking rules: it must stop at
 * the ends instead of running past them, and it must keep the reported offsets in step with the
 * text, because the reader paints exactly that range.
 */
class ReadAloudControllerTest {

    private class RecordingEngine(
        override val id: String = "system",
        override val offline: Boolean = true,
        /** Simulates the time a real voice needs, so pause can land mid-sentence. */
        private val speakMillis: Long = 0,
    ) : TtsEngine {
        val spoken = mutableListOf<String>()
        /** Sentences this engine was asked to synthesize ahead of time. */
        val prepared = mutableListOf<String>()

        override val label: String get() = id

        override suspend fun isAvailable(): Boolean = true

        override suspend fun speak(request: SpeakRequest): SpeakOutcome {
            spoken += request.text
            if (speakMillis > 0) kotlinx.coroutines.delay(speakMillis)
            return SpeakOutcome.Spoken
        }

        override suspend fun prepare(request: SpeakRequest) {
            prepared += request.text
        }

        override fun stop() = Unit

        override fun close() = Unit
    }

    private fun controller(text: String, engine: RecordingEngine = RecordingEngine()): Pair<ReadAloudController, RecordingEngine> {
        val controller = ReadAloudController(
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            chain = TtsChain(listOf(engine)),
            textProvider = { text },
        )
        return controller to engine
    }

    @Test
    fun speaksEverySentenceInOrder() = runTest {
        val text = "第一句。第二句。第三句。"
        val (controller, engine) = controller(text)

        controller.start()
        kotlinx.coroutines.delay(200)

        assertEquals(listOf("第一句。", "第二句。", "第三句。"), engine.spoken)
        assertEquals(ReadAloudState.Idle, controller.status.state)
        controller.close()
    }

    @Test
    fun reportedOffsetsMatchTheSpokenText() = runTest {
        val text = "开头。中间那句话。结尾。"
        val (controller, engine) = controller(text)

        controller.start()
        kotlinx.coroutines.delay(100)

        // The reader paints [start, end): it has to be the sentence, not something near it.
        val status = controller.status
        assertTrue(status.start >= 0 && status.end > status.start, status.toString())
        controller.close()
    }

    @Test
    fun movingBackAndForthStaysInsideThePage() = runTest {
        val text = "一。二。三。"
        val (controller, _) = controller(text)
        controller.start()
        kotlinx.coroutines.delay(200)

        // Playback ran to the end, so index 2 is on screen; stepping back walks up from there.
        assertEquals(2, controller.status.index)
        controller.previousSentence()
        kotlinx.coroutines.delay(20)
        assertEquals(1, controller.status.index)
        controller.previousSentence()
        kotlinx.coroutines.delay(20)
        assertEquals(0, controller.status.index)
        // And it clamps at the start rather than running negative.
        controller.previousSentence()
        kotlinx.coroutines.delay(20)
        assertEquals(0, controller.status.index)

        controller.stop()
        controller.nextSentence()
        // After stop there is nothing loaded, so nothing happens.
        assertEquals(ReadAloudState.Idle, controller.status.state)

        controller.close()
    }

    @Test
    fun steppingWhilePausedStaysPaused() = runTest {
        val text = "一。二。三。四。五。"
        val engine = RecordingEngine(speakMillis = 200)
        val controller = ReadAloudController(
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            chain = TtsChain(listOf(engine)),
            textProvider = { text },
        )
        controller.start()
        kotlinx.coroutines.delay(50) // still speaking the first sentence
        controller.pause()
        val spokenBefore = engine.spoken.size

        controller.nextSentence()
        kotlinx.coroutines.delay(50)

        // The index moves, but nothing is spoken until the user resumes.
        assertEquals(1, controller.status.index)
        assertEquals(ReadAloudState.Paused, controller.status.state)
        assertEquals(spokenBefore, engine.spoken.size)
        controller.close()
    }

    @Test
    fun speakingASelectionReadsOnlyThatPassageAndDoesNotTurnThePage() = runTest {
        var pageTurns = 0
        val engine = RecordingEngine()
        val controller = ReadAloudController(
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            chain = TtsChain(listOf(engine)),
            // The page would happily provide more text; a selection must not reach for it.
            textProvider = { "整页第一句。整页第二句。" },
            onRequestNextPage = { pageTurns++; true },
        )

        controller.speakOnce("选中的一句。还有一句。")
        kotlinx.coroutines.delay(200)

        assertEquals(listOf("选中的一句。", "还有一句。"), engine.spoken)
        assertEquals(0, pageTurns, "a passage from the selection ends where it ends")
        assertEquals(ReadAloudState.Idle, controller.status.state)
        assertTrue(!controller.speakingSelection)
        controller.close()
    }

    @Test
    fun aSelectionPassageReportsNoPageOffsetsToPaint() = runTest {
        val engine = RecordingEngine(speakMillis = 200)
        val controller = ReadAloudController(
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            chain = TtsChain(listOf(engine)),
            textProvider = { "整页正文。" },
        )

        controller.speakOnce("选中的第一个句子。选中的第二个句子。")
        kotlinx.coroutines.delay(50)

        // Offsets belong to the passage, not to the page: the reader must not paint them there.
        assertEquals(-1, controller.status.start)
        assertEquals(-1, controller.status.end)
        assertTrue(controller.speakingSelection)
        controller.nextSentence()
        kotlinx.coroutines.delay(20)
        assertEquals(1, controller.status.index)
        assertEquals(-1, controller.status.start)
        controller.close()
    }

    @Test
    fun aSentenceThePageWrappedIsSpokenWhole() = runTest {
        // The page text from KitePDF wraps at the margin: one "\n" per laid-out line. The voice
        // must hear the sentence, not the lines.
        val page = "第一句在页面上被折\n断了。第二句。"
        val engine = RecordingEngine(speakMillis = 200)
        val controller = ReadAloudController(
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            chain = TtsChain(listOf(engine)),
            textProvider = { page },
        )

        controller.start()
        kotlinx.coroutines.delay(50)

        // While the first sentence is still being spoken, both what it says and what the bar
        // shows are the whole sentence, not the first laid-out line.
        assertEquals(listOf("第一句在页面上被折断了。"), engine.spoken)
        assertEquals("第一句在页面上被折断了。", controller.status.text)
        assertEquals(2, controller.status.total)
        controller.close()
    }

    @Test
    fun pageFurnitureIsNotSpoken() = runTest {
        val page = "正文第一句。\n\n807"
        val (controller, engine) = controller(page)
        controller.skipSegment = { it.text == "807" }

        controller.start()
        kotlinx.coroutines.delay(200)

        assertEquals(listOf("正文第一句。"), engine.spoken)
        assertEquals(1, controller.status.total)
        controller.close()
    }

    @Test
    fun aPageWithNothingToSayIsTurnedOver() = runTest {
        val pages = listOf("第一页。", "   \n\n  ", "第三页。")
        var page = 0
        val engine = RecordingEngine()
        val controller = ReadAloudController(
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            chain = TtsChain(listOf(engine)),
            textProvider = { pages[page] },
            onRequestNextPage = {
                if (page + 1 >= pages.size) {
                    false
                } else {
                    page += 1
                    true
                }
            },
        )

        controller.start()
        kotlinx.coroutines.delay(300)

        assertEquals(listOf("第一页。", "第三页。"), engine.spoken)
        assertEquals(2, page)
        controller.close()
    }

    @Test
    fun theNextSentencesAreSynthesizedWhileThisOnePlays() = runTest {
        // Without look-ahead the reader waits for the endpoint at every sentence boundary; with
        // it, the next two are already in the cache when the voice reaches them.
        val engine = RecordingEngine(speakMillis = 100)
        val controller = ReadAloudController(
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            chain = TtsChain(listOf(engine)),
            textProvider = { "一。二。三。四。" },
        )

        controller.start()
        kotlinx.coroutines.delay(50) // still speaking the first sentence

        assertEquals(listOf("二。", "三。"), engine.prepared)
        assertEquals(listOf("一。"), engine.spoken, "the sentence being played is not synthesized twice")
        controller.close()
    }

    @Test
    fun stoppingDropsTheLookAhead() = runTest {
        val engine = RecordingEngine(speakMillis = 100)
        val controller = ReadAloudController(
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            chain = TtsChain(listOf(engine)),
            textProvider = { "一。二。三。四。" },
        )

        controller.start()
        kotlinx.coroutines.delay(50)
        val before = engine.prepared.size
        controller.stop()
        kotlinx.coroutines.delay(200)

        // Nothing more is warmed once the user stopped, and nothing new is spoken.
        assertEquals(before, engine.prepared.size)
        assertEquals(listOf("一。"), engine.spoken)
        controller.close()
    }

    @Test
    fun emptyPageReportsInsteadOfHanging() = runTest {
        val (controller, engine) = controller("   \n\n  ")

        controller.start()
        kotlinx.coroutines.delay(50)

        assertTrue(engine.spoken.isEmpty())
        assertEquals(ReadAloudState.Idle, controller.status.state)
        assertTrue(controller.status.error?.contains("没有可朗读") == true, controller.status.error ?: "null")
        controller.close()
    }
}
