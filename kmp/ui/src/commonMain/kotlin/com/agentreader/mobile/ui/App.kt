package com.agentreader.mobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.agentreader.mobile.ai.AiConfig
import com.agentreader.mobile.ai.WebSearchConfig
import com.agentreader.mobile.engine.Annotation
import com.agentreader.mobile.engine.DocMeta
import com.agentreader.mobile.engine.DocumentEngine
import com.agentreader.mobile.engine.LoadedDocument
import com.agentreader.mobile.engine.OutlineEntry
import io.github.yuroyami.kitepdf.compose.KiteDocLayout
import io.github.yuroyami.kitepdf.compose.KiteDocView
import io.github.yuroyami.kitepdf.compose.KiteDocViewColors
import io.github.yuroyami.kitepdf.compose.KiteZoomSpec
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

private enum class ReaderPanel { None, Toc, Search, Annotations, Display }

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
    /** Phones page one page at a time; a desktop window is better off scrolling. */
    initialLayout: KiteDocLayout = KiteDocLayout.Paged(Orientation.Horizontal),
    /** Menu bar / keyboard bridge; hosts that have neither can leave it null. */
    commands: ReaderCommands? = null,
    /** Called when the user picks a different reading layout, so the host can remember it. */
    onLayoutChanged: ((ReaderLayoutMode) -> Unit)? = null,
    /**
     * Creates the speech engine for read-aloud. Null (the default) hides the feature, which is what
     * hosts without a platform voice want.
     */
    ttsEngineFactory: (() -> com.agentreader.mobile.tts.TtsEngine?)? = null,
    /**
     * Extra engines for hosts that own their own controller-less setup (desktop, iOS): the online
     * voice is added here so the chain sees both the device voice and the network one.
     */
    ttsExtraEngines: (() -> List<com.agentreader.mobile.tts.TtsEngine>)? = null,
    /** Where read-aloud preferences live; null hides the 朗读 settings tab. */
    ttsSettings: com.agentreader.mobile.sync.SettingsFile? = null,
    /** Where the theme and font size live; null hides the 显示 sheet. */
    appearanceSettings: com.agentreader.mobile.sync.SettingsFile? = null,
    /** Reads/writes the online speech key; the host owns the keystore. */
    onlineTtsKeyProvider: (() -> String)? = null,
    onOnlineTtsKeyChange: ((String) -> Unit)? = null,
    /**
     * A read-aloud controller the host owns (it keeps speaking with the screen off). When null the
     * reader builds its own from [ttsEngineFactory].
     */
    readAloudController: com.agentreader.mobile.tts.ReadAloudController? = null,
    /** Called when the reader starts/stops speaking, so the host can start/stop its service. */
    onReadAloudActiveChanged: ((Boolean) -> Unit)? = null,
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
            // Reflowable books are laid out with the user's font size from the very first open.
            LaunchedEffect(appearanceSettings) {
                if (appearanceSettings != null) {
                    val look = ReaderAppearancePreference.read(appearanceSettings)
                    state.typography = DocumentEngine.EpubTypography(
                        fontSize = look.epubFontSize,
                        lineHeightScale = look.lineHeight.toDouble(),
                        fontFamily = look.font.family,
                        textColor = ReaderAppearanceColors.textColor(look.theme),
                    )
                }
            }
            var showSync by remember { mutableStateOf(false) }
            Box(Modifier.fillMaxSize()) {
                val doc = state.opened
                if (showSync && syncController != null && aiSettings != null) {
                    SyncScreen(
                        controller = syncController,
                        ai = aiSettings,
                        readAloudSettings = ttsSettings,
                        onlineTtsKeyProvider = onlineTtsKeyProvider,
                        onOnlineTtsKeyChange = onOnlineTtsKeyChange,
                        onBack = {
                            showSync = false
                            // A sync may have added or removed books; the shelf list is a snapshot.
                            state.refresh()
                        },
                    )
                } else if (doc == null) {
                    ShelfScreen(
                        state = state,
                        onPickFile = onPickFile,
                        hasSettings = syncController != null && aiSettings != null,
                        onOpenSettings = { showSync = true },
                        shelfSettings = appearanceSettings,
                    )
                } else {
                    ReaderScreen(
                        state = state,
                        doc = doc,
                        aiConfig = aiConfig,
                        webSearchConfig = webSearchConfig,
                        saveFile = saveFile,
                        initialLayout = initialLayout,
                        commands = commands,
                        onLayoutChanged = onLayoutChanged,
                        ttsEngineFactory = ttsEngineFactory,
                        ttsExtraEngines = ttsExtraEngines,
                        ttsSettings = ttsSettings,
                        appearanceSettings = appearanceSettings,
                        externalController = readAloudController,
                        onReadAloudActiveChanged = onReadAloudActiveChanged,
                    )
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
    shelfSettings: com.agentreader.mobile.sync.SettingsFile?,
) {
    val scope = rememberCoroutineScope()
    val covers = remember(state.engine) { CoverCache(state.engine, scope) }
    var pendingDelete by remember { mutableStateOf<DocMeta?>(null) }
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(shelfSettings?.let { ShelfPreference.read(it) } ?: ShelfSort.Recent) }
    var sortMenu by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    val visible = remember(state.docs, query, sort) { ShelfList.apply(state.docs, query, sort) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (query.isNotEmpty() || searching) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("搜索书名") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        // Four actions share this bar; a long title would wrap and push them off.
                        Text("AgentReader", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = {
                    if (query.isNotEmpty() || searching) {
                        TextButton(onClick = { searching = false; query = "" }) { Text("取消") }
                    }
                },
                actions = {
                    if (query.isEmpty() && !searching) {
                        TextButton(onClick = { searching = true }) { Text("搜索") }
                    }
                    Box {
                        TextButton(onClick = { sortMenu = true }) { Text("排序") }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            for (option in ShelfSort.entries) {
                                DropdownMenuItem(
                                    // The check mark says which order is active without a second label.
                                    text = { Text(if (option == sort) "✓ ${option.label}" else option.label) },
                                    onClick = {
                                        sortMenu = false
                                        sort = option
                                        shelfSettings?.let { ShelfPreference.write(it, option) }
                                    },
                                )
                            }
                        }
                    }
                    if (hasSettings) TextButton(onClick = onOpenSettings) { Text("设置") }
                    TextButton(onClick = onPickFile) { Text("导入") }
                },
            )
        },
    ) { padding ->
        if (state.docs.isEmpty()) {
            EmptyShelf(Modifier.padding(padding), onPickFile)
        } else if (visible.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
                Text("没有书名包含「$query」的书")
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 128.dp),
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(visible, key = { it.id }) { meta ->
                    val cloudOnly = !state.engine.library.hasOriginal(meta.id)
                    DocCell(
                        meta = meta,
                        cloudOnly = cloudOnly,
                        cover = if (cloudOnly) null else covers.peek(meta.id),
                        onRequestCover = { covers.request(meta.id) },
                        onOpen = { state.open(meta.id) },
                        onDelete = { pendingDelete = meta },
                    )
                }
            }
        }
    }

    pendingDelete?.let { meta ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这本书？") },
            text = { Text("会连同标注、进度与对话一起删除；云端副本下次同步再处理。") },
            confirmButton = {
                TextButton(onClick = {
                    covers.forget(meta.id)
                    state.remove(meta.id)
                    pendingDelete = null
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
        )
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

/** One shelf entry: cover, title, progress. The ⋮ menu holds the destructive action. */
@Composable
private fun DocCell(
    meta: DocMeta,
    cloudOnly: Boolean,
    cover: ImageBitmap?,
    onRequestCover: () -> Unit,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }

    LaunchedEffect(meta.id, cloudOnly) {
        if (!cloudOnly) onRequestCover()
    }

    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(onClick = onOpen),
        ) {
            if (cover != null) {
                Image(
                    bitmap = cover,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Text(
                    text = meta.displayTitle().take(1).ifEmpty { "书" },
                    modifier = Modifier.align(Alignment.Center),
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (cloudOnly) {
                Surface(
                    color = Color(0xCC000000),
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
                    shape = RoundedCornerShape(4.dp),
                ) {
                    Text(
                        "云端",
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                    )
                }
            }
            Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color(0x99000000))
                        .clickable { menu = true }
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                ) {
                    Text(
                        "⋮",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("打开") }, onClick = { menu = false; onOpen() })
                    DropdownMenuItem(text = { Text("删除") }, onClick = { menu = false; onDelete() })
                }
            }
        }
        Text(
            text = meta.displayTitle(),
            modifier = Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = docProgressLabel(meta),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

private fun docProgressLabel(meta: DocMeta): String {
    val progress = when {
        meta.unit == "chapter" && (meta.chapter ?: 0) > 0 -> "第 ${meta.chapter} 章"
        (meta.lastPage ?: 0) > 0 -> {
            val total = meta.numPages?.takeIf { it > 0 }
            if (total != null) "第 ${meta.lastPage} / $total 页" else "第 ${meta.lastPage} 页"
        }
        else -> "未开始"
    }
    return "${meta.ext?.uppercase() ?: "文档"} · $progress"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderScreen(
    state: ReaderAppState,
    doc: LoadedDocument,
    aiConfig: () -> AiConfig?,
    webSearchConfig: () -> WebSearchConfig?,
    saveFile: ((String, String, ByteArray) -> Unit)?,
    initialLayout: KiteDocLayout,
    commands: ReaderCommands?,
    onLayoutChanged: ((ReaderLayoutMode) -> Unit)?,
    ttsEngineFactory: (() -> com.agentreader.mobile.tts.TtsEngine?)?,
    ttsExtraEngines: (() -> List<com.agentreader.mobile.tts.TtsEngine>)?,
    ttsSettings: com.agentreader.mobile.sync.SettingsFile?,
    appearanceSettings: com.agentreader.mobile.sync.SettingsFile?,
    externalController: com.agentreader.mobile.tts.ReadAloudController?,
    onReadAloudActiveChanged: ((Boolean) -> Unit)?,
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
    var menuOpen by remember { mutableStateOf(false) }
    var layout by remember(doc.meta.id) { mutableStateOf(initialLayout) }
    var appearance by remember { mutableStateOf(appearanceSettings?.let { ReaderAppearancePreference.read(it) } ?: ReaderAppearance()) }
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

    DisposableEffect(commands, doc.meta.id) {
        commands?.attach(
            layout = layout.toMode(),
            onPanel = { kind ->
                panel = when (kind) {
                    ReaderPanelKind.Toc -> ReaderPanel.Toc
                    ReaderPanelKind.Search -> ReaderPanel.Search
                    ReaderPanelKind.Annotations -> ReaderPanel.Annotations
                    ReaderPanelKind.Rect -> ReaderPanel.None
                }
                rectMode = kind == ReaderPanelKind.Rect
            },
            onLayout = { mode -> layout = mode.toKiteLayout() },
            onPage = { delta -> scope.launch { stepPages(view, delta) } },
            onChat = { showChat = true },
            onEscape = {
                when {
                    showChat -> showChat = false
                    rectMode -> rectMode = false
                    panel != ReaderPanel.None -> panel = ReaderPanel.None
                    else -> Unit
                }
            },
        )
        onDispose { commands?.detach() }
    }

    LaunchedEffect(commands, layout) {
        commands?.reportLayout(layout.toMode())
    }

    LaunchedEffect(layout) {
        onLayoutChanged?.invoke(layout.toMode())
    }

    LaunchedEffect(commands, panel, rectMode, showChat) {
        commands?.reportOverlay(panel != ReaderPanel.None || rectMode || showChat)
    }

    // Read-aloud: one engine, sentence-by-sentence, following the page as it advances.
    val ttsController = remember(doc.meta.id, externalController) {
        externalController?.also { controller ->
            // The host's controller outlives this screen, so it is re-pointed at the open book.
            controller.textProvider = { doc.text(view.currentLocation) }
            controller.onRequestNextPage = {
                val before = view.currentPage
                stepPages(view, 1)
                delay(700)
                view.currentPage != before
            }
            ttsSettings?.let {
                controller.rate = ReadAloudPreference.rate(it)
            }
        } ?: (ttsEngineFactory?.invoke()?.let { listOf(it) + (ttsExtraEngines?.invoke() ?: emptyList()) })?.let { engines ->
            com.agentreader.mobile.tts.ReadAloudController(
                scope = scope,
                chain = com.agentreader.mobile.tts.TtsChain(
                    engines = engines,
                    mode = ttsSettings?.let { ReadAloudPreference.mode(it) }
                        ?: com.agentreader.mobile.tts.TtsEngineMode.Auto,
                ),
                rate = ttsSettings?.let { ReadAloudPreference.rate(it) } ?: 1f,
                textProvider = { doc.text(view.currentLocation) },
                onRequestNextPage = {
                    val before = view.currentPage
                    stepPages(view, 1)
                    delay(700) // let the page render before the next sentence starts
                    view.currentPage != before
                },
            )
        }
    }
    DisposableEffect(ttsController) {
        onDispose {
            // Only the controller we created ourselves may be closed here; the host's outlives us.
            if (externalController == null) ttsController?.close() else ttsController?.stop()
        }
    }

    LaunchedEffect(ttsController) {
        ttsController?.onStatusChanged = { status ->
            onReadAloudActiveChanged?.invoke(status.state != com.agentreader.mobile.tts.ReadAloudState.Idle)
        }
    }

    // Saved annotations plus the sentence being spoken: rebuilt whenever either changes.
    LaunchedEffect(annotations.toList(), ttsController?.status?.index, ttsController?.status?.start) {
        val saved = annotations.mapNotNull { doc.toKiteHighlight(it) }
        val status = ttsController?.status
        val spoken = if (status != null && status.state != com.agentreader.mobile.tts.ReadAloudState.Idle) {
            doc.spokenHighlight(view.currentLocation, status.start, status.end)
        } else {
            null
        }
        view.highlights = if (spoken == null) saved else saved + spoken
    }

    // Starting to read scrolls to the sentence, so the voice never runs ahead of the screen.
    LaunchedEffect(ttsController?.status?.start) {
        val status = ttsController?.status ?: return@LaunchedEffect
        if (status.state == com.agentreader.mobile.tts.ReadAloudState.Idle) return@LaunchedEffect
        delay(150)
        view.scrollTo(view.currentLocation)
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
                    if (rectMode) {
                        TextButton(onClick = { rectMode = false }) { Text("退出框选") }
                    }
                    TextButton(onClick = { showChat = true }) { Text("对话") }
                    Box {
                        TextButton(onClick = { menuOpen = true }) { Text("⋮") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("目录") },
                                onClick = { menuOpen = false; rectMode = false; panel = ReaderPanel.Toc },
                            )
                            DropdownMenuItem(
                                text = { Text("搜索全文") },
                                onClick = { menuOpen = false; rectMode = false; panel = ReaderPanel.Search },
                            )
                            DropdownMenuItem(
                                text = { Text("标注列表") },
                                onClick = { menuOpen = false; rectMode = false; panel = ReaderPanel.Annotations },
                            )
                            DropdownMenuItem(
                                text = { Text(if (rectMode) "退出框选" else "矩形框选") },
                                onClick = { menuOpen = false; panel = ReaderPanel.None; rectMode = !rectMode },
                            )
                            if (ttsController != null) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (ttsController.status.state == com.agentreader.mobile.tts.ReadAloudState.Idle) {
                                                "朗读这一页"
                                            } else {
                                                "停止朗读"
                                            },
                                        )
                                    },
                                    onClick = {
                                        menuOpen = false
                                        if (ttsController.status.state == com.agentreader.mobile.tts.ReadAloudState.Idle) {
                                            ttsController.start()
                                        } else {
                                            ttsController.stop()
                                        }
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("显示…") },
                                onClick = { menuOpen = false; panel = ReaderPanel.Display },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("放大") },
                                onClick = { menuOpen = false; scope.launch { zoomBy(view, 1.25f) } },
                            )
                            DropdownMenuItem(
                                text = { Text("缩小") },
                                onClick = { menuOpen = false; scope.launch { zoomBy(view, 0.8f) } },
                            )
                            DropdownMenuItem(
                                text = {
                                    val percent = (view.zoom * 100).toInt()
                                    Text(if (percent == 100) "重置缩放" else "重置缩放（$percent%）")
                                },
                                onClick = { menuOpen = false; scope.launch { view.resetZoom() } },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("单页翻页") },
                                onClick = {
                                    menuOpen = false
                                    layout = KiteDocLayout.Paged(Orientation.Horizontal)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("双页对开") },
                                onClick = {
                                    menuOpen = false
                                    layout = KiteDocLayout.Spread(Orientation.Horizontal)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("连续滚动") },
                                onClick = {
                                    menuOpen = false
                                    layout = KiteDocLayout.Continuous(Orientation.Vertical)
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            val readStatus = ttsController?.status
            // Shown while speaking, and also when it failed: a silent bar would look like a dead button.
            if (readStatus != null &&
                (readStatus.state != com.agentreader.mobile.tts.ReadAloudState.Idle || readStatus.error != null)
            ) {
                ReadAloudBar(
                    status = readStatus,
                    onPause = { ttsController.pause() },
                    onResume = { ttsController.start() },
                    onStop = { ttsController.stop() },
                    onRestart = { ttsController.restart() },
                    onPreviousSentence = { ttsController.previousSentence() },
                    onNextSentence = { ttsController.nextSentence() },
                )
            }
            Box(Modifier.fillMaxSize()) {
            KiteDocView(
                state = view,
                modifier = Modifier.fillMaxSize(),
                layout = layout,
                zoomSpec = KiteZoomSpec(
                    pinchEnabled = true,
                    doubleTapEnabled = true,
                    panEnabled = true,
                    minZoom = 0.5f,
                    maxZoom = 6f,
                    doubleTapZoom = 2f,
                ),
                colors = KiteDocViewColors(
                    pageBackground = Color(ReaderAppearanceColors.pageBackground(appearance.theme)),
                    viewportBackground = Color(ReaderAppearanceColors.viewportBackground(appearance.theme)),
                    // Reflow and fixed layout both take the theme: for a PDF the viewer recolours
                    // the rendered page, so night mode is a dark *page*, not a white page in a
                    // dark frame.
                    theme = appearance.theme.kite,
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
    }

    when (panel) {
        ReaderPanel.Toc -> TocSheet(
            entries = remember(doc.meta.id) { doc.outline() },
            currentIndex = currentOutlineIndex(
                entries = remember(doc.meta.id) { doc.outline() },
                chapter = if (doc.isEpub) view.currentLocation.chapter else null,
                page = if (doc.isEpub) null else view.currentPage + 1,
            ),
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

        ReaderPanel.Display -> DisplaySheet(
            appearance = appearance,
            isReflowable = doc.isEpub,
            onChange = { next ->
                appearance = next
                appearanceSettings?.let { ReaderAppearancePreference.write(it, next) }
                state.typography = DocumentEngine.EpubTypography(
                    fontSize = next.epubFontSize,
                    lineHeightScale = next.lineHeight.toDouble(),
                    fontFamily = next.font.family,
                    textColor = ReaderAppearanceColors.textColor(next.theme),
                    backgroundColor = null,
                )
                // A reflow change is a new layout: reopen at the saved position.
                if (doc.isEpub) state.reopen()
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

/**
 * Zooms in or out by [factor], clamped to the viewer's own range.
 *
 * Pinch works too (`KiteZoomSpec`), but a phone one-handed in a bus needs buttons: pinch needs two
 * hands and loses the reading position.
 */
private suspend fun zoomBy(view: KiteDocViewState, factor: Float) {
    val range = view.zoomRange
    val target = (view.zoom * factor).coerceIn(range.start, range.endInclusive)
    view.setZoom(target)
}

/** Moves [delta] pages from the current one, clamped to the document. */
private suspend fun stepPages(view: KiteDocViewState, delta: Int) {
    val total = view.knownPageCount
    val target = (view.currentPage + delta).coerceIn(0, (total - 1).coerceAtLeast(0))
    view.scrollToPage(target)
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
    val percent = (view.zoom * 100).toInt()
    val zoom = if (percent == 100) "" else " · $percent%"
    return if (view.isComplete) "$page / $total$zoom" else "$page / ~$total$zoom"
}
