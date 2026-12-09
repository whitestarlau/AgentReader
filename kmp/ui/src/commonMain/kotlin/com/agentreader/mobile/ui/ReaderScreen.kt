package com.agentreader.mobile.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agentreader.mobile.ai.AiConfig
import com.agentreader.mobile.ai.WebSearchConfig
import com.agentreader.mobile.engine.Annotation
import com.agentreader.mobile.engine.DocumentEngine
import com.agentreader.mobile.engine.LoadedDocument
import com.agentreader.mobile.engine.OutlineEntry
import io.github.yuroyami.kitepdf.compose.KiteDocLayout
import io.github.yuroyami.kitepdf.compose.KiteDocView
import io.github.yuroyami.kitepdf.compose.KiteDocViewColors
import io.github.yuroyami.kitepdf.compose.KiteDocViewState
import io.github.yuroyami.kitepdf.compose.KitePageHit
import io.github.yuroyami.kitepdf.compose.KiteSelectionMenu
import io.github.yuroyami.kitepdf.compose.KiteSelectionMenuItem
import io.github.yuroyami.kitepdf.compose.KiteZoomSpec
import io.github.yuroyami.kitepdf.compose.rememberKiteDocViewState
import io.github.yuroyami.kitepdf.core.KiteBookmark
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min

/**
 * How long a new reading-area size has to hold before the book is laid out again.
 *
 * Dragging a window edge reports a size every frame, and an EPUB reflow re-parses the book and
 * re-paginates the visible chapter — doing that per frame would make the drag stutter.
 */
private const val REFLOW_SETTLE_MS = 350L

/**
 * How long the floating title bar and tool bar stay up before they get out of the way.
 *
 * They are drawn on top of the page, and the page is now typeset into the whole reading area, so a
 * bar that stays put covers the first and last line for as long as the book is open. Any page turn
 * restarts the countdown, so they do stay while someone is actually using them.
 */
private const val CHROME_IDLE_MS = 4000L

/**
 * A finger that goes down and up within this long is a tap on the page (which shows or hides the
 * bars), rather than a press that started a selection.
 */
private const val CHROME_TAP_MS = 300L

/**
 * Two chrome toggles closer together than this are one tap.
 *
 * A double tap (which the viewer uses for zoom) is two taps by this measure, and flipping the bars
 * twice would leave them exactly where they were.
 */
internal const val CHROME_TAP_DEDUPE_MS = 250L

/** Lets the first report of a tap through and ignores the same finger arriving twice. */
internal class ChromeTapGate(private val windowMs: Long = CHROME_TAP_DEDUPE_MS) {
    private var lastAt: Long? = null

    fun accept(now: Long): Boolean {
        val previous = lastAt
        if (previous != null && now - previous < windowMs) return false
        lastAt = now
        return true
    }
}

/** The panel that may be docked on a tablet or shown as a bottom sheet on a phone. */
enum class ReaderPanel { None, Toc, Search, Annotations, Display, Chat, Player }

@Composable
fun ReaderScreen(
    state: ReaderAppState,
    doc: LoadedDocument,
    appearance: ReaderAppearance,
    onAppearanceChange: (ReaderAppearance) -> Unit,
    aiConfig: () -> AiConfig?,
    webSearchConfig: () -> WebSearchConfig?,
    saveFile: ((String, String, ByteArray) -> Unit)?,
    initialLayout: KiteDocLayout,
    commands: ReaderCommands?,
    onLayoutChanged: ((ReaderLayoutMode) -> Unit)?,
    ttsEngineFactory: (() -> com.agentreader.mobile.tts.TtsEngine?)?,
    ttsExtraEngines: (() -> List<com.agentreader.mobile.tts.TtsEngine>)?,
    ttsSettings: com.agentreader.mobile.sync.SettingsFile?,
    externalController: com.agentreader.mobile.tts.ReadAloudController?,
    onReadAloudActiveChanged: ((Boolean) -> Unit)?,
    /** Jump to 设置 → AI 对话; null hides the shortcut in the chat panel. */
    onOpenAiSettings: (() -> Unit)? = null,
    pendingAnnotationId: String? = null,
    onPendingAnnotationConsumed: () -> Unit = {},
    startWithChat: Boolean = false,
    chatConversationId: String? = null,
    onChatRequestConsumed: () -> Unit = {},
    onChatConversationConsumed: () -> Unit = onChatRequestConsumed,
) {
    val width = LocalArWidth.current
    // A reflow reopens the same book laid out into a new page and leaves the position here; every
    // other open (shelf, font change, restart) takes it from `reading.json`.
    val initial = remember(doc.kite) {
        state.takeRestoreBookmark(doc.meta.id) ?: reopenBookmark(state.engine, doc.meta, doc.isEpub)
    }
    val view = rememberKiteDocViewState(doc.kite, initial)
    // The live position, read by ReaderAppState when the reader leaves *before* the debounced
    // scroll-settle save fires (the common "turn a page, press back" case).
    DisposableEffect(doc, view) {
        state.attachPositionSource(doc) { view.currentBookmark() }
        onDispose {
            // A composition can also go away without backToShelf (for example when a host swaps
            // the screen); flush while the document handle is still open.
            if (state.opened === doc) {
                runCatching { state.saveProgress(doc, view.currentBookmark()) }
            }
            state.detachPositionSource(doc)
        }
    }
    val scope = rememberCoroutineScope()
    val annotations = remember(doc.meta.id) {
        mutableStateListOf<Annotation>().apply {
            addAll(
                runCatching { state.engine.library.annotations(doc.meta.id) }
                    .getOrDefault(emptyList()),
            )
        }
    }
    var panel by remember(doc.meta.id) { mutableStateOf(ReaderPanel.None) }
    var rectMode by remember { mutableStateOf(false) }
    var quoteForChat by remember { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var barsVisible by remember { mutableStateOf(true) }
    var layout by remember(doc.meta.id) { mutableStateOf(initialLayout) }
    var scrubValue by remember(view.currentPage) { mutableStateOf(view.currentPage.toFloat()) }
    /** Size of the area the page is drawn in, measured on the stage itself. */
    var stageSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    // Three columns (280dp left + page + 360dp AI) need about 1180dp; below that the AI column
    // starts closed so the page keeps a readable width — the toolbar can still open it.
    val roomForThreeColumns = LocalArWindowWidth.current >= 1180.dp
    var desktopLeftPanel by remember(doc.meta.id) { mutableStateOf(ReaderPanel.Toc) }
    var desktopLeftOpen by remember(doc.meta.id) { mutableStateOf(true) }
    var desktopChatOpen by remember(doc.meta.id, roomForThreeColumns) {
        mutableStateOf(roomForThreeColumns)
    }

    // Keyed on the document object, not just its id: a reflow replaces the handle, and the chat's
    // "current page" / quote tools must read from the new one rather than from a closed document.
    val chatController = remember(doc.meta.id, doc.kite) {
        ChatController(
            library = state.engine.library,
            document = doc,
            configProvider = aiConfig,
            scope = scope,
            currentText = { doc.text(view.currentLocation) },
            webSearchConfig = webSearchConfig,
        )
    }

    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    /** 解释 / 翻译: ask the document's chat straight away, with the passage quoted. */
    val askAbout: (String) -> Unit = { question ->
        panel = ReaderPanel.Chat
        desktopChatOpen = true
        chatController.send(question)
    }


    DisposableEffect(commands, doc.meta.id, view) {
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
            onChat = { panel = ReaderPanel.Chat },
            onEscape = {
                when {
                    panel != ReaderPanel.None -> panel = ReaderPanel.None
                    rectMode -> rectMode = false
                    !barsVisible -> barsVisible = true
                }
            },
        )
        onDispose { commands?.detach() }
    }

    LaunchedEffect(commands, layout) { commands?.reportLayout(layout.toMode()) }
    // Persist only a real change: opening a book used to rewrite settings.json every time, which on
    // a read-only data directory meant an exception on the UI thread for merely turning a page.
    var persistedLayout by remember(doc.meta.id) { mutableStateOf(initialLayout.toMode()) }
    LaunchedEffect(layout) {
        val mode = layout.toMode()
        if (mode != persistedLayout) {
            persistedLayout = mode
            onLayoutChanged?.invoke(mode)
        }
    }
    LaunchedEffect(commands, panel, rectMode) {
        commands?.reportOverlay(panel != ReaderPanel.None || rectMode)
    }

    // 手机 / 平板的标题栏和底部工具是**浮在页面上**的：页现在按整个阅读区排版，字会一直顶到上下两端，
    // 所以这两条一旦常驻，第一行和最后一行就永远被压在下面。它们必须自己退场 —— 停手 CHROME_IDLE_MS
    // 之后收起，碰一下页面再回来；翻页、开面板、拉菜单期间重新计时，正在用的时候不会抢走。
    LaunchedEffect(barsVisible, panel, menuOpen, rectMode, view.currentPage, width) {
        if (width == ArWidth.Desktop) return@LaunchedEffect
        if (!barsVisible) return@LaunchedEffect
        // A panel, the page menu or rectangle selection owns the screen; the bars stay with them.
        if (panel != ReaderPanel.None || menuOpen || rectMode) return@LaunchedEffect
        delay(CHROME_IDLE_MS)
        barsVisible = false
    }

    // Desktop has two side columns; keep them in sync with menu commands and toolbar actions.
    LaunchedEffect(panel) {
        when (panel) {
            ReaderPanel.None, ReaderPanel.Chat -> Unit
            else -> desktopLeftPanel = panel
        }
        if (panel == ReaderPanel.Chat) desktopChatOpen = true
    }

    LaunchedEffect(doc.meta.id, startWithChat) {
        if (startWithChat) {
            panel = ReaderPanel.Chat
            onChatRequestConsumed()
        }
    }
    LaunchedEffect(doc.meta.id, chatConversationId) {
        val id = chatConversationId ?: return@LaunchedEffect
        chatController.selectById(id)
        onChatConversationConsumed()
    }
    LaunchedEffect(doc.meta.id, view, pendingAnnotationId) {
        val id = pendingAnnotationId ?: return@LaunchedEffect
        annotations.firstOrNull { it.id == id }?.toLocation(doc)?.let { location ->
            delay(220)
            view.scrollTo(location)
        }
        onPendingAnnotationConsumed()
    }

    // Read-aloud: one engine, sentence-by-sentence, following the page as it advances.

    /**
     * Points the read-aloud controller at the document and view on screen.
     *
     * A reflow swaps both, and the controller outlives them (its voice and queue settings should
     * not be rebuilt because a window was resized), so these callbacks are re-attached rather than
     * captured once at construction.
     */
    fun wireReadAloud(controller: com.agentreader.mobile.tts.ReadAloudController) {
        controller.textProvider = { doc.text(view.currentLocation) }
        controller.onRequestNextPage = {
            val before = view.currentPage
            stepPages(view, 1)
            delay(700)
            view.currentPage != before
        }
        // The page text carries its printed page number and running head; the voice should not.
        controller.skipSegment = { segment ->
            doc.isPageFurniture(view.currentLocation, segment.start, segment.end)
        }
    }

    val ttsController = remember(doc.meta.id, externalController) {
        val controller = externalController ?: (ttsEngineFactory?.invoke()
            ?.let { listOf(it) + (ttsExtraEngines?.invoke() ?: emptyList()) })?.let { engines ->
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
                    delay(700)
                    view.currentPage != before
                },
            )
        }
        controller?.also {
            wireReadAloud(it)
            ttsSettings?.let { settings -> it.rate = ReadAloudPreference.rate(settings) }
        }
    }
    DisposableEffect(ttsController) {
        onDispose {
            if (externalController == null) ttsController?.close() else ttsController?.stop()
        }
    }
    LaunchedEffect(ttsController) {
        ttsController?.onStatusChanged = { status ->
            onReadAloudActiveChanged?.invoke(
                status.state != com.agentreader.mobile.tts.ReadAloudState.Idle,
            )
        }
    }

    // A reflow replaced the document; the voice must speak from the new one.
    LaunchedEffect(ttsController, doc.kite, view) {
        ttsController?.let { wireReadAloud(it) }
    }

    LaunchedEffect(view, annotations.toList(), ttsController?.status?.index, ttsController?.status?.start) {
        val saved = annotations.mapNotNull { doc.toKiteHighlight(it) }
        val status = ttsController?.status
        val spoken = if (status != null && status.state != com.agentreader.mobile.tts.ReadAloudState.Idle) {
            doc.spokenHighlight(view.currentLocation, status.start, status.end)
        } else {
            null
        }
        view.highlights = if (spoken == null) saved else saved + spoken
    }
    LaunchedEffect(view, ttsController?.status?.start) {
        val status = ttsController?.status ?: return@LaunchedEffect
        if (status.state == com.agentreader.mobile.tts.ReadAloudState.Idle) return@LaunchedEffect
        delay(150)
        view.scrollTo(view.currentLocation)
    }
    LaunchedEffect(view) {
        // A previous document's zoom means nothing on this one.
        view.resetZoom()
    }
    LaunchedEffect(doc.kite, view) {
        snapshotFlow { view.isScrollInProgress }.collectLatest { scrolling ->
            if (!scrolling) {
                delay(600)
                state.saveProgress(doc, view.currentBookmark())
            }
        }
    }

    // --- Reflow: a reflowable book's page is the reading area, so the text wraps to the window ---
    val density = LocalDensity.current
    val reflowTarget = remember(stageSize, layout, doc.isEpub, density) {
        if (!doc.isEpub || stageSize.width <= 0 || stageSize.height <= 0) {
            null
        } else {
            // A spread puts two pages side by side, so each page gets half the area.
            val pageWidthPx = if (layout is KiteDocLayout.Spread) {
                stageSize.width / 2f
            } else {
                stageSize.width.toFloat()
            }
            ReaderPageSize(
                width = (pageWidthPx / density.density).toDouble(),
                height = (stageSize.height / density.density).toDouble(),
            )
        }
    }
    LaunchedEffect(reflowTarget) {
        val target = reflowTarget ?: return@LaunchedEffect
        if (target == state.pageSize) return@LaunchedEffect
        // Dragging a window edge reports a size per frame; only the one it settles on is laid out.
        delay(REFLOW_SETTLE_MS)
        // Read-aloud holds character offsets into the text it queued, and a reflow rewrites that
        // text: stop rather than let the highlight and the voice drift apart.
        ttsController?.let { controller ->
            if (controller.status.state != com.agentreader.mobile.tts.ReadAloudState.Idle) controller.stop()
        }
        state.reflow(target.width, target.height, view.currentBookmark())
    }

    // The read-aloud bar floats over the page and stays for as long as it plays, so the page is laid
    // out into the room above it instead of under it. It is a reservation, not a measurement: the
    // bar is a fixed height, and a page that re-flowed every time it appeared would be worse than a
    // strip of margin at the bottom.
    //
    // Only on the phone and tablet layouts: there the page is the whole screen, so the bar lands on
    // the last line. In a desktop window the page's own bottom margin is already taller than the bar
    // and the paper reaching the bottom edge looks better than a strip of background under it.
    val bottomReserve = if (ttsController != null && width != ArWidth.Desktop) {
        ReadAloudBarHeight + ReadAloudBarMargin * 2
    } else {
        0.dp
    }

    /**
     * Shows the bars when they are hidden and hides them when they are up — what a tap on the page
     * does in every other reader.
     *
     * A double tap counts once (see [ChromeTapGate]), so tapping to zoom does not also undo the
     * toggle the first tap made.
     */
    val tapGate = remember { ChromeTapGate() }

    fun toggleChrome() {
        if (!tapGate.accept(com.agentreader.mobile.engine.currentTimeMillis())) return
        barsVisible = !barsVisible
    }

    // The top/bottom bars float over the page; the stage itself keeps the full height. On desktop
    // the surrounding chrome is fixed, so the stage is just the canvas.
    val stage: @Composable (Boolean) -> Unit = { desktop ->
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(ReaderAppearanceColors.viewportBackground(appearance.theme))),
        ) {
            KiteDocView(
                state = view,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = bottomReserve)
                    // After the padding, so this is the size the page is actually drawn in.
                    .onSizeChanged { stageSize = it }
                    // Tap the page to bring the bars back — the only source of that toggle.
                    //
                    // The viewer gets first say (selection, links, paging), so this watches on the
                    // Final pass, where consumption no longer hides anything, and acts on what is
                    // left: a finger that went down and up without moving, quickly. `KiteDocView`'s
                    // own `onTap` looks like the right hook, but it reports the tap only after its
                    // double-tap window (~300 ms), so a tap reached it *and* this handler and the two
                    // toggles cancelled each other out; it is also never called at all in the
                    // continuous layout.
                    .pointerInput(rectMode, desktop) {
                        if (rectMode || desktop) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(
                                requireUnconsumed = false,
                                pass = PointerEventPass.Final,
                            )
                            var moved = false
                            var up: PointerInputChange? = null
                            while (up == null) {
                                val event = awaitPointerEvent(PointerEventPass.Final)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                    moved = true
                                }
                                if (!change.pressed) up = change
                            }
                            val released = up ?: return@awaitEachGesture
                            val quick = released.uptimeMillis - down.uptimeMillis < CHROME_TAP_MS
                            if (!moved && quick) toggleChrome()
                        }
                    },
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
                    theme = appearance.theme.kite,
                ),
                userScrollEnabled = !rectMode,
                selectionEnabled = !rectMode,
                overlay = { overlayState ->
                    KiteSelectionMenu(
                        state = overlayState,
                        items = buildList {
                            add(
                                KiteSelectionMenuItem("复制") { selection ->
                                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(selection.text))
                                },
                            )
                            add(
                                KiteSelectionMenuItem("引用到对话") { selection ->
                                    quoteForChat = selection.text
                                    panel = ReaderPanel.Chat
                                    desktopChatOpen = true
                                },
                            )
                            // 朗读选中文本 speaks once and leaves the page cursor alone.
                            ttsController?.let { controller ->
                                add(KiteSelectionMenuItem("朗读") { selection -> controller.speakOnce(selection.text) })
                            }
                            // Phones keep the bar short; a docked panel has room for the two AI verbs.
                            if (width != ArWidth.Phone) {
                                add(
                                    KiteSelectionMenuItem("解释") { selection ->
                                        askAbout("请解释这段话：\n\n「${selection.text}」")
                                    },
                                )
                                add(
                                    KiteSelectionMenuItem("翻译") { selection ->
                                        askAbout("翻译这段话（中文翻成英文，其它语言翻成中文），只给译文：\n\n「${selection.text}」")
                                    },
                                )
                            }
                        },
                        highlightColors = listOf(defaultHighlightColor()),
                        onHighlightColorPicked = { selection, _ ->
                            addHighlight(doc, state.engine, annotations, view, selection, state::reportError)
                        },
                    )
                },
            )

            if (rectMode) {
                RectSelectionOverlay(view, Modifier.fillMaxSize().padding(bottom = bottomReserve)) { start, end ->
                    rectMode = false
                    addRectAnnotation(doc, state.engine, annotations, view, start, end, state::reportError)
                }
                Surface(
                    color = MaterialTheme.colorScheme.inverseSurface,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
                    shape = MaterialTheme.shapes.small,
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "拖动框选区域，松手生成标注",
                            color = MaterialTheme.colorScheme.inverseOnSurface,
                            style = MaterialTheme.typography.labelMedium,
                        )
                        ArInlineAction(
                            "退出",
                            { rectMode = false },
                            color = MaterialTheme.colorScheme.inversePrimary,
                        )
                    }
                }
            }

            if (!desktop) {
                AnimatedVisibility(
                    visible = barsVisible,
                    enter = fadeIn() + slideInVertically { -it },
                    exit = fadeOut() + slideOutVertically { -it },
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    ReaderTopBar(
                        title = doc.meta.displayTitle(),
                        subtitle = pageLabel(view, doc),
                        onBack = { state.backToShelf() },
                        onSearch = { panel = ReaderPanel.Search },
                        onMenu = { menuOpen = true },
                    )
                }

                Box(Modifier.align(Alignment.TopEnd)) {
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
                                        "朗读播放器"
                                    },
                                )
                            },
                            onClick = {
                                menuOpen = false
                                if (ttsController.status.state == com.agentreader.mobile.tts.ReadAloudState.Idle) {
                                    ttsController.start()
                                }
                                panel = ReaderPanel.Player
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
                        onClick = { menuOpen = false; layout = KiteDocLayout.Paged(Orientation.Horizontal) },
                    )
                    DropdownMenuItem(
                        text = { Text("双页对开") },
                        onClick = { menuOpen = false; layout = KiteDocLayout.Spread(Orientation.Horizontal) },
                    )
                    DropdownMenuItem(
                        text = { Text("连续滚动") },
                        onClick = { menuOpen = false; layout = KiteDocLayout.Continuous(Orientation.Vertical) },
                    )
                }
                }
            }

            // Bottom: read-aloud mini, page scrubber and the five reader tools.
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                verticalArrangement = Arrangement.Bottom,
            ) {
                val status = ttsController?.status
                if (status != null && (status.state != com.agentreader.mobile.tts.ReadAloudState.Idle || status.error != null)) {
                    ReadAloudMini(
                        status = status,
                        onOpen = { panel = ReaderPanel.Player },
                        onPrevious = { ttsController.previousSentence() },
                        onToggle = {
                            if (status.state == com.agentreader.mobile.tts.ReadAloudState.Speaking) {
                                ttsController.pause()
                            } else {
                                ttsController.start()
                            }
                        },
                        onNext = { ttsController.nextSentence() },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = ReadAloudBarMargin),
                    )
                }
                if (!desktop) {
                    AnimatedVisibility(
                        visible = barsVisible,
                        enter = fadeIn() + slideInVertically { it },
                        exit = fadeOut() + slideOutVertically { it },
                    ) {
                        // Tablet keeps the page's corners: the scrubber and the tools float as two
                        // capsules, like the prototype's 平板 layout. A phone sticks them to the edge.
                        val floating = width == ArWidth.Tablet
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .then(if (floating) Modifier.padding(bottom = 22.dp) else Modifier),
                            horizontalAlignment = if (floating) Alignment.CenterHorizontally else Alignment.Start,
                            verticalArrangement = if (floating) Arrangement.spacedBy(14.dp) else Arrangement.Top,
                        ) {
                            val total = view.knownPageCount.coerceAtLeast(1)
                            val current = (view.currentPage + 1).coerceIn(1, total)
                            if (scrubValue > total - 1f || scrubValue < 0f) scrubValue = (current - 1).toFloat()
                            val onScrub: (Float) -> Unit = { scrubValue = it }
                            val onCommit: () -> Unit = {
                                scope.launch { view.scrollToPage(scrubValue.toInt().coerceIn(0, total - 1)) }
                            }
                            if (floating) {
                                FloatingCapsule(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 20.dp)) {
                                    PageScrubber(current, total, scrubValue, onScrub, onCommit, floating = true)
                                }
                            } else {
                                PageScrubber(current, total, scrubValue, onScrub, onCommit, floating = false)
                            }

                            val tools: @Composable (Boolean) -> Unit = { isFloating ->
                                ReaderToolBar(
                                    selected = panel,
                                    hasTts = ttsController != null,
                                    onToc = {
                                        panel = if (panel == ReaderPanel.Toc) ReaderPanel.None else ReaderPanel.Toc
                                    },
                                    onAnnotations = {
                                        panel = if (panel == ReaderPanel.Annotations) {
                                            ReaderPanel.None
                                        } else {
                                            ReaderPanel.Annotations
                                        }
                                    },
                                    onReadAloud = {
                                        val controller = ttsController
                                        if (controller != null) {
                                            if (controller.status.state == com.agentreader.mobile.tts.ReadAloudState.Idle) {
                                                controller.start()
                                            }
                                            panel = ReaderPanel.Player
                                        }
                                    },
                                    onDisplay = {
                                        panel = if (panel == ReaderPanel.Display) {
                                            ReaderPanel.None
                                        } else {
                                            ReaderPanel.Display
                                        }
                                    },
                                    onChat = {
                                        panel = if (panel == ReaderPanel.Chat) ReaderPanel.None else ReaderPanel.Chat
                                    },
                                    floating = isFloating,
                                )
                            }
                            if (floating) {
                                FloatingCapsule { tools(true) }
                            } else {
                                tools(false)
                            }
                        }
                    }
                }
            }
        }
    }

    // Phones slide the panel up over the page; tablets dock it; desktops keep three columns.
    if (width == ArWidth.Phone) {
        Box(Modifier.fillMaxSize()) {
            stage(false)
            // A Material3 bottom sheet is a *second window* on Android: creating it costs ~45 ms before
            // the panel's own composition starts, and its first frame another ~90 ms, so the sheet
            // pops in rather than slides — which read as "点了没反应". This panel is drawn in the
            // reader's window instead: it is on screen in the same frame as the tap, and the content
            // (which reads a transcript off the disk) fills in behind a loading state.
            PhonePanel(
                visible = panel != ReaderPanel.None,
                onDismiss = { panel = ReaderPanel.None },
                heightFraction = if (panel == ReaderPanel.Chat) 0.82f else 1f,
            ) { headerDrag ->
                ReaderPanelHeader(
                    panel = panel,
                    isPhone = true,
                    onSelect = { panel = it },
                    onClose = { panel = ReaderPanel.None },
                    modifier = headerDrag,
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .imePadding(),
                ) {
                    // The chat transcript composes one frame later; see [PanelContentWhenReady].
                    PanelContentWhenReady(panel) {
                        ReaderPanelBody(
                            panel = panel,
                            doc = doc,
                            view = view,
                            annotations = annotations,
                            resolveOutline = { doc.outline() },
                            appearance = appearance,
                            onAppearanceChange = onAppearanceChange,
                            onZoomIn = { scope.launch { zoomBy(view, 1.25f) } },
                            onZoomOut = { scope.launch { zoomBy(view, 0.8f) } },
                            onZoomReset = { scope.launch { view.resetZoom() } },
                            chatController = chatController,
                            quoteForChat = quoteForChat,
                            onQuoteConsumed = { quoteForChat = null },
                            saveFile = saveFile,
                            ttsController = ttsController,
                            ttsSettings = ttsSettings,
                            onPickToc = {
                                panel = ReaderPanel.None
                                scope.launch { scrollToOutline(view, it) }
                            },
                            onPickSearch = { hit, all ->
                                if (width == ArWidth.Phone) panel = ReaderPanel.None
                                view.searchHighlights = all.mapNotNull { it.toKiteSearchHit() }
                                hit.toKiteSearchHit()?.location?.let { location ->
                                    scope.launch { view.scrollTo(location) }
                                }
                            },
                            onPickAnnotation = {
                                panel = ReaderPanel.None
                                it.toLocation(doc)?.let { location -> scope.launch { view.scrollTo(location) } }
                            },
                            onDeleteAnnotation = { annotation ->
                                annotations.remove(annotation)
                                saveOrReport("标注", state::reportError) {
                                    state.engine.library.saveAnnotations(doc.meta.id, annotations.toList())
                                }
                                view.highlights = annotations.mapNotNull { doc.toKiteHighlight(it) }
                            },
                            onOpenAiSettings = onOpenAiSettings,
                        )
                    }
                }
            }
        }
    } else if (width == ArWidth.Desktop) {
        Column(Modifier.fillMaxSize()) {
            DesktopReaderToolbar(
                title = doc.meta.displayTitle(),
                subtitle = pageLabel(view, doc),
                layout = layout,
                zoomPercent = (view.zoom * 100).toInt(),
                leftOpen = desktopLeftOpen,
                chatOpen = desktopChatOpen,
                hasTts = ttsController != null,
                ttsActive = ttsController?.status?.state
                    ?.let { it != com.agentreader.mobile.tts.ReadAloudState.Idle } == true,
                onBack = { state.backToShelf() },
                onLayout = { layout = it },
                onZoomIn = { scope.launch { zoomBy(view, 1.25f) } },
                onZoomOut = { scope.launch { zoomBy(view, 0.8f) } },
                onZoomReset = { scope.launch { view.resetZoom() } },
                onTts = {
                    val controller = ttsController
                    if (controller != null) {
                        if (controller.status.state == com.agentreader.mobile.tts.ReadAloudState.Idle) {
                            controller.start()
                        }
                        desktopLeftOpen = true
                        desktopLeftPanel = ReaderPanel.Player
                        panel = ReaderPanel.Player
                    }
                },
                onToggleLeft = { desktopLeftOpen = !desktopLeftOpen },
                onToggleChat = {
                    desktopChatOpen = !desktopChatOpen
                    if (!desktopChatOpen && panel == ReaderPanel.Chat) panel = ReaderPanel.None
                },
                onSearch = {
                    desktopLeftOpen = true
                    desktopLeftPanel = ReaderPanel.Search
                    panel = ReaderPanel.Search
                },
                onAnnotations = {
                    desktopLeftOpen = true
                    desktopLeftPanel = ReaderPanel.Annotations
                    panel = ReaderPanel.Annotations
                },
                onDisplay = {
                    desktopLeftOpen = true
                    desktopLeftPanel = ReaderPanel.Display
                    panel = ReaderPanel.Display
                },
                onRect = {
                    panel = ReaderPanel.None
                    rectMode = !rectMode
                },
                onPlayer = {
                    desktopLeftOpen = true
                    desktopLeftPanel = ReaderPanel.Player
                    panel = ReaderPanel.Player
                },
                onCycleTheme = {
                    val themes = ReaderAppearanceTheme.entries
                    val next = themes[(themes.indexOf(appearance.theme) + 1) % themes.size]
                    onAppearanceChange(appearance.copy(theme = next))
                },
            )
            ArDivider()
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (desktopLeftOpen) {
                    DesktopReaderLeftPanel(
                        selected = desktopLeftPanel,
                        hasTts = ttsController != null,
                        onSelect = {
                            desktopLeftPanel = it
                            panel = it
                            desktopLeftOpen = true
                            if (it == ReaderPanel.Chat) desktopChatOpen = true
                        },
                        onCollapse = {
                            desktopLeftOpen = false
                            // Nothing of the left column is on screen any more, so leave no panel
                            // "open" behind: Escape and the keyboard page keys read that state.
                            if (panel != ReaderPanel.Chat) panel = ReaderPanel.None
                        },
                    ) {
                        ReaderPanelBody(
                            panel = desktopLeftPanel,
                            doc = doc,
                            view = view,
                            annotations = annotations,
                            resolveOutline = { doc.outline() },
                            appearance = appearance,
                            onAppearanceChange = onAppearanceChange,
                            onZoomIn = { scope.launch { zoomBy(view, 1.25f) } },
                            onZoomOut = { scope.launch { zoomBy(view, 0.8f) } },
                            onZoomReset = { scope.launch { view.resetZoom() } },
                            chatController = chatController,
                            quoteForChat = quoteForChat,
                            onQuoteConsumed = { quoteForChat = null },
                            saveFile = saveFile,
                            ttsController = ttsController,
                            ttsSettings = ttsSettings,
                            onPickToc = { scope.launch { scrollToOutline(view, it) } },
                            onPickSearch = { hit, all ->
                                view.searchHighlights = all.mapNotNull { it.toKiteSearchHit() }
                                hit.toKiteSearchHit()?.location?.let { location ->
                                    scope.launch { view.scrollTo(location) }
                                }
                            },
                            onPickAnnotation = {
                                it.toLocation(doc)?.let { location -> scope.launch { view.scrollTo(location) } }
                            },
                            onDeleteAnnotation = { annotation ->
                                annotations.remove(annotation)
                                saveOrReport("标注", state::reportError) {
                                    state.engine.library.saveAnnotations(doc.meta.id, annotations.toList())
                                }
                                view.highlights = annotations.mapNotNull { doc.toKiteHighlight(it) }
                            },
                            modifier = Modifier.fillMaxSize(),
                            onOpenAiSettings = onOpenAiSettings,
                        )
                    }
                    DesktopColumnDivider()
                }

                Box(Modifier.weight(1f).fillMaxHeight()) { stage(true) }

                if (desktopChatOpen) {
                    DesktopColumnDivider()
                    Column(
                        Modifier
                            .width(360.dp)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.surface),
                    ) {
                        DesktopChatHeader {
                            desktopChatOpen = false
                            if (panel == ReaderPanel.Chat) panel = ReaderPanel.None
                        }
                        ArDivider()
                        ChatPanel(
                            controller = chatController,
                            initialDraft = quoteForChat,
                            onDraftConsumed = { quoteForChat = null },
                            onExport = { file -> saveFile?.invoke(file.name, file.mimeType, file.bytes) },
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            onOpenSettings = onOpenAiSettings,
                        )
                    }
                }
            }
            DesktopStatusBar(
                left = doc.meta.displayTitle(),
                middle = pageLabel(view, doc),
                right = "缩放 ${(view.zoom * 100).toInt()}% · ${layoutLabel(layout)}",
            )
        }
    } else {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight()) { stage(false) }
            AnimatedVisibility(visible = panel != ReaderPanel.None) {
                Surface(
                    modifier = Modifier.width(340.dp).fillMaxHeight(),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                ) {
                    Column(Modifier.fillMaxSize()) {
                        ReaderPanelHeader(
                            panel = panel,
                            isPhone = false,
                            onSelect = { panel = it },
                            onClose = { panel = ReaderPanel.None },
                        )
                        ReaderPanelBody(
                            panel = panel,
                            doc = doc,
                            view = view,
                            annotations = annotations,
                            resolveOutline = { doc.outline() },
                            appearance = appearance,
                            onAppearanceChange = onAppearanceChange,
                            onZoomIn = { scope.launch { zoomBy(view, 1.25f) } },
                            onZoomOut = { scope.launch { zoomBy(view, 0.8f) } },
                            onZoomReset = { scope.launch { view.resetZoom() } },
                            chatController = chatController,
                            quoteForChat = quoteForChat,
                            onQuoteConsumed = { quoteForChat = null },
                            saveFile = saveFile,
                            ttsController = ttsController,
                            ttsSettings = ttsSettings,
                            onPickToc = { scope.launch { scrollToOutline(view, it) } },
                            onPickSearch = { hit, all ->
                                view.searchHighlights = all.mapNotNull { it.toKiteSearchHit() }
                                hit.toKiteSearchHit()?.location?.let { location ->
                                    scope.launch { view.scrollTo(location) }
                                }
                            },
                            onPickAnnotation = {
                                it.toLocation(doc)?.let { location -> scope.launch { view.scrollTo(location) } }
                            },
                            onDeleteAnnotation = { annotation ->
                                annotations.remove(annotation)
                                saveOrReport("标注", state::reportError) {
                                    state.engine.library.saveAnnotations(doc.meta.id, annotations.toList())
                                }
                                view.highlights = annotations.mapNotNull { doc.toKiteHighlight(it) }
                            },
                            modifier = Modifier.weight(1f),
                            onOpenAiSettings = onOpenAiSettings,
                        )
                    }
                }
            }
        }
    }
}

private fun layoutLabel(layout: KiteDocLayout): String = when (layout) {
    is KiteDocLayout.Paged -> "单页"
    is KiteDocLayout.Spread -> "双页对开"
    is KiteDocLayout.Continuous -> "连续滚动"
    else -> "单页"
}

@Composable
private fun ReaderTopBar(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onMenu: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.background.copy(alpha = 0.94f), tonalElevation = 0.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            ArIconButton(ArIcon.Back, "回书架", onBack)
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalArColors.current.textMuted,
                    maxLines = 1,
                )
            }
            ArIconButton(ArIcon.Search, "搜索全文", onSearch)
            ArIconButton(ArIcon.More, "更多", onMenu)
        }
    }
}

/**
 * A floating bar on a tablet: pill-shaped, opaque, with a hairline border and a shadow.
 *
 * It is deliberately **not** translucent. At 94% alpha the page number underneath reads through the
 * capsule, and over a white page the whole bar looks like a smudge — the prototype's translucency
 * works because the page behind it is textured paper, not a solid fill.
 */
@Composable
private fun FloatingCapsule(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 10.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        content = content,
    )
}

/**
 * Page rail for the floating scrubber.
 *
 * Material's [Slider] draws its own thumb halo and a track that ends in a rounded cap: inside a
 * white capsule the unread part reads as a second, unrelated pill. This rail is four dp of track
 * with a ten dp dot — the same geometry as the prototype's `.scrub`.
 */
@Composable
private fun PageRail(
    fraction: Float,
    onSeek: (Float) -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.fillMaxWidth().height(28.dp)) {
        val rail = maxWidth
        val clamped = fraction.coerceIn(0f, 1f)
        Box(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                // A tap jumps and commits; a drag follows the finger and commits on release, so the
                // page does not scroll on every pixel of the gesture.
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        onSeek((offset.x / size.width).coerceIn(0f, 1f))
                        onCommit()
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragEnd = { onCommit() },
                        onDragCancel = { onCommit() },
                    ) { change, _ ->
                        onSeek((change.position.x / size.width).coerceIn(0f, 1f))
                    }
                },
        )
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(colors.outline.copy(alpha = 0.5f)),
        )
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(clamped)
                .height(4.dp)
                .clip(CircleShape)
                .background(colors.primary),
        )
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .offset(x = (rail * clamped - 5.dp).coerceIn(0.dp, (rail - 10.dp).coerceAtLeast(0.dp)))
                .size(10.dp)
                .clip(CircleShape)
                .background(colors.primary)
                .border(2.dp, colors.surface, CircleShape),
        )
    }
}

/**
 * Page slider. A phone sticks it to the bottom edge as a full-width strip; a tablet floats it in a
 * capsule above the tools, which is why [floating] swaps Material's slider for [PageRail].
 */
@Composable
private fun PageScrubber(
    current: Int,
    total: Int,
    value: Float,
    onValueChange: (Float) -> Unit,
    onCommit: () -> Unit,
    floating: Boolean,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (floating) {
                    Modifier.padding(horizontal = 16.dp)
                } else {
                    Modifier
                        .background(MaterialTheme.colorScheme.background.copy(alpha = 0.92f))
                        .padding(horizontal = 14.dp, vertical = 2.dp)
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            "$current",
            style = MaterialTheme.typography.labelSmall,
            color = LocalArColors.current.textMuted,
        )
        val span = (total - 1).coerceAtLeast(1)
        PageRail(
            fraction = value.coerceIn(0f, span.toFloat()) / span,
            onSeek = { next -> onValueChange(next * span) },
            onCommit = onCommit,
            modifier = Modifier.weight(1f),
        )
        Text(
            "$total",
            style = MaterialTheme.typography.labelSmall,
            color = LocalArColors.current.textMuted,
        )
    }
}

/**
 * The five reader tools. On a phone they are a full-width bar stuck to the bottom edge; on a tablet
 * the prototype floats them in a capsule, so the page keeps its corners and the bar reads as a tool
 * rather than as chrome. [floating] switches between the two without duplicating the callbacks.
 */
@Composable
private fun ReaderToolBar(
    selected: ReaderPanel,
    hasTts: Boolean,
    onToc: () -> Unit,
    onAnnotations: () -> Unit,
    onReadAloud: () -> Unit,
    onDisplay: () -> Unit,
    onChat: () -> Unit,
    floating: Boolean = false,
) {
    Row(
        Modifier
            .then(if (floating) Modifier else Modifier.fillMaxWidth())
            .then(
                if (floating) {
                    Modifier
                } else {
                    Modifier.background(MaterialTheme.colorScheme.background.copy(alpha = 0.94f))
                },
            )
            .height(60.dp)
            .padding(horizontal = 4.dp),
    ) {
        val slot = if (floating) Modifier.width(64.dp) else Modifier.weight(1f)
        ReaderTool("目录", ArIcon.Toc, selected == ReaderPanel.Toc, onToc, slot)
        ReaderTool("标注", ArIcon.Notes, selected == ReaderPanel.Annotations, onAnnotations, slot)
        ReaderTool(
            "朗读",
            ArIcon.Headphones,
            selected == ReaderPanel.Player,
            onReadAloud,
            slot,
            enabled = hasTts,
        )
        ReaderTool("显示", ArIcon.Type, selected == ReaderPanel.Display, onDisplay, slot)
        ReaderTool(
            "对话",
            ArIcon.Chat,
            selected == ReaderPanel.Chat,
            onChat,
            slot,
            ai = true,
        )
    }
}

@Composable
private fun ReaderTool(
    label: String,
    icon: ArIcon,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    ai: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val tint = when {
        !enabled -> LocalArColors.current.textFaint
        selected && ai -> LocalArColors.current.ai
        selected -> colors.primary
        ai -> LocalArColors.current.ai
        else -> colors.onSurfaceVariant
    }
    Column(
        modifier
            .fillMaxHeight()
            .clip(MaterialTheme.shapes.small)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            Modifier
                .size(width = 46.dp, height = 28.dp)
                .clip(CircleShape)
                .background(
                    when {
                        selected && ai -> LocalArColors.current.aiContainer
                        selected -> colors.primaryContainer
                        else -> Color.Transparent
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            ArIconGlyph(icon, Modifier.size(21.dp), tint)
        }
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = tint)
    }
}

@Composable
private fun ReaderPanelHeader(
    panel: ReaderPanel,
    isPhone: Boolean,
    onSelect: (ReaderPanel) -> Unit,
    onClose: () -> Unit,
    /** Phone only: the drag that slides the panel down, carried by this title bar. */
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        if (isPhone) {
            Box(
                Modifier
                    .padding(top = 8.dp, bottom = 2.dp)
                    .size(width = 38.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(LocalArColors.current.borderStrong)
                    .align(Alignment.CenterHorizontally),
            )
        }
        Row(
            Modifier.fillMaxWidth().height(if (isPhone) 46.dp else 52.dp).padding(start = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isPhone) {
                Text(
                    panelTitle(panel),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
            } else {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (kind in listOf(ReaderPanel.Toc, ReaderPanel.Annotations, ReaderPanel.Display, ReaderPanel.Chat)) {
                        PanelTab(kind, panel == kind) { onSelect(kind) }
                    }
                }
            }
            ArIconButton(ArIcon.Close, "关闭面板", onClose, size = 36.dp)
        }
        if (!isPhone && (panel == ReaderPanel.Search || panel == ReaderPanel.Player)) {
            Text(
                panelTitle(panel),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                style = MaterialTheme.typography.titleSmall,
            )
        }
        ArDivider()
    }
}

@Composable
private fun PanelTab(kind: ReaderPanel, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .height(32.dp)
            .clip(MaterialTheme.shapes.extraSmall)
            .background(if (selected) colors.surfaceVariant else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ArIconGlyph(
            when (kind) {
                ReaderPanel.Toc -> ArIcon.Toc
                ReaderPanel.Annotations -> ArIcon.Notes
                ReaderPanel.Display -> ArIcon.Type
                else -> ArIcon.Chat
            },
            Modifier.size(14.dp),
            if (kind == ReaderPanel.Chat) LocalArColors.current.ai else if (selected) colors.onSurface else LocalArColors.current.textMuted,
            2.1f,
        )
        Text(
            panelTitle(kind),
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) colors.onSurface else LocalArColors.current.textMuted,
            maxLines = 1,
        )
    }
}

private fun panelTitle(panel: ReaderPanel): String = when (panel) {
    ReaderPanel.Toc -> "目录"
    ReaderPanel.Search -> "搜索"
    ReaderPanel.Annotations -> "标注"
    ReaderPanel.Display -> "显示"
    ReaderPanel.Chat -> "对话"
    ReaderPanel.Player -> "朗读"
    ReaderPanel.None -> ""
}

/**
 * The phone's panel: a sheet-shaped surface drawn inside the reader's own window.
 *
 * The Material3 bottom sheet this replaces is a separate Android window. Two costs came with it, both
 * paid on the frame of the tap: creating the window (≈45 ms measured on the Pixel 3a emulator, before
 * any content composed) and the new window's first traversal (a further ≈90 ms) — and only then did
 * the sheet's show animation start. So the panel never looked like it reacted to the tap; it appeared
 * late and popped. Drawn here, the surface is laid out and drawn with the rest of the frame: the panel
 * is on screen on the frame the toolbar button was tapped, and its content fills in afterwards.
 *
 * It keeps what the sheet gave the reader: a scrim that closes on tap, a rounded top edge, a drag from
 * the title bar only (so the transcript keeps its own scrolling), and a slide-down dismissal.
 */
@Composable
private fun PhonePanel(
    visible: Boolean,
    onDismiss: () -> Unit,
    heightFraction: Float,
    content: @Composable ColumnScope.(headerDrag: Modifier) -> Unit,
) {
    var heightPx by remember { mutableStateOf(0f) }
    var translateY by remember { mutableStateOf(0f) }
    var exiting by remember { mutableStateOf(false) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val dismissThreshold = with(LocalDensity.current) { 72.dp.toPx() }

    LaunchedEffect(visible) {
        if (visible) {
            // Reopened while the previous panel was still sliding away: cancel that and snap back,
            // otherwise the panel would stay stuck at a partial offset.
            settleJob?.cancel()
            translateY = 0f
            exiting = false
        } else if (!exiting) {
            settleJob?.cancel()
            exiting = true
            // A drag that already threw the panel away has nothing left to animate.
            if (translateY < heightPx - 1f) {
                animate(
                    initialValue = translateY,
                    targetValue = heightPx.coerceAtLeast(1f),
                    animationSpec = tween(durationMillis = 140),
                ) { value, _ -> translateY = value }
            }
            translateY = 0f
            exiting = false
        }
    }

    if (!visible && !exiting) return

    val headerDrag = Modifier.draggable(
        state = rememberDraggableState { delta ->
            translateY = (translateY + delta).coerceIn(0f, heightPx.coerceAtLeast(0f))
        },
        orientation = Orientation.Vertical,
        onDragStarted = { settleJob?.cancel() },
        onDragStopped = { velocity ->
            settleJob = scope.launch {
                if (translateY > dismissThreshold || velocity > 1200f) {
                    animate(
                        initialValue = translateY,
                        targetValue = heightPx.coerceAtLeast(1f),
                        animationSpec = tween(durationMillis = 130),
                    ) { value, _ -> translateY = value }
                    onDismiss()
                } else {
                    animate(
                        initialValue = translateY,
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 160),
                    ) { value, _ -> translateY = value }
                }
            }
        },
    )

    Box(Modifier.fillMaxSize()) {
        // Scrim: dims the page and closes the panel when tapped, like the sheet's own.
        val dim = if (heightPx > 0f) (1f - translateY / heightPx).coerceIn(0f, 1f) else 1f
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.32f * dim))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        )
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(heightFraction.coerceIn(0.1f, 1f))
                .onSizeChanged { heightPx = it.height.toFloat() }
                .graphicsLayer { translationY = translateY },
            shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.fillMaxSize()) {
                content(headerDrag)
            }
        }
    }
}

/**
 * Composes a phone panel's content one frame after the panel itself.
 *
 * Whatever the panel composes in its first frame has to be measured before that frame can be drawn,
 * so an expensive transcript (paragraphs of Chinese text, code blocks, marked-up answers) delays the
 * panel's appearance — the tap looks dead until the layout is done. One cheap frame first (the
 * loading state) puts the panel on screen immediately; the real content composes behind it, and shows
 * its own spinner until the conversation has been read.
 */
@Composable
private fun PanelContentWhenReady(panel: ReaderPanel, content: @Composable () -> Unit) {
    if (panel != ReaderPanel.Chat) {
        content()
        return
    }
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        ready = true
    }
    if (ready) content() else ChatLoading()
}

/**
 * 目录. The outline is not cheap: an entry KitePDF left untitled borrows the first line of its
 * target page, so building it extracts one page of text per untitled entry (296 chapters in the test
 * EPUB cost 296 extractions — tens of seconds on a phone). It used to be built eagerly on the frame
 * that opened *any* panel, including 对话, which never shows it. Now only this panel asks, off the
 * main thread, once per document (see [com.agentreader.mobile.engine.LoadedDocument.outline]), and
 * the reader gets a spinner instead of a stall while it is on its way.
 */
@Composable
private fun TocPanel(
    doc: LoadedDocument,
    view: KiteDocViewState,
    resolveOutline: () -> List<OutlineEntry>,
    onPick: (OutlineEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    var entries by remember(doc.meta.id) { mutableStateOf<List<OutlineEntry>?>(null) }
    LaunchedEffect(doc.meta.id) {
        entries = withContext(Dispatchers.Default) { resolveOutline() }
    }
    val loaded = entries
    if (loaded == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        }
        return
    }
    TocContent(
        entries = loaded,
        currentIndex = currentOutlineIndex(
            entries = loaded,
            chapter = if (doc.isEpub) view.currentLocation.chapter else null,
            page = if (doc.isEpub) null else view.currentPage + 1,
        ),
        onPick = onPick,
        modifier = modifier,
    )
}

@Composable
private fun ReaderPanelBody(
    panel: ReaderPanel,
    doc: LoadedDocument,
    view: KiteDocViewState,
    annotations: List<Annotation>,
    resolveOutline: () -> List<OutlineEntry>,
    appearance: ReaderAppearance,
    onAppearanceChange: (ReaderAppearance) -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onZoomReset: () -> Unit,
    chatController: ChatController,
    quoteForChat: String?,
    onQuoteConsumed: () -> Unit,
    saveFile: ((String, String, ByteArray) -> Unit)?,
    ttsController: com.agentreader.mobile.tts.ReadAloudController?,
    ttsSettings: com.agentreader.mobile.sync.SettingsFile?,
    onPickToc: (OutlineEntry) -> Unit,
    onPickSearch: (com.agentreader.mobile.engine.SearchResult, List<com.agentreader.mobile.engine.SearchResult>) -> Unit,
    onPickAnnotation: (Annotation) -> Unit,
    onDeleteAnnotation: (Annotation) -> Unit,
    modifier: Modifier = Modifier,
    onOpenAiSettings: (() -> Unit)? = null,
) {
    when (panel) {
        ReaderPanel.Toc -> TocPanel(
            doc = doc,
            view = view,
            resolveOutline = resolveOutline,
            onPick = onPickToc,
            modifier = modifier,
        )
        ReaderPanel.Search -> SearchContent(document = doc, onPick = onPickSearch, modifier = modifier)
        ReaderPanel.Annotations -> AnnotationsContent(
            annotations = annotations,
            onPick = onPickAnnotation,
            onDelete = onDeleteAnnotation,
            modifier = modifier,
        )
        ReaderPanel.Display -> DisplayContent(
            appearance = appearance,
            isReflowable = doc.isEpub,
            zoomPercent = (view.zoom * 100).toInt(),
            onChange = onAppearanceChange,
            onZoomIn = onZoomIn,
            onZoomOut = onZoomOut,
            onZoomReset = onZoomReset,
            modifier = modifier,
        )
        ReaderPanel.Chat -> {
            ChatPanel(
                controller = chatController,
                initialDraft = quoteForChat,
                onDraftConsumed = onQuoteConsumed,
                onExport = { file -> saveFile?.invoke(file.name, file.mimeType, file.bytes) },
                modifier = modifier,
                onOpenSettings = onOpenAiSettings,
            )
        }
        ReaderPanel.Player -> ReadAloudPlayer(
            status = ttsController?.status ?: com.agentreader.mobile.tts.ReadAloudStatus(),
            title = doc.meta.displayTitle(),
            rate = ttsController?.rate ?: 1f,
            onRateChange = { value ->
                ttsController?.rate = value
                ttsSettings?.let { ReadAloudPreference.writeRate(it, value) }
            },
            onRestart = { ttsController?.restart() },
            onPrevious = { ttsController?.previousSentence() },
            onToggle = {
                if (ttsController?.status?.state == com.agentreader.mobile.tts.ReadAloudState.Speaking) {
                    ttsController.pause()
                } else {
                    ttsController?.start()
                }
            },
            onNext = { ttsController?.nextSentence() },
            onStop = { ttsController?.stop() },
            modifier = modifier,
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
    modifier: Modifier = Modifier,
    onDone: (KitePageHit, KitePageHit) -> Unit,
) {
    var start by remember { mutableStateOf<Offset?>(null) }
    var current by remember { mutableStateOf<Offset?>(null) }

    Box(
        modifier.fillMaxSize().pointerInput(Unit) {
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

private suspend fun zoomBy(view: KiteDocViewState, factor: Float) {
    val range = view.zoomRange
    val target = (view.zoom * factor).coerceIn(range.start, range.endInclusive)
    view.setZoom(target)
}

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
