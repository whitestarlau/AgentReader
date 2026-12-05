package com.agentreader.mobile.sync

import com.agentreader.mobile.engine.Library
import com.agentreader.mobile.engine.systemFileSystem
import com.agentreader.mobile.engine.writeAtomicallyUtf8
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import kotlin.math.max

/** What one sync run did, for the UI and for the request budget. */
data class SyncReport(
    val requests: Int,
    val settingsConflicts: List<SettingsConflict> = emptyList(),
    val docConflicts: List<DocConflict> = emptyList(),
    val pushedDocs: Int = 0,
    val pulledDocs: Int = 0,
    val deletedDocs: Int = 0,
    /** Original files that were skipped or failed, one human-readable line each. */
    val bookProblems: List<String> = emptyList(),
) {
    val hasConflicts: Boolean get() = settingsConflicts.isNotEmpty() || docConflicts.isNotEmpty()
}

/** `settings.json` plus the per-key stamps that live beside `sync/`. */
class SettingsFile(
    private val fs: FileSystem = systemFileSystem(),
    private val valuesPath: Path,
    private val stampsPath: Path,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    constructor(valuesPath: String, stampsPath: String) :
        this(systemFileSystem(), valuesPath.toPath(), stampsPath.toPath())

    constructor(fs: FileSystem, valuesPath: String, stampsPath: String) :
        this(fs, valuesPath.toPath(), stampsPath.toPath())

    fun readValues(): Map<String, String> {
        val element = read(valuesPath) as? JsonObject ?: return emptyMap()
        return element.mapNotNull { (key, value) ->
            val text = (value as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNullSafe() ?: return@mapNotNull null
            key to text
        }.toMap()
    }

    /**
     * Why the last write failed, or `null` when it went through.
     *
     * A data directory can be read-only — a locked volume, a synced folder the user has no write
     * access to, a sandboxed shell. Reading still has to work then, so writes are best-effort: the
     * value stays in memory, nothing is thrown at the caller, and the host shows this once.
     */
    var lastWriteError: String? = null
        private set

    fun writeValues(values: Map<String, String>): Boolean = attempt {
        writeJson(valuesPath, buildJsonObject { values.forEach { (k, v) -> put(k, v) } })
    }

    /**
     * Writes [values] and stamps the keys whose value actually changed, so the next sync sees a
     * local edit instead of an unstamped value the merge has to guess about.
     */
    fun writeValuesChanging(values: Map<String, String>, clock: HlcClock): Boolean {
        val current = readValues()
        val stamps = readStamps().toMutableMap()
        for ((key, value) in values) {
            if (current[key] != value) stamps[key] = clock.next()
        }
        return attempt {
            writeJson(valuesPath, buildJsonObject { values.forEach { (k, v) -> put(k, v) } })
            writeJson(stampsPath, stampsJson(stamps))
        }
    }

    fun readStamps(): Map<String, Stamp> {
        val element = read(stampsPath) as? JsonObject ?: return emptyMap()
        return element.mapNotNull { (key, value) ->
            val stamp = (value as? JsonObject)?.toStamp() ?: return@mapNotNull null
            key to stamp
        }.toMap()
    }

    fun writeStamps(stamps: Map<String, Stamp>): Boolean = attempt { writeJson(stampsPath, stampsJson(stamps)) }

    private fun stampsJson(stamps: Map<String, Stamp>): JsonElement = buildJsonObject {
        stamps.forEach { (k, v) -> put(k, buildJsonObject { put("at", v.at); put("dev", v.dev) }) }
    }

    /** Runs a write, keeping its failure instead of throwing it at whatever the UI is doing. */
    private inline fun attempt(block: () -> Unit): Boolean {
        val failure = runCatching(block).exceptionOrNull()
        lastWriteError = failure?.let { describeWriteFailure(valuesPath, it) }
        return failure == null
    }

    private fun read(path: Path): JsonElement? {
        if (!fs.exists(path)) return null
        return runCatching { json.parseToJsonElement(fs.read(path) { readUtf8() }) }.getOrNull()
    }

    private fun writeJson(path: Path, element: JsonElement) {
        fs.createDirectories(path.parent!!)
        fs.writeAtomicallyUtf8(path, json.encodeToString(JsonElement.serializer(), element))
    }
}

/** One line the UI can show as-is: which file, and why the system refused it. */
private fun describeWriteFailure(path: Path, failure: Throwable): String =
    "$path：${failure.message ?: failure::class.simpleName}"

private fun kotlinx.serialization.json.JsonPrimitive.contentOrNullSafe(): String? =
    if (this is kotlinx.serialization.json.JsonNull) null else content

private fun JsonObject.toStamp(): Stamp? {
    val at = this["at"]?.jsonPrimitive?.longOrNull ?: return null
    val dev = this["dev"]?.jsonPrimitive?.contentOrNullSafe() ?: ""
    return Stamp(at, dev)
}

/** Baselines, the remote etag index, and tombstones under one local `sync/` directory. */
class SyncStore(
    private val fs: FileSystem = systemFileSystem(),
    val root: Path,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    constructor(root: String) : this(systemFileSystem(), root.toPath())

    /**
     * Directories are created lazily, not here: a library on a read-only mount (or behind a
     * sandbox) must not stop the app from opening a book. The first write fails with a normal
     * sync error instead, which the UI already reports.
     */
    private fun ensureDirectories() {
        runCatching {
            fs.createDirectories(root)
            fs.createDirectories(root / "base")
        }
    }

    fun readSettingsBase(): SettingsState? =
        read(root / "base" / "settings.json")?.let {
            runCatching { json.decodeFromJsonElement(SettingsState.serializer(), it) }.getOrNull()
        }

    fun writeSettingsBase(state: SettingsState) {
        ensureDirectories()
        writeJson(root / "base" / "settings.json", json.encodeToJsonElement(SettingsState.serializer(), state))
    }

    fun readDocBase(docId: String): DocState? =
        read(root / "base" / "$docId.json")?.let {
            runCatching { json.decodeFromJsonElement(DocState.serializer(), it) }.getOrNull()
        }

    fun writeDocBase(docId: String, state: DocState) {
        writeJson(root / "base" / "$docId.json", json.encodeToJsonElement(DocState.serializer(), state))
    }

    fun removeDocBase(docId: String) {
        fs.delete(root / "base" / "$docId.json", mustExist = false)
    }

    fun readIndex(): MutableMap<String, String> {
        val element = read(root / "index.json") as? JsonObject ?: return mutableMapOf()
        return element.mapNotNull { (key, value) ->
            (value as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNullSafe()?.let { key to it }
        }.toMap(mutableMapOf())
    }

    fun writeIndex(index: Map<String, String>) {
        writeJson(root / "index.json", buildJsonObject { index.forEach { (k, v) -> put(k, v) } })
    }

    fun readTombstones(): MutableMap<String, Stamp> {
        val element = read(root / "tombstones.json") as? JsonObject ?: return mutableMapOf()
        return element.mapNotNull { (key, value) ->
            (value as? JsonObject)?.toStamp()?.let { key to it }
        }.toMap(mutableMapOf())
    }

    fun writeSettingsConflicts(conflicts: List<SettingsConflict>) {
        writeJson(root / "conflicts.json", json.encodeToJsonElement(kotlinx.serialization.builtins.ListSerializer(SettingsConflict.serializer()), conflicts))
    }

    fun readSettingsConflicts(): List<SettingsConflict> {
        val element = read(root / "conflicts.json") ?: return emptyList()
        return runCatching {
            json.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(SettingsConflict.serializer()), element)
        }.getOrDefault(emptyList())
    }

    fun writeTombstones(map: Map<String, Stamp>) {
        writeJson(root / "tombstones.json", buildJsonObject { map.forEach { (k, v) -> put(k, buildJsonObject { put("at", v.at); put("dev", v.dev) }) } })
    }

    private fun read(path: Path): JsonElement? {
        if (!fs.exists(path)) return null
        return runCatching { json.parseToJsonElement(fs.read(path) { readUtf8() }) }.getOrNull()
    }

    private fun writeJson(path: Path, element: JsonElement) {
        fs.createDirectories(path.parent!!)
        fs.writeAtomicallyUtf8(path, json.encodeToString(JsonElement.serializer(), element))
    }
}

/**
 * Pull → merge → write back → push, for settings and every book, against a [SyncBackend].
 *
 * Deliberately close to `sync/engine.ts`: remote state is a full snapshot per book, the baseline
 * is what makes a three-way merge possible, tombstones carry deletions, and an etag index decides
 * whether a pull is needed. Books whose original file is not on the device still sync their notes.
 */
class SyncEngine(
    private val backend: SyncBackend,
    private val library: Library,
    private val port: DocPort,
    private val settings: SettingsFile,
    private val store: SyncStore,
    private val clock: HlcClock,
    /** Upload the original files too; off by default, like the desktop app. */
    private val uploadBooks: Boolean = false,
    /** Overridable so tests can pin size limits without 150 MB fixtures. */
    private val bookTransfer: BookTransfer? = null,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private var requests = 0

    /** Filled while pushing originals, surfaced in the report instead of being swallowed. */
    private val bookProblems = mutableListOf<String>()

    suspend fun sync(): SyncReport {
        requests = 0
        bookProblems.clear()
        val settingsConflicts = syncSettings()
        store.writeSettingsConflicts(settingsConflicts)
        val docResult = syncDocs()
        return SyncReport(
            requests = requests,
            settingsConflicts = settingsConflicts,
            docConflicts = docResult.first,
            pushedDocs = docResult.second,
            pulledDocs = docResult.third,
            deletedDocs = docResult.fourth,
            bookProblems = bookProblems.toList(),
        )
    }

    // --- settings -------------------------------------------------------------

    private suspend fun syncSettings(): List<SettingsConflict> {
        backend.mkdir("settings").also { requests++ }
        val remoteBytes = backend.get("settings/state.json").also { requests++ }
        val remote = remoteBytes?.let {
            runCatching { json.decodeFromJsonElement(SettingsState.serializer(), json.parseToJsonElement(it.decodeToString())) }.getOrNull()
        }
        val base = store.readSettingsBase()
        val local = SettingsState(
            values = settings.readValues(),
            mtimes = stampLocalChanges(settings.readValues(), settings.readStamps(), base),
        )

        val merged = if (remote == null) {
            // First sync: nothing to merge with, but the body still has to be sanitized —
            // otherwise credentials travel to the remote because the merge path never ran.
            val sanitized = SettingsSanitizer.sanitize(local)
            SettingsMergeResult(sanitized.state, emptyList())
        } else {
            mergeSettings(base, local, remote)
        }

        // Land it on this machine: merge is a full state, so a syncable key missing from it is a delete.
        settings.writeValues(applyMergedSettings(settings.readValues(), merged.state))
        settings.writeStamps(merged.state.mtimes)
        store.writeSettingsBase(merged.state.copy(tombstones = emptyMap()))

        val body = json.encodeToString(SettingsState.serializer(), merged.state).encodeToByteArray()
        backend.put("settings/state.json", body).also { requests++ }
        return merged.conflicts
    }

    /**
     * Safety net for keys written without a clock — settings files produced by an older build, or
     * by a writer that forgot to stamp. A key that already carries a stamp keeps it, so the normal
     * "later stamp wins" rule still decides conflicts.
     */
    private fun stampLocalChanges(
        values: Map<String, String>,
        stamps: Map<String, Stamp>,
        base: SettingsState?,
    ): Map<String, Stamp> {
        val next = stamps.toMutableMap()
        for ((key, value) in values) {
            if (next[key] != null) continue
            if (base?.values?.get(key) == value) continue
            if (SettingsSanitizer.isSyncable(key, value)) next[key] = clock.next()
        }
        return next
    }

    // --- books ----------------------------------------------------------------

    private suspend fun syncDocs(): Quad<List<DocConflict>, Int, Int, Int> {
        val conflicts = ArrayList<DocConflict>()
        backend.mkdir("state").also { requests++ }
        backend.mkdir("deleted").also { requests++ }
        val localIds = port.list(library).toSet()
        val remoteStates = backend.list("state").also { requests++ }.filter { !it.isDirectory }
        val remoteIds = remoteStates.mapNotNull { it.path.removeSuffix(".json").takeIf { id -> it.path.endsWith(".json") && "/" !in id } }.toSet()

        val tombstones = readRemoteTombstones()
        val localTombstones = store.readTombstones()
        tombstones.putAll(localTombstones)
        store.writeTombstones(tombstones)

        var deleted = 0
        // A tombstone hides local content only while that content is older than the deletion.
        for ((docId, stamp) in tombstones) {
            if (docId !in localIds) continue
            val state = port.read(library, docId) ?: continue
            if (localIsNewerThan(localTimestamps(state), stamp)) {
                backend.delete("deleted/$docId.json").also { requests++ }
                tombstones.remove(docId)
                store.writeTombstones(tombstones)
                continue
            }
            port.remove(library, docId)
            store.removeDocBase(docId)
            deleted++
        }

        // Local deletions become remote tombstones.
        val baseIds = listDocBases()
        for (docId in baseIds - localIds) {
            if (docId in tombstones) continue
            val stamp = clock.next()
            tombstones[docId] = stamp
            backend.put("deleted/$docId.json", """{"at":${stamp.at},"dev":"${stamp.dev}"}""".encodeToByteArray()).also { requests++ }
            backend.delete("state/$docId.json").also { requests++ }
            store.removeDocBase(docId)
            deleted++
        }
        store.writeTombstones(tombstones)

        val index = store.readIndex()
        var pushed = 0
        var pulled = 0

        // Books that only exist remotely: notes and progress come down, the original file is
        // downloaded on demand later (`cloud: true` marks that in doc.json).
        for (entry in remoteStates) {
            if (!entry.path.endsWith(".json")) continue
            val docId = entry.path.removePrefix("state/").removeSuffix(".json")
            if (docId in localIds || docId in tombstones) continue
            val remote = backend.get(entry.path).also { requests++ }?.let {
                runCatching { json.decodeFromJsonElement(DocState.serializer(), json.parseToJsonElement(it.decodeToString())) }.getOrNull()
            } ?: continue
            port.write(library, docId, remote)
            store.writeDocBase(docId, remote)
            entry.etag?.let { index[docId] = it }
            pulled++
        }

        for (docId in localIds - tombstones.keys) {
            val local = port.read(library, docId) ?: continue
            val entry = remoteStates.firstOrNull { it.path == "state/$docId.json" }
            val remote = if (entry != null) {
                backend.get("state/$docId.json").also { requests++ }?.let {
                    runCatching { json.decodeFromJsonElement(DocState.serializer(), json.parseToJsonElement(it.decodeToString())) }.getOrNull()
                }
            } else {
                null
            }
            val base = store.readDocBase(docId)
            val merged = if (remote == null) {
                DocMergeResult(local, emptyList())
            } else {
                mergeDocState(base, local, remote)
            }
            port.write(library, docId, merged.state)
            store.writeDocBase(docId, merged.state)
            conflicts += merged.conflicts

            val body = json.encodeToString(DocState.serializer(), merged.state).encodeToByteArray()
            val etag = backend.put("state/$docId.json", body, ifMatch = entry?.etag).also { requests++ }
            if (etag != null) index[docId] = etag
            else if (entry != null) index[docId] = entry.etag ?: ""
            if (uploadBooks && library.hasOriginal(docId)) {
                val transfer = bookTransfer ?: BookTransfer(backend, library)
                val result = runCatching { transfer.upload(docId) }
                    .getOrElse { TransferResult.Failed(it.message ?: "上传失败") }
                requests++
                when (result) {
                    is TransferResult.Success -> Unit
                    is TransferResult.Skipped -> bookProblems += "${labelOf(docId)}：${result.reason}"
                    is TransferResult.Failed -> bookProblems += "${labelOf(docId)}：${result.reason}"
                }
            }
            pushed++
            // The first sync has no baseline, so "remote changed this" cannot be told apart from
            // "this is simply new". Only count real downloads as pulls; the report otherwise
            // claims to have pulled everything it just pushed.
            if (!sameDocState(local, merged.state)) pulled++
        }
        store.writeIndex(index)

        return Quad(conflicts, pushed, pulled, deleted)
    }

    private suspend fun readRemoteTombstones(): MutableMap<String, Stamp> {
        val out = LinkedHashMap<String, Stamp>()
        val entries = backend.list("deleted").also { requests++ }
        for (entry in entries) {
            if (entry.isDirectory || !entry.path.endsWith(".json")) continue
            val docId = entry.path.removePrefix("deleted/").removeSuffix(".json")
            val body = backend.get(entry.path).also { requests++ } ?: continue
            val element = runCatching { json.parseToJsonElement(body.decodeToString()) }.getOrNull() as? JsonObject ?: continue
            val at = element["at"]?.jsonPrimitive?.longOrNull ?: continue
            val dev = element["dev"]?.jsonPrimitive?.contentOrNullSafe() ?: ""
            out[docId] = Stamp(at, dev)
        }
        return out
    }

    private fun labelOf(docId: String): String =
        library.meta(docId)?.displayTitle()?.take(40) ?: docId.take(8)

    /** True when the merge left the local copy untouched, i.e. nothing came down. */
    private fun sameDocState(a: DocState, b: DocState): Boolean =
        json.encodeToString(DocState.serializer(), a) == json.encodeToString(DocState.serializer(), b)

    private fun listDocBases(): Set<String> {
        val dir = store.root / "base"
        if (!systemFileSystem().exists(dir)) return emptySet()
        return systemFileSystem().list(dir)
            .map { it.name }
            .filter { it.endsWith(".json") && it != "settings.json" }
            .map { it.removeSuffix(".json") }
            .toSet()
    }

    /** The newest stamp any local change of this book carries. */
    private fun localTimestamps(state: DocState): List<Long> = buildList {
        add(state.position.at)
        add(state.chapter.at)
        for (annotation in state.annotations) add(recordStamp(annotation).at)
        for (messages in state.chats.values) for (message in messages) add(recordStamp(message).at)
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
