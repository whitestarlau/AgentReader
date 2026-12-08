package com.agentreader.mobile.ai

import com.agentreader.mobile.engine.writeAtomicallyUtf8
import com.agentreader.mobile.engine.Library
import com.agentreader.mobile.engine.newUuid
import com.agentreader.mobile.engine.systemFileSystem
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path
import okio.buffer

/** One entry of `conversations.json`, the same shape the desktop app writes. */
@Serializable
data class ConversationMeta(
    val id: String,
    val title: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

/**
 * One step of an assistant turn's work log, stored under the desktop app's `timeline` key:
 * a burst of thinking, or one tool call with its arguments and result. The UI folds all of them
 * behind a single collapsed line; the model gets the tool calls back as a real message pair.
 */
@Serializable
sealed interface TimelineItem {
    @Serializable
    @SerialName("reasoning")
    data class Reasoning(val content: String = "") : TimelineItem

    @Serializable
    @SerialName("tool")
    data class Tool(
        val id: String,
        val name: String,
        val args: String = "{}",
        /** Null while the call is still running; the desktop omits the key entirely when pending. */
        val result: String? = null,
        val pending: Boolean = true,
    ) : TimelineItem
}

/** One line of a conversation's JSONL file. */
@Serializable
data class StoredMessage(
    val id: String,
    val timestamp: Long,
    val role: String,
    val content: String = "",
    val toolCalls: List<ToolCall> = emptyList(),
    val toolCallId: String? = null,
    val name: String? = null,
    /** Assistant turns only: the thinking and tool calls that produced [content]. */
    val timeline: List<TimelineItem> = emptyList(),
)

/**
 * Conversation index + per-conversation JSONL under the book's folder, byte-compatible with the
 * desktop app's `conversations.json` + `chats/xxx.jsonl`, so a synced library opens on both.
 */
class ConversationStore(
    private val fs: FileSystem = systemFileSystem(),
    private val library: Library,
) {
    constructor(library: Library) : this(systemFileSystem(), library)

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
        // The timeline is a sealed hierarchy; "kind" is the key the desktop app writes.
        classDiscriminator = "kind"
        explicitNulls = false
    }

    /** JSONL lines must stay on one line, so no pretty printing here. */
    private val lineJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "kind"
        explicitNulls = false
    }

    fun list(docId: String): List<ConversationMeta> {
        val element = readJson(conversationsPath(docId)) ?: return emptyList()
        return runCatching {
            json.decodeFromJsonElement(ListSerializer(ConversationMeta.serializer()), element)
        }.getOrDefault(emptyList())
    }

    fun create(docId: String, title: String, now: Long = com.agentreader.mobile.engine.currentTimeMillis()): ConversationMeta {
        val meta = ConversationMeta(
            id = newUuid(),
            title = title,
            createdAt = now,
            updatedAt = now,
        )
        writeConversations(docId, list(docId) + meta)
        fs.createDirectories(chatPath(docId, meta.id).parent!!)
        return meta
    }

    fun rename(docId: String, convId: String, title: String, now: Long = com.agentreader.mobile.engine.currentTimeMillis()) {
        val next = list(docId).map { if (it.id == convId) it.copy(title = title, updatedAt = now) else it }
        writeConversations(docId, next)
    }

    fun delete(docId: String, convId: String) {
        writeConversations(docId, list(docId).filterNot { it.id == convId })
        fs.delete(chatPath(docId, convId), mustExist = false)
    }

    fun append(docId: String, convId: String, message: StoredMessage) {
        val path = chatPath(docId, convId)
        fs.createDirectories(path.parent!!)
        val sink = fs.appendingSink(path).buffer()
        try {
            sink.writeUtf8(lineJson.encodeToString(StoredMessage.serializer(), message))
            sink.writeUtf8("\n")
        } finally {
            sink.close()
        }
        val now = message.timestamp
        writeConversations(docId, list(docId).map { if (it.id == convId) it.copy(updatedAt = now) else it })
    }

    fun read(docId: String, convId: String): List<StoredMessage> {
        val path = chatPath(docId, convId)
        if (!fs.exists(path)) return emptyList()
        val text = runCatching { fs.read(path) { readUtf8() } }.getOrNull() ?: return emptyList()
        return text.lineSequence()
            .mapNotNull { line ->
                val trimmed = line.trim()
                if (trimmed.isEmpty()) return@mapNotNull null
                runCatching { lineJson.decodeFromString(StoredMessage.serializer(), trimmed) }.getOrNull()
            }
            .toList()
    }

    /**
     * The transcript the UI and the exporter want: one assistant row per turn. Rows written by
     * older builds (an assistant row per tool round plus `role = "tool"` rows) are folded back into
     * that turn's timeline, so old conversations read like new ones.
     */
    fun turns(docId: String, convId: String): List<StoredMessage> = foldTurns(read(docId, convId))

    /** The wire history for the next request, rebuilt from the stored turns. */
    fun chatMessages(docId: String, convId: String): List<ChatMessage> = historyMessages(turns(docId, convId))

    private fun conversationsPath(docId: String): Path = library.docDir(docId) / "conversations.json"

    private fun chatPath(docId: String, convId: String): Path =
        library.docDir(docId) / "chats" / "$convId.jsonl"

    private fun readJson(path: Path): kotlinx.serialization.json.JsonElement? {
        if (!fs.exists(path)) return null
        return runCatching { json.parseToJsonElement(fs.read(path) { readUtf8() }) }.getOrNull()
    }

    private fun writeConversations(docId: String, list: List<ConversationMeta>) {
        val path = conversationsPath(docId)
        fs.createDirectories(path.parent!!)
        fs.writeAtomicallyUtf8(path, json.encodeToString(ListSerializer(ConversationMeta.serializer()), list))
    }
}

/** A tool result longer than this is clipped before it goes back to the model. */
private const val TOOL_RESULT_CLIP = 4000

/** All tool results together may not exceed this; whole rounds are dropped oldest-first past it. */
private const val TOOL_RESULT_BUDGET = 20000

/**
 * Flattens a conversation's rows into turns. Two shapes exist on disk: the desktop's (and this
 * build's) one assistant row per turn carrying a `timeline`, and the raw loop the first mobile
 * builds wrote — an assistant row per round plus a `role = "tool"` row per result. The second
 * shape is merged here, including its tool results, so nothing has to be migrated in place.
 */
internal fun foldTurns(rows: List<StoredMessage>): List<StoredMessage> {
    val results = rows.mapNotNull { row ->
        if (row.role != "tool") return@mapNotNull null
        val id = row.toolCallId ?: return@mapNotNull null
        id to row
    }.toMap()
    val out = mutableListOf<StoredMessage>()
    for (row in rows) {
        when (row.role) {
            // Results belong to the assistant turn that asked for them, not to a bubble of their own.
            "tool" -> Unit
            "assistant" -> {
                val items = row.timeline.ifEmpty {
                    row.toolCalls.map { call ->
                        val result = results[call.id]
                        TimelineItem.Tool(
                            id = call.id,
                            name = call.name,
                            args = call.arguments,
                            result = result?.content,
                            pending = result == null,
                        )
                    }
                }
                val previous = out.lastOrNull()
                if (previous != null && previous.role == "assistant") {
                    // Keep the latest row's id and timestamp: it is the one carrying the answer.
                    out[out.lastIndex] = row.copy(
                        content = listOf(previous.content, row.content)
                            .filter { it.isNotBlank() }
                            .joinToString("\n\n"),
                        timeline = previous.timeline + items,
                    )
                } else {
                    out += row.copy(timeline = items)
                }
            }
            else -> out += row
        }
    }
    return out
}

/**
 * Rebuilds the message list the model sees. A turn's timeline becomes the
 * `assistant(tool_calls) → tool(result)` pairs the turn really was: the final answer alone would
 * hide what the tools read, and a follow-up question would have to re-read the book.
 */
internal fun historyMessages(turns: List<StoredMessage>): List<ChatMessage> {
    val out = mutableListOf<ChatMessage>()
    for (row in turns) {
        if (row.role != "assistant") {
            if (row.role != "tool") out += ChatMessage(role = row.role, content = row.content)
            continue
        }
        val rounds = mutableListOf<MutableList<TimelineItem.Tool>>()
        for (item in row.timeline) {
            when (item) {
                is TimelineItem.Reasoning ->
                    // Thinking after a tool call belongs to the next model call: new round.
                    if (rounds.lastOrNull()?.isNotEmpty() == true) rounds.add(mutableListOf())
                is TimelineItem.Tool -> {
                    // A call without a result would be an illegal history pair; leave it out.
                    if (item.result == null) continue
                    if (rounds.isEmpty()) rounds.add(mutableListOf())
                    rounds.last().add(item)
                }
            }
        }
        val clipped = rounds.map { round ->
            round.map { tool -> tool.copy(result = clipToolResult(tool.result.orEmpty())) }
        }
        // Oldest rounds go first once the budget is exceeded; the final answers always stay.
        var total = clipped.sumOf { round -> round.sumOf { it.result.orEmpty().length } }
        var first = 0
        while (first < clipped.size - 1 && total > TOOL_RESULT_BUDGET) {
            total -= clipped[first].sumOf { it.result.orEmpty().length }
            first++
        }
        for (round in clipped.drop(first)) {
            out += ChatMessage(
                role = "assistant",
                content = "",
                toolCalls = round.map { ToolCall(it.id, it.name, it.args) },
            )
            for (tool in round) {
                out += ChatMessage(
                    role = "tool",
                    content = tool.result.orEmpty(),
                    toolCallId = tool.id,
                    name = tool.name,
                )
            }
        }
        if (row.content.isNotBlank()) out += ChatMessage(role = "assistant", content = row.content)
    }
    return out
}

private fun clipToolResult(text: String): String =
    if (text.length > TOOL_RESULT_CLIP) "${text.take(TOOL_RESULT_CLIP)}\n…（内容过长，已截断）" else text
