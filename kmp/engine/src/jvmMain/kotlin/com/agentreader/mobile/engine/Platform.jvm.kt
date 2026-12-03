package com.agentreader.mobile.engine

import io.github.yuroyami.kitepdf.PdfPage
import io.github.yuroyami.kitepdf.nativerenderer.AwtPdfRasterizer
import java.util.UUID
import okio.FileSystem

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

actual fun newUuid(): String = UUID.randomUUID().toString()

actual fun platformName(): String = "jvm-${System.getProperty("os.name")}-${System.getProperty("os.arch")}"

actual fun systemFileSystem(): FileSystem = FileSystem.SYSTEM

actual fun renderPdfPageToPng(page: PdfPage, scale: Double): ByteArray? =
    runCatching { AwtPdfRasterizer.encodeToPng(page, scale) }.getOrNull()

actual fun maxHeapBytes(): Long = Runtime.getRuntime().maxMemory()
