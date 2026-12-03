package com.agentreader.mobile.engine

import io.github.yuroyami.kitepdf.PdfPage
import io.github.yuroyami.kitepdf.nativerenderer.ApplePdfRasterizer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSUUID
import platform.Foundation.timeIntervalSince1970
import platform.posix.memcpy
import okio.FileSystem

actual fun currentTimeMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

actual fun newUuid(): String = NSUUID().UUIDString

actual fun platformName(): String = "ios"

actual fun systemFileSystem(): FileSystem = FileSystem.SYSTEM

@OptIn(ExperimentalForeignApi::class)
actual fun renderPdfPageToPng(page: PdfPage, scale: Double): ByteArray? {
    val data = ApplePdfRasterizer.renderToPngData(page, scale) ?: return null
    return data.toByteArray()
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    if (size == 0) return ByteArray(0)
    val bytesCopy = ByteArray(size)
    bytesCopy.usePinned { pinned -> memcpy(pinned.addressOf(0), bytes, length) }
    return bytesCopy
}

actual fun maxHeapBytes(): Long = 0L
