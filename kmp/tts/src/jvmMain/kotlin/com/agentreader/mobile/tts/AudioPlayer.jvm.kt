package com.agentreader.mobile.tts

import java.io.File
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Plays a cached WAV with `javax.sound.sampled`.
 *
 * No MP3: a decoder would mean shipping an mp3spi/LGPL dependency for no benefit, since the engine
 * asks the server for WAV in the first place.
 */
actual class AudioPlayer actual constructor() : AudioSink {

    @Volatile
    private var clip: Clip? = null

    @Volatile
    private var stopped = false

    override suspend fun play(path: String): Boolean = withContext(Dispatchers.IO) {
        stop()
        stopped = false
        val file = File(path)
        if (!file.isFile) return@withContext false
        val line = runCatching {
            AudioSystem.getClip().apply {
                open(AudioSystem.getAudioInputStream(file))
                start()
            }
        }.getOrNull() ?: return@withContext false
        clip = line
        try {
            // `drain()` blocks until the clip ends, but ignores `stop()`; poll so cancelling works.
            while (!stopped && line.isRunning) delay(50)
            true
        } finally {
            runCatching { line.close() }
            clip = null
        }
    }

    override fun stop() {
        stopped = true
        val current = clip ?: return
        runCatching { current.stop() }
        runCatching { current.close() }
        clip = null
    }
}
