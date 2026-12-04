package com.agentreader.mobile.tts

import kotlin.concurrent.Volatile
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.delay
import platform.AVFAudio.AVAudioPlayer
import platform.Foundation.NSURL

/** Plays a cached WAV with `AVAudioPlayer`. */
@OptIn(ExperimentalForeignApi::class)
actual class AudioPlayer actual constructor() : AudioSink {

    @Volatile
    private var player: AVAudioPlayer? = null

    @Volatile
    private var stopped = false

    override suspend fun play(path: String): Boolean {
        stop()
        stopped = false
        val url = NSURL.fileURLWithPath(path)
        val audio = runCatching {
            AVAudioPlayer(contentsOfURL = url, error = null).also { it.prepareToPlay() }
        }.getOrNull() ?: return false
        player = audio
        if (!audio.play()) return false
        return try {
            // AVAudioPlayer reports completion through a delegate; polling keeps this small and
            // keeps cancellation working without holding a delegate object alive.
            while (!stopped && audio.playing) delay(50)
            true
        } finally {
            runCatching { audio.stop() }
            player = null
        }
    }

    override fun stop() {
        stopped = true
        player?.let { runCatching { it.stop() } }
        player = null
    }
}
