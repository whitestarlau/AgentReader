package com.agentreader.mobile.sync

import kotlinx.io.readByteArray

/** A shared remote: enough of a WebDAV backend for tests to sync against. */
internal class MemoryBackend : SyncBackend {
    val files = mutableMapOf<String, ByteArray>()
    val etags = mutableMapOf<String, String>()
    private var counter = 0

    override suspend fun list(path: String): List<RemoteEntry> {
        val prefix = if (path.isBlank()) "" else path.trim('/') + "/"
        val children = files.keys
            .filter { it.startsWith(prefix) && it != prefix }
            .map { it.removePrefix(prefix).substringBefore('/') }
            .distinct()
        return children.map { child ->
            val full = prefix + child
            RemoteEntry(
                path = full,
                isDirectory = files.keys.any { it.startsWith("$full/") },
                size = files[full]?.size?.toLong(),
                etag = etags[full],
                lastModified = null,
            )
        }
    }

    override suspend fun get(path: String): ByteArray? = files[path]

    override suspend fun getTo(path: String, sink: okio.BufferedSink): Boolean {
        val bytes = files[path] ?: return false
        sink.write(bytes)
        return true
    }

    override suspend fun putFrom(
        path: String,
        source: okio.BufferedSource,
        length: Long?,
        ifMatch: String?,
        ifNoneMatchAny: Boolean,
    ): String? = put(path, source.readByteArray(), ifMatch, ifNoneMatchAny)

    override suspend fun put(path: String, bytes: ByteArray, ifMatch: String?, ifNoneMatchAny: Boolean): String? {
        if (ifMatch != null && etags[path] != ifMatch) throw SyncFailure("conflict", "etag mismatch", 412)
        if (ifNoneMatchAny && files.containsKey(path)) throw SyncFailure("conflict", "already exists", 412)
        files[path] = bytes
        val etag = "e${++counter}"
        etags[path] = etag
        return etag
    }

    override suspend fun delete(path: String) {
        files.remove(path)
        etags.remove(path)
    }

    override suspend fun mkdir(path: String) = Unit

    override suspend fun move(from: String, to: String) {
        val body = files.remove(from) ?: return
        files[to] = body
        etags.remove(from)
        etags[to] = "e${++counter}"
    }
}
