package com.agentreader.mobile.sync

import com.agentreader.mobile.engine.writeAtomicallyUtf8
import com.agentreader.mobile.engine.Library
import com.agentreader.mobile.engine.systemFileSystem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okio.FileSystem
import okio.Path

/**
 * Reads a book's five on-disk files into one [DocState] and writes it back, the same mapping
 * the desktop app's `doc-port.ts` performs. The library layout is the contract; this class only
 * translates between it and the sync body.
 */
class DocPort(private val fs: FileSystem = systemFileSystem()) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    /** Only directories with a `doc.json` are books; half-written folders never sync. */
    fun list(library: Library): List<String> = library.list().map { it.id }

    fun read(library: Library, docId: String): DocState? {
        val dir = library.docDir(docId)
        val meta = readJson(dir / "doc.json")?.let { it as? JsonObject } ?: return null

        val position = PositionState(
            page = meta.long("lastPage")?.toInt(),
            location = meta.stringOrNull("lastLocation"),
            at = meta.long("positionUpdatedAt") ?: 0L,
            dev = meta.stringOrNull("positionDevice") ?: "",
        )
        val chapterObject = readJson(dir / "reader-chapter.json") as? JsonObject
        val chapter = ChapterState(
            value = chapterObject?.long("chapter")?.toInt(),
            at = chapterObject?.long("at") ?: 0L,
            dev = chapterObject?.stringOrNull("dev") ?: "",
        )

        val chats = LinkedHashMap<String, List<JsonObject>>()
        val chatDir = dir / "chats"
        if (fs.exists(chatDir)) {
            for (path in fs.list(chatDir)) {
                val name = path.name
                if (!name.endsWith(".jsonl") || name.startsWith(".")) continue
                val rows = readChatRows(path)
                if (rows.isNotEmpty()) chats[name.removeSuffix(".jsonl")] = rows
            }
        }

        return DocState(
            docId = docId,
            title = meta.stringOrNull("title") ?: "",
            ext = meta.stringOrNull("ext") ?: "pdf",
            position = position,
            chapter = chapter,
            annotations = readRows(dir / "annotations.json"),
            conversations = readRows(dir / "conversations.json"),
            chats = chats,
        )
    }

    fun write(library: Library, docId: String, state: DocState) {
        val dir = library.docDir(docId)
        fs.createDirectories(dir)

        // doc.json: only the sync fields are overwritten; importedAt/originalPath/hash stay.
        val previous = readJson(dir / "doc.json") as? JsonObject
        val meta = buildJsonObject {
            previous?.forEach { (key, value) -> put(key, value) }
            put("id", docId)
            if (state.title.isNotEmpty()) put("title", state.title)
            if (state.ext.isNotEmpty()) put("ext", state.ext)
            state.position.page?.let { put("lastPage", it) }
            state.position.location?.let { put("lastLocation", it) }
            put("positionUpdatedAt", state.position.at)
            put("positionDevice", state.position.dev)
        }
        writeJson(dir / "doc.json", meta)

        writeJson(dir / "annotations.json", JsonArray(state.annotations))
        writeJson(
            dir / "reader-chapter.json",
            buildJsonObject {
                put("chapter", state.chapter.value ?: 1)
                put("at", state.chapter.at)
                put("dev", state.chapter.dev)
            },
        )
        writeJson(dir / "conversations.json", JsonArray(state.conversations))

        val chatDir = dir / "chats"
        fs.createDirectories(chatDir)
        for ((convId, messages) in state.chats) {
            val text = if (messages.isEmpty()) "" else {
                messages.joinToString(separator = "\n") { json.encodeToString(JsonObject.serializer(), it) } + "\n"
            }
            fs.writeAtomicallyUtf8(chatDir / "$convId.jsonl", text)
        }
    }

    fun remove(library: Library, docId: String) {
        val dir = library.docDir(docId)
        if (fs.exists(dir)) fs.deleteRecursively(dir, mustExist = false)
    }

    private fun readChatRows(path: Path): List<JsonObject> {
        if (!fs.exists(path)) return emptyList()
        val text = runCatching { fs.read(path) { readUtf8() } }.getOrNull() ?: return emptyList()
        return text.lineSequence()
            .mapNotNull { line ->
                val trimmed = line.trim()
                if (trimmed.isEmpty()) return@mapNotNull null
                runCatching { json.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
            }
            .toList()
    }

    private fun readRows(path: Path): List<JsonObject> {
        val element = readJson(path) as? JsonArray ?: return emptyList()
        return element.mapNotNull { it as? JsonObject }
    }

    private fun readJson(path: Path): JsonElement? {
        if (!fs.exists(path)) return null
        return runCatching { json.parseToJsonElement(fs.read(path) { readUtf8() }) }.getOrNull()
    }

    private fun writeJson(path: Path, element: JsonElement) {
        fs.writeAtomicallyUtf8(path, json.encodeToString(JsonElement.serializer(), element))
    }
}

private fun JsonObject.long(field: String): Long? =
    (this[field] as? kotlinx.serialization.json.JsonPrimitive)?.longOrNull

private fun JsonObject.stringOrNull(field: String): String? =
    (this[field] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
