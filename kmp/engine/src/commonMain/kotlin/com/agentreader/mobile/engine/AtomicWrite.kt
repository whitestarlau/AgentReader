package com.agentreader.mobile.engine

import okio.BufferedSink
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

/**
 * Suffix for the working copy of an atomic write. Anything ending in this is a leftover from a
 * write that never finished (the process died between creating the file and renaming it) and is
 * safe to delete.
 */
const val ATOMIC_TEMP_SUFFIX = ".wip"

/**
 * Writes through a temporary file in the same directory and renames it over the target.
 *
 * The library is shared with the Electron app, so a half-written `doc.json` or
 * `annotations.json` is not a local inconvenience: it is a corrupt book for every device, and a
 * sync would then propagate the corruption. `rename()` on the same filesystem is atomic, so a
 * reader sees either the old file or the new one — never a prefix of the new one.
 */
fun FileSystem.writeAtomically(path: Path, block: BufferedSink.() -> Unit) {
    val dir = path.parent ?: throw IllegalArgumentException("$path has no parent directory")
    createDirectories(dir)
    val temp = dir / (path.name + ATOMIC_TEMP_SUFFIX)
    write(temp, mustCreate = false, writerAction = block)
    try {
        atomicMove(temp, path)
    } catch (t: Throwable) {
        delete(temp, mustExist = false)
        throw t
    }
}

fun FileSystem.writeAtomically(path: Path, bytes: ByteArray) {
    writeAtomically(path) { write(bytes) }
}

fun FileSystem.writeAtomicallyUtf8(path: Path, text: String) {
    writeAtomically(path) { writeUtf8(text) }
}

/** Best-effort delete of a host's temporary import copy. */
fun deleteFileIfExists(path: String) {
    val file = path.toPath()
    runCatching { systemFileSystem().delete(file, mustExist = false) }
}

/** Deletes leftover working copies under [dir] (one level deep), returning how many were removed. */
fun FileSystem.cleanStaleTempFiles(dir: Path): Int {
    if (!exists(dir)) return 0
    val directories = runCatching {
        list(dir).filter { metadataOrNull(it)?.isDirectory == true }
    }.getOrDefault(emptyList())
    var removed = 0
    for (child in directories) {
        val stale = runCatching {
            list(child).filter { it.name.endsWith(ATOMIC_TEMP_SUFFIX) }
        }.getOrDefault(emptyList())
        for (file in stale) {
            if (runCatching { delete(file, mustExist = false) }.isSuccess) removed++
        }
    }
    return removed
}
