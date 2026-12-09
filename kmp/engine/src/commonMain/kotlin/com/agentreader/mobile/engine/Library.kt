package com.agentreader.mobile.engine

import io.github.yuroyami.kitepdf.document.KiteDoc
import io.github.yuroyami.kitepdf.document.KiteDocFormat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okio.Buffer
import okio.BufferedSink
import okio.buffer
import okio.BufferedSource
import okio.ByteString.Companion.toByteString
import okio.HashingSource
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

/**
 * The on-disk library, byte-for-byte the layout the desktop app writes
 * (`library/{docId}/original.{ext}`, `doc.json`, `annotations.json`):
 *
 * ```
 * <root>/
 *   <docId>/
 *     original.pdf|epub|...   the imported file, untouched
 *     doc.json                metadata + last reading position
 *     annotations.json        highlights, desktop-compatible rows
 *     reading.json            the engine's own exact reading position
 *     reader-chapter.json     EPUB chapter, the desktop app's progress source
 *     cover.png               shelf thumbnail, generated on demand
 * ```
 *
 * A library synced from the desktop app therefore opens as-is, and progress saved on a phone
 * shows up in the desktop bookshelf. Writes are not synchronized: drive a [Library] from one
 * coroutine at a time (the app's single UI scope, or the bridge's request lock).
 */
class Library(
    val root: Path,
    private val fs: FileSystem = systemFileSystem(),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = false
        prettyPrint = true
    }

    init {
        // Best effort: an unwritable location should surface when something is written, not as a
        // crash on startup (the desktop app opens a book before it ever saves anything).
        runCatching { fs.createDirectories(root) }
        // A crash between "write the working copy" and "rename it over the target" leaves a
        // *.wip behind; the real files are intact, so sweeping them up is safe and cheap.
        runCatching { fs.cleanStaleTempFiles(root) }
    }

    fun docDir(id: String): Path = root / id

    fun list(): List<DocMeta> {
        if (!fs.exists(root)) return emptyList()
        return fs.list(root)
            .filter { fs.metadataOrNull(it)?.isDirectory == true }
            .mapNotNull { readMeta(it.name) }
            .sortedWith(
                compareByDescending<DocMeta> { it.positionUpdatedAt ?: it.importedAt ?: 0L }
                    .thenByDescending { it.importedAt ?: 0L },
            )
    }

    fun exists(id: String): Boolean = fs.exists(docDir(id) / DOC_JSON)

    fun meta(id: String): DocMeta? = readMeta(id)

    fun readBytes(id: String): ByteArray? {
        val original = originalFile(id) ?: return null
        return runCatching { fs.read(original) { readByteArray() } }.getOrNull()
    }

    /** Whether the original file is on this device (a cloud-only book has notes but no bytes). */
    fun hasOriginal(id: String): Boolean = originalFile(id) != null

    /** Size of the original file, or null when it is not on this device. */
    fun sizeOf(id: String): Long? = originalFile(id)?.let { fs.metadataOrNull(it)?.size }

    /** Writes the original file back, replacing any previous extension (book download). */
    fun writeOriginal(id: String, bytes: ByteArray, ext: String) {
        val dir = docDir(id)
        if (!fs.exists(dir)) return
        fs.list(dir)
            .filter { it.name.startsWith("original.") }
            .forEach { fs.delete(it, mustExist = false) }
        fs.writeAtomically(dir / "original.$ext", bytes)
    }

    /** Opens the original for streaming (uploads); null when it is not on this device. */
    fun openOriginalSource(id: String): BufferedSource? {
        val file = originalFile(id) ?: return null
        return runCatching { fs.source(file).buffer() }.getOrNull()
    }

    /**
     * Starts writing a new original into a working copy, so a failed or corrupt download never
     * replaces a good local file. Finish with [commitOriginalWrite]; [abortOriginalWrite] cleans up.
     */
    fun beginOriginalWrite(id: String, ext: String): BufferedSink? {
        val dir = docDir(id)
        if (!fs.exists(dir)) return null
        val working = originalWorkingPath(id, ext)
        return runCatching { fs.sink(working).buffer() }.getOrNull()
    }

    /** Renames the working copy into place and drops any previous extension. */
    fun commitOriginalWrite(id: String, ext: String) {
        val dir = docDir(id)
        fs.list(dir)
            .filter { it.name.startsWith("original.") && !it.name.endsWith(ATOMIC_TEMP_SUFFIX) }
            .forEach { fs.delete(it, mustExist = false) }
        fs.atomicMove(originalWorkingPath(id, ext), dir / "original.$ext")
    }

    fun abortOriginalWrite(id: String, ext: String) {
        runCatching { fs.delete(originalWorkingPath(id, ext), mustExist = false) }
    }

    private fun originalWorkingPath(id: String, ext: String): Path =
        docDir(id) / ("original.$ext" + ATOMIC_TEMP_SUFFIX)

    fun originalFile(id: String): Path? {
        val dir = docDir(id)
        if (!fs.exists(dir)) return null
        return fs.list(dir).firstOrNull { it.name.startsWith("original.") && fs.metadataOrNull(it)?.isRegularFile == true }
    }

    /**
     * Copies [bytes] into a new library entry and returns its metadata. Importing the same
     * bytes twice returns the existing entry (the content hash is the identity), matching the
     * desktop app's `library:import` and its `docId = sha256(bytes)[0..16]` convention.
     */
    /**
     * Imports a file that is already on disk, without holding it in memory. Phone pickers hand
     * over anything from a 200 KB article to a 400 MB scan, so the byte-array overload is only for
     * small payloads (tests, sync downloads); this one streams: hash the source, then copy it to a
     * working file and rename it into place.
     */
    fun import(fileName: String, source: Path, now: Long = currentTimeMillis()): DocMeta {
        val hash = fs.read(source) {
            // No `use {}`: on Kotlin/Native `use` needs AutoCloseable, which okio's Closeable is
            // not. The hashing wrapper owns nothing else, and `fs.read` closes the file handle.
            val hashing = HashingSource.sha256(this)
            val buffer = Buffer()
            while (hashing.read(buffer, 64L * 1024) != -1L) buffer.clear()
            hashing.hash.hex().take(16)
        }
        readMeta(hash)?.let { return it }

        val ext = extensionFor(fileName, fs.metadata(source).size ?: 0L)
        val dir = docDir(hash)
        fs.createDirectories(dir)
        val target = dir / "original.$ext"
        val working = dir / ("original.$ext" + ATOMIC_TEMP_SUFFIX)
        try {
            fs.copy(source, working)
            fs.atomicMove(working, target)
        } catch (t: Throwable) {
            runCatching { fs.delete(working, mustExist = false) }
            throw t
        }
        if (!fs.exists(dir / ANNOTATIONS_JSON)) {
            fs.writeAtomicallyUtf8(dir / ANNOTATIONS_JSON, "[]")
        }
        val meta = DocMeta(
            id = hash,
            title = fileName,
            ext = ext,
            hash = hash,
            importedAt = now,
            sizeBytes = fs.metadata(target).size ?: 0L,
        )
        writeJson(dir / DOC_JSON, json.encodeToString(DocMeta.serializer(), meta))
        return meta
    }

    fun import(fileName: String, bytes: ByteArray, now: Long = currentTimeMillis()): DocMeta {
        val hash = bytes.toByteString().sha256().hex().take(16)
        readMeta(hash)?.let { return it }

        val ext = extensionFor(fileName, bytes)
        val dir = docDir(hash)
        fs.createDirectories(dir)
        fs.writeAtomically(dir / "original.$ext", bytes)
        if (!fs.exists(dir / ANNOTATIONS_JSON)) {
            fs.writeAtomicallyUtf8(dir / ANNOTATIONS_JSON, "[]")
        }
        val meta = DocMeta(
            id = hash,
            title = fileName,
            ext = ext,
            hash = hash,
            importedAt = now,
            sizeBytes = bytes.size.toLong(),
        )
        writeJson(dir / DOC_JSON, json.encodeToString(DocMeta.serializer(), meta))
        return meta
    }

    fun delete(id: String) {
        val dir = docDir(id)
        if (fs.exists(dir)) fs.deleteRecursively(dir, mustExist = false)
    }

    // --- annotations -----------------------------------------------------------

    fun annotations(id: String): List<Annotation> {
        val elements = readJsonArray(docDir(id) / ANNOTATIONS_JSON)
        if (elements.isEmpty()) return emptyList()
        return elements.mapNotNull { element ->
            runCatching { json.decodeFromJsonElement(Annotation.serializer(), element) }.getOrNull()
        }
    }

    /**
     * Writes [items], merging each row with the row of the same id that was on disk, so the
     * sync stamps (`updatedAt`/`deviceId`) and any field a newer desktop build added survive.
     * Rows that are no longer in [items] are removed, which is how the desktop app saves too.
     */
    fun saveAnnotations(id: String, items: List<Annotation>) {
        val dir = docDir(id)
        if (!fs.exists(dir)) return
        val previous = readJsonArray(dir / ANNOTATIONS_JSON)
            .mapNotNull { it as? JsonObject }
            .mapNotNull { row -> row["id"]?.jsonPrimitive?.contentOrNull?.let { id -> id to row } }
            .toMap()
        val rows = items.map { annotation ->
            val fresh = json.encodeToJsonElement(Annotation.serializer(), annotation).jsonObject
            val old = previous[annotation.id]
            if (old == null) fresh else JsonObject(old + fresh)
        }
        writeJson(dir / ANNOTATIONS_JSON, json.encodeToString(JsonArray.serializer(), JsonArray(rows)))
    }

    // --- reading position ------------------------------------------------------

    fun reading(id: String): ReadingState? =
        readJson(docDir(id) / READING_JSON)?.let { element ->
            runCatching { json.decodeFromJsonElement(ReadingState.serializer(), element) }.getOrNull()
        }

    /**
     * Records where the reader is. Besides the engine's own `reading.json`, this updates the
     * desktop app's progress files — `doc.json` (`lastPage` for PDFs, `chapter` for EPUBs, plus
     * `unit`/`numPages`/`positionUpdatedAt`) and `reader-chapter.json` — so a bookshelf synced
     * between the phone and the desktop shows one progress.
     */
    fun saveReading(
        id: String,
        state: ReadingState,
        unit: String,
        pageCount: Int? = null,
    ) {
        val dir = docDir(id)
        if (!fs.exists(dir)) return
        fs.writeAtomicallyUtf8(dir / READING_JSON, json.encodeToString(ReadingState.serializer(), state))
        val doc = readJson(docDir(id) / DOC_JSON)?.jsonObject ?: return
        val merged = buildJsonObject {
            doc.forEach { (key, value) -> put(key, value) }
            put("unit", unit)
            put("positionUpdatedAt", state.updatedAt)
            if (pageCount != null && pageCount > 0) put("numPages", pageCount)
            if (unit == "page" && (state.page ?: 0) > 0) put("lastPage", state.page!!)
            if (unit == "chapter") put("chapter", state.chapter + 1)
        }
        writeJson(dir / DOC_JSON, merged.toString())
        if (unit == "chapter") {
            fs.writeAtomicallyUtf8(dir / READER_CHAPTER_JSON, """{"chapter":${state.chapter + 1}}""")
        }
    }

    // --- covers ----------------------------------------------------------------

    fun cover(id: String): ByteArray? {
        val path = docDir(id) / "cover.png"
        if (!fs.exists(path)) return null
        return runCatching { fs.read(path) { readByteArray() } }.getOrNull()
    }

    fun writeCover(id: String, png: ByteArray) {
        val dir = docDir(id)
        if (!fs.exists(dir)) return
        fs.writeAtomically(dir / "cover.png", png)
    }

    // --- internals -------------------------------------------------------------

    private fun readMeta(id: String): DocMeta? {
        val meta = readJson(docDir(id) / DOC_JSON)?.let { element ->
            runCatching { json.decodeFromJsonElement(DocMeta.serializer(), element) }.getOrNull()
        } ?: return null
        // The desktop app keeps an EPUB's chapter in `reader-chapter.json`, not in `doc.json`.
        // Mirror its `library:list` behaviour so a synced book opens at the chapter it was read
        // to, and the shelf shows the same progress as on the machine that saved it.
        // `reader-chapter.json` is the primary source (the desktop app only writes the chapter
        // there, and this app writes both files with the same value), so prefer it when present.
        val storedChapter = (readJson(docDir(id) / READER_CHAPTER_JSON) as? JsonObject)
            ?.get("chapter")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
            ?.takeIf { it > 0 }
        val chapter = storedChapter ?: meta.chapter
        val withChapter = if (chapter != null) meta.copy(chapter = chapter) else meta
        return if (withChapter.id.isEmpty()) withChapter.copy(id = id) else withChapter
    }

    private fun readJson(path: Path): JsonElement? {
        if (!fs.exists(path)) return null
        return runCatching { json.parseToJsonElement(fs.read(path) { readUtf8() }) }.getOrNull()
    }

    private fun readJsonArray(path: Path): List<JsonElement> =
        (readJson(path) as? JsonArray)?.toList() ?: emptyList()

    private fun writeJson(path: Path, text: String) {
        fs.writeAtomicallyUtf8(path, text)
    }

    private fun extensionFor(fileName: String, size: Long): String {
        val fromName = fileName.substringAfterLast('.', "").lowercase()
        if (fromName in KNOWN_EXTENSIONS) return fromName
        return "bin"
    }

    private fun extensionFor(fileName: String, bytes: ByteArray): String {
        val fromName = fileName.substringAfterLast('.', "").lowercase()
        if (fromName in KNOWN_EXTENSIONS) return fromName
        return when (KiteDoc.formatOf(bytes)) {
            KiteDocFormat.Pdf -> "pdf"
            KiteDocFormat.Epub -> "epub"
            KiteDocFormat.Cbz -> "cbz"
            KiteDocFormat.Svg -> "svg"
            KiteDocFormat.Xps -> "xps"
            KiteDocFormat.Fb2 -> "fb2"
            KiteDocFormat.Mobi -> "mobi"
            KiteDocFormat.Html -> "html"
            KiteDocFormat.Text -> "txt"
            null -> "bin"
        }
    }

    private companion object {
        const val DOC_JSON = "doc.json"
        const val ANNOTATIONS_JSON = "annotations.json"
        const val READING_JSON = "reading.json"
        const val READER_CHAPTER_JSON = "reader-chapter.json"
        val KNOWN_EXTENSIONS = setOf(
            "pdf", "epub", "cbz", "svg", "xps", "oxps", "fb2", "mobi", "azw3", "html", "xhtml", "txt", "md",
        )
    }
}

/** Convenience for callers that only have a string path (`filesDir`, JVM arguments). */
fun Library(root: String): Library = Library(root.toPath())
