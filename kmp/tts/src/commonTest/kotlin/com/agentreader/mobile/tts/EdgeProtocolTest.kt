package com.agentreader.mobile.tts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EdgeProtocolTest {

    @Test
    fun audioFramesAreSplitAfterTheirHeader() {
        val header = "X-RequestId:abc\r\nContent-Type:audio/mpeg\r\nPath:audio\r\n".encodeToByteArray()
        val payload = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x00, 0x11)
        val frame = header + payload
        val at = indexOfMarker(frame, EDGE_AUDIO_MARKER)
        assertEquals(header.size - EDGE_AUDIO_MARKER.size, at)
        assertEquals(payload.toList(), frame.copyOfRange(at + EDGE_AUDIO_MARKER.size, frame.size).toList())
    }

    @Test
    fun missingMarkerIsMinusOne() {
        assertEquals(-1, indexOfMarker("Path:ssml\r\n".encodeToByteArray(), EDGE_AUDIO_MARKER))
        assertEquals(-1, indexOfMarker(ByteArray(0), EDGE_AUDIO_MARKER))
    }

    @Test
    fun chunksAreConcatenatedInOrder() {
        assertEquals(0, concat(emptyList()).size)
        assertEquals(listOf<Byte>(1, 2, 3, 4), concat(listOf(byteArrayOf(1, 2), byteArrayOf(3, 4))).toList())
    }

    @Test
    fun ssmlCarriesTheVoiceAndTheSpeedAsPercent() {
        val engine = EdgeTtsEngine(
            config = { EdgeTtsConfig() },
            client = io.ktor.client.HttpClient(io.ktor.client.engine.mock.MockEngine { error("unused") }),
            cache = AudioCache("/tmp/unused-edge-cache"),
            player = object : AudioSink {
                override suspend fun play(path: String) = true
                override fun stop() = Unit
            },
        )
        val frame = engine.ssmlFrame("zh-CN-XiaoxiaoNeural", SpeakRequest("你好 <世界>", rate = 1.3f), 0L)
        assertTrue(frame.endsWith("Path:ssml\r\n\r\n<speak version='1.0' " +
            "xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='zh-CN'>" +
            "<voice name='zh-CN-XiaoxiaoNeural'><prosody rate='+30%'>你好 &lt;世界&gt;</prosody></voice></speak>"))
        assertTrue(frame.startsWith("X-RequestId:"))
        // 0.5× … 2× is what the endpoint accepts; 3× is clamped rather than rejected.
        assertTrue(engine.ssmlFrame("zh-CN-XiaoxiaoNeural", SpeakRequest("x", rate = 3f), 0L).contains("rate='+100%'"))
        assertTrue(engine.ssmlFrame("zh-CN-XiaoxiaoNeural", SpeakRequest("x", rate = 0.7f), 0L).contains("rate='-30%'"))
    }

    @Test
    fun theConfigFrameAsksForMp3() {
        val engine = EdgeTtsEngine(
            config = { EdgeTtsConfig() },
            client = io.ktor.client.HttpClient(io.ktor.client.engine.mock.MockEngine { error("unused") }),
            cache = AudioCache("/tmp/unused-edge-cache"),
            player = object : AudioSink {
                override suspend fun play(path: String) = true
                override fun stop() = Unit
            },
        )
        val frame = engine.speechConfigFrame(0L)
        assertTrue(frame.contains("Path:speech.config"))
        assertTrue(frame.contains("\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\""))
    }

    @Test
    fun httpDatesRoundTrip() {
        val sample = 1_700_000_000_000L
        assertEquals("Tue, 14 Nov 2023 22:13:20 GMT", httpDate(sample))
        assertEquals(sample, parseHttpDate(httpDate(sample)))
        assertEquals(sample, parseHttpDate("Tue, 14 Nov 2023 22:13:20 GMT"))
        assertEquals(null, parseHttpDate("not a date"))
    }

    @Test
    fun voicesCoverTheEightMandarinOnesTheEndpointShips() {
        assertEquals(DEFAULT_EDGE_VOICE, EdgeVoices.mandarin.first().id)
        assertTrue(EdgeVoices.mandarin.all { it.id.startsWith("zh-CN-") })
        assertEquals("晓晓 · 女声（默认）", EdgeVoices.labelOf(DEFAULT_EDGE_VOICE))
    }
}
