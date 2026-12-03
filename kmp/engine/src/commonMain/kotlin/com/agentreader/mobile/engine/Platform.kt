package com.agentreader.mobile.engine

import io.github.yuroyami.kitepdf.PdfPage
import okio.FileSystem

/** Milliseconds since the Unix epoch. */
expect fun currentTimeMillis(): Long

/** A random UUID string, used for annotation ids. */
expect fun newUuid(): String

/** The platform's name, for diagnostics and the bridge's health endpoint. */
expect fun platformName(): String

/**
 * Heap ceiling in bytes, or 0 when the platform cannot tell.
 *
 * Opening a document is the one place that still needs the whole file in memory (KitePDF's API is
 * `open(bytes)`), so the engine refuses a book that cannot possibly fit instead of dying with an
 * `OutOfMemoryError` that the UI cannot explain.
 */
expect fun maxHeapBytes(): Long

/** The platform's default filesystem; `FileSystem.SYSTEM` is not part of okio's common metadata. */
expect fun systemFileSystem(): FileSystem

/**
 * Rasterizes one PDF page to PNG bytes at [scale] (1.0 = 72 dpi).
 *
 * Each target uses the canvas its platform already ships — AWT/ImageIO, Android's `Bitmap`,
 * or Core Graphics — through `kitepdf-native-renderer`, so this one call has no Skia runtime
 * or Compose dependency. Null when the page cannot be drawn.
 */
expect fun renderPdfPageToPng(page: PdfPage, scale: Double): ByteArray?
