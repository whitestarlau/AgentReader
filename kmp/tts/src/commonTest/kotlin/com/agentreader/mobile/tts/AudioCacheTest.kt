package com.agentreader.mobile.tts

import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The cache decides whether a page costs a request or a disk read; the key must be exact. */
class AudioCacheTest {

    private val root = Files.createTempDirectory("ar-tts-cache").toFile()

    @AfterTest
    fun cleanup() {
        root.deleteRecursively()
    }

    private fun key(text: String = "第一句。", voice: String = "alloy", rate: Float = 1f) =
        AudioCache.key("openai-tts", "https://api.example.com/v1|tts-1", voice, rate, 1f, "wav", text)

    @Test
    fun sameInputSameKeyDifferentInputDifferentKey() {
        assertEquals(key(), key())
        assertNotEquals(key(), key(text = "第二句。"))
        assertNotEquals(key(), key(voice = "nova"))
        assertNotEquals(key(), key(rate = 1.2f))

        // Rate is compared at two decimals, so 1.0 and 1.001 are the same request.
        assertEquals(key(rate = 1.0f), key(rate = 1.001f))
    }

    @Test
    fun aStoredFileComesBackByteForByte() {
        val cache = AudioCache(root.absolutePath)
        val payload = ByteArray(4096) { (it % 251).toByte() }

        assertTrue(cache.put(key(), payload))
        assertEquals(payload.toList(), cache.get(key())?.toList())
        assertTrue(cache.sizeOnDisk() >= payload.size)
    }

    @Test
    fun aMissIsNullNotAnException() {
        val cache = AudioCache(root.absolutePath)
        assertNull(cache.get(key(text = "从没读过。")))
    }

    @Test
    fun trimEvictsTheOldestFilesFirst() {
        val cache = AudioCache(root.absolutePath, maxBytes = 4096)
        val oldest = key(text = "旧句子。")
        val newest = key(text = "新句子。")

        cache.put(oldest, ByteArray(2048) { 1 })
        // Mark the first file as older than the one written later.
        val olderFile = java.io.File(cache.pathFor(oldest).toString())
        olderFile.setLastModified(System.currentTimeMillis() - 60_000)
        cache.put(newest, ByteArray(2048) { 2 })

        // Writing a third file pushes the total past the cap; the oldest must go first.
        cache.put(key(text = "第三句。"), ByteArray(2048) { 3 })

        assertNull(cache.get(oldest), "the least recently used file is evicted")
        assertTrue(cache.sizeOnDisk() <= 4096, cache.sizeOnDisk().toString())
    }

    @Test
    fun clearEmptiesTheDirectory() {
        val cache = AudioCache(root.absolutePath)
        cache.put(key(text = "a"), ByteArray(16))
        cache.put(key(text = "b"), ByteArray(16))

        cache.clear()

        assertEquals(0, cache.sizeOnDisk())
    }
}
