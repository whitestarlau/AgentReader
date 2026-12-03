package com.agentreader.mobile.ui

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.Foundation.dataWithContentsOfURL
import platform.Foundation.writeToURL
import platform.UIKit.UIDocumentPickerViewController

/**
 * Writes bytes into the app's temp directory and offers them through the system save sheet.
 * iOS has no "save as" dialog for arbitrary paths, so the picker is the export affordance.
 */
class IosFileExporter {

    fun export(name: String, bytes: ByteArray): Boolean {
        val dir = NSTemporaryDirectory()
        val target = NSURL.fileURLWithPath(dir + name) ?: return false
        val data = bytes.toNSData() ?: return false
        if (!data.writeToURL(target, atomically = true)) return false

        val presenter = topViewController() ?: return false
        val picker = UIDocumentPickerViewController(
            forExportingURLs = listOf(target),
            asCopy = true,
        )
        presenter.presentViewController(picker, animated = true, completion = null)
        return true
    }
}

/** Reads a file handed to us by another app (AirDrop, Files, Mail…). */
fun readIncomingFile(url: NSURL): Pair<String, ByteArray>? = runCatching {
    // Files from other apps arrive security-scoped; the copy happens while the scope is open.
    val scoped = url.startAccessingSecurityScopedResource()
    try {
        val data = NSData.dataWithContentsOfURL(url) ?: return@runCatching null
        val bytes = data.toByteArray()
        val name = url.lastPathComponent ?: "document"
        name to bytes
    } finally {
        if (scoped) url.stopAccessingSecurityScopedResource()
    }
}.getOrNull()

/**
 * Entry point for `onOpenURL` in the SwiftUI host: hands the file to whatever the Compose UI
 * registered, or keeps it until the UI is ready (cold start from "open with").
 */
fun handleIncomingFile(url: NSURL) {
    val file = readIncomingFile(url) ?: return
    IosIncoming.offer(file.first, file.second)
}

/** Bridge between the Swift host (which may deliver a file before Compose exists) and the UI. */
object IosIncoming {
    private var pending: Pair<String, ByteArray>? = null
    private var listener: ((String, ByteArray) -> Unit)? = null

    fun offer(name: String, bytes: ByteArray) {
        val handler = listener
        if (handler == null) pending = name to bytes else handler(name, bytes)
    }

    fun listen(handler: (String, ByteArray) -> Unit) {
        listener = handler
        pending?.let { (name, bytes) ->
            pending = null
            handler(name, bytes)
        }
    }

    fun clear() {
        listener = null
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun ByteArray.toNSData(): NSData? = runCatching {
    if (isEmpty()) {
        NSData()
    } else {
        usePinned { pinned -> NSData.create(bytes = pinned.addressOf(0), length = size.toULong()) }
    }
}.getOrNull()
