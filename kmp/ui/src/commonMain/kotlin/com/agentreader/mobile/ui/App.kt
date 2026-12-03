package com.agentreader.mobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.agentreader.mobile.ai.AiConfig
import com.agentreader.mobile.ai.WebSearchConfig
import com.agentreader.mobile.engine.Annotation
import com.agentreader.mobile.engine.DocMeta
import com.agentreader.mobile.engine.LoadedDocument
import com.agentreader.mobile.engine.OutlineEntry
import io.github.yuroyami.kitepdf.compose.KiteDocLayout
import io.github.yuroyami.kitepdf.compose.KiteDocView
import io.github.yuroyami.kitepdf.compose.KiteDocViewColors
import io.github.yuroyami.kitepdf.compose.KiteDocViewState
import io.github.yuroyami.kitepdf.compose.KitePageHit
import io.github.yuroyami.kitepdf.compose.KiteSelectionMenu
import io.github.yuroyami.kitepdf.compose.KiteSelectionMenuItem
import io.github.yuroyami.kitepdf.compose.rememberKiteDocViewState
import io.github.yuroyami.kitepdf.core.KiteBookmark
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private val ShellBackground = Color(0xFF1E1E1E)

private enum class ReaderPanel { None, Toc, Search, Annotations }

/**
 * The whole app: a shelf, and a reader that shows one document. The host only provides
 * the file picker, so the same composable runs on Android and iOS.
 */
@Composable
fun AgentReaderApp(
    state: ReaderAppState,
    onPickFile: () -> Unit,
    syncController: SyncController? = null,
    aiSettings: AiSettingsController? = null,
    aiConfig: () -> AiConfig? = { null },
    webSearchConfig: () -> WebSearchConfig? = { null },
    saveFile: ((String, String, ByteArray) -> Unit)? = null,
) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = ShellBackground,
            surface = Color(0xFF252526),
            primary = Color(0xFF4FA3E3),
        ),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            LaunchedEffect(state, syncController) {
                state.downloader = syncController?.let { controller -> { id -> controller.downloadOriginal(id) } }
            }
            var showSync by remember { mutableStateOf(false) }
            Box(Modifier.fillMaxSize()) {
                val doc = state.opened
                if (showSync && syncController != null && aiSettings != null) {
                    SyncScreen(controller = syncController, ai = aiSettings, onBack = { showSync = false })
                } else if (doc == null) {
                    ShelfScreen(
                        state = state,
                        onPickFile = onPickFile,
                        hasSettings = syncController != null && aiSettings != null,
                        onOpenSettings = { showSync = true },
                    )
                } else {
                    ReaderScreen(state, doc, aiConfig, webSearchConfig, saveFile)
                }
                if (state.busy) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                state.error?.let { message ->
                    Surface(
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ) {
                        Text(message, modifier = Modifier.padding(12.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShelfScreen(
    state: ReaderAppState,
    onPickFile: () -> Unit,
    hasSettings: Boolean,
    onOpenSettings: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AgentReader") },
                actions = {
                    if (hasSettings) TextButton(onClick = onOpenSettings) { Text("设置") }
                    TextButton(onClick = onPickFile) { Text("导入") }
                },
            )
        },
    ) { padding ->
        if (state.docs.isEmpty()) {
            EmptyShelf(Modifier.padding(padding), onPickFile)
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                items(state.docs, key = { it.id }) { meta ->
                    DocRow(
                        meta = meta,
                        cloudOnly = !state.engine.library.hasOriginal(meta.id),
                        onOpen = { state.open(meta.id) },
                        onDelete = { state.remove(meta.id) },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun EmptyShelf(modifier: Modifier, onPickFile: () -> Unit) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("书架还是空的", style = MaterialTheme.typography.titleLarge)
        Text(
            "导入 PDF 或 EPUB，标注与进度会和桌面版共用同一份书库。",
            modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
        Button(onClick = onPickFile) { Text("导入文档") }
    }
}

@Composable
private fun DocRow(meta: DocMeta, cloudOnly: Boolean, onOpen: () -> Unit, onDelete: () -> Unit) {
    val progress = when {
        meta.unit == "chapter" && meta.chapter != null && meta.chapter!! > 0 -> "第 ${meta.chapter} 章"
        meta.lastPage != null && meta.lastPage!! > 0 -> {
            val total = meta.numPages?.takeIf { it > 0 }
            if (total != null) "第 ${meta.lastPage} / $total 页" else "第 ${meta.lastPage} 页"
        }
        else -> "未开始"
    }
    ListItem(
        headlineContent = {
            Text(meta.displayTitle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        supportingContent = {
            Text(
                (if (cloudOnly) "云端原书 · 点开时下载 · " else "") +
                    "${meta.ext?.uppercase() ?: "文档"} · $progress",
                maxLines = 1,
            )
        },
        trailingContent = {
            TextButton(onClick = onDelete) { Text("删除") }
        },
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderScreen(
    state: ReaderAppState,
    doc: LoadedDocument,
    aiConfig: () -> AiConfig?,
    webSearchConfig: () -> WebSearchConfig?,
    saveFile: ((String, String, ByteArray) -> Unit)?,
) {
    val initial = remember(doc.meta.id) { reopenBookmark(state.engine, doc.meta, doc.isEpub) }
    val view = rememberKiteDocViewState(doc.kite, initial)
    val scope = rememberCoroutineScope()
    val annotations = remember(doc.meta.id) {
        mutableStateListOf<Annotation>().apply {
            addAll(
                runCatching { state.engine.library.annotations(doc.meta.id) }
                    .getOrDefault(emptyList()),
            )
        }
    }
    var panel by remember { mutableStateOf(ReaderPanel.None) }
    var rectMode by remember { mutableStateOf(false) }
    var showChat by remember { mutableStateOf(false) }
    var quoteForChat by remember { mutableStateOf<String?>(null) }
    val chatController = remember(doc.meta.id) {
        ChatController(
            library = state.engine.library,
            document = doc,
            configProvider = aiConfig,
            scope = scope,
            currentText = { doc.text(view.currentLocation) },
            webSearchConfig = webSearchConfig,
        )
    }

    LaunchedEffect(annotations.toList()) {
        view.highlights = annotations.mapNotNull { doc.toKiteHighlight(it) }
    }

    LaunchedEffect(doc.meta.id) {
        snapshotFlow { view.isScrollInProgress }.collectLatest { scrolling ->
            if (!scrolling) {
                delay(600)
                state.saveProgress(doc, view.currentBookmark())
            }
        }
    }

    if (showChat) {
        ChatScreen(
            controller = chatController,
            onBack = { showChat = false },
            initialDraft = quoteForChat,
            onDraftConsumed = { quoteForChat = null },
            onExport = { file -> saveFile?.invoke(file.name, file.mimeType, file.bytes) },
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            doc.meta.displayTitle(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(pageLabel(view, doc), style = MaterialTheme.typography.labelSmall)
                    }
                },
                navigationIcon = {
                    TextButton(onClick = { state.backToShelf() }) { Text("返回") }
                },
                actions = {
                    TextButton(onClick = { rectMode = false; panel = ReaderPanel.Toc }) {
                        Text("目录")
                    }
                    TextButton(onClick = { rectMode = false; panel = ReaderPanel.Search }) {
                        Text("搜索")
                    }
                    TextButton(onClick = { rectMode = false; panel = ReaderPanel.Annotations }) {
                        Text("标注")
                    }
                    TextButton(onClick = { panel = ReaderPanel.None; rectMode = !rectMode }) {
                        Text(if (rectMode) "退出框选" else "框选")
                    }
                    TextButton(onClick = { showChat = true }) { Text("对话") }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            KiteDocView(
                state = view,
                modifier = Modifier.fillMaxSize(),
                layout = KiteDocLayout.Paged(Orientation.Horizontal),
                colors = KiteDocViewColors(
                    pageBackground = Color.White,
                    viewportBackground = Color(0xFF1A1A1A),
                ),
                userScrollEnabled = !rectMode,
                selectionEnabled = !rectMode,
                overlay = { overlayState ->
                    KiteSelectionMenu(
                        state = overlayState,
                        items = listOf(
                            KiteSelectionMenuItem("引用到对话") { selection ->
                                quoteForChat = selection.text
                                showChat = true
                            },
                        ),
                        highlightColors = listOf(defaultHighlightColor()),
                        onHighlightColorPicked = { selection, _ ->
                            addHighlight(doc, state.engine, annotations, view, selection)
                        },
                    )
                },
            )
            if (rectMode) {
                RectSelectionOverlay(view) { start, end ->
                    rectMode = false
                    addRectAnnotation(doc, state.engine, annotations, view, start, end)
                }
                Surface(
                    color = Color(0xCC000000),
                    modifier = Modifier.align(Alignment.TopCenter).padding(12.dp),
                ) {
                    Text(
                        "拖动框选区域，松手生成标注",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }

    when (panel) {
        ReaderPanel.Toc -> TocSheet(
            entries = remember(doc.meta.id) { doc.outline() },
            onPick = { entry ->
                panel = ReaderPanel.None
                scope.launch { scrollToOutline(view, entry) }
            },
            onDismiss = { panel = ReaderPanel.None },
        )

        ReaderPanel.Search -> SearchSheet(
            document = doc,
            onPick = { hit, all ->
                panel = ReaderPanel.None
                view.searchHighlights = all.mapNotNull { it.toKiteSearchHit() }
                hit.toKiteSearchHit()?.location?.let { location ->
                    scope.launch { view.scrollTo(location) }
                }
            },
            onDismiss = { panel = ReaderPanel.None },
        )

        ReaderPanel.Annotations -> AnnotationsSheet(
            annotations = annotations.toList(),
            onPick = { annotation ->
                panel = ReaderPanel.None
                annotation.toLocation(doc)?.let { location ->
                    scope.launch { view.scrollTo(location) }
                }
            },
            onDelete = { annotation ->
                annotations.remove(annotation)
                state.engine.library.saveAnnotations(doc.meta.id, annotations.toList())
                view.highlights = annotations.mapNotNull { doc.toKiteHighlight(it) }
            },
            onDismiss = { panel = ReaderPanel.None },
        )

        ReaderPanel.None -> Unit
    }
}

/**
 * A transparent layer that turns a drag into a rectangle. The viewer is told not to scroll or
 * select while it is up, so every gesture here belongs to the selection.
 */
@Composable
private fun RectSelectionOverlay(
    view: KiteDocViewState,
    onDone: (KitePageHit, KitePageHit) -> Unit,
) {
    var start by remember { mutableStateOf<Offset?>(null) }
    var current by remember { mutableStateOf<Offset?>(null) }

    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            detectDragGestures(
                onDragStart = { offset ->
                    start = offset
                    current = offset
                },
                onDrag = { change, _ -> current = change.position },
                onDragEnd = {
                    val from = start
                    val to = current
                    start = null
                    current = null
                    if (from != null && to != null) {
                        val hitStart = view.hitTestDisplay(from)
                        val hitEnd = view.hitTestDisplay(to)
                        if (hitStart != null && hitEnd != null) onDone(hitStart, hitEnd)
                    }
                },
                onDragCancel = {
                    start = null
                    current = null
                },
            )
        },
    ) {
        val from = start
        val to = current
        if (from != null && to != null) {
            Canvas(Modifier.fillMaxSize()) {
                val left = min(from.x, to.x)
                val top = min(from.y, to.y)
                val size = Size(abs(to.x - from.x), abs(to.y - from.y))
                drawRect(
                    color = Color(0x33FFEB3B),
                    topLeft = Offset(left, top),
                    size = size,
                )
                drawRect(
                    color = Color(0xFFFF9800),
                    topLeft = Offset(left, top),
                    size = size,
                    style = Stroke(width = 2f),
                )
            }
        }
    }
}

private suspend fun scrollToOutline(view: KiteDocViewState, entry: OutlineEntry) {
    val chapter = entry.chapter
    val bookmark = if (chapter != null) {
        KiteBookmark.Flow(chapter, entry.charOffset ?: 0)
    } else {
        KiteBookmark.Page(((entry.page ?: 1) - 1).coerceAtLeast(0))
    }
    view.scrollTo(bookmark)
}

@Composable
private fun pageLabel(view: KiteDocViewState, doc: LoadedDocument): String {
    if (doc.isEpub) {
        val chapter = view.currentLocation.chapter + 1
        return "第 $chapter / ${doc.kite.chapterCount} 章"
    }
    val page = view.currentPage + 1
    val total = view.knownPageCount
    return if (view.isComplete) "$page / $total" else "$page / ~$total"
}
