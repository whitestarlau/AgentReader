package com.agentreader.mobile.tts

import android.media.MediaPlayer
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Plays a cached WAV through `MediaPlayer`; completion arrives on its listener thread. */
actual class AudioPlayer actual constructor() : AudioSink {

    @Volatile
    private var player: MediaPlayer? = null

    @Volatile
    private var pending: ((Boolean) -> Unit)? = null

    override suspend fun play(path: String): Boolean = suspendCancellableCoroutine { continuation ->
        stop()
        val media = MediaPlayer()
        player = media
        pending = { ok -> if (continuation.isActive) continuation.resume(ok) }
        continuation.invokeOnCancellation { stop() }
        try {
            media.setDataSource(path)
            media.setOnCompletionListener { finish(true) }
            media.setOnErrorListener { _, _, _ -> finish(false); true }
            media.prepare()
            media.start()
        } catch (t: Throwable) {
            finish(false)
        }
    }

    override fun stop() {
        pending?.let { it(false) }
        pending = null
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
    }

    private fun finish(ok: Boolean) {
        val callback = pending
        pending = null
        runCatching { player?.release() }
        player = null
        callback?.invoke(ok)
    }
}
