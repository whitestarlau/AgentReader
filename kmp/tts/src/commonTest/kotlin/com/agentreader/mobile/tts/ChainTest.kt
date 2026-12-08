package com.agentreader.mobile.tts

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The chain decides which voice speaks a book. Two rules must hold or the feature lies to the
 * user: `*-only` never crosses to the other class, and `auto` keeps using what just worked.
 */
class ChainTest {

    private val available = listOf("edge", "azure", "system", "sherpa")
    private val local = setOf("system", "sherpa")

    private fun chain(mode: TtsEngineMode, pinned: String? = null, lastGood: String? = null) =
        buildChain(available, { it in local }, mode, pinned, lastGood)

    @Test
    fun autoStartsWithOnlineThenLocal() {
        assertEquals(listOf("edge", "azure", "system", "sherpa"), chain(TtsEngineMode.Auto))
    }

    @Test
    fun autoIsStickyToTheLastGoodEngine() {
        assertEquals("system", chain(TtsEngineMode.Auto, lastGood = "system").first())
        assertEquals("sherpa", chain(TtsEngineMode.Auto, lastGood = "sherpa").first())
    }

    @Test
    fun pinWinsInsideItsClass() {
        assertEquals(listOf("azure", "edge", "system", "sherpa"), chain(TtsEngineMode.OnlineFirst, pinned = "azure"))
        assertEquals(listOf("sherpa", "system", "edge", "azure"), chain(TtsEngineMode.LocalFirst, pinned = "sherpa"))
    }

    @Test
    fun onlyModesNeverCrossClasses() {
        assertEquals(listOf("system", "sherpa"), chain(TtsEngineMode.LocalOnly))
        assertEquals(listOf("edge", "azure"), chain(TtsEngineMode.OnlineOnly))
        // Even a pin from the other class cannot defeat the promise.
        assertEquals(listOf("system", "sherpa"), chain(TtsEngineMode.LocalOnly, pinned = "edge"))
        assertEquals(listOf("edge", "azure"), chain(TtsEngineMode.OnlineOnly, pinned = "system"))
    }

    @Test
    fun firstAndLastModesOrderTheClasses() {
        assertEquals(listOf("edge", "azure", "system", "sherpa"), chain(TtsEngineMode.OnlineFirst))
        assertEquals(listOf("system", "sherpa", "edge", "azure"), chain(TtsEngineMode.LocalFirst))
    }

    @Test
    fun emptyChainExplainsWhatToDo() {
        assertEquals(emptyList<String>(), buildChain(emptyList(), { false }, TtsEngineMode.Auto))
        assertTrue(emptyChainMessage(TtsEngineMode.LocalOnly).contains("本机语音"))
        assertTrue(emptyChainMessage(TtsEngineMode.OnlineOnly).contains("在线"))
        assertTrue(emptyChainMessage(TtsEngineMode.Auto).contains("朗读引擎"))
    }

    // --- the runner -------------------------------------------------------------

    private class FakeEngine(
        override val id: String,
        override val offline: Boolean,
        private val outcome: SpeakOutcome = SpeakOutcome.Spoken,
        private val availableNow: Boolean = true,
    ) : TtsEngine {
        var speaks = 0
            private set
        var stops = 0
            private set
        var prepared = 0
            private set

        /** A prefetch that blows up must not take the chain down with it. */
        var prepareFails = false

        override val label: String get() = id

        override suspend fun isAvailable(): Boolean = availableNow

        override suspend fun speak(request: SpeakRequest): SpeakOutcome {
            speaks++
            return outcome
        }

        override suspend fun prepare(request: SpeakRequest) {
            prepared++
            if (prepareFails) error("prefetch failed")
        }

        override fun stop() {
            stops++
        }

        override fun close() = Unit
    }

    @Test
    fun aFailingEngineFallsBackToTheNext() = runTest {
        val failing = FakeEngine("edge", offline = false, outcome = SpeakOutcome.Failed(TtsError(TtsErrorCode.Network, "超时")))
        val working = FakeEngine("system", offline = true)
        val chain = TtsChain(listOf(failing, working), TtsEngineMode.OnlineFirst)

        val outcome = chain.speak(SpeakRequest("第一句。"))

        assertTrue(outcome is SpeakOutcome.Spoken)
        assertEquals(1, failing.speaks)
        assertEquals(1, working.speaks)
        assertEquals("system", chain.lastGood)
    }

    @Test
    fun aFailedEngineIsDemotedNextTime() = runTest {
        val flaky = FakeEngine("edge", offline = false, outcome = SpeakOutcome.Failed(TtsError(TtsErrorCode.Network, "超时")))
        val working = FakeEngine("system", offline = true)
        val chain = TtsChain(listOf(flaky, working), TtsEngineMode.Auto)

        chain.speak(SpeakRequest("第一句。"))
        chain.speak(SpeakRequest("第二句。"))

        // After the first failure the device voice is remembered, so 'edge' is not retried first.
        assertEquals(listOf("system", "edge"), chain.chain())
    }

    @Test
    fun stoppingIsNotAFailureSoTheChainDoesNotFallBack() = runTest {
        val first = FakeEngine("edge", offline = false, outcome = SpeakOutcome.Stopped)
        val second = FakeEngine("system", offline = true)
        val chain = TtsChain(listOf(first, second), TtsEngineMode.OnlineFirst)

        val outcome = chain.speak(SpeakRequest("第一句。"))

        assertTrue(outcome is SpeakOutcome.Stopped)
        assertEquals(1, first.speaks)
        assertEquals(0, second.speaks, "a user stop must not start another engine")
    }

    @Test
    fun unavailableEnginesAreSkipped() = runTest {
        val missing = FakeEngine("sherpa", offline = true, availableNow = false)
        val working = FakeEngine("system", offline = true)
        val chain = TtsChain(listOf(missing, working), TtsEngineMode.LocalOnly)

        val outcome = chain.speak(SpeakRequest("第一句。"))

        assertTrue(outcome is SpeakOutcome.Spoken)
        assertEquals(0, missing.speaks)
        assertEquals(1, working.speaks)
    }

    @Test
    fun prepareWarmsOnlyTheEngineThatWouldSpeak() = runTest {
        val edge = FakeEngine("edge", offline = false)
        val system = FakeEngine("system", offline = true)
        val chain = TtsChain(listOf(edge, system), TtsEngineMode.OnlineFirst)

        chain.prepare(SpeakRequest("下一句。"))

        assertEquals(1, edge.prepared)
        assertEquals(0, system.prepared, "the fallback is not warmed while the first engine is fine")
    }

    @Test
    fun aFailedPrefetchIsSilentAndDoesNotDemoteTheEngine() = runTest {
        val edge = FakeEngine("edge", offline = false).apply { prepareFails = true }
        val system = FakeEngine("system", offline = true)
        val chain = TtsChain(listOf(edge, system), TtsEngineMode.OnlineFirst)

        chain.prepare(SpeakRequest("下一句。")) // must not throw

        assertEquals(1, edge.prepared)
        assertEquals(listOf("edge", "system"), chain.chain(), "a prefetch failure is not a speak failure")
        assertEquals(null, chain.lastGood)
    }

    @Test
    fun anEmptyChainReportsAnActionableError() = runTest {
        val chain = TtsChain(emptyList(), TtsEngineMode.LocalOnly)

        val outcome = chain.speak(SpeakRequest("第一句。"))

        assertTrue(outcome is SpeakOutcome.Failed)
        assertEquals(TtsErrorCode.Unavailable, (outcome as SpeakOutcome.Failed).error.code)
        assertTrue(outcome.error.message.contains("本机语音"), outcome.error.message)
    }

    @Test
    fun modeCanChangeWhileThePageIsBeingRead() = runTest {
        val local = FakeEngine("system", offline = true)
        val chain = TtsChain(listOf(local), TtsEngineMode.OnlineOnly)

        // Online-only with no online engine: the promise holds, nothing speaks.
        val blocked = chain.speak(SpeakRequest("第一句。"))
        assertTrue(blocked is SpeakOutcome.Failed, blocked.toString())
        assertEquals(0, local.speaks)

        // The user switches to 仅本地 mid-page; the next sentence must use the device voice.
        chain.mode = TtsEngineMode.LocalOnly
        val spoken = chain.speak(SpeakRequest("第二句。"))
        assertTrue(spoken is SpeakOutcome.Spoken, spoken.toString())
        assertEquals(1, local.speaks)
    }
}
