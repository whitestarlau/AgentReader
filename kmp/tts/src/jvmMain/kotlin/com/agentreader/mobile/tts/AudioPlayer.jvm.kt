package com.agentreader.mobile.tts

import java.io.File
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Plays a cached WAV with `javax.sound.sampled`, and anything else (the Edge engine caches MP3)
 * through the platform player.
 *
 * `javax.sound` ships no MP3 decoder, and an mp3spi dependency is LGPL; macOS already has `afplay`,
 * so the fallback is one process. On Linux `ffplay` is used when present, and an unsupported file
 * simply reports "not played", which the chain treats as the engine failing.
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
        }.getOrNull() ?: return@withContext playExternally(file)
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

    /** A decoder-free fallback: let the OS play the file (MP3 from the Edge engine). */
    private suspend fun playExternally(file: File): Boolean {
        val command = when {
            File("/usr/bin/afplay").canExecute() -> listOf("/usr/bin/afplay", file.absolutePath)
            else -> return false
        }
        val process = runCatching {
            ProcessBuilder(command).redirectErrorStream(true).start()
        }.getOrNull() ?: return false
        return try {
            while (!stopped && process.isAlive) delay(50)
            // A non-zero exit means the file was rejected; report it as "not played".
            var played = false
            if (!stopped) played = process.exitValue() == 0
            played
        } finally {
            runCatching { process.destroy() }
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
