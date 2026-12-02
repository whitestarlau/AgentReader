package com.agentreader.mobile.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Reading position, as `state/{docId}.json` stores it. */
@Serializable
data class PositionState(
    val page: Int? = null,
    val location: String? = null,
    val at: Long = 0L,
    val dev: String = "",
) {
    fun stamp(): Stamp = Stamp(at, dev)
}

/** EPUB chapter position. */
@Serializable
data class ChapterState(
    val value: Int? = null,
    val at: Long = 0L,
    val dev: String = "",
) {
    fun stamp(): Stamp = Stamp(at, dev)
}

/**
 * One book's synced state. Records stay [JsonObject] so a field this build does not know
 * survives a merge untouched, exactly as the desktop app preserves it.
 */
@Serializable
data class DocState(
    val schema: Int = 1,
    val docId: String,
    /** Remote write counter; only decides "should we pull", never merged. */
    val rev: Int? = null,
    val title: String = "",
    val ext: String = "pdf",
    val position: PositionState = PositionState(),
    val chapter: ChapterState = ChapterState(),
    val annotations: List<JsonObject> = emptyList(),
    val conversations: List<JsonObject> = emptyList(),
    /** convId → message rows; each row carries its own id and timestamp. */
    val chats: Map<String, List<JsonObject>> = emptyMap(),
)

enum class DocConflictKind { ANNOTATION, CONVERSATION, CHAT, POSITION, CHAPTER }

data class DocConflict(
    val docId: String,
    val kind: DocConflictKind,
    val key: String,
    val convId: String? = null,
    val local: String? = null,
    val remote: String? = null,
)

data class DocMergeResult(val state: DocState, val conflicts: List<DocConflict>)

fun emptyDocState(docId: String, title: String = "", ext: String = "pdf"): DocState =
    DocState(docId = docId, title = title, ext = ext)

private val json = Json { encodeDefaults = true }

/** The stamp a record falls back to: annotations use `updatedAt`, chat rows `timestamp`. */
fun recordStamp(record: JsonObject): Stamp {
    val at = record.long("updatedAt") ?: record.long("timestamp") ?: 0L
    val dev = record.string("deviceId") ?: record.string("dev") ?: ""
    return Stamp(at, dev)
}

private fun JsonObject.long(field: String): Long? =
    (this[field] as? JsonPrimitive)?.longOrNull

private fun JsonObject.string(field: String): String? =
    (this[field] as? JsonPrimitive)?.contentOrNull

private fun idOf(record: JsonObject): String = record.string("id") ?: ""

/**
 * Canonical JSON with object keys sorted, so an equality check does not depend on which
 * serializer wrote the record first.
 */
fun canonicalJson(element: JsonElement?): String = when (element) {
    null, JsonNull -> "null"
    is JsonObject -> element.entries
        .sortedBy { it.key }
        .joinToString(separator = ",", prefix = "{", postfix = "}") { (key, value) ->
            JsonPrimitive(key).toString() + ":" + canonicalJson(value)
        }
    is JsonArray -> element.joinToString(separator = ",", prefix = "[", postfix = "]") { canonicalJson(it) }
    is JsonPrimitive -> element.toString()
}

/**
 * Record-level three-way merge (annotations, conversation index, chat rows), the same table as
 * settings: deletion is derived from "present in the base, absent now", so no tombstones.
 */
fun mergeRecords(
    base: List<JsonObject>?,
    local: List<JsonObject>,
    remote: List<JsonObject>,
    kind: DocConflictKind,
    docId: String,
    conflicts: MutableList<DocConflict>,
    unionWithoutBase: Boolean = true,
    convId: String? = null,
): List<JsonObject> {
    fun asMap(rows: List<JsonObject>?): Map<String, JsonObject> =
        rows.orEmpty()
            .mapNotNull { row -> idOf(row).takeIf { it.isNotEmpty() }?.let { it to row } }
            .toMap()

    val baseMap = asMap(base)
    val localMap = asMap(local)
    val remoteMap = asMap(remote)
    val ids = LinkedHashSet<String>().apply {
        addAll(baseMap.keys)
        addAll(localMap.keys)
        addAll(remoteMap.keys)
    }
    val out = ArrayList<JsonObject>()

    for (id in ids) {
        val baseValue = baseMap[id]
        val localValue = localMap[id]
        val remoteValue = remoteMap[id]

        if (canonicalJson(localValue) == canonicalJson(remoteValue)) {
            localValue?.let(out::add)
            continue
        }
        if (base != null && canonicalJson(localValue) == canonicalJson(baseValue)) {
            remoteValue?.let(out::add)
            continue
        }
        if (base != null && canonicalJson(remoteValue) == canonicalJson(baseValue)) {
            localValue?.let(out::add)
            continue
        }
        // Without a base, two independent additions union instead of conflicting.
        if (base == null && unionWithoutBase && (localValue == null || remoteValue == null)) {
            (localValue ?: remoteValue)?.let(out::add)
            continue
        }
        // One side deleted, the other changed: keep the content and report it.
        if (localValue == null || remoteValue == null) {
            (localValue ?: remoteValue)?.let(out::add)
            conflicts += DocConflict(
                docId = docId,
                kind = kind,
                key = id,
                convId = convId,
                local = localValue?.let(::canonicalJson),
                remote = remoteValue?.let(::canonicalJson),
            )
            continue
        }
        // Both changed: later stamp wins, an exact tie is broken by content.
        val order = compareStamps(recordStamp(localValue), recordStamp(remoteValue))
        val winner = when {
            order > 0 -> localValue
            order < 0 -> remoteValue
            canonicalJson(localValue) > canonicalJson(remoteValue) -> localValue
            else -> remoteValue
        }
        out += winner
        conflicts += DocConflict(
            docId = docId,
            kind = kind,
            key = id,
            convId = convId,
            local = canonicalJson(localValue),
            remote = canonicalJson(remoteValue),
        )
    }

    return out.sortedBy(::idOf)
}

private fun samePosition(a: PositionState, b: PositionState): Boolean =
    a.page == b.page && a.location == b.location

private fun <T> mergeScalar(
    base: T?,
    local: T,
    remote: T,
    same: (T, T) -> Boolean,
    stampOf: (T) -> Stamp,
    canonOf: (T) -> String,
    docId: String,
    kind: DocConflictKind,
    conflicts: MutableList<DocConflict>,
): T {
    // Equal values still need one deterministic stamp, or the result depends on pull order.
    if (same(local, remote)) {
        return if (compareStamps(stampOf(local), stampOf(remote)) >= 0) local else remote
    }
    if (base != null && same(local, base)) return remote
    if (base != null && same(remote, base)) return local

    val order = compareStamps(stampOf(local), stampOf(remote))
    val winner = when {
        order > 0 -> local
        order < 0 -> remote
        else -> remote
    }
    if (base != null || order == 0) {
        conflicts += DocConflict(
            docId = docId,
            kind = kind,
            key = kind.name.lowercase(),
            local = canonOf(local),
            remote = canonOf(remote),
        )
    }
    return winner
}

/** Book-level three-way merge: annotations, conversations, per-conversation chats, position, chapter. */
fun mergeDocState(base: DocState?, local: DocState, remote: DocState): DocMergeResult {
    val conflicts = ArrayList<DocConflict>()
    val docId = local.docId

    val annotations = mergeRecords(
        base?.annotations, local.annotations, remote.annotations,
        DocConflictKind.ANNOTATION, docId, conflicts,
    )
    val conversations = mergeRecords(
        base?.conversations, local.conversations, remote.conversations,
        DocConflictKind.CONVERSATION, docId, conflicts,
    )

    val conversationIds = LinkedHashSet<String>().apply {
        addAll(local.chats.keys)
        addAll(remote.chats.keys)
        base?.chats?.keys?.let(::addAll)
    }
    val chats = LinkedHashMap<String, List<JsonObject>>()
    for (conversationId in conversationIds) {
        val merged = mergeRecords(
            base?.chats?.get(conversationId),
            local.chats[conversationId].orEmpty(),
            remote.chats[conversationId].orEmpty(),
            DocConflictKind.CHAT,
            docId,
            conflicts,
            convId = conversationId,
        )
        if (merged.isNotEmpty()) chats[conversationId] = merged
    }

    val position = mergeScalar(
        base?.position, local.position, remote.position,
        ::samePosition, { it.stamp() }, { canonicalJson(json.encodeToJsonElement(PositionState.serializer(), it)) },
        docId, DocConflictKind.POSITION, conflicts,
    )
    val chapter = mergeScalar(
        base?.chapter, local.chapter, remote.chapter,
        { a, b -> a.value == b.value }, { it.stamp() },
        { canonicalJson(json.encodeToJsonElement(ChapterState.serializer(), it)) },
        docId, DocConflictKind.CHAPTER, conflicts,
    )

    return DocMergeResult(
        state = DocState(
            docId = docId,
            title = remote.title.ifEmpty { local.title },
            ext = remote.ext.ifEmpty { local.ext },
            position = position,
            chapter = chapter,
            annotations = annotations,
            conversations = conversations,
            chats = chats,
        ),
        conflicts = conflicts,
    )
}

/** One line that says whether two states are already identical, ignoring `rev`. */
fun canonicalDocState(state: DocState): String = buildJsonObject {
    put("docId", state.docId)
    put("title", state.title)
    put("ext", state.ext)
    put("position", json.encodeToJsonElement(PositionState.serializer(), state.position))
    put("chapter", json.encodeToJsonElement(ChapterState.serializer(), state.chapter))
    put("annotations", JsonArray(state.annotations.sortedBy(::idOf)))
    put("conversations", JsonArray(state.conversations.sortedBy(::idOf)))
    put(
        "chats",
        buildJsonObject {
            for (conversationId in state.chats.keys.sorted()) {
                put(conversationId, JsonArray(state.chats[conversationId].orEmpty().sortedBy(::idOf)))
            }
        },
    )
}.toString()

/**
 * A deletion only wins when the local copy is older than the tombstone; a book read or
 * annotated after the delete is kept and pushed again on the next sync.
 */
fun localIsNewerThan(localStamps: List<Long>, tombstone: Stamp): Boolean =
    localStamps.any { it > tombstone.at }
