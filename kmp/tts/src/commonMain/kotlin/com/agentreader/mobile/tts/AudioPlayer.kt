package com.agentreader.mobile.tts

/**
 * Plays one cached WAV and reports when it finished.
 *
 * WAV is deliberate: every platform can decode it without a codec library (Android `MediaPlayer`,
 * iOS `AVAudioPlayer`, JVM `javax.sound.sampled`), and the request is a single HTTP call that
 * returns the whole file anyway, so streaming formats buy nothing here.
 */
interface AudioSink {
    /** Plays [path] and suspends until it ends, fails, or [stop] is called. */
    suspend fun play(path: String): Boolean

    fun stop()
}

/** The platform decoder; the engine only needs [AudioSink], which keeps it testable. */
expect class AudioPlayer() : AudioSink
