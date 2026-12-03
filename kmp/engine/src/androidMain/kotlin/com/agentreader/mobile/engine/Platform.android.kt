package com.agentreader.mobile.engine

import android.graphics.Bitmap
import io.github.yuroyami.kitepdf.PdfPage
import io.github.yuroyami.kitepdf.nativerenderer.AndroidPdfBitmapRenderer
import java.io.ByteArrayOutputStream
import java.util.UUID
import okio.FileSystem

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

actual fun newUuid(): String = UUID.randomUUID().toString()

actual fun platformName(): String = "android-${android.os.Build.VERSION.SDK_INT}"

actual fun systemFileSystem(): FileSystem = FileSystem.SYSTEM

actual fun renderPdfPageToPng(page: PdfPage, scale: Double): ByteArray? = runCatching {
    val bitmap = AndroidPdfBitmapRenderer.renderToBitmap(page, scale)
    try {
        ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
    } finally {
        bitmap.recycle()
    }
}.getOrNull()

actual fun maxHeapBytes(): Long = Runtime.getRuntime().maxMemory()
