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
import com.agentreader.mobile.ai.CompositeToolBox
import com.agentreader.mobile.ai.DocTools
import com.agentreader.mobile.ai.ToolBox
import com.agentreader.mobile.ai.WebSearchConfig
import com.agentreader.mobile.ai.WebSearchTool
import com.agentreader.mobile.ai.createSearchBackend
import com.agentreader.mobile.ai.StoredMessage
import com.agentreader.mobile.ai.TimelineItem
import com.agentreader.mobile.ai.buildSystemPrompt
import com.agentreader.mobile.ai.createChatProvider
import com.agentreader.mobile.engine.Annotation
import com.agentreader.mobile.engine.LoadedDocument
import io.github.yuroyami.kitepdf.core.KiteLocation
import com.agentreader.mobile.engine.Library
import com.agentreader.mobile.engine.currentTimeMillis
import com.agentreader.mobile.engine.newUuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** One row in the chat transcript. */
data class UiMessage(
    val id: String,
    val role: String,
    val text: String,
    /** Assistant turns: thinking and tool calls, folded into one collapsed line by the panel. */
    val timeline: List<TimelineItem> = emptyList(),
)

/**
 * Chat for one document: conversations on disk (the desktop app's shape), streaming into the
 * transcript, and the tool loop from `:ai`.
 */
class ChatController(
    private val library: Library,
    private val document: LoadedDocument,
    /** Read on every send, so a settings change applies to the next message. */
    private val configProvider: () -> AiConfig?,
    private val scope: CoroutineScope,
    private val currentText: () -> String?,
    private val webSearchConfig: () -> WebSearchConfig? = { null },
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

    /** The work log of the answer being streamed, updated in place as thinking and tools arrive. */
    val streamedTimeline = mutableStateListOf<TimelineItem>()
    var error by mutableStateOf<String?>(null)
        private set

    /** True when the last failure was "not configured yet", so the panel can offer a shortcut. */
    var needsAiSetup by mutableStateOf(false)
        private set

    private var job: Job? = null

    /** Bumped on every send: a cancelled stream must not clear the state of a newer one. */
    private var streamGeneration = 0

    init {
        val existing = conversations.firstOrNull()
        if (existing != null) {
            select(existing)
        } else {
            select(store.create(docId, "默认对话").also { conversations = store.list(docId) })
        }
    }

    fun select(meta: ConversationMeta) {
        // Streaming into a transcript that is no longer on screen would show the answer in the wrong
        // conversation; switching away simply ends the stream (what already arrived is saved).
        if (streaming) stop()
        active = meta
        messages.clear()
        for (row in store.turns(docId, meta.id)) {
            messages += UiMessage(id = row.id, role = row.role, text = row.content, timeline = row.timeline)
        }
    }

    /** Opens a conversation chosen elsewhere (the library-wide 对话 tab). */
    fun selectById(id: String) {
        conversations = store.list(docId)
        conversations.firstOrNull { it.id == id }?.let(::select)
    }

    fun newConversation() {
        val meta = store.create(docId, nextConversationTitle())
        conversations = store.list(docId)
        select(meta)
    }

    /**
     * "新对话", "新对话 2", … A conversation the user has not named yet still has to be told apart in
     * the switcher, otherwise every row reads 新对话 and picking one is a guess.
     */
    private fun nextConversationTitle(): String {
        val used = store.list(docId).map { it.title }
        if ("新对话" !in used) return "新对话"
        var index = 2
        while ("新对话 $index" in used) index++
        return "新对话 $index"
    }

    /** Names an untouched conversation after its first question, like a chat app does. */
    private fun autoTitle(conversation: ConversationMeta, firstMessage: String) {
        if (conversation.title.trim() !in ConversationPlaceholderTitles) return
        val title = conversationTitleFrom(firstMessage)
        if (title.isEmpty()) return
        // Naming is cosmetic: a read-only data directory must not turn a normal send into an exception.
        runCatching {
            store.rename(docId, conversation.id, title)
            conversations = store.list(docId)
            active = conversations.firstOrNull { it.id == conversation.id } ?: active
        }
    }

    /** A file ready to hand to the platform saver. */
    data class ExportedFile(val name: String, val mimeType: String, val bytes: ByteArray)

    fun export(format: ChatExportFormat): ExportedFile? {
        val conversation = active ?: return null
        val rows = store.turns(docId, conversation.id)
        if (rows.isEmpty()) return null
        val title = conversation.title.ifEmpty { "对话" }
        val text = ChatExporter.export(document.meta.displayTitle(), title, rows, format)
        val name = sanitizeFileName("${document.meta.displayTitle()}-$title") + "." + format.extension
        return ExportedFile(name, format.mimeType, text.encodeToByteArray())
    }

    private fun sanitizeFileName(name: String): String =
        name.map { c -> if (c in "\\/:*?\"<>|") '_' else c }.joinToString("").take(80)

    /** One @-mention the input can insert. */
    data class MentionItem(val token: String, val label: String)

    /** Chapters/pages/annotations matching [query] (empty query shows a short default list). */
    fun mentionItems(query: String): List<MentionItem> {
        val items = ArrayList<MentionItem>()
        val annotations = runCatching { library.annotations(docId) }.getOrDefault(emptyList<Annotation>())
        for (annotation in annotations.take(20)) {
            val snippet = annotation.text?.take(14)?.replace("\n", " ") ?: "标注"
            items += MentionItem("@A${annotation.id.take(8)}", "标注 P${annotation.page} $snippet")
        }
        if (document.isPdf) {
            val pages = (1..document.knownPageCount().coerceAtMost(60))
            for (page in pages) items += MentionItem("@P$page", "第 $page 页")
        } else {
            val chapters = (1..document.kite.chapterCount.coerceAtMost(60))
            for (chapter in chapters) items += MentionItem("@C$chapter", "第 $chapter 章")
        }
        val needle = query.trim().lowercase()
        val filtered = if (needle.isEmpty()) items else items.filter {
            it.label.lowercase().contains(needle) || it.token.lowercase().contains(needle)
        }
        return filtered.take(12)
    }

    /** Expands `@P12`, `@C3` and `@Aabc12345` in [text] into the content they point at. */
    fun contextFor(text: String): String? {
        val blocks = ArrayList<String>()
        for (match in Regex("@P(\\d+)").findAll(text)) {
            if (!document.isPdf) continue
            val page = match.groupValues[1].toIntOrNull() ?: continue
            val body = document.text(KiteLocation(0, (page - 1).coerceAtLeast(0)))
            if (body.isNotBlank()) blocks += "【第 $page 页】\n" + body.take(600)
        }
        for (match in Regex("@C(\\d+)").findAll(text)) {
            val chapter = match.groupValues[1].toIntOrNull() ?: continue
            val body = document.text(KiteLocation((chapter - 1).coerceAtLeast(0), 0))
            if (body.isNotBlank()) blocks += "【第 $chapter 章】\n" + body.take(600)
        }
        val annotations = runCatching { library.annotations(docId) }.getOrDefault(emptyList<Annotation>())
        for (match in Regex("@A([0-9a-fA-F]{8})").findAll(text)) {
            val key = match.groupValues[1]
            val annotation = annotations.firstOrNull { it.id.startsWith(key) } ?: continue
            val body = annotation.text.orEmpty()
            if (body.isNotBlank()) blocks += "【第 ${annotation.page} 页标注】\n" + body.take(600)
        }
        return blocks.takeIf { it.isNotEmpty() }?.joinToString("\n\n")
    }

    private fun buildTools(): ToolBox {
        val parts = mutableListOf<ToolBox>(DocTools(document))
        val searchConfig = webSearchConfig()
        if (searchConfig != null) {
            createSearchBackend(searchConfig)?.let { parts += WebSearchTool(it, searchConfig.maxResults) }
        }
        return CompositeToolBox(parts)
    }

    fun renameActive(title: String) {
        val conversation = active ?: return
        val clean = title.trim()
        if (clean.isEmpty()) return
        store.rename(docId, conversation.id, clean)
        conversations = store.list(docId)
        active = conversations.firstOrNull { it.id == conversation.id } ?: active
    }

    fun deleteActive() {
        val conversation = active ?: return
        store.delete(docId, conversation.id)
        conversations = store.list(docId)
        val next = conversations.firstOrNull()
            ?: store.create(docId, nextConversationTitle()).also { conversations = store.list(docId) }
        select(next)
    }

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
            // config == null means the address is missing, not the key: say which one.
            error = "还没有填写接口地址：设置 → AI 对话 里选一个提供商即可（改动会自动保存）。"
            needsAiSetup = true
            return
        }
        error = null
        needsAiSetup = false
        val now = currentTimeMillis()
        val userRow = StoredMessage(id = newUuid(), timestamp = now, role = "user", content = trimmed)
        store.append(docId, conversation.id, userRow)
        messages += UiMessage(id = userRow.id, role = "user", text = trimmed)
        autoTitle(conversation, trimmed)

        val history = store.chatMessages(docId, conversation.id).toMutableList()
        val toolBox = buildTools()
        val system = buildSystemPrompt(
            title = document.meta.displayTitle(),
            format = document.format,
            pageCount = document.knownPageCount(),
            chapterCount = document.kite.chapterCount,
            currentText = currentText(),
            tools = toolBox.definitions,
        )
        history.add(0, ChatMessage(role = "system", content = system))
        contextFor(trimmed)?.let { referenced ->
            history.add(1, ChatMessage(role = "system", content = "用户这次引用了以下内容：\n$referenced"))
        }

        streaming = true
        streamedText = ""
        streamedTimeline.clear()
        val generation = ++streamGeneration
        job = scope.launch {
            // The conversation id doubles as the OpenCode session id, like the Electron build.
            val engine = ChatEngine(createChatProvider(config), config, toolBox, sessionId = conversation.id)
            try {
                engine.run(history).collect { event ->
                    // A newer stream (or a switch to another conversation) owns the screen now.
                    if (generation != streamGeneration) return@collect
                    when (event) {
                        is ChatEvent.Text -> streamedText += event.delta
                        is ChatEvent.Reasoning -> appendReasoning(event.delta)
                        is ChatEvent.ToolStarted -> streamedTimeline += TimelineItem.Tool(
                            id = event.call.id,
                            name = event.call.name,
                            args = event.call.arguments,
                            pending = true,
                        )
                        is ChatEvent.ToolFinished -> finishTool(event.call.id, event.output)
                        is ChatEvent.Error -> {
                            error = event.message
                            // "还没有填 API Key" / "不是密钥" are configuration problems, not network
                            // ones — the panel offers a shortcut to the field for those.
                            needsAiSetup = isAiSetupMessage(event.message)
                        }
                        else -> Unit
                    }
                }
            } finally {
                // What arrived belongs to the conversation that asked, even if the user has since
                // switched away or started another stream. The turn is one row: answer text plus the
                // thinking/tool log behind it (the desktop app's shape) — the tool loop itself stays
                // in memory and is rebuilt from that log when the next question needs it.
                val answer = streamedText
                val timeline = streamedTimeline.toList()
                if (answer.isNotEmpty() || timeline.isNotEmpty()) {
                    runCatching {
                        store.append(
                            docId,
                            conversation.id,
                            StoredMessage(
                                id = newUuid(),
                                timestamp = currentTimeMillis(),
                                role = "assistant",
                                content = answer,
                                timeline = timeline,
                            ),
                        )
                    }
                }
                if (generation == streamGeneration) {
                    streaming = false
                    if (active?.id == conversation.id && (answer.isNotEmpty() || timeline.isNotEmpty())) {
                        messages += UiMessage(
                            id = newUuid(),
                            role = "assistant",
                            text = answer,
                            timeline = timeline,
                        )
                    }
                    streamedText = ""
                    streamedTimeline.clear()
                }
                conversations = store.list(docId)
            }
        }
    }

    /** Reasoning arrives in deltas; everything since the last tool call is one burst of thinking. */
    private fun appendReasoning(delta: String) {
        val last = streamedTimeline.lastOrNull()
        if (last is TimelineItem.Reasoning) {
            streamedTimeline[streamedTimeline.lastIndex] = last.copy(content = last.content + delta)
        } else {
            streamedTimeline += TimelineItem.Reasoning(delta)
        }
    }

    private fun finishTool(id: String, output: String) {
        val index = streamedTimeline.indexOfLast { it is TimelineItem.Tool && it.id == id }
        if (index < 0) return
        val tool = streamedTimeline[index] as TimelineItem.Tool
        streamedTimeline[index] = tool.copy(result = output, pending = false)
    }
}

/** Titles that mean "the user has not named this conversation yet". */
internal val ConversationPlaceholderTitles = setOf("新对话", "默认对话", "")

/**
 * The opening question turned into a name: first real line, whitespace flattened, cut at 20 chars.
 * A quoted passage is skipped — "【引用原文】" is what the reader inserts, not what the user asked.
 */
internal fun conversationTitleFrom(text: String): String {
    val paragraphs = text.split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotEmpty() }
    // The reader prefills the box with "【引用原文】" + the passage; the user's question comes after
    // it, so with a quote in play the *last* paragraph is the one worth naming the conversation after.
    val quoted = paragraphs.firstOrNull()?.startsWith("【引用原文】") == true
    val candidates = if (quoted) paragraphs.drop(1) else paragraphs
    val paragraph = (if (quoted) candidates.lastOrNull() else candidates.firstOrNull()) ?: return ""
    val clean = paragraph.lineSequence().first().replace(Regex("\\s+"), " ").trim()
    if (clean.isEmpty()) return ""
    return if (clean.length <= 20) clean else clean.take(20).trimEnd() + "…"
}

/**
 * True when a failure means "go configure something", not "the network is unhappy".
 * The chat panel turns this into a 去设置 shortcut instead of a dead-end message.
 */
internal fun isAiSetupMessage(message: String): Boolean =
    message.contains("API Key") ||
        message.contains("接口地址") ||
        message.contains("不是密钥") ||
        message.contains("没有配置")
