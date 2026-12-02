package com.agentreader.mobile.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.agentreader.mobile.ai.AiConfig
import com.agentreader.mobile.ai.ChatEngine
import com.agentreader.mobile.ai.ChatEvent
import com.agentreader.mobile.ai.ChatExportFormat
import com.agentreader.mobile.ai.ChatExporter
import com.agentreader.mobile.ai.ChatMessage
import com.agentreader.mobile.ai.ConversationMeta
import com.agentreader.mobile.ai.ConversationStore
import com.agentreader.mobile.ai.DocTools
import com.agentreader.mobile.ai.StoredMessage
import com.agentreader.mobile.ai.buildSystemPrompt
import com.agentreader.mobile.ai.createChatProvider
import com.agentreader.mobile.engine.LoadedDocument
import com.agentreader.mobile.engine.Library
import com.agentreader.mobile.engine.currentTimeMillis
import com.agentreader.mobile.engine.newUuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** One row in the chat transcript. */
data class UiMessage(
    val role: String,
    val text: String,
    val tools: List<String> = emptyList(),
)

/**
 * Chat for one document: conversations on disk (the desktop app's shape), streaming into the
 * transcript, and the tool loop from `:ai`.
 */
class ChatController(
    library: Library,
    private val document: LoadedDocument,
    /** Read on every send, so a settings change applies to the next message. */
    private val configProvider: () -> AiConfig?,
    private val scope: CoroutineScope,
    private val currentText: () -> String?,
) {
    private val store = ConversationStore(library)
    private val docId = document.meta.id

    var conversations by mutableStateOf(store.list(docId))
        private set
    var active by mutableStateOf<ConversationMeta?>(null)
        private set

    val messages = mutableStateListOf<UiMessage>()
    var streaming by mutableStateOf(false)
        private set
    var streamedText by mutableStateOf("")
        private set
    var streamedTools = mutableStateListOf<String>()
    var error by mutableStateOf<String?>(null)
        private set

    private var job: Job? = null

    init {
        val existing = conversations.firstOrNull()
        if (existing != null) {
            select(existing)
        } else {
            select(store.create(docId, "默认对话").also { conversations = store.list(docId) })
        }
    }

    fun select(meta: ConversationMeta) {
        active = meta
        messages.clear()
        for (row in store.read(docId, meta.id)) {
            messages += UiMessage(
                role = row.role,
                text = row.content,
                tools = if (row.toolCalls.isEmpty()) emptyList() else row.toolCalls.map { "调用 ${it.name}" },
            )
        }
    }

    fun newConversation() {
        val meta = store.create(docId, "新对话")
        conversations = store.list(docId)
        select(meta)
    }

    /** A file ready to hand to the platform saver. */
    data class ExportedFile(val name: String, val mimeType: String, val bytes: ByteArray)

    fun export(format: ChatExportFormat): ExportedFile? {
        val conversation = active ?: return null
        val rows = store.read(docId, conversation.id)
        if (rows.isEmpty()) return null
        val title = conversation.title.ifEmpty { "对话" }
        val text = ChatExporter.export(document.meta.displayTitle(), title, rows, format)
        val name = sanitizeFileName("${document.meta.displayTitle()}-$title") + "." + format.extension
        return ExportedFile(name, format.mimeType, text.encodeToByteArray())
    }

    private fun sanitizeFileName(name: String): String =
        name.map { c -> if (c in "\\/:*?\"<>|") '_' else c }.joinToString("").take(80)

    fun stop() {
        job?.cancel()
        job = null
        streaming = false
    }

    fun send(text: String) {
        val trimmed = text.trim()
        val conversation = active ?: return
        if (trimmed.isEmpty() || streaming) return
        val config = configProvider()
        if (config == null) {
            error = "还没有配置 AI 接口（设置 → AI 对话）"
            return
        }
        error = null
        val now = currentTimeMillis()
        store.append(docId, conversation.id, StoredMessage(id = newUuid(), timestamp = now, role = "user", content = trimmed))
        messages += UiMessage(role = "user", text = trimmed)

        val history = store.chatMessages(docId, conversation.id).toMutableList()
        val system = buildSystemPrompt(
            title = document.meta.displayTitle(),
            format = document.format,
            pageCount = document.knownPageCount(),
            chapterCount = document.kite.chapterCount,
            currentText = currentText(),
            tools = DocTools(document).definitions,
        )
        history.add(0, ChatMessage(role = "system", content = system))

        streaming = true
        streamedText = ""
        streamedTools.clear()
        job = scope.launch {
            val engine = ChatEngine(createChatProvider(config), config, DocTools(document))
            val before = history.size
            try {
                engine.run(history).collect { event ->
                    when (event) {
                        is ChatEvent.Text -> streamedText += event.delta
                        is ChatEvent.ToolStarted -> streamedTools += "调用 ${event.call.name}"
                        is ChatEvent.ToolFinished -> streamedTools += "完成 ${event.call.name}（${event.output.take(40)}）"
                        is ChatEvent.Error -> error = event.message
                        else -> Unit
                    }
                }
            } finally {
                streaming = false
                for (message in history.drop(before)) {
                    store.append(
                        docId,
                        conversation.id,
                        StoredMessage(
                            id = newUuid(),
                            timestamp = currentTimeMillis(),
                            role = message.role,
                            content = message.content,
                            toolCalls = message.toolCalls,
                            toolCallId = message.toolCallId,
                            name = message.name,
                        ),
                    )
                }
                if (streamedText.isNotEmpty()) {
                    messages += UiMessage(
                        role = "assistant",
                        text = streamedText,
                        tools = streamedTools.toList(),
                    )
                }
                streamedText = ""
                streamedTools.clear()
                conversations = store.list(docId)
            }
        }
    }
}
