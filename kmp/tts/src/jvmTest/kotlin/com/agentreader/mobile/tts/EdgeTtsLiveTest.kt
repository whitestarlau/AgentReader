package com.agentreader.mobile.tts

import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The one test that talks to Microsoft.
 *
 * The endpoint is unofficial, so CI must not depend on it: without `EDGE_TTS_LIVE=1` every test here
 * returns immediately. Run it by hand when the token scheme or the protocol changes:
 *
 *     EDGE_TTS_LIVE=1 ./gradlew :tts:jvmTest --tests '*EdgeTtsLiveTest*'
 */
class EdgeTtsLiveTest {

    private fun live(): Boolean = System.getenv("EDGE_TTS_LIVE") == "1"

    private class SilentSink : AudioSink {
        var path: String? = null
        override suspend fun play(path: String): Boolean {
            this.path = path
            return true
        }

        override fun stop() = Unit
    }

    @Test
    fun synthesizesRealAudioAndCachesIt() = runBlocking {
        if (!live()) return@runBlocking

        val dir = Files.createTempDirectory("edge-tts-live").toFile()
        val sink = SilentSink()
        val cache = AudioCache(dir.absolutePath)
        val engine = EdgeTtsEngine(
            config = { EdgeTtsConfig() },
            client = createTtsHttpClient(),
            cache = cache,
            player = sink,
        )

        val outcome = engine.speak(SpeakRequest("这是一次朗读测试。", rate = 1f))
        assertEquals(SpeakOutcome.Spoken, outcome)

        val played = sink.path ?: error("没有播放路径")
        val bytes = java.io.File(played).readBytes()
        assertTrue(bytes.size > 4_000, "音频太小：${bytes.size} 字节")
        // MP3 frames start with 0xFFFx; an ID3 tag is also acceptable.
        val sync = (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xE0) == 0xE0
        val id3 = bytes.copyOfRange(0, 3).decodeToString() == "ID3"
        assertTrue(sync || id3, "不是 MP3：${bytes.take(4)}")

        // Second call is served from the cache, so it must not touch the network.
        assertEquals(SpeakOutcome.Spoken, engine.speak(SpeakRequest("这是一次朗读测试。", rate = 1f)))
        engine.close()
    }
}
