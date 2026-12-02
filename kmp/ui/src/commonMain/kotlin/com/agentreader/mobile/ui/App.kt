package com.agentreader.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.agentreader.mobile.engine.Annotation
import com.agentreader.mobile.engine.DocMeta
import com.agentreader.mobile.engine.LoadedDocument
import com.agentreader.mobile.engine.OutlineEntry
import io.github.yuroyami.kitepdf.compose.KiteDocLayout
import io.github.yuroyami.kitepdf.compose.KiteDocView
import io.github.yuroyami.kitepdf.compose.KiteDocViewColors
import io.github.yuroyami.kitepdf.compose.KiteDocViewState
import io.github.yuroyami.kitepdf.compose.KiteSelectionMenu
import io.github.yuroyami.kitepdf.compose.rememberKiteDocViewState
import io.github.yuroyami.kitepdf.core.KiteBookmark
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private val ShellBackground = Color(0xFF1E1E1E)

private enum class ReaderPanel { None, Toc, Search }

/**
 * The whole app: a shelf, and a reader that shows one document. The host only provides
 * the file picker, so the same composable runs on Android and iOS.
 */
@Composable
fun AgentReaderApp(state: ReaderAppState, onPickFile: () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = ShellBackground,
            surface = Color(0xFF252526),
            primary = Color(0xFF4FA3E3),
        ),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize()) {
                val doc = state.opened
                if (doc == null) {
                    ShelfScreen(state, onPickFile)
                } else {
                    ReaderScreen(state, doc)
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
private fun ShelfScreen(state: ReaderAppState, onPickFile: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AgentReader") },
                actions = { TextButton(onClick = onPickFile) { Text("导入") } },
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
private fun DocRow(meta: DocMeta, onOpen: () -> Unit, onDelete: () -> Unit) {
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
            Text("${meta.ext?.uppercase() ?: "文档"} · $progress", maxLines = 1)
        },
        trailingContent = {
            TextButton(onClick = onDelete) { Text("删除") }
        },
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderScreen(state: ReaderAppState, doc: LoadedDocument) {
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        doc.meta.displayTitle(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    TextButton(onClick = { state.backToShelf() }) { Text("返回") }
                },
                actions = {
                    TextButton(onClick = { panel = ReaderPanel.Toc }) { Text("目录") }
                    TextButton(onClick = { panel = ReaderPanel.Search }) { Text("搜索") }
                    Text(pageLabel(view), modifier = Modifier.padding(end = 8.dp))
                },
            )
        },
    ) { padding ->
        KiteDocView(
            state = view,
            modifier = Modifier.fillMaxSize().padding(padding),
            layout = KiteDocLayout.Paged(Orientation.Horizontal),
            colors = KiteDocViewColors(
                pageBackground = Color.White,
                viewportBackground = Color(0xFF1A1A1A),
            ),
            overlay = { overlayState ->
                KiteSelectionMenu(
                    state = overlayState,
                    items = emptyList(),
                    highlightColors = listOf(defaultHighlightColor()),
                    onHighlightColorPicked = { selection, _ ->
                        addHighlight(doc, state.engine, annotations, view, selection)
                    },
                )
            },
        )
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

        ReaderPanel.None -> Unit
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
private fun pageLabel(view: KiteDocViewState): String {
    val page = view.currentPage + 1
    val total = view.knownPageCount
    return if (view.isComplete) "$page / $total" else "$page / ~$total"
}
