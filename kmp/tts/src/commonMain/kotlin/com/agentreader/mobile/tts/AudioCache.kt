package com.agentreader.mobile.tts

import com.agentreader.mobile.engine.systemFileSystem
import okio.ByteString.Companion.toByteString
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

/**
 * Content-addressed cache for synthesized audio.
 *
 * Everything that shapes the sound is part of the key — engine, endpoint, voice, rate, pitch,
 * format and the text — so a cached file can be replayed without knowing who produced it, and two
 * engines reading the same sentence never share a file.
 *
 * The directory is capped by total size and trimmed least-recently-used first: a book is thousands
 * of short files, and a cache without a ceiling is a disk leak.
 */
class AudioCache(
    private val directory: String,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val fs: FileSystem = systemFileSystem(),
) {
    private val root: Path = directory.toPath()

    /**
     * Where the file for this key lives; the caller writes to it.
     *
     * The extension follows the audio format because players sniff by it: an MP3 saved as `.wav`
     * is exactly the kind of file that plays on one platform and is silent on the next.
     */
    fun pathFor(key: String, extension: String = "wav"): Path =
        root / key.take(2) / "$key.$extension"

    fun get(key: String, extension: String = "wav"): ByteArray? = runCatching {
        val path = pathFor(key, extension)
        if (!fs.exists(path)) null else fs.read(path) { readByteArray() }
    }.getOrNull()

    fun put(key: String, bytes: ByteArray, extension: String = "wav"): Boolean {
        val path = pathFor(key, extension)
        val written = runCatching {
            fs.createDirectories(path.parent!!)
            fs.write(path) { write(bytes) }
            true
        }.getOrDefault(false)
        if (written) trim()
        return written
    }

    /** Deletes the least recently used files until the directory fits the budget. */
    fun trim() {
        if (maxBytes <= 0) return
        val entries = entries()
        var total = entries.sumOf { it.size }
        if (total <= maxBytes) return
        for (entry in entries.sortedBy { it.lastModified }) {
            if (total <= maxBytes) break
            if (runCatching { fs.delete(entry.path, mustExist = false) }.isSuccess) total -= entry.size
        }
    }

    fun sizeOnDisk(): Long = entries().sumOf { it.size }

    fun clear() {
        entries().forEach { runCatching { fs.delete(it.path, mustExist = false) } }
    }

    private fun entries(): List<Entry> {
        if (!fs.exists(root)) return emptyList()
        val files = runCatching { fs.listRecursively(root).filter { it.name.endsWith(".wav") }.toList() }
            .getOrDefault(emptyList())
        val out = ArrayList<Entry>(files.size)
        for (path in files) {
            val metadata = fs.metadataOrNull(path) ?: continue
            out += Entry(path, metadata.size ?: 0L, metadata.lastModifiedAtMillis ?: 0L)
        }
        return out
    }

    private data class Entry(val path: Path, val size: Long, val lastModified: Long)

    companion object {
        /** 256 MB: roughly 40 hours of 16-bit 22 kHz mono speech. */
        const val DEFAULT_MAX_BYTES: Long = 256L * 1024 * 1024

        /**
         * sha256 over everything that shapes the audio, `\u0000`-separated — the same shape as the
         * desktop app's `cacheKey`, so a cache written by one could be read by the other.
         */
        fun key(
            engineId: String,
            tag: String?,
            voiceId: String,
            rate: Float,
            pitch: Float,
            format: String,
            text: String,
        ): String {
            val material = listOf(
                engineId,
                tag.orEmpty(),
                voiceId,
                formatTwo(rate),
                formatTwo(pitch),
                format,
                text,
            ).joinToString("\u0000")
            return material.encodeToByteArray().toByteString().sha256().hex()
        }

        private fun formatTwo(value: Float): String {
            val rounded = kotlin.math.round(value * 100.0) / 100.0
            return rounded.toString()
        }
    }
}
