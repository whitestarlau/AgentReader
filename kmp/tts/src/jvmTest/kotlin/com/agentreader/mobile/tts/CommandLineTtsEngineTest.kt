package com.agentreader.mobile.tts

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The desktop engine shells out to the OS voice, so this is an integration test: it only runs
 * where such a voice exists, and it fails loudly if the child process hangs.
 */
class CommandLineTtsEngineTest {

    private fun hasMacVoice(): Boolean =
        System.getProperty("os.name").orEmpty().lowercase().contains("mac")

    @Test
    fun speaksAShortSentenceThroughTheSystemVoice() {
        if (!hasMacVoice()) return
        val engine = CommandLineTtsEngine()
        try {
            assertTrue(runBlocking { engine.isAvailable() }, "macOS always has `say`")

            val outcome = runBlocking {
                withTimeout(30_000) { engine.speak(SpeakRequest("测试一下。", rate = 1.6f)) }
            }

            assertTrue(
                outcome is SpeakOutcome.Spoken || outcome is SpeakOutcome.Stopped,
                "expected speech or a stop, got $outcome",
            )
        } finally {
            engine.close()
        }
    }

    @Test
    fun stoppingEndsTheUtterance() {
        if (!hasMacVoice()) return
        val engine = CommandLineTtsEngine()
        try {
            runBlocking {
                withTimeout(30_000) {
                    val job = CoroutineScope(Dispatchers.Default).launch {
                        engine.speak(SpeakRequest("这是一句很长的话，".repeat(20)))
                    }
                    delay(500)
                    engine.stop()
                    job.join()
                }
            }
        } finally {
            engine.close()
        }
    }

    @Test
    fun emptyTextIsRejectedWithoutSpawningAProcess() = runBlocking {
        val engine = CommandLineTtsEngine()
        try {
            val outcome = engine.speak(SpeakRequest("   "))
            assertTrue(outcome is SpeakOutcome.Failed, outcome.toString())
            assertEquals(TtsErrorCode.BadInput, (outcome as SpeakOutcome.Failed).error.code)
        } finally {
            engine.close()
        }
    }
}
