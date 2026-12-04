package com.agentreader.mobile.tts

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The online voice must request the right thing, cache it, and report failures in words a reader
 * can act on. Playback is stubbed: this test is about the request/cache protocol.
 */
class OpenAiTtsEngineTest {

    private val root = Files.createTempDirectory("ar-openai-tts").toFile()

    @AfterTest
    fun cleanup() {
        root.deleteRecursively()
    }

    private class StubPlayer : AudioSink {
        var plays = 0
            private set
        var lastPath: String? = null
            private set

        override suspend fun play(path: String): Boolean {
            plays++
            lastPath = path
            return true
        }

        override fun stop() = Unit
    }

    private class Captured(val url: String, val authorization: String?, val body: String)

    private fun engine(
        config: OpenAiTtsConfig,
        player: StubPlayer,
        captured: MutableList<Captured> = mutableListOf(),
        respondWith: () -> Pair<ByteArray, HttpStatusCode> = { WAV to HttpStatusCode.OK },
    ): OpenAiTtsEngine {
        val client = HttpClient(
            MockEngine { request ->
                captured += Captured(
                    url = request.url.toString(),
                    authorization = request.headers[HttpHeaders.Authorization],
                    body = request.body.toByteArray().decodeToString(),
                )
                val (bytes, status) = respondWith()
                respond(bytes, status, headersOf(HttpHeaders.ContentType, "audio/wav"))
            },
        )
        return OpenAiTtsEngine(
            config = { config },
            client = client,
            cache = AudioCache(root.absolutePath),
            player = player,
        )
    }

    @Test
    fun asksForWavAtTheConfiguredVoiceAndPlaysTheResult() = runTest {
        val player = StubPlayer()
        val captured = mutableListOf<Captured>()
        val engine = engine(
            OpenAiTtsConfig("https://tts.example.com/v1", "sk-test", model = "tts-1-hd", voice = "nova"),
            player,
            captured,
        )

        val outcome = engine.speak(SpeakRequest("第一句。", rate = 1.2f))

        assertTrue(outcome is SpeakOutcome.Spoken, outcome.toString())
        assertEquals(1, player.plays)
        val request = captured.single()
        assertEquals("https://tts.example.com/v1/audio/speech", request.url)
        assertEquals("Bearer sk-test", request.authorization)
        val body = request.body
        assertTrue(body.contains("nova"), body)
        assertTrue(body.contains("tts-1-hd"), body)
        assertTrue(body.contains("wav"), body)
        assertTrue(body.contains("1.2"), body)
    }

    @Test
    fun aSecondSentenceWithTheSameTextComesFromTheCache() = runTest {
        val player = StubPlayer()
        val captured = mutableListOf<Captured>()
        val engine = engine(OpenAiTtsConfig("https://tts.example.com/v1", "sk-test"), player, captured)

        engine.speak(SpeakRequest("同一句。"))
        engine.speak(SpeakRequest("同一句。"))

        assertEquals(1, captured.size, "the second request must hit the cache")
        assertEquals(2, player.plays, "but it still speaks twice")
    }

    @Test
    fun anUnconfiguredEngineSaysSo() = runTest {
        val outcome = engine(OpenAiTtsConfig("", ""), StubPlayer()).speak(SpeakRequest("x"))

        assertTrue(outcome is SpeakOutcome.Failed)
        assertEquals(TtsErrorCode.Unavailable, (outcome as SpeakOutcome.Failed).error.code)
        assertTrue(outcome.error.message.contains("还没有配置"), outcome.error.message)
    }

    @Test
    fun aRejectedKeyIsReportedAsUnavailableNotAsANetworkError() = runTest {
        val engine = engine(
            OpenAiTtsConfig("https://tts.example.com/v1", "bad"),
            StubPlayer(),
        ) { WAV to HttpStatusCode.Unauthorized }

        val outcome = engine.speak(SpeakRequest("第一句。"))

        assertTrue(outcome is SpeakOutcome.Failed)
        assertEquals(TtsErrorCode.Unavailable, (outcome as SpeakOutcome.Failed).error.code)
    }

    @Test
    fun anEmptyBodyIsAFailureRatherThanSilence() = runTest {
        val engine = engine(OpenAiTtsConfig("https://tts.example.com/v1", "sk"), StubPlayer()) {
            ByteArray(0) to HttpStatusCode.OK
        }

        val outcome = engine.speak(SpeakRequest("第一句。"))

        assertTrue(outcome is SpeakOutcome.Failed)
        assertTrue((outcome as SpeakOutcome.Failed).error.message.contains("空音频"), outcome.error.message)
    }

    private companion object {
        /** A 44-byte RIFF header is enough for the cache; playback is stubbed. */
        val WAV = ByteArray(44) { index -> if (index < 4) "RIFF".toByteArray()[index] else 0 }
    }
}
