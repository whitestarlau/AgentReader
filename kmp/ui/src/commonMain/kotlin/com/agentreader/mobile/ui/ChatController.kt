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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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
 *
 * Nothing here reads the disk on the thread that composes the panel. A book's transcript is a JSONL
 * file that grows with every answer — this machine's largest is 332 KB / 4 turns — and folding it is
 * real work; doing it inline is what made the panel appear a beat after the tap instead of on it.
 * The controller therefore loads behind a [loading] flag, and the reader starts that load as soon as
 * the book opens, so the panel usually has its transcript before anyone asks for it.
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

    /** Serialises the store's read-modify-write cycles now that they run off the main thread. */
    private val storeLock = Mutex()

    /** True until the conversation index has been read. */
    var indexLoading by mutableStateOf(true)
        private set

    /** True while one conversation's transcript is being read. */
    var transcriptLoading by mutableStateOf(false)
        private set

    /**
     * True while a conversation is being created or replaced. A question asked in that window has no
     * conversation of its own yet — sending it would put it in the one being left behind — so it
     * waits in [queuedQuestion] like one asked before the first load finished.
     */
    private var switching by mutableStateOf(false)

    /**
     * True when the panel has nothing to draw yet. The panel shows a spinner for this rather than an
     * empty transcript, so a slow load never looks like a tap that did nothing.
     */
    val loading: Boolean get() = switching || indexLoading || (transcriptLoading && messages.isEmpty())

    var conversations by mutableStateOf<List<ConversationMeta>>(emptyList())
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

    private var indexJob: Job? = null
    private var transcriptJob: Job? = null
    private var annotationsJob: Job? = null

    /** A conversation asked for before the index finished reading (`library → 对话 → 打开`). */
    private var requestedConversationId: String? = null

    /**
     * A question asked before the transcript finished loading — the selection menu's 解释/翻译 can do
     * that on the frame a book opens. It is sent as soon as the panel has a conversation to send it in.
     */
    private var queuedQuestion: String? = null

    /** Annotations for the `@` menu, read once in the background instead of on every keystroke. */
    private var annotations: List<Annotation> = emptyList()

    init {
        load()
    }

    /**
     * Reads the conversation index (and creates the book's first conversation if it has none), then
     * opens the newest one. Safe to call again; a newer call wins.
     */
    fun load() {
        indexJob?.cancel()
        indexLoading = true
        indexJob = scope.launch {
            val listed = withContext(Dispatchers.Default) {
                storeLock.withLock {
                    val existing = store.list(docId)
                    if (existing.isNotEmpty()) {
                        existing
                    } else {
                        // A chat panel with no conversation cannot send anything, and creating one
                        // later would put a write on the frame of the first send instead.
                        runCatching { store.create(docId, DEFAULT_CONVERSATION_TITLE) }
                        store.list(docId)
                    }
                }
            }
            conversations = listed
            indexLoading = false
            val requested = requestedConversationId
            requestedConversationId = null
            val target = requested?.let { id -> listed.firstOrNull { it.id == id } }
                ?: listed.firstOrNull()
            if (target != null) {
                select(target)
            } else {
                // A read-only data directory can refuse to create the conversation; the panel then
                // shows the empty state and a send creates one on demand (see [ensureConversation]).
                transcriptLoading = false
            }
        }
    }

    fun select(meta: ConversationMeta) {
        // Streaming into a transcript that is no longer on screen would show the answer in the wrong
        // conversation; switching away simply ends the stream (what already arrived is saved).
        if (streaming) stop()
        transcriptJob?.cancel()
        active = meta
        messages.clear()
        transcriptLoading = true
        transcriptJob = scope.launch {
            val rows = withContext(Dispatchers.Default) {
                storeLock.withLock { store.turns(docId, meta.id) }
            }
            // A newer selection owns the panel now; its own job clears the flag.
            if (active?.id != meta.id) return@launch
            messages.clear()
            for (row in rows) {
                messages += UiMessage(
                    id = row.id,
                    role = row.role,
                    text = row.content,
                    timeline = row.timeline,
                )
            }
            transcriptLoading = false
            preloadAnnotations()
            sendQueuedQuestion()
        }
    }

    /** Opens a conversation chosen elsewhere (the library-wide 对话 tab). */
    fun selectById(id: String) {
        val known = conversations.firstOrNull { it.id == id }
        if (known != null) {
            select(known)
        } else {
            // The index is still loading (the chat tab can open a book and its conversation in one
            // go); remember the choice and apply it when it arrives.
            requestedConversationId = id
        }
    }

    fun newConversation() {
        switching = true
        scope.launch {
            try {
                val created = withContext(Dispatchers.Default) {
                    storeLock.withLock {
                        val meta = store.create(docId, nextConversationTitle(store.list(docId).map { it.title }))
                        meta to store.list(docId)
                    }
                }
                conversations = created.second
                select(created.first)
            } finally {
                // A read-only directory can fail this; the panel must not stay on its spinner.
                switching = false
            }
            sendQueuedQuestion()
        }
    }

    /**
     * "新对话", "新对话 2", … A conversation the user has not named yet still has to be told apart in
     * the switcher, otherwise every row reads 新对话 and picking one is a guess.
     */
    private fun nextConversationTitle(used: List<String>): String {
        if (NEW_CONVERSATION_TITLE !in used) return NEW_CONVERSATION_TITLE
        var index = 2
        while ("$NEW_CONVERSATION_TITLE $index" in used) index++
        return "$NEW_CONVERSATION_TITLE $index"
    }

    /**
     * Names an untouched conversation after its first question, like a chat app does. Runs inside
     * the send coroutine: the rename rewrites `conversations.json`, which the UI thread has no
     * business waiting for.
     */
    private suspend fun autoTitle(conversation: ConversationMeta, firstMessage: String) {
        if (conversation.title.trim() !in ConversationPlaceholderTitles) return
        val title = conversationTitleFrom(firstMessage)
        if (title.isEmpty()) return
        // Naming is cosmetic: a read-only data directory must not turn a normal send into an exception.
        runCatching {
            val listed = withContext(NonCancellable + Dispatchers.Default) {
                storeLock.withLock {
                    store.rename(docId, conversation.id, title)
                    store.list(docId)
                }
            }
            conversations = listed
            active = listed.firstOrNull { it.id == conversation.id } ?: active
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

    /**
     * Chapters/pages/annotations matching [query] (empty query shows a short default list).
     *
     * Called while the user types `@`, so it must not touch the disk: the annotations it lists were
     * read in the background by [preloadAnnotations]. Reading them per keystroke is what made the
     * suggestion row arrive a beat late.
     */
    fun mentionItems(query: String): List<MentionItem> {
        preloadAnnotations()
        val items = ArrayList<MentionItem>()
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

    /** Keeps the `@` menu's annotations warm; a no-op while a read is already in flight. */
    private fun preloadAnnotations() {
        if (annotationsJob?.isActive == true) return
        annotationsJob = scope.launch {
            annotations = withContext(Dispatchers.Default) {
                runCatching { library.annotations(docId) }.getOrDefault(emptyList())
            }
        }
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
        val known = annotations.ifEmpty {
            runCatching { library.annotations(docId) }.getOrDefault(emptyList())
        }
        for (match in Regex("@A([0-9a-fA-F]{8})").findAll(text)) {
            val key = match.groupValues[1]
            val annotation = known.firstOrNull { it.id.startsWith(key) } ?: continue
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

    /**
     * The request this question turns into: the stored history, the document's system prompt and
     * whatever the question quoted. Building it reads the transcript and extracts the current page,
     * so it runs in the send coroutine, not on the tap.
     */
    private fun requestHistory(
        rows: List<ChatMessage>,
        question: String,
        toolBox: ToolBox,
    ): MutableList<ChatMessage> {
        val history = rows.toMutableList()
        val system = buildSystemPrompt(
            title = document.meta.displayTitle(),
            format = document.format,
            pageCount = document.knownPageCount(),
            chapterCount = document.kite.chapterCount,
            currentText = currentText(),
            tools = toolBox.definitions,
        )
        history.add(0, ChatMessage(role = "system", content = system))
        // The question is on screen before it is on disk (see [send]); if the append could not happen
        // — a read-only directory — the model still has to be asked what the user actually asked.
        val last = history.lastOrNull()
        if (last?.role != "user" || last.content != question) {
            history += ChatMessage(role = "user", content = question)
        }
        contextFor(question)?.let { referenced ->
            history.add(1, ChatMessage(role = "system", content = "用户这次引用了以下内容：\n$referenced"))
        }
        return history
    }

    fun renameActive(title: String) {
        val conversation = active ?: return
        val clean = title.trim()
        if (clean.isEmpty()) return
        scope.launch {
            val listed = withContext(Dispatchers.Default) {
                storeLock.withLock {
                    store.rename(docId, conversation.id, clean)
                    store.list(docId)
                }
            }
            conversations = listed
            active = listed.firstOrNull { it.id == conversation.id } ?: active
        }
    }

    fun deleteActive() {
        val conversation = active ?: return
        switching = true
        scope.launch {
            try {
                val listed = withContext(Dispatchers.Default) {
                    storeLock.withLock {
                        store.delete(docId, conversation.id)
                        store.list(docId).ifEmpty {
                            runCatching { store.create(docId, nextConversationTitle(emptyList())) }
                            store.list(docId)
                        }
                    }
                }
                conversations = listed
                listed.firstOrNull()?.let(::select) ?: run { active = null; transcriptLoading = false }
            } finally {
                switching = false
            }
            sendQueuedQuestion()
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        streaming = false
    }

    fun send(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || streaming) return
        if (loading) {
            // Nothing to send it in yet: keep it and send it the moment the transcript is there.
            queuedQuestion = trimmed
            return
        }
        val conversation = active ?: ensureConversation() ?: return
        val config = configProvider()
        if (config == null) {
            // config == null means the address is missing, not the key: say which one.
            error = "还没有填写接口地址：设置 → AI 对话 里选一个提供商即可（改动会自动保存）。"
            needsAiSetup = true
            return
        }
        error = null
        needsAiSetup = false
        val userRow = StoredMessage(
            id = newUuid(),
            timestamp = currentTimeMillis(),
            role = "user",
            content = trimmed,
        )
        // The question shows up on the frame of the tap; everything behind it — the JSONL append, the
        // rename that names the conversation, the history fold and the current page's text (which a
        // PDF has to extract) — happens off the main thread while "…" is already on screen.
        messages += UiMessage(id = userRow.id, role = "user", text = trimmed)
        streaming = true
        streamedText = ""
        streamedTimeline.clear()
        val generation = ++streamGeneration
        job = scope.launch {
            // NonCancellable: pressing 停止 a moment later must not lose the question the user just
            // sent — the bubble is already on screen, so the file has to match it.
            runCatching {
                withContext(NonCancellable + Dispatchers.Default) {
                    storeLock.withLock { store.append(docId, conversation.id, userRow) }
                }
            }
            autoTitle(conversation, trimmed)
            val prepared = runCatching {
                withContext(Dispatchers.Default) {
                    val toolBox = buildTools()
                    // The lock only covers the store read: extracting the current page can be slow on
                    // a PDF and must not hold up an unrelated rename or load.
                    val rows = storeLock.withLock { store.chatMessages(docId, conversation.id) }
                    toolBox to requestHistory(rows, trimmed, toolBox)
                }
            }
            val pair = prepared.getOrNull()
            if (pair == null) {
                val failure = prepared.exceptionOrNull()
                // 停止 (or switching conversations) cancels the job; that is not a send failure.
                if (failure is CancellationException) return@launch
                if (generation == streamGeneration) {
                    error = "这条消息没能发出去：${failure?.message ?: "读取对话失败"}"
                    streaming = false
                }
                return@launch
            }
            val (toolBox, history) = pair
            try {
                // The conversation id doubles as the OpenCode session id, like the Electron build.
                val engine = ChatEngine(createChatProvider(config), config, toolBox, sessionId = conversation.id)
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
                // A cancelled stream still has to save what arrived, so the tail of the turn is
                // NonCancellable: `withContext` would otherwise bail out immediately and lose it.
                // What arrived belongs to the conversation that asked, even if the user has since
                // switched away or started another stream. The turn is one row: answer text plus the
                // thinking/tool log behind it (the desktop app's shape) — the tool loop itself stays
                // in memory and is rebuilt from that log when the next question needs it.
                val answer = streamedText
                val timeline = streamedTimeline.toList()
                if (answer.isNotEmpty() || timeline.isNotEmpty()) {
                    runCatching {
                        withContext(NonCancellable + Dispatchers.Default) {
                            storeLock.withLock {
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
                runCatching {
                    val refreshed = withContext(NonCancellable + Dispatchers.Default) {
                        storeLock.withLock { store.list(docId) }
                    }
                    conversations = refreshed
                }
            }
        }
    }

    private fun sendQueuedQuestion() {
        val queued = queuedQuestion ?: return
        queuedQuestion = null
        send(queued)
    }

    /**
     * A conversation for a book whose index came back empty (a read-only directory refused the one
     * [load] tried to create). Only ever runs on the frame of a send, and only when nothing else
     * could have worked.
     */
    private fun ensureConversation(): ConversationMeta? = runCatching {
        val meta = store.create(docId, nextConversationTitle(conversations.map { it.title }))
        conversations = store.list(docId)
        active = meta
        meta
    }.getOrNull()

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

private const val DEFAULT_CONVERSATION_TITLE = "默认对话"
private const val NEW_CONVERSATION_TITLE = "新对话"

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
