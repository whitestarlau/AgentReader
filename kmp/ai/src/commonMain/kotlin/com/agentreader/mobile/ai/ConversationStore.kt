package com.agentreader.mobile.ai

import com.agentreader.mobile.engine.writeAtomicallyUtf8
import com.agentreader.mobile.engine.Library
import com.agentreader.mobile.engine.newUuid
import com.agentreader.mobile.engine.systemFileSystem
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
) {
    fun toChatMessage(): ChatMessage = ChatMessage(
        role = role,
        content = content,
        toolCalls = toolCalls,
        toolCallId = toolCallId,
        name = name,
    )
}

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
    }

    /** JSONL lines must stay on one line, so no pretty printing here. */
    private val lineJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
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

    fun chatMessages(docId: String, convId: String): List<ChatMessage> =
        read(docId, convId).map { it.toChatMessage() }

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
