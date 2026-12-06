package com.agentreader.mobile.tts

import com.agentreader.mobile.engine.currentTimeMillis
import okio.ByteString.Companion.encodeUtf8

/**
 * `Sec-MS-GEC` v2, the token Microsoft's Edge "read aloud" endpoint wants.
 *
 * The scheme is undocumented: it is the CS64 checksum over the Edge copyright line plus
 * `<windows-file-time>100ns<token>`, followed by the SHA-256 of the same bytes. Ported word for
 * word from the desktop build (`packages/app/src/main/tts/edge-token.ts`, itself from
 * rany2/edge-tts#492, MIT) so the two implementations can be diffed against the same vectors.
 * `EdgeTokenTest` carries vectors produced by the TypeScript version.
 *
 * Everything is quantised to five minutes, so a correct clock matters; callers retry once with a
 * server-provided offset after a 403.
 */
internal const val EDGE_TRUSTED_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"

/** Bumped with Edge releases; part of the token contract, not cosmetic. */
internal const val EDGE_SEC_MS_GEC_VERSION = "2-143.0.3650.96"

private const val EDGE_COPYRIGHT = "Copyright (C) Microsoft Corporation. All rights reserved."
private const val WINDOWS_EPOCH_SECONDS = 11_644_473_600L

private class Multipliers(val swappedWord: Int, val swappedSum: Int, val swappedProduct: Int)

private val SWAP_FIRST = Multipliers(0xef0569fb.toInt(), 0x76f50f34, 0xc3efea97.toInt())
private val SWAP_SECOND = Multipliers(0xc31713db.toInt(), 0x1881ce3c, 0x35bd1ec9)
private val MIX_FIRST = intArrayOf(0xcf98b111.toInt(), 0x87085b9f.toInt(), 0x12ceb96d, 0x257e1d83)
private val MIX_SECOND = intArrayOf(0xa27416f5.toInt(), 0xd38396ff.toInt(), 0x7c932b89, 0xbfa49f69.toInt())

private fun swapHalves(value: Int): Int = (value shl 16) or (value ushr 16)

private fun swapTerm(word: Int, key: Int, multipliers: Multipliers): Int {
    val sum = word * key + swapHalves(word) * multipliers.swappedWord
    val product = swapHalves(sum) * multipliers.swappedSum
    return swapHalves(product) * multipliers.swappedProduct + product
}

private fun swapAndMultiply(value: Int, multipliers: IntArray): Int {
    var out = value
    for (multiplier in multipliers) out = swapHalves(out) * multiplier
    return out
}

/** The CS64 checksum: eight bytes, little-endian, mixed from the digest's first two words. */
internal fun edgeCs64(message: ByteArray, digest: ByteArray): ByteArray {
    val firstKey = (readU32Le(digest, 0) or 1)
    val secondKey = (readU32Le(digest, 4) or 1)

    val padded = ByteArray((message.size + 7) / 8 * 8)
    message.copyInto(padded)

    var swapSum = 0
    var lastSwap = 0
    var mix = 0
    var mixSum = 0
    var offset = 0
    while (offset < padded.size) {
        val firstWord = readU32Le(padded, offset)
        val secondWord = readU32Le(padded, offset + 4)
        val firstSwap = swapTerm(firstWord, firstKey, SWAP_FIRST)
        lastSwap = swapTerm(secondWord, secondKey, SWAP_SECOND)
        swapSum += firstSwap + lastSwap
        // Kotlin's Int arithmetic wraps exactly like JavaScript's Math.imul + `>>> 0`.
        mix = swapAndMultiply((mix + firstWord) * firstKey, MIX_FIRST)
        mixSum += mix
        mix = swapAndMultiply((mix + secondWord) * secondKey, MIX_SECOND)
        mixSum += mix
        offset += 8
    }

    val checksum = ByteArray(8)
    writeU32Le(checksum, 0, lastSwap xor mix)
    writeU32Le(checksum, 4, swapSum xor mixSum)
    return checksum
}

/** `<checksum>-<sha256>`, both upper-case hex. */
internal fun edgeHashSecMsGecV2(input: String): String {
    val message = (EDGE_COPYRIGHT + input).encodeToByteArray()
    val digest = (EDGE_COPYRIGHT + input).encodeUtf8().sha256().toByteArray()
    return "${edgeCs64(message, digest).toUpperHex()}-${digest.toUpperHex()}"
}

/** Token for `now`: Windows file time in 100 ns units, floored to five minutes. */
internal fun edgeSecMsGec(
    trustedToken: String = EDGE_TRUSTED_TOKEN,
    clockOffsetMs: Long = 0L,
    nowMs: Long = currentTimeMillis(),
): String {
    var ticks = (nowMs + clockOffsetMs) / 1000 + WINDOWS_EPOCH_SECONDS
    ticks -= ticks % 300
    return edgeHashSecMsGecV2("${ticks * 10_000_000L}$trustedToken")
}

private fun readU32Le(bytes: ByteArray, at: Int): Int {
    val b0 = bytes[at].toInt() and 0xff
    val b1 = bytes[at + 1].toInt() and 0xff
    val b2 = bytes[at + 2].toInt() and 0xff
    val b3 = bytes[at + 3].toInt() and 0xff
    return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
}

private fun writeU32Le(bytes: ByteArray, at: Int, value: Int) {
    bytes[at] = (value and 0xff).toByte()
    bytes[at + 1] = ((value ushr 8) and 0xff).toByte()
    bytes[at + 2] = ((value ushr 16) and 0xff).toByte()
    bytes[at + 3] = ((value ushr 24) and 0xff).toByte()
}

private fun ByteArray.toUpperHex(): String {
    val out = StringBuilder(size * 2)
    for (byte in this) {
        val value = byte.toInt() and 0xff
        out.append(HEX[value ushr 4]).append(HEX[value and 0x0f])
    }
    return out.toString()
}

private const val HEX = "0123456789ABCDEF"
